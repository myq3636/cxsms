package com.king.redis;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.LinkedHashSet;
import java.util.concurrent.atomic.AtomicBoolean;

import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;
import redis.clients.jedis.Pipeline;
import redis.clients.jedis.Protocol;
import redis.clients.jedis.Response;
import redis.clients.jedis.StreamEntryID;
import redis.clients.jedis.params.XAddParams;
import redis.clients.jedis.params.XAutoClaimParams;
import redis.clients.jedis.params.XClaimParams;
import redis.clients.jedis.params.XPendingParams;
import redis.clients.jedis.params.XReadGroupParams;
import redis.clients.jedis.params.ZRangeParams;
import redis.clients.jedis.params.ScanParams;
import redis.clients.jedis.resps.ScanResult;
import redis.clients.jedis.resps.StreamEntry;
import redis.clients.jedis.resps.StreamPendingEntry;
import redis.clients.jedis.resps.StreamPendingSummary;

import org.apache.commons.pool2.impl.GenericObjectPoolConfig;

import com.king.framework.SystemLogger;
import com.king.redis.RedisConnection.RedisTask;

/**
 * Redis connection wrapper using JedisPool.
 * 
 * All methods use try-with-resources to ensure Jedis instances are
 * always returned to the pool exactly once, even on exceptions.
 */
public class RedisConnection {

	private static final SystemLogger logger = SystemLogger
			.getSystemLogger(RedisConnection.class);

	/**
	 * redis pool
	 */
	protected JedisPool pool;
	/**
	 * 执行扣库存的脚本
	 */
	public static final String STOCK_LUA;
	/**
	 * Several stocks taken together (SMSOptionChargeByGateWay and SMSOptionChargeCountryByGateWay of one customer): every
	 * key must exist and hold num, else nothing is taken. -3: a key not initialised, -2: not enough, else what the first key holds after.
	 */
	public static final String STOCK_ALL_LUA = "for i = 1, #KEYS do"
			+ "    if (redis.call('exists', KEYS[i]) == 0) then return -3; end;"
			+ "    if (tonumber(redis.call('get', KEYS[i])) < tonumber(ARGV[1])) then return -2; end;"
			+ "end;"
			+ "local left = 0;"
			+ "for i = 1, #KEYS do"
			+ "    local v = redis.call('incrby', KEYS[i], 0 - tonumber(ARGV[1]));"
			+ "    if (i == 1) then left = v; end;"
			+ "end;"
			+ "return left;";

	static {
		/**
		 *
		 * @desc 扣减库存Lua脚本 库存（stock）0：表示没有库存
		 *       库存（stock）大于0：表示剩余库存
		 *       库存（stock）-1：表示不限库存去掉
		 *       sb.append(" if (stock == -1) then");
		 *       sb.append(" return -1;");
		 *       sb.append(" end;");
		 * @params 库存key
		 * @return -3:库存未初始化 -2:库存不足 ; 大于等于0:剩余库存（扣减之后剩余的库存）
		 *         redis缓存的库存(value)是-1表示不限库存，直接返回1
		 */
		StringBuilder sb = new StringBuilder();
		sb.append("if (redis.call('exists', KEYS[1]) == 1) then");
		sb.append("    local stock = tonumber(redis.call('get', KEYS[1]));");
		sb.append("    local num = tonumber(ARGV[1]);");
		sb.append("    if (stock >= num) then");
		sb.append("        return redis.call('incrby', KEYS[1], 0 - num);");
		sb.append("    end;");
		sb.append("    return -2;");
		sb.append("end;");
		sb.append("return -3;");
		STOCK_LUA = sb.toString();
	}

	public RedisConnection(GenericObjectPoolConfig<Jedis> config, String host, int port,
			boolean isAuth, String pwd) {
		this(config, host, port, isAuth, pwd, Protocol.DEFAULT_TIMEOUT);
	}

	public RedisConnection(GenericObjectPoolConfig<Jedis> config, String host, int port,
			boolean isAuth, String pwd, int timeoutMs) {
		long start = System.currentTimeMillis();
		AtomicBoolean poolCreated = new AtomicBoolean(false);
		startPoolCreateWatchdog(Thread.currentThread(), poolCreated, host, port);
		logger.info("JedisPool create start. host={}, port={}, auth={}, timeoutMs={}, jedisJar={}, commonsPoolJar={}",
				host, port, isAuth, timeoutMs, getCodeLocation(JedisPool.class),
				getCodeLocation(org.apache.commons.pool2.impl.GenericObjectPool.class));
		try {
			if (isAuth) {
				pool = new JedisPool(config, host, port, timeoutMs, pwd);
			} else {
				pool = new JedisPool(config, host, port, timeoutMs);
			}
		} catch (Throwable t) {
			poolCreated.set(true);
			logger.error("JedisPool create failed. host={}, port={}, auth={}, timeoutMs={}, costMs={}, jedisJar={}, commonsPoolJar={}",
					host, port, isAuth, timeoutMs, System.currentTimeMillis() - start,
					getCodeLocation(JedisPool.class),
					getCodeLocation(org.apache.commons.pool2.impl.GenericObjectPool.class), t);
			if (t instanceof Error) {
				throw (Error) t;
			}
			if (t instanceof RuntimeException) {
				throw (RuntimeException) t;
			}
			throw new RuntimeException(t);
		}
		poolCreated.set(true);
		logger.info("JedisPool create finished. host={}, port={}, costMs={}",
				host, port, System.currentTimeMillis() - start);
	}

	private static void startPoolCreateWatchdog(final Thread targetThread, final AtomicBoolean poolCreated,
			final String host, final int port) {
		Thread watchdog = new Thread(() -> {
			try {
				Thread.sleep(10000L);
				if (poolCreated.get()) {
					return;
				}
				StringBuilder stack = new StringBuilder();
				StackTraceElement[] trace = targetThread.getStackTrace();
				for (int i = 0; i < trace.length; i++) {
					stack.append("\n\tat ").append(trace[i]);
				}
				logger.error("JedisPool create still running after 10s. host={}, port={}, targetThread={}, state={}, stack={}",
						host, port, targetThread.getName(), targetThread.getState(), stack.toString());
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			} catch (Exception e) {
				logger.error("JedisPool create watchdog failed. host={}, port={}", host, port, e);
			}
		}, "JedisPoolCreateWatchdog-" + host + "-" + port);
		watchdog.setDaemon(true);
		watchdog.start();
	}

	private static String getCodeLocation(Class<?> clazz) {
		try {
			java.security.CodeSource codeSource = clazz.getProtectionDomain().getCodeSource();
			return codeSource == null || codeSource.getLocation() == null ? "unknown" : codeSource.getLocation().toString();
		} catch (Exception e) {
			return "unknown:" + e.getMessage();
		}
	}

	/**
	 * get redis from redis pool
	 */
	public Jedis getJedis() {

		if (pool == null) {
			return null;
		}
		Jedis jedis = null;
		try {
			jedis = pool.getResource();
		} catch (Exception e) {
			logger.error("get redis error !");
		}
		return jedis;
	}

	public void destroy() {
		if (pool == null) {
			return;
		}
		try {
			pool.destroy();
		} catch (Exception e) {
			logger.error("Fail to close the Jedis pool, and exception is {}",
					e.getMessage());
		}
	}

	/**
	 * set object
	 */
	public boolean setObject(String key, Object obj) {
		try (Jedis jedis = pool.getResource()) {
			String result = jedis.set(key, SerializableHandler.objectToString(obj));
			return "OK".equalsIgnoreCase(result);
		} catch (Exception e) {
			logger.error("setObject failed. key={}", key, e);
			return false;
		}
	}

	public boolean setString(String key, String obj) {
		try (Jedis jedis = pool.getResource()) {
			String result = jedis.set(key, obj);
			return "OK".equalsIgnoreCase(result);
		} catch (Exception e) {
			logger.error("setString failed. key={}", key, e);
			return false;
		}
	}

	public Long incblackhole(String key) {
		try (Jedis jedis = pool.getResource()) {
			return jedis.incr(key);
		} catch (Exception e) {
			logger.error("incblackhole failed. key={}", key, e);
			return null;
		}
	}

	public Long incrString(String key) {
		try (Jedis jedis = pool.getResource()) {
			return jedis.incr(key);
		} catch (Exception e) {
			logger.error("incrString failed. key={}", key, e);
			return null;
		}
	}

	/**
	 * 原子 INCR + 首次 EXPIRE（H-6）：单条 Lua 完成自增并在计数为 1（新建）时设置 TTL，
	 * 避免 "INCR 与 EXPIRE 两步之间崩溃/失败导致计数 key 无 TTL 永久残留、该桶永久限流"。
	 * 计数已存在但没有 TTL（旧代码两步写入时残留）时也补上 TTL。
	 * @return 自增后的计数；异常返回 null（调用方据此 fail-open）。
	 */
	public Long incrWithExpire(String key, int expireSeconds) {
		String script = "local v = redis.call('INCR', KEYS[1]); "
				+ "if v == 1 or redis.call('TTL', KEYS[1]) == -1 then "
				+ "redis.call('EXPIRE', KEYS[1], tonumber(ARGV[1])); end; return v";
		try (Jedis jedis = pool.getResource()) {
			Object r = evalCached(jedis, script, Arrays.asList(key), Arrays.asList(String.valueOf(expireSeconds)));
			return r instanceof Long ? (Long) r : null;
		} catch (Exception e) {
			logger.error("incrWithExpire failed. key={}", key, e);
			return null;
		}
	}

	public boolean setString(String key, String obj, int time) {
		try (Jedis jedis = pool.getResource()) {
			String result = jedis.setex(key, (long) time, obj);
			return "OK".equalsIgnoreCase(result);
		} catch (Exception e) {
			logger.error("setString failed. key={}", key, e);
			return false;
		}
	}

	public boolean setPendingMessage(String key, String value, int expireTime,
			String zsetKey, double score, String registryKey) {
		try (Jedis jedis = pool.getResource()) {
			Pipeline p = jedis.pipelined();
			Response<String> setResp = p.setex(key, (long) expireTime, value);
			p.zadd(zsetKey, score, key);
			if (registryKey != null && registryKey.length() > 0) {
				p.sadd(registryKey, zsetKey);
			}
			p.sync();
			return setResp != null && "OK".equalsIgnoreCase(setResp.get());
		} catch (Exception e) {
			logger.error("setPendingMessage failed. key={}, zsetKey={}", key, zsetKey, e);
			return false;
		}
	}

	public String consumePendingMessage(String key, String zsetKey) {
		String script = "local v=redis.call('GET',KEYS[1]);"
				+ "if v then redis.call('DEL',KEYS[1]); redis.call('ZREM',KEYS[2],KEYS[1]); end;"
				+ "return v";
		try (Jedis jedis = pool.getResource()) {
			Object value = evalCached(jedis, script, Arrays.asList(key, zsetKey), new ArrayList<String>());
			return value == null ? null : value.toString();
		} catch (Exception e) {
			logger.error("consumePendingMessage failed. key={}, zsetKey={}", key, zsetKey, e);
			return null;
		}
	}

	public boolean requeuePendingMessageIfExists(String key, String value, int expireTime,
			String zsetKey, double score) {
		String script = "local v=redis.call('GET',KEYS[1]);"
				+ "if not v then redis.call('ZREM',KEYS[2],KEYS[1]); return 0; end;"
				+ "redis.call('SETEX',KEYS[1],ARGV[1],ARGV[2]);"
				+ "redis.call('ZADD',KEYS[2],ARGV[3],KEYS[1]);"
				+ "return 1";
		try (Jedis jedis = pool.getResource()) {
			Object result = evalCached(jedis, script, Arrays.asList(key, zsetKey),
					Arrays.asList(String.valueOf(expireTime), value, String.valueOf(score)));
			return result != null && Long.parseLong(result.toString()) == 1L;
		} catch (Exception e) {
			logger.error("requeuePendingMessageIfExists failed. key={}, zsetKey={}", key, zsetKey, e);
			return false;
		}
	}

	/**
	 * Set key to value only if key does not exist (atomic SETNX + EXPIRE).
	 * Returns the existing value if key already exists, or null if this call set
	 * the key.
	 * This replaces the pattern: getString() + setString() inside synchronized
	 * block.
	 *
	 * @param key           Redis key
	 * @param value         value to set if key doesn't exist
	 * @param expireSeconds TTL in seconds
	 * @return null if this call set the key successfully; the existing value if key
	 *         already existed
	 */
	public String setnxString(String key, String value, int expireSeconds) {
		try (Jedis jedis = pool.getResource()) {
			Long result = jedis.setnx(key, value);
			if (result != null && result == 1L) {
				// Key was set by us (didn't exist before), set expiry
				jedis.expire(key, expireSeconds);
				return null; // indicates "we set it"
			} else {
				// Key already existed, return the existing value
				return jedis.get(key);
			}
		} catch (Exception e) {
			logger.error("setnxString failed. key={}", key, e);
			return null;
		}
	}

	public boolean setStringIfAbsent(String key, String value, int expireSeconds) {
		String script = "if redis.call('exists', KEYS[1]) == 0 then "
				+ "redis.call('setex', KEYS[1], tonumber(ARGV[2]), ARGV[1]); return 1; "
				+ "else return 0; end";
		try (Jedis jedis = pool.getResource()) {
			Object result = evalCached(jedis, script, Arrays.asList(key),
					Arrays.asList(value, String.valueOf(expireSeconds)));
			return Long.valueOf(1L).equals(result);
		} catch (Exception e) {
			logger.error("setStringIfAbsent failed. key={}", key, e);
			return false;
		}
	}

	public boolean compareAndSetString(String key, String expectedValue, String newValue, int expireSeconds) {
		String script = "if redis.call('get', KEYS[1]) == ARGV[1] then "
				+ "redis.call('setex', KEYS[1], tonumber(ARGV[3]), ARGV[2]); return 1; "
				+ "else return 0; end";
		try (Jedis jedis = pool.getResource()) {
			Object result = evalCached(jedis, script, Arrays.asList(key),
					Arrays.asList(expectedValue, newValue, String.valueOf(expireSeconds)));
			return Long.valueOf(1L).equals(result);
		} catch (Exception e) {
			logger.error("compareAndSetString failed. key={}", key, e);
			return false;
		}
	}

	public boolean deleteIfStringEquals(String key, String expectedValue) {
		String script = "if redis.call('get', KEYS[1]) == ARGV[1] then "
				+ "return redis.call('del', KEYS[1]); else return 0; end";
		try (Jedis jedis = pool.getResource()) {
			Object result = evalCached(jedis, script, Arrays.asList(key), Arrays.asList(expectedValue));
			return Long.valueOf(1L).equals(result);
		} catch (Exception e) {
			logger.error("deleteIfStringEquals failed. key={}", key, e);
			return false;
		}
	}

	public Map<String, String> hgetAll(String key) {
		try (Jedis jedis = pool.getResource()) {
			return jedis.hgetAll(key);
		} catch (Exception e) {
			logger.error("hgetAll failed. key={}", key, e);
			return null;
		}
	}

	public Long delKey(String key) {
		try (Jedis jedis = pool.getResource()) {
			return jedis.del(key);
		} catch (Exception e) {
			logger.error("delKey failed. key={}", key, e);
			return 0L;
		}
	}

	public void setExpired(String key, int time) {
		try (Jedis jedis = pool.getResource()) {
			jedis.expire(key, (long) time);
		} catch (Exception e) {
			logger.error("setExpired failed. key={}", key, e);
		}
	}

	public Set<String> keys(String pattern) {
		try (Jedis jedis = pool.getResource()) {
			return jedis.keys(pattern);
		} catch (Exception e) {
			logger.error("keys failed. pattern={}", pattern, e);
			return null;
		}
	}

	public ScanResult<String> scanKeys(String cursor, String pattern, int count) {
		try (Jedis jedis = pool.getResource()) {
			ScanParams params = new ScanParams();
			if (pattern != null && pattern.length() > 0) {
				params.match(pattern);
			}
			if (count > 0) {
				params.count(count);
			}
			return jedis.scan(cursor, params);
		} catch (Exception e) {
			logger.error("scan failed. cursor={}, pattern={}, count={}", cursor, pattern, count, e);
			return null;
		}
	}

	public boolean setPipeline(String key, String value, int expireTime,
			String hashKey) {
		try (Jedis jedis = pool.getResource()) {
			Pipeline p = jedis.pipelined();
			Response<String> resp = p.setex(key, (long) expireTime, value);
			p.hset(hashKey, key, "");
			p.sync();
			String result = null;
			if (resp != null) {
				result = resp.get();
			}
			if (!("OK".equalsIgnoreCase(result))) {
				// Rollback: delete the partial data
				Pipeline rollback = jedis.pipelined();
				rollback.del(key);
				rollback.hdel(hashKey, key);
				rollback.sync();
				return false;
			}
			return true;
		} catch (Exception e) {
			logger.error("setPipeline failed. key={}", key, e);
			// Best-effort cleanup with a new connection
			try (Jedis cleanupJedis = pool.getResource()) {
				Pipeline p = cleanupJedis.pipelined();
				p.del(key);
				p.hdel(hashKey, key);
				p.sync();
			} catch (Exception ex) {
				logger.error("setPipeline cleanup failed. key={}", key, ex);
			}
			return false;
		}
	}

	public static class RedisTask {
		public enum Type {
			LPUSH, HINCRBY
		}

		public Type type;
		public String key;
		public String value;

		public RedisTask(Type t, String k, String v) {
			this.type = t;
			this.key = k;
			this.value = v;
		}
	}

	public void executeAsyncPipeline(java.util.List<RedisTask> batch) {
		try (Jedis jedis = pool.getResource()) {
			Pipeline p = jedis.pipelined();
			for (RedisTask task : batch) {
				if (task.type == RedisTask.Type.LPUSH) {
					p.lpush(task.key, task.value);
				} else if (task.type == RedisTask.Type.HINCRBY) {
					p.hincrBy(task.key, task.value, 1L);
				}
			}
			p.sync();
		} catch (Exception e) {
			logger.error("Async Pipeline execution failed for batch size {}", batch.size(), e);
		}
	}

	public boolean setHashMapWithPipline(String keyword, Map<String, Map<String, String>> infos) {
		try (Jedis jedis = pool.getResource()) {
			Pipeline p = jedis.pipelined();
			List<String> keys = new ArrayList<String>();
			for (Map.Entry<String, Map<String, String>> entries : infos.entrySet()) {
				String routingKey = entries.getKey();
				// logger.info("routing redis value: {}, {}", routingKey, entries.getValue());
				String sufferInfo = "";
				if (routingKey.contains("_")) {
					sufferInfo = routingKey.split("_")[0];
					routingKey = routingKey.split("_")[1];

				}
				String lastIndex = "";
				if (sufferInfo.contains("RoutingRelay")
						&& !sufferInfo.endsWith("RoutingRelay")) {
					lastIndex = sufferInfo.split("RoutingRelay")[1];
				}
				String key = keyword + lastIndex + "_" + routingKey;
				p.hset(key, entries.getValue());
				keys.add(key);
			}
			p.sadd("routingkey", keys.toArray(new String[keys.size()]));
			p.sync();
			return true;
		} catch (Exception e) {
			logger.error("setHashMapWithPipline failed. key={}", keyword, e);
			return false;
		}
	}

	public void delPipeline(String key, String hashKey) {
		try (Jedis jedis = pool.getResource()) {
			Pipeline p = jedis.pipelined();
			p.del(key);
			p.hdel(hashKey, key);
			p.sync();
		} catch (Exception e) {
			logger.error("delPipeline failed. key={}", key, e);
		}
	}

	/**
	 * set object
	 */
	public boolean setObject(String key, Object obj, long time) {
		try (Jedis jedis = pool.getResource()) {
			String result = jedis.set(key, SerializableHandler.objectToString(obj));
			jedis.expireAt(key, time);
			return "OK".equalsIgnoreCase(result);
		} catch (Exception e) {
			logger.error("setObject failed. key={}", key, e);
			return false;
		}
	}

	public boolean lpush(String key, String obj) {
		try (Jedis jedis = pool.getResource()) {
			long result = jedis.lpush(key, obj);
			return result > 0;
		} catch (Exception e) {
			logger.error("lpush failed. key={}", key, e);
			return false;
		}
	}

	public boolean lpushArr(String setKey, String key, String[] obj) {
		try (Jedis jedis = pool.getResource()) {
			Pipeline p = jedis.pipelined();
			p.lpush(key, obj);
			p.sadd(setKey, key);
			p.sync();
			return true;
		} catch (Exception e) {
			logger.error("lpushArr failed. key={}", key, e);
			return false;
		}
	}

	/**
	 * set object
	 */
	public boolean setHash(String key, Map<String, String> map) {
		try (Jedis jedis = pool.getResource()) {
			long result = jedis.hset(key, map);
			return true;
		} catch (Exception e) {
			logger.error("setHash failed. key={}", key, e);
			return false;
		}
	}

	public boolean setHashAndSet(String setKey, String key, Map<String, String> map) {
		try (Jedis jedis = pool.getResource()) {
			Pipeline p = jedis.pipelined();
			p.hset(key, map);
			p.sadd(setKey, key);
			p.sync();
			return true;
		} catch (Exception e) {
			logger.error("setHashAndSet failed. key={}", key, e);
			return false;
		}
	}

	/**
	 * get object
	 */
	public Object getObject(String key) {
		try (Jedis jedis = pool.getResource()) {
			String value = jedis.get(key);
			return SerializableHandler.stringToObject(value);
		} catch (Exception e) {
			logger.error("getObject failed. key={}", key, e);
			return null;
		}
	}

	public Set<String> zrange(String key, long start, long end) {
		try (Jedis jedis = pool.getResource()) {
			return new LinkedHashSet<>(jedis.zrange(key, start, end));
		} catch (Exception e) {
			logger.error("zrange failed. key={}", key, e);
			return null;
		}
	}

	public Set<String> zrangeByScore(String key, long minScore, long maxScore, int limit) {
		String script = "return redis.call('ZRANGEBYSCORE', KEYS[1], ARGV[1], ARGV[2], 'LIMIT', 0, ARGV[3])";
		try (Jedis jedis = pool.getResource()) {
			Object result = evalCached(jedis, script, Arrays.asList(key),
					Arrays.asList(String.valueOf(minScore), String.valueOf(maxScore),
							String.valueOf(limit <= 0 ? 500 : limit)));
			Set<String> set = new LinkedHashSet<>();
			if (result instanceof List<?>) {
				for (Object member : (List<?>) result) {
					if (member != null) {
						set.add(String.valueOf(member));
					}
				}
			}
			return set;
		} catch (Exception e) {
			logger.error("zrangeByScore failed. key={}", key, e);
			return null;
		}
	}

	public Set<String> zrangeByIndex(String key, long start, long end) {
		try (Jedis jedis = pool.getResource()) {
			return new LinkedHashSet<>(jedis.zrange(key, start, end));
		} catch (Exception e) {
			logger.error("zrangeByIndex failed. key={}", key, e);
			return null;
		}
	}

	/** MGET that throws on a Redis error, so that a failure is not taken for missing keys */
	public List<String> mgetStrict(List<String> keys) {
		try (Jedis jedis = pool.getResource()) {
			return jedis.mget(keys.toArray(new String[0]));
		}
	}

	/** Runs the commands on one pipeline; throws on a connection failure, per-command errors stay in the responses */
	public void runPipeline(java.util.function.Consumer<Pipeline> commands) {
		try (Jedis jedis = pool.getResource()) {
			Pipeline p = jedis.pipelined();
			commands.accept(p);
			p.sync();
		}
	}

	public String getString(String key) {
		try (Jedis jedis = pool.getResource()) {
			return jedis.get(key);
		} catch (Exception e) {
			logger.error("getString failed. key={}", key, e);
			return null;
		}
	}

	public String rpop(String key) {
		try (Jedis jedis = pool.getResource()) {
			return jedis.rpop(key);
		} catch (Exception e) {
			logger.error("rpop failed. key={}", key, e);
			return null;
		}
	}

	/**
	 * Batch-pop up to {@code count} elements from the right (tail) of the list
	 * in a single Redis round-trip using LRANGE + LTRIM pipeline.
	 *
	 * Replaces N individual rpop() calls (N RTTs) with 2 pipelined commands
	 * (1 RTT), giving up to N× throughput improvement.
	 *
	 * Note: LRANGE + LTRIM is not atomic. This is safe when there is only one
	 * consumer thread per key (which is the case for priority sender queues).
	 *
	 * @param key   Redis list key
	 * @param count Maximum number of elements to pop
	 * @return List of popped values (oldest-first, right-to-left order), or empty
	 *         list
	 */
	public List<String> rpopBatch(String key, int count) {
		if (count <= 0) {
			return java.util.Collections.emptyList();
		}
		try (Jedis jedis = pool.getResource()) {
			// LRANGE key -count -1 → fetch last `count` elements (right side)
			// LTRIM key 0 -(count+1) → remove those elements atomically via pipeline
			Pipeline p = jedis.pipelined();
			Response<List<String>> rangeResp = p.lrange(key, -count, -1);
			p.ltrim(key, 0, -(count + 1));
			p.sync();
			List<String> result = rangeResp.get();
			if (result == null) {
				return java.util.Collections.emptyList();
			}
			// LRANGE returns left-to-right; reverse so index 0 = rightmost (oldest rpop
			// order)
			java.util.Collections.reverse(result);
			return result;
		} catch (Exception e) {
			logger.error("rpopBatch failed. key={}", key, e);
			return java.util.Collections.emptyList();
		}
	}

	public String brpop(String key) {
		try (Jedis jedis = pool.getResource()) {
			List<String> list = jedis.brpop(500, key);
			if (list != null && list.size() == 2) {
				return list.get(1);
			}
			return null;
		} catch (Exception e) {
			logger.error("brpop failed. key={}", key, e);
			return null;
		}
	}

	public boolean setHash(String key, String field, String value) {
		try (Jedis jedis = pool.getResource()) {
			if (value == null) {
				jedis.hset(key, field, "");
			} else {
				jedis.hset(key, field, value);
			}
			return true;
		} catch (Exception e) {
			logger.error("setHash failed. key={}", key, e);
			return false;
		}
	}

	public boolean sadd(String key, List<String> values) {
		try (Jedis jedis = pool.getResource()) {
			jedis.sadd(key, values.toArray(new String[values.size()]));
			return true;
		} catch (Exception e) {
			logger.error("sadd failed. key={}", key, e);
			return false;
		}
	}

	public boolean sadd(String key, String value) {
		try (Jedis jedis = pool.getResource()) {
			jedis.sadd(key, value);
			return true;
		} catch (Exception e) {
			logger.error("sadd failed. key={}, value={}", key, value, e);
			return false;
		}
	}

	public boolean srem(String key, String value) {
		try (Jedis jedis = pool.getResource()) {
			jedis.srem(key, value);
			return true;
		} catch (Exception e) {
			logger.error("srem failed. key={}, value={}", key, value, e);
			return false;
		}
	}

	public Set<String> getHashValue(String key) {
		try (Jedis jedis = pool.getResource()) {
			return jedis.hkeys(key);
		} catch (Exception e) {
			logger.error("getHashValue failed. key={}", key, e);
			return null;
		}
	}

	public List<String> getHashMap(String key, String[] s) throws Exception {
		try (Jedis jedis = pool.getResource()) {
			return jedis.hmget(key, s);
		} catch (Exception e) {
			logger.error("getHashMap failed. key={}", key, e);
			throw new Exception(e.toString());
		}
	}

	public Map<String, String> getHashAll(String key) {
		try (Jedis jedis = pool.getResource()) {
			return jedis.hgetAll(key);
		} catch (Exception e) {
			logger.error("getHashAll failed. key={}", key, e);
			return null;
		}
	}

	public Set<String> smembers(String key) {
		try (Jedis jedis = pool.getResource()) {
			return jedis.smembers(key);
		} catch (Exception e) {
			logger.error("smembers failed. key={}", key, e);
			return null;
		}
	}

	/**
	 * del object
	 */
	public boolean delObject(String key) {
		try (Jedis jedis = pool.getResource()) {
			jedis.del(key);
			return true;
		} catch (Exception e) {
			logger.error("delObject failed. key={}", key, e);
			return false;
		}
	}

	public boolean zrem(String key, String[] value) {
		try (Jedis jedis = pool.getResource()) {
			jedis.zrem(key, value);
			return true;
		} catch (Exception e) {
			logger.error("zrem failed. key={}", key, e);
			return false;
		}
	}

	public boolean hashINC(String key, String field) {
		try (Jedis jedis = pool.getResource()) {
			jedis.hincrBy(key, field, 1);
			return true;
		} catch (Exception e) {
			logger.error("hashINC failed. key={}", key, e);
			return false;
		}
	}

	public boolean delHash(String key, String field) {
		try (Jedis jedis = pool.getResource()) {
			jedis.hdel(key, field);
			return true;
		} catch (Exception e) {
			logger.error("delHash failed. key={}", key, e);
			return false;
		}
	}

	public boolean addStock(String key, long timemark, long num) {
		try (Jedis jedis = pool.getResource()) {
			String timemarkRedisKey = key + ":timemark";
			jedis.set(timemarkRedisKey, String.valueOf(timemark));
			jedis.incrBy(key, num);
			return true;
		} catch (Exception e) {
			logger.error("addStock failed. key={}", key, e);
			return false;
		}
	}

	/**
	 * 减库存
	 * 
	 * @param key
	 * @param num
	 * @return
	 */
	/** STOCK_ALL_LUA; null when Redis does not answer */
	public Long stockAll(List<String> keys, int num) {
		try (Jedis jedis = pool.getResource()) {
			return (Long) evalCached(jedis, STOCK_ALL_LUA, keys, java.util.Collections.singletonList(Integer.toString(num)));
		} catch (Exception e) {
			logger.error("stockAll failed. keys={}", keys, e);
			return null;
		}
	}

	public Long stock(String key, int num) {
		try (Jedis jedis = pool.getResource()) {
			// 脚本里的KEYS参数
			List<String> keys = new ArrayList<>();
			keys.add(key);
			// 脚本里的ARGV参数
			List<String> args = new ArrayList<>();
			args.add(Integer.toString(num));
			return (Long) evalCached(jedis, STOCK_LUA, keys, args);
		} catch (Exception e) {
			logger.error("stock failed. key={}", key, e);
			return null;
		}
	}

	public void setPool(JedisPool pool) {
		this.pool = pool;
	}

	public JedisPool getPool() {
		return pool;
	}

	// =========================================================================
	// V4.0 新增: Redis Streams (消息队列) 支持方法
	// 依赖 Redis 5.0+ 和 Jedis 3.0+ (适配 Jedis 5.2.0 API)
	// =========================================================================

	/**
	 * 追加消息到 Stream 队列 (XADD)
	 * 
	 * @param key    Stream 队列名称
	 * @param hash   消息内容 (Key-Value)
	 * @param maxLen 队列最大长度 (防止 OOM)，例如 5000000
	 * @return 生成的消息 ID
	 */
	public String xadd(String key, Map<String, String> hash, long maxLen) {
		return xadd(key, hash, maxLen, true);
	}

	public String xadd(String key, Map<String, String> hash, long maxLen, boolean approximateTrimming) {
		try (Jedis jedis = pool.getResource()) {
			XAddParams params = new XAddParams().id(StreamEntryID.NEW_ENTRY).maxLen(maxLen);
			if (approximateTrimming) {
				params.approximateTrimming();
			}
			return jedis.xadd(key, hash, params).toString();
		} catch (Exception e) {
			logger.error("xadd failed. key={}", key, e);
			return null;
		}
	}

	/**
	 * 【性能·阶段1】原子写：单段 Lua 内完成 XADD(取 id) + ZADD(doorbell)。
	 * 把原"XADD 一次 RTT + ZADD 一次 RTT + 失败回滚"合并为 1 次 RTT，且 XADD/ZADD 原子(强化 C-4：
	 * 不可能出现已写流未响铃的孤儿)。返回 stream id；任一失败整体不留痕、返回 null。
	 * 前置：streamKey 与 doorbellZset 须同节点(主备/单实例满足；Redis Cluster 需同 hash-tag)。
	 *
	 * @param fieldValues XADD 字段，顺序 field,value,field,value...
	 */
	public String xaddWithDoorbell(String streamKey, String doorbellZset, long doorbellScore,
			long maxLen, boolean approximateTrimming, java.util.List<String> fieldValues) {
		// KEYS[1]=streamKey KEYS[2]=doorbellZset
		// ARGV[1]=maxLen ARGV[2]=approx('~' 或 '') ARGV[3]=doorbellScore ARGV[4]=doorbellMember
		// ARGV[5..]=field,value,...
		String script =
			"local args = {KEYS[1], 'MAXLEN'} "
			+ "if ARGV[2] == '~' then args[#args+1] = '~' end "
			+ "args[#args+1] = ARGV[1] args[#args+1] = '*' "
			+ "for i=5,#ARGV do args[#args+1] = ARGV[i] end "
			+ "local id = redis.call('XADD', unpack(args)) "
			// NX: the doorbell keeps the time it was first rung, so a stream written often is not put behind the others
			// (docs/5000TPS多主测试慢的环节分析.md 7.2); a consumer re-rings with the current time when its turn is over.
			// The stream index (StreamQueueManager.STREAM_INDEX_KEY) only when the doorbell is new: a stream with a
			// doorbell is in it already (docs/减少每条消息Redis命令数设计.md 3.4)
			+ "if redis.call('ZADD', KEYS[2], 'NX', ARGV[3], ARGV[4]) == 1 then redis.call('SADD', 'idx:streams', KEYS[1]) end "
			+ "return id";
		try (Jedis jedis = pool.getResource()) {
			java.util.List<String> argv = new java.util.ArrayList<String>();
			argv.add(String.valueOf(maxLen));
			argv.add(approximateTrimming ? "~" : "");
			argv.add(String.valueOf(doorbellScore));
			argv.add(streamKey);
			if (fieldValues != null) {
				argv.addAll(fieldValues);
			}
			Object r = evalCached(jedis, script, Arrays.asList(streamKey, doorbellZset), argv);
			return r == null ? null : String.valueOf(r);
		} catch (Exception e) {
			logger.error("xaddWithDoorbell failed. key={}, zset={}", streamKey, doorbellZset, e);
			return null;
		}
	}

	/**
	 * 为 Stream 创建消费组 (XGROUP CREATE)
	 * 在启动消费者线程前调用，确保组存在
	 * 
	 * @param key       Stream 队列名称
	 * @param groupName 消费组名称
	 * @param mkStream  如果 Stream 不存在是否自动创建
	 * @return 是否创建成功
	 */
	public boolean xgroupCreate(String key, String groupName, boolean mkStream) {
		try (Jedis jedis = pool.getResource()) {
			jedis.xgroupCreate(key, groupName, new StreamEntryID("0-0"), mkStream);
			return true;
		} catch (Exception e) {
			// 忽略消费组已存在的异常：BUSYGROUP Consumer Group name already exists
			if (e.getMessage() != null && e.getMessage().contains("BUSYGROUP")) {
				return true;
			}
			logger.error("xgroupCreate failed. key={}, group={}", key, groupName, e);
			return false;
		}
	}

	/**
	 * 消费组阻塞读取 (XREADGROUP)
	 * 
	 * @param groupName    消费组名称
	 * @param consumerName 消费者实例名称 (区分不同的节点或线程)
	 * @param count        一次拉取的最大数量
	 * @param blockMillis  阻塞等待时间(毫秒)，0 表示一直阻塞
	 * @param streams      要监听的队列及 ID 映射 (通常传 StreamEntryID.UNRECEIVED_ENTRY 即 ">")
	 * @return 返回读取到的数据结构 List<Map.Entry<StreamKey, List<StreamEntry>>>
	 */
	public java.util.List<java.util.Map.Entry<String, java.util.List<StreamEntry>>> xreadGroup(
			String groupName, String consumerName, int count, int blockMillis,
			Map<String, StreamEntryID> streams) {
		try (Jedis jedis = pool.getResource()) {
			XReadGroupParams params = new XReadGroupParams().count(count);
			// Redis BLOCK 0 means wait forever. A non-positive value is used by stream consumers as a non-blocking poll.
			if (blockMillis > 0) {
				params.block(blockMillis);
			}
			java.util.List<java.util.Map.Entry<String, java.util.List<StreamEntry>>> result =
					jedis.xreadGroup(groupName, consumerName, params, streams);
			return result == null ? Collections.<java.util.Map.Entry<String, java.util.List<StreamEntry>>>emptyList() : result;
		} catch (Exception e) {
			logger.error("xreadGroup failed. group={}, consumer={}", groupName, consumerName, e);
			return null;
		}
	}

	public Long xdel(String key, StreamEntryID... ids) {
		try (Jedis jedis = pool.getResource()) {
			return jedis.xdel(key, ids);
		} catch (Exception e) {
			logger.error("xdel failed. key={}", key, e);
			return 0L;
		}
	}

	/**
	 * 确认消费 (XACK)
	 * 只有执行了 XACK，消息才会被从 Pending 队列中真正移除
	 * 
	 * @param key       Stream 队列名称
	 * @param groupName 消费组名称
	 * @param ids       成功处理的消息 ID 数组
	 * @return 确认成功的条数
	 */
	public Long xack(String key, String groupName, StreamEntryID... ids) {
		try (Jedis jedis = pool.getResource()) {
			return jedis.xack(key, groupName, ids);
		} catch (Exception e) {
			logger.error("xack failed. key={}, group={}", key, groupName, e);
			return 0L;
		}
	}

	/**
	 * 原子确认并删除 (XACK + XDEL)
	 * 通过单条 Lua 脚本保证 XACK 成功后立即 XDEL，避免两次往返之间崩溃导致
	 * "已确认但消息体残留" 的 Stream 泄漏，或与 auto-claim 竞争造成的重复处理。
	 * 仅适用于单 (活) 消费组的 Stream；本系统所有 Stream 均满足该前提。
	 *
	 * @return XACK 确认成功的条数 (>0 表示本次确认成功并已删除消息体)；异常时返回 0
	 */
	public Long xackAndDel(String key, String groupName, StreamEntryID id) {
		String script = "local acked = redis.call('XACK', KEYS[1], ARGV[1], ARGV[2]); "
				+ "if acked >= 1 then redis.call('XDEL', KEYS[1], ARGV[2]); end; "
				+ "return acked";
		try (Jedis jedis = pool.getResource()) {
			Object result = evalCached(jedis, script, Arrays.asList(key),
					Arrays.asList(groupName, id.toString()));
			return result instanceof Long ? (Long) result : 0L;
		} catch (Exception e) {
			logger.error("xackAndDel failed. key={}, group={}", key, groupName, e);
			return 0L;
		}
	}

	/**
	 * 自动认领超时未确认的消息 (XAUTOCLAIM)
	 * 
	 * @param key         Stream 队列名称
	 * @param group       消费组
	 * @param consumer    执行认领的消费者名称
	 * @param minIdleMs   消息闲置时间阈值
	 * @param start       起始 ID (第一次通常传 "0-0")
	 * @param count       认领的最大条数
	 */
	public java.util.Map.Entry<StreamEntryID, java.util.List<StreamEntry>> xautoclaim(
			String key, String group, String consumer, long minIdleMs,
			StreamEntryID start, int count) {
		try (Jedis jedis = pool.getResource()) {
			XAutoClaimParams params = new XAutoClaimParams().count(count);
			return jedis.xautoclaim(key, group, consumer, minIdleMs, start, params);
		} catch (Exception e) {
			logger.error("xautoclaim failed. key={}, group={}", key, group, e);
			return null;
		}
	}

	/**
	 * 获取 Pending 列表摘要 (XPENDING)
	 */
	public List<StreamPendingSummary> xpending(String key, String group) {
		try (Jedis jedis = pool.getResource()) {
			StreamPendingSummary summary = jedis.xpending(key, group);
			List<StreamPendingSummary> list = new ArrayList<>();
			if (summary != null) list.add(summary);
			return list;
		} catch (Exception e) {
			logger.error("xpending failed. key={}, group={}", key, group, e);
			return null;
		}
	}

	/**
	 * 转移超时的 pending 消息所有权 (XCLAIM)
	 */
	public java.util.List<StreamEntry> transferOwnership(String key, String group, String consumer, long minIdleMs, StreamEntryID... ids) {
		try (Jedis jedis = pool.getResource()) {
			XClaimParams params = new XClaimParams().idle(minIdleMs);
			return jedis.xclaim(key, group, consumer, minIdleMs, params, ids);
		} catch (Exception e) {
			logger.error("transferOwnership failed. key={}, group={}", key, group, e);
			return null;
		}
	}

	// =========================================================================
	// V5.0 新增: Doorbell 模式支持方法 (ZSet 门铃 + Stream 长度查询)
	// =========================================================================

	/**
	 * 从 Sorted Set 弹出 Score 最小的元素 (ZPOPMIN)
	 * 用于 Doorbell 模式：Dispatcher 从门铃 ZSet 弹出最早有数据的 Stream Key
	 *
	 * @param key ZSet 门铃键名
	 * @return 弹出的元素及其 Score，若 ZSet 为空则返回 null
	 */
	public java.util.List<redis.clients.jedis.resps.Tuple> zpopmin(String key) {
		try (Jedis jedis = pool.getResource()) {
			return jedis.zpopmin(key, 1);
		} catch (Exception e) {
			logger.error("zpopmin failed. key={}", key, e);
			return null;
		}
	}

	/**
	 * 向 Sorted Set 添加元素 (ZADD)
	 * 用于 Doorbell 模式：
	 * - 生产者写完消息后注册活跃 Stream
	 * - Dispatcher 将非本节点的条目放回
	 *
	 * @param key    ZSet 键名
	 * @param score  分数 (通常为时间戳)
	 * @param member 成员 (Stream Key 名)
	 * @return 新增的元素个数
	 */
	public Long zadd(String key, double score, String member) {
		try (Jedis jedis = pool.getResource()) {
			return jedis.zadd(key, score, member);
		} catch (Exception e) {
			logger.error("zadd failed. key={}, member={}", key, member, e);
			return 0L;
		}
	}

	/**
	 * 与 {@link #zadd} 相同，但异常时返回 {@code null}（而非 0）。
	 * 用于需要区分"失败"与"成员已存在(真实 ZADD 返回 0)"的场景，例如 doorbell：
	 * 0=已有人响铃(成功)，null=写入失败(需回滚/重试)。
	 */
	public Long zaddOrNull(String key, double score, String member) {
		try (Jedis jedis = pool.getResource()) {
			return jedis.zadd(key, score, member);
		} catch (Exception e) {
			logger.error("zaddOrNull failed. key={}, member={}", key, member, e);
			return null;
		}
	}

	public String claimDueZSetMember(String fromKey, String toKey, double dueScore, double processingScore) {
		String script =
				"local members = redis.call('ZRANGEBYSCORE', KEYS[1], '-inf', ARGV[1], 'LIMIT', 0, 1) "
				+ "if members == nil or #members == 0 then return nil end "
				+ "if redis.call('ZREM', KEYS[1], members[1]) == 1 then "
				+ "  redis.call('ZADD', KEYS[2], ARGV[2], members[1]) "
				+ "  return members[1] "
				+ "end "
				+ "return nil";
		try (Jedis jedis = pool.getResource()) {
			Object result = evalCached(jedis, script, Arrays.asList(fromKey, toKey),
					Arrays.asList(String.valueOf(dueScore), String.valueOf(processingScore)));
			return result == null ? null : String.valueOf(result);
		} catch (Exception e) {
			logger.error("claimDueZSetMember failed. fromKey={}, toKey={}", fromKey, toKey, e);
			return null;
		}
	}

	public boolean streamEntryExists(String key, String id) {
		if (key == null || id == null || id.trim().length() == 0) {
			return false;
		}
		try (Jedis jedis = pool.getResource()) {
			List<StreamEntry> entries = jedis.xrange(key, id, id, 1);
			return entries != null && !entries.isEmpty();
		} catch (Exception e) {
			logger.warn("streamEntryExists failed. key={}, id={}", key, id, e);
			return false;
		}
	}

	/**
	 * Run a Lua script. Unlike most methods here a Redis error is thrown, so a caller
	 * that must not ack on failure can tell "failed" from "returned nil".
	 */
	/** sha1 of each script text sent so far (at most SCRIPT_SHA_MAX texts) */
	private static final java.util.concurrent.ConcurrentHashMap<String, String> SCRIPT_SHA = new java.util.concurrent.ConcurrentHashMap<String, String>();
	private static final int SCRIPT_SHA_MAX = 1000;

	/**
	 * EVALSHA with the sha1 of the script, EVAL on NOSCRIPT (which also puts the script in the cache of this Redis
	 * again, e.g. after a restart or a failover). The script text is sent and hashed once per Redis instead of on
	 * every call; the result is the same as EVAL's (docs/Redis CPU瓶颈分析.md 5, item 1).
	 */
	static Object evalCached(Jedis jedis, String script, List<String> keys, List<String> args) {
		String sha = SCRIPT_SHA.get(script);
		if (sha == null) {
			if (SCRIPT_SHA.size() >= SCRIPT_SHA_MAX) {
				return jedis.eval(script, keys, args);
			}
			sha = sha1Hex(script);
			SCRIPT_SHA.put(script, sha);
		}
		try {
			return jedis.evalsha(sha, keys, args);
		} catch (redis.clients.jedis.exceptions.JedisDataException e) {
			if (e.getMessage() == null || !e.getMessage().startsWith("NOSCRIPT")) {
				throw e;
			}
			return jedis.eval(script, keys, args);
		}
	}

	static String sha1Hex(String script) {
		try {
			byte[] d = java.security.MessageDigest.getInstance("SHA-1").digest(script.getBytes(java.nio.charset.StandardCharsets.UTF_8));
			StringBuilder b = new StringBuilder(40);
			for (byte x : d) {
				b.append(Character.forDigit((x >> 4) & 0xf, 16)).append(Character.forDigit(x & 0xf, 16));
			}
			return b.toString();
		} catch (java.security.NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	public Object evalScript(String script, List<String> keys, List<String> args) {
		try (Jedis jedis = pool.getResource()) {
			return evalCached(jedis, script, keys, args);
		}
	}

	/** Pending entries of a group idle for at least minIdleMs, with their delivery counts. */
	public List<StreamPendingEntry> xpendingIdle(String key, String group, long minIdleMs, int count) {
		try (Jedis jedis = pool.getResource()) {
			return jedis.xpending(key, group, XPendingParams.xPendingParams("-", "+", count).idle(minIdleMs));
		} catch (Exception e) {
			logger.warn("xpendingIdle failed. key={}, group={}", key, group, e);
			return new ArrayList<StreamPendingEntry>();
		}
	}

	/** XCLAIM the given ids (only those still idle for minIdleMs) for consumer. */
	public List<StreamEntry> xclaimIds(String key, String group, String consumer, long minIdleMs,
			List<StreamEntryID> ids) {
		try (Jedis jedis = pool.getResource()) {
			return jedis.xclaim(key, group, consumer, minIdleMs, XClaimParams.xClaimParams(),
					ids.toArray(new StreamEntryID[ids.size()]));
		} catch (Exception e) {
			logger.warn("xclaimIds failed. key={}, group={}", key, group, e);
			return new ArrayList<StreamEntry>();
		}
	}

	/**
	 * XCLAIM ... JUSTID: take the ids for consumer and reset their idle time without counting a
	 * delivery. Returns the ids still pending (acked or deleted ones are left out).
	 */
	public List<String> xclaimJustIds(String key, String group, String consumer, List<String> ids) {
		List<String> out = new ArrayList<String>();
		if (ids == null || ids.isEmpty()) {
			return out;
		}
		StreamEntryID[] arr = new StreamEntryID[ids.size()];
		for (int i = 0; i < arr.length; i++) {
			arr[i] = new StreamEntryID(ids.get(i));
		}
		try (Jedis jedis = pool.getResource()) {
			for (StreamEntryID id : jedis.xclaimJustId(key, group, consumer, 0L, XClaimParams.xClaimParams(), arr)) {
				if (id != null) {
					out.add(id.toString());
				}
			}
		}
		return out;
	}

	/** All keys matching pattern, by SCAN (non blocking, unlike KEYS). */
	public Set<String> scanAll(String pattern) {
		Set<String> keys = new LinkedHashSet<String>();
		String cursor = ScanParams.SCAN_POINTER_START;
		do {
			ScanResult<String> r = scanKeys(cursor, pattern, 1000);
			if (r == null) {
				break;
			}
			keys.addAll(r.getResult());
			cursor = r.getCursor();
		} while (!ScanParams.SCAN_POINTER_START.equals(cursor));
		return keys;
	}

	/**
	 * Smallest idle time (ms since the last read attempt) among the consumers of a group,
	 * -1 when the group has no consumer or does not exist.
	 */
	public long minConsumerIdleMs(String key, String group) {
		try (Jedis jedis = pool.getResource()) {
			long min = -1;
			for (redis.clients.jedis.resps.StreamConsumerInfo c : jedis.xinfoConsumers2(key, group)) {
				long idle = c.getIdle();
				if (min < 0 || idle < min) {
					min = idle;
				}
			}
			return min;
		} catch (Exception e) {
			if (isNoGroup(e)) {
				logger.debug("minConsumerIdleMs: no group yet. key={}, group={}", key, group);
			} else {
				logger.warn("minConsumerIdleMs failed. key={}, group={}", key, group, e);
			}
			return -1;
		}
	}

	public boolean streamPendingEntryExists(String key, String group, String id) {
		if (key == null || group == null || id == null || id.trim().length() == 0) {
			return false;
		}
		try (Jedis jedis = pool.getResource()) {
			List<StreamPendingEntry> entries = jedis.xpending(key, group,
					XPendingParams.xPendingParams(id, id, 1));
			return entries != null && !entries.isEmpty();
		} catch (Exception e) {
			if (isNoGroup(e)) {
				logger.debug("streamPendingEntryExists: no group yet. key={}, group={}, id={}", key, group, id);
			} else {
				logger.warn("streamPendingEntryExists failed. key={}, group={}, id={}", key, group, id, e);
			}
			return false;
		}
	}

	/** NOGROUP: the consumer group (or the stream) does not exist yet, e.g. nobody read the stream so far. */
	private static boolean isNoGroup(Exception e) {
		String m = e.getMessage();
		return m != null && (m.startsWith("NOGROUP") || m.contains("no such key"));
	}

	public java.util.Set<String> zrangeDoorbell(String key, long start, long end) {
		try (Jedis jedis = pool.getResource()) {
			return new java.util.LinkedHashSet<String>(jedis.zrange(key, start, end));
		} catch (Exception e) {
			logger.error("zrangeDoorbell failed. key={}", key, e);
			return null;
		}
	}

	public Long zremDoorbell(String key, String member) {
		try (Jedis jedis = pool.getResource()) {
			return jedis.zrem(key, member);
		} catch (Exception e) {
			logger.error("zremDoorbell failed. key={}, member={}", key, member, e);
			return 0L;
		}
	}

	public Double zscoreDoorbell(String key, String member) {
		try (Jedis jedis = pool.getResource()) {
			return jedis.zscore(key, member);
		} catch (Exception e) {
			logger.error("zscoreDoorbell failed. key={}, member={}", key, member, e);
			return null;
		}
	}

	/**
	 * 获取 Stream 队列长度 (XLEN)
	 * 用于 Worker 退出后检查是否还有剩余数据需要重新按门铃
	 *
	 * @param key Stream 队列名称
	 * @return Stream 中的消息数量
	 */
	public long xlen(String key) {
		try (Jedis jedis = pool.getResource()) {
			return jedis.xlen(key);
		} catch (Exception e) {
			logger.error("xlen failed. key={}", key, e);
			return 0L;
		}
	}

	public void subscribe(redis.clients.jedis.JedisPubSub pubSub, String... channels) {
		try (Jedis jedis = pool.getResource()) {
			jedis.subscribe(pubSub, channels);
		} catch (Exception e) {
			logger.error("subscribe failed. channels={}", (Object) channels, e);
		}
	}

	public Long publish(String channel, String message) {
		try (Jedis jedis = pool.getResource()) {
			return jedis.publish(channel, message);
		} catch (Exception e) {
			logger.error("publish failed. channel={}, message={}", channel, message, e);
			return 0L;
		}
	}

	// L-4: 移除死测试 main()(含硬编码 IP 192.168.23.191:6378)。

}
