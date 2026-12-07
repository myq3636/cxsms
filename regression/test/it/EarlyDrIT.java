package it;

import java.util.*;

import com.king.gmms.GmmsUtility;
import com.king.gmms.domain.A2PCustomerInfo;
import com.king.gmms.messagequeue.EarlyDrQueue;
import com.king.gmms.messagequeue.StreamQueueManager;
import com.king.message.gmms.GmmsMessage;
import com.king.redis.SerializableHandler;

import redis.clients.jedis.StreamEntryID;

/**
 * Vendor DRs that come before their submit result (EarlyDr.*, docs/DR早到重试与outbox应答超时改进设计.md 4, 7): with T
 * the response timeout of the DR's channel (channel 8, BufferTimeout set to 2 s here) and q the time Core looked for its
 * original, Core queues one due at q+T/2; the MQM job looks for the original itself and writes back only the matched
 * ones; one not matched is due again at q+T and dropped after it, never stored in SDQ. A DR that waited longer than T
 * before Core's lookup (t0, the Client's time) is looked for in WDQ by Core first, then queued the same way (until
 * 2026-12-05 it was dropped at once). DRs and originals as AttemptBatchIT (stream:core:inbound-dr:8).
 */
public class EarlyDrIT extends ItSupport {
	static final String IDR = AttemptBatchIT.IDR, GROUP = AttemptBatchIT.IDR_GROUP;
	static final long T = 2000L;
	/** the outMsgIds the WDQ lookup of the MQM job finds */
	static final Set<String> IN_WDQ = new HashSet<String>();
	/** the DB rows cleared ("table:rowId") */
	static final List<String> cleared = java.util.Collections.synchronizedList(new ArrayList<String>());
	/** Core's WDQ lookups by outMsgId */
	static final java.util.concurrent.atomic.AtomicInteger dbLookups = new java.util.concurrent.atomic.AtomicInteger();

	/** the vendor DRs now in the inbound DR stream, read like the consumer does */
	static List<GmmsMessage> read() {
		StreamQueueManager q = StreamQueueManager.getInstance();
		q.createGroup(IDR, GROUP, false);
		Map<String, StreamEntryID> query = new HashMap<>();
		query.put(IDR, StreamEntryID.UNRECEIVED_ENTRY);
		List<GmmsMessage> l = q.consumeBatch(GROUP, "core-inbound-dr-1", 100, query, false);
		return l == null ? new ArrayList<GmmsMessage>() : l;
	}

	static void ack(GmmsMessage m) {
		jedis.xack(IDR, GROUP, new StreamEntryID(m.getRedisStreamID()));
		jedis.xdel(IDR, new StreamEntryID(m.getRedisStreamID()));
	}

	/** a vendor DR the Client received receivedAgoMs ago, through the inbound DR stream */
	static GmmsMessage earlyDr(String id, long receivedAgoMs) {
		GmmsMessage dr = AttemptBatchIT.vendorDr("OUT-" + id, "8_" + id);
		dr.setInTimeMs(System.currentTimeMillis() - receivedAgoMs);
		StreamQueueManager.getInstance().produceInboundDeliveryReport(dr);
		List<GmmsMessage> l = read();
		if (l.size() != 1) throw new IllegalStateException("not read: " + id + " " + l.size());
		return l.get(0);
	}

	/** Core handles it (no original yet) and the entry is acked */
	static void handled(GmmsMessage d, String what) throws Exception {
		check(AttemptBatchIT.process(d), what + " handled by Core (the entry can be acked)");
		ack(d);
	}

	static String entry(String id) {
		Set<String> k = jedis.keys(EarlyDrQueue.PREFIX + "OUT-" + id + ":*");
		return k.isEmpty() ? null : k.iterator().next();
	}

	static void original(String id) {
		GmmsMessage o = AttemptBatchIT.original(id);
		jedis.set(com.king.gmms.messagequeue.DrLookup.key(o.getOutMsgID()), SerializableHandler.convertGmmsMessage2RedisMessage(o));
	}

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
		// the DB lookup by outMsgId finds nothing, as with a DB (here there is none: it would throw); the MQM job's WDQ
		// lookup finds the ids in WDQ
		msmFactory = () -> new com.king.message.gmms.MessageStoreManager() {
			@Override
			public GmmsMessage getGmmsMessageByOutMsgID(String outMsgID) {
				dbLookups.incrementAndGet();
				if (!IN_WDQ.contains(outMsgID)) {
					return null;
				}
				GmmsMessage o = AttemptBatchIT.original(outMsgID.substring("OUT-".length()));
				o.setOriginalQueue("WDQ");
				o.setRowId(4242);
				return o;
			}

			@Override
			public Set<String> existingOutMsgIDs(Collection<String> outMsgIDs) {
				Set<String> s = new HashSet<String>(outMsgIDs);
				s.retainAll(IN_WDQ);
				return s;
			}

			@Override
			public void clearMessage(GmmsMessage message, String table) {
				cleared.add(table + ":" + message.getRowId());
			}

		};
		boot();
		AttemptBatchIT.q = StreamQueueManager.getInstance();
		props.setProperty("CoreInboundDRShardEnable", "false");   // these checks read the stream by its name
		A2PCustomerInfo ch8 = GmmsUtility.getInstance().getCustomerManager().getCustomerBySSID(8);
		int bt8 = ch8.getBufferTimeout();
		ch8.setBufferTimeout((int) T);
		check(EarlyDrQueue.waitMs(AttemptBatchIT.vendorDr("OUT-X", "8_X")) == T, "ED-00 T = the response timeout of channel 8");

		// ---- ED-01 no original yet: queued for q+T/2 (q: Core's lookup), with its end q+T; not in SDQ, no DR to the customer ----
		GmmsMessage d1 = earlyDr("ED1", 0);
		long t0 = d1.getInTimeMs();
		long before1 = System.currentTimeMillis();
		handled(d1, "ED-01a");
		long after1 = System.currentTimeMillis();
		String k1 = entry("ED1");
		Double s1 = k1 == null ? null : jedis.zscore(EarlyDrQueue.READY_ZSET, k1);
		long q1 = k1 == null ? 0 : Long.parseLong(jedis.hget(k1, "end")) - T;
		check(k1 != null && s1 != null && q1 >= before1 && q1 <= after1 && s1.longValue() == q1 + T / 2
				&& jedis.hget(k1, "body") != null && jedis.hget(k1, "tries") == null && jedis.pttl(k1) > T,
				"ED-01b queued: due " + (s1 == null ? null : s1.longValue() - q1) + " ms after Core's lookup, end at +T, with a TTL");
		check(AttemptBatchIT.drsOut("ED1") == 0, "ED-01c no DR to the customer yet");

		// ---- ED-02 not due: nothing; at t0+T/2 still no original: due again at t0+T, not written back ----
		check(EarlyDrQueue.dispatchDue() == 0, "ED-02a nothing claimed before q+T/2");
		Thread.sleep(Math.max(0, q1 + T / 2 + 50 - System.currentTimeMillis()));
		int c2 = EarlyDrQueue.dispatchDue();
		Double s2 = jedis.zscore(EarlyDrQueue.READY_ZSET, k1);
		check(c2 == 1 && s2 != null && s2.longValue() == q1 + T && read().isEmpty() && jedis.zcard(EarlyDrQueue.PROCESSING_ZSET) == 0,
				"ED-02b first try without an original: due again at q+T, nothing written back to Core: " + c2);

		// ---- ED-03 the original comes: the second try writes it back, Core matches it ----
		original("ED1");
		Thread.sleep(Math.max(0, q1 + T + 50 - System.currentTimeMillis()));
		int c3 = EarlyDrQueue.dispatchDue();
		List<GmmsMessage> back = read();
		check(c3 == 1 && back.size() == 1 && "OUT-ED1".equals(back.get(0).getOutMsgID()) && back.get(0).getInTimeMs() == t0
				&& back.get(0).getAttachedOriginal() != null,
				"ED-03a matched on the second try: written back to " + IDR + " with its t0 and its original: " + back.size());
		jedis.del(com.king.gmms.messagequeue.DrLookup.key("OUT-ED1"));   // Core uses the original it carries, not the lookup
		check(entry("ED1") == null && jedis.zcard(EarlyDrQueue.READY_ZSET) == 0 && jedis.zcard(EarlyDrQueue.PROCESSING_ZSET) == 0,
				"ED-03b the entry deleted");
		check(!back.isEmpty() && AttemptBatchIT.process(back.get(0)) && AttemptBatchIT.drsOut("ED1") == 1,
				"ED-03c Core matches it: one DR to the customer");
		if (!back.isEmpty()) ack(back.get(0));

		// ---- ED-04 no original ever, received T/2 before Core's lookup: still two tries, at q+T/2 and q+T, then dropped ----
		GmmsMessage d4 = earlyDr("ED4", T / 2 + 200);
		handled(d4, "ED-04a");
		String k4 = entry("ED4");
		Double s4 = k4 == null ? null : jedis.zscore(EarlyDrQueue.READY_ZSET, k4);
		long q4 = k4 == null ? 0 : Long.parseLong(jedis.hget(k4, "end")) - T;
		check(s4 != null && s4.longValue() == q4 + T / 2,
				"ED-04b received T/2 + 200 ms before: due at q+T/2 all the same (the wait before Core's lookup does not count)");
		Thread.sleep(Math.max(0, q4 + T / 2 + 50 - System.currentTimeMillis()));
		int c4a = EarlyDrQueue.dispatchDue();
		Thread.sleep(Math.max(0, q4 + T + 50 - System.currentTimeMillis()));
		int c4 = EarlyDrQueue.dispatchDue();
		check(c4a == 1 && c4 == 1 && entry("ED4") == null && read().isEmpty() && jedis.zcard(EarlyDrQueue.READY_ZSET) == 0
				&& jedis.zcard(EarlyDrQueue.PROCESSING_ZSET) == 0 && AttemptBatchIT.drsOut("ED4") == 0,
				"ED-04c still no original at q+T: dropped, not written back, no DR to the customer");

		// ---- ED-05 the DR comes after t0+T (a backlog): queued without a WDQ query, not dropped at once ----
		dbLookups.set(0);
		GmmsMessage d5 = earlyDr("ED5", T + 500);
		handled(d5, "ED-05a");
		String k5 = entry("ED5");
		check(k5 != null && dbLookups.get() == 0 && Long.parseLong(jedis.hget(k5, "end")) > System.currentTimeMillis(),
				"ED-05b waited past T before Core's lookup: queued for two tries without a WDQ query (was dropped at once)");
		original("ED5");
		jedis.zadd(EarlyDrQueue.READY_ZSET, System.currentTimeMillis() - 1, k5);   // due now
		int c5 = EarlyDrQueue.dispatchDue();
		List<GmmsMessage> back5 = read();
		check(c5 == 1 && back5.size() == 1 && "OUT-ED5".equals(back5.get(0).getOutMsgID()) && entry("ED5") == null,
				"ED-05c its submit result processed meanwhile: written back and matched (" + back5.size() + ")");
		for (GmmsMessage m : back5) {
			check(AttemptBatchIT.process(m) && AttemptBatchIT.drsOut("ED5") == 1, "ED-05d Core matches it: one DR to the customer");
			ack(m);
		}

		// ---- ED-06 a redelivery of a queued DR: one entry, its due time kept ----
		GmmsMessage d6 = AttemptBatchIT.vendorDr("OUT-ED6", "8_ED6");
		d6.setInTimeMs(System.currentTimeMillis());
		EarlyDrQueue.Offer o1 = EarlyDrQueue.offer(d6);
		String k6 = entry("ED6");
		long due6 = k6 == null ? -1 : jedis.zscore(EarlyDrQueue.READY_ZSET, k6).longValue();
		Thread.sleep(20);
		EarlyDrQueue.Offer o2 = EarlyDrQueue.offer(d6);
		check(o1 == EarlyDrQueue.Offer.QUEUED && o2 == EarlyDrQueue.Offer.QUEUED && k6 != null
				&& jedis.zscore(EarlyDrQueue.READY_ZSET, k6).longValue() == due6 && jedis.zcard(EarlyDrQueue.READY_ZSET) == 1,
				"ED-06 offered twice (a redelivery): one entry, its due time kept");

		// ---- ED-07 a claim left by a stopped MQM comes back ----
		jedis.zrem(EarlyDrQueue.READY_ZSET, k6);
		jedis.zadd(EarlyDrQueue.PROCESSING_ZSET, System.currentTimeMillis() - 1, k6);   // claimed, then the MQM stopped
		original("ED6");
		int c7 = EarlyDrQueue.dispatchDue();
		List<GmmsMessage> back7 = read();
		check(c7 == 1 && back7.size() == 1 && jedis.zcard(EarlyDrQueue.PROCESSING_ZSET) == 0 && entry("ED6") == null,
				"ED-07 the run-out claim is put back, the original found, written back: " + c7 + ", " + back7.size());
		for (GmmsMessage m : back7) ack(m);

		// ---- ED-08 the original is in WDQ, marked: Core looks there itself, no early DR queue ----
		IN_WDQ.add("OUT-ED8");
		com.king.gmms.messagequeue.DrLookup.markInWdq("OUT-ED8", 600);
		String mk8 = com.king.gmms.messagequeue.DrLookup.wdqMarkKey("OUT-ED8");
		int db8 = dbLookups.get();
		GmmsMessage d8 = earlyDr("ED8", 0);
		check(AttemptBatchIT.process(d8) && dbLookups.get() == db8 + 1 && entry("ED8") == null && AttemptBatchIT.drsOut("ED8") == 1,
				"ED-08a marked in WDQ: Core looks in WDQ itself (one query), matches it: one DR to the customer, nothing queued");
		ack(d8);
		check(!jedis.exists(mk8) && cleared.contains("WDQ:4242"),
				"ED-08b the final DR deletes the WDQ mark and clears the original's WDQ row: " + cleared);
		// marked but not in WDQ yet (its insert queued): left pending while young; past T: dropped
		com.king.gmms.messagequeue.DrLookup.markInWdq("OUT-ED8B", 600);
		GmmsMessage d8b = earlyDr("ED8B", 0);
		boolean pending = !AttemptBatchIT.process(d8b);
		ack(d8b);
		GmmsMessage d8c = earlyDr("ED8B", T + 500);
		boolean dropped8 = AttemptBatchIT.process(d8c);
		ack(d8c);
		check(pending && dropped8 && entry("ED8B") == null,
				"ED-08c marked in WDQ but not there: left pending while received less than T ago, dropped after (never queued)");
		jedis.del(com.king.gmms.messagequeue.DrLookup.wdqMarkKey("OUT-ED8B"));
		// the WDQ mark read with the lookups of a batch (one MGET), no GET of its own
		com.king.gmms.messagequeue.DrLookup.markInWdq("OUT-ED12M", 600);
		com.king.gmms.messagequeue.DrLookup.beginBatch(java.util.Arrays.asList("OUT-ED12M", "OUT-ED12N"));
		long gets = AttemptBatchIT.cmd("get");
		boolean marked = com.king.gmms.messagequeue.DrLookup.inWdq("OUT-ED12M");
		long getsMarked = AttemptBatchIT.cmd("get") - gets;
		boolean notMarked = !com.king.gmms.messagequeue.DrLookup.inWdq("OUT-ED12N");
		com.king.gmms.messagequeue.DrLookup.endBatch();
		jedis.del(com.king.gmms.messagequeue.DrLookup.wdqMarkKey("OUT-ED12M"));
		check(marked && getsMarked == 0 && notMarked, "ED-12 in a batch the WDQ mark comes with the MGET of the lookups: no GET of its own");
		// a DR written back with its original: read back with it
		StreamQueueManager.getInstance().produceInboundDeliveryReport(AttemptBatchIT.vendorDr("OUT-ED13", "8_ED13"), "ORIGINAL-ED13");
		List<GmmsMessage> r13 = read();
		check(r13.size() == 1 && "ORIGINAL-ED13".equals(r13.get(0).getAttachedOriginal()),
				"ED-13 the original written with the DR is read back with it (GmmsMessage.attachedOriginal)");
		for (GmmsMessage m : r13) ack(m);
		// the MQM job deleted WDQ rows (their expired DRs given): their marks deleted with them
		com.king.gmms.messagequeue.DrLookup.markInWdq("OUT-ED8C", 600);
		com.king.gmms.messagequeue.DrLookup.markInWdq("OUT-ED8D", 600);
		com.king.gmms.messagequeue.DrLookup.deleteWdqMarks(java.util.Arrays.asList("OUT-ED8C", "OUT-ED8D"));
		check(!jedis.exists(com.king.gmms.messagequeue.DrLookup.wdqMarkKey("OUT-ED8C"))
				&& !jedis.exists(com.king.gmms.messagequeue.DrLookup.wdqMarkKey("OUT-ED8D")),
				"ED-08d the marks of deleted WDQ rows deleted together");

		// ---- ED-09 an entry of before (tries, no end): one more lookup, then dropped ----
		jedis.hset(EarlyDrQueue.PREFIX + "OUT-ED9:10000:8_ED9", "body",
				SerializableHandler.convertGmmsMessage2RedisMessage(AttemptBatchIT.vendorDr("OUT-ED9", "8_ED9")));
		jedis.hset(EarlyDrQueue.PREFIX + "OUT-ED9:10000:8_ED9", "tries", "3");
		jedis.zadd(EarlyDrQueue.READY_ZSET, System.currentTimeMillis() - 1, EarlyDrQueue.PREFIX + "OUT-ED9:10000:8_ED9");
		int c9 = EarlyDrQueue.dispatchDue();
		check(c9 == 1 && entry("ED9") == null && read().isEmpty() && jedis.zcard(EarlyDrQueue.READY_ZSET) == 0,
				"ED-09 an entry without its end: dropped after one lookup");

		// ---- ED-11 Core does not look in WDQ for a DR without a WDQ mark ----
		dbLookups.set(0);
		GmmsMessage d11 = earlyDr("ED11", 0);
		handled(d11, "ED-11a");
		int young = dbLookups.get();
		GmmsMessage d12 = earlyDr("ED12", T + 500);
		handled(d12, "ED-11b");
		check(young == 0 && dbLookups.get() == 0 && entry("ED11") != null && entry("ED12") != null,
				"ED-11c Core never looks in WDQ with the early DR queue on: a young DR and one older than T both queued: " + young + ", " + dbLookups.get());
		jedis.del(EarlyDrQueue.READY_ZSET);
		jedis.del(entry("ED11"));
		jedis.del(entry("ED12"));

		// ---- ED-10 switched off: never queued ----
		props.setProperty("EarlyDr.Enable", "false");
		int db10 = dbLookups.get();
		GmmsMessage d10 = earlyDr("ED10", 0);
		handled(d10, "ED-10a");
		check(dbLookups.get() == db10 + 1, "ED-10c EarlyDr.Enable=false: Core looks in WDQ itself (no mark needed)");
		check(jedis.zcard(EarlyDrQueue.READY_ZSET) == 0 && entry("ED10") == null,
				"ED-10b EarlyDr.Enable=false: stored as before, nothing queued");
		props.remove("EarlyDr.Enable");
		ch8.setBufferTimeout(bt8);
	}
}
