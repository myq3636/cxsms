package replay;

import java.io.*;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.text.SimpleDateFormat;
import java.util.*;

import static replay.Cdr.*;

/**
 * CDR replay, stage 1 (docs/CDR回放对比测试设计.md, docs/CDR回放第一阶段说明.md): reads gateway CDR files, ties the
 * lines of one message together by MsgID and writes a profile of the traffic as Markdown. No phone number and no
 * content goes into the report: countries, lengths, counts only.
 *
 *   java -cp cdr-replay.jar[:libphonenumber.jar] replay.CdrProfile [options] file|dir ...
 *     --from "yyyy-MM-dd HH:mm"  --to "yyyy-MM-dd HH:mm"   messages received (IN_SUBMIT) in this window
 *     --sample N                  keep 1 message in N (by MsgID hash; the same message in every file)
 *     --cm cm.cfg                 names and roles of the ssids
 *     --out report.md             default: stdout
 *     --examples N                N example messages per pattern (ids and ssids only)
 *     --selftest
 * Files: *.cdr.*, also .gz; a directory is read with all its files.
 */
public class CdrProfile {
	/** one CDR line of a message, what the profile needs */
	static final class Event {
		final byte type; final long t; final int rssid, status; final boolean retry, fake;
		Event(byte type, long t, int rssid, int status, boolean retry, boolean fake) {
			this.type = type; this.t = t; this.rssid = rssid; this.status = status; this.retry = retry; this.fake = fake;
		}
	}

	static final class Msg {
		final String id;
		int ossid = -1, sarTotal = 1, textLen = -1, size = -1;
		String ctype, country, senderKind, inModule;
		boolean drWanted, scheduled;
		long inT = -1;
		final ArrayList<Event> events = new ArrayList<>(6);
		final BitSet sarSeqs = new BitSet();
		Msg(String id) { this.id = id; }
	}

	// ---------------- options and state ----------------
	long from = Long.MIN_VALUE, to = Long.MAX_VALUE;
	int sample = 1, examples = 3;
	final Map<Integer, String[]> cm = new HashMap<>(); // ssid -> name, role
	final Map<String, Msg> msgs = new HashMap<>();
	long files, lines, badLines, otherTypes, minT = Long.MAX_VALUE, maxT = Long.MIN_VALUE;
	final TreeMap<String, long[]> lineTypes = new TreeMap<>();
	final List<String> badSamples = new ArrayList<>();
	final Map<String, String> statusNames = new HashMap<>(); // "type/code" -> StatusText column
	Object phoneUtil; Method parse, countryCode, region;
	final Map<String, String> countryCache = new HashMap<>();

	public static void main(String[] a) throws Exception {
		CdrProfile p = new CdrProfile();
		List<String> inputs = new ArrayList<>();
		String out = null;
		for (int i = 0; i < a.length; i++) {
			switch (a[i]) {
			case "--from": p.from = time(a[++i]); break;
			case "--to": p.to = time(a[++i]); break;
			case "--sample": p.sample = Math.max(1, Integer.parseInt(a[++i])); break;
			case "--cm": p.readCm(Paths.get(a[++i])); break;
			case "--out": out = a[++i]; break;
			case "--examples": p.examples = Integer.parseInt(a[++i]); break;
			case "--selftest": System.exit(selftest()); break;
			default: inputs.add(a[i]);
			}
		}
		if (inputs.isEmpty()) {
			System.err.println("usage: replay.CdrProfile [--from t] [--to t] [--sample N] [--cm cm.cfg] [--out f.md] [--examples N] file|dir ...");
			System.exit(2);
		}
		p.initPhone();
		long t0 = System.currentTimeMillis();
		for (String in : inputs) p.read(Paths.get(in));
		String report = p.report(inputs, System.currentTimeMillis() - t0);
		if (out == null) System.out.print(report);
		else Files.write(Paths.get(out), report.getBytes(StandardCharsets.UTF_8));
	}

	// ---------------- reading ----------------
	void read(Path p) throws IOException {
		for (Path f : files(p)) {
			files++;
			try (Reader r = open(f)) {
				CsvReader csv = new CsvReader(r);
				List<String> l;
				while ((l = csv.next()) != null) {
					lines++;
					line(l, f);
				}
			}
		}
	}

	void line(List<String> f, Path file) {
		if (f.size() != COLUMNS) {
			bad(file, "columns " + f.size());
			return;
		}
		String type = f.get(TYPE);
		lineTypes.computeIfAbsent(type, k -> new long[1])[0]++;
		Byte code = type(type);
		if (code == null) {
			otherTypes++;
			return;
		}
		String id = baseId(f.get(MSGID));
		if (id == null) {
			bad(file, "no MsgID");
			return;
		}
		if (sample > 1 && Math.floorMod(id.hashCode(), sample) != 0) return;
		long t = num(f.get(MILLIS), -1);
		if (t > 0) {
			minT = Math.min(minT, t);
			maxT = Math.max(maxT, t);
		}
		int status = (int) num(f.get(STATUS), 0);
		if (f.get(STATUS_TEXT) != null) statusNames.putIfAbsent(code + "/" + status, f.get(STATUS_TEXT));
		Msg m = msgs.computeIfAbsent(id, Msg::new);
		int milter = (int) num(f.get(MILTER), 0);
		m.events.add(new Event(code, t, (int) num(f.get(RSSID), -1), status,
				"1".equals(f.get(RETRY)), (milter & FAKE_DR_BIT) != 0));
		int sarTotal = (int) num(f.get(SAR_TOTAL), 1), sarSeq = (int) num(f.get(SAR_SEQ), 1);
		if (code == OS || code == ISP || code == IS) {
			m.sarTotal = Math.max(m.sarTotal, sarTotal);
			if (sarSeq > 0 && sarSeq < 1000) m.sarSeqs.set(sarSeq);
		}
		if ((code == IS || code == ISP || code == ID || code == IDP) && (m.inT < 0 || (t > 0 && t < m.inT))) {
			m.inT = t;
			m.ossid = (int) num(f.get(OSSID), -1);
			String ct = f.get(CTYPE);
			m.ctype = ct == null ? "NULL" : ct;
			String text = f.get(TEXT);
			m.textLen = text == null ? 0 : Cdr.text(text).length();
			m.size = (int) num(f.get(SIZE), -1);
			m.country = country(f.get(RECIPIENT));
			m.senderKind = senderKind(f.get(SENDER));
			m.drWanted = "1".equals(f.get(DR_WANTED));
			m.scheduled = f.get(SCHEDULE) != null && !"NULL".equals(f.get(SCHEDULE));
			String path = f.get(PATH);
			m.inModule = path == null ? "?" : path.split(":")[0].replaceAll("\\d+$", "");
			if (m.inModule.endsWith("Client")) m.inModule += "（通道发来）";
		}
	}

	void bad(Path file, String why) {
		badLines++;
		if (badSamples.size() < 10) badSamples.add(file.getFileName() + " line " + lines + ": " + why);
	}

	static String senderKind(String s) {
		if (s == null || s.isEmpty() || "NULL".equals(s)) return "空";
		String d = s.startsWith("+") ? s.substring(1) : s;
		if (d.chars().allMatch(Character::isDigit)) return d.length() <= 6 ? "短号码（≤6 位）" : "长号码";
		return "字母数字";
	}

	// ---------------- countries ----------------
	void initPhone() {
		try {
			Class<?> u = Class.forName("com.google.i18n.phonenumbers.PhoneNumberUtil");
			phoneUtil = u.getMethod("getInstance").invoke(null);
			parse = u.getMethod("parse", CharSequence.class, String.class);
			region = u.getMethod("getRegionCodeForCountryCode", int.class);
			countryCode = Class.forName("com.google.i18n.phonenumbers.Phonenumber$PhoneNumber").getMethod("getCountryCode");
		} catch (Throwable e) {
			phoneUtil = null;
		}
	}

	/** "86 CN" with libphonenumber, else the first two digits; numbers stay out of the report */
	String country(String r) {
		if (r == null) return "?";
		String d = r.replaceAll("[^0-9]", "");
		if (d.startsWith("00")) d = d.substring(2);
		if (d.length() < 4) return "?";
		String key = d.substring(0, 4);
		String c = countryCache.get(key);
		if (c == null) {
			c = d.substring(0, 2) + "（前 2 位）";
			if (phoneUtil != null) {
				try {
					Object pn = parse.invoke(phoneUtil, "+" + key + "0000000", "ZZ");
					int cc = (Integer) countryCode.invoke(pn);
					Object rc = region.invoke(phoneUtil, cc);
					c = cc + " " + ("001".equals(rc) ? "非地理号码" : rc);
				} catch (Throwable e) {
					// stays the two digits
				}
			}
			countryCache.put(key, c);
		}
		return c;
	}

	void readCm(Path p) throws IOException {
		String name = null, role = "", ssid = null;
		for (String l : Files.readAllLines(p, StandardCharsets.ISO_8859_1)) {
			l = l.trim();
			if (l.startsWith("[") && l.endsWith("]")) {
				putCm(name, ssid, role);
				name = l.substring(1, l.length() - 1);
				role = "";
				ssid = null;
			} else if (l.startsWith("CCBSSID")) {
				ssid = l.substring(l.indexOf(':') + 1).trim();
			} else if (l.startsWith("Role")) {
				role = l.substring(l.indexOf(':') + 1).trim();
			}
		}
		putCm(name, ssid, role);
	}

	void putCm(String name, String ssid, String role) {
		if (name != null && ssid != null && ssid.matches("\\d+")) cm.put(Integer.parseInt(ssid), new String[] { name, role });
	}

	String status(byte type, String code) {
		String n = statusNames.get(type + "/" + code);
		return n == null ? code : code + " " + n;
	}

	String ssid(int s) {
		String[] n = cm.get(s);
		return n == null ? String.valueOf(s) : s + " " + n[0];
	}

	// ---------------- report ----------------
	static final class Count {
		long n;
		final List<String> ex = new ArrayList<>();
	}

	static <K> void add(Map<K, Count> m, K k, String ex, int max) {
		Count c = m.computeIfAbsent(k, x -> new Count());
		c.n++;
		if (ex != null && c.ex.size() < max) c.ex.add(ex);
	}

	static String pct(long a, long b) {
		return b == 0 ? "—" : String.format("%.1f%%", 100.0 * a / b);
	}

	static String fmt(long t) {
		return t <= 0 || t == Long.MAX_VALUE || t == Long.MIN_VALUE ? "—" : new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date(t));
	}

	static String typeName(byte b) {
		return TYPES[b];
	}

	/** the types in time order, repeats as ×n */
	static String pattern(List<Event> ev) {
		StringBuilder b = new StringBuilder();
		byte last = -1;
		int n = 0;
		for (Event e : ev) {
			if (e.type == last) {
				n++;
				continue;
			}
			if (last >= 0) b.append(typeName(last)).append(n > 1 ? "×" + n : "").append(" → ");
			last = e.type;
			n = 1;
		}
		if (last >= 0) b.append(typeName(last)).append(n > 1 ? "×" + n : "");
		return b.toString();
	}

	static int percentile(List<Long> sorted, double q) {
		if (sorted.isEmpty()) return -1;
		return (int) (long) sorted.get(Math.min(sorted.size() - 1, (int) (q * sorted.size())));
	}

	String report(List<String> inputs, long tookMs) {
		long mt = 0, mo = 0, noStart = 0, outside = 0, drWanted = 0, scheduled = 0, multiPart = 0, fake = 0,
				fakeEarly = 0, withRetry = 0, noChannel = 0, rerouted = 0, noOut = 0, noInDr = 0, twoInDr = 0, blackhole = 0;
		Map<String, Count> patterns = new HashMap<>();
		Map<Integer, Count> customers = new HashMap<>(), attempts = new HashMap<>(), parts = new HashMap<>();
		Map<String, Count> countries = new HashMap<>(), ctypes = new HashMap<>(), senders = new HashMap<>(),
				modules = new HashMap<>(), lengths = new HashMap<>(), moChannels = new HashMap<>();
		Map<Integer, long[]> channels = new HashMap<>(); // MTs, attempts, submit ok, DRs, DR delivered
		Map<String, Count> osStatus = new HashMap<>(), odrStatus = new HashMap<>(), idrStatus = new HashMap<>();
		Map<Integer, Count> custOut = new HashMap<>();
		List<Long> drDelay = new ArrayList<>(), endToEnd = new ArrayList<>();
		TreeMap<Long, long[]> perMinute = new TreeMap<>();
		for (Msg m : msgs.values()) {
			m.events.sort(Comparator.comparingLong(e -> e.t));
			boolean isMo = false, isMt = false;
			for (Event e : m.events) {
				if (e.type == ID || e.type == IDP || e.type == OD) isMo = true;
				if (e.type == IS || e.type == ISP || e.type == OS) isMt = true;
			}
			if (m.inT < 0) {
				noStart++;
				continue;
			}
			if (m.inT < from || m.inT >= to) {
				outside++;
				continue;
			}
			String pat = pattern(m.events);
			add(patterns, pat, m.id, examples);
			perMinute.computeIfAbsent(m.inT / 60000, k -> new long[1])[0]++;
			if (isMo && !isMt) {
				mo++;
				add(moChannels, ssid(m.ossid), null, 0);
				continue;
			}
			mt++;
			add(customers, m.ossid, null, 0);
			add(countries, m.country, null, 0);
			add(ctypes, m.ctype, null, 0);
			add(senders, m.senderKind, null, 0);
			add(modules, m.inModule, null, 0);
			add(lengths, m.textLen < 0 ? "?" : m.textLen <= 70 ? "≤70" : m.textLen <= 160 ? "71～160" : m.textLen <= 320 ? "161～320" : ">320", null, 0);
			add(parts, m.sarTotal, null, 0);
			if (m.sarTotal > 1) multiPart++;
			if (m.drWanted) drWanted++;
			if (m.scheduled) scheduled++;
			int nOut = 0, nIdr = 0;
			Set<Integer> rssids = new LinkedHashSet<>();
			boolean retry = false, isFake = false, unrouted = false;
			long firstOk = -1, firstOdr = -1, firstIdr = -1;
			for (Event e : m.events) {
				if (e.fake) isFake = true;
				switch (e.type) {
				case OS: {
					if (e.rssid <= 0) {
						unrouted = true;
						break;
					}
					nOut++;
					rssids.add(e.rssid);
					if (e.retry) retry = true;
					long[] c = channels.computeIfAbsent(e.rssid, k -> new long[5]);
					c[1]++;
					if (e.status == 0) {
						c[2]++;
						if (firstOk < 0) firstOk = e.t;
					}
					add(osStatus, String.valueOf(e.status), null, 0);
					break;
				}
				case ODR: {
					long[] c = channels.computeIfAbsent(e.rssid, k -> new long[5]);
					c[3]++;
					if (e.status == 10000) c[4]++;
					add(odrStatus, String.valueOf(e.status), null, 0);
					if (firstOdr < 0) firstOdr = e.t;
					break;
				}
				case IDR:
					nIdr++;
					add(idrStatus, String.valueOf(e.status), null, 0);
					if (firstIdr < 0) firstIdr = e.t;
					break;
				default:
				}
			}
			for (int r : rssids) channels.computeIfAbsent(r, k -> new long[5])[0]++;
			add(attempts, Math.min(nOut, 5), null, 0);
			if (nOut == 0) noOut++;
			if (unrouted) noChannel++;
			if (rssids.size() > 1) rerouted++;
			if (retry) withRetry++;
			if (nIdr == 0) noInDr++;
			if (nIdr > 1) twoInDr++;
			if (isFake) fake++;
			if (firstIdr > 0 && (firstOdr < 0 || firstIdr < firstOdr) && nOut > 0) fakeEarly++;
			if (nOut == 0 && nIdr > 0) blackhole++;
			if (firstOk > 0 && firstOdr > 0) drDelay.add(firstOdr - firstOk);
			if (firstIdr > 0) endToEnd.add(firstIdr - m.inT);
			add(custOut, m.ossid, null, 0);
		}
		Collections.sort(drDelay);
		Collections.sort(endToEnd);

		StringBuilder b = new StringBuilder();
		b.append("# CDR 流量画像\n\n");
		b.append("> 生成时间 ").append(fmt(System.currentTimeMillis())).append("，用时 ").append(tookMs / 1000).append(" 秒。")
				.append("工具 `tools/cdr-replay/CdrProfile.java`（CDR 回放第一阶段）。报告里没有号码和内容。\n\n");
		b.append("## 1. 输入\n\n| 项 | 值 |\n| --- | --- |\n");
		b.append("| 输入 | ").append(inputs.size() <= 4 ? String.join("、", inputs)
				: String.join("、", inputs.subList(0, 2)) + " … " + inputs.get(inputs.size() - 1) + "（共 " + inputs.size() + " 个）").append(" |\n");
		b.append("| 文件 | ").append(files).append(" |\n");
		b.append("| CDR 行 | ").append(lines).append("（列数不对或没有 MsgID：").append(badLines).append("；不认识的类型：").append(otherTypes).append("） |\n");
		b.append("| 行的时间范围 | ").append(fmt(minT)).append(" ～ ").append(fmt(maxT)).append(" |\n");
		b.append("| 统计的时间段（按收到消息的时间） | ").append(from == Long.MIN_VALUE ? "全部" : fmt(from) + " ～ " + fmt(to)).append(" |\n");
		b.append("| 抽样 | ").append(sample == 1 ? "全部" : "1/" + sample + "（下面的条数是抽样后的）").append(" |\n");
		b.append("| 号码的国家 | ").append(phoneUtil != null ? "libphonenumber" : "没有 libphonenumber，按前 2 位").append(" |\n");
		b.append("| ssid 名称 | ").append(cm.isEmpty() ? "没有给 cm.cfg" : cm.size() + " 个（cm.cfg）").append(" |\n\n");
		for (String s : badSamples) b.append("- 有问题的行：").append(s).append('\n');
		b.append("\n| CDR 类型 | 行数 |\n| --- | --- |\n");
		for (Map.Entry<String, long[]> e : lineTypes.entrySet()) b.append("| ").append(e.getKey()).append(" | ").append(e.getValue()[0]).append(" |\n");

		long all = mt + mo;
		b.append("\n## 2. 消息\n\n| 项 | 条数 | 占比 |\n| --- | --- | --- |\n");
		row(b, "时间段内的消息", all, all);
		row(b, "MT（客户发来）", mt, all);
		row(b, "MO（通道发来）", mo, all);
		row(b, "只有后半段（收到消息的 CDR 不在这些文件里，不统计）", noStart, noStart + all + outside);
		row(b, "在时间段外（不统计）", outside, noStart + all + outside);
		long peak = 0;
		for (long[] v : perMinute.values()) peak = Math.max(peak, v[0]);
		b.append("\n每分钟消息数：平均 ").append(perMinute.isEmpty() ? 0 : all / perMinute.size()).append("，最高 ").append(peak)
				.append("（").append(perMinute.size()).append(" 个有消息的分钟）。\n");

		b.append("\n## 3. MT 的经历（CDR 类型按时间的顺序）\n\n| 经历 | 条数 | 占比 | 例子（MsgID） |\n| --- | --- | --- | --- |\n");
		patterns.entrySet().stream().sorted((x, y) -> Long.compare(y.getValue().n, x.getValue().n)).limit(30)
				.forEach(e -> b.append("| ").append(e.getKey()).append(" | ").append(e.getValue().n).append(" | ").append(pct(e.getValue().n, all))
						.append(" | ").append(String.join(" ", e.getValue().ex)).append(" |\n"));
		if (patterns.size() > 30) b.append("\n另有 ").append(patterns.size() - 30).append(" 种较少的经历。\n");

		b.append("\n## 4. MT 的特点\n\n| 项 | 条数 | 占比 |\n| --- | --- | --- |\n");
		row(b, "要 DR", drWanted, mt);
		row(b, "定时发送", scheduled, mt);
		row(b, "长短信（多段）", multiPart, mt);
		row(b, "没有外发到通道（拒绝、没有路由等）", noOut, mt);
		row(b, "其中有通道为 0 的 OUT_SUBMIT（没有路由到通道就失败，不算外发）", noChannel, mt);
		row(b, "外发 2 次以上", mt - countOf(attempts, 0) - countOf(attempts, 1), mt);
		row(b, "换过通道（改道、备份路由）", rerouted, mt);
		row(b, "有重试标志", withRetry, mt);
		row(b, "客户没收到 DR", noInDr, mt);
		row(b, "客户收到 2 条以上 DR", twoInDr, mt);
		row(b, "假 DR 标志（MilterActionCode 第 15 位）", fake, mt);
		row(b, "客户 DR 早于通道 DR（或没有通道 DR）而且外发过", fakeEarly, mt);
		row(b, "没有外发但客户收到 DR", blackhole, mt);
		table(b, "外发次数", "次数", attempts, mt, k -> k >= 5 ? "5 次以上" : k + " 次", 10);
		table(b, "段数", "段数", parts, mt, String::valueOf, 10);
		table(b, "编码（ContentType）", "编码", ctypes, mt, k -> k, 10);
		table(b, "内容长度（字符）", "长度", lengths, mt, k -> k, 10);
		table(b, "发送方", "类型", senders, mt, k -> k, 10);
		table(b, "接入的模块", "模块", modules, mt, k -> k, 10);
		table(b, "接收号码的国家", "国家码", countries, mt, k -> k, 30);

		b.append("\n## 5. 客户\n\n共 ").append(customers.size()).append(" 个客户发了 MT。\n");
		table(b, "MT 最多的客户", "客户", customers, mt, this::ssid, 30);

		b.append("\n## 6. 通道\n\n共 ").append(channels.size()).append(" 个通道外发过。\n\n| 通道 | MT | 外发次数 | submit 成功率 | 通道 DR | DR 是 DELIVERED |\n| --- | --- | --- | --- | --- | --- |\n");
		channels.entrySet().stream().sorted((x, y) -> Long.compare(y.getValue()[1], x.getValue()[1])).limit(30)
				.forEach(e -> {
					long[] c = e.getValue();
					b.append("| ").append(ssid(e.getKey())).append(" | ").append(c[0]).append(" | ").append(c[1]).append(" | ")
							.append(pct(c[2], c[1])).append(" | ").append(c[3]).append(" | ").append(pct(c[4], c[3])).append(" |\n");
				});
		if (!moChannels.isEmpty()) table(b, "发 MO 的通道", "通道", moChannels, mo, k -> k, 20);

		b.append("\n## 7. 状态码\n");
		table(b, "外发（OUT_SUBMIT，不含通道 0）", "状态码", osStatus, sum(osStatus), k -> status(OS, k), 20);
		table(b, "通道 DR（OUT_DELI_REP）", "状态码", odrStatus, sum(odrStatus), k -> status(ODR, k), 20);
		table(b, "给客户的 DR（IN_DELI_REP）", "状态码", idrStatus, sum(idrStatus), k -> status(IDR, k), 20);

		b.append("\n## 8. 时间\n\n| 项 | 条数 | 中位数 | 90% | 99% | 最长 |\n| --- | --- | --- | --- | --- | --- |\n");
		timeRow(b, "外发成功到通道 DR", drDelay);
		timeRow(b, "收到消息到客户收到 DR", endToEnd);
		b.append("\n回放第一轮按原来的节奏要等的时间，至少是时间段的长度加上“收到消息到客户收到 DR”的最长时间。\n");
		return b.toString();
	}

	static long sum(Map<String, Count> m) {
		long s = 0;
		for (Count c : m.values()) s += c.n;
		return s;
	}

	static long countOf(Map<Integer, Count> m, int k) {
		Count c = m.get(k);
		return c == null ? 0 : c.n;
	}

	static void row(StringBuilder b, String what, long n, long of) {
		b.append("| ").append(what).append(" | ").append(n).append(" | ").append(pct(n, of)).append(" |\n");
	}

	static void timeRow(StringBuilder b, String what, List<Long> l) {
		b.append("| ").append(what).append(" | ").append(l.size()).append(" | ").append(sec(percentile(l, 0.5))).append(" | ")
				.append(sec(percentile(l, 0.9))).append(" | ").append(sec(percentile(l, 0.99))).append(" | ")
				.append(sec(l.isEmpty() ? -1 : (int) (long) l.get(l.size() - 1))).append(" |\n");
	}

	static String sec(int ms) {
		return ms < 0 ? "—" : String.format("%.1f 秒", ms / 1000.0);
	}

	static <K> void table(StringBuilder b, String title, String col, Map<K, Count> m, long of,
			java.util.function.Function<K, String> name, int limit) {
		b.append("\n**").append(title).append("**\n\n| ").append(col).append(" | 条数 | 占比 |\n| --- | --- | --- |\n");
		m.entrySet().stream().sorted((x, y) -> Long.compare(y.getValue().n, x.getValue().n)).limit(limit)
				.forEach(e -> b.append("| ").append(name.apply(e.getKey())).append(" | ").append(e.getValue().n).append(" | ")
						.append(pct(e.getValue().n, of)).append(" |\n"));
		if (m.size() > limit) b.append("| 其他 ").append(m.size() - limit).append(" 种 | | |\n");
	}

	// ---------------- self test ----------------
	static int selftest() throws Exception {
		int fail = 0;
		String data = Cdr.line("IN_SUBMIT", "20005_1", 1001, 0, 0, "a, \"quoted\"\nsecond line", 1000, 0, 0)
				+ Cdr.line("OUT_SUBMIT", "20005_1", 1001, 2001, 2500, "x", 1100, 0, 0)
				+ Cdr.line("OUT_SUBMIT", "20005_1-2002", 1001, 2002, 0, "x", 1200, 0, 1)
				+ Cdr.line("OUT_DELI_REP", "20005_1-2002", 1001, 2002, 10000, "x", 4200, 0, 0)
				+ Cdr.line("IN_DELI_REP", "20005_1", 1001, 2002, 10000, "x", 4300, 0, 0)
				+ "\n"
				+ Cdr.line("IN_SUBMIT", "20005_2", 1001, 0, 0, "b", 2000, 0, 0)
				+ Cdr.line("IN_DELI_REP", "20005_2", 1001, 2001, 10000, "x", 2100, FAKE_DR_BIT, 0)
				+ Cdr.line("OUT_SUBMIT", "20005_2", 1001, 2001, 0, "x", 2050, FAKE_DR_BIT, 0)
				+ "0,OUT_SUBMIT,too,few\n";
		Path tmp = Files.createTempFile("cdrprofile", ".cdr.1");
		Files.write(tmp, data.getBytes(StandardCharsets.UTF_8));
		CdrProfile p = new CdrProfile();
		p.read(tmp);
		Files.delete(tmp);
		Msg m1 = p.msgs.get("20005_1"), m2 = p.msgs.get("20005_2");
		fail += check(p.lines == 9 && p.badLines == 1, "CP-01 9 records (the content with a comma, quotes and a newline is one), 1 bad: " + p.lines + ", " + p.badLines);
		fail += check(m1 != null && m1.events.size() == 5, "CP-02 \"-2002\" of the backup route belongs to 20005_1");
		fail += check(m1 != null && m1.textLen == "a, \"quoted\"\nsecond line".length(), "CP-03 the content read whole");
		String rep = p.report(Collections.singletonList("selftest"), 0);
		fail += check(rep.contains("IN_SUBMIT → OUT_SUBMIT×2 → OUT_DELI_REP → IN_DELI_REP | 1 "), "CP-04 pattern of 20005_1");
		fail += check(rep.contains("IN_SUBMIT → OUT_SUBMIT → IN_DELI_REP | 1 "), "CP-05 pattern of 20005_2 by time, not by line order");
		fail += check(rep.contains("| 换过通道（改道、备份路由） | 1 |") && rep.contains("| 有重试标志 | 1 |"), "CP-06 reroute and retry");
		fail += check(rep.contains("| 假 DR 标志（MilterActionCode 第 15 位） | 1 |"), "CP-07 fake DR bit");
		fail += check(!rep.contains("8613812345678") && !rep.contains("quoted") && !rep.contains("Brand"), "CP-08 no number, content or sender in the report");
		fail += check(baseId("20005_1-2002").equals("20005_1") && baseId("20005_1").equals("20005_1"), "CP-09 MsgID suffix");
		System.out.println(fail == 0 ? "ALL CHECKS PASSED" : fail + " CHECK(S) FAILED");
		return fail == 0 ? 0 : 1;
	}

	static int check(boolean ok, String what) {
		System.out.println((ok ? "PASS " : "FAIL ") + what);
		return ok ? 0 : 1;
	}
}
