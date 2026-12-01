package it;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.FileTime;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.king.gmms.GmmsUtility;
import com.king.gmms.domain.A2PCustomerManager;
import com.king.gmms.routing.rule.RoutingRule;
import com.king.gmms.routing.rule.RuleRouter;
import com.king.message.gmms.GmmsMessage;

/**
 * Number routing files conf/routing/number/{customer}_num_routingInfo.cfg (docs/号码路由单独文件设计.md): the number layer
 * of the customer from it, the routing otherwise unchanged; loaded with RELOAD_ROUTING, alone; Rules and config:file
 * written only for what changed (routingNumber apart from routing).
 */
public class NumberRoutingFileIT extends ItSupport {
	static final String MOD = "config:files:CoreEngine1:1";
	static final String RULES = "routingInfoCoreEngine1.Rules:";
	static Path dir, num, r8888, r7001;

	static A2PCustomerManager ctm() { return GmmsUtility.getInstance().getCustomerManager(); }
	static String files(String f) { return jedis.hget(MOD, f); }
	static Path main(String name) { return dir.resolve(name + "_routingInfo.cfg"); }
	static Path number(String name) { return num.resolve(name + "_num_routingInfo.cfg"); }
	static long logs(String text) throws Exception {
		long n = 0;
		for (String l : Files.readAllLines(Paths.get(home + "log/it.log"))) if (l.contains(text)) n++;
		return n;
	}
	static int tick = 0;
	static void write(Path p, String text) throws Exception {
		Files.write(p, text.getBytes("UTF-8"));
		Files.setLastModifiedTime(p, FileTime.fromMillis(System.currentTimeMillis() - 5000 - (++tick)));
	}
	static long done() throws Exception {
		return logs("Reload routingInfo completed") + logs("routing reload rejected") + logs("reload rejected, routing stays");
	}
	static void reload(String cmd) throws Exception {
		long a = done();
		jedis.publish("channel:gmms:control", cmd);
		waitFor(() -> { try { return done() > a; } catch (Exception e) { return false; } }, 15000);
		Thread.sleep(800);
	}
	static void reload() throws Exception { reload("RELOAD_ROUTING"); }
	static String lastDone() throws Exception {
		String last = "";
		for (String l : Files.readAllLines(Paths.get(home + "log/it.log"))) if (l.contains("Reload routingInfo completed")) last = l;
		return last;
	}
	static GmmsMessage msg(int ossid, String recipient, String sender) {
		GmmsMessage m = new GmmsMessage();
		m.setRecipientAddress(recipient);
		m.setSenderAddress(sender);
		m.setOSsID(ossid);
		m.setRSsID(-1);
		return m;
	}
	static RuleRouter.Choice route(int ossid, String recipient, String sender) {
		return new RuleRouter(ctm()).main(msg(ossid, recipient, sender), false);
	}
	static RuleRouter.Choice route(int ossid, String recipient) { return route(ossid, recipient, "OTP"); }
	static int to(int ossid, String recipient, String sender) {
		RuleRouter.Choice c = route(ossid, recipient, sender);
		return c.ok() ? c.rssid : 0;
	}
	static int to(int ossid, String recipient) { return to(ossid, recipient, "OTP"); }
	static String relayOf(String file, String field) {
		String v = jedis.hget(RULES + file, field);
		return v == null ? null : JSON.parseObject(v).getString("Relay");
	}
	static JSONArray users(String name, String channel) {
		String v = jedis.hget("config:file:" + name + ":" + files(name + ".version") + ":channel", channel);
		return v == null ? new JSONArray() : JSON.parseArray(v);
	}
	static boolean usedBy(String name, String channel, String customer) {
		for (Object o : users(name, channel)) if (customer.equals(((JSONObject) o).getString("customer"))) return true;
		return false;
	}

	static final String N8888 = "CCBSSID: 8888\n"
			+ "A2PNumberRouting: (Priority=1,Number=8613800000001;+8613800000002,ReplaceContentByTemplate=tplN,Relay=VENDOR11)\n"
			+ "A2PNumberRouting: (Priority=5,Number=8613800000003,Sender=BANK,Relay=VENDOR13)\n"
			+ "A2PMainRouting: (Priority=1,PhonePrefix=86,Relay=VENDOR13)\n";

	public static void main(String[] args) throws Exception {
		home = System.getProperty("a2p_home");
		dir = Paths.get(home + "conf/routing");
		num = dir.resolve("number");
		r8888 = main("CUST8888"); r7001 = main("CUST7001");
		byte[] o8888 = Files.readAllBytes(r8888), o7001 = Files.readAllBytes(r7001);
		String m8888 = new String(o8888, "UTF-8")
				+ "A2PNumberRouting: (Priority=1,Number=8613800000001;8613800000009,ReplaceContentByTemplate=tplM,Relay=VENDOR12)\n"
				+ "A2PBackupRouting: (Priority=10,PhonePrefix=86,Relay=VENDOR9)\n";
		try {
			Files.createDirectories(num);
			write(r8888, m8888);
			write(r7001, new String(o7001, "UTF-8") + "A2PNumberRouting: (Priority=1,Number=8613800000001,Relay=VENDOR12)\n");
			write(number("CUST8888"), N8888);
			write(number("SMPPCUST20"), "CCBSSID: 20\nA2PNumberRouting: (Priority=1,Number=8613800000005,Relay=VENDOR9)\n");
			write(main("CUSTZ_num"), "CCBSSID: 7999\nA2PMainRouting: (Priority=1,PhonePrefix=86,Relay=VENDOR13)\n");
			write(num.resolve("WRONG_routingInfo.cfg"), "CCBSSID: 7998\nA2PNumberRouting: (Priority=1,Number=8613800000006,Relay=VENDOR13)\n");
			boot();
			waitFor(() -> "ok".equals(files("routing.result")) && "ok".equals(files("routingNumber.result")), 15000);
			// few number files here: one deleted would be over the 20% limit (NR-11 tests the limit)
			props.setProperty("ReloadCustomerMaxRemovePercent", "100");

			// ---- the routing: number layer from the number file, the rest as before ----
			check(to(20, "8613800000005") == 9 && route(20, "8613800000005").describe().contains("file=SMPPCUST20_num"),
					"NR-01 only a number file: its number routes, the log names it: " + route(20, "8613800000005").describe());
			check(to(8888, "8613800000001") == 11 && to(8888, "+8613800000002") == 11,
					"NR-02a number file and A2PNumberRouting in the customer file: the number file's (" + to(8888, "8613800000001") + ")");
			check(to(8888, "8613800000009") == 8, "NR-02b a number only in the customer file's A2PNumberRouting: not used, the prefix route (" + to(8888, "8613800000009") + ")");
			check(logs("A2PNumberRouting of CUST8888 not used: the number routes of CCBSSID 8888 are in CUST8888_num") > 0, "NR-02c WARN: the customer file's number routes not used");
			check(to(7001, "8613800000001") == 12, "NR-03 no number file: A2PNumberRouting of the customer file, as before (" + to(7001, "8613800000001") + ")");
			check(to(8888, "8613900000000") == 8 && route(8888, "8613900000000").describe().endsWith("file=CUST8888"),
					"NR-04 a number not in the number file: the prefix layer, the customer file: " + route(8888, "8613900000000").describe());
			check(to(8888, "8613800000003", "BANK") == 13 && to(8888, "8613800000003", "OTP") == 8,
					"NR-05 Sender of a number rule: BANK " + to(8888, "8613800000003", "BANK") + ", OTP the prefix route " + to(8888, "8613800000003", "OTP"));
			RuleRouter.Choice nb = route(8888, "8613800000001", "OTP");
			RuleRouter.Choice bk = new RuleRouter(ctm()).backup(msg(8888, "8613800000001", "OTP"), 1, RoutingRule.Layer.NUMBER, java.util.Collections.singleton(11));
			check(nb.ruleText(null).startsWith("number|number:0:") && bk.ok() && bk.rssid == 9, "NR-12 a number route failed: backup 1 of the main layer (" + bk.describe() + ")");
			check("tplN".equals(ctm().routingRules().templateOfRule(8888, 11, "number|number:0:8613800000001:1", "OTP"))
					&& ctm().routingRules().templateOfRule(8888, 12, "number|number:0:8613800000001:1", "OTP") == null,
					"NR-13 ReplaceContentByTemplate of a number rule: the number file's; the unused one of the customer file not kept");

			// ---- the files that are not number files ----
			check(to(7999, "8613000000000") == 0 && logs("CUSTZ_num_routingInfo.cfg not loaded: a number routing file belongs in number/") > 0,
					"NR-16a a {customer}_num file in conf/routing: not loaded, WARN");
			check(to(7998, "8613800000006") == 0 && logs("number/WRONG_routingInfo.cfg not loaded") > 0, "NR-16b another name in number/: not loaded, WARN");
			check(logs("A2PMainRouting: not used in a number routing file") > 0, "NR-06a A2PMainRouting in a number file: WARN, not used (NR-04)");

			// ---- Redis: Rules and config:file ----
			reload("RELOAD_ROUTING:-f");
			check("11".equals(relayOf("CUST8888_num", "number:0:8613800000001:1")) && "CCBSSID=8888, number routing file".equals(jedis.hget(RULES + "CUST8888_num", "_file"))
					&& String.valueOf(jedis.hget(RULES + "CUST8888_num", "_warnings")).contains("A2PMainRouting: not used in a number routing file")
					&& jedis.sismember("routingkey", RULES + "CUST8888_num"),
					"NR-06b Rules:CUST8888_num: the number rules, _file, _warnings: " + jedis.hgetAll(RULES + "CUST8888_num").keySet());
			String vMain = files("routing.version"), vNum = files("routingNumber.version");
			check(vNum != null && !vNum.equals(vMain) && jedis.hexists("config:file:routingNumber:" + vNum, "CUST8888_num")
					&& !jedis.hexists("config:file:routing:" + vMain, "CUST8888_num") && jedis.hexists("config:file:routing:" + vMain, "CUST8888"),
					"NR-14a config:file: routingNumber has the number files, routing the others");
			check(usedBy("routingNumber", "VENDOR11", "CUST8888_num") && !usedBy("routing", "VENDOR11", "CUST8888_num"),
					"NR-14b channel index of the number files under routingNumber");

			// one number file changed: only it read, only its Rules rewritten, routing's version unchanged
			jedis.hset(RULES + "CUST8888", "_mark", "1");
			jedis.hset(RULES + "SMPPCUST20_num", "_mark", "1");
			write(number("CUST8888"), N8888.replace("Relay=VENDOR11", "Relay=VENDOR12"));
			reload();
			check(lastDone().contains("loaded=1,") && to(8888, "8613800000001") == 12, "NR-08a one number file changed: loaded=1, applied (" + to(8888, "8613800000001") + ")");
			check("12".equals(relayOf("CUST8888_num", "number:0:8613800000001:1")) && !jedis.hexists(RULES + "CUST8888_num", "_mark")
					&& "1".equals(jedis.hget(RULES + "CUST8888", "_mark")) && "1".equals(jedis.hget(RULES + "SMPPCUST20_num", "_mark")),
					"NR-08b only its Rules key rewritten, the others left as they are");
			waitFor(() -> !vNum.equals(files("routingNumber.version")), 5000);
			check(vMain.equals(files("routing.version")) && !vNum.equals(files("routingNumber.version")), "NR-08c routingNumber has a new version, routing not rewritten");

			// a customer file changed: routingNumber not rewritten
			String vNum2 = files("routingNumber.version");
			write(r8888, m8888.replace("PhonePrefix=86,Relay=VENDOR8", "PhonePrefix=86,Relay=VENDOR13"));
			reload();
			waitFor(() -> !vMain.equals(files("routing.version")), 5000);
			check(to(8888, "8613900000000") == 13 && !vMain.equals(files("routing.version")) && vNum2.equals(files("routingNumber.version"))
					&& !"1".equals(jedis.hget(RULES + "CUST8888", "_mark")) && "1".equals(jedis.hget(RULES + "SMPPCUST20_num", "_mark")),
					"NR-08d a customer file changed: its Rules rewritten, routingNumber version unchanged");

			// ---- a bad number file fails alone ----
			String[][] bad = {
				{"same number, same Priority", "CCBSSID: 8888\nA2PNumberRouting: (Priority=1,Number=8613800000001,Relay=VENDOR9);(Priority=1,Number=8613800000001,Relay=VENDOR13)\n"},
				{"no CCBSSID", "A2PNumberRouting: (Priority=1,Number=8613800000001,Relay=VENDOR9)\n"},
				{"empty", ""},
			};
			char c = 'a';
			for (String[] b : bad) {
				write(number("CUST8888"), b[1]);
				write(number("SMPPCUST20"), "CCBSSID: 20\nA2PNumberRouting: (Priority=1,Number=8613800000005,Relay=VENDOR" + (c % 2 == 0 ? 9 : 13) + ")\n");
				reload();
				final char cc = c;
				check("partial".equals(files("routingNumber.result")) && String.valueOf(files("routingNumber.failed")).contains("CUST8888_num")
						&& to(8888, "8613800000001") == 12 && to(20, "8613800000005") == (cc % 2 == 0 ? 9 : 13) && "ok".equals(files("routing.result")),
						"NR-07" + c + " " + b[0] + ": this number file keeps its routes, the other one's change applies, routing ok ("
								+ files("routingNumber.failed") + ")");
				c++;
			}
			write(number("CUST8888"), N8888.replace("Relay=VENDOR11", "Relay=VENDOR12"));
			reload();
			check("ok".equals(files("routingNumber.result")) && "".equals(files("routingNumber.failed")), "NR-07d fixed: routingNumber ok, failed cleared");

			// ---- two number files with one CCBSSID ----
			write(number("CUST8888B"), "CCBSSID: 8888\nA2PNumberRouting: (Priority=1,Number=8613800000001,Relay=VENDOR9)\n");
			reload();
			check(logs("number routing files") > 0 && logs("have the same CCBSSID 8888") > 0, "NR-10 two number files with CCBSSID 8888: WARN, one used");
			Files.delete(number("CUST8888B"));
			reload();

			// ---- removed ----
			reload("RELOAD_ROUTING:-f");
			Files.delete(number("CUST8888"));
			reload();
			check(lastDone().contains("removed=1") && to(8888, "8613800000001") == 12 && to(8888, "8613800000009") == 12
					&& !jedis.exists(RULES + "CUST8888_num") && !jedis.sismember("routingkey", RULES + "CUST8888_num"),
					"NR-09 number file deleted: the customer file's A2PNumberRouting used again, its Rules key gone ("
							+ to(8888, "8613800000009") + ")");

			// ---- too many number files removed: their own limit ----
			for (int n = 1; n <= 5; n++) {
				write(number("CUSTN" + n), "CCBSSID: " + (7200 + n) + "\nA2PNumberRouting: (Priority=1,Number=86138000001" + n + ",Relay=VENDOR9)\n");
			}
			reload();
			waitFor(() -> files("routingNumber.version") != null && jedis.hexists("config:file:routingNumber:" + files("routingNumber.version"), "CUSTN5_num"), 5000);
			String vn = files("routingNumber.version");
			props.setProperty("ReloadCustomerMaxRemovePercent", "20");
			for (int n = 1; n <= 3; n++) Files.delete(number("CUSTN" + n));
			reload();
			props.setProperty("ReloadCustomerMaxRemovePercent", "100");
			check("failed".equals(files("routingNumber.result")) && String.valueOf(files("routingNumber.failReason")).startsWith("number routing files: 3 of 6")
					&& vn.equals(files("routingNumber.version")) && "ok".equals(files("routing.result")) && to(7201, "861380000011") == 9,
					"NR-11 3 of 6 number files deleted: rejected, nothing removed (" + files("routingNumber.failReason") + ", version " + vn + " -> "
							+ files("routingNumber.version") + ", routed " + to(7201, "861380000011") + ")");
			for (int n = 4; n <= 5; n++) Files.delete(number("CUSTN" + n));
			for (int n = 1; n <= 3; n++) {
				write(number("CUSTN" + n), "CCBSSID: " + (7200 + n) + "\nA2PNumberRouting: (Priority=1,Number=86138000001" + n + ",Relay=VENDOR9)\n");
			}

			reload();

			// ---- 50000 numbers in one file, 200 a line (docs/号码路由单独文件设计.md NR-16) ----
			StringBuilder big = new StringBuilder("CCBSSID: 8888\n");
			for (int line = 0; line < 250; line++) {
				big.append("A2PNumberRouting: (Priority=1,Number=");
				for (int k = 0; k < 200; k++) big.append(k == 0 ? "" : ";").append(8615000000000L + line * 200 + k);
				big.append(",Relay=VENDOR13)\n");
			}
			write(number("CUST8888"), big.toString());
			reload();
			String cost = lastDone().replaceAll(".*costMs=(\\d+).*", "$1");
			check(lastDone().contains("loaded=1,") && route(8888, "8615000000000").describe().startsWith("by number") && route(8888, "8615000049999").describe().startsWith("by number")
					&& route(8888, "8615000050000").describe().startsWith("by main")
					&& jedis.hlen(RULES + "CUST8888_num") == 50001,
					"NR-16 50000 numbers in one number file (" + big.length() / 1024 + " KB): loaded in " + cost + " ms, routed, Rules fields "
							+ jedis.hlen(RULES + "CUST8888_num"));
			System.out.println("NR-16 reload costMs=" + cost + ", file KB=" + big.length() / 1024);

			// ---- no number directory ----
			try (java.nio.file.DirectoryStream<Path> ds = Files.newDirectoryStream(num)) { for (Path p : ds) Files.delete(p); }
			Files.delete(num);
			reload("RELOAD_ROUTING:-f");
			check(lastDone().contains("failed=0") && "ok".equals(files("routing.result")) && to(20, "8613800000005") == 0 && to(8888, "8613800000009") == 12,
					"NR-15 no number directory: reload fine, no number files");
		} catch (Throwable t) { t.printStackTrace(System.out); failures++; }
		finally {
			Files.write(r8888, o8888); Files.write(r7001, o7001);
			Files.deleteIfExists(main("CUSTZ_num"));
			if (Files.isDirectory(num)) {
				try (java.nio.file.DirectoryStream<Path> ds = Files.newDirectoryStream(num)) { for (Path p : ds) Files.delete(p); }
				Files.delete(num);
			}
		}
		exit();
	}
}
