package com.king.gmms.ha;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Arrays;
import java.util.Collections;
import java.util.Enumeration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import com.king.framework.SystemLogger;
import com.king.gmms.GmmsUtility;
import com.king.redis.RedisClient;

/**
 * One process per module in the cluster (docs/共享conf按机器启动模块设计.md 4): a module claims
 * system:module:owner:{module} = "{host}/{ip}:{pid}" in the state Redis when it starts and renews it; a module whose
 * name another live process holds exits at once. The claim of a process of this machine that is gone (kill -9) is
 * taken over at once; one of another machine is free when it expires (ModuleOwnerTTLSeconds, default 60) after that
 * process stopped renewing it. Redis not answering at the start: started, unchecked (WARN).
 */
public final class ModuleOwner {
	private static final SystemLogger log = SystemLogger.getSystemLogger(ModuleOwner.class);
	static final String PREFIX = "system:module:owner:";

	/** free, mine, or (ARGV[3]) the dead one of this machine: set it to me; else the holder */
	private static final String CLAIM_LUA =
			"local v = redis.call('GET', KEYS[1]) "
			+ "if (not v) or v == ARGV[1] or (ARGV[3] ~= '' and v == ARGV[3]) then "
			+ "redis.call('SET', KEYS[1], ARGV[1], 'EX', ARGV[2]) return 'OK' end "
			+ "return v";
	/** mine: extended; gone (Redis restarted, expired): taken again; another's: the holder */
	private static final String RENEW_LUA =
			"local v = redis.call('GET', KEYS[1]) "
			+ "if v == ARGV[1] then redis.call('EXPIRE', KEYS[1], ARGV[2]) return 'OK' end "
			+ "if not v then redis.call('SET', KEYS[1], ARGV[1], 'EX', ARGV[2]) return 'OK' end "
			+ "return v";
	private static final String RELEASE_LUA =
			"if redis.call('GET', KEYS[1]) == ARGV[1] then return redis.call('DEL', KEYS[1]) end return 0";

	private static final Map<String, Boolean> claimed = new ConcurrentHashMap<String, Boolean>();
	private static volatile ScheduledExecutorService renewer;
	private static final String ME = identity();

	private ModuleOwner() {
	}

	static boolean enabled() {
		return !"false".equalsIgnoreCase(GmmsUtility.getInstance().getCommonProperty("ModuleOwnerCheckEnable", "true").trim());
	}

	static int ttlSeconds() {
		try {
			return Math.max(15, Integer.parseInt(GmmsUtility.getInstance().getCommonProperty("ModuleOwnerTTLSeconds", "60").trim()));
		} catch (Exception e) {
			return 60;
		}
	}

	/** this process: host name / its first private IPv4 (not of a docker bridge) : pid */
	static String identity() {
		String host = "unknown", ip = "unknown";
		try {
			host = InetAddress.getLocalHost().getHostName();
		} catch (Exception e) {
			// no name
		}
		try {
			for (Enumeration<NetworkInterface> e = NetworkInterface.getNetworkInterfaces(); e.hasMoreElements();) {
				NetworkInterface n = e.nextElement();
				// the machine's own address, not one of docker's bridges
				if (n.getName().matches("(docker|br-|veth|virbr).*")) {
					continue;
				}
				for (InetAddress a : Collections.list(n.getInetAddresses())) {
					if (a instanceof Inet4Address && !a.isLoopbackAddress() && a.isSiteLocalAddress()) {
						ip = a.getHostAddress();
						break;
					}
				}
				if (!"unknown".equals(ip)) break;
			}
		} catch (Exception e) {
			// no address
		}
		return host + "/" + ip + ":" + ProcessHandle.current().pid();
	}

	/** a claim of this machine ("{host}/{ip}:{pid}") whose process is gone */
	static boolean deadOfThisMachine(String holder) {
		int colon = holder == null ? -1 : holder.lastIndexOf(':');
		if (colon < 0 || !holder.substring(0, colon).equals(ME.substring(0, ME.lastIndexOf(':')))) {
			return false;
		}
		try {
			long pid = Long.parseLong(holder.substring(colon + 1));
			return !ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false);
		} catch (NumberFormatException e) {
			return false;
		}
	}

	private static Object eval(String lua, String module, String... args) {
		return RedisClient.getInstance().getStateRedis().evalScript(lua, Collections.singletonList(PREFIX + module), Arrays.asList(args));
	}

	/** claims module for this process; this process exits at once when another live process holds it */
	public static void claim(String module) {
		if (module == null || !enabled() || claimed.containsKey(module)) {
			return;
		}
		int ttl = ttlSeconds();
		Object r;
		try {
			r = eval(CLAIM_LUA, module, ME, String.valueOf(ttl), "");
			if (!"OK".equals(String.valueOf(r)) && deadOfThisMachine(String.valueOf(r))) {
				log.warn("[MODULE-OWNER] {}: the claim of {} (a process of this machine that is gone) taken over", module, r);
				r = eval(CLAIM_LUA, module, ME, String.valueOf(ttl), String.valueOf(r));
			}
		} catch (Exception e) {
			log.warn("[MODULE-OWNER] {}: not checked whether another process runs it, the state Redis did not answer: {}", module, e.toString());
			return;
		}
		if (!"OK".equals(String.valueOf(r))) {
			exit(module, String.valueOf(r), "it is already running in");
			return;
		}
		claimed.put(module, Boolean.TRUE);
		log.info("[MODULE-OWNER] {} claimed by {} (renewed every {}s, free {}s after this process stops renewing)", module, ME, ttl / 3, ttl);
		startRenewer(ttl);
		com.king.framework.GracefulStop.register("module owner " + module, new Runnable() {
			public void run() {
				release(module);
			}
		});
	}

	private static synchronized void startRenewer(final int ttl) {
		if (renewer != null) {
			return;
		}
		renewer = Executors.newSingleThreadScheduledExecutor(r -> {
			Thread t = new Thread(r, "module-owner");
			t.setDaemon(true);
			return t;
		});
		renewer.scheduleWithFixedDelay(() -> {
			for (String module : claimed.keySet()) {
				try {
					Object r = eval(RENEW_LUA, module, ME, String.valueOf(ttl));
					if (!"OK".equals(String.valueOf(r))) {
						exit(module, String.valueOf(r), "another process took it over (this one did not renew in time):");
					}
				} catch (Exception e) {
					log.warn("[MODULE-OWNER] {}: not renewed, the state Redis did not answer: {}", module, e.toString());
				}
			}
		}, ttl / 3, ttl / 3, TimeUnit.SECONDS);
	}

	static void release(String module) {
		if (claimed.remove(module) == null) {
			return;
		}
		try {
			eval(RELEASE_LUA, module, ME);
		} catch (Exception e) {
			log.warn("[MODULE-OWNER] {}: not released, it is free when it expires: {}", module, e.toString());
		}
	}

	/** halt, not exit: the shutdown hooks would remove the status keys the other process of this module uses */
	private static void exit(String module, String holder, String why) {
		String text = "[MODULE-OWNER] " + module + ": " + why + " " + holder + " (" + PREFIX + module + "); this process (" + ME
				+ ") exits. Stop that one first, or after it stopped wait for the claim to expire (ModuleOwnerTTLSeconds)";
		log.error(text);
		System.err.println(text);
		Runtime.getRuntime().halt(1);
	}
}
