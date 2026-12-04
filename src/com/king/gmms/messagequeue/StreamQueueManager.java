package com.king.gmms.messagequeue;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Set;

import com.king.framework.SystemLogger;
import com.king.gmms.GmmsUtility;
import com.king.gmms.ha.SmppServerDrRouteResolver;
import com.king.gmms.metrics.MetricsCollector;
import com.king.gmms.metrics.MetricsNames;
import com.king.message.gmms.GmmsMessage;
import com.king.redis.RedisClient;
import com.king.redis.SerializableHandler;

import redis.clients.jedis.StreamEntryID;
import redis.clients.jedis.resps.StreamEntry;
import redis.clients.jedis.resps.StreamPendingSummary;
import redis.clients.jedis.resps.Tuple;

/**
 * V5.1 Redis Stream 队列管理器 (单例)
 * 负责分层 MQ 的生产与消费封装，已集成 Doorbell Pattern (信令门铃模式)
 * 
 * 修改说明：
 * 1. 彻底移除 raw jedis 调用，改为使用 RedisClient 的封装方法。
 * 2. 提供高层次的 Doorbell 交互接口 (popDoorbell, reRingDoorbell, isResponsibleForStream)。
 */
public class StreamQueueManager {
	private static final SystemLogger logger = SystemLogger.getSystemLogger(StreamQueueManager.class);
	private static final StreamQueueManager instance = new StreamQueueManager();

	private final RedisClient redisClient;

	// 队列名称模板
	public static final String STR_MT_PENDING_PREFIX = "stream:mt:pending:";
	public static final String STR_MT_ROUTED_PREFIX = "stream:mt:routed:";
	public static final String STR_HTTP_SUBMIT_PREFIX = "stream:http:submit:";
	public static final String STR_HTTP_DR_PREFIX = "stream:http:dr:";
	public static final String STR_MQM_SUBMIT_PREFIX = "stream:mqm:submit:";
	public static final String STR_MQM_REPORT_PREFIX = "stream:mqm:report:";
	public static final String STR_DR_PENDING_PREFIX = "stream:dr:pending:";
	public static final String STR_INBOUND_DR_PREFIX = "stream:core:inbound-dr:";
	
	public static final String STR_OUTBOUND_HTTP = "stream:outbound:http:tasks";
	public static final String STR_CORE_RESULTS = "stream:core:results";
	public static final String STR_CORE_HOLD_PREFIX = "stream:core:hold:";
	public static final String STR_DLQ_SUBMIT = "stream:dlq:submit";
	public static final String STR_DLQ_REPORT = "stream:dlq:report";

	// 全局活跃门铃 ZSet 键名
	public static final String ZSET_MT_PENDING_ACTIVE = "zset:mt:pending:active";
	public static final String ZSET_MT_ROUTED_ACTIVE = "zset:mt:routed:active";
	public static final String ZSET_HTTP_SUBMIT_ACTIVE = "zset:http:submit:active";
	public static final String ZSET_HTTP_DR_ACTIVE = "zset:http:dr:active";
	public static final String ZSET_MQM_SUBMIT_ACTIVE = "zset:mqm:submit:active";
	public static final String ZSET_MQM_REPORT_ACTIVE = "zset:mqm:report:active";
	public static final String ZSET_DR_PENDING_ACTIVE = "zset:dr:pending:active";
	public static final String ZSET_INBOUND_DR_ACTIVE = "zset:core:inbound-dr:active";
	/**
	 * Every stream key written on this Redis (a SET on each MQ Redis; the scripts that XADD also SADD here, only when the
	 * stream's doorbell is new: a stream with a doorbell is in it already, docs/减少每条消息Redis命令数设计.md 3.4). Listing the
	 * streams reads it instead of a SCAN of the whole keyspace (docs/Redis CPU瓶颈分析.md 5, item 3). Not "stream:..."
	 * so that no stream pattern matches it.
	 */
	public static final String STREAM_INDEX_KEY = "idx:streams";
	public static final String ZSET_CORE_RESULTS_ACTIVE = "zset:core:results:active";
	public static final String ZSET_CORE_HOLD_ACTIVE = "zset:core:hold:active";
	private static final StreamEntryID AUTOCLAIM_START_ID = new StreamEntryID("0-0");

	private StreamQueueManager() {
		this.redisClient = RedisClient.getInstance();
		if (isGlobalPELMonitorEnabled()) {
			startPELMonitor();
		}
		startBacklogMonitor();
	}

	public static StreamQueueManager getInstance() {
		return instance;
	}

	/**
	 * 【生产】Server 收到请求后路由到分片队列
	 */
	public boolean produceSubmitMessage(GmmsMessage msg) {
		stampIn(msg);
		int shardId = calculateShardId(msg);
		String key = STR_MT_PENDING_PREFIX + msg.getOSsID() + ":" + shardId;
		boolean produced = produce(key, msg, true);
		if (!produced) {
			logger.error(msg, "Failed to produce submit message. streamKey={}, shardId={}, osSid={}",
				key, shardId, msg == null ? -1 : msg.getOSsID());
		}
		return produced;
	}

	public int calculateShardId(GmmsMessage msg) {
		int totalShards = GmmsUtility.getInstance().getTotalShards();
		if (totalShards <= 1) return 0;
		String hashKey;
		if (msg.getSarMsgRefNum() != null && !msg.getSarMsgRefNum().isEmpty()) {
			hashKey = msg.getOSsID() + "_" + msg.getSenderAddress() + "_" + msg.getRecipientAddress() + "_" + msg.getSarMsgRefNum();
		} else {
			hashKey = msg.getOSsID() + "_" + msg.getSenderAddress() + "_" + msg.getRecipientAddress();
		}
		// the parts of a long message have the same key (sarMsgRefNum): one shard, one Core
		return ShardHash.of(msg.getOSsID(), hashKey, totalShards);
	}

	public int calculateOutboundShardId(GmmsMessage msg) {
		int totalShards = GmmsUtility.getInstance().getTotalShards();
		if (totalShards <= 1) return 0;
		String hashKey = msg.getRSsID() + "_" + msg.getSenderAddress() + "_" + msg.getRecipientAddress();
		return ShardHash.of(msg.getRSsID(), hashKey, totalShards);
	}

	public boolean produceSubmitRouted(GmmsMessage msg, String channelId) {
		return produceOnce(STR_MT_ROUTED_PREFIX + channelId, msg);
	}

	public boolean produceHttpSubmitMessage(GmmsMessage msg) {
		if (ChannelReleaseDispatcher.getInstance().holds(msg)) {
			return ChannelReleaseDispatcher.getInstance().offer(msg);
		}
		return produceOnce(httpSubmitKey(msg), msg);
	}

	private String httpSubmitKey(GmmsMessage msg) {
		int targetSsid = msg.getRSsID();
		int shardId = calculateHttpShardId(msg, targetSsid);
		return STR_HTTP_SUBMIT_PREFIX + targetSsid + ":" + shardId;
	}

	public boolean produceHttpDeliveryReport(GmmsMessage msg) {
		return produceDrOnce(httpDeliveryReportKey(msg), msg);
	}

	/** The stream:http:dr stream of a DR to an HTTP customer */
	public String httpDeliveryReportKey(GmmsMessage msg) {
		int targetSsid = msg.getOSsID() > 0 ? msg.getOSsID() : msg.getRSsID();
		int shardId = calculateHttpShardId(msg, targetSsid);
		return STR_HTTP_DR_PREFIX + targetSsid + ":" + shardId;
	}

	private int calculateHttpShardId(GmmsMessage msg, int targetSsid) {
		int totalShards = GmmsUtility.getInstance().getTotalShards();
		if (totalShards <= 1) return 0;
		String hashKey = targetSsid + "_" + msg.getSenderAddress() + "_" + msg.getRecipientAddress();
		return ShardHash.of(targetSsid, hashKey, totalShards);
	}

	public boolean produceMqmSubmitMessage(GmmsMessage msg) {
		int targetSsid = msg.getOSsID();
		int shardId = calculateMqmShardId(msg, targetSsid);
		String key = STR_MQM_SUBMIT_PREFIX + targetSsid + ":" + shardId;
		return produce(key, msg, true, mqmFenceFields());
	}

	public boolean produceMqmReportMessage(GmmsMessage msg) {
		int targetSsid = msg.getOSsID() > 0 ? msg.getOSsID() : msg.getRSsID();
		int shardId = calculateMqmShardId(msg, targetSsid);
		String key = STR_MQM_REPORT_PREFIX + targetSsid + ":" + shardId;
		return produce(key, msg, false, mqmFenceFields());
	}

	/** C-9: 解析 stream 条目的 fence 字段；缺失/非法返回 -1(消费方按"缺失=接受"容忍)。 */
	private static long parseStreamFence(String s) {
		if (s == null || s.length() == 0) {
			return -1L;
		}
		try {
			return Long.parseLong(s.trim());
		} catch (Exception e) {
			return -1L;
		}
	}

	/** C-9: 给 MQM 补偿消息盖上当前任期纪元(fence)；无有效任期则不盖(消费方按"缺失=接受"容忍)。 */
	private Map<String, String> mqmFenceFields() {
		long f = com.king.gmms.mqm.MqmActiveState.getFence();
		if (f < 0L) {
			return null;
		}
		Map<String, String> m = new HashMap<>(2);
		m.put("fence", String.valueOf(f));
		return m;
	}

	private int calculateMqmShardId(GmmsMessage msg, int targetSsid) {
		int totalShards = GmmsUtility.getInstance().getTotalShards();
		if (totalShards <= 1) return 0;
		String hashKey;
		if (msg.getSarMsgRefNum() != null && msg.getSarMsgRefNum().length() > 0) {
			hashKey = targetSsid + "_" + msg.getSenderAddress() + "_" + msg.getRecipientAddress() + "_" + msg.getSarMsgRefNum();
		} else {
			hashKey = targetSsid + "_" + msg.getSenderAddress() + "_" + msg.getRecipientAddress();
		}
		return ShardHash.of(targetSsid, hashKey, totalShards);
	}

	private int calculateDrShardId(GmmsMessage msg, int targetSsid) {
		int totalShards = GmmsUtility.getInstance().getTotalShards();
		if (totalShards <= 1 || msg == null) return 0;
		if (redisClient.reportMqCount() > 1 && isResultStreamSharded()) {
			// several report MQ masters: the shard of its result stream (resultStreamKey), so that the Server writes the
			// customer's result and acks the DR on one master in one Lua (docs/Redis多主分片设计.md 8.2)
			String id = !isBlank(msg.getMsgID()) ? msg.getMsgID() : msg.getInMsgID();
			if (!isBlank(id)) {
				return ShardHash.of(targetSsid, id, totalShards);
			}
		}
		String hashKey;
		if (!isBlank(msg.getMsgID())) {
			hashKey = targetSsid + "_" + msg.getMsgID();
		} else if (!isBlank(msg.getInMsgID()) || !isBlank(msg.getOutMsgID())) {
			hashKey = targetSsid + "_" + msg.getInMsgID() + "_" + msg.getOutMsgID();
		} else {
			hashKey = targetSsid + "_" + msg.getSenderAddress() + "_" + msg.getRecipientAddress();
		}
		return ShardHash.of(targetSsid, hashKey, totalShards);
	}

	public boolean produceDeliveryReport(GmmsMessage msg) {
		String key = getDrPendingQueue(msg);
		if (isBlank(key)) {
			logger.warn(msg, "Can not resolve SMPP server DR stream key.");
			return false;
		}
		return produceDrOnce(key, msg);
	}

	public boolean produceDeliveryReportToQueue(GmmsMessage msg, String key) {
		if (isBlank(key)) {
			logger.warn(msg, "Can not resolve SMPP server DR stream key.");
			return false;
		}
		return produceDrOnce(key, msg);
	}

	public boolean produceDeliveryReportToModule(GmmsMessage msg, String moduleName) {
		int targetSsid = msg == null ? -1 : msg.getOSsID();
		String key = STR_DR_PENDING_PREFIX + targetSsid;
		if (!isBlank(moduleName)) {
			key += ":" + moduleName;
			key += ":" + calculateDrShardId(msg, targetSsid);
		}
		return produceDrOnce(key, msg);
	}

	public boolean produceServerDeliveryMessage(GmmsMessage msg) {
		String key = getServerDeliveryQueue(msg);
		if (!StreamAttempt.once("delivery", String.valueOf(msg.getSplitStatus()))) {
			logger.info(msg, "MT redelivered, delivery part {} already produced", msg.getSplitStatus());
			return true;
		}
		return produce(key, msg, false);
	}

	public boolean produceInboundDeliveryReport(GmmsMessage msg) {
		stampIn(msg);
		String key = getInboundDrQueue(msg);
		return produce(key, msg, false);
	}

	/** stream field of a vendor DR written back by the MQM job: its original (serialized), read into GmmsMessage.attachedOriginal */
	public static final String ORIGINAL_FIELD = "original";

	/** a vendor DR the MQM job matched (early DR): written back with its original, so Core does not look it up again */
	public boolean produceInboundDeliveryReport(GmmsMessage msg, String original) {
		stampIn(msg);
		String key = getInboundDrQueue(msg);
		Map<String, String> extra = new HashMap<String, String>();
		if (original != null) {
			extra.put(ORIGINAL_FIELD, original);
		}
		return produce(key, msg, false, extra);
	}

	/** the time the message entered the gateway (an MT at the Server, a vendor DR at the Client), for e2e latencies */
	private static void stampIn(GmmsMessage msg) {
		if (msg != null && msg.getInTimeMs() <= 0) {
			msg.setInTimeMs(System.currentTimeMillis());
		}
	}

	/** the flow of a stream for its metrics, null for one not measured (hold) */
	static String metricFlow(String streamKey) {
		if (streamKey == null) {
			return null;
		}
		if (streamKey.startsWith(STR_MT_PENDING_PREFIX)) {
			return "server_to_core";
		} else if (streamKey.startsWith(STR_MT_ROUTED_PREFIX)) {
			return "core_to_client";
		} else if (streamKey.startsWith(STR_HTTP_SUBMIT_PREFIX)) {
			return "core_to_http_submit";
		} else if (streamKey.startsWith(STR_HTTP_DR_PREFIX)) {
			return "core_to_http_dr";
		} else if (streamKey.startsWith(STR_MQM_SUBMIT_PREFIX)) {
			return "mqm_to_core_submit";
		} else if (streamKey.startsWith(STR_MQM_REPORT_PREFIX)) {
			return "mqm_to_core_report";
		} else if (streamKey.startsWith(STR_DR_PENDING_PREFIX)) {
			return "core_to_server";
		} else if (streamKey.startsWith(STR_INBOUND_DR_PREFIX)) {
			return "client_to_core";
		} else if (isResultStream(streamKey)) {
			return "result_to_core";
		} else if (STR_OUTBOUND_HTTP.equals(streamKey)) {
			return "outbound_http";
		}
		return null;
	}

	private static void recordRedisOp(String op, long startNanos) {
		MetricsCollector.getInstance().recordTime(MetricsNames.metric(MetricsNames.TIMER_REDIS_OP, op), System.nanoTime() - startNanos);
	}

	/**
	 * 底层统一生产方法
	 */
	private boolean produce(String key, GmmsMessage msg, boolean isSubmitMq) {
		return produce(key, msg, isSubmitMq, null);
	}

	/** 带附加 stream 字段的生产(如 C-9 fencing 的 fence 字段)；extraFields 可为 null。 */
	private boolean produce(String key, GmmsMessage msg, boolean isSubmitMq, Map<String, String> extraFields) {
		try {
			if (isBlank(key)) {
				logStreamTrace("STREAM-PUT", key, null, null, null, msg, isSubmitMq,
						"result=fail reason=blank_stream_key");
				incrementStreamCounter(MetricsNames.FLOW_OUT, key, msg, MetricsNames.ACTION_WRITE_FAIL);
				return false;
			}
			if (isBackPressureBlocked(key, isSubmitMq)) {
				logStreamTrace("STREAM-PUT", key, null, null, null, msg, isSubmitMq,
						"result=fail reason=backpressure_blocked");
				incrementStreamCounter(MetricsNames.FLOW_OUT, key, msg, MetricsNames.ACTION_WRITE_FAIL);
				return false;
			}
			Map<String, String> body = new HashMap<>();
			body.put("body", SerializableHandler.convertGmmsMessage2RedisMessage(msg));
			if (extraFields != null && !extraFields.isEmpty()) {
				body.putAll(extraFields); // C-9: 附加 fence 等 stream 字段
			}

			String zsetKey = getDoorbellZSet(key);
			String msgId;
			long opStart = System.nanoTime();
			if (zsetKey != null) {
				// 阶段1: XADD+ZADD(doorbell) 合并为单段 Lua 原子写 —— 降一次 RTT，
				// 且根本不会产生"已写流未响铃"的孤儿(强化 C-4，无需写后回滚)。
				java.util.List<String> fv = new java.util.ArrayList<String>(body.size() * 2);
				for (Map.Entry<String, String> e : body.entrySet()) {
					fv.add(e.getKey());
					fv.add(e.getValue());
				}
				int batchSsid = StreamWriteBatcher.ssidOf(key);
				if (batchSsid >= 0 && StreamWriteBatcher.enabledFor(batchSsid)) {
					// with the writes of other threads to the same master, in one Lua (docs/减少每条消息Redis命令数设计.md 3.1)
					StreamWriteBatcher.Item item = new StreamWriteBatcher.Item(key, zsetKey, System.currentTimeMillis(), fv, null, null, null);
					StreamWriteBatcher.getInstance().write(redisClient.mq(key, isSubmitMq), item,
							StreamWriteBatcher.maxWaitMs(batchSsid), getStreamMaxLen(), isApproximateTrimming());
					msgId = item.id();
					if (msgId == null && item.error() != null) {
						logger.error("Batched write to stream " + key + " failed: " + item.error().getMessage());
					}
				} else {
					msgId = isSubmitMq
						? redisClient.xaddWithDoorbellSubmitMq(key, zsetKey, System.currentTimeMillis(), getStreamMaxLen(), isApproximateTrimming(), fv)
						: redisClient.xaddWithDoorbellReportMq(key, zsetKey, System.currentTimeMillis(), getStreamMaxLen(), isApproximateTrimming(), fv);
				}
			} else {
				// 无对应 doorbell zset 的流(理论上不到此)：退回普通 XADD。
				msgId = isSubmitMq
					? redisClient.xaddToSubmitMq(key, body, getStreamMaxLen(), isApproximateTrimming())
					: redisClient.xaddToReportMq(key, body, getStreamMaxLen(), isApproximateTrimming());
			}
			recordRedisOp("xadd", opStart);

			if (msgId != null) {
				msg.setRedisStreamID(msgId);
				incrementStreamCounter(MetricsNames.FLOW_OUT, key, msg, MetricsNames.ACTION_WRITE_OK);
				logStreamTrace("STREAM-PUT", key, null, null, msgId, msg, isSubmitMq,
						"zset=" + zsetKey + " result=ok");
			} else {
				// Lua 原子写：失败即未写流也未响铃，无孤儿、无需回滚。
				logStreamTrace("STREAM-PUT", key, null, null, null, msg, isSubmitMq,
						"zset=" + zsetKey + " result=fail reason=atomic_write_failed");
				incrementStreamCounter(MetricsNames.FLOW_OUT, key, msg, MetricsNames.ACTION_WRITE_FAIL);
			}
			return msgId != null;
		} catch (Exception e) {
			logStreamTrace("STREAM-PUT", key, null, null, null, msg, isSubmitMq,
					"result=fail reason=exception:" + e.getClass().getSimpleName());
			logger.error("Produce to stream " + key + " failed", e);
			incrementStreamCounter(MetricsNames.FLOW_OUT, key, msg, MetricsNames.ACTION_WRITE_FAIL);
			return false;
		}
	}

	// KEYS: 1 result stream, 2 its doorbell, 3 DR source stream
	// ARGV: 1 maxLen, 2 '~'|'', 3 nowMs, 4 body, 5 group, 6 source id
	private static final String RESULT_AND_ACK_LUA =
			"local args = {KEYS[1], 'MAXLEN'} "
			+ "if ARGV[2] == '~' then args[#args+1] = '~' end "
			+ "args[#args+1] = ARGV[1] args[#args+1] = '*' args[#args+1] = 'body' args[#args+1] = ARGV[4] "
			+ "local id = redis.call('XADD', unpack(args)) "
			+ "if redis.call('ZADD', KEYS[2], 'NX', ARGV[3], KEYS[1]) == 1 then redis.call('SADD', '" + STREAM_INDEX_KEY + "', KEYS[1]) end "
			+ "local acked = redis.call('XACK', KEYS[3], ARGV[5], ARGV[6]) "
			+ "if acked > 0 then redis.call('XDEL', KEYS[3], ARGV[6]) end "
			+ "return {id, acked}";

	/**
	 * Server DR: write the customer's result (deliver_sm_resp or timeout) to Core and ack the DR's
	 * own stream entry in one Lua (both streams are on the report MQ): one round trip instead of
	 * two, and the entry is never acked without its result. false = nothing written, nothing acked.
	 */
	public boolean produceResultAndAck(GmmsMessage msg, String drStream, String group, String drRedisId) {
		String key = resultStreamKey(msg);
		String zsetKey = getDoorbellZSet(key);
		try {
			if (zsetKey == null || isBackPressureBlocked(key, false)
					|| redisClient.reportMq(key) != redisClient.reportMq(drStream)) {
				// unusual: the two separate steps (produce reports a blocked stream itself; with several report MQ
				// masters the two streams are on one master, docs/Redis多主分片设计.md 8.2, unless their shards differ)
				if (!produce(key, msg, false)) {
					return false;
				}
				ackById(drStream, group, drRedisId, msg, false);
				return true;
			}
			long opStart = System.nanoTime();
			String id;
			boolean acked;
			int batchSsid = StreamWriteBatcher.ssidOf(key);
			if (batchSsid >= 0 && StreamWriteBatcher.enabledFor(batchSsid)) {
				// the result and the ack of its DR still in one Lua, with the writes of other threads (design 3.1)
				StreamWriteBatcher.Item item = new StreamWriteBatcher.Item(key, zsetKey, System.currentTimeMillis(),
						Arrays.asList("body", SerializableHandler.convertGmmsMessage2RedisMessage(msg)), drStream, group, drRedisId);
				StreamWriteBatcher.getInstance().write(redisClient.reportMq(key), item, StreamWriteBatcher.maxWaitMs(batchSsid),
						getStreamMaxLen(), isApproximateTrimming());
				recordRedisOp("lua", opStart);
				if (item.id() == null) {
					throw item.error() != null ? item.error() : new IllegalStateException("batched write failed");
				}
				id = item.id();
				acked = item.acked() > 0;
			} else {
				List<?> r = (List<?>) redisClient.reportMq(key).evalScript(RESULT_AND_ACK_LUA,
						Arrays.asList(key, zsetKey, drStream),
						Arrays.asList(String.valueOf(getStreamMaxLen()), isApproximateTrimming() ? "~" : "",
								String.valueOf(System.currentTimeMillis()),
								SerializableHandler.convertGmmsMessage2RedisMessage(msg), group, drRedisId));
				recordRedisOp("lua", opStart);
				id = String.valueOf(r.get(0));
				acked = r.get(1) instanceof Long && (Long) r.get(1) > 0;
			}
			msg.setRedisStreamID(id);
			incrementStreamCounter(MetricsNames.FLOW_OUT, key, msg, MetricsNames.ACTION_WRITE_OK);
			logStreamTrace("STREAM-PUT", key, null, null, id, msg, false, "zset=" + zsetKey + " result=ok");
			incrementStreamCounter(MetricsNames.FLOW_IN, drStream, msg,
					acked ? MetricsNames.ACTION_ACK : MetricsNames.ACTION_ACK_FAIL);
			logStreamTrace("STREAM-ACK", drStream, group, null, drRedisId, msg, false,
					acked ? "result=ok with_result=" + id : "result=ack_returned_zero with_result=" + id);
			return true;
		} catch (Exception e) {
			logStreamTrace("STREAM-PUT", key, null, null, null, msg, false,
					"result=fail reason=exception:" + e.getClass().getSimpleName());
			logger.error("Produce result and ack " + drStream + " failed", e);
			incrementStreamCounter(MetricsNames.FLOW_OUT, key, msg, MetricsNames.ACTION_WRITE_FAIL);
			return false;
		}
	}

	// KEYS: 1 stream, 2 doorbell, 3 marker|'', 4 outbox|'', 5 outboxZset|'', 6 outboxMeta|'', 7 (optional) a copy of the
	// marker on this master, only read: a routed MT written with its batch (produceRoutedBatch) recorded its part there
	// ARGV: 1 maxLen, 2 '~'|'', 3 nowMs, 4 partField, 5 body, 6 outboxTtl, 7 outboxFirstCheck,
	//       8 flag count n (pairs), 9.. n field,value pairs
	private static final String PRODUCE_ONCE_LUA =
			"local m = KEYS[3] "
			+ "if m ~= '' then "
			+ "  local done = redis.call('HGET', m, ARGV[4]) "
			+ "  if done then return {'DUP', done} end "
			+ "end "
			+ "if KEYS[7] and KEYS[7] ~= '' then "
			+ "  local done = redis.call('HGET', KEYS[7], ARGV[4]) "
			+ "  if done then return {'DUP', done} end "
			+ "end "
			+ "local args = {KEYS[1], 'MAXLEN'} "
			+ "if ARGV[2] == '~' then args[#args+1] = '~' end "
			+ "args[#args+1] = ARGV[1] args[#args+1] = '*' args[#args+1] = 'body' args[#args+1] = ARGV[5] "
			+ "local id = redis.call('XADD', unpack(args)) "
			+ "if redis.call('ZADD', KEYS[2], 'NX', ARGV[3], KEYS[1]) == 1 then redis.call('SADD', '" + STREAM_INDEX_KEY + "', KEYS[1]) end "
			+ "if KEYS[4] ~= '' then "
			+ "  redis.call('SETEX', KEYS[4], ARGV[6], ARGV[5]) "
			+ "  redis.call('ZADD', KEYS[5], ARGV[7], KEYS[4]) "
			+ "  redis.call('SETEX', KEYS[6], ARGV[6], KEYS[1] .. '\\n' .. id .. '\\n' .. ARGV[3]) "
			+ "end "
			+ "if m ~= '' then "
			+ "  redis.call('HSET', m, ARGV[4], id) "
			+ "  local n = tonumber(ARGV[8]) "
			+ "  if n > 0 then redis.call('HSET', m, unpack(ARGV, 9, 8 + 2 * n)) end "
			+ "end "
			+ "return {'OK', id}";

	/** Outbound MT part (routed, HTTP submit, hold) on the submit MQ, once per part and attempt. */
	private boolean produceOnce(String key, GmmsMessage msg) {
		return produceOnce(key, msg, true, StreamAttempt.partField(msg.getSplitStatus()));
	}

	/**
	 * DR to a customer stream (stream:dr:pending, stream:http:dr) on the report MQ, once per
	 * attempt for the same stream, part and status. Outside an attempt: a plain produce.
	 */
	private boolean produceDrOnce(String key, GmmsMessage msg) {
		if (StreamAttempt.current() == null) {
			return produce(key, msg, false);
		}
		// the DRs a long SMS is split back into (CsmUtility.splitCsmDr, one per segment the customer sent) differ only
		// by their segment: without it each after the first counts as produced already and is never sent
		int segment = msg.getSarSegmentSeqNum();
		return produceOnce(key, msg, false, "dr:" + key + ":" + msg.getSplitStatus() + ":" + msg.getStatusCode()
				+ (segment > 0 ? ":" + segment : ""));
	}

	// ---------------------------------------------------------------- the customer DRs of a batch of vendor DRs
	// (docs/DR消费减少Redis往返设计.md 3.4): written with one Lua per report master before the batch ack

	/** Gets the result of a DR written with its batch: what the caller did after a produce, run then. */
	public interface DrProduceTail {
		void produced(boolean ok);
	}

	private static final class DeferredDr {
		final String key, field, body, marker;
		final boolean copy;
		final List<String> flags;
		final GmmsMessage msg;
		final DrProduceTail tail;

		DeferredDr(String key, String field, String body, String marker, boolean copy, List<String> flags, GmmsMessage msg,
				DrProduceTail tail) {
			this.key = key;
			this.field = field;
			this.body = body;
			this.marker = marker;
			this.copy = copy;
			this.flags = flags;
			this.msg = msg;
			this.tail = tail;
		}
	}

	private static final class DrBatch {
		final List<DeferredDr> entry = new ArrayList<DeferredDr>();
		final List<DeferredDr> committed = new ArrayList<DeferredDr>();
		String entryId;
		// source entry id -> the copies of its marker written with its DRs, deleted once it is acked
		final Map<String, List<Object[]>> copies = new HashMap<String, List<Object[]>>();
	}

	private static final ThreadLocal<DrBatch> drBatch = new ThreadLocal<DrBatch>();
	private static final String DR_MARKER_COPY_SUFFIX = ":dr";

	// KEYS: per DR stream, doorbell, marker (the entry's own on this master, else its copy here)
	// ARGV: 1 maxLen, 2 '~'|'', 3 nowMs, 4 copy TTL; per DR: field, body, '1' (copy) | '0', flag count n, n field,value pairs
	// Per DR 'OK', id or 'DUP', id (written by an earlier attempt), as PRODUCE_ONCE_LUA without the outbox.
	private static final String PRODUCE_DR_BATCH_LUA =
			"local out = {} local a = 5 "
			+ "for i = 1, #KEYS, 3 do "
			+ "  local s, d, m = KEYS[i], KEYS[i + 1], KEYS[i + 2] "
			+ "  local f, body, copy, n = ARGV[a], ARGV[a + 1], ARGV[a + 2], tonumber(ARGV[a + 3]) "
			+ "  a = a + 4 "
			+ "  local done = redis.call('HGET', m, f) "
			+ "  if done then out[#out + 1] = 'DUP' out[#out + 1] = done "
			+ "  else "
			+ "    local id "
			+ "    if ARGV[2] == '~' then id = redis.call('XADD', s, 'MAXLEN', '~', ARGV[1], '*', 'body', body) "
			+ "    else id = redis.call('XADD', s, 'MAXLEN', ARGV[1], '*', 'body', body) end "
			+ "    if redis.call('ZADD', d, 'NX', ARGV[3], s) == 1 then redis.call('SADD', '" + STREAM_INDEX_KEY + "', s) end "
			+ "    redis.call('HSET', m, f, id) "
			+ "    if n > 0 then redis.call('HSET', m, unpack(ARGV, a, a + 2 * n - 1)) end "
			+ "    if copy == '1' then redis.call('EXPIRE', m, tonumber(ARGV[4])) end "
			+ "    out[#out + 1] = 'OK' out[#out + 1] = id "
			+ "  end "
			+ "  a = a + 2 * n "
			+ "end "
			+ "return out";

	/** CoreInboundDrBatchProduce (default true): the customer DRs of a batch of vendor DRs written together */
	public static boolean drBatchProduceEnabled() {
		return !"false".equalsIgnoreCase(GmmsUtility.getInstance().getCommonProperty("CoreInboundDrBatchProduce", "true").trim());
	}

	/** The vendor DR consumer starts a batch on this thread; its entries are begun, committed or discarded one by one. */
	public static void beginDrBatch() {
		drBatch.set(new DrBatch());
	}

	public static void beginDrEntry(String sourceRedisId) {
		DrBatch b = drBatch.get();
		if (b != null) {
			b.entry.clear();
			b.entryId = sourceRedisId;
		}
	}

	/** The entry is processed: its DRs are written with the batch. */
	public static void commitDrEntry() {
		DrBatch b = drBatch.get();
		if (b != null) {
			b.committed.addAll(b.entry);
			for (DeferredDr d : b.entry) {
				if (d.copy) {
					List<Object[]> l = b.copies.get(b.entryId);
					if (l == null) {
						l = new ArrayList<Object[]>();
						b.copies.put(b.entryId, l);
					}
					l.add(new Object[] { RedisClient.getInstance().reportMq(d.key), d.marker });
				}
			}
			b.entry.clear();
			b.entryId = null;
		}
	}

	/** The entry is not processed (left pending for a redelivery): its DRs are not written. */
	public static void discardDrEntry() {
		DrBatch b = drBatch.get();
		if (b != null) {
			b.entry.clear();
			b.entryId = null;
		}
	}

	/**
	 * Inside an entry of a batch (beginDrEntry): the DR is written with the batch, before its ack ({@link #flushDrBatch}),
	 * and tail runs then with the result; true. False when it is not deferred: produce it as usual. Like produceDrOnce:
	 * once per attempt and stream, part, status and segment; the field written in the same Lua as the XADD, on the
	 * entry's marker when the stream is on its master, else on a copy of it there (deleted after the ack).
	 */
	public boolean deferDeliveryReport(String key, GmmsMessage msg, DrProduceTail tail) {
		DrBatch b = drBatch.get();
		String marker = StreamAttempt.currentMarker();
		if (b == null || b.entryId == null || marker == null || isBlank(key) || tail == null) {
			return false;
		}
		int segment = msg.getSarSegmentSeqNum();
		String field = "dr:" + key + ":" + msg.getSplitStatus() + ":" + msg.getStatusCode() + (segment > 0 ? ":" + segment : "");
		String done = StreamAttempt.produced(field);
		if (done != null) {
			msg.setRedisStreamID(done);
			logger.info(msg, "Redelivered, {} already produced to {} as {}", field, key, done);
			tail.produced(true);
			return true;
		}
		if (CoreOutboundOutboxManager.getInstance().outboxWrite(msg, key) != null || isBackPressureBlocked(key, false)) {
			return false;   // as produceDrOnce: an outbox entry or the back pressure answer
		}
		com.king.redis.RedisConnection target = redisClient.reportMq(key);
		boolean copy = target != StreamAttempt.currentRedis();
		List<String> flags = copy ? new ArrayList<String>() : StreamAttempt.pendingFlags();
		String body = SerializableHandler.convertGmmsMessage2RedisMessage(msg);
		b.entry.add(new DeferredDr(key, field, body, copy ? marker + DR_MARKER_COPY_SUFFIX : marker, copy, flags, msg, tail));
		// written by the batch Lua; recorded now so the same DR is not deferred twice in this attempt
		StreamAttempt.produced(field, "batch", flags);
		return true;
	}

	/** Writes the batch's DRs, one Lua per report master (one retry, the Lua is idempotent), and runs their tails. */
	public void flushDrBatch() {
		DrBatch b = drBatch.get();
		if (b == null || b.committed.isEmpty()) {
			return;
		}
		Map<com.king.redis.RedisConnection, List<DeferredDr>> byMaster = new java.util.LinkedHashMap<com.king.redis.RedisConnection, List<DeferredDr>>();
		for (DeferredDr d : b.committed) {
			com.king.redis.RedisConnection r = redisClient.reportMq(d.key);
			List<DeferredDr> l = byMaster.get(r);
			if (l == null) {
				l = new ArrayList<DeferredDr>();
				byMaster.put(r, l);
			}
			l.add(d);
		}
		b.committed.clear();
		for (Map.Entry<com.king.redis.RedisConnection, List<DeferredDr>> e : byMaster.entrySet()) {
			List<DeferredDr> l = e.getValue();
			List<?> r = null;
			for (int tries = 0; r == null && tries < 2; tries++) {
				try {
					r = produceDrBatch(e.getKey(), l);
				} catch (Exception ex) {
					logger.error("Produce of " + l.size() + " DRs of a batch failed" + (tries == 0 ? ", tried again" : ""), ex);
				}
			}
			for (int i = 0; i < l.size(); i++) {
				DeferredDr d = l.get(i);
				boolean ok = r != null && 2 * i + 1 < r.size();
				if (ok) {
					String id = String.valueOf(r.get(2 * i + 1));
					d.msg.setRedisStreamID(id);
					if ("DUP".equals(String.valueOf(r.get(2 * i)))) {
						logger.info(d.msg, "{} already produced to {} as {}, not produced again", d.field, d.key, id);
					} else {
						incrementStreamCounter(MetricsNames.FLOW_OUT, d.key, d.msg, MetricsNames.ACTION_WRITE_OK);
						logStreamTrace("STREAM-PUT", d.key, null, null, id, d.msg, false,
								"zset=" + getDoorbellZSet(d.key) + " batch=" + l.size() + " result=ok");
					}
				} else {
					logStreamTrace("STREAM-PUT", d.key, null, null, null, d.msg, false, "result=fail reason=batch_produce");
					incrementStreamCounter(MetricsNames.FLOW_OUT, d.key, d.msg, MetricsNames.ACTION_WRITE_FAIL);
				}
				try {
					d.tail.produced(ok);
				} catch (Exception ex) {
					logger.error(d.msg, "After the DR produce of a batch failed", ex);
				}
			}
		}
	}

	private List<?> produceDrBatch(com.king.redis.RedisConnection redis, List<DeferredDr> l) {
		List<String> keys = new ArrayList<String>(l.size() * 3);
		List<String> args = new ArrayList<String>(4 + l.size() * 4);
		args.add(String.valueOf(getStreamMaxLen()));
		args.add(isApproximateTrimming() ? "~" : "");
		args.add(String.valueOf(System.currentTimeMillis()));
		args.add(String.valueOf(StreamAttempt.markerTtlSeconds()));
		for (DeferredDr d : l) {
			keys.add(d.key);
			keys.add(getDoorbellZSet(d.key));
			keys.add(d.marker);
			args.add(d.field);
			args.add(d.body);
			args.add(d.copy ? "1" : "0");
			args.add(String.valueOf(d.flags.size() / 2));
			args.addAll(d.flags);
		}
		long opStart = System.nanoTime();
		List<?> r = (List<?>) redis.evalScript(PRODUCE_DR_BATCH_LUA, keys, args);
		recordRedisOp("lua", opStart);
		return r;
	}

	/**
	 * After the batch ack: the marker copies of the acked entries deleted, one Lua per master; those of the others
	 * stay for their redelivery (CoreMtMarkerTtlSeconds). Ends the batch on this thread.
	 */
	public static void endDrBatch(Set<String> ackedIds) {
		DrBatch b = drBatch.get();
		drBatch.remove();
		if (b == null || b.copies.isEmpty() || ackedIds == null || ackedIds.isEmpty()) {
			return;
		}
		Map<com.king.redis.RedisConnection, List<String>> byMaster = new java.util.LinkedHashMap<com.king.redis.RedisConnection, List<String>>();
		for (Map.Entry<String, List<Object[]>> e : b.copies.entrySet()) {
			if (!ackedIds.contains(e.getKey())) {
				continue;
			}
			for (Object[] c : e.getValue()) {
				List<String> l = byMaster.get(c[0]);
				if (l == null) {
					l = new ArrayList<String>();
					byMaster.put((com.king.redis.RedisConnection) c[0], l);
				}
				l.add((String) c[1]);
			}
		}
		for (Map.Entry<com.king.redis.RedisConnection, List<String>> e : byMaster.entrySet()) {
			try {
				e.getKey().evalScript(DELETE_KEYS_LUA, e.getValue(), java.util.Collections.<String>emptyList());
			} catch (Exception ex) {
				// they expire by CoreMtMarkerTtlSeconds
				logger.warn("Delete of {} DR marker copies failed: {}", e.getValue().size(), ex.getMessage());
			}
		}
	}

	private static final String DELETE_KEYS_LUA = "for i = 1, #KEYS do redis.call('DEL', KEYS[i]) end return #KEYS";

	// ---------------------------------------------------------------- the routed MTs of a batch of MTs
	// (docs/减少每条消息Redis命令数设计.md 3.2): written with one Lua per submit master before the batch ack

	private static final class DeferredRouted {
		final String key, field, body, marker;
		final boolean copy;
		final List<String> flags;
		final CoreOutboundOutboxManager.OutboxWrite outbox;
		final GmmsMessage msg;
		final String entryId;

		DeferredRouted(String key, String field, String body, String marker, boolean copy, List<String> flags,
				CoreOutboundOutboxManager.OutboxWrite outbox, GmmsMessage msg, String entryId) {
			this.key = key;
			this.field = field;
			this.body = body;
			this.marker = marker;
			this.copy = copy;
			this.flags = flags;
			this.outbox = outbox;
			this.msg = msg;
			this.entryId = entryId;
		}
	}

	private static final class RoutedBatch {
		String entryId;
		final List<DeferredRouted> entry = new ArrayList<DeferredRouted>();
		final List<DeferredRouted> committed = new ArrayList<DeferredRouted>();
		/** source entry id -> the copies of its marker written with its MTs ({master, key}), deleted once it is acked */
		final Map<String, List<Object[]>> copies = new HashMap<String, List<Object[]>>();
	}

	private static final ThreadLocal<RoutedBatch> routedBatch = new ThreadLocal<RoutedBatch>();
	static final String ROUTED_MARKER_COPY_SUFFIX = ":mt";

	// KEYS per MT: stream, doorbell, marker (the entry's own on this master, else its copy here), outbox, outbox zset,
	// outbox meta ('' without an outbox). ARGV: 1 maxLen, 2 '~'|'', 3 nowMs, 4 copy TTL; per MT: field, body, '1' (copy)
	// | '0', outbox TTL, outbox first check, flag count n, n field,value pairs. Per MT 'OK', id or 'DUP', id: PRODUCE_ONCE_LUA
	// for each, the copy of the marker with an expiry
	private static final String PRODUCE_ROUTED_BATCH_LUA =
			"local out = {} local a = 5 "
			+ "for i = 1, #KEYS, 6 do "
			+ "  local s, d, m, ob, oz, om = KEYS[i], KEYS[i + 1], KEYS[i + 2], KEYS[i + 3], KEYS[i + 4], KEYS[i + 5] "
			+ "  local f, body, copy, ottl, ofirst, n = ARGV[a], ARGV[a + 1], ARGV[a + 2], ARGV[a + 3], ARGV[a + 4], tonumber(ARGV[a + 5]) "
			+ "  a = a + 6 "
			+ "  local done = redis.call('HGET', m, f) "
			+ "  if done then out[#out + 1] = 'DUP' out[#out + 1] = done "
			+ "  else "
			+ "    local id "
			+ "    if ARGV[2] == '~' then id = redis.call('XADD', s, 'MAXLEN', '~', ARGV[1], '*', 'body', body) "
			+ "    else id = redis.call('XADD', s, 'MAXLEN', ARGV[1], '*', 'body', body) end "
			+ "    if redis.call('ZADD', d, 'NX', ARGV[3], s) == 1 then redis.call('SADD', '" + STREAM_INDEX_KEY + "', s) end "
			+ "    if ob ~= '' then "
			+ "      redis.call('SETEX', ob, ottl, body) "
			+ "      redis.call('ZADD', oz, ofirst, ob) "
			+ "      redis.call('SETEX', om, ottl, s .. '\\n' .. id .. '\\n' .. ARGV[3]) "
			+ "    end "
			+ "    redis.call('HSET', m, f, id) "
			+ "    if n > 0 then redis.call('HSET', m, unpack(ARGV, a, a + 2 * n - 1)) end "
			+ "    if copy == '1' then redis.call('EXPIRE', m, tonumber(ARGV[4])) end "
			+ "    out[#out + 1] = 'OK' out[#out + 1] = id "
			+ "  end "
			+ "  a = a + 2 * n "
			+ "end "
			+ "return out";

	/** CoreRoutedBatchProduce (default true): the MTs a batch of MTs routes to stream:mt:routed written together */
	public static boolean routedBatchProduceEnabled() {
		return !"false".equalsIgnoreCase(GmmsUtility.getInstance().getCommonProperty("CoreRoutedBatchProduce", "true").trim());
	}

	/** The MT consumer starts a batch on this thread; its entries are begun, committed or discarded one by one. */
	public static void beginRoutedBatch() {
		routedBatch.set(new RoutedBatch());
	}

	public static void beginRoutedEntry(String sourceRedisId) {
		RoutedBatch b = routedBatch.get();
		if (b != null) {
			b.entry.clear();
			b.entryId = sourceRedisId;
		}
	}

	/** The entry is processed: its MTs are written with the batch. */
	public static void commitRoutedEntry() {
		RoutedBatch b = routedBatch.get();
		if (b != null) {
			b.committed.addAll(b.entry);
			b.entry.clear();
			b.entryId = null;
		}
	}

	/** The entry is not processed (left pending for a redelivery): its MTs are not written. */
	public static void discardRoutedEntry() {
		RoutedBatch b = routedBatch.get();
		if (b != null) {
			b.entry.clear();
			b.entryId = null;
		}
	}

	/**
	 * Inside an entry of a batch (beginRoutedEntry): the routed MT part is written with the batch, before its ack
	 * ({@link #flushRoutedBatch}); true. The part field and the outbox in the same Lua as the XADD, as produceOnce:
	 * on the entry's marker when the stream is on its master, else on a copy of the marker there (read by produceOnce
	 * on a redelivery, deleted after the ack), so no second round trip records the part.
	 */
	private boolean deferRouted(String key, GmmsMessage msg, String partField) {
		RoutedBatch b = routedBatch.get();
		String marker = StreamAttempt.currentMarker();
		if (b == null || b.entryId == null || marker == null) {
			return false;
		}
		com.king.redis.RedisConnection target = redisClient.mq(key, true);
		boolean copy = target != StreamAttempt.currentRedis();
		List<String> flags = copy ? new ArrayList<String>() : StreamAttempt.pendingFlags();
		CoreOutboundOutboxManager.OutboxWrite outbox = CoreOutboundOutboxManager.getInstance().outboxWrite(msg, key);
		String body = SerializableHandler.convertGmmsMessage2RedisMessage(msg);
		b.entry.add(new DeferredRouted(key, partField, body, copy ? marker + ROUTED_MARKER_COPY_SUFFIX : marker, copy, flags,
				outbox, msg, b.entryId));
		// written by the batch Lua; recorded now so the same part is not deferred twice in this attempt
		StreamAttempt.produced(partField, "batch", flags);
		return true;
	}

	/**
	 * Writes the batch's routed MTs, one Lua per submit master (one retry: the Lua is idempotent). Returns the source
	 * entry ids with a part not written: the consumer leaves them pending (not acked), their redelivery writes it.
	 */
	public Set<String> flushRoutedBatch() {
		Set<String> failed = new java.util.HashSet<String>();
		RoutedBatch b = routedBatch.get();
		if (b == null || b.committed.isEmpty()) {
			return failed;
		}
		Map<com.king.redis.RedisConnection, List<DeferredRouted>> byMaster = new java.util.LinkedHashMap<com.king.redis.RedisConnection, List<DeferredRouted>>();
		for (DeferredRouted d : b.committed) {
			byMaster.computeIfAbsent(redisClient.mq(d.key, true), k -> new ArrayList<DeferredRouted>()).add(d);
		}
		b.committed.clear();
		for (Map.Entry<com.king.redis.RedisConnection, List<DeferredRouted>> e : byMaster.entrySet()) {
			List<DeferredRouted> l = e.getValue();
			List<?> r = null;
			for (int tries = 0; r == null && tries < 2; tries++) {
				try {
					r = produceRoutedBatch(e.getKey(), l);
				} catch (Exception ex) {
					logger.error("Produce of " + l.size() + " routed MTs of a batch failed" + (tries == 0 ? ", tried again" : ""), ex);
				}
			}
			for (int i = 0; i < l.size(); i++) {
				DeferredRouted d = l.get(i);
				if (r != null && 2 * i + 1 < r.size()) {
					String id = String.valueOf(r.get(2 * i + 1));
					d.msg.setRedisStreamID(id);
					if (d.copy) {
						b.copies.computeIfAbsent(d.entryId, k -> new ArrayList<Object[]>()).add(new Object[] { e.getKey(), d.marker });
					}
					if ("DUP".equals(String.valueOf(r.get(2 * i)))) {
						logger.info(d.msg, "{} already produced to {} as {}, not produced again", d.field, d.key, id);
					} else {
						incrementStreamCounter(MetricsNames.FLOW_OUT, d.key, d.msg, MetricsNames.ACTION_WRITE_OK);
						logStreamTrace("STREAM-PUT", d.key, null, null, id, d.msg, true, "zset=" + getDoorbellZSet(d.key)
								+ " outbox=" + (d.outbox == null ? "-" : d.outbox.key) + " batch=" + l.size() + " result=ok");
					}
				} else {
					failed.add(d.entryId);
					logStreamTrace("STREAM-PUT", d.key, null, null, null, d.msg, true, "result=fail reason=batch_produce");
					incrementStreamCounter(MetricsNames.FLOW_OUT, d.key, d.msg, MetricsNames.ACTION_WRITE_FAIL);
					logger.warn(d.msg, "Routed MT of a batch not written, its entry left pending for a redelivery. stream={}", d.key);
				}
			}
		}
		return failed;
	}

	private List<?> produceRoutedBatch(com.king.redis.RedisConnection redis, List<DeferredRouted> l) {
		List<String> keys = new ArrayList<String>(l.size() * 6);
		List<String> args = new ArrayList<String>(4 + l.size() * 6);
		args.add(String.valueOf(getStreamMaxLen()));
		args.add(isApproximateTrimming() ? "~" : "");
		args.add(String.valueOf(System.currentTimeMillis()));
		args.add(String.valueOf(StreamAttempt.markerTtlSeconds()));
		for (DeferredRouted d : l) {
			keys.add(d.key);
			keys.add(getDoorbellZSet(d.key));
			keys.add(d.marker);
			keys.add(d.outbox == null ? "" : d.outbox.key);
			keys.add(d.outbox == null ? "" : d.outbox.zset);
			keys.add(d.outbox == null ? "" : d.outbox.metaKey);
			args.add(d.field);
			args.add(d.body);
			args.add(d.copy ? "1" : "0");
			args.add(String.valueOf(d.outbox == null ? 0 : d.outbox.ttlSeconds));
			args.add(String.valueOf(d.outbox == null ? 0 : d.outbox.firstCheckAt));
			args.add(String.valueOf(d.flags.size() / 2));
			args.addAll(d.flags);
		}
		long opStart = System.nanoTime();
		List<?> r = (List<?>) redis.evalScript(PRODUCE_ROUTED_BATCH_LUA, keys, args);
		recordRedisOp("xadd", opStart);   // a stream write, as produceOnce's: redis.op.xadd
		return r;
	}

	/**
	 * After the batch ack: the marker copies of the acked entries deleted, one Lua per master; those of the others stay
	 * for their redelivery (CoreMtMarkerTtlSeconds). Ends the batch on this thread.
	 */
	public static void endRoutedBatch(Set<String> ackedIds) {
		RoutedBatch b = routedBatch.get();
		routedBatch.remove();
		if (b == null || b.copies.isEmpty() || ackedIds == null || ackedIds.isEmpty()) {
			return;
		}
		Map<com.king.redis.RedisConnection, List<String>> byMaster = new java.util.LinkedHashMap<com.king.redis.RedisConnection, List<String>>();
		for (Map.Entry<String, List<Object[]>> e : b.copies.entrySet()) {
			if (!ackedIds.contains(e.getKey())) {
				continue;
			}
			for (Object[] c : e.getValue()) {
				byMaster.computeIfAbsent((com.king.redis.RedisConnection) c[0], k -> new ArrayList<String>()).add((String) c[1]);
			}
		}
		for (Map.Entry<com.king.redis.RedisConnection, List<String>> e : byMaster.entrySet()) {
			try {
				e.getKey().evalScript(DELETE_KEYS_LUA, e.getValue(), java.util.Collections.<String>emptyList());
			} catch (Exception ex) {
				logger.warn("Delete of {} MT marker copies failed: {}", e.getValue().size(), ex.getMessage());
			}
		}
	}

	/**
	 * Produce to a stream: XADD + doorbell, plus the outbox entry (routed SMPP) and, inside a
	 * {@link StreamAttempt} whose marker is on the same Redis, partField and the pending
	 * side-effect flags, all in one Lua. Something an earlier attempt already produced under
	 * partField is not produced again. With the marker on the other Redis the produce is
	 * recorded afterwards and persisted with the attempt's next flush.
	 */
	private boolean produceOnce(String key, GmmsMessage msg, boolean isSubmitMq, String partField) {
		String done = StreamAttempt.produced(partField);
		if (done != null) {
			msg.setRedisStreamID(done);
			logger.info(msg, "Redelivered, {} already produced to {} as {}", partField, key, done);
			return true;
		}
		try {
			if (isBackPressureBlocked(key, isSubmitMq)) {
				logStreamTrace("STREAM-PUT", key, null, null, null, msg, isSubmitMq, "result=fail reason=backpressure_blocked");
				incrementStreamCounter(MetricsNames.FLOW_OUT, key, msg, MetricsNames.ACTION_WRITE_FAIL);
				return false;
			}
			if (isSubmitMq && key.startsWith(STR_MT_ROUTED_PREFIX) && deferRouted(key, msg, partField)) {
				return true;   // written with the batch, before its ack (flushRoutedBatch)
			}
			com.king.redis.RedisConnection target = redisClient.mq(key, isSubmitMq);
			String marker = StreamAttempt.currentMarkerOn(target);
			CoreOutboundOutboxManager.OutboxWrite outbox = CoreOutboundOutboxManager.getInstance().outboxWrite(msg, key);
			List<String> flags = marker == null ? new ArrayList<String>() : StreamAttempt.pendingFlags();
			String body = SerializableHandler.convertGmmsMessage2RedisMessage(msg);
			long now = System.currentTimeMillis();
			List<String> keys = new ArrayList<String>(Arrays.asList(key, getDoorbellZSet(key), marker == null ? "" : marker,
					outbox == null ? "" : outbox.key, outbox == null ? "" : outbox.zset,
					outbox == null ? "" : outbox.metaKey));
			if (marker == null && isSubmitMq && key.startsWith(STR_MT_ROUTED_PREFIX) && StreamAttempt.currentMarker() != null) {
				// an earlier attempt may have written this part with its batch, recorded on a copy of the marker here
				keys.add(StreamAttempt.currentMarker() + ROUTED_MARKER_COPY_SUFFIX);
			}
			List<String> args = new ArrayList<String>();
			args.add(String.valueOf(getStreamMaxLen()));
			args.add(isApproximateTrimming() ? "~" : "");
			args.add(String.valueOf(now));
			args.add(partField);
			args.add(body);
			args.add(String.valueOf(outbox == null ? 0 : outbox.ttlSeconds));
			args.add(String.valueOf(outbox == null ? 0 : outbox.firstCheckAt));
			args.add(String.valueOf(flags.size() / 2));
			args.addAll(flags);
			long opStart = System.nanoTime();
			List<?> r = (List<?>) target.evalScript(PRODUCE_ONCE_LUA, keys, args);
			recordRedisOp("xadd", opStart);
			String id = String.valueOf(r.get(1));
			msg.setRedisStreamID(id);
			if (marker != null) {
				StreamAttempt.produced(partField, id, flags);
			} else {
				StreamAttempt.producedElsewhere(partField, id);
				if (redisClient.isMultiMaster()) {
					// the usual case with several masters (the MT's marker and the stream it is written to on two): the
					// produce recorded at once, not with the next flush, so a crash in between cannot write it again
					StreamAttempt.flushNow();
				}
			}
			if ("DUP".equals(String.valueOf(r.get(0)))) {
				logger.info(msg, "{} already produced to {} as {}, not produced again", partField, key, id);
				return true;
			}
			incrementStreamCounter(MetricsNames.FLOW_OUT, key, msg, MetricsNames.ACTION_WRITE_OK);
			logStreamTrace("STREAM-PUT", key, null, null, id, msg, isSubmitMq,
					"zset=" + getDoorbellZSet(key) + " outbox=" + (outbox == null ? "-" : outbox.key) + " result=ok");
			return true;
		} catch (Exception e) {
			logStreamTrace("STREAM-PUT", key, null, null, null, msg, isSubmitMq,
					"result=fail reason=exception:" + e.getClass().getSimpleName());
			logger.error("Produce to stream " + key + " failed", e);
			incrementStreamCounter(MetricsNames.FLOW_OUT, key, msg, MetricsNames.ACTION_WRITE_FAIL);
			return false;
		}
	}

	private void deleteStreamEntry(String key, String redisId, boolean isSubmitMq) {
		if (isBlank(key) || isBlank(redisId)) {
			return;
		}
		try {
			StreamEntryID id = new StreamEntryID(redisId);
			Long deleted = isSubmitMq ? redisClient.xdelSubmitMq(key, id) : redisClient.xdelReportMq(key, id);
			logger.warn("Deleted stream entry after outbox register failure. streamKey={}, redisId={}, deleted={}",
					key, redisId, deleted);
		} catch (Exception e) {
			logger.warn("Failed to delete stream entry after outbox register failure. streamKey={}, redisId={}",
					key, redisId, e);
		}
	}

	/**
	 * 触发门铃逻辑 (使用 RedisClient 封装方法)
	 */
	public boolean triggerDoorbell(String streamKey, boolean isSubmitMq) {
		try {
			String zsetKey = getDoorbellZSet(streamKey);

			if (zsetKey != null) {
				Long result = zaddDoorbell(zsetKey, streamKey, isSubmitMq);
				if (result == null || result < 0) {
					logger.error("Failed to ring doorbell. zsetKey={}, streamKey={}, isSubmitMq={}, result={}",
							zsetKey, streamKey, isSubmitMq, result);
					return false;
				}
				return true;
			}
			logger.warn("No doorbell zset mapped for streamKey={}, isSubmitMq={}", streamKey, isSubmitMq);
			return false;
		} catch (Exception e) {
			logger.warn("Failed to ring doorbell for stream: " + streamKey, e);
			return false;
		}
	}

	private String getDoorbellZSet(String streamKey) {
		if (streamKey == null) {
			return null;
		}
		if (streamKey.startsWith(STR_MT_PENDING_PREFIX)) {
			return ZSET_MT_PENDING_ACTIVE;
		} else if (streamKey.startsWith(STR_MT_ROUTED_PREFIX)) {
			return ZSET_MT_ROUTED_ACTIVE;
		} else if (streamKey.startsWith(STR_HTTP_SUBMIT_PREFIX)) {
			return ZSET_HTTP_SUBMIT_ACTIVE;
		} else if (streamKey.startsWith(STR_HTTP_DR_PREFIX)) {
			return ZSET_HTTP_DR_ACTIVE;
		} else if (streamKey.startsWith(STR_MQM_SUBMIT_PREFIX)) {
			return ZSET_MQM_SUBMIT_ACTIVE;
		} else if (streamKey.startsWith(STR_MQM_REPORT_PREFIX)) {
			return ZSET_MQM_REPORT_ACTIVE;
		} else if (streamKey.startsWith(STR_DR_PENDING_PREFIX)) {
			return ZSET_DR_PENDING_ACTIVE;
		} else if (streamKey.startsWith(STR_INBOUND_DR_PREFIX)) {
			return ZSET_INBOUND_DR_ACTIVE;
		} else if (isResultStream(streamKey)) {
			return ZSET_CORE_RESULTS_ACTIVE;
		} else if (streamKey.startsWith(STR_CORE_HOLD_PREFIX)) {
			return ZSET_CORE_HOLD_ACTIVE;
		}
		return null;
	}

	private Long zaddDoorbell(String zsetKey, String streamKey, boolean isSubmitMq) {
		return isSubmitMq
			? redisClient.zaddSubmitMq(zsetKey, System.currentTimeMillis(), streamKey)
			: redisClient.zaddReportMq(zsetKey, System.currentTimeMillis(), streamKey);
	}

	/**
	 * 【门铃弹出】从指定的 ZSet 弹出最早的一个活跃 StreamKey
	 */
	public String popDoorbell(String doorbellKey, boolean isSubmitMq) {
		List<Tuple> tuples = isSubmitMq 
			? redisClient.zpopminSubmitMq(doorbellKey)
			: redisClient.zpopminReportMq(doorbellKey);
		
		if (tuples != null && !tuples.isEmpty()) {
			return tuples.get(0).getElement();
		}
		return null;
	}

	private final java.util.concurrent.atomic.AtomicInteger doorbellTurn = new java.util.concurrent.atomic.AtomicInteger();

	/** The first stream this node is responsible for on the doorbell, of each MQ master in turn (one master: as before) */
	public String popResponsibleDoorbell(String doorbellKey, boolean isSubmitMq) {
		com.king.redis.RedisConnection[] masters = redisClient.mqs(isSubmitMq);
		if (masters.length <= 1) {
			return masters.length == 0 ? null : popResponsibleDoorbell(doorbellKey, masters[0]);
		}
		int first = (doorbellTurn.getAndIncrement() & Integer.MAX_VALUE) % masters.length;
		for (int i = 0; i < masters.length; i++) {
			String streamKey = popResponsibleDoorbell(doorbellKey, masters[(first + i) % masters.length]);
			if (streamKey != null) {
				return streamKey;
			}
		}
		return null;
	}

	private String popResponsibleDoorbell(String doorbellKey, com.king.redis.RedisConnection c) {
		int scanLimit = getDoorbellScanLimit();
		Set<String> candidates = c.zrangeDoorbell(doorbellKey, 0, scanLimit - 1);
		if (candidates == null || candidates.isEmpty()) {
			return null;
		}
		List<String> keys = new ArrayList<String>();
		keys.add(doorbellKey);
		for (String streamKey : candidates) {
			if (isResponsibleForStream(streamKey)) {
				keys.add(streamKey);
			}
		}
		if (keys.size() == 1) {
			return null;
		}
		// one Lua for the candidates in order: an empty stream loses its doorbell, the first one with entries is popped
		Object popped = c.evalScript(POP_DOORBELL_LUA, keys, new ArrayList<String>());
		return popped instanceof String ? (String) popped : null;
	}

	/**
	 * Up to max streams this node is responsible for from the doorbell, in its order (longest waiting first), of each MQ
	 * master in turn until max: one round trip per master instead of one per stream (CoreMTDispatchBatch,
	 * docs/5000TPS多主测试慢的环节分析.md 10).
	 */
	public List<String> popResponsibleDoorbells(String doorbellKey, boolean isSubmitMq, int max) {
		List<String> out = new ArrayList<String>();
		com.king.redis.RedisConnection[] masters = redisClient.mqs(isSubmitMq);
		if (masters.length == 0 || max <= 0) {
			return out;
		}
		int first = masters.length == 1 ? 0 : (doorbellTurn.getAndIncrement() & Integer.MAX_VALUE) % masters.length;
		for (int i = 0; i < masters.length && out.size() < max; i++) {
			com.king.redis.RedisConnection c = masters[(first + i) % masters.length];
			Set<String> candidates = c.zrangeDoorbell(doorbellKey, 0, getDoorbellScanLimit() - 1);
			if (candidates == null || candidates.isEmpty()) {
				continue;
			}
			List<String> keys = new ArrayList<String>();
			keys.add(doorbellKey);
			for (String streamKey : candidates) {
				if (isResponsibleForStream(streamKey)) {
					keys.add(streamKey);
				}
			}
			if (keys.size() == 1) {
				continue;
			}
			Object popped = c.evalScript(POP_DOORBELLS_LUA, keys, Arrays.asList(String.valueOf(max - out.size())));
			if (popped instanceof List) {
				for (Object k : (List<?>) popped) {
					out.add(String.valueOf(k));
				}
			}
		}
		return out;
	}

	// POP_DOORBELL_LUA for up to ARGV[1] streams: KEYS 1 doorbell zset, 2.. candidates in the zset's order
	private static final String POP_DOORBELLS_LUA =
			"local out = {} "
			+ "for i = 2, #KEYS do "
			+ "  if redis.call('XLEN', KEYS[i]) == 0 then redis.call('ZREM', KEYS[1], KEYS[i]) "
			+ "  elseif redis.call('ZREM', KEYS[1], KEYS[i]) == 1 then "
			+ "    out[#out + 1] = KEYS[i] "
			+ "    if #out >= tonumber(ARGV[1]) then return out end "
			+ "  end "
			+ "end "
			+ "return out";

	// KEYS: 1 doorbell zset, 2.. candidate streams (the ones this node is responsible for), in the zset's order.
	// XLEN and ZREM in the same Lua: an entry produced in between rings again, it is never left without a doorbell.
	private static final String POP_DOORBELL_LUA =
			"for i = 2, #KEYS do "
			+ "  if redis.call('XLEN', KEYS[i]) == 0 then redis.call('ZREM', KEYS[1], KEYS[i]) "
			+ "  elseif redis.call('ZREM', KEYS[1], KEYS[i]) == 1 then return KEYS[i] end "
			+ "end "
			+ "return false";

	public long streamLength(String streamKey, boolean isSubmitMq) {
		return isSubmitMq ? redisClient.xlenSubmitMq(streamKey) : redisClient.xlenReportMq(streamKey);
	}

	private static final String UNREAD_ENTRIES_LUA =
			"local n = redis.call('XLEN', KEYS[1]) if n == 0 then return 0 end "
			+ "local ok, p = pcall(redis.call, 'XPENDING', KEYS[1], ARGV[1]) if not ok then return n end return n - p[1]";

	/**
	 * Entries of the stream the group has not read yet: XLEN minus the group's pending ones (an entry is deleted when
	 * it is acked; no group yet: all). A consumer re-rings a stream after its task only for these: the pending ones
	 * are the auto-claim's, re-ringing for them read nothing and rang again, as fast as Redis answered (the stream
	 * tasks busy-looped on a stream with an entry in flight).
	 */
	public long unreadEntries(String streamKey, String groupName, boolean isSubmitMq) {
		com.king.redis.RedisConnection c = redisClient.mq(streamKey, isSubmitMq);
		try {
			Object r = c.evalScript(UNREAD_ENTRIES_LUA, Arrays.asList(streamKey), Arrays.asList(groupName));
			if (r instanceof Number) {
				return ((Number) r).longValue();
			}
		} catch (Exception e) {
			logger.warn("unread entries of {} not read, using XLEN: {}", streamKey, e.toString());
		}
		return streamLength(streamKey, isSubmitMq);
	}

	private static final String REMOVE_DOORBELL_IF_EMPTY_LUA =
			"if redis.call('XLEN', KEYS[2]) == 0 then return redis.call('ZREM', KEYS[1], KEYS[2]) end return 0";

	/** XLEN + ZREM in one Lua: a separate check would drop the doorbell of an entry produced in between. */
	boolean removeDoorbellIfEmpty(String doorbellKey, String streamKey, boolean isSubmitMq) {
		com.king.redis.RedisConnection c = redisClient.mq(streamKey, isSubmitMq);
		try {
			Object r = c.evalScript(REMOVE_DOORBELL_IF_EMPTY_LUA, Arrays.asList(doorbellKey, streamKey),
					new ArrayList<String>());
			return r instanceof Long && (Long) r > 0;
		} catch (Exception e) {
			logger.warn("Failed to remove stale doorbell. zsetKey={}, streamKey={}", doorbellKey, streamKey, e);
			return false;
		}
	}

	private boolean removeDoorbell(String doorbellKey, String streamKey, boolean isSubmitMq) {
		Long removed = isSubmitMq
			? redisClient.zremSubmitMq(doorbellKey, streamKey)
			: redisClient.zremReportMq(doorbellKey, streamKey);
		return removed != null && removed.longValue() > 0L;
	}

	private int getDoorbellScanLimit() {
		return intProperty("RedisStreamDoorbellScanLimit", 100);
	}

	/**
	 * 【分片校验】判断当前节点是否负责该 Stream 的消费
	 */
	public boolean isResponsibleForStream(String streamKey) {
		if (streamKey.startsWith(STR_MT_PENDING_PREFIX)) {
			String[] parts = streamKey.split(":");
			if (parts.length >= 5) {
				try {
					int shardId = Integer.parseInt(parts[4]);
					return GmmsUtility.getInstance().getMyShards().contains(shardId);
				} catch (Exception e) {
					logger.warn("Failed to parse shardId from streamKey: " + streamKey);
				}
			}
		} else if (streamKey.startsWith(STR_MT_ROUTED_PREFIX)) {
			// stream:mt:routed:{rssid}:{shardId}
			String[] parts = streamKey.split(":");
			if (parts.length >= 5) {
				try {
					int shardId = Integer.parseInt(parts[4]);
					return GmmsUtility.getInstance().getMyShards().contains(shardId);
				} catch (Exception e) {
					logger.warn("Failed to parse shardId from streamKey: " + streamKey);
				}
			}
		} else if (streamKey.startsWith(STR_HTTP_SUBMIT_PREFIX)
				|| streamKey.startsWith(STR_HTTP_DR_PREFIX)
				|| streamKey.startsWith(STR_MQM_SUBMIT_PREFIX)
				|| streamKey.startsWith(STR_MQM_REPORT_PREFIX)) {
			String[] parts = streamKey.split(":");
			if (parts.length >= 5) {
				try {
					int shardId = Integer.parseInt(parts[4]);
					return GmmsUtility.getInstance().getMyShards().contains(shardId);
				} catch (Exception e) {
					logger.warn("Failed to parse stream shardId from streamKey: " + streamKey);
				}
			}
		} else if (streamKey.startsWith(STR_INBOUND_DR_PREFIX)) {
			// stream:core:inbound-dr:{rssid}:{shardId}; the key without a shard (before CoreInboundDRShardEnable): every Core
			String[] parts = streamKey.split(":");
			if (parts.length >= 5) {
				try {
					int shardId = Integer.parseInt(parts[4]);
					return GmmsUtility.getInstance().getMyShards().contains(shardId);
				} catch (Exception e) {
					logger.warn("Failed to parse inbound DR shardId from streamKey: " + streamKey);
				}
			}
		} else if (streamKey.startsWith(STR_DR_PENDING_PREFIX)) {
			String[] parts = streamKey.split(":");
			if (parts.length >= 5) {
				String moduleName = System.getProperty("module", "");
				boolean moduleMatched = parts[4] == null || parts[4].length() == 0
						|| parts[4].equalsIgnoreCase(moduleName);
				if (!moduleMatched) {
					return false;
				}
				// The stream already names the owning server module, so the shard suffix only
				// spreads one customer's DRs over parallel workers. Filter by MyShards only when
				// several nodes share one module name and split the shards between them.
				if (parts.length >= 6 && isServerDrShardFilterEnabled()) {
					try {
						int shardId = Integer.parseInt(parts[5]);
						return GmmsUtility.getInstance().getMyShards().contains(shardId);
					} catch (Exception e) {
						logger.warn("Failed to parse DR shardId from streamKey: " + streamKey);
						return false;
					}
				}
				return true;
			}
		}
		return true;
	}

	/**
	 * 【重按门铃】Worker 退出前检查 Stream 是否还有数据
	 */
	public void reRingDoorbell(String streamKey, boolean isSubmitMq) {
		long len = streamLength(streamKey, isSubmitMq);
			
		if (len > 0) {
			triggerDoorbell(streamKey, isSubmitMq);
		}
	}

	/**
	 * After RELOAD_CORE_SHARDS / RELOAD_CLIENT_SHARDS: the streams of the role that still have entries get their
	 * doorbell again, so the shards a node gained are read now and not when their next entry comes (the doorbell of a
	 * backlog can be gone: taken by the node that had the shard and died). The doorbells are shared, every node takes
	 * only the ones of its own shards, so ringing streams of other nodes does no harm.
	 */
	public void reRingAfterShardChange(boolean core) {
		if (core) {
			reRingExistingStreams(STR_MT_PENDING_PREFIX + "*", true);
			reRingExistingStreams(STR_INBOUND_DR_PREFIX + "*", false);
			reRingExistingStreams(STR_CORE_RESULTS + "*", false);
			reRingExistingStreams(STR_MQM_SUBMIT_PREFIX + "*", true);
			reRingExistingStreams(STR_MQM_REPORT_PREFIX + "*", false);
		} else {
			reRingExistingStreams(STR_MT_ROUTED_PREFIX + "*", true);
			reRingExistingStreams(STR_HTTP_SUBMIT_PREFIX + "*", true);
			reRingExistingStreams(STR_HTTP_DR_PREFIX + "*", false);
		}
	}

	public void reRingExistingStreams(String pattern, boolean isSubmitMq) {
		Set<String> streams = isSubmitMq ? streamKeys(pattern, true) : streamKeys(pattern, false);
		if (streams == null || streams.isEmpty()) {
			logger.info("No redis stream found for re-ring. pattern={}, isSubmitMq={}", pattern, isSubmitMq);
			return;
		}
		for (String streamKey : streams) {
			long len = isSubmitMq ? redisClient.xlenSubmitMq(streamKey) : redisClient.xlenReportMq(streamKey);
			if (len > 0) {
				logger.info("Re-ring existing redis stream. streamKey={}, len={}, isSubmitMq={}", streamKey, len, isSubmitMq);
				triggerDoorbell(streamKey, isSubmitMq);
			}
		}
	}

	public String getDrPendingQueue(GmmsMessage msg) {
		if (msg == null) {
			return null;
		}
		String key = STR_DR_PENDING_PREFIX + msg.getOSsID();
		String moduleName = SmppServerDrRouteResolver.getInstance().resolveTargetModule(msg);
		if (isBlank(moduleName)) {
			return null;
		}
		return key + ":" + moduleName + ":" + calculateDrShardId(msg, msg.getOSsID());
	}

	public String getServerDeliveryQueue(GmmsMessage msg) {
		return buildServerPendingQueue(msg, msg.getRSsID(), true);
	}

	private String buildServerPendingQueue(GmmsMessage msg, int targetSsid, boolean allowDeliveryChannel) {
		String key = STR_DR_PENDING_PREFIX + targetSsid;
		String moduleName = null;
		if (msg.getInnerTransaction() != null && msg.getInnerTransaction().getModule() != null) {
			moduleName = msg.getInnerTransaction().getModule().getModule();
		}
		if (isBlank(moduleName) && allowDeliveryChannel) {
			moduleName = msg.getDeliveryChannel();
			if (!isBlank(moduleName)) {
				int idx = moduleName.lastIndexOf(':');
				if (idx >= 0 && idx + 1 < moduleName.length()) {
					moduleName = moduleName.substring(idx + 1);
				}
			}
		}
		if (!isBlank(moduleName)) {
			key += ":" + moduleName;
			key += ":" + calculateDrShardId(msg, targetSsid);
		}
		return key;
	}

	/**
	 * stream:core:inbound-dr:{rssid}:{shardId}: the Core of the shard reads it (CoreInboundDRShardEnable). Without the
	 * shard one stream held all DRs of a vendor and they were processed one by one (docs/高TPS一致性和内存测试设计.md).
	 * The shard is by sender and recipient, so the DRs of the segments of one MT stay in one stream, in order.
	 */
	public String getInboundDrQueue(GmmsMessage msg) {
		int targetSsid = msg.getRSsID() >= 0 ? msg.getRSsID() : msg.getOSsID();
		if (!isInboundDrShardEnabled()) {
			return STR_INBOUND_DR_PREFIX + targetSsid;
		}
		return STR_INBOUND_DR_PREFIX + targetSsid + ":" + calculateInboundDrShardId(msg, targetSsid);
	}

	private int calculateInboundDrShardId(GmmsMessage msg, int targetSsid) {
		int totalShards = GmmsUtility.getInstance().getTotalShards();
		if (totalShards <= 1) return 0;
		String hashKey;
		if (!isBlank(msg.getSenderAddress()) || !isBlank(msg.getRecipientAddress())) {
			hashKey = targetSsid + "_" + msg.getSenderAddress() + "_" + msg.getRecipientAddress();
		} else {
			hashKey = targetSsid + "_" + msg.getOutMsgID();
		}
		return ShardHash.of(targetSsid, hashKey, totalShards);
	}

	public boolean isInboundDrShardEnabled() {
		return Boolean.parseBoolean(GmmsUtility.getInstance().getCommonProperty("CoreInboundDRShardEnable", "true").trim());
	}

	/** groups this JVM created (or found): createGroup sends XGROUP CREATE once per stream and group */
	private final Set<String> groupsCreated = java.util.concurrent.ConcurrentHashMap.newKeySet();

	/**
	 * XGROUP CREATE (MKSTREAM) the first time this JVM uses the stream and group; later calls send nothing (every stream
	 * task called it, docs/Redis CPU瓶颈分析.md 5, item 9). A group deleted since (the stream deleted) is created again
	 * by consumeBatch: XREADGROUP fails with NOGROUP and recoverGroups creates it.
	 */
	public void createGroup(String key, String groupName, boolean isSubmitMq) {
		if (!groupsCreated.contains(groupCacheKey(key, groupName, isSubmitMq))) {
			createGroupNow(key, groupName, isSubmitMq);
		}
	}

	private void createGroupNow(String key, String groupName, boolean isSubmitMq) {
		boolean ok = isSubmitMq ? redisClient.xgroupCreateSubmitMq(key, groupName, true)
				: redisClient.xgroupCreateReportMq(key, groupName, true);
		String k = groupCacheKey(key, groupName, isSubmitMq);
		if (ok) {
			groupsCreated.add(k);
		} else {
			groupsCreated.remove(k);
		}
	}

	private static String groupCacheKey(String key, String groupName, boolean isSubmitMq) {
		return (isSubmitMq ? "s|" : "r|") + groupName + "|" + key;
	}

	public void ack(String key, String groupName, GmmsMessage msg, boolean isSubmitMq) {
		ackById(key, groupName, msg == null ? null : msg.getRedisStreamID(), msg, isSubmitMq);
	}

	public boolean ackById(String key, String groupName, String redisStreamId, GmmsMessage msg, boolean isSubmitMq) {
		String rid = redisStreamId;
		if (!isBlank(rid)) {
			StreamEntryID id = new StreamEntryID(rid);
			// 原子 XACK+XDEL：确认成功后在同一 Lua 中立即删除消息体，
			// 避免两步之间崩溃导致 PEL 已确认但消息体残留，或与 auto-claim 竞争重复处理。
			Long acked;
			if (isSubmitMq) {
				acked = redisClient.xackDelSubmitMq(key, groupName, id);
			} else {
				acked = redisClient.xackDelReportMq(key, groupName, id);
			}
			if (acked != null && acked.longValue() > 0) {
				incrementStreamCounter(MetricsNames.FLOW_IN, key, msg, MetricsNames.ACTION_ACK);
				logStreamTrace("STREAM-ACK", key, groupName, null, rid, msg, isSubmitMq,
						"acked=" + acked + " deleted=" + acked + " result=ok");
			} else {
				incrementStreamCounter(MetricsNames.FLOW_IN, key, msg, MetricsNames.ACTION_ACK_FAIL);
				logStreamTrace("STREAM-ACK", key, groupName, null, rid, msg, isSubmitMq,
						"acked=" + acked + " result=fail reason=ack_returned_zero");
			}
			return acked != null && acked.longValue() > 0;
		}
		incrementStreamCounter(MetricsNames.FLOW_IN, key, msg, MetricsNames.ACTION_ACK_FAIL);
		logStreamTrace("STREAM-ACK", key, groupName, null, rid, msg, isSubmitMq,
				"acked=0 result=fail reason=blank_redis_id");
		return false;
	}

	/**
	 * 【批量消费封装】从指定流中提取并反序列化消息
	 */
	public List<GmmsMessage> consumeBatch(String groupName, String consumerName, int count, 
			Map<String, StreamEntryID> streamsMap, boolean isSubmitMq) {
		
		long opStart = System.nanoTime();
		List<Map.Entry<String, List<StreamEntry>>> results = readGroup(groupName, consumerName, count, streamsMap, isSubmitMq);
		recordRedisOp("read", opStart);
		if (results == null && recoverGroups(streamsMap, groupName, isSubmitMq)) {
			results = readGroup(groupName, consumerName, count, streamsMap, isSubmitMq);
		}

		List<GmmsMessage> messages = new ArrayList<>();
		if (results == null) return messages;

		long now = System.currentTimeMillis();
		MetricsCollector metrics = MetricsCollector.getInstance();
		for (Map.Entry<String, List<StreamEntry>> entry : results) {
			// how long the entries waited in the stream: now - the time in their XADD id
			String flow = metrics.isEnabled() ? metricFlow(entry.getKey()) : null;
			String lagName = flow == null ? null : MetricsNames.metric(MetricsNames.TIMER_STREAM_LAG, flow);
			for (StreamEntry se : entry.getValue()) {
				if (lagName != null) {
					metrics.recordMillis(lagName, now - se.getID().getTime());
				}
				String body = se.getFields().get("body");
				GmmsMessage msg = SerializableHandler.convertRedisMssage2GmmsMessage(body);
				if (msg != null) {
					msg.setRedisStreamID(se.getID().toString());
					msg.setRedisStreamKey(entry.getKey());
					msg.setRedisFence(parseStreamFence(se.getFields().get("fence"))); // C-9
					msg.setAttachedOriginal(se.getFields().get(ORIGINAL_FIELD));
					msg.setRedisStreamMessageType(msg.getMessageType());
					messages.add(msg);
					incrementStreamCounter(MetricsNames.FLOW_IN, entry.getKey(), msg, MetricsNames.ACTION_READ);
					logStreamTrace("STREAM-GET", entry.getKey(), groupName, consumerName,
							se.getID().toString(), msg, isSubmitMq, "result=ok");
				} else {
					deadLetterDeserializeFailure("STREAM-GET", entry.getKey(), groupName, consumerName,
							se.getID().toString(), se.getFields(), isSubmitMq, null);
				}
			}
		}
		return messages;
	}

	private void deadLetterDeserializeFailure(String event, String sourceStreamKey, String groupName,
			String consumerName, String redisId, Map<String, String> fields, boolean isSubmitMq, String detail) {
		String body = fields == null ? null : fields.get("body");
		String dlqKey = isSubmitMq ? STR_DLQ_SUBMIT : STR_DLQ_REPORT;
		Map<String, String> dlq = new HashMap<String, String>();
		dlq.put("reason", "deserialize_failed");
		dlq.put("event", safeText(event));
		dlq.put("sourceStream", safeText(sourceStreamKey));
		dlq.put("sourceGroup", safeText(groupName));
		dlq.put("sourceConsumer", safeText(consumerName));
		dlq.put("sourceRedisId", safeText(redisId));
		dlq.put("body", safeText(body));
		dlq.put("createdAt", String.valueOf(System.currentTimeMillis()));
		if (fields != null) {
			copyIfPresent(dlq, fields, "fence");
			copyIfPresent(dlq, fields, ORIGINAL_FIELD);
			copyIfPresent(dlq, fields, "type");
		}
		if (!isBlank(detail)) {
			dlq.put("detail", detail);
		}

		try {
			String dlqId = isSubmitMq
					? redisClient.xaddToSubmitMq(dlqKey, dlq, getStreamMaxLen(), isApproximateTrimming())
					: redisClient.xaddToReportMq(dlqKey, dlq, getStreamMaxLen(), isApproximateTrimming());
			if (isBlank(dlqId)) {
				logStreamTraceWithoutMessage(event, sourceStreamKey, groupName, consumerName, redisId, isSubmitMq,
						deadLetterLogDetail(detail, "result=fail reason=deserialize_failed dlq_write=null bodyLength="
								+ bodyLength(body)));
				return;
			}
			boolean acked = ackById(sourceStreamKey, groupName, redisId, null, isSubmitMq);
			logStreamTraceWithoutMessage(event, sourceStreamKey, groupName, consumerName, redisId, isSubmitMq,
					deadLetterLogDetail(detail, "result=dead_lettered reason=deserialize_failed dlq="
							+ dlqKey + " dlqId=" + dlqId + " acked=" + acked + " bodyLength=" + bodyLength(body)));
		} catch (Exception e) {
			logger.error("Failed to dead-letter deserialize failure. event={}, stream={}, group={}, consumer={}, redisId={}, dlq={}, isSubmitMq={}",
					event, sourceStreamKey, groupName, consumerName, redisId, dlqKey, isSubmitMq, e);
			logStreamTraceWithoutMessage(event, sourceStreamKey, groupName, consumerName, redisId, isSubmitMq,
					deadLetterLogDetail(detail, "result=fail reason=deserialize_failed dlq_write=exception bodyLength="
							+ bodyLength(body)));
		}
	}

	private void copyIfPresent(Map<String, String> target, Map<String, String> source, String key) {
		String value = source.get(key);
		if (value != null) {
			target.put(key, value);
		}
	}

	private String deadLetterLogDetail(String prefix, String suffix) {
		return isBlank(prefix) ? suffix : prefix + " " + suffix;
	}

	private String safeText(String value) {
		return value == null ? "" : value;
	}

	private int bodyLength(String body) {
		return body == null ? 0 : body.length();
	}

	public void logNack(String streamKey, String groupName, String consumerName, GmmsMessage msg,
			boolean isSubmitMq, String reason) {
		String redisId = msg == null ? null : msg.getRedisStreamID();
		logStreamTrace("STREAM-NACK", streamKey, groupName, consumerName, redisId, msg, isSubmitMq,
				"result=pending reason=" + reason);
	}

	/** [STREAM-ACK] line for an ack done elsewhere (e.g. in a Lua with the attempt marker). */
	public void traceAck(String streamKey, String groupName, String redisId, GmmsMessage msg, boolean isSubmitMq,
			boolean acked) {
		logStreamTrace("STREAM-ACK", streamKey, groupName, null, redisId, msg, isSubmitMq,
				acked ? "result=ok" : "result=ack_returned_zero");
	}

	private void logStreamTrace(String event, String streamKey, String groupName, String consumerName,
			String redisId, GmmsMessage msg, boolean isSubmitMq, String detail) {
		if (!isStreamTraceLogEnabled()) {
			return;
		}
		String line = buildStreamTraceLine(event, streamKey, groupName, consumerName, redisId, isSubmitMq, detail);
		if (msg != null) {
			logger.info(msg, line + " msg={}", shortMessage(msg));
			if (shouldPrintFullMessage(event) && logger.isDebugEnabled()) {
				logger.debug(msg, line + " full msg={}", msg);
			}
		} else {
			logger.info("{} msg=null", line);
		}
	}

	private boolean shouldPrintFullMessage(String event) {
		return "STREAM-GET".equals(event);
	}

	private String shortMessage(GmmsMessage msg) {
		if (msg == null) {
			return "null";
		}
		StringBuilder sb = new StringBuilder(256);
		sb.append("{msgId=").append(msg.getMsgID());
		sb.append(",in=").append(msg.getInMsgID());
		sb.append(",out=").append(msg.getOutMsgID());
		sb.append(",type=").append(msg.getMessageType());
		sb.append(",status=").append(msg.getStatusCode()).append("/").append(msg.getStatusText());
		sb.append(",os=").append(msg.getOSsID());
		sb.append(",rs=").append(msg.getRSsID());
		sb.append(",oa=").append(msg.getSenderAddress());
		sb.append(",ra=").append(msg.getRecipientAddress());
		sb.append(",split=").append(msg.getSplitStatus());
		sb.append(",udh=").append(formatUdh(msg.getUdh()));
		sb.append(",sar=").append(msg.getSarMsgRefNum());
		sb.append(",outTrans=").append(msg.getOutTransID());
		sb.append("}");
		return sb.toString();
	}

	private String formatUdh(byte[] udh) {
		if (udh == null || udh.length == 0) {
			return "";
		}
		StringBuilder sb = new StringBuilder(udh.length * 2);
		for (byte value : udh) {
			String hex = Integer.toHexString(value & 0xff).toUpperCase();
			if (hex.length() < 2) {
				sb.append('0');
			}
			sb.append(hex);
		}
		return sb.toString();
	}

	private void logStreamTraceWithoutMessage(String event, String streamKey, String groupName, String consumerName,
			String redisId, boolean isSubmitMq, String detail) {
		if (!isStreamTraceLogEnabled()) {
			return;
		}
		logger.info("UNKNOWN {}", buildStreamTraceLine(event, streamKey, groupName, consumerName,
				redisId, isSubmitMq, detail));
	}

	private String buildStreamTraceLine(String event, String streamKey, String groupName, String consumerName,
			String redisId, boolean isSubmitMq, String detail) {
		StringBuilder sb = new StringBuilder(256);
		sb.append("[").append(event).append("]");
		sb.append(" flow=").append(streamFlow(streamKey));
		sb.append(" module=").append(System.getProperty("module", ""));
		sb.append(" nodeId=").append(System.getProperty("NodeID", "0"));
		sb.append(" stream=").append(streamKey);
		if (groupName != null) {
			sb.append(" group=").append(groupName);
		}
		if (consumerName != null) {
			sb.append(" consumer=").append(consumerName);
		}
		if (redisId != null) {
			sb.append(" redisId=").append(redisId);
		}
		sb.append(" isSubmitMq=").append(isSubmitMq);
		if (detail != null && detail.length() > 0) {
			sb.append(" ").append(detail);
		}
		return sb.toString();
	}

	private String streamFlow(String streamKey) {
		if (streamKey == null) {
			return "unknown";
		}
		if (streamKey.startsWith(STR_MT_PENDING_PREFIX)) {
			return "server->core";
		}
		if (streamKey.startsWith(STR_MT_ROUTED_PREFIX)) {
			return "core->client";
		}
		if (streamKey.startsWith(STR_HTTP_SUBMIT_PREFIX)) {
			return "core->http-client-submit";
		}
		if (streamKey.startsWith(STR_HTTP_DR_PREFIX)) {
			return "core->http-client-dr";
		}
		if (streamKey.startsWith(STR_MQM_SUBMIT_PREFIX)) {
			return "mqm->core-submit";
		}
		if (streamKey.startsWith(STR_MQM_REPORT_PREFIX)) {
			return "mqm->core-report";
		}
		if (streamKey.startsWith(STR_DR_PENDING_PREFIX)) {
			return "core->server";
		}
		if (streamKey.startsWith(STR_INBOUND_DR_PREFIX)) {
			return "client->core";
		}
		if (STR_OUTBOUND_HTTP.equals(streamKey)) {
			return "core->http-client";
		}
		if (isResultStream(streamKey)) {
			return "result->core";
		}
		return "unknown";
	}

	private boolean isStreamTraceLogEnabled() {
		return Boolean.parseBoolean(GmmsUtility.getInstance().getCommonProperty("RedisStreamTraceLogEnable", "true"));
	}

	private void incrementStreamCounter(String flow, String streamKey, GmmsMessage msg, String action) {
		MetricsCollector.getInstance().incrementCounter(
				MetricsNames.build(MetricsNames.COMPONENT_STREAM, flow, metricMessageType(flow, streamKey, msg), action));
	}

	private String metricMessageType(String flow, String streamKey, GmmsMessage msg) {
		if (MetricsNames.FLOW_OUT.equals(flow)) {
			return MetricsNames.msgType(msg);
		}
		if (streamKey != null) {
			if (streamKey.startsWith(STR_MT_PENDING_PREFIX) || streamKey.startsWith(STR_MT_ROUTED_PREFIX)
					|| streamKey.startsWith(STR_HTTP_SUBMIT_PREFIX) || streamKey.startsWith(STR_MQM_SUBMIT_PREFIX)
					|| STR_OUTBOUND_HTTP.equals(streamKey)) {
				return "submit";
			}
			if (isResultStream(streamKey) && msg != null && msg.getRedisStreamMessageType() != null) {
				return MetricsNames.msgType(msg.getRedisStreamMessageType());
			}
			if (streamKey.startsWith(STR_DR_PENDING_PREFIX) || streamKey.startsWith(STR_INBOUND_DR_PREFIX)
					|| streamKey.startsWith(STR_HTTP_DR_PREFIX) || streamKey.startsWith(STR_MQM_REPORT_PREFIX)) {
				if (msg != null && msg.getRedisStreamMessageType() != null) {
					return MetricsNames.msgType(msg.getRedisStreamMessageType());
				}
				return MetricsNames.msgType(msg);
			}
		}
		return MetricsNames.msgType(msg);
	}

	private List<Map.Entry<String, List<StreamEntry>>> readGroup(String groupName, String consumerName, int count,
			Map<String, StreamEntryID> streamsMap, boolean isSubmitMq) {
		return isSubmitMq
			? redisClient.xreadGroupSubmitMq(groupName, consumerName, count, 0, streamsMap)
			: redisClient.xreadGroupReportMq(groupName, consumerName, count, 0, streamsMap);
	}

	private boolean recoverGroups(Map<String, StreamEntryID> streamsMap, String groupName, boolean isSubmitMq) {
		if (streamsMap == null || streamsMap.isEmpty()) {
			return false;
		}
		boolean recovered = false;
		for (String streamKey : streamsMap.keySet()) {
			logger.warn("Try to recover redis stream consumer group. streamKey={}, group={}, isSubmitMq={}",
					streamKey, groupName, isSubmitMq);
			createGroupNow(streamKey, groupName, isSubmitMq);
			triggerDoorbell(streamKey, isSubmitMq);
			recovered = true;
		}
		return recovered;
	}

	public boolean produceOutboundMessage(GmmsMessage msg) {
		if (isHttpTarget(msg)) {
			if (GmmsMessage.MSG_TYPE_DELIVERY_REPORT.equalsIgnoreCase(msg.getMessageType())) {
				return produceHttpDeliveryReport(msg);
			}
			return produceHttpSubmitMessage(msg);
		}
		if (ChannelReleaseDispatcher.getInstance().holds(msg)) {
			return ChannelReleaseDispatcher.getInstance().offer(msg);
		}
		return produceOnce(routedKey(msg), msg);
	}

	private String routedKey(GmmsMessage msg) {
		return STR_MT_ROUTED_PREFIX + msg.getRSsID() + ":" + calculateOutboundShardId(msg);
	}

	/** Stream a held MT is released to: the HTTP submit stream for HTTP channels, else stream:mt:routed. */
	public String outboundTargetKey(GmmsMessage msg) {
		com.king.gmms.domain.A2PCustomerInfo channel = GmmsUtility.getInstance().getCustomerManager()
				.getCustomerBySSID(msg.getRSsID());
		Object protocol = msg.getProperty("Protocol");
		if ((channel != null && channel.isHttpProtocol())
				|| (protocol != null && "HTTP".equalsIgnoreCase(protocol.toString()))) {
			return httpSubmitKey(msg);
		}
		return routedKey(msg);
	}

	/** an outbound message for the HTTP client: an MT to an HTTP channel, a DR to an HTTP customer */
	private static boolean isHttpTarget(GmmsMessage msg) {
		Object protocol = msg.getProperty("Protocol");
		if (protocol != null && "HTTP".equalsIgnoreCase(protocol.toString())) {
			return true;
		}
		int ssid = GmmsMessage.MSG_TYPE_DELIVERY_REPORT.equalsIgnoreCase(msg.getMessageType()) ? msg.getOSsID() : msg.getRSsID();
		com.king.gmms.domain.A2PCustomerInfo target = GmmsUtility.getInstance().getCustomerManager().getCustomerBySSID(ssid);
		return target != null && target.isHttpProtocol();
	}

	/** Put an outbound MT into its channel hold stream (idempotent inside an StreamAttempt like any produce). */
	public boolean produceHold(String holdKey, GmmsMessage msg) {
		return produceOnce(holdKey, msg);
	}

	// KEYS: 1 hold, 2 holdDoorbell, 3 target, 4 targetDoorbell, 5 outbox|'', 6 outboxZset|'', 7 outboxMeta|''
	// ARGV: 1 group, 2 holdId, 3 maxLen, 4 '~'|'', 5 nowMs, 6 body, 7 outboxTtl, 8 outboxFirstCheck
	private static final String RELEASE_LUA =
			"if redis.call('XACK', KEYS[1], ARGV[1], ARGV[2]) == 0 then return {'GONE', ''} end "
			+ "redis.call('XDEL', KEYS[1], ARGV[2]) "
			+ "local args = {KEYS[3], 'MAXLEN'} "
			+ "if ARGV[4] == '~' then args[#args+1] = '~' end "
			+ "args[#args+1] = ARGV[3] args[#args+1] = '*' args[#args+1] = 'body' args[#args+1] = ARGV[6] "
			+ "local id = redis.call('XADD', unpack(args)) "
			+ "if redis.call('ZADD', KEYS[4], 'NX', ARGV[5], KEYS[3]) == 1 then redis.call('SADD', '" + STREAM_INDEX_KEY + "', KEYS[3]) end "
			+ "if KEYS[5] ~= '' then "
			+ "  redis.call('SETEX', KEYS[5], ARGV[7], ARGV[6]) "
			+ "  redis.call('ZADD', KEYS[6], ARGV[8], KEYS[5]) "
			+ "  redis.call('SETEX', KEYS[7], ARGV[7], KEYS[3] .. '\\n' .. id .. '\\n' .. ARGV[5]) "
			+ "end "
			+ "if redis.call('XLEN', KEYS[1]) == 0 then redis.call('ZREM', KEYS[2], KEYS[1]) end "
			+ "return {'OK', id}";

	// RELEASE_LUA without the hold stream, for a target on another submit MQ master than the hold streams:
	// KEYS: 1 target, 2 its doorbell, 3..5 outbox (or ''); ARGV: 1 maxLen, 2 '~'|'', 3 nowMs, 4 body, 5 outbox ttl, 6 first check
	private static final String RELEASE_TO_LUA =
			"local args = {KEYS[1], 'MAXLEN'} "
			+ "if ARGV[2] == '~' then args[#args+1] = '~' end "
			+ "args[#args+1] = ARGV[1] args[#args+1] = '*' args[#args+1] = 'body' args[#args+1] = ARGV[4] "
			+ "local id = redis.call('XADD', unpack(args)) "
			+ "if redis.call('ZADD', KEYS[2], 'NX', ARGV[3], KEYS[1]) == 1 then redis.call('SADD', '" + STREAM_INDEX_KEY + "', KEYS[1]) end "
			+ "if KEYS[3] ~= '' then "
			+ "  redis.call('SETEX', KEYS[3], ARGV[5], ARGV[4]) "
			+ "  redis.call('ZADD', KEYS[4], ARGV[6], KEYS[3]) "
			+ "  redis.call('SETEX', KEYS[5], ARGV[5], KEYS[1] .. '\\n' .. id .. '\\n' .. ARGV[3]) "
			+ "end "
			+ "return id";

	// KEYS: 1 hold, 2 holdDoorbell; ARGV: 1 group, 2 holdId
	private static final String DROP_HOLD_LUA =
			"local a = redis.call('XACK', KEYS[1], ARGV[1], ARGV[2]) "
			+ "redis.call('XDEL', KEYS[1], ARGV[2]) "
			+ "if redis.call('XLEN', KEYS[1]) == 0 then redis.call('ZREM', KEYS[2], KEYS[1]) end "
			+ "return a";

	/**
	 * Move one held MT to its outbound stream: ack+delete in the hold stream, XADD + doorbell
	 * (+ outbox for stream:mt:routed) in one Lua. Returns the outbound id, or null when another
	 * Core already released it. Redis errors are thrown and the entry stays pending.
	 */
	public String releaseHeld(String holdKey, String group, GmmsMessage msg) {
		String target = outboundTargetKey(msg);
		CoreOutboundOutboxManager.OutboxWrite outbox = CoreOutboundOutboxManager.getInstance().outboxWrite(msg, target);
		String holdId = msg.getRedisStreamID();
		List<String> keys = Arrays.asList(holdKey, ZSET_CORE_HOLD_ACTIVE, target, getDoorbellZSet(target),
				outbox == null ? "" : outbox.key, outbox == null ? "" : outbox.zset,
				outbox == null ? "" : outbox.metaKey);
		List<String> args = Arrays.asList(group, holdId, String.valueOf(getStreamMaxLen()),
				isApproximateTrimming() ? "~" : "", String.valueOf(System.currentTimeMillis()),
				SerializableHandler.convertGmmsMessage2RedisMessage(msg),
				String.valueOf(outbox == null ? 0 : outbox.ttlSeconds),
				String.valueOf(outbox == null ? 0 : outbox.firstCheckAt));
		com.king.redis.RedisConnection holdMq = redisClient.submitMq(holdKey);
		com.king.redis.RedisConnection targetMq = redisClient.submitMq(target);
		String id;
		if (holdMq == targetMq) {
			List<?> r = (List<?>) holdMq.evalScript(RELEASE_LUA, keys, args);
			if (!"OK".equals(String.valueOf(r.get(0)))) {
				return null;
			}
			id = String.valueOf(r.get(1));
		} else {
			// target on another master (docs/Redis多主分片设计.md 8.2): written there first, then the hold entry acked;
			// a crash in between leaves the MT in the hold too, never neither
			if (!redisClient.streamPendingEntryExistsSubmitMq(holdKey, group, holdId)) {
				return null;
			}
			id = String.valueOf(targetMq.evalScript(RELEASE_TO_LUA, keys.subList(2, 7), Arrays.asList(args.get(2),
					args.get(3), args.get(4), args.get(5), args.get(6), args.get(7))));
			holdMq.evalScript(DROP_HOLD_LUA, Arrays.asList(holdKey, ZSET_CORE_HOLD_ACTIVE), Arrays.asList(group, holdId));
		}
		msg.setRedisStreamID(id);
		incrementStreamCounter(MetricsNames.FLOW_OUT, target, msg, MetricsNames.ACTION_WRITE_OK);
		logStreamTrace("STREAM-PUT", target, null, null, id, msg, true,
				"released_from=" + holdKey + " outbox=" + (outbox == null ? "-" : outbox.key) + " result=ok");
		return id;
	}

	/** Hold streams that have entries (their doorbell is removed when they become empty). */
	public Set<String> holdStreams() {
		Set<String> keys = redisClient.getSubmitMqRedis().zrangeDoorbell(ZSET_CORE_HOLD_ACTIVE, 0, -1);
		return keys == null ? new java.util.HashSet<String>() : keys;
	}

	/** Remove a held MT that will not be sent (expired, held too long). */
	public void dropHeld(String holdKey, String group, String holdId) {
		redisClient.submitMq(holdKey).evalScript(DROP_HOLD_LUA, Arrays.asList(holdKey, ZSET_CORE_HOLD_ACTIVE),
				Arrays.asList(group, holdId));
	}

	private boolean isBlank(String value) {
		return value == null || value.trim().length() == 0;
	}


	/**
	 * Outbound result for Core. With CoreResultStreamSharded (default true) it goes to
	 * stream:core:results:{ssid}:{shard} so results are processed in parallel and per ssid;
	 * false writes the single legacy stream:core:results. Core consumes both.
	 */
	public boolean produceResult(GmmsMessage msg) {
		return produce(resultStreamKey(msg), msg, false);
	}

	public boolean isResultStreamSharded() {
		return !"false".equalsIgnoreCase(GmmsUtility.getInstance().getCommonProperty("CoreResultStreamSharded", "true"));
	}

	/**
	 * ssid: the customer (ossid) for DR results, the channel (rssid) otherwise, the other one when
	 * missing; shard by msgId so all parts of a split message share a stream.
	 */
	public String resultStreamKey(GmmsMessage msg) {
		if (msg == null || !isResultStreamSharded()) {
			return STR_CORE_RESULTS;
		}
		String type = msg.getMessageType();
		boolean drResult = GmmsMessage.MSG_TYPE_DELIVERY_REPORT_RESP.equalsIgnoreCase(type)
				|| GmmsMessage.MSG_TYPE_DELIVERY_REPORT.equalsIgnoreCase(type)
				|| GmmsMessage.MSG_TYPE_DELIVERY_REPORT_QUERY_RESP.equalsIgnoreCase(type);
		int ssid = drResult ? msg.getOSsID() : msg.getRSsID();
		if (ssid <= 0) {
			ssid = drResult ? msg.getRSsID() : msg.getOSsID();
		}
		String id = !isBlank(msg.getMsgID()) ? msg.getMsgID() : msg.getInMsgID();
		int totalShards = GmmsUtility.getInstance().getTotalShards();
		// the same ssid and key as calculateDrShardId (a DR result: the ossid of its dr:pending stream)
		int shard = totalShards <= 1 || isBlank(id) ? 0 : ShardHash.of(ssid, id, totalShards);
		return STR_CORE_RESULTS + ":" + ssid + ":" + shard;
	}

	/** stream:core:results and its sharded streams stream:core:results:{ssid}:{shard} */
	public static boolean isResultStream(String streamKey) {
		return streamKey != null && (STR_CORE_RESULTS.equals(streamKey) || streamKey.startsWith(STR_CORE_RESULTS + ":"));
	}

	public long getAutoClaimIdleMs() {
		return longProperty("RedisStreamAutoClaimIdleMs", 60000L);
	}

	public int getAutoClaimBatchSize() {
		return intProperty("RedisStreamAutoClaimBatchSize", 100);
	}

	public boolean isAutoClaimEnabled() {
		return Boolean.parseBoolean(GmmsUtility.getInstance().getCommonProperty("RedisStreamAutoClaimEnable", "true"));
	}

	public long getAutoClaimIntervalMs() {
		long interval = longProperty("RedisStreamAutoClaimIntervalMs", 300000L);
		return interval <= 0 ? 300000L : interval;
	}

	public int getAutoClaimMaxMessagesPerRun() {
		int max = intProperty("RedisStreamAutoClaimMaxMessagesPerRun", 1000);
		return max <= 0 ? 1000 : max;
	}

	/** per MQ master ("s0", "r1", ...): when the last full scan of its keyspace was */
	private final Map<String, Long> lastIndexFullScanMs = new HashMap<String, Long>();

	/**
	 * The stream keys matching pattern (a glob: * and ?): the members of STREAM_INDEX_KEY. The first call and then one
	 * call every RedisStreamIndexFullScanMinutes also SCANs the whole keyspace for "stream:*": adds the streams the index
	 * misses (written before the index existed) and removes the members that no longer exist.
	 */
	public Set<String> streamKeys(String pattern, boolean isSubmitMq) {
		com.king.redis.RedisConnection[] masters = redisClient.mqs(isSubmitMq);
		if (masters.length == 0 || masters[0] == null) {
			return null;
		}
		Set<String> out = new java.util.LinkedHashSet<String>();
		java.util.regex.Pattern re = globPattern(pattern);
		long every = Math.max(1, intProperty("RedisStreamIndexFullScanMinutes", 60)) * 60000L;
		for (int i = 0; i < masters.length; i++) {
			com.king.redis.RedisConnection c = masters[i];
			String slot = (isSubmitMq ? "s" : "r") + i;
			boolean full;
			synchronized (lastIndexFullScanMs) {
				long now = System.currentTimeMillis();
				Long last = lastIndexFullScanMs.get(slot);
				full = last == null || last == 0 || now - last >= every;
				if (full) {
					lastIndexFullScanMs.put(slot, now);
				}
			}
			if (full) {
				refreshStreamIndex(c, isSubmitMq);
			}
			Set<String> members = c.smembers(STREAM_INDEX_KEY);
			if (members == null) {
				continue;
			}
			for (String k : members) {
				if (re.matcher(k).matches()) {
					out.add(k);
				}
			}
		}
		return out;
	}

	/** the next streamKeys call (of each MQ Redis) also does the full scan, e.g. after streams were written around the index */
	public void scheduleStreamIndexFullScan() {
		synchronized (lastIndexFullScanMs) {
			lastIndexFullScanMs.clear();
		}
	}

	private void refreshStreamIndex(com.king.redis.RedisConnection c, boolean isSubmitMq) {
		long start = System.currentTimeMillis();
		Set<String> all = c.scanAll("stream:*");
		if (all == null) {
			return;
		}
		Set<String> indexed = c.smembers(STREAM_INDEX_KEY);
		List<String> missing = new ArrayList<String>();
		for (String k : all) {
			if (indexed == null || !indexed.contains(k)) {
				missing.add(k);
			}
		}
		if (!missing.isEmpty()) {
			c.sadd(STREAM_INDEX_KEY, missing);
		}
		int removed = 0;
		if (indexed != null) {
			for (String k : indexed) {
				// not found by the scan: gone (nothing to read or claim). Its doorbell goes with it in the same Lua: the
				// scripts add a stream to the index only when its doorbell is new, so with the doorbell left the stream
				// written again would stay out of the index until the next full scan
				if (!all.contains(k)) {
					String doorbell = getDoorbellZSet(k);
					List<String> keys = doorbell == null ? Arrays.asList(k, STREAM_INDEX_KEY) : Arrays.asList(k, STREAM_INDEX_KEY, doorbell);
					try {
						Object r = c.evalScript(UNINDEX_GONE_STREAM_LUA, keys, java.util.Collections.<String>emptyList());
						if (r instanceof Long && ((Long) r).longValue() > 0) {
							removed++;
						}
					} catch (Exception e) {
						logger.warn("Stream index: {} not removed: {}", k, e.getMessage());
					}
				}
			}
		}
		logger.info("Stream index refreshed by a full scan. isSubmitMq={}, streams={}, added={}, removed={}, costMs={}",
				isSubmitMq, all.size(), missing.size(), removed, System.currentTimeMillis() - start);
	}

	// KEYS: 1 stream, 2 index, 3 its doorbell (optional): both removed if the stream does not exist (checked in the Lua,
	// so a stream written meanwhile keeps them)
	private static final String UNINDEX_GONE_STREAM_LUA =
			"if redis.call('EXISTS', KEYS[1]) == 1 then return 0 end "
			+ "redis.call('SREM', KEYS[2], KEYS[1]) "
			+ "if KEYS[3] then redis.call('ZREM', KEYS[3], KEYS[1]) end "
			+ "return 1";

	static java.util.regex.Pattern globPattern(String glob) {
		StringBuilder b = new StringBuilder();
		for (char ch : glob.toCharArray()) {
			if (ch == '*') b.append(".*");
			else if (ch == '?') b.append('.');
			else b.append(java.util.regex.Pattern.quote(String.valueOf(ch)));
		}
		return java.util.regex.Pattern.compile(b.toString());
	}

	public List<String> listResponsibleStreams(String pattern, boolean isSubmitMq) {
		List<String> result = new ArrayList<String>();
		Set<String> streams = isSubmitMq ? streamKeys(pattern, true) : streamKeys(pattern, false);
		if (streams == null || streams.isEmpty()) {
			return result;
		}
		for (String streamKey : streams) {
			if (isResponsibleForStream(streamKey)) {
				result.add(streamKey);
			}
		}
		return result;
	}

	private long getStreamMaxLen() {
		long maxLen = longProperty("RedisStreamMaxLen", 1000000L);
		return maxLen <= 0 ? 1000000L : maxLen;
	}

	private boolean isApproximateTrimming() {
		return Boolean.parseBoolean(GmmsUtility.getInstance().getCommonProperty("RedisStreamTrimApproximate", "true"));
	}

	public boolean isServerDrShardFilterEnabled() {
		return Boolean.parseBoolean(GmmsUtility.getInstance().getCommonProperty("ServerDrStreamShardFilter", "false").trim());
	}

	private boolean isBackPressureEnabled() {
		return Boolean.parseBoolean(GmmsUtility.getInstance().getCommonProperty("RedisStreamBackPressureEnable", "false"));
	}

	private long getBackPressureBlockThreshold() {
		return longProperty("RedisStreamMonitor.BlockXLEN", 500000L);
	}

	private boolean isBackPressureBlocked(String streamKey, boolean isSubmitMq) {
		if (!isBackPressureEnabled()) {
			return false;
		}
		long blockThreshold = getBackPressureBlockThreshold();
		if (blockThreshold <= 0) {
			return false;
		}
		long len = streamLength(streamKey, isSubmitMq);
		if (len < blockThreshold) {
			return false;
		}
		logger.warn("[STREAM-BACKPRESSURE] module={} stream={} xlen={} blockThreshold={} isSubmitMq={} action=block",
				System.getProperty("module", ""), streamKey, len, blockThreshold, isSubmitMq);
		return true;
	}

	private boolean isGlobalPELMonitorEnabled() {
		return Boolean.parseBoolean(GmmsUtility.getInstance().getCommonProperty("RedisStreamGlobalPELMonitorEnable", "false"));
	}

	private long longProperty(String key, long defaultValue) {
		try {
			return Long.parseLong(GmmsUtility.getInstance().getCommonProperty(key, String.valueOf(defaultValue)).trim());
		} catch (Exception e) {
			return defaultValue;
		}
	}

	private int intProperty(String key, int defaultValue) {
		try {
			return Integer.parseInt(GmmsUtility.getInstance().getCommonProperty(key, String.valueOf(defaultValue)).trim());
		} catch (Exception e) {
			return defaultValue;
		}
	}

	private Thread pelMonitorThread;
	private volatile boolean pelMonitorRunning = false;
	private Thread backlogMonitorThread;
	private volatile boolean backlogMonitorRunning = false;

	private synchronized void startBacklogMonitor() {
		if (backlogMonitorRunning) {
			return;
		}
		backlogMonitorRunning = true;
		backlogMonitorThread = new Thread(new Runnable() {
			@Override
			public void run() {
				logger.info("RedisStreamBacklogMonitor started");
				while (backlogMonitorRunning) {
					try {
						if (isBacklogMonitorEnabled()) {
							scanBacklogByModuleRoleCycle();
						}
						Thread.sleep(getBacklogMonitorIntervalSeconds() * 1000L);
					} catch (InterruptedException e) {
						break;
					} catch (Exception e) {
						logger.error("RedisStreamBacklogMonitor error", e);
						try {
							Thread.sleep(30000L);
						} catch (InterruptedException ignored) {
							break;
						}
					}
				}
			}
		}, "RedisStreamBacklogMonitor");
		backlogMonitorThread.setDaemon(true);
		backlogMonitorThread.start();
	}

	private boolean isBacklogMonitorEnabled() {
		return Boolean.parseBoolean(GmmsUtility.getInstance().getCommonProperty("RedisStreamMonitor.Enable", "true").trim());
	}

	private int getBacklogMonitorIntervalSeconds() {
		int interval = intProperty("RedisStreamMonitor.IntervalSeconds", 60);
		return interval <= 0 ? 60 : interval;
	}

	private void scanBacklogByModuleRole() {
		String module = System.getProperty("module", "");
		String lowerModule = module == null ? "" : module.toLowerCase();
		String nodeId = System.getProperty("NodeID", "0");
		if (lowerModule.contains("core")) {
			scanBacklogPattern(STR_MT_PENDING_PREFIX + "*", "CoreMTGroup", ZSET_MT_PENDING_ACTIVE, true, "server_to_core");
			scanBacklogPattern(STR_INBOUND_DR_PREFIX + "*", "CoreInboundDRGroup", ZSET_INBOUND_DR_ACTIVE, false, "client_to_core");
			scanBacklogPattern(STR_CORE_RESULTS + "*", "CoreResultGroup", ZSET_CORE_RESULTS_ACTIVE, false, "result_to_core");
			scanBacklogPattern(STR_MQM_SUBMIT_PREFIX + "*", "CoreMQMSubmitGroup", ZSET_MQM_SUBMIT_ACTIVE, true, "mqm_to_core_submit");
			scanBacklogPattern(STR_MQM_REPORT_PREFIX + "*", "CoreMQMReportGroup", ZSET_MQM_REPORT_ACTIVE, false, "mqm_to_core_report");
		} else if (lowerModule.contains("commonhttpclient")) {
			scanBacklogPattern(STR_HTTP_SUBMIT_PREFIX + "*", "HttpClientSubmitGroup", ZSET_HTTP_SUBMIT_ACTIVE, true, "core_to_http_submit");
			scanBacklogPattern(STR_HTTP_DR_PREFIX + "*", "HttpClientDRGroup", ZSET_HTTP_DR_ACTIVE, false, "core_to_http_dr");
		} else if (lowerModule.contains("client")) {
			scanBacklogPattern(STR_MT_ROUTED_PREFIX + "*", "ClientOutboundSubmitGroup", ZSET_MT_ROUTED_ACTIVE, true, "core_to_client");
		} else if (lowerModule.contains("server")) {
			scanBacklogPattern(STR_DR_PENDING_PREFIX + "*", "ServerDrToCustomerGroup_" + nodeId,
					ZSET_DR_PENDING_ACTIVE, false, "core_to_server");
		}
	}

	/** per flow, the streams seen with entries: watched until they are empty, also while their doorbell is taken */
	private final Map<String, Set<String>> backlogStreams = new java.util.concurrent.ConcurrentHashMap<String, Set<String>>();
	private volatile int backlogCycle = 0;

	private void scanBacklogByModuleRoleCycle() {
		scanBacklogByModuleRole();
		backlogCycle++;
	}

	/**
	 * The streams of a flow: its doorbell members (streams with entries waiting) and the ones seen before;
	 * the whole keyspace is scanned only every RedisStreamMonitor.FullScanEveryCycles cycles, to find a
	 * stream with entries that lost its doorbell. XLEN, XPENDING and ZSCORE of all go in one pipeline;
	 * a stream without the group counts no pending entries (the group is not created here).
	 */
	private void scanBacklogPattern(String pattern, String groupName, String doorbellKey,
			boolean isSubmitMq, String flow) {
		Set<String> known = backlogStreams.get(flow);
		if (known == null) {
			known = backlogStreams.computeIfAbsent(flow, k -> java.util.concurrent.ConcurrentHashMap.newKeySet());
		}
		Set<String> streams = new java.util.TreeSet<String>(known);
		Set<String> rung = isSubmitMq ? redisClient.zrangeSubmitMq(doorbellKey, 0, -1) : redisClient.zrangeReportMq(doorbellKey, 0, -1);
		if (rung != null) {
			streams.addAll(rung);
		}
		int every = Math.max(1, intProperty("RedisStreamMonitor.FullScanEveryCycles", 10));
		if (backlogCycle % every == 0) {
			Set<String> all = isSubmitMq ? streamKeys(pattern, true) : streamKeys(pattern, false);
			if (all != null) {
				streams.addAll(all);
			}
		}
		final List<String> keys = new ArrayList<String>();
		for (String streamKey : streams) {
			if (streamKey.startsWith(pattern.substring(0, pattern.length() - 1)) && isResponsibleForStream(streamKey)) {
				keys.add(streamKey);
			}
		}
		long totalXlen = 0L;
		long totalPending = 0L;
		long doorbellMissing = 0L;
		if (!keys.isEmpty()) {
			final List<redis.clients.jedis.Response<Long>> xlens = new ArrayList<redis.clients.jedis.Response<Long>>();
			final List<redis.clients.jedis.Response<StreamPendingSummary>> pendings = new ArrayList<redis.clients.jedis.Response<StreamPendingSummary>>();
			final List<redis.clients.jedis.Response<Double>> scores = new ArrayList<redis.clients.jedis.Response<Double>>();
			// one pipeline per MQ master, over its streams (each stream's doorbell is on its master); keys sorted to match
			Map<com.king.redis.RedisConnection, List<String>> byMaster = new java.util.LinkedHashMap<com.king.redis.RedisConnection, List<String>>();
			for (String k : keys) {
				byMaster.computeIfAbsent(redisClient.mq(k, isSubmitMq), x -> new ArrayList<String>()).add(k);
			}
			keys.clear();
			for (Map.Entry<com.king.redis.RedisConnection, List<String>> e : byMaster.entrySet()) {
				final List<String> mine = e.getValue();
				keys.addAll(mine);
				e.getKey().runPipeline(pl -> {
					for (String k : mine) {
						xlens.add(pl.xlen(k));
						pendings.add(pl.xpending(k, groupName));
						scores.add(pl.zscore(doorbellKey, k));
					}
				});
			}
			long[] xlenOf = new long[keys.size()];
			long[] pendingOf = new long[keys.size()];
			List<String> unrung = new ArrayList<String>();
			for (int i = 0; i < keys.size(); i++) {
				String streamKey = keys.get(i);
				long xlen = responseLong(xlens.get(i));
				if (xlen <= 0) {
					known.remove(streamKey);
					continue;
				}
				known.add(streamKey);
				totalXlen += xlen;
				xlenOf[i] = xlen;
				long pending = 0L;
				try {
					StreamPendingSummary sum = pendings.get(i).get();
					pending = sum == null ? 0L : sum.getTotal();
				} catch (Exception e) {
					// NOGROUP: no consumer read this stream yet
				}
				totalPending += pending;
				pendingOf[i] = pending;
				Double score = null;
				try {
					score = scores.get(i).get();
				} catch (Exception e) {
					// counted as without a doorbell
				}
				if (score == null) {
					unrung.add(streamKey);
				}
			}
			// without a doorbell now is mostly a stream being processed (its consumer took the doorbell and rings it
			// again after the ack): missing only when it was also without one at the last check with the same first
			// entry, i.e. nobody read it in between
			Map<String, String> firstNow = firstEntries(unrung, isSubmitMq);
			Map<String, String> before = unrungBefore.put(flow, firstNow);
			for (int i = 0; i < keys.size(); i++) {
				if (xlenOf[i] <= 0) {
					continue;
				}
				String streamKey = keys.get(i);
				String first = firstNow.get(streamKey);
				boolean missingDoorbell = first != null && before != null && first.equals(before.get(streamKey));
				if (missingDoorbell) {
					doorbellMissing++;
				}
				logBacklogIfNeeded(flow, streamKey, groupName, xlenOf[i], pendingOf[i], missingDoorbell, isSubmitMq);
			}
		} else {
			unrungBefore.remove(flow);
		}
		MetricsCollector.getInstance().setGauge(MetricsNames.gauge("redis.stream." + flow, "xlen"), totalXlen);
		MetricsCollector.getInstance().setGauge(MetricsNames.gauge("redis.stream." + flow, "pending"), totalPending);
		MetricsCollector.getInstance().setGauge(MetricsNames.gauge("redis.stream." + flow, "doorbell_missing"), doorbellMissing);
		MetricsCollector.getInstance().setGauge(MetricsNames.gauge("redis.stream." + flow, "streams"), known.size());
	}

	/** per flow, the streams without a doorbell at the last check and their first entry id */
	private final Map<String, Map<String, String>> unrungBefore = new java.util.concurrent.ConcurrentHashMap<String, Map<String, String>>();

	/** the id of the first entry of each stream (one pipeline per MQ master); a stream emptied meanwhile is left out */
	private Map<String, String> firstEntries(List<String> streams, boolean isSubmitMq) {
		Map<String, String> out = new HashMap<String, String>();
		if (streams.isEmpty()) {
			return out;
		}
		Map<com.king.redis.RedisConnection, List<String>> byMaster = new java.util.LinkedHashMap<com.king.redis.RedisConnection, List<String>>();
		for (String k : streams) {
			byMaster.computeIfAbsent(redisClient.mq(k, isSubmitMq), x -> new ArrayList<String>()).add(k);
		}
		for (Map.Entry<com.king.redis.RedisConnection, List<String>> e : byMaster.entrySet()) {
			final List<String> mine = e.getValue();
			final List<redis.clients.jedis.Response<List<redis.clients.jedis.resps.StreamEntry>>> firsts =
					new ArrayList<redis.clients.jedis.Response<List<redis.clients.jedis.resps.StreamEntry>>>();
			try {
				e.getKey().runPipeline(pl -> {
					for (String k : mine) {
						firsts.add(pl.xrange(k, "-", "+", 1));
					}
				});
				for (int i = 0; i < mine.size(); i++) {
					List<redis.clients.jedis.resps.StreamEntry> l = firsts.get(i).get();
					if (l != null && !l.isEmpty()) {
						out.put(mine.get(i), l.get(0).getID().toString());
					}
				}
			} catch (Exception ex) {
				// not known this time: not counted as missing
				logger.debug("first entries not read: {}", ex.toString());
			}
		}
		return out;
	}

	private static long responseLong(redis.clients.jedis.Response<Long> r) {
		try {
			Long v = r.get();
			return v == null ? 0L : v;
		} catch (Exception e) {
			return 0L;
		}
	}

	private void logBacklogIfNeeded(String flow, String streamKey, String groupName, long xlen,
			long pending, boolean missingDoorbell, boolean isSubmitMq) {
		long warnXlen = longProperty("RedisStreamMonitor.WarnXLEN", 100000L);
		long warnPending = longProperty("RedisStreamMonitor.WarnPending", 10000L);
		boolean warn = xlen >= warnXlen || pending >= warnPending || missingDoorbell;
		if (!warn) {
			return;
		}
		logger.warn("[STREAM-BACKLOG] module={} flow={} stream={} group={} xlen={} pending={} doorbellMissing={} "
				+ "warnXlen={} warnPending={} isSubmitMq={}",
				System.getProperty("module", ""), flow, streamKey, groupName, xlen, pending, missingDoorbell,
				warnXlen, warnPending, isSubmitMq);
	}

	public synchronized void startPELMonitor() {
		if (pelMonitorRunning) return;
		pelMonitorRunning = true;
		pelMonitorThread = new Thread(new Runnable() {
			@Override
			public void run() {
				logger.info("PELMonitorThread started");
				while (pelMonitorRunning) {
					try {
						Thread.sleep(30000);
						Set<String> allNodes = redisClient.getStateRedis().smembers("system:server:nodes");
						if (allNodes == null || allNodes.isEmpty()) continue;
						
						String myNodeId = GmmsUtility.getInstance().getNodeId();
						if (myNodeId == null || myNodeId.isEmpty()) myNodeId = System.getProperty("NodeID", "0");
						
						for (String otherNodeId : allNodes) {
							if (otherNodeId.equals(myNodeId)) continue;
							
							// Scan DR streams
							scanAndClaimStreams(STR_DR_PENDING_PREFIX + "*", "ServerDrToCustomerGroup_" + otherNodeId, "c_" + myNodeId, false);
							// Scan MT streams
							scanAndClaimStreams(STR_MT_PENDING_PREFIX + "*", "CoreMTGroup", "c_" + myNodeId, true);
						}
					} catch (InterruptedException e) {
						break;
					} catch (Exception e) {
						logger.error("PELMonitorThread Error", e);
					}
				}
			}
		}, "PELMonitorThread");
		pelMonitorThread.setDaemon(true);
		pelMonitorThread.start();
	}
	
	private void scanAndClaimStreams(String pattern, String groupName, String consumerName, boolean isSubmitMq) {
		try {
			Set<String> streams = isSubmitMq 
				? streamKeys(pattern, true)
				: streamKeys(pattern, false);
				
			if (streams != null) {
				for (String streamKey : streams) {
					// H-8: PEL 接管也必须遵守分片责任，只接管本节点负责 shard 内其他(死亡)消费者的 pending，
					// 否则越权拉取非属主分片消息会破坏 SAR 多段/CSM 的分片有序性。与 scanBacklogPattern 一致。
					if (!isResponsibleForStream(streamKey)) {
						continue;
					}
					List<GmmsMessage> claimed = autoClaimBatch(streamKey, groupName, consumerName,
							getAutoClaimIdleMs(), getAutoClaimBatchSize(), isSubmitMq);
					if (claimed != null && !claimed.isEmpty()) {
						triggerDoorbell(streamKey, isSubmitMq);
					}
				}
			}
		} catch (Exception e) {
			logger.warn("scanAndClaimStreams error for pattern " + pattern, e);
		}
	}

	// KEYS: 1 source stream, 2 dead letter stream
	// ARGV: 1 group, 2 id, 3 reason, 4 deliveries, 5 consumer, 6 nowMs, 7 maxLen
	private static final String DEAD_LETTER_LUA =
			"local e = redis.call('XRANGE', KEYS[1], ARGV[2], ARGV[2]) "
			+ "if #e == 0 then redis.call('XACK', KEYS[1], ARGV[1], ARGV[2]) return {0, ''} end "
			+ "local f = {'reason', ARGV[3], 'sourceStream', KEYS[1], 'sourceRedisId', ARGV[2], "
			+ "  'sourceGroup', ARGV[1], 'sourceConsumer', ARGV[5], 'deliveries', ARGV[4], 'createdAt', ARGV[6]} "
			+ "local src = e[1][2] "
			+ "local body = '' "
			+ "for i = 1, #src, 2 do "
			+ "  f[#f+1] = src[i] f[#f+1] = src[i+1] "
			+ "  if src[i] == 'body' then body = src[i+1] end "
			+ "end "
			+ "redis.call('XADD', KEYS[2], 'MAXLEN', '~', ARGV[7], '*', unpack(f)) "
			+ "redis.call('SADD', '" + STREAM_INDEX_KEY + "', KEYS[2]) "
			+ "redis.call('XACK', KEYS[1], ARGV[1], ARGV[2]) "
			+ "redis.call('XDEL', KEYS[1], ARGV[2]) "
			+ "return {1, body}";

	/** Deliveries after which a pending entry goes to the dead letter stream; 0 = no limit. */
	public int getMaxDeliveries() {
		return intProperty("RedisStreamMaxDeliveries", 10);
	}

	/**
	 * Recover pending entries idle for minIdleMs (auto-claim): entries delivered
	 * RedisStreamMaxDeliveries times already go to stream:dlq:submit / stream:dlq:report and
	 * leave the source stream; the others are claimed for consumerName and returned.
	 */
	public List<GmmsMessage> recoverPending(String streamKey, String groupName, String consumerName,
			long minIdleMs, int count, boolean isSubmitMq) {
		List<GmmsMessage> messages = new ArrayList<GmmsMessage>();
		if (count <= 0) {
			return messages;
		}
		com.king.redis.RedisConnection c = redisClient.mq(streamKey, isSubmitMq);
		int max = getMaxDeliveries();
		List<StreamEntryID> claim = new ArrayList<StreamEntryID>();
		for (redis.clients.jedis.resps.StreamPendingEntry p : c.xpendingIdle(streamKey, groupName, minIdleMs, count)) {
			if (max > 0 && p.getDeliveredTimes() >= max) {
				deadLetterMaxDeliveries(c, streamKey, groupName, p, isSubmitMq);
			} else {
				claim.add(p.getID());
			}
		}
		if (claim.isEmpty()) {
			return messages;
		}
		for (StreamEntry se : c.xclaimIds(streamKey, groupName, consumerName, minIdleMs, claim)) {
			if (se == null || se.getFields() == null) {
				continue;
			}
			GmmsMessage msg = SerializableHandler.convertRedisMssage2GmmsMessage(se.getFields().get("body"));
			if (msg != null) {
				msg.setRedisStreamID(se.getID().toString());
				msg.setRedisStreamKey(streamKey);
				msg.setRedisFence(parseStreamFence(se.getFields().get("fence"))); // C-9
				msg.setAttachedOriginal(se.getFields().get(ORIGINAL_FIELD));
				msg.setRedisStreamMessageType(msg.getMessageType());
				messages.add(msg);
				logStreamTrace("STREAM-CLAIM", streamKey, groupName, consumerName,
						se.getID().toString(), msg, isSubmitMq, "minIdleMs=" + minIdleMs + " result=claimed");
			} else {
				deadLetterDeserializeFailure("STREAM-CLAIM", streamKey, groupName, consumerName,
						se.getID().toString(), se.getFields(), isSubmitMq, "minIdleMs=" + minIdleMs);
			}
		}
		return messages;
	}

	private void deadLetterMaxDeliveries(com.king.redis.RedisConnection c, String streamKey, String groupName,
			redis.clients.jedis.resps.StreamPendingEntry p, boolean isSubmitMq) {
		String dlqKey = isSubmitMq ? STR_DLQ_SUBMIT : STR_DLQ_REPORT;
		String id = p.getID().toString();
		try {
			List<?> r = (List<?>) c.evalScript(DEAD_LETTER_LUA, Arrays.asList(streamKey, dlqKey),
					Arrays.asList(groupName, id, "max_deliveries", String.valueOf(p.getDeliveredTimes()),
							String.valueOf(p.getConsumerName()), String.valueOf(System.currentTimeMillis()),
							String.valueOf(getStreamMaxLen())));
			if (!"1".equals(String.valueOf(r.get(0)))) {
				logger.warn("[STREAM-DLQ] pending entry already gone, removed from PEL. stream={}, redisId={}", streamKey, id);
				return;
			}
			GmmsMessage msg = SerializableHandler.convertRedisMssage2GmmsMessage(String.valueOf(r.get(1)));
			incrementStreamCounter(MetricsNames.FLOW_IN, streamKey, msg, MetricsNames.ACTION_DEAD_LETTER);
			logger.error("[STREAM-DLQ] moved to {} after {} deliveries. msgId={}, stream={}, group={}, redisId={}",
					dlqKey, p.getDeliveredTimes(), msg == null ? null : msg.getMsgID(), streamKey, groupName, id);
		} catch (Exception e) {
			logger.error("[STREAM-DLQ] dead letter failed, entry stays pending. stream=" + streamKey + ", redisId=" + id, e);
		}
	}

	/**
	 * Keep entries this consumer read but put off (window full, no rate permit): reset their idle
	 * time so auto-claim leaves them alone, without counting a delivery. Errors are thrown.
	 *
	 * @return the ids still pending (acked or deleted meanwhile are left out)
	 */
	public List<String> keepPending(String streamKey, String groupName, String consumerName,
			List<String> ids, boolean isSubmitMq) {
		com.king.redis.RedisConnection c = redisClient.mq(streamKey, isSubmitMq);
		return c.xclaimJustIds(streamKey, groupName, consumerName, ids);
	}

	public List<GmmsMessage> autoClaimBatch(String streamKey, String groupName, String consumerName, 
			long minIdleMs, int count, boolean isSubmitMq) {
		if (count <= 0) {
			return new ArrayList<GmmsMessage>();
		}
		
		Map.Entry<StreamEntryID, List<StreamEntry>> result = isSubmitMq
			? redisClient.xautoclaimSubmitMq(streamKey, groupName, consumerName, minIdleMs, 
					AUTOCLAIM_START_ID, count)
			: redisClient.xautoclaimReportMq(streamKey, groupName, consumerName, minIdleMs, 
					AUTOCLAIM_START_ID, count);

		List<GmmsMessage> messages = new ArrayList<>();
		if (result == null || result.getValue() == null) return messages;

		for (StreamEntry se : result.getValue()) {
			String body = se.getFields().get("body");
			GmmsMessage msg = SerializableHandler.convertRedisMssage2GmmsMessage(body);
			if (msg != null) {
				msg.setRedisStreamID(se.getID().toString());
				msg.setRedisStreamKey(streamKey);
				msg.setRedisFence(parseStreamFence(se.getFields().get("fence"))); // C-9
				msg.setAttachedOriginal(se.getFields().get(ORIGINAL_FIELD));
				msg.setRedisStreamMessageType(msg.getMessageType());
				messages.add(msg);
				logStreamTrace("STREAM-CLAIM", streamKey, groupName, consumerName,
						se.getID().toString(), msg, isSubmitMq,
						"minIdleMs=" + minIdleMs + " result=claimed");
			} else {
				deadLetterDeserializeFailure("STREAM-CLAIM", streamKey, groupName, consumerName,
						se.getID().toString(), se.getFields(), isSubmitMq, "minIdleMs=" + minIdleMs);
			}
		}
		return messages;
	}
}
