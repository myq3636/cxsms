package com.king.gmms.messagequeue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.king.framework.SystemLogger;
import com.king.gmms.GmmsUtility;
import com.king.message.gmms.GmmsMessage;
import com.king.redis.RedisClient;
import com.king.redis.RedisConnection;
import com.king.redis.SerializableHandler;

/**
 * The DR lookup: the original of an MT by its outMsgId (written when its submit result is processed, read when the
 * channel's DR comes, deleted after the final DR), on the report Redis (docs/DR匹配数据迁移设计.md): drl:{outMsgId} on the
 * report MQ master of the outMsgId (ShardHash), with its member in the ZSET drl:due:at of that master (score: when it
 * goes to WDQ, ms: dateIn + Redis_RetrieveRedisInterval, or the expiry when that is earlier, so that WDQ gives the
 * expired DR of a short validity in time); the MQM job moves the due ones to WDQ through drl:due:processing
 * ({@link #moveDue}). drl:due (score: dateIn) holds the lookups written before 2026-11-26, moved as before (older than
 * Redis_RetrieveRedisInterval) until it is empty.
 * The DR scheduling data of a Core shard (early DR queue with the lookup, delayed DRs, fake DR timeouts) is on the report
 * master of the shard ({@link #placeOf}).
 * <p>A batch of vendor DRs (CoreInboundDrBatchLookup, docs/DR消费减少Redis往返设计.md 3.1, 3.2): {@link #beginBatch} reads
 * their lookups with one MGET a master, {@link #get} uses them; {@link #delete} on the thread is only recorded and
 * {@link #endBatch} deletes them with one Lua a master.
 */
public final class DrLookup {
	private static final SystemLogger log = SystemLogger.getSystemLogger(DrLookup.class);
	public static final String PREFIX = "drl:";
	/** score: when the lookup goes to WDQ (ms) */
	public static final String DUE_ZSET = "drl:due:at";
	/** score: dateIn (ms); the lookups written before 2026-11-26 */
	public static final String LEGACY_DUE_ZSET = "drl:due";
	public static final String PROCESSING_ZSET = "drl:due:processing";
	/**
	 * drl:wdq:{outMsgId}: the original is in WDQ (written there instead of Redis, or moved there after
	 * Redis_RetrieveRedisInterval): Core looks in WDQ only for a DR with this mark, the others go to the early DR queue
	 * (docs/DR早到重试与outbox应答超时改进设计.md 7). Deleted with the lookup after the final DR.
	 */
	public static final String WDQ_MARK_PREFIX = "drl:wdq:";
	/** a lookup lives this much longer than its time to go to WDQ, so the MQM job still reads it then */
	static final int TTL_MARGIN_SECONDS = 600;

	// KEYS[1]=entry KEYS[2]=due ARGV: 1 value, 2 ttl seconds, 3 score (when it goes to WDQ, ms)
	private static final String PUT_LUA =
			"redis.call('SETEX', KEYS[1], tonumber(ARGV[2]), ARGV[1]) "
			+ "redis.call('ZADD', KEYS[2], ARGV[3], KEYS[1]) "
			+ "return 1";

	// KEYS[1]=entry KEYS[2]=due KEYS[3]=its WDQ mark. Not the member of processing: one claimed by the MQM job meanwhile is moved with the
	// value it already read either way, and its RESOLVE removes the member. Not the member of the legacy due set
	// (drl:due, written before 2026-11-26) either: the MQM job claims it, finds no value and resolves it (one command
	// less a DR, docs/减少每条消息Redis命令数设计.md 3.5 b)
	private static final String DELETE_LUA =
			"redis.call('DEL', KEYS[1], KEYS[3]) redis.call('ZREM', KEYS[2], KEYS[1]) return 1";

	// KEYS[1]=due ARGV = pairs entry, its WDQ mark: DELETE_LUA for each
	private static final String DELETE_BATCH_LUA =
			"for i = 1, #ARGV, 2 do redis.call('DEL', ARGV[i], ARGV[i + 1]) redis.call('ZREM', KEYS[1], ARGV[i]) end return #ARGV / 2";

	/** the batch of vendor DRs being processed on this thread */
	private static final ThreadLocal<BatchScope> batch = new ThreadLocal<BatchScope>();

	private static final class BatchScope {
		/** outMsgId -> its lookup read at the start of the batch (only the ones found); taken by the first get */
		final Map<String, String> found = new HashMap<String, String>();
		/** outMsgIds read with their WDQ mark at the start of the batch */
		final Set<String> inWdq = new HashSet<String>();
		/** deleted in this batch: get finds none, as after a delete */
		final Set<String> deleted = new HashSet<String>();
		final Map<RedisConnection, List<String>> deletes = new LinkedHashMap<RedisConnection, List<String>>();
	}

	// KEYS[1]=due KEYS[2]=processing ARGV: 1 cutoff, 2 claim end, 3 count. {entry, value, ...} of the claimed ones
	private static final String CLAIM_LUA =
			"local m = redis.call('ZRANGEBYSCORE', KEYS[1], '-inf', ARGV[1], 'LIMIT', 0, tonumber(ARGV[3])) "
			+ "local out = {} "
			+ "for i = 1, #m do "
			+ "  redis.call('ZREM', KEYS[1], m[i]) "
			+ "  redis.call('ZADD', KEYS[2], ARGV[2], m[i]) "
			+ "  out[#out + 1] = m[i] "
			+ "  out[#out + 1] = redis.call('GET', m[i]) or '' "
			+ "end "
			+ "return out";

	// KEYS[1]=processing ARGV = entries moved to WDQ (or gone): deleted
	private static final String RESOLVE_LUA =
			"for i = 1, #ARGV do redis.call('ZREM', KEYS[1], ARGV[i]) redis.call('DEL', ARGV[i]) end return #ARGV";

	// KEYS[1]=processing KEYS[2]=due ARGV: 1 now, 2 count: claims that ran out (MQM stopped) go back, due at once
	private static final String REQUEUE_LUA =
			"local m = redis.call('ZRANGEBYSCORE', KEYS[1], '-inf', ARGV[1], 'LIMIT', 0, tonumber(ARGV[2])) "
			+ "for i = 1, #m do redis.call('ZREM', KEYS[1], m[i]) redis.call('ZADD', KEYS[2], 0, m[i]) end "
			+ "return #m";

	private DrLookup() {
	}

	/** the report MQ master of an outMsgId */
	public static RedisConnection master(String outMsgId) {
		RedisConnection[] m = RedisClient.getInstance().mqs(false);
		return m.length == 1 ? m[0] : m[ShardHash.of(outMsgId, m.length)];
	}

	public static String key(String outMsgId) {
		return PREFIX + outMsgId;
	}

	public static String wdqMarkKey(String outMsgId) {
		return WDQ_MARK_PREFIX + outMsgId;
	}

	/**
	 * The original of outMsgId was written to WDQ: its mark, for ttlSeconds (the original's time to its expiry). A Redis
	 * error is logged: without the mark Core sends the DR to the early DR queue, which does not look in WDQ.
	 */
	public static void markInWdq(String outMsgId, int ttlSeconds) {
		if (outMsgId == null || outMsgId.isEmpty()) {
			return;
		}
		try {
			master(outMsgId).setString(wdqMarkKey(outMsgId), "1", Math.max(ttlSeconds, TTL_MARGIN_SECONDS));
		} catch (Exception e) {
			log.warn("WDQ mark not written to the report Redis. out={}", outMsgId, e);
		}
	}

	/** the WDQ rows of these outMsgIds were deleted (the MQM job gave their expired DRs): their marks deleted, one Lua a master */
	public static void deleteWdqMarks(java.util.Collection<String> outMsgIds) {
		Map<RedisConnection, List<String>> byMaster = new LinkedHashMap<RedisConnection, List<String>>();
		for (String id : outMsgIds) {
			if (id != null && !id.isEmpty()) {
				byMaster.computeIfAbsent(master(id), k -> new ArrayList<String>()).add(wdqMarkKey(id));
			}
		}
		for (Map.Entry<RedisConnection, List<String>> e : byMaster.entrySet()) {
			try {
				e.getKey().evalScript(DELETE_KEYS_LUA, e.getValue(), new ArrayList<String>());
			} catch (Exception ex) {
				log.warn("WDQ marks not deleted, they expire by their TTL. keys={}", e.getValue().size(), ex);
			}
		}
	}

	private static final String DELETE_KEYS_LUA = "for i = 1, #KEYS do redis.call('DEL', KEYS[i]) end return #KEYS";

	/** whether the original of outMsgId is in WDQ (its mark; read ahead in a batch) */
	public static boolean inWdq(String outMsgId) {
		if (outMsgId == null) {
			return false;
		}
		BatchScope b = batch.get();
		if (b != null && b.inWdq.contains(outMsgId)) {
			return true;
		}
		return master(outMsgId).getString(wdqMarkKey(outMsgId)) != null;
	}

	/** the report MQ master of a Core shard (shard % masters, not the stream mapping: read and written only through here): its DR scheduling data */
	public static RedisConnection placeOf(int shard) {
		RedisConnection[] m = RedisClient.getInstance().mqs(false);
		return m[Math.floorMod(shard, m.length)];
	}

	/** the report masters (each holds lookups and the scheduling data of its shards) */
	public static List<RedisConnection> masters() {
		return Arrays.asList(RedisClient.getInstance().mqs(false));
	}

	/**
	 * The original of the MT sent with this outMsgId (serialized), with ttlSeconds; false: not written (the caller
	 * stores it in WDQ)
	 */
	public static boolean put(GmmsMessage msg, String outMsgId, String value, int ttlSeconds) {
		try {
			long now = System.currentTimeMillis();
			long due = dueAt(msg, now);
			int ttl = (int) Math.max(ttlSeconds, (due - now) / 1000 + TTL_MARGIN_SECONDS);
			master(outMsgId).evalScript(PUT_LUA, Arrays.asList(key(outMsgId), DUE_ZSET),
					Arrays.asList(value, String.valueOf(ttl), String.valueOf(due)));
			return true;
		} catch (Exception e) {
			log.warn(msg, "DR lookup not written to the report Redis. out={}", outMsgId, e);
			return false;
		}
	}

	/**
	 * when the lookup of an MT goes to WDQ (ms): Redis_RetrieveRedisInterval after its dateIn, or at its expiry when that is
	 * earlier (the expiry date is GMT wall clock: the time zone offset added back), so that the WDQ job gives its
	 * expired DR in time; without the move a lookup whose expiry came first expired in Redis and got no DR at all
	 */
	static long dueAt(GmmsMessage msg, long now) {
		long dateIn = msg.getDateIn() != null ? msg.getDateIn().getTime() : now;
		long due = dateIn + intProperty("Redis_RetrieveRedisInterval", 30) * 60000L;
		if (msg.getExpiryDate() != null) {
			long expiry = msg.getExpiryDate().getTime() + (now - GmmsUtility.getInstance().getGMTTime().getTime());
			due = Math.min(due, expiry);
		}
		return due;
	}

	/**
	 * the original (serialized) of this outMsgId; null: none. In a batch ({@link #beginBatch}) the one read at its start
	 * is used once; one not found then is read again (an early DR's lookup may have been written meanwhile)
	 */
	public static String get(String outMsgId) {
		if (outMsgId == null) {
			return null;
		}
		BatchScope b = batch.get();
		if (b != null) {
			if (b.deleted.contains(outMsgId)) {
				return null;
			}
			String v = b.found.remove(outMsgId);
			if (v != null) {
				return v;
			}
		}
		return master(outMsgId).getString(key(outMsgId));
	}

	/** seconds the lookup of this outMsgId still lives; -2: none */
	public static long ttl(String outMsgId) {
		if (outMsgId == null) {
			return -2L;
		}
		try (redis.clients.jedis.Jedis j = master(outMsgId).getJedis()) {
			return j.ttl(key(outMsgId));
		}
	}

	/** after the final DR; in a batch ({@link #beginBatch}) deleted by {@link #endBatch} */
	public static void delete(String outMsgId) {
		if (outMsgId == null) {
			return;
		}
		BatchScope b = batch.get();
		if (b != null) {
			if (b.deleted.add(outMsgId)) {
				b.found.remove(outMsgId);
				List<String> d = b.deletes.computeIfAbsent(master(outMsgId), k -> new ArrayList<String>());
				d.add(key(outMsgId));
				d.add(wdqMarkKey(outMsgId));
			}
			return;
		}
		master(outMsgId).evalScript(DELETE_LUA, Arrays.asList(key(outMsgId), DUE_ZSET, wdqMarkKey(outMsgId)), new ArrayList<String>());
	}

	/** CoreInboundDrBatchLookup: the lookups of a batch of vendor DRs read and deleted together */
	public static boolean batchEnabled() {
		return !"false".equalsIgnoreCase(property("CoreInboundDrBatchLookup", "true"));
	}

	/**
	 * Start of a batch of vendor DRs on this thread: their lookups read with one MGET a report master. On a Redis error
	 * nothing is read ahead, each {@link #get} reads its own as before. Ended by {@link #endBatch}, also on an error.
	 */
	public static void beginBatch(List<String> outMsgIds) {
		BatchScope b = new BatchScope();
		batch.set(b);
		Map<RedisConnection, List<String>> byMaster = new LinkedHashMap<RedisConnection, List<String>>();
		for (String id : outMsgIds) {
			if (id != null && !id.isEmpty()) {
				byMaster.computeIfAbsent(master(id), k -> new ArrayList<String>()).add(id);
			}
		}
		for (Map.Entry<RedisConnection, List<String>> e : byMaster.entrySet()) {
			// the lookups and their WDQ marks in the same MGET
			List<String> keys = new ArrayList<String>();
			for (String id : e.getValue()) {
				keys.add(key(id));
			}
			for (String id : e.getValue()) {
				keys.add(wdqMarkKey(id));
			}
			int n = e.getValue().size();
			try {
				List<String> values = e.getKey().mgetStrict(keys);
				for (int i = 0; i < n && values != null && i < values.size(); i++) {
					if (values.get(i) != null) {
						b.found.put(e.getValue().get(i), values.get(i));
					}
					if (n + i < values.size() && values.get(n + i) != null) {
						b.inWdq.add(e.getValue().get(i));
					}
				}
			} catch (Exception ex) {
				log.warn("DR lookups of a batch not read ahead, read one by one. keys={}", keys.size(), ex);
			}
		}
	}

	/** End of the batch: the lookups deleted in it, one Lua a report master (a failure: they expire by their TTL) */
	public static void endBatch() {
		BatchScope b = batch.get();
		batch.remove();
		if (b == null) {
			return;
		}
		for (Map.Entry<RedisConnection, List<String>> e : b.deletes.entrySet()) {
			try {
				e.getKey().evalScript(DELETE_BATCH_LUA, Arrays.asList(DUE_ZSET), e.getValue());
			} catch (Exception ex) {
				log.warn("DR lookups of a batch not deleted from the report Redis, they expire by their TTL. keys={}",
						e.getValue().size(), ex);
			}
		}
	}

	/** outMsgId -> its lookup (serialized original), for those that have one: one MGET per master (the MQM job's early DRs) */
	public static Map<String, String> values(List<String> outMsgIds) {
		Map<String, String> found = new HashMap<String, String>();
		if (outMsgIds == null || outMsgIds.isEmpty()) {
			return found;
		}
		Map<RedisConnection, List<String>> byMaster = new LinkedHashMap<RedisConnection, List<String>>();
		for (String id : outMsgIds) {
			byMaster.computeIfAbsent(master(id), k -> new ArrayList<String>()).add(id);
		}
		for (Map.Entry<RedisConnection, List<String>> e : byMaster.entrySet()) {
			List<String> keys = new ArrayList<String>();
			for (String id : e.getValue()) {
				keys.add(key(id));
			}
			List<String> v = e.getKey().mgetStrict(keys);
			for (int i = 0; i < e.getValue().size() && v != null && i < v.size(); i++) {
				if (v.get(i) != null) {
					found.put(e.getValue().get(i), v.get(i));
				}
			}
		}
		return found;
	}

	/** the outMsgIds that have a lookup: one MGET per master */
	public static Set<String> existing(List<String> outMsgIds) {
		Set<String> found = new HashSet<String>();
		if (outMsgIds == null || outMsgIds.isEmpty()) {
			return found;
		}
		Map<RedisConnection, List<String>> byMaster = new LinkedHashMap<RedisConnection, List<String>>();
		for (String id : outMsgIds) {
			byMaster.computeIfAbsent(master(id), k -> new ArrayList<String>()).add(id);
		}
		for (Map.Entry<RedisConnection, List<String>> e : byMaster.entrySet()) {
			List<String> keys = new ArrayList<String>();
			for (String id : e.getValue()) {
				keys.add(key(id));
			}
			List<String> values = e.getKey().mgetStrict(keys);
			for (int i = 0; i < e.getValue().size(); i++) {
				if (values != null && i < values.size() && values.get(i) != null) {
					found.add(e.getValue().get(i));
				}
			}
		}
		return found;
	}

	/** what the MQM job does with an original still without a final DR: stores it in WDQ */
	public interface Mover {
		boolean move(GmmsMessage original);
	}

	/**
	 * MQM job: on every report master the due lookups (drl:due:at: their time has come; drl:due, written before
	 * 2026-11-26: dateIn older than olderThanMs), at most DrLookup.MoveBatchSize a master, set and round, go to WDQ and
	 * are deleted from Redis; one not stored stays claimed and is due again after DrLookup.ClaimTimeoutMs. Returns how
	 * many were moved.
	 */
	public static int moveDue(long olderThanMs, Mover mover) {
		RedisConnection[] masters = RedisClient.getInstance().mqs(false);
		int moved = 0;
		long now = System.currentTimeMillis();
		int batch = intProperty("DrLookup.MoveBatchSize", 500);
		long claimEnd = now + longProperty("DrLookup.ClaimTimeoutMs", 60000L);
		for (RedisConnection r : masters) {
			try {
				r.evalScript(REQUEUE_LUA, Arrays.asList(PROCESSING_ZSET, DUE_ZSET), Arrays.asList(String.valueOf(now), String.valueOf(batch)));
				List<Object> claimed = new ArrayList<Object>((List<?>) r.evalScript(CLAIM_LUA, Arrays.asList(DUE_ZSET, PROCESSING_ZSET),
						Arrays.asList(String.valueOf(now), String.valueOf(claimEnd), String.valueOf(batch))));
				claimed.addAll((List<?>) r.evalScript(CLAIM_LUA, Arrays.asList(LEGACY_DUE_ZSET, PROCESSING_ZSET),
						Arrays.asList(String.valueOf(now - olderThanMs), String.valueOf(claimEnd), String.valueOf(batch))));
				List<String> done = new ArrayList<String>();
				for (int i = 0; i + 1 < claimed.size(); i += 2) {
					String entry = String.valueOf(claimed.get(i));
					String value = String.valueOf(claimed.get(i + 1));
					if (value.isEmpty()) {
						done.add(entry);   // its final DR came meanwhile, or it expired
						continue;
					}
					GmmsMessage original = SerializableHandler.convertRedisMssage2GmmsMessage(value);
					if (original == null) {
						log.warn("DR lookup not readable, dropped. key={}", entry);
						done.add(entry);
					} else if (mover.move(original)) {
						done.add(entry);
						moved++;
					} else {
						log.warn(original, "DR lookup not moved to WDQ, tried again after the claim. key={}", entry);
					}
				}
				if (!done.isEmpty()) {
					r.evalScript(RESOLVE_LUA, Arrays.asList(PROCESSING_ZSET), done);
				}
			} catch (Exception e) {
				log.warn("DR lookup move to WDQ failed on a report master, tried again later", e);
			}
		}
		return moved;
	}

	private static String property(String key, String def) {
		return GmmsUtility.getInstance().getCommonProperty(key, def).trim();
	}

	private static int intProperty(String key, int def) {
		try {
			return Integer.parseInt(property(key, String.valueOf(def)));
		} catch (Exception e) {
			return def;
		}
	}

	private static long longProperty(String key, long def) {
		try {
			return Long.parseLong(property(key, String.valueOf(def)));
		} catch (Exception e) {
			return def;
		}
	}
}
