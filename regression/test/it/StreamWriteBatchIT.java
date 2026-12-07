package it;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import com.king.gmms.GmmsUtility;
import com.king.gmms.domain.A2PCustomerInfo;
import com.king.gmms.messagequeue.StreamQueueManager;
import com.king.gmms.messagequeue.StreamWriteBatcher;
import com.king.message.gmms.GmmsMessage;
import com.king.redis.RedisClient;
import com.king.redis.RedisConnection;

/**
 * Stream writes in batches (docs/减少每条消息Redis命令数设计.md 3.1, 3.1.1): who takes part (cm StreamWriteBatch of the
 * stream's ssid, else StreamWriteBatchDefault, default 0), many threads written with fewer Lua calls, every write
 * answered with its own id, a failing item alone failed, the DR result and the ack of its DR in the same batch.
 */
public class StreamWriteBatchIT extends ItSupport {
	static StreamQueueManager q;

	public static void main(String[] args) throws Exception {
		try {
			run();
		} catch (Throwable t) {
			t.printStackTrace(System.out);
			failures++;
		}
		exit();
	}

	static void run() throws Exception {
		boot();
		q = StreamQueueManager.getInstance();

		// ---- who takes part ----
		check(StreamWriteBatcher.ssidOf("stream:mt:pending:56:7") == 56 && StreamWriteBatcher.ssidOf("stream:core:results:8888:3") == 8888
				&& StreamWriteBatcher.ssidOf("stream:core:inbound-dr:9:0") == 9 && StreamWriteBatcher.ssidOf("stream:dr:pending:56:MultiSmppServer1:0") == -1
				&& StreamWriteBatcher.ssidOf("stream:core:results") == -1,
				"SWB-01 the ssid of the batched streams (MT, result, vendor DR), -1 for the others");
		A2PCustomerInfo c56 = GmmsUtility.getInstance().getCustomerManager().getCustomerBySSID(56);
		check(c56 != null && c56.getStreamWriteBatch() == -1 && !StreamWriteBatcher.enabledFor(56),
				"SWB-02 not set in cm, StreamWriteBatchDefault not set: not batched (default 0)");
		props.setProperty("StreamWriteBatchDefault", "1");
		check(StreamWriteBatcher.enabledFor(56), "SWB-03 StreamWriteBatchDefault=1: batched");
		c56.setStreamWriteBatch(0);
		check(!StreamWriteBatcher.enabledFor(56), "SWB-04 cm StreamWriteBatch:0 keeps the ssid out with the default 1");
		props.setProperty("StreamWriteBatchDefault", "0");
		c56.setStreamWriteBatch(1);
		check(StreamWriteBatcher.enabledFor(56), "SWB-05 cm StreamWriteBatch:1 takes part with the default 0");

		// ---- many threads, one master: fewer Lua calls, each its own entry ----
		props.setProperty("StreamWriteBatchInFlight", "1");
		props.setProperty("StreamWriteBatchMaxWaitMs", "200");
		final int n = 200;
		final List<GmmsMessage> msgs = new ArrayList<GmmsMessage>();
		for (int i = 0; i < n; i++) {
			msgs.add(mt("SWB" + i, 56, -1, 0));
		}
		final AtomicInteger ok = new AtomicInteger();
		final CountDownLatch go = new CountDownLatch(1), end = new CountDownLatch(n);
		long lua = AttemptBatchIT.lua();
		for (int i = 0; i < n; i++) {
			final GmmsMessage m = msgs.get(i);
			new Thread(() -> {
				try {
					go.await();
					if (q.produceSubmitMessage(m) && m.getRedisStreamID() != null) {
						ok.incrementAndGet();
					}
				} catch (Exception e) {
					e.printStackTrace(System.out);
				} finally {
					end.countDown();
				}
			}).start();
		}
		go.countDown();
		end.await();
		long calls = AttemptBatchIT.lua() - lua;
		long written = 0;
		java.util.Set<String> ids = new java.util.HashSet<String>();
		for (GmmsMessage m : msgs) {
			ids.add(m.getRedisStreamID());
		}
		written = streamLen("stream:mt:pending:56:*");
		check(ok.get() == n && ids.size() == n && written >= n,
				"SWB-06 " + n + " threads: every MT written with its own id (ok " + ok.get() + ", ids " + ids.size() + ", in the streams " + written + ")");
		check(calls < n / 2, "SWB-07 with fewer Lua calls than writes: " + calls + " for " + n);

		// ---- one item failing alone ----
		RedisConnection mq = RedisClient.getInstance().mq("stream:mt:pending:56:0", true);
		jedis.set("stream:mt:pending:56:9999", "not a stream");
		StreamWriteBatcher.Item bad = new StreamWriteBatcher.Item("stream:mt:pending:56:9999", StreamQueueManager.ZSET_MT_PENDING_ACTIVE,
				System.currentTimeMillis(), Arrays.asList("body", "x"), null, null, null);
		StreamWriteBatcher.Item good = new StreamWriteBatcher.Item("stream:mt:pending:56:9998", StreamQueueManager.ZSET_MT_PENDING_ACTIVE,
				System.currentTimeMillis(), Arrays.asList("body", "y"), null, null, null);
		Method exec = StreamWriteBatcher.class.getDeclaredMethod("execute", RedisConnection.class, List.class, long.class, boolean.class);
		exec.setAccessible(true);
		exec.invoke(StreamWriteBatcher.getInstance(), mq, Arrays.asList(bad, good), 1000L, true);
		check(bad.id() == null && bad.error() != null && good.id() != null && jedis.xlen("stream:mt:pending:56:9998") == 1,
				"SWB-08 a key of another type fails its item only, the other of the batch is written");
		jedis.del("stream:mt:pending:56:9999", "stream:mt:pending:56:9998");
		jedis.zrem(StreamQueueManager.ZSET_MT_PENDING_ACTIVE, "stream:mt:pending:56:9998");

		// ---- the DR result and the ack of its DR entry ----
		String drStream = "stream:dr:pending:56:MultiSmppServer1:0";
		jedis.del(drStream);
		jedis.xgroupCreate(drStream, "SWBGroup", new redis.clients.jedis.StreamEntryID("0-0"), true);
		redis.clients.jedis.StreamEntryID drId = jedis.xadd(drStream, redis.clients.jedis.StreamEntryID.NEW_ENTRY,
				java.util.Collections.singletonMap("body", "dr"));
		jedis.xreadGroup("SWBGroup", "c1", redis.clients.jedis.params.XReadGroupParams.xReadGroupParams().count(1),
				java.util.Collections.singletonMap(drStream, redis.clients.jedis.StreamEntryID.UNRECEIVED_ENTRY));
		GmmsMessage res = mt("SWBDR", 56, 8888, 0);
		res.setMessageType(GmmsMessage.MSG_TYPE_DELIVERY_REPORT_RESP);
		String resultStream = q.resultStreamKey(res);
		boolean r = q.produceResultAndAck(res, drStream, "SWBGroup", drId.toString());
		check(r && res.getRedisStreamID() != null && jedis.xlen(drStream) == 0 && jedis.xpending(drStream, "SWBGroup").getTotal() == 0
				&& resultStream.startsWith("stream:core:results:56:"),
				"SWB-09 batched DR result (customer 56): written to " + resultStream + ", its DR entry acked and deleted");

		// ---- back to the default: written one by one as before ----
		c56.setStreamWriteBatch(-1);
		lua = AttemptBatchIT.lua();
		GmmsMessage one = mt("SWBONE", 56, -1, 0);
		check(q.produceSubmitMessage(one) && AttemptBatchIT.lua() - lua == 1, "SWB-10 not batched: one Lua for the write as before");

		// ---- at most StreamWriteBatchMax a Lua ----
		c56.setStreamWriteBatch(1);
		props.setProperty("StreamWriteBatchMax", "4");
		props.setProperty("StreamWriteBatchInFlight", "1");
		final int n2 = 100;
		final AtomicInteger ok2 = new AtomicInteger();
		final CountDownLatch go2 = new CountDownLatch(1), end2 = new CountDownLatch(n2);
		long lua2 = AttemptBatchIT.lua();
		for (int i = 0; i < n2; i++) {
			final GmmsMessage m = mt("SWBM" + i, 56, -1, 0);
			new Thread(() -> {
				try {
					go2.await();
					if (q.produceSubmitMessage(m)) ok2.incrementAndGet();
				} catch (Exception e) {
					e.printStackTrace(System.out);
				} finally {
					end2.countDown();
				}
			}).start();
		}
		go2.countDown();
		end2.await();
		long calls2 = AttemptBatchIT.lua() - lua2;
		check(ok2.get() == n2 && calls2 >= n2 / 4, "SWB-11 StreamWriteBatchMax=4: every write done, at least " + (n2 / 4)
				+ " Lua for " + n2 + " (at most 4 a Lua): " + calls2);
		props.setProperty("StreamWriteBatchMax", "64");

		// ---- a write that waits longer than StreamWriteBatchMaxWaitMs goes on its own ----
		java.lang.reflect.Field lanesF = StreamWriteBatcher.class.getDeclaredField("lanes");
		lanesF.setAccessible(true);
		Map<?, ?> lanes = (Map<?, ?>) lanesF.get(StreamWriteBatcher.getInstance());
		Object lane = lanes.get(mq);
		java.lang.reflect.Field inFlight = lane.getClass().getDeclaredField("inFlight");
		inFlight.setAccessible(true);
		synchronized (lane) {
			inFlight.setInt(lane, 1);   // a batch on its way that never comes back
		}
		props.setProperty("StreamWriteBatchMaxWaitMs", "300");
		c56.setStreamWriteBatchMaxWaitMs(-1);
		GmmsMessage w = mt("SWBWAIT", 56, -1, 0);
		long t0 = System.currentTimeMillis();
		boolean wrote = q.produceSubmitMessage(w);
		long waited = System.currentTimeMillis() - t0;
		check(wrote && w.getRedisStreamID() != null && waited >= 300 && waited < 2000,
				"SWB-12 the batch in flight does not come back: written on its own after StreamWriteBatchMaxWaitMs (" + waited + " ms)");
		c56.setStreamWriteBatchMaxWaitMs(50);
		GmmsMessage w2 = mt("SWBWAIT2", 56, -1, 0);
		t0 = System.currentTimeMillis();
		q.produceSubmitMessage(w2);
		long waited2 = System.currentTimeMillis() - t0;
		check(w2.getRedisStreamID() != null && waited2 >= 50 && waited2 < 300,
				"SWB-13 cm StreamWriteBatchMaxWaitMs:50 of the customer over GmmsConfig's 300: " + waited2 + " ms");
		synchronized (lane) {
			inFlight.setInt(lane, 0);
		}
		c56.setStreamWriteBatchMaxWaitMs(-1);

		// ---- the whole Lua fails (a key of another type that is not pcall'd): every write of the batch fails ----
		String bell = StreamQueueManager.ZSET_MT_PENDING_ACTIVE;
		String saved = jedis.type(bell);
		java.util.Set<redis.clients.jedis.resps.Tuple> bells = "zset".equals(saved) ? new java.util.HashSet<>(jedis.zrangeWithScores(bell, 0, -1)) : null;
		jedis.del(bell);
		jedis.set(bell, "not a zset");
		GmmsMessage f = mt("SWBFAIL", 56, -1, 0);
		boolean failed = !q.produceSubmitMessage(f);
		jedis.del(bell);
		if (bells != null) for (redis.clients.jedis.resps.Tuple t : bells) jedis.zadd(bell, t.getScore(), t.getElement());
		check(failed, "SWB-14 the batch Lua fails: the write reports failure (the Server answers the submit with an error)");
		c56.setStreamWriteBatch(-1);
	}
}
