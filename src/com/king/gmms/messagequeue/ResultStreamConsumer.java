package com.king.gmms.messagequeue;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import com.king.framework.SystemLogger;
import com.king.gmms.metrics.MetricsCollector;
import com.king.gmms.metrics.MetricsNames;
import com.king.message.gmms.GmmsMessage;

import redis.clients.jedis.StreamEntryID;

/**
 * Consumes outbound submit/dr results from stream:core:results and closes them in Core.
 */
public class ResultStreamConsumer {
    private static final SystemLogger logger = SystemLogger.getSystemLogger(ResultStreamConsumer.class);
    private static ResultStreamConsumer instance = new ResultStreamConsumer();
    private static final String MODULE_ROLE = "core";
    private static final String FUNCTION_NAME = "outbound-result";

    private final String groupName = "CoreResultGroup";
    private final String consumerName;
    private volatile boolean running = false;
    private volatile long lastPoolConfigRefreshMs = 0L;

    private ExecutorService dispatcherThread;
    private ExecutorService recoveryThread;
    private ThreadPoolExecutor workerPool;
    private final ConcurrentHashMap<String, Boolean> processingMap = new ConcurrentHashMap<String, Boolean>();
    private final ConcurrentHashMap<String, Boolean> pendingDoorbellMap = new ConcurrentHashMap<String, Boolean>();

    private final StreamQueueManager queueManager;
    private final RedisStreamConsumerConfig consumerConfig;

    private ResultStreamConsumer() {
        this.consumerName = MODULE_ROLE + "-" + FUNCTION_NAME + "-" + System.getProperty("NodeID", "0");
        this.queueManager = StreamQueueManager.getInstance();
        this.consumerConfig = RedisStreamConsumerConfig.load("Core", "CoreResult", 10, 30, 1000, 100, 50);
    }

    public static ResultStreamConsumer getInstance() {
        return instance;
    }

    public synchronized void start() {
        if (running) {
            return;
        }
        running = true;

        workerPool = new ThreadPoolExecutor(
            consumerConfig.workerCorePoolSize(), consumerConfig.workerMaxPoolSize(), 60L, TimeUnit.SECONDS,
            new LinkedBlockingQueue<Runnable>(consumerConfig.workerQueueSize()),
            new ThreadPoolExecutor.AbortPolicy()
        );

        consumerConfig.registerPoolGauges(workerPool);
        dispatcherThread = Executors.newSingleThreadExecutor();
        dispatcherThread.execute(new Runnable() {
            public void run() {
                dispatcherLoop();
            }
        });
        recoveryThread = Executors.newSingleThreadExecutor();
        // legacy stream:core:results and the sharded stream:core:results:{ssid}:{shard}
        recoveryThread.execute(new RedisStreamAutoClaimRunner("Core outbound-result",
                StreamQueueManager.STR_CORE_RESULTS + "*", groupName, consumerName, false, queueManager,
                new RedisStreamAutoClaimRunner.MessageProcessor() {
                    public void process(String streamKey, GmmsMessage msg) {
                        processResult(streamKey, msg, true);
                    }
                }));

        queueManager.reRingExistingStreams(StreamQueueManager.STR_CORE_RESULTS + "*", false);
        logger.info("Core outbound-result consumer started. Group: {}, Consumer: {}, Config: {}",
                groupName, consumerName, consumerConfig.summary());
    }

    public boolean isRunning() {
        return running;
    }

    /** Streams a worker is on now. */
    public int inFlight() {
        return processingMap.size();
    }

    public synchronized void stop() {
        running = false;
        if (dispatcherThread != null) {
            dispatcherThread.shutdownNow();
        }
        if (recoveryThread != null) {
            recoveryThread.shutdownNow();
        }
        if (workerPool != null) {
            workerPool.shutdown();
        }
        logger.info("Core outbound-result consumer stopped. Consumer: {}", consumerName);
    }

    private void dispatcherLoop() {
        while (running) {
            try {
                refreshWorkerPoolConfig();
                String streamKey = queueManager.popDoorbell(StreamQueueManager.ZSET_CORE_RESULTS_ACTIVE, false);
                if (streamKey != null) {
                    if (processingMap.putIfAbsent(streamKey, true) == null) {
                        try {
                            workerPool.submit(new FetchAndProcessTask(streamKey));
                        } catch (java.util.concurrent.RejectedExecutionException full) {
                            // all workers busy: give the stream back instead of running it on the dispatcher
                            processingMap.remove(streamKey);
                            queueManager.triggerDoorbell(streamKey, false);
                            Thread.sleep(consumerConfig.dispatcherIdleSleepMs());
                        }
                    } else {
                        pendingDoorbellMap.put(streamKey, true);
                    }
                } else {
                    Thread.sleep(consumerConfig.dispatcherIdleSleepMs());
                }
            } catch (InterruptedException ie) {
                break;
            } catch (Exception e) {
                logger.error("Result dispatcher loop error", e);
                try { Thread.sleep(1000); } catch (InterruptedException ignored) {}
            }
        }
    }

    private class FetchAndProcessTask implements Runnable {
        private final String streamKey;

        public FetchAndProcessTask(String streamKey) {
            this.streamKey = streamKey;
        }

        public void run() {
            try {
                queueManager.createGroup(streamKey, groupName, false);

                StreamTaskBudget budget = new StreamTaskBudget();
                while (running) {
                    Map<String, StreamEntryID> query = new HashMap<String, StreamEntryID>();
                    query.put(streamKey, StreamEntryID.UNRECEIVED_ENTRY);

                    long readAt = System.currentTimeMillis();
                    List<GmmsMessage> messages = queueManager.consumeBatch(groupName, consumerName, consumerConfig.batchSize(), query, false);
                    if (messages == null || messages.isEmpty()) {
                        break;
                    }

                    long claimIdleMs = queueManager.getAutoClaimIdleMs();
                    StreamAttempt.Batch batch = claimBatch(streamKey, messages);
                    if (batch == null && StreamAttempt.drResultEnabled() && StreamAttempt.batchEnabled()) {
                        break; // the batch claim failed: the entries stay pending for the auto-claim
                    }
                    Map<GmmsMessage, CoreOutboundOutboxManager.Claim> preclaimed = preclaim(messages, batch);
                    for (GmmsMessage msg : messages) {
                        // older than the idle time: auto-claim may have taken this entry too
                        processResult(streamKey, msg, System.currentTimeMillis() - readAt >= claimIdleMs,
                                batch != null && batch.covers(msg) ? batch : null, preclaimed);
                    }
                    ackBatch(streamKey, batch);
                    if (budget.spent()) {
                        break; // give the stream back, the finally re-rings it
                    }
                }
            } catch (Exception e) {
                logger.error("Error processing Result stream: " + streamKey, e);
            } finally {
                processingMap.remove(streamKey);
                boolean hadPendingDoorbell = pendingDoorbellMap.remove(streamKey) != null;
                // unread entries only (see StreamQueueManager.unreadEntries): the pending ones are the auto-claim's
                long remaining = hadPendingDoorbell ? 1 : queueManager.unreadEntries(streamKey, groupName, false);
                if (remaining > 0) {
                    queueManager.triggerDoorbell(streamKey, false);
                    if (logger.isDebugEnabled()) {
                        logger.debug("Core result stream re-ring after worker exit. streamKey={}, remaining={}, hadPendingDoorbell={}",
                                streamKey, remaining, hadPendingDoorbell);
                    }
                }
            }
        }
    }

    private void refreshWorkerPoolConfig() {
        long now = System.currentTimeMillis();
        if (now - lastPoolConfigRefreshMs < 5000L) {
            return;
        }
        lastPoolConfigRefreshMs = now;
        consumerConfig.applyWorkerPool(workerPool);
    }

    private void processResult(String streamKey, GmmsMessage msg) {
        processResult(streamKey, msg, false, null);
    }

    private void processResult(String streamKey, GmmsMessage msg, boolean mayBeClaimed) {
        processResult(streamKey, msg, mayBeClaimed, null);
    }

    /**
     * The outbox claims of the batch's submit results, one Lua per submit master (CoreOutboxBatchClaim,
     * docs/减少每条消息Redis命令数设计.md 3.2); empty without a batch or on a Redis error: each is claimed on its own.
     */
    private Map<GmmsMessage, CoreOutboundOutboxManager.Claim> preclaim(List<GmmsMessage> messages, StreamAttempt.Batch batch) {
        if (batch == null || !CoreOutboundOutboxManager.batchClaimEnabled()) {
            return java.util.Collections.emptyMap();
        }
        List<GmmsMessage> results = new java.util.ArrayList<GmmsMessage>();
        for (GmmsMessage msg : messages) {
            String type = msg.getRedisStreamMessageType() != null ? msg.getRedisStreamMessageType() : msg.getMessageType();
            if (batch.covers(msg) && GmmsMessage.MSG_TYPE_SUBMIT_RESP.equalsIgnoreCase(type)) {
                results.add(msg);
            }
        }
        if (results.size() < 2) {
            return java.util.Collections.emptyMap();   // one: claimed on its own as before
        }
        try {
            return CoreOutboundOutboxManager.getInstance().claimResults(results);
        } catch (Exception e) {
            logger.warn("Outbox claim of {} results of a batch failed, claimed one by one: {}", results.size(), e.getMessage());
            return java.util.Collections.emptyMap();
        }
    }

    /** The attempts of a batch claimed in one Lua (CoreStreamAttemptBatch), null when claimed one by one or on a Redis error */
    private StreamAttempt.Batch claimBatch(String streamKey, List<GmmsMessage> messages) {
        if (!StreamAttempt.drResultEnabled() || !StreamAttempt.batchEnabled()) {
            return null;
        }
        try {
            return StreamAttempt.Batch.claim(streamKey, groupName, messages,
                    com.king.redis.RedisClient.getInstance().reportMq(streamKey), true,
                    consumerName + ":" + Thread.currentThread().getId());
        } catch (Exception e) {
            logger.error("Result batch claim failed, {} entries left pending for the auto-claim. streamKey={}",
                    messages.size(), streamKey, e);
            return null;
        }
    }

    /** XACK+XDEL+DEL marker of the batch's finished entries in one Lua; a failure leaves them pending (_done: only acked later) */
    private void ackBatch(final String streamKey, StreamAttempt.Batch batch) {
        if (batch == null) {
            return;
        }
        try {
            batch.ackAll(new StreamAttempt.AckListener() {
                public void acked(GmmsMessage msg, String redisId, boolean acked) {
                    queueManager.traceAck(streamKey, groupName, redisId, msg, false, acked);
                    if (!acked) {
                        logger.warn(msg, "Result stream ack failed after process success. streamKey={}, sourceRedisId={}",
                                streamKey, redisId);
                    }
                }
            });
        } catch (Exception e) {
            logger.error("Result batch ack failed, the entries stay pending (done, only acked when redelivered). streamKey={}",
                    streamKey, e);
        }
    }

    private void processResult(String streamKey, GmmsMessage msg, boolean mayBeClaimed, StreamAttempt.Batch batch) {
        processResult(streamKey, msg, mayBeClaimed, batch, null);
    }

    private void processResult(String streamKey, GmmsMessage msg, boolean mayBeClaimed, StreamAttempt.Batch batch,
            Map<GmmsMessage, CoreOutboundOutboxManager.Claim> preclaimed) {
        long start = System.nanoTime();
        String sourceRedisId = msg == null ? null : msg.getRedisStreamID();
        boolean attempt = false;
        boolean processed = false;
        try {
            attempt = StreamAttempt.drResultEnabled();
            com.king.redis.RedisConnection streamRedis = com.king.redis.RedisClient.getInstance().reportMq(streamKey);
            if (attempt) {
                StreamAttempt.Start state = batch != null ? batch.begin(msg) : StreamAttempt.beginEntry(streamKey, msg, streamRedis,
                        consumerName + ":" + Thread.currentThread().getId());
                if (state == StreamAttempt.Start.BUSY) {
                    attempt = false;
                    logger.info(msg, "Result is being processed by another consumer, left pending. streamKey={}, redisId={}",
                            streamKey, sourceRedisId);
                    return;
                }
                if (state == StreamAttempt.Start.DONE) {
                    attempt = false;
                    if (batch != null) {
                        batch.done(msg);
                    } else {
                        queueManager.traceAck(streamKey, groupName, sourceRedisId, msg, false,
                                StreamAttempt.ackDone(streamKey, groupName, msg, streamRedis));
                    }
                    return;
                }
            }
            if (mayBeClaimed && StreamAttempt.entryGoneAfterBegin(streamKey, sourceRedisId, streamRedis)) {
                attempt = false;
                logger.info(msg, "Result already acked by another consumer, this copy dropped. streamKey={}, redisId={}",
                        streamKey, sourceRedisId);
                return;
            }
            String resultType = msg.getRedisStreamMessageType() != null
                    ? msg.getRedisStreamMessageType() : msg.getMessageType();
            CoreOutboundOutboxManager.Claim claim = preclaimed == null ? null : preclaimed.get(msg);
            if (claim == null && GmmsMessage.MSG_TYPE_SUBMIT_RESP.equalsIgnoreCase(resultType)) {
                claim = CoreOutboundOutboxManager.getInstance().claimResult(msg);
            }
            if (logger.isInfoEnabled()) {
                logger.info(msg, "[RESULT] type={} status={} ossid={} rssid={} split={} outMsgId={}{}", resultType,
                        msg.getStatusCode(), msg.getOSsID(), msg.getRSsID(), msg.getSplitStatus(), msg.getOutMsgID(),
                        claim == null ? "" : " outbox=" + claim);
            }
            if (claim == CoreOutboundOutboxManager.Claim.STALE) {
                // this outbound attempt already has its result (e.g. a submit_resp after the timeout): expected, INFO
                logger.info(msg, "[RESULT-DROPPED] late or duplicate submit result for an attempt that already has one");
                processed = true;
                if (attempt && batch != null) {
                    batch.finished(msg);
                } else if (attempt) {
                    queueManager.traceAck(streamKey, groupName, sourceRedisId, msg, false,
                            StreamAttempt.finish(streamKey, groupName, sourceRedisId));
                } else {
                    queueManager.ackById(streamKey, groupName, sourceRedisId, msg, false);
                }
                return;
            }
            if (!com.king.gmms.processor.CoreMessageProcessor.getInstance().handleOutboundResultInternal(msg)) {
                MetricsCollector.getInstance().incrementCounter(MetricsNames.counter(MetricsNames.COMPONENT_CONSUMER,
                        MetricsNames.FLOW_PROCESS, msg, MetricsNames.ACTION_FAIL));
                queueManager.logNack(streamKey, groupName, consumerName, msg, false, "core_rejected_outbound_result");
                return;
            }
            processed = true;
            if (GmmsMessage.MSG_TYPE_SUBMIT_RESP.equalsIgnoreCase(resultType)) {
                MetricsCollector.getInstance().incrementCounter(MetricsNames.ssid(
                        MetricsNames.STAGE_OUT_SUBMIT, msg, true, MetricsNames.ACTION_PROCESSED));
            } else if (GmmsMessage.MSG_TYPE_DELIVERY_REPORT_RESP.equalsIgnoreCase(resultType)) {
                MetricsCollector.getInstance().incrementCounter(MetricsNames.ssid(
                        MetricsNames.STAGE_OUT_DR, msg, false, MetricsNames.ACTION_PROCESSED));
            }
            if (attempt && batch != null) {
                batch.finished(msg);   // acked with the batch; _done written now or kept in memory (Batch.finished)
                return;
            }
            // with an attempt: _done first, then XACK+XDEL+DEL marker
            boolean acked = attempt ? StreamAttempt.finish(streamKey, groupName, sourceRedisId)
                    : queueManager.ackById(streamKey, groupName, sourceRedisId, msg, false);
            if (attempt) {
                queueManager.traceAck(streamKey, groupName, sourceRedisId, msg, false, acked);
            }
            if (!acked) {
                logger.warn(msg,
                        "Result stream ack failed after process success. streamKey={}, sourceRedisId={}, currentRedisId={}",
                        streamKey, sourceRedisId, msg == null ? null : msg.getRedisStreamID());
            }
        } catch (Exception e) {
            MetricsCollector.getInstance().incrementCounter(MetricsNames.counter(MetricsNames.COMPONENT_CONSUMER,
                    MetricsNames.FLOW_PROCESS, msg, MetricsNames.ACTION_FAIL));
            logger.error(msg, "Failed to process result in Core", e);
        } finally {
            if (attempt && !processed) {
                StreamAttempt.abandon();   // no-op once finish() ran
            }
            MetricsCollector.getInstance().recordTime(MetricsNames.consumer(MetricsNames.CONSUMER_RESULT),
                    System.nanoTime() - start);
        }
    }
}
