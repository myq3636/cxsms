package it;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/**
 * The CDR replay simulators of stage 3 (tools/cdr-replay, docs/CDR回放第三阶段说明.md) against the real chain: Server,
 * Core and Client each their own process (as PathChainIT), the replay program plays the customer and both channels.
 * Replay data of four MTs: a reroute (VA refuses with 2500, the backup VB delivers), an undelivered one, a long
 * message the Core splits again, a UCS2 one. The channels must answer each attempt as the data says and the customer
 * must get the DRs the data has; the Core's CDRs must show the same channels.
 */
public class ReplayChainIT extends ItSupport {
	static final int VPORT = 17820, SPORT = 17821;
	static final String S = "MultiSmppServer1", C = "CoreEngine1", K = "MultiSmppClient1";

	static String part(String w, int n) {
		StringBuilder b = new StringBuilder();
		while (b.length() < n) b.append(w).append(' ');
		return b.substring(0, n);
	}

	@SuppressWarnings("unchecked")
	public static void main(String[] a) throws Exception {
		home = System.getProperty("a2p_home");
		Path cm = Paths.get(home + "conf/cm.cfg");
		String vendor = "A2PPlayerType: operator\nProtocol: SMPP\nConnectionType: MC\nIsInit: true\nReconnectInterval: 1\nEnquireLink: false\nBufferTimeout: 30\nWindowSize: 100\n"
				+ "SMSOptionSubmitRetryCode: 2500\nChlIsSupportDeliveryReport: true\n"
				// split long MTs into UDH segments (as the routing test channels RTV1...)
				+ "MsgSplitLen: 140\nSMSOptionAsciiMsgSplitLen: 160\nSupportMsgSplit: yes\nSmsOptionIsSupportUDH: yes\nChlUdhConcatenated: yes\nChlMsgSplit: yes\n";
		Files.write(cm, (new String(Files.readAllBytes(cm), "UTF-8")
				+ "\n[RCUST]\nCCBSSID: 8891\nA2PPlayerType: operator\nProtocol: SMPP\nConnectionType: MC\nWindowSize: 50\n"
				+ "IncomingConnection: (ConnName=RCUST_c1,userName=rc8891,password=replay,URL=127.0.0.1,SessionNumber=4,MinReceiverNumber=1,MaxReceiverNumber=5,BindMode=TRX,Version=V34)\n"
				+ "\n[RVA]\nCCBSSID: 81\n" + vendor
				+ "OutgoingConnection: (ConnName=RVA_c1,userName=rva,password=replay,URL=127.0.0.1,Port=" + VPORT + ",SessionNumber=1,BindMode=TRX,Version=V34,IsInit=true)\n"
				+ "\n[RVB]\nCCBSSID: 82\n" + vendor
				+ "OutgoingConnection: (ConnName=RVB_c1,userName=rvb,password=replay,URL=127.0.0.1,Port=" + VPORT + ",SessionNumber=1,BindMode=TRX,Version=V34,IsInit=true)\n").getBytes("UTF-8"));
		Files.write(Paths.get(home + "conf/routing/RCUST_routingInfo.cfg"),
				"CCBSSID: 8891\nA2PMainRouting: (Priority=30,PhonePrefix=86,Relay=RVA)\nA2PBackupRouting: (Priority=30,PhonePrefix=86,Relay=RVB)\n".getBytes("UTF-8"));

		// the replay data and the accounts, as stage 2 writes them
		Path w = Files.createTempDirectory("replaychain");
		String p1 = part("alpha", 120), p2 = part("bravo", 120);
		String data = String.join("\n",
				"{\"kind\":\"header\",\"version\":1,\"messages\":4,\"from\":\"2026-12-11 10:00:00\",\"to\":\"2026-12-11 11:00:00\",\"content\":\"mask\"}",
				"{\"kind\":\"mt\",\"id\":\"r1\",\"t\":0,\"cust\":8891,\"via\":\"MultiSmppServer\",\"from\":\"Brand\",\"fromTon\":\"5\",\"to\":\"8613811110001\",\"ctype\":\"ASCII\",\"text\":\"reroute me please\",\"dr\":true,"
						+ "\"attempts\":[{\"ssid\":81,\"status\":2500,\"seq\":1},{\"ssid\":82,\"status\":0,\"seq\":1,\"vendorDr\":{\"status\":10000,\"afterMs\":300}}],\"inDr\":[{\"status\":10000,\"afterMs\":900}]}",
				"{\"kind\":\"mt\",\"id\":\"r2\",\"t\":200,\"cust\":8891,\"via\":\"MultiSmppServer\",\"from\":\"Brand\",\"fromTon\":\"5\",\"to\":\"8613811110002\",\"ctype\":\"ASCII\",\"text\":\"will not arrive\",\"dr\":true,"
						+ "\"attempts\":[{\"ssid\":81,\"status\":0,\"seq\":1,\"vendorDr\":{\"status\":10400,\"afterMs\":300}}],\"inDr\":[{\"status\":10400,\"afterMs\":600}]}",
				"{\"kind\":\"mt\",\"id\":\"r3\",\"t\":400,\"cust\":8891,\"via\":\"MultiSmppServer\",\"from\":\"Brand\",\"fromTon\":\"5\",\"to\":\"8613811110003\",\"ctype\":\"ASCII\",\"text\":\"" + p1 + p2 + "\",\"dr\":true,\"sarTotal\":2,"
						+ "\"parts\":[{\"seq\":1,\"total\":2,\"text\":\"" + p1 + "\"},{\"seq\":2,\"total\":2,\"text\":\"" + p2 + "\"}],"
						+ "\"attempts\":[{\"ssid\":81,\"status\":0,\"seq\":1,\"vendorDr\":{\"status\":10000,\"afterMs\":300}},{\"ssid\":81,\"status\":0,\"seq\":2,\"vendorDr\":{\"status\":10000,\"afterMs\":300}}],"
						+ "\"inDr\":[{\"status\":10000,\"afterMs\":900}]}",
				"{\"kind\":\"mt\",\"id\":\"r4\",\"t\":600,\"cust\":8891,\"via\":\"MultiSmppServer\",\"from\":\"Brand\",\"fromTon\":\"5\",\"to\":\"8613811110004\",\"ctype\":\"UnicodeBigUnmarked\",\"text\":\"回放测试短信\",\"dr\":true,"
						+ "\"attempts\":[{\"ssid\":81,\"status\":0,\"seq\":1,\"vendorDr\":{\"status\":10000,\"afterMs\":300}}],\"inDr\":[{\"status\":10000,\"afterMs\":900}]}") + "\n";
		Files.write(w.resolve("replay.jsonl"), data.getBytes(StandardCharsets.UTF_8));
		Files.write(w.resolve("accounts.json"), ("{\"vendors\":[{\"block\":\"RVA\",\"systemId\":\"rva\",\"ssid\":\"81\"},{\"block\":\"RVB\",\"systemId\":\"rvb\",\"ssid\":\"82\"}],"
				+ "\"customers\":[{\"block\":\"RCUST\",\"systemId\":\"rc8891\",\"ssid\":\"8891\"}]}").getBytes(StandardCharsets.UTF_8));

		// the replay tool, from its source
		Path root = Paths.get(System.getProperty("known.defects")).toAbsolutePath().getParent().getParent();
		Path cls = Files.createDirectories(w.resolve("classes"));
		List<String> args = new ArrayList<>(Arrays.asList("--release", "11", "-encoding", "UTF-8", "-d", cls.toString()));
		try (java.util.stream.Stream<Path> st = Files.walk(root.resolve("tools/cdr-replay/src"))) {
			st.filter(p -> p.toString().endsWith(".java")).forEach(p -> args.add(p.toString()));
		}
		int rc = javax.tools.ToolProvider.getSystemJavaCompiler().run(null, null, null, args.toArray(new String[0]));
		check(rc == 0, "RC-00 tools/cdr-replay compiles");

		List<Process> nodes = new ArrayList<>();
		try {
			boot();
			jedis.set("thcon", "1");
			for (String[] n : new String[][] { { C, "core" }, { K, "client" }, { S, "server", String.valueOf(SPORT) } }) {
				PathChainIT.launch(n[0], Arrays.copyOfRange(n, 1, n.length));
			}
			nodes.addAll(PathChainIT.nodes);
			Path out = w.resolve("run");
			check(tool(cls, w, "replay.ReplayRun", "--data", w.resolve("replay.jsonl").toString(), "--accounts", w.resolve("accounts.json").toString(),
					"--server", "127.0.0.1:" + SPORT, "--vendor-port", String.valueOf(VPORT), "--password", "replay",
					"--wait-bind", "30", "--idle", "15", "--max-wait", "90", "--out", out.toString()), "RC-01 the replay ran to the end");

			// the tool's JSON reader, from the classes compiled above (the tests are built without tools/)
			java.lang.reflect.Method parse = new java.net.URLClassLoader(new java.net.URL[] { cls.toUri().toURL() })
					.loadClass("replay.Json").getMethod("parse", String.class);
			Map<String, Map<String, Object>> res = new HashMap<>();
			List<Object> unmatched = new ArrayList<>();
			Map<String, Object> run = null;
			for (String l : Files.readAllLines(out.resolve("run.jsonl"), StandardCharsets.UTF_8)) {
				Map<String, Object> x = (Map<String, Object>) parse.invoke(null, l);
				if ("result".equals(x.get("kind"))) res.put((String) x.get("id"), x);
				else if ("unmatched".equals(x.get("kind"))) unmatched.add(x);
				else if ("run".equals(x.get("kind"))) run = x;
			}
			check(run != null && ((List<Object>) run.get("missingVendors")).isEmpty(), "RC-02 both channels (rva, rvb) bound to the replay");
			for (String id : new String[] { "r1", "r2", "r3", "r4" }) {
				Map<String, Object> r = res.get(id);
				System.out.println("INFO " + id + ": resp " + r.get("resp") + ", vendor " + r.get("vendor") + ", drs " + r.get("drs"));
			}
			List<Map<String, Object>> v1 = (List<Map<String, Object>>) res.get("r1").get("vendor");
			check(v1.size() == 2 && "rva".equals(v1.get(0).get("sys")) && ((Number) v1.get(0).get("status")).intValue() == 2500 && "data".equals(v1.get(0).get("match"))
					&& "rvb".equals(v1.get(1).get("sys")) && "data".equals(v1.get(1).get("match")),
					"RC-03 r1: RVA refuses with 2500 as in production, the gateway reroutes to RVB, matched to the second attempt");
			check(lastStat(res.get("r1")).equals("DELIVRD"), "RC-04 r1: the customer gets DELIVRD (RVB's DR)");
			check(lastStat(res.get("r2")).equals("UNDELIV"), "RC-05 r2: the customer gets UNDELIV (RVA's DR 10400)");
			List<Map<String, Object>> v3 = (List<Map<String, Object>>) res.get("r3").get("vendor");
			Set<Object> seqs = new HashSet<>();
			for (Map<String, Object> x : v3) seqs.add(((Number) x.get("seq")).intValue());
			check(v3.size() == 2 && seqs.equals(new HashSet<>(Arrays.asList(1, 2))) && v3.stream().allMatch(x -> "data".equals(x.get("match")))
					&& !((List<Object>) res.get("r3").get("drs")).isEmpty(),
					"RC-06 r3: the long message sent in 2 UDH parts, the Core's 2 segments each matched to its attempt, a DR back");
			check(lastStat(res.get("r4")).equals("DELIVRD") && ((List<Object>) res.get("r4").get("vendor")).size() == 1, "RC-07 r4: UCS2 matched, delivered");
			check(unmatched.isEmpty(), "RC-08 nothing unmatched: " + unmatched);

			Thread.sleep(3000); // CDR files are written asynchronously
			Map<String, List<String>> c = PathChainIT.cdrs("8613811110001");
			List<String> os = c.getOrDefault("OUT_SUBMIT", Collections.<String>emptyList());
			check(os.size() == 2 && os.get(0).split(",")[7].equals("81") != os.get(1).split(",")[7].equals("81")
					&& (os.get(0).split(",")[7].equals("82") || os.get(1).split(",")[7].equals("82")),
					"RC-09 the Core's CDRs of r1: OUT_SUBMIT to 81 and to 82, as the replay data says: " + os.size());

			// ---- stage 5: the comparator on the real CDRs (docs/CDR回放第五阶段说明.md) ----
			// run2: the same data again (the base version twice); run3: r2's channel refuses this time (2500), the gateway reroutes
			check(tool(cls, w, "replay.ReplayRun", "--data", w.resolve("replay.jsonl").toString(), "--accounts", w.resolve("accounts.json").toString(),
					"--server", "127.0.0.1:" + SPORT, "--vendor-port", String.valueOf(VPORT), "--password", "replay",
					"--wait-bind", "30", "--idle", "15", "--max-wait", "90", "--out", w.resolve("run2").toString()), "RC-10 the second replay (the same data)");
			Files.write(w.resolve("replay3.jsonl"), data.replace(
					"\"attempts\":[{\"ssid\":81,\"status\":0,\"seq\":1,\"vendorDr\":{\"status\":10400,\"afterMs\":300}}]",
					"\"attempts\":[{\"ssid\":81,\"status\":2500,\"seq\":1},{\"ssid\":82,\"status\":0,\"seq\":1,\"vendorDr\":{\"status\":10400,\"afterMs\":300}}]")
					.getBytes(StandardCharsets.UTF_8));
			check(tool(cls, w, "replay.ReplayRun", "--data", w.resolve("replay3.jsonl").toString(), "--accounts", w.resolve("accounts.json").toString(),
					"--server", "127.0.0.1:" + SPORT, "--vendor-port", String.valueOf(VPORT), "--password", "replay",
					"--wait-bind", "30", "--idle", "15", "--max-wait", "90", "--out", w.resolve("run3").toString()), "RC-11 the third replay (r2 refused by RVA)");
			Thread.sleep(3000); // CDR files are written asynchronously
			String cdrDir = PathChainIT.h(C) + "cdr";
			check(tool(cls, w, "replay.Compare", "--base", out.toString(), "--cand", w.resolve("run2").toString(), "--base-cdr", cdrDir, "--cand-cdr", cdrDir,
					"--out", w.resolve("cmp12").toString()), "RC-12 compare run with run2");
			String r12 = new String(Files.readAllBytes(w.resolve("cmp12/report.md")), StandardCharsets.UTF_8);
			check(r12.contains("**完全相同 4 条（100.00%）**") && r12.contains("**没有未预期的差异。**"), "RC-13 the same version twice: all 4 the same, from the real CDRs");
			check(tool(cls, w, "replay.Compare", "--base", out.toString(), "--cand", w.resolve("run3").toString(), "--noise", w.resolve("run2").toString(),
					"--base-cdr", cdrDir, "--cand-cdr", cdrDir, "--noise-cdr", cdrDir, "--out", w.resolve("cmp13").toString()), "RC-14 compare run with run3, run2 as the noise");
			List<String> csvLines = Files.readAllLines(w.resolve("cmp13/diffs.csv"), StandardCharsets.UTF_8);
			for (String l : csvLines) System.out.println("INFO diff " + l);
			boolean route = false, others = false;
			for (String l : csvLines.subList(1, csvLines.size())) {
				if (l.startsWith("未预期,高,route,r2,")) route = l.contains("81:0") && l.contains("81:2500 > 82:0");
				if (!l.contains(",r2,")) others = true;
			}
			check(route && !others, "RC-15 run3: r2's route 81:0 -> 81:2500 > 82:0 unexpected, the other messages the same");
		} catch (Throwable x) {
			x.printStackTrace(System.out);
			failures++;
		}
		for (Process p : nodes) p.destroyForcibly();
		try (java.util.stream.Stream<Path> st = Files.walk(w)) {
			st.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
		}
		exit();
	}

	/** a class of the replay tool in its own process, its output in w/tool.out */
	static boolean tool(Path cls, Path w, String main, String... args) throws Exception {
		List<String> cmd = new ArrayList<>(Arrays.asList(System.getProperty("java.home") + "/bin/java", "-cp", cls.toString(), main));
		cmd.addAll(Arrays.asList(args));
		ProcessBuilder b = new ProcessBuilder(cmd);
		b.redirectErrorStream(true);
		b.redirectOutput(w.resolve("tool.out").toFile());
		Process p = b.start();
		boolean ok = p.waitFor(180, java.util.concurrent.TimeUnit.SECONDS) && p.exitValue() == 0;
		if (!ok) p.destroyForcibly();
		System.out.println("INFO " + main + ": " + new String(Files.readAllBytes(w.resolve("tool.out")), StandardCharsets.UTF_8).trim());
		return ok;
	}

	@SuppressWarnings("unchecked")
	static String lastStat(Map<String, Object> r) {
		List<Map<String, Object>> d = (List<Map<String, Object>>) r.get("drs");
		return d == null || d.isEmpty() ? "none" : String.valueOf(d.get(d.size() - 1).get("stat"));
	}
}
