package com.king.gmms.messagequeue;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.king.framework.SystemLogger;
import com.king.gmms.GmmsUtility;
import com.king.gmms.domain.A2PCustomerInfo;
import com.king.redis.RedisConnection;

/**
 * Stream writes of many threads to one MQ master in one Lua (docs/减少每条消息Redis命令数设计.md 3.1, 3.1.1): the
 * Server's MTs (stream:mt:pending), the customers' DR results (with the ack of their dr:pending entry), the Client's
 * submit results and vendor DRs. Group commit: with no batch of this process on its way to the master a write goes at
 * once; while StreamWriteBatchInFlight batches are, it waits in the queue and goes with the next batch, written by the
 * first thread waiting (the others are woken when their item is written). So there is no wait when it is quiet, and
 * the busier Redis is, the more a batch takes.
 * <p>
 * Who takes part: the ssid of the stream (the customer of an MT or a DR result, the channel of a submit result or a
 * vendor DR) with StreamWriteBatch 1 in cm, else GmmsConfig StreamWriteBatchDefault (0: nobody). A write waits at most
 * StreamWriteBatchMaxWaitMs (the ssid's, else GmmsConfig's) for its batch, then goes on its own.
 * <p>
 * Each item is written with redis.pcall: one that fails (a key of another type) is reported failed on its own, the
 * others of the batch are written. A Redis error of the whole call fails every item of the batch, as one write fails
 * today.
 */
public final class StreamWriteBatcher {
	private static final SystemLogger log = SystemLogger.getSystemLogger(StreamWriteBatcher.class);
	private static final StreamWriteBatcher INSTANCE = new StreamWriteBatcher();

	private static final int WAITING = 0, DONE = 1, LEADER = 2;

	/** One write: XADD + doorbell (+ the stream index when the doorbell is new), and an XACK + XDEL when ackStream is set */
	public static final class Item {
		final String stream, doorbell;
		final long score;
		final List<String> fieldValues;
		final String ackStream, ackGroup, ackId;
		/** written: the entry id, '' failed */
		volatile String id;
		volatile long acked;
		volatile Exception error;
		/** WAITING, DONE (written or failed: id, acked, error set before) or LEADER (write the next batch) */
		private volatile int state = WAITING;

		public Item(String stream, String doorbell, long score, List<String> fieldValues, String ackStream, String ackGroup,
				String ackId) {
			this.stream = stream;
			this.doorbell = doorbell;
			this.score = score;
			this.fieldValues = fieldValues;
			this.ackStream = ackStream;
			this.ackGroup = ackGroup;
			this.ackId = ackId;
		}

		/** the entry id, null when not written */
		public String id() {
			return id == null || id.isEmpty() ? null : id;
		}

		public long acked() {
			return acked;
		}

		public Exception error() {
			return error;
		}
	}

	/** the writes of this process to one master */
	private static final class Lane {
		final ArrayDeque<Item> queue = new ArrayDeque<Item>();
		int inFlight;
	}

	private final Map<RedisConnection, Lane> lanes = new ConcurrentHashMap<RedisConnection, Lane>();

	// KEYS per item: stream, doorbell, ack stream ('' without). ARGV: 1 maxLen, 2 '~'|'', 3 index key, then per item:
	// score, ack group, ack id, n, n field,value pairs. Returns per item: id ('' failed), acked (-1 failed)
	private static final String WRITE_BATCH_LUA =
			"local out = {} local a = 4 "
			+ "for i = 1, #KEYS, 3 do "
			+ "  local s, d, k = KEYS[i], KEYS[i + 1], KEYS[i + 2] "
			+ "  local score, g, aid, n = ARGV[a], ARGV[a + 1], ARGV[a + 2], tonumber(ARGV[a + 3]) "
			+ "  a = a + 4 "
			+ "  local args = {s, 'MAXLEN'} "
			+ "  if ARGV[2] == '~' then args[#args + 1] = '~' end "
			+ "  args[#args + 1] = ARGV[1] args[#args + 1] = '*' "
			+ "  for j = a, a + 2 * n - 1 do args[#args + 1] = ARGV[j] end "
			+ "  a = a + 2 * n "
			+ "  local id = redis.pcall('XADD', unpack(args)) "
			+ "  if type(id) == 'table' and id.err then out[#out + 1] = '' out[#out + 1] = -1 "
			+ "  else "
			+ "    if redis.call('ZADD', d, 'NX', score, s) == 1 then redis.call('SADD', ARGV[3], s) end "
			+ "    local acked = 0 "
			+ "    if k ~= '' then "
			+ "      acked = redis.call('XACK', k, g, aid) "
			+ "      if acked > 0 then redis.call('XDEL', k, aid) end "
			+ "    end "
			+ "    out[#out + 1] = id out[#out + 1] = acked "
			+ "  end "
			+ "end "
			+ "return out";

	private StreamWriteBatcher() {
	}

	public static StreamWriteBatcher getInstance() {
		return INSTANCE;
	}

	/**
	 * Whether writes to streams of this ssid go through the batcher: cm StreamWriteBatch of the ssid (-1 or not set:
	 * GmmsConfig StreamWriteBatchDefault, default 0)
	 */
	public static boolean enabledFor(int ssid) {
		A2PCustomerInfo c = customer(ssid);
		int v = c == null ? -1 : c.getStreamWriteBatch();
		if (v < 0) {
			v = intProperty("StreamWriteBatchDefault", 0);
		}
		return v > 0;
	}

	/** StreamWriteBatchMaxWaitMs of the ssid (cm), else GmmsConfig (default 5) */
	static long maxWaitMs(int ssid) {
		A2PCustomerInfo c = customer(ssid);
		int v = c == null ? -1 : c.getStreamWriteBatchMaxWaitMs();
		return v >= 0 ? v : intProperty("StreamWriteBatchMaxWaitMs", 5);
	}

	/**
	 * The ssid of a stream written through the batcher: stream:mt:pending:{ssid}:{shard},
	 * stream:core:results:{ssid}:{shard}, stream:core:inbound-dr:{ssid}:{shard}; -1 for another stream
	 */
	public static int ssidOf(String stream) {
		if (stream == null || !(stream.startsWith(StreamQueueManager.STR_MT_PENDING_PREFIX)
				|| stream.startsWith(StreamQueueManager.STR_CORE_RESULTS + ":")
				|| stream.startsWith(StreamQueueManager.STR_INBOUND_DR_PREFIX))) {
			return -1;
		}
		int last = stream.lastIndexOf(':');
		int prev = last > 0 ? stream.lastIndexOf(':', last - 1) : -1;
		if (prev < 0) {
			return -1;
		}
		try {
			return Integer.parseInt(stream.substring(prev + 1, last));
		} catch (NumberFormatException e) {
			return -1;
		}
	}

	/**
	 * Write the item with the next batch to master; returns when it is written (or failed: {@link Item#id()} null).
	 * maxWaitMs: at most this long in the queue, then the item is written on its own.
	 */
	public void write(RedisConnection master, Item item, long maxWaitMs, long maxLen, boolean approximate) {
		Lane lane = lanes.computeIfAbsent(master, k -> new Lane());
		boolean lead;
		synchronized (lane) {
			lane.queue.addLast(item);
			lead = lane.inFlight < Math.max(1, intProperty("StreamWriteBatchInFlight", 2));
			if (lead) {
				lane.inFlight++;
			}
		}
		if (lead) {
			lead(master, lane, maxLen, approximate);
			if (item.state == DONE) {
				return;
			}
			// more than StreamWriteBatchMax were queued before it: it waits for a next batch (or is made the leader of it)
		}
		long deadline = System.currentTimeMillis() + Math.max(0L, maxWaitMs);
		synchronized (item) {
			long left;
			while (item.state == WAITING && (left = deadline - System.currentTimeMillis()) > 0) {
				waitOn(item, left);
			}
		}
		if (item.state == LEADER) {
			lead(master, lane, maxLen, approximate);
			if (item.state != DONE) {
				awaitDone(item);
			}
			return;
		}
		if (item.state == DONE) {
			return;
		}
		boolean alone;
		synchronized (lane) {
			alone = item.state == WAITING && lane.queue.remove(item);
		}
		if (alone) {
			// waited StreamWriteBatchMaxWaitMs: on its own, outside the in-flight limit
			execute(master, Arrays.asList(item), maxLen, approximate);
			return;
		}
		// taken by a leader, or made one, just now
		if (item.state == LEADER) {
			lead(master, lane, maxLen, approximate);
		}
		awaitDone(item);
	}

	/**
	 * This thread holds one of the lane's in-flight places: write a batch from the head of the queue, then hand the
	 * place to the first item still waiting (it writes the next batch) or give it back.
	 */
	private void lead(RedisConnection master, Lane lane, long maxLen, boolean approximate) {
		List<Item> batch = new ArrayList<Item>();
		int max = Math.max(1, intProperty("StreamWriteBatchMax", 64));
		synchronized (lane) {
			while (batch.size() < max && !lane.queue.isEmpty()) {
				batch.add(lane.queue.pollFirst());
			}
		}
		try {
			if (!batch.isEmpty()) {
				execute(master, batch, maxLen, approximate);
			}
		} finally {
			Item next = null;
			synchronized (lane) {
				next = lane.queue.peekFirst();
				if (next == null) {
					lane.inFlight--;
				} else {
					next.state = LEADER;   // keeps the in-flight place; it stays in the queue and takes itself first
				}
			}
			if (next != null) {
				synchronized (next) {
					next.notifyAll();
				}
			}
		}
	}

	/** one Lua for the items (all on master); each item DONE with its id, '' and the error when it failed */
	void execute(RedisConnection master, List<Item> items, long maxLen, boolean approximate) {
		List<String> keys = new ArrayList<String>(items.size() * 3);
		List<String> args = new ArrayList<String>();
		args.add(String.valueOf(maxLen));
		args.add(approximate ? "~" : "");
		args.add(StreamQueueManager.STREAM_INDEX_KEY);
		for (Item it : items) {
			keys.add(it.stream);
			keys.add(it.doorbell);
			keys.add(it.ackStream == null ? "" : it.ackStream);
			args.add(String.valueOf(it.score));
			args.add(it.ackGroup == null ? "" : it.ackGroup);
			args.add(it.ackId == null ? "" : it.ackId);
			int n = it.fieldValues == null ? 0 : it.fieldValues.size() / 2;
			args.add(String.valueOf(n));
			for (int j = 0; j < 2 * n; j++) {
				args.add(it.fieldValues.get(j));
			}
		}
		List<?> out = null;
		Exception failure = null;
		try {
			out = (List<?>) master.evalScript(WRITE_BATCH_LUA, keys, args);
		} catch (Exception e) {
			failure = e;
			log.warn("Stream write batch of {} failed: {}", items.size(), e.getMessage());
		}
		for (int i = 0; i < items.size(); i++) {
			Item it = items.get(i);
			if (out != null && 2 * i + 1 < out.size()) {
				it.id = String.valueOf(out.get(2 * i));
				Object a = out.get(2 * i + 1);
				it.acked = a instanceof Long ? (Long) a : -1L;
				if (it.id.isEmpty()) {
					it.error = new IllegalStateException("XADD to " + it.stream + " failed");
				}
			} else {
				it.id = "";
				it.acked = -1L;
				it.error = failure != null ? failure : new IllegalStateException("no reply for " + it.stream);
			}
			synchronized (it) {
				it.state = DONE;
				it.notifyAll();
			}
		}
	}

	private static void awaitDone(Item item) {
		synchronized (item) {
			while (item.state != DONE) {
				waitOn(item, 1000L);
			}
		}
	}

	private static void waitOn(Object o, long ms) {
		try {
			o.wait(ms);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	private static A2PCustomerInfo customer(int ssid) {
		try {
			return ssid < 0 ? null : GmmsUtility.getInstance().getCustomerManager().getCustomerBySSID(ssid);
		} catch (Exception e) {
			return null;
		}
	}

	private static int intProperty(String key, int def) {
		try {
			return Integer.parseInt(GmmsUtility.getInstance().getCommonProperty(key, String.valueOf(def)).trim());
		} catch (Exception e) {
			return def;
		}
	}
}
