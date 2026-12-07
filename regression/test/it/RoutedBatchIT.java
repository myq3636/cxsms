package it;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.king.gmms.messagequeue.StreamAttempt;
import com.king.gmms.messagequeue.StreamQueueManager;
import com.king.message.gmms.GmmsMessage;
import com.king.redis.RedisClient;

import redis.clients.jedis.StreamEntryID;

/**
 * The routed MTs of a batch of MTs written with one Lua per submit master before the batch ack (CoreRoutedBatchProduce,
 * docs/减少每条消息Redis命令数设计.md 3.2), driven as MTStreamConsumer does: nothing written while the batch is processed,
 * all of it with the flush, with their outbox entries and part fields; a crash after the flush and before the ack, the
 * entries redelivered one by one: nothing written twice; an entry not committed: its MT not written.
 */
public class RoutedBatchIT extends ItSupport {
	static final String ROUTED_8 = "stream:mt:routed:8:*";

	public static void main(String[] args) throws Exception {
		try {
			run();
		} catch (Throwable t) {
			t.printStackTrace(System.out);
			failures++;
		}
		exit();
	}

	/** -Drb.masters=3: three submit and report masters (16379, 16382, 16383), as MultiMaster3IT: most MTs go to a
	 * routed stream on another master than their marker, the part field on a copy of the marker there */
	static final int M = Integer.getInteger("rb.masters", 1);

	static final int[] PORTS = M == 3 ? new int[] { 16379, 16382, 16383 } : new int[] { 16379 };

	/** the routed MT parts of msgId on every master */
	static int routed(String msgId) {
		int n = 0;
		for (int port : PORTS) {
			try (redis.clients.jedis.Jedis j = new redis.clients.jedis.Jedis("127.0.0.1", port)) {
				for (String k : j.keys(ROUTED_8)) {
					if (!"stream".equals(j.type(k))) continue;
					for (redis.clients.jedis.resps.StreamEntry e : j.xrange(k, (StreamEntryID) null, (StreamEntryID) null)) {
						GmmsMessage m = com.king.redis.SerializableHandler.convertRedisMssage2GmmsMessage(e.getFields().get("body"));
						if (m != null && msgId.equals(m.getMsgID())) n++;
					}
				}
			}
		}
		return n;
	}

	/** EVAL / EVALSHA calls so far on every master */
	static long luaAll() {
		long n = 0;
		for (int port : PORTS) {
			try (redis.clients.jedis.Jedis j = new redis.clients.jedis.Jedis("127.0.0.1", port)) {
				for (String l : j.info("commandstats").split("\r?\n")) {
					if (l.startsWith("cmdstat_eval:") || l.startsWith("cmdstat_evalsha:")) {
						n += Long.parseLong(l.replaceAll("^[^:]+:calls=(\\d+),.*", "$1"));
					}
				}
			}
		}
		return n;
	}

	static long keysOnAll(String pattern) {
		long n = 0;
		for (int port : PORTS) {
			try (redis.clients.jedis.Jedis j = new redis.clients.jedis.Jedis("127.0.0.1", port)) {
				n += j.keys(pattern).size();
			}
		}
		return n;
	}

	/** the Jedis of the submit master of a key */
	static redis.clients.jedis.Jedis on(String key) {
		return RedisClient.getInstance().submitMq(key).getJedis();
	}

	/** what auto-claim would hand over: the pending entry of m re-read, on its master */
	static GmmsMessage again(GmmsMessage m) {
		String key = CoreE2EIT.pendingKey(m);
		try (redis.clients.jedis.Jedis j = on(key)) {
			Map.Entry<StreamEntryID, List<redis.clients.jedis.resps.StreamEntry>> c = j.xautoclaim(key, "CoreMTGroup",
					CoreE2EIT.CONSUMER, 0, new StreamEntryID(0, 0), redis.clients.jedis.params.XAutoClaimParams.xAutoClaimParams().count(10));
			for (redis.clients.jedis.resps.StreamEntry e : c.getValue()) {
				GmmsMessage g = com.king.redis.SerializableHandler.convertRedisMssage2GmmsMessage(e.getFields().get("body"));
				if (g != null && m.getMsgID().equals(g.getMsgID())) {
					g.setRedisStreamID(e.getID().toString());
					g.setRedisStreamKey(key);   // as consumeBatch: the attempt's marker is on this stream's master
					return g;
				}
			}
		}
		throw new IllegalStateException("not claimed: " + m.getMsgID());
	}

	static long pendingOf(GmmsMessage m) {
		String key = CoreE2EIT.pendingKey(m);
		try (redis.clients.jedis.Jedis j = on(key)) {
			return j.xpending(key, "CoreMTGroup").getTotal();
		}
	}

	static void run() throws Exception {
		if (M == 3) {
			String home = System.getProperty("a2p_home");
			java.nio.file.Path gc = java.nio.file.Paths.get(home + "Gmms/GmmsConfig.properties");
			java.nio.file.Files.write(gc, (new String(java.nio.file.Files.readAllBytes(gc), "UTF-8")
					+ "\nRedis_submit_masters=127.0.0.1:16379,127.0.0.1:16382,127.0.0.1:16383\nRedis_submit_slaves=127.0.0.1:16379,127.0.0.1:16382,127.0.0.1:16383\n"
					+ "Redis_report_masters=127.0.0.1:16379,127.0.0.1:16382,127.0.0.1:16383\nRedis_report_slaves=127.0.0.1:16379,127.0.0.1:16382,127.0.0.1:16383\n"
					+ "TotalShards=120\nMyShards=0-119\nStreamShardsDefault=12\n").getBytes("UTF-8"));
			new redis.clients.jedis.Jedis("127.0.0.1", 16382).flushAll();
			new redis.clients.jedis.Jedis("127.0.0.1", 16383).flushAll();
		}
		boot();
		StreamQueueManager q = StreamQueueManager.getInstance();
		props.setProperty("CoreMtLeaseMs", "1000");
		check(StreamQueueManager.routedBatchProduceEnabled(), "RB-00 CoreRoutedBatchProduce on by default");

		String[] ids = { "8888_RB1", "8888_RB2", "8888_RB3", "8888_RB5", "8888_RB6", "8888_RB7" };
		List<GmmsMessage> in = new ArrayList<GmmsMessage>();
		int r = 0;
		for (String id : ids) {
			GmmsMessage m = mt(id, 8888, -1, 0);
			m.setRecipientAddress("86138000000" + (10 + r++));   // other shards, other masters with three
			in.add(CoreE2EIT.produced(q, m));
		}
		// read back from their streams (by shard), as the consumer would
		List<GmmsMessage> read = new ArrayList<GmmsMessage>();
		Map<GmmsMessage, String> streamOf = new java.util.IdentityHashMap<GmmsMessage, String>();
		java.util.Set<String> pendingKeys = new java.util.TreeSet<String>();
		for (GmmsMessage m : in) {
			pendingKeys.add(CoreE2EIT.pendingKey(m));
		}
		for (String k : pendingKeys) {
			q.createGroup(k, "CoreMTGroup", true);
			Map<String, StreamEntryID> qq = new HashMap<String, StreamEntryID>();
			qq.put(k, StreamEntryID.UNRECEIVED_ENTRY);
			List<GmmsMessage> l = q.consumeBatch("CoreMTGroup", CoreE2EIT.CONSUMER, 100, qq, true);
			if (l != null) {
				for (GmmsMessage m : l) {
					if (m.getMsgID().startsWith("8888_RB")) {
						streamOf.put(m, k);
						read.add(m);
					}
				}
			}
		}
		check(read.size() == ids.length, "RB-01 the MTs read back (" + read.size() + ")");
		Map<String, List<GmmsMessage>> byStream = new HashMap<String, List<GmmsMessage>>();
		for (GmmsMessage m : read) {
			byStream.computeIfAbsent(streamOf.get(m), k -> new ArrayList<GmmsMessage>()).add(m);
		}

		// ---- processed as a batch, flushed, crashed before the ack ----
		long lua = luaAll();
		long flushLua = 0;
		boolean noneBefore = true;
		for (Map.Entry<String, List<GmmsMessage>> e : byStream.entrySet()) {
			StreamAttempt.Batch batch = StreamAttempt.Batch.claim(e.getKey(), "CoreMTGroup", e.getValue(),
					RedisClient.getInstance().submitMq(e.getKey()), false, "rb:1");
			StreamQueueManager.beginRoutedBatch();
			try {
				for (GmmsMessage m : e.getValue()) {
					StreamQueueManager.beginRoutedEntry(batch.readId(m));
					batch.begin(m);
					boolean ok = com.king.gmms.processor.CoreMessageProcessor.getInstance().processSubmitFromStream(m);
					if (ok) {
						batch.finished(m);
						StreamQueueManager.commitRoutedEntry();
					} else {
						StreamQueueManager.discardRoutedEntry();
					}
				}
				for (GmmsMessage m : e.getValue()) {
					noneBefore &= routed(m.getMsgID()) == 0;   // this batch's, before its flush
				}
				long before = luaAll();
				Set<String> failed = q.flushRoutedBatch();
				flushLua += luaAll() - before;
				check(failed.isEmpty(), "RB-03 flush: no entry failed (" + failed + ")");
				// crash here: no ack
			} finally {
				StreamQueueManager.endRoutedBatch(new java.util.HashSet<String>());
			}
		}
		check(noneBefore, "RB-02 nothing written to stream:mt:routed while the batch is processed");
		int out = 0;
		for (String id : ids) {
			out += routed(id);
		}
		check(out == ids.length && flushLua >= byStream.size() && flushLua <= byStream.size() * PORTS.length,
				"RB-04 the flush writes the MTs with one Lua per stream batch and submit master (" + out + " written, " + flushLua + " Lua for "
						+ byStream.size() + " batches; " + (luaAll() - lua) + " Lua in all)");
		check(keysOnAll("core:outbox:submit:*") > 0,
				"RB-05 their outbox entries written with them");

		// ---- redelivered one by one (as the auto-claim does): nothing written twice ----
		Thread.sleep(1200);   // the lease of the crashed batch expires
		for (GmmsMessage m : in) {
			CoreE2EIT.consumerProcess(CoreE2EIT.pendingKey(m), again(m));
		}
		int after = 0;
		for (String id : ids) {
			after += routed(id);
		}
		check(after == ids.length, "RB-06 redelivered after a crash before the ack: no MT written twice (" + after + " routed)");
		boolean acked = true;
		for (GmmsMessage m : in) {
			acked &= pendingOf(m) == 0;
		}
		check(acked, "RB-07 the redelivered entries acked");
		if (M == 1) {
			check(jedis.keys("core:mt:*:mt").isEmpty(),
					"RB-08 no marker copy left (one master: the part field is on the marker itself)");
		} else {
			int copies = 0;
			boolean ttl = true;
			for (int port : new int[] { 16379, 16382, 16383 }) {
				try (redis.clients.jedis.Jedis j = new redis.clients.jedis.Jedis("127.0.0.1", port)) {
					for (String k : j.keys("core:mt:*:mt")) {
						copies++;
						ttl &= j.ttl(k) > 0;
					}
				}
			}
			check(copies > 0 && ttl, "RB-08 three masters: the parts recorded on marker copies (" + copies
					+ "), the crashed batch's left with an expiry (CoreMtMarkerTtlSeconds); they kept the redelivery from writing again (RB-06)");
		}

		// ---- the submit results of a batch claimed together (CoreOutboxBatchClaim) ----
		List<GmmsMessage> results = new ArrayList<GmmsMessage>();
		for (int port : PORTS) {
			try (redis.clients.jedis.Jedis j = new redis.clients.jedis.Jedis("127.0.0.1", port)) {
				for (String k : j.keys(ROUTED_8)) {
					for (redis.clients.jedis.resps.StreamEntry e : j.xrange(k, (StreamEntryID) null, (StreamEntryID) null)) {
						GmmsMessage m = com.king.redis.SerializableHandler.convertRedisMssage2GmmsMessage(e.getFields().get("body"));
						if (m != null && m.getMsgID().startsWith("8888_RB") && results.size() < 3) {
							m.setMessageType(GmmsMessage.MSG_TYPE_SUBMIT_RESP);
							m.setRedisStreamID("R-" + m.getMsgID());
							results.add(m);
						}
					}
				}
			}
		}
		com.king.gmms.messagequeue.CoreOutboundOutboxManager ob = com.king.gmms.messagequeue.CoreOutboundOutboxManager.getInstance();
		long outboxBefore = keysOnAll("core:outbox:submit:8888_RB*") - keysOnAll("core:outbox:submit:8888_RB*:done");
		long l0 = luaAll();
		Map<GmmsMessage, com.king.gmms.messagequeue.CoreOutboundOutboxManager.Claim> c1 = ob.claimResults(results);
		long claimLua = luaAll() - l0;
		boolean first = c1.size() == results.size();
		for (com.king.gmms.messagequeue.CoreOutboundOutboxManager.Claim c : c1.values()) {
			first &= c == com.king.gmms.messagequeue.CoreOutboundOutboxManager.Claim.FIRST;
		}
		check(results.size() == 3 && first,
				"RB-11 three submit results claimed together: all FIRST (" + claimLua + " Lua on the masters meanwhile, background ones included)");
		long outboxAfter = keysOnAll("core:outbox:submit:8888_RB*") - keysOnAll("core:outbox:submit:8888_RB*:done");
		check(outboxAfter == outboxBefore - 6, "RB-12 their outbox entries and metas removed, 2 keys each (" + outboxBefore + " -> " + outboxAfter + ")");
		Map<GmmsMessage, com.king.gmms.messagequeue.CoreOutboundOutboxManager.Claim> c2 = ob.claimResults(results);
		boolean again = c2.size() == 3;
		for (com.king.gmms.messagequeue.CoreOutboundOutboxManager.Claim c : c2.values()) {
			again &= c == com.king.gmms.messagequeue.CoreOutboundOutboxManager.Claim.FIRST;
		}
		for (GmmsMessage m : results) {
			m.setRedisStreamID("R2-" + m.getMsgID());
		}
		Map<GmmsMessage, com.king.gmms.messagequeue.CoreOutboundOutboxManager.Claim> c3 = ob.claimResults(results);
		boolean stale = c3.size() == 3;
		for (com.king.gmms.messagequeue.CoreOutboundOutboxManager.Claim c : c3.values()) {
			stale &= c == com.king.gmms.messagequeue.CoreOutboundOutboxManager.Claim.STALE;
		}
		check(again && stale, "RB-13 claimed again: the same result id FIRST (its redelivery), another one STALE (a late result)");

		// ---- an entry not committed: its MT is not written ----
		GmmsMessage m4 = CoreE2EIT.produced(q, mt("8888_RB4", 8888, -1, 0));
		GmmsMessage r4 = CoreE2EIT.readPending(m4);
		String k4 = CoreE2EIT.pendingKey(m4);
		List<GmmsMessage> one = new ArrayList<GmmsMessage>();
		one.add(r4);
		StreamAttempt.Batch b4 = StreamAttempt.Batch.claim(k4, "CoreMTGroup", one, RedisClient.getInstance().submitMq(k4), false, "rb:2");
		StreamQueueManager.beginRoutedBatch();
		try {
			StreamQueueManager.beginRoutedEntry(b4.readId(r4));
			b4.begin(r4);
			com.king.gmms.processor.CoreMessageProcessor.getInstance().processSubmitFromStream(r4);
			StreamAttempt.abandon();
			StreamQueueManager.discardRoutedEntry();
			check(q.flushRoutedBatch().isEmpty() && routed("8888_RB4") == 0,
					"RB-09 an entry not processed to the end (discarded): its MT not written, left for the redelivery");
		} finally {
			StreamQueueManager.endRoutedBatch(new java.util.HashSet<String>());
		}
		Thread.sleep(1200);
		CoreE2EIT.consumerProcess(k4, again(m4));
		check(routed("8888_RB4") == 1, "RB-10 its redelivery writes it once");

		failedBatch(q);
		claims(results);
		switchedOff(q);
	}

	/** RB-14..16: the batch Lua fails (the routed streams are strings): the entry is not acked, its redelivery writes it once */
	static void failedBatch(StreamQueueManager q) throws Exception {
		GmmsMessage m = mt("8888_RB8", 8888, -1, 0);
		m.setRecipientAddress("8613800000099");
		CoreE2EIT.produced(q, m);
		GmmsMessage r = CoreE2EIT.readPending(m);
		String k = CoreE2EIT.pendingKey(m);
		// every routed stream of channel 8 a string: the XADD of the batch Lua fails
		List<String> broken = new ArrayList<String>();
		for (int port : PORTS) {
			try (redis.clients.jedis.Jedis j = new redis.clients.jedis.Jedis("127.0.0.1", port)) {
				for (int sh = 0; sh < 120; sh++) {
					String rk = "stream:mt:routed:8:" + sh;
					j.del(rk);
					j.set(rk, "not a stream");
					broken.add(port + " " + rk);
				}
			}
		}
		List<GmmsMessage> one = new ArrayList<GmmsMessage>();
		one.add(r);
		StreamAttempt.Batch b = StreamAttempt.Batch.claim(k, "CoreMTGroup", one, RedisClient.getInstance().submitMq(k), false, "rb:3");
		Set<String> failed;
		final Set<String> acked = new java.util.HashSet<String>();
		StreamQueueManager.beginRoutedBatch();
		try {
			StreamQueueManager.beginRoutedEntry(b.readId(r));
			b.begin(r);
			com.king.gmms.processor.CoreMessageProcessor.getInstance().processSubmitFromStream(r);
			b.finished(r);
			StreamQueueManager.commitRoutedEntry();
			failed = q.flushRoutedBatch();
			for (GmmsMessage x : one) {
				if (failed.contains(b.readId(x))) b.unfinish(x);
			}
			b.ackAll((msg, id, ok) -> { if (ok) acked.add(id); });
		} finally {
			StreamQueueManager.endRoutedBatch(acked);
		}
		check(failed.size() == 1 && acked.isEmpty() && pendingOf(m) == 1,
				"RB-14 the batch Lua fails twice: its entry is reported, not acked (unfinish), left pending: failed " + failed + ", pending " + pendingOf(m));
		for (String bk : broken) {
			String[] pk = bk.split(" ");
			try (redis.clients.jedis.Jedis j = new redis.clients.jedis.Jedis("127.0.0.1", Integer.parseInt(pk[0]))) {
				j.del(pk[1]);
			}
		}
		Thread.sleep(1200);
		CoreE2EIT.consumerProcess(k, again(m));
		check(routed("8888_RB8") == 1 && pendingOf(m) == 0, "RB-15 the streams back: its redelivery writes it once and acks it");
	}

	/** OB-03..05: the outbox claims of a batch of results (two of RB-11's, their outbox on their own master) */
	static void claims(List<GmmsMessage> results) throws Exception {
		com.king.gmms.messagequeue.CoreOutboundOutboxManager ob = com.king.gmms.messagequeue.CoreOutboundOutboxManager.getInstance();
		GmmsMessage none = mt("8888_RBNO", 8888, 8, 0);
		none.setMessageType(GmmsMessage.MSG_TYPE_SUBMIT_RESP);
		none.setRedisStreamID("R-NONE");
		check(!ob.claimResults(java.util.Arrays.asList(none)).containsKey(none),
				"RB-16 no outbox entry on its master: not in the batch claims (claimed on its own, the other masters tried)");
		java.lang.reflect.Method pre = com.king.gmms.messagequeue.ResultStreamConsumer.class.getDeclaredMethod("preclaim", List.class, StreamAttempt.Batch.class);
		pre.setAccessible(true);
		String rs = "stream:core:results:8:0";
		List<GmmsMessage> two = new ArrayList<GmmsMessage>();
		for (GmmsMessage x : results.subList(0, 2)) {
			x.setRedisStreamID("9-" + two.size());
			two.add(x);
		}
		StreamAttempt.Batch b2 = StreamAttempt.Batch.claim(rs, "CoreResultGroup", two, RedisClient.getInstance().reportMq(rs), true, "rb:4");
		Map<?, ?> c2 = (Map<?, ?>) pre.invoke(com.king.gmms.messagequeue.ResultStreamConsumer.getInstance(), two, b2);
		check(c2.size() == 2, "RB-17 two submit results in a batch: claimed together (" + c2.size() + ", STALE: their outbox was claimed in RB-11..13)");
		List<GmmsMessage> single = two.subList(0, 1);
		Map<?, ?> c1 = (Map<?, ?>) pre.invoke(com.king.gmms.messagequeue.ResultStreamConsumer.getInstance(), single, b2);
		check(c1.isEmpty(), "RB-18 one submit result in the batch: not claimed by batch (its own claim as before)");
		props.setProperty("CoreOutboxBatchClaim", "false");
		Map<?, ?> c0 = (Map<?, ?>) pre.invoke(com.king.gmms.messagequeue.ResultStreamConsumer.getInstance(), two, b2);
		props.remove("CoreOutboxBatchClaim");
		check(c0.isEmpty(), "RB-19 CoreOutboxBatchClaim=false: no batch claim");
	}

	/** RB-20/21: the real MT consumer with CoreRoutedBatchProduce on and off */
	static void switchedOff(StreamQueueManager q) throws Exception {
		com.king.gmms.messagequeue.MTStreamConsumer.getInstance().start();
		GmmsMessage on = mt("8888_RBON", 8888, -1, 0);
		on.setRecipientAddress("8613800000098");
		CoreE2EIT.produced(q, on);
		check(waitFor(() -> routed("8888_RBON") == 1, 10000) && logLine("8888_RBON", "batch=") != null,
				"RB-20 the MT consumer writes the routed MT with its batch (STREAM-PUT batch=)");
		props.setProperty("CoreRoutedBatchProduce", "false");
		GmmsMessage off = mt("8888_RBOFF", 8888, -1, 0);
		off.setRecipientAddress("8613800000097");
		CoreE2EIT.produced(q, off);
		check(waitFor(() -> routed("8888_RBOFF") == 1, 10000) && logLine("8888_RBOFF", "flow=core->client") != null
				&& logLine("8888_RBOFF", "batch=") == null,
				"RB-21 CoreRoutedBatchProduce=false (hot): written on its own as before (no batch=)");
		props.remove("CoreRoutedBatchProduce");
	}
}
