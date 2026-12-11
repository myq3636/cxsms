package replay;

import java.io.*;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;

/**
 * CDR replay, stage 2 (docs/CDR回放第二阶段说明.md 4): a copy of the production configuration made safe for the
 * replay environment. Channels point at the channel simulator, every password and key becomes the replay password,
 * GmmsConfig gets the test environment's Redis and DB (--target), and a scan refuses any address that is not allowed:
 * nothing may reach a real channel, customer or outside system. The report names files, lines and keys, never values.
 *
 *   java -cp cdr-replay.jar replay.ConfigSnapshot --conf a2p/conf --gmms GmmsConfig.properties --out dir
 *       --sim-host H --smpp-port P --http-port P [--password pw] [--target target.properties] [--env-conf dir] [--allow h1,h2]
 *   --env-conf: the replay environment's conf; its a2p_modules.conf, ModuleManagement.xml, log4j2.xml, gmmsconfig/, ssl/
 *   are used instead of production's (without it they are left out)
 *   exit 0: written and the scan is clean; 1: written, the scan found addresses (see the report); 2: wrong use
 */
public class ConfigSnapshot {
	static final Charset BYTES = StandardCharsets.ISO_8859_1; // keeps every byte as it is
	static final Set<String> CONFIG_EXT = new HashSet<>(Arrays.asList("cfg", "xml", "properties", "conf", "dat", "dtd", "txt", "jks", "p12", "keystore", "pem", "crt"));
	/** the replay environment's own files (which modules on which machine, logging, keystores): from --env-conf, not production */
	static final Set<String> ENV_FILES = new HashSet<>(Arrays.asList("a2p_modules.conf", "ModuleManagement.xml", "log4j2.xml", "gmmsconfig/", "ssl/"));
	static final Pattern BACKUP_DIR = Pattern.compile("(?i).*(back|bak|old|tmp|temp).*");
	static final Pattern IPV4 = Pattern.compile("(?<![\\d.])(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})(?![\\d.])");
	static final Pattern URL = Pattern.compile("(?i)\\b(?:https?|ftp|sftp|jdbc:mysql|jdbc:mariadb|redis|smtp)://(?:[^/@\\s\"'<>]*@)?([^/:\\s\"'<>?,;)]+)");
	static final Pattern CONN_URL = Pattern.compile("(?i)(\\b(?:URL|IP|Host)=)([^,)]*)");
	static final Pattern CONN_PORT = Pattern.compile("(?i)(\\bPort=)(\\d*)");
	static final Pattern CONN_SECRET = Pattern.compile("(?i)(\\b(?:password|passwd|pwd)=)([^,)]*)");
	static final Pattern SECRET_KEY = Pattern.compile("(?i).*(password|passwd|pwd|authkey|secret|token).*");
	static final Pattern SCHEMA_HOST = Pattern.compile("(?i)(java\\.sun\\.com|www\\.w3\\.org|xmlns\\.jcp\\.org|apache\\.org|logging\\.apache\\.org)");

	String simHost, password = "replay";
	Path envConf;
	int smppPort, httpPort;
	final Map<String, String> target = new LinkedHashMap<>();
	final Set<String> allow = new HashSet<>(Arrays.asList("127.0.0.1", "localhost", "0.0.0.0"));
	// report
	final List<String> copied = new ArrayList<>(), skipped = new ArrayList<>(), changes = new ArrayList<>(), findings = new ArrayList<>();
	final List<Map<String, Object>> vendors = new ArrayList<>(), customers = new ArrayList<>();

	public static void main(String[] a) throws Exception {
		ConfigSnapshot s = new ConfigSnapshot();
		String conf = null, gmms = null, out = null;
		for (int i = 0; i < a.length; i++) {
			switch (a[i]) {
			case "--conf": conf = a[++i]; break;
			case "--gmms": gmms = a[++i]; break;
			case "--out": out = a[++i]; break;
			case "--sim-host": s.simHost = a[++i]; break;
			case "--smpp-port": s.smppPort = Integer.parseInt(a[++i]); break;
			case "--http-port": s.httpPort = Integer.parseInt(a[++i]); break;
			case "--password": s.password = a[++i]; break;
			case "--target": s.readTarget(Paths.get(a[++i])); break;
			case "--env-conf": s.envConf = Paths.get(a[++i]); break;
			case "--allow": for (String h : a[++i].split(",")) if (!h.trim().isEmpty()) s.allow.add(h.trim()); break;
			case "--selftest": System.exit(selftest()); break;
			default: System.err.println("unknown: " + a[i]); System.exit(2);
			}
		}
		if (conf == null || gmms == null || out == null || s.simHost == null || s.smppPort == 0 || s.httpPort == 0) {
			System.err.println("usage: replay.ConfigSnapshot --conf dir --gmms GmmsConfig.properties --out dir --sim-host H --smpp-port P --http-port P [--password pw] [--target f] [--env-conf dir] [--allow h,...]");
			System.exit(2);
		}
		Path o = Paths.get(out);
		if (Files.exists(o)) {
			System.err.println("--out exists: " + o);
			System.exit(2);
		}
		int rc = s.run(Paths.get(conf), Paths.get(gmms), o);
		System.err.println("written " + o + "; report " + o.resolve("snapshot-report.md") + (rc == 0 ? "; scan clean" : "; scan found " + s.findings.size() + " address(es), see the report"));
		System.exit(rc);
	}

	void readTarget(Path p) throws IOException {
		Properties pr = new Properties();
		try (Reader r = Files.newBufferedReader(p, BYTES)) {
			pr.load(r);
		}
		for (String k : new TreeSet<>(pr.stringPropertyNames())) {
			target.put(k, pr.getProperty(k));
			for (String h : hosts(pr.getProperty(k))) allow.add(h); // the test environment's own addresses
		}
	}

	int run(Path conf, Path gmms, Path out) throws IOException {
		allow.add(simHost);
		Path oc = out.resolve("conf"), og = out.resolve("Gmms");
		Files.createDirectories(oc);
		Files.createDirectories(og);
		restrict(out);
		copyTree(conf, oc, "");
		for (String e : new TreeSet<>(ENV_FILES)) {
			Path src = envConf == null ? null : envConf.resolve(e.replace("/", ""));
			if (src != null && Files.exists(src)) {
				copyEnv(src, oc.resolve(e.replace("/", "")));
				changes.add(e + "：用回放环境的（--env-conf）");
			} else {
				skipped.add(e + "（回放环境自己的文件，" + (envConf == null ? "没给 --env-conf" : "--env-conf 里没有") + "）");
			}
		}
		Path cm = oc.resolve("cm.cfg");
		if (Files.exists(cm)) rewriteCm(cm);
		for (String rel : copied) if (rel.toLowerCase().endsWith(".xml")) rewriteXml(oc.resolve(rel), rel);
		Path g = og.resolve("GmmsConfig.properties");
		Files.copy(gmms, g);
		rewriteGmms(g, "Gmms/GmmsConfig.properties");
		// other copies of GmmsConfig in conf/ get the same
		for (String rel : copied) {
			Path p = oc.resolve(rel);
			if (rel.endsWith(".properties") && isGmmsConfig(p)) rewriteGmms(p, "conf/" + rel);
		}
		scan(out);
		writeReport(out);
		try (Writer w = Files.newBufferedWriter(out.resolve("replay-accounts.json"), StandardCharsets.UTF_8)) {
			w.write(Json.write(Json.obj("simHost", simHost, "smppPort", smppPort, "httpPort", httpPort, "vendors", vendors, "customers", customers)));
			w.write('\n');
		}
		return findings.isEmpty() ? 0 : 1;
	}

	/** the snapshot has the replay password and the test DB/Redis settings: the owner only */
	static void restrict(Path p) {
		try {
			Files.setPosixFilePermissions(p, java.nio.file.attribute.PosixFilePermissions.fromString("rwx------"));
		} catch (Exception e) {
			// not a POSIX file system
		}
	}

	/** the files the gateway reads: known extensions; backups ("cm.cfg.20190108", "x.bak", backconf/) left out */
	void copyTree(Path from, Path to, String rel) throws IOException {
		List<Path> l = new ArrayList<>();
		try (DirectoryStream<Path> ds = Files.newDirectoryStream(from)) {
			for (Path p : ds) l.add(p);
		}
		Collections.sort(l);
		for (Path p : l) {
			String name = p.getFileName().toString(), r = rel + name;
			if (rel.isEmpty() && ENV_FILES.contains(Files.isDirectory(p) ? name + "/" : name)) continue; // see run()
			if (Files.isDirectory(p)) {
				if (BACKUP_DIR.matcher(name).matches()) {
					skipped.add(r + "/");
					continue;
				}
				Files.createDirectories(to.resolve(name));
				copyTree(p, to.resolve(name), r + "/");
				continue;
			}
			int dot = name.lastIndexOf('.');
			String ext = dot < 0 ? "" : name.substring(dot + 1).toLowerCase();
			boolean cfgFile = name.endsWith("_routingInfo.cfg") || CONFIG_EXT.contains(ext) && !name.toLowerCase().matches(".*\\.(bak|backup|orig|old)\\..*");
			if (!cfgFile || !Files.isRegularFile(p)) {
				skipped.add(r);
				continue;
			}
			Files.copy(p, to.resolve(name));
			copied.add(r);
		}
	}

	void copyEnv(Path src, Path dst) throws IOException {
		if (!Files.isDirectory(src)) {
			Files.copy(src, dst);
			return;
		}
		try (java.util.stream.Stream<Path> st = Files.walk(src)) {
			for (Path p : (Iterable<Path>) st.sorted()::iterator) {
				Path d = dst.resolve(src.relativize(p).toString());
				if (Files.isDirectory(p)) Files.createDirectories(d);
				else Files.copy(p, d);
			}
		}
	}

	static boolean isGmmsConfig(Path p) throws IOException {
		String s = new String(Files.readAllBytes(p), BYTES);
		return s.contains("DS_gmms_URL=") || s.contains("Redis_master_host=");
	}

	// ---------------- cm.cfg ----------------
	void rewriteCm(Path cm) throws IOException {
		List<String> ls = lines(cm);
		String block = null;
		Map<String, Object> acct = null;
		int vend = 0, cust = 0, secrets = 0, chl = 0;
		for (int i = 0; i < ls.size(); i++) {
			String l = ls.get(i), t = l.trim();
			if (t.startsWith("[") && t.endsWith("]")) {
				block = t.substring(1, t.length() - 1);
				acct = null;
				continue;
			}
			if (t.startsWith("#") || block == null) continue;
			int colon = t.indexOf(':');
			if (colon <= 0) continue;
			String key = t.substring(0, colon).trim(), val = t.substring(colon + 1);
			if (key.equals("OutgoingConnection") || key.equals("IncomingConnection")) {
				String v = val;
				boolean out = key.startsWith("Out");
				// a channel: to the channel simulator; a customer: URL= is where it may connect from, the customer simulator
				v = CONN_URL.matcher(v).replaceAll("$1" + Matcher.quoteReplacement(simHost));
				if (out) {
					v = CONN_PORT.matcher(v).replaceAll("$1" + smppPort);
					vend++;
				} else cust++;
				Matcher sm = CONN_SECRET.matcher(v);
				if (sm.find()) secrets++;
				v = CONN_SECRET.matcher(v).replaceAll("$1" + Matcher.quoteReplacement(password));
				ls.set(i, l.substring(0, l.indexOf(':') + 1) + v);
				Map<String, Object> a = Json.obj("block", block, "type", out ? "vendor" : "customer", "conn", field(val, "ConnName"),
						"systemId", field(val, "UserName"), "bindMode", field(val, "BindMode"), "sessions", field(val, "SessionNumber"));
				(out ? vendors : customers).add(a);
				acct = a;
			} else if (key.equalsIgnoreCase("ChlURL")) {
				String v = val.trim();
				Matcher m = Pattern.compile("(?i)^[a-z]+://[^/]*(.*)$").matcher(v);
				String path = m.matches() ? m.group(1) : "";
				ls.set(i, l.substring(0, l.indexOf(':') + 1) + "http://" + simHost + ":" + httpPort + "/" + block + path);
				chl++;
			} else if (key.equalsIgnoreCase("ChlPort")) {
				ls.set(i, l.substring(0, l.indexOf(':') + 1) + httpPort);
			} else if (SECRET_KEY.matcher(key).matches()) {
				ls.set(i, l.substring(0, l.indexOf(':') + 1) + password);
				secrets++;
			} else if (key.equals("CCBSSID") && acct != null) {
				acct.put("ssid", val.trim());
			}
		}
		// the ssid may come after the connection line in a block
		fillSsids(ls);
		write(cm, ls);
		changes.add("cm.cfg：" + vend + " 个通道连接的地址、端口改成模拟器（" + simHost + ":" + smppPort + "）；" + cust + " 个客户连接（允许的来源地址 URL= 也改成模拟器）；"
				+ chl + " 个 HTTP 通道的 ChlURL 改成 http://" + simHost + ":" + httpPort + "/{块名}{原路径}；" + secrets + " 个密码、Authkey 等改成回放密码");
	}

	void fillSsids(List<String> ls) {
		Map<String, String> ssid = new HashMap<>(), role = new HashMap<>(), proto = new HashMap<>();
		String block = null;
		for (String l : ls) {
			String t = l.trim();
			if (t.startsWith("[") && t.endsWith("]")) block = t.substring(1, t.length() - 1);
			else if (block != null && t.startsWith("CCBSSID:")) ssid.put(block, t.substring(8).trim());
			else if (block != null && t.startsWith("Role:")) role.put(block, t.substring(5).trim());
			else if (block != null && t.toLowerCase().startsWith("protocol:")) proto.put(block, t.substring(9).trim());
		}
		for (List<Map<String, Object>> l : Arrays.asList(vendors, customers)) {
			for (Map<String, Object> a : l) {
				String b = (String) a.get("block");
				a.put("ssid", ssid.get(b));
				a.put("role", role.get(b));
				a.put("protocol", proto.get(b));
			}
		}
	}

	static String field(String conn, String name) {
		Matcher m = Pattern.compile("(?i)\\b" + name + "=([^,)]*)").matcher(conn);
		return m.find() ? m.group(1).trim() : null;
	}

	// ---------------- XML templates ----------------
	void rewriteXml(Path p, String rel) throws IOException {
		List<String> ls = lines(p);
		int n = 0;
		for (int i = 0; i < ls.size(); i++) {
			String l = ls.get(i);
			if (l.contains("<!DOCTYPE") || l.contains("xmlns")) continue;
			Matcher m = Pattern.compile("(?i)\\bhttps?://[^/\"'<>\\s]+").matcher(l);
			StringBuffer b = new StringBuffer();
			boolean any = false;
			while (m.find()) {
				String host = m.group().replaceFirst("(?i)^https?://", "").replaceFirst("^[^@]*@", "").replaceFirst(":\\d+$", "");
				if (allow.contains(host) || SCHEMA_HOST.matcher(host).find()) continue;
				m.appendReplacement(b, Matcher.quoteReplacement("http://" + simHost + ":" + httpPort));
				any = true;
				n++;
			}
			if (any) {
				m.appendTail(b);
				ls.set(i, b.toString());
			}
		}
		if (n > 0) {
			write(p, ls);
			changes.add(rel + "：" + n + " 个 http 地址改成 http://" + simHost + ":" + httpPort);
		}
	}

	// ---------------- GmmsConfig ----------------
	void rewriteGmms(Path g, String rel) throws IOException {
		List<String> ls = lines(g);
		Set<String> done = new HashSet<>();
		List<String> set = new ArrayList<>(), blanked = new ArrayList<>(), redirected = new ArrayList<>();
		for (int i = 0; i < ls.size(); i++) {
			String l = ls.get(i), t = l.trim();
			if (t.startsWith("#") || !t.contains("=")) continue;
			String key = t.substring(0, t.indexOf('=')).trim();
			if (target.containsKey(key)) {
				ls.set(i, key + "=" + target.get(key));
				done.add(key);
				set.add(key);
			} else if (SECRET_KEY.matcher(key).matches()) {
				ls.set(i, key + "=");
				blanked.add(key);
			} else if (key.equalsIgnoreCase("mnpqueryurl")) {
				String v = t.substring(t.indexOf('=') + 1).trim();
				ls.set(i, key + "=" + v.replaceFirst("(?i)^[a-z]+://[^/]*", "http://" + simHost + ":" + httpPort));
				redirected.add(key);
			} else if (key.equals("MailHost")) {
				ls.set(i, key + "=127.0.0.1");
				redirected.add(key);
			}
		}
		for (Map.Entry<String, String> e : target.entrySet()) {
			if (!done.contains(e.getKey())) {
				ls.add(e.getKey() + "=" + e.getValue());
				set.add(e.getKey() + "（新增）");
			}
		}
		write(g, ls);
		changes.add(rel + "：按 --target 设置 " + set.size() + " 项 " + set + "；没在 --target 里的密码类 " + blanked.size() + " 项清空 " + blanked
				+ "；指到模拟器或本机 " + redirected);
	}

	// ---------------- scan ----------------
	void scan(Path out) throws IOException {
		try (java.util.stream.Stream<Path> st = Files.walk(out)) {
			for (Path p : (Iterable<Path>) st.filter(Files::isRegularFile).sorted()::iterator) {
				byte[] b = Files.readAllBytes(p);
				if (binary(b)) continue;
				String rel = out.relativize(p).toString();
				String[] ls = new String(b, BYTES).split("\n", -1);
				for (int i = 0; i < ls.length; i++) {
					String t = ls[i].trim();
					if (t.startsWith("#") || t.startsWith("<!--") || t.contains("<!DOCTYPE") || t.contains("xmlns")) continue;
					for (String h : hosts(ls[i])) {
						if (!allow.contains(h) && !SCHEMA_HOST.matcher(h).find()) {
							String key = t.contains("=") ? t.substring(0, t.indexOf('=')).trim() : t.contains(":") ? t.substring(0, t.indexOf(':')).trim() : "";
							findings.add(rel + " 第 " + (i + 1) + " 行" + (key.isEmpty() || key.length() > 60 ? "" : "（" + key + "）") + "：" + h);
						}
					}
				}
			}
		}
	}

	/** the addresses on a line: IPv4, URL hosts, URL=/IP=/Host= of the connection strings */
	static Set<String> hosts(String l) {
		Set<String> s = new LinkedHashSet<>();
		if (l == null) return s;
		Matcher m = IPV4.matcher(l);
		while (m.find()) {
			boolean ip = true;
			for (int g = 1; g <= 4; g++) if (Integer.parseInt(m.group(g)) > 255) ip = false;
			if (ip) s.add(m.group());
		}
		m = URL.matcher(l);
		while (m.find()) s.add(m.group(1).toLowerCase());
		m = CONN_URL.matcher(l);
		while (m.find()) if (!m.group(2).trim().isEmpty()) s.add(m.group(2).trim().toLowerCase());
		return s;
	}

	static boolean binary(byte[] b) {
		for (int i = 0; i < Math.min(b.length, 8192); i++) if (b[i] == 0) return true;
		return false;
	}

	// ---------------- files ----------------
	static List<String> lines(Path p) throws IOException {
		return new ArrayList<>(Arrays.asList(new String(Files.readAllBytes(p), BYTES).split("\n", -1)));
	}

	static void write(Path p, List<String> ls) throws IOException {
		Files.write(p, String.join("\n", ls).getBytes(BYTES));
	}

	void writeReport(Path out) throws IOException {
		StringBuilder b = new StringBuilder("# 配置快照报告\n\n> `tools/cdr-replay` 的 `replay.ConfigSnapshot`。只写文件名、行号、配置项名，不写配置的值。\n\n");
		b.append("## 1. 改了什么\n\n");
		for (String c : changes) b.append("- ").append(c).append('\n');
		b.append("\n## 2. 地址检查\n\n允许的地址：").append(new TreeSet<>(allow)).append("\n\n");
		if (findings.isEmpty()) b.append("**没有其他地址**。\n");
		else {
			b.append("**有 ").append(findings.size()).append(" 处不允许的地址，这个快照不能用**：改配置（或用 `--target` 覆盖），确认是测试环境自己的地址时用 `--allow` 加上。\n\n");
			for (String f : findings) b.append("- ").append(f).append('\n');
		}
		b.append("\n## 3. 账号（").append(vendors.size()).append(" 个通道连接，").append(customers.size()).append(" 个客户连接）\n\n`replay-accounts.json`：块名、ssid、角色、协议、system_id、bind 方式、连接数（密码都是 `--password`）。给第 3 阶段的模拟器用。\n");
		b.append("\n## 4. 文件\n\n复制 ").append(copied.size()).append(" 个；没复制 ").append(skipped.size()).append(" 个（备份、不认识的扩展名）：\n\n");
		for (String s : skipped) b.append("- ").append(s).append('\n');
		Files.write(out.resolve("snapshot-report.md"), b.toString().getBytes(StandardCharsets.UTF_8));
	}

	// ---------------- self test ----------------
	static int selftest() throws Exception {
		int fail = 0;
		Path d = Files.createTempDirectory("snap");
		Path conf = Files.createDirectories(d.resolve("conf"));
		Files.createDirectories(conf.resolve("routing"));
		Files.createDirectories(conf.resolve("backconf"));
		Files.write(conf.resolve("cm.cfg"), ("[V1]\nRole:Vendor\nOutgoingConnection:(ConnName=V1_1,BindMode=TR,password=realpw,Port=2775,URL=203.0.113.9,UserName=v1sys,SessionNumber=2)\nCCBSSID:2001\n"
				+ "[C1]\nCCBSSID:1001\nIncomingConnection:(ConnName=C1_1,password=custpw,UserName=c1,URL=198.51.100.20,SessionNumber=4)\nAuthkey:secretkey\n"
				+ "[H1]\nCCBSSID:2002\nChlURL:https://api.vendor.example.com/sms/send?x=1\nChlPort:443\n#old:URL=198.51.100.1\n").getBytes(BYTES));
		Files.write(conf.resolve("cm.cfg.20190108"), "URL=198.51.100.7".getBytes(BYTES));
		Files.write(conf.resolve("Vendor.xml"), "<!DOCTYPE x SYSTEM \"http://java.sun.com/dtd/x.dtd\">\n<url>https://push.vendor.example.net:8443/api</url>\n".getBytes(BYTES));
		Files.write(conf.resolve("routing").resolve("C1_routingInfo.cfg"), "A2PMainRouting: (Priority=30,PhonePrefix=86,Relay=V1)\n".getBytes(BYTES));
		Files.write(conf.resolve("backconf").resolve("cm.cfg"), "URL=198.51.100.8".getBytes(BYTES));
		Files.write(conf.resolve("ModuleManagement.xml"), "<host>10.1.2.3</host>\n".getBytes(BYTES));
		Files.write(conf.resolve("a2p_modules.conf"), "1|CoreEngine1|CoreEngine|10.1.2.4\n".getBytes(BYTES));
		Files.write(conf.resolve("Vendor2.xml"), "<host>10.1.2.5</host>\n".getBytes(BYTES));
		Files.write(conf.resolve("GmmsConfig.properties"), "Redis_master_host=10.9.9.9\nDS_gmms_Password=dbpw\n".getBytes(BYTES));
		Path env = Files.createDirectories(d.resolve("env"));
		Files.write(env.resolve("a2p_modules.conf"), "1|CoreEngine1|CoreEngine|127.0.0.1\n".getBytes(BYTES));
		Path gmms = d.resolve("GmmsConfig.properties");
		Files.write(gmms, ("Redis_master_host=10.9.9.9\nDS_gmms_URL=jdbc:mysql://10.9.9.8:3306/gmms\nDS_gmms_Password=dbpw\nmnpqueryurl=http://172.31.216.59:5200/mnp/q\nMailHost=mail.example.com\nRedis_password=rpw\n").getBytes(BYTES));
		Path tgt = d.resolve("target.properties");
		Files.write(tgt, "Redis_master_host=127.0.0.1\nDS_gmms_URL=jdbc:mysql://127.0.0.1:3306/gmms_replay\nDS_gmms_Password=testpw\n".getBytes(BYTES));
		ConfigSnapshot s = new ConfigSnapshot();
		s.simHost = "127.0.0.1";
		s.smppPort = 27001;
		s.httpPort = 27080;
		s.readTarget(tgt);
		s.envConf = env;
		Path out = d.resolve("out");
		int rc = s.run(conf, gmms, out);
		String cm = new String(Files.readAllBytes(out.resolve("conf/cm.cfg")), BYTES);
		String g = new String(Files.readAllBytes(out.resolve("Gmms/GmmsConfig.properties")), BYTES);
		String x = new String(Files.readAllBytes(out.resolve("conf/Vendor.xml")), BYTES);
		String rep = new String(Files.readAllBytes(out.resolve("snapshot-report.md")), StandardCharsets.UTF_8);
		String acc = new String(Files.readAllBytes(out.resolve("replay-accounts.json")), StandardCharsets.UTF_8);
		fail += check(cm.contains("URL=127.0.0.1") && cm.contains("Port=27001") && !cm.contains("203.0.113.9") && cm.contains("UserName=v1sys"), "CS-01 channel connection to the simulator, system_id kept");
		fail += check(!cm.contains("198.51.100.20") && cm.contains("UserName=c1,URL=127.0.0.1"), "CS-13 a customer's allowed source (URL=) becomes the customer simulator's host");
		fail += check(!cm.contains("realpw") && !cm.contains("custpw") && !cm.contains("secretkey") && cm.contains("password=replay") && cm.contains("Authkey:replay"), "CS-02 passwords and Authkey replaced");
		fail += check(cm.contains("ChlURL:http://127.0.0.1:27080/H1/sms/send?x=1") && cm.contains("ChlPort:27080"), "CS-03 HTTP channel to the simulator, block name and path");
		fail += check(x.contains("http://java.sun.com/dtd/x.dtd") && x.contains("<url>http://127.0.0.1:27080/api</url>"), "CS-04 XML: endpoint to the simulator, DOCTYPE kept");
		fail += check(g.contains("Redis_master_host=127.0.0.1") && g.contains("DS_gmms_Password=testpw") && g.contains("Redis_password=\n") && !g.contains("rpw")
				&& g.contains("mnpqueryurl=http://127.0.0.1:27080/mnp/q") && g.contains("MailHost=127.0.0.1"), "CS-05 GmmsConfig: target, other passwords blank, MNP and mail redirected");
		fail += check(!Files.exists(out.resolve("conf/cm.cfg.20190108")) && !Files.exists(out.resolve("conf/backconf")) && Files.exists(out.resolve("conf/routing/C1_routingInfo.cfg")),
				"CS-06 backups left out, routing copied");
		fail += check(rc == 1 && s.findings.size() == 1 && s.findings.get(0).contains("Vendor2.xml") && s.findings.get(0).contains("10.1.2.5"),
				"CS-07 the scan finds the address left (10.1.2.5), not the comment or the DOCTYPE: " + s.findings);
		String cg = new String(Files.readAllBytes(out.resolve("conf/GmmsConfig.properties")), BYTES);
		fail += check(cg.contains("Redis_master_host=127.0.0.1") && cg.contains("DS_gmms_Password=testpw") && !cg.contains("dbpw"), "CS-11 the copy of GmmsConfig in conf/ rewritten too");
		fail += check(!Files.exists(out.resolve("conf/ModuleManagement.xml"))
				&& new String(Files.readAllBytes(out.resolve("conf/a2p_modules.conf")), BYTES).contains("127.0.0.1"),
				"CS-12 environment files: from --env-conf (a2p_modules.conf), left out without one there (ModuleManagement.xml)");
		fail += check(!rep.contains("realpw") && !rep.contains("dbpw") && !rep.contains("testpw") && !rep.contains("203.0.113.9"), "CS-08 the report has no values");
		fail += check(acc.contains("\"systemId\":\"v1sys\"") && acc.contains("\"ssid\":\"2001\"") && acc.contains("\"ssid\":\"1001\"") && !acc.contains("pw"), "CS-09 accounts for the simulators, no passwords");
		ConfigSnapshot s2 = new ConfigSnapshot();
		s2.simHost = "127.0.0.1";
		s2.smppPort = 27001;
		s2.httpPort = 27080;
		s2.readTarget(tgt);
		s2.allow.add("10.1.2.5");
		fail += check(s2.run(conf, gmms, d.resolve("out2")) == 0, "CS-10 --allow 10.1.2.5: clean (no --env-conf: the environment files left out)");
		try (java.util.stream.Stream<Path> st = Files.walk(d)) {
			st.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
		}
		System.out.println(fail == 0 ? "ALL CHECKS PASSED" : fail + " CHECK(S) FAILED");
		return fail == 0 ? 0 : 1;
	}

	static int check(boolean ok, String what) {
		System.out.println((ok ? "PASS " : "FAIL ") + what);
		return ok ? 0 : 1;
	}
}
