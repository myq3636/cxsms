package it;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import com.king.gmms.ha.ModuleOwner;
import com.king.gmms.ha.ModuleStatusReporter;
import com.king.gmms.GmmsUtility;

/**
 * One process per module in the cluster (docs/共享conf按机器启动模块设计.md 4, ModuleOwner): the claim
 * system:module:owner:{module} on the state Redis, renewed; a second process of the module exits; a dead process of
 * this machine is taken over; another machine's claim is free only when it expires.
 */
public class ModuleOwnerIT extends ItSupport {
	static final String KEY = "system:module:owner:";

	/** a second JVM claiming module: [exit code, its output] */
	static String[] probe(String module, String... sysProps) throws Exception {
		List<String> cmd = new ArrayList<String>();
		cmd.add(System.getProperty("java.home") + File.separator + "bin" + File.separator + "java");
		cmd.add("-cp");
		cmd.add(System.getProperty("java.class.path"));
		cmd.add("-Da2p_home=" + home);
		cmd.add("-Dit.keepRedis=true");
		cmd.add("-Dlog4j.configurationFile=" + System.getProperty("log4j.configurationFile"));
		for (String p : sysProps) cmd.add(p);
		cmd.add("it.ModuleOwnerProbe");
		cmd.add(module);
		Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
		boolean done = p.waitFor(60, TimeUnit.SECONDS);
		String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
		if (!done) p.destroyForcibly();
		return new String[] { done ? String.valueOf(p.exitValue()) : "timeout", out };
	}

	static String last(String out, String start) {
		String r = "";
		for (String l : out.split("\n")) if (l.contains(start)) r = l.trim();
		return r;
	}

	public static void main(String[] args) throws Exception {
		home = System.getProperty("a2p_home");
		try {
			boot();
			props.setProperty("ModuleOwnerTTLSeconds", "15");
			ModuleOwner.claim("OwnTest1");
			String mine = jedis.get(KEY + "OwnTest1");
			long ttl = jedis.ttl(KEY + "OwnTest1");
			check(mine != null && mine.endsWith(":" + ProcessHandle.current().pid()) && ttl > 0 && ttl <= 15,
					"MO-01 claimed: " + mine + ", TTL " + ttl + " (ModuleOwnerTTLSeconds=15)");
			ModuleOwner.claim("OwnTest1");
			check(mine.equals(jedis.get(KEY + "OwnTest1")), "MO-02 the same process claims again: unchanged");
			Thread.sleep(8000);
			ttl = jedis.ttl(KEY + "OwnTest1");
			check(ttl > 8, "MO-03 renewed every TTL/3 (5s): TTL after 8s is " + ttl);

			String[] r = probe("OwnTest1");
			check("1".equals(r[0]) && r[1].contains("it is already running in " + mine) && mine.equals(jedis.get(KEY + "OwnTest1")),
					"MO-04 a second process of the module (this machine, alive): exits 1, the claim kept: " + last(r[1], "MODULE-OWNER"));

			jedis.set(KEY + "OwnTest2", "gw-b/172.19.4.39:4242");
			jedis.expire(KEY + "OwnTest2", 60);
			r = probe("OwnTest2");
			check("1".equals(r[0]) && r[1].contains("gw-b/172.19.4.39:4242") && "gw-b/172.19.4.39:4242".equals(jedis.get(KEY + "OwnTest2")),
					"MO-05 another machine holds it: exits 1: " + last(r[1], "MODULE-OWNER"));

			String dead = mine.substring(0, mine.lastIndexOf(':')) + ":999999";
			jedis.set(KEY + "OwnTest3", dead);
			r = probe("OwnTest3");
			check("0".equals(r[0]) && logLine("OwnTest3", "taken over") != null && !dead.equals(jedis.get(KEY + "OwnTest3")),
					"MO-06 a gone process of this machine (pid 999999, kill -9): taken over at once: " + last(r[1], "CLAIMED"));

			r = probe("OwnTest2", "-Dit.props=ModuleOwnerCheckEnable=false");
			check("0".equals(r[0]) && "gw-b/172.19.4.39:4242".equals(jedis.get(KEY + "OwnTest2")),
					"MO-07 ModuleOwnerCheckEnable=false: started, not checked");

			jedis.del(KEY + "OwnTest4");
			r = probe("OwnTest4");
			check("0".equals(r[0]) && r[1].contains("CLAIMED "), "MO-08 a free module: claimed by the second process: " + last(r[1], "CLAIMED"));

			ModuleStatusReporter.start(GmmsUtility.getInstance(), "core", "OwnTest5", "0");
			check(mine.equals(jedis.get(KEY + "OwnTest5")), "MO-09 ModuleStatusReporter.start claims the module: " + jedis.get(KEY + "OwnTest5"));

			java.lang.reflect.Method rel = ModuleOwner.class.getDeclaredMethod("release", String.class);
			rel.setAccessible(true);
			rel.invoke(null, "OwnTest1");
			check(jedis.get(KEY + "OwnTest1") == null, "MO-10 released at a graceful stop: the key removed");
			// a claim taken by another process meanwhile (not renewed here: put straight into the claims, released at once)
			java.lang.reflect.Field cf = ModuleOwner.class.getDeclaredField("claimed");
			cf.setAccessible(true);
			@SuppressWarnings("unchecked")
			java.util.Map<String, Boolean> claimed = (java.util.Map<String, Boolean>) cf.get(null);
			jedis.set(KEY + "OwnTest6", "gw-b/172.19.4.39:4242");
			claimed.put("OwnTest6", Boolean.TRUE);
			rel.invoke(null, "OwnTest6");
			check("gw-b/172.19.4.39:4242".equals(jedis.get(KEY + "OwnTest6")), "MO-11 release does not remove another process's claim");
		} catch (Throwable t) {
			t.printStackTrace(System.out);
			failures++;
		}
		exit();
	}
}
