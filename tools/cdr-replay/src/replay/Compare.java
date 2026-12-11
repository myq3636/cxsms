package replay;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.text.SimpleDateFormat;
import java.util.*;

import static replay.Cdr.*;

/**
 * CDR replay, stage 5 (docs/CDR回放第五阶段说明.md): compares two replays of the same data, message by message (the
 * replay id), from what the simulators saw (run.jsonl) and what the gateway wrote (its CDRs, joined by the id the
 * Server gave the customer = the InMsgID column). With a third run of the base version (--noise) the differences of
 * the replay itself are found first; with --rules the intended changes are marked expected. Writes report.md and
 * diffs.csv; numbers stay masked, content only as a hash.
 *
 *   java -cp cdr-replay.jar replay.Compare --base runs/A1 --cand runs/B1 [--noise runs/A2] [--rules expected.txt] --out dir
 *     a run directory: run/run.jsonl (or run.jsonl), cdr/ and log/ (optional); --base-cdr / --cand-cdr / --noise-cdr: CDRs elsewhere
 */
public class Compare {
	/** the fields of a message, the severity of a difference */
	static final LinkedHashMap<String, String> FIELDS = new LinkedHashMap<>();
	static {
		for (String f : new String[] { "skipped", "resp", "pattern", "route", "unrouted", "outFrom", "outTo", "outText", "ctype", "segments", "inDr", "custDr" })
			FIELDS.put(f, "高");
		for (String f : new String[] { "vendorDr", "fakeDr", "retry", "priority", "operators" }) FIELDS.put(f, "中");
		for (String f : new String[] { "vendorMatch", "drDelay" }) FIELDS.put(f, "低");
	}
	static final Map<String, String> FIELD_NAMES = new HashMap<>();
	static {
		String[] n = { "skipped", "没有发（原因）", "resp", "网关回客户的 submit_sm_resp", "pattern", "经历（CDR 类型的顺序）", "route", "外发的通道和状态（按次）",
				"unrouted", "没有路由到通道的失败", "outFrom", "外发的发送方", "outTo", "外发的号码", "outText", "外发的内容（哈希、长度）", "ctype", "外发的编码",
				"segments", "外发的段数", "inDr", "给客户的 DR（CDR）", "custDr", "客户收到的 DR（回执 stat）", "vendorDr", "通道 DR（CDR）", "fakeDr", "假 DR 标志",
				"retry", "重试标志", "priority", "优先级", "operators", "运营商", "vendorMatch", "通道模拟器的对应", "drDelay", "客户收到 DR 的时间" };
		for (int i = 0; i < n.length; i += 2) FIELD_NAMES.put(n[i], n[i + 1]);
	}

	/** one replay: the results and the CDRs */
	static final class Run {
		final String label;
		final Map<String, Map<String, Object>> results = new LinkedHashMap<>();
		Map<String, Object> runHeader;
		final Map<String, List<String[]>> byMsgId = new HashMap<>();
		final Map<String, String> msgIdByIn = new HashMap<>();
		final Map<String, long[]> logLines = new HashMap<>();
		long cdrLines;

		Run(String label) {
			this.label = label;
		}
	}

	@SuppressWarnings("unchecked")
	static Run load(String label, Path dir, Path cdr) throws IOException {
		Run r = new Run(label);
		Path rj = Files.exists(dir.resolve("run/run.jsonl")) ? dir.resolve("run/run.jsonl") : dir.resolve("run.jsonl");
		try (BufferedReader br = Files.newBufferedReader(rj, StandardCharsets.UTF_8)) {
			String l;
			while ((l = br.readLine()) != null) {
				if (l.trim().isEmpty()) continue;
				Map<String, Object> x = (Map<String, Object>) Json.parse(l);
				if ("result".equals(x.get("kind"))) r.results.put((String) x.get("id"), x);
				else if ("run".equals(x.get("kind"))) r.runHeader = x;
			}
		}
		Path c = cdr != null ? cdr : dir.resolve("cdr");
		if (Files.isDirectory(c)) {
			List<Path> files = new ArrayList<>();
			try (java.util.stream.Stream<Path> st = Files.walk(c)) {
				st.filter(Files::isRegularFile).filter(p -> p.getFileName().toString().contains(".cdr")).sorted().forEach(files::add);
			}
			for (Path f : files) {
				try (Reader rd = open(f)) {
					CsvReader csv = new CsvReader(rd);
					List<String> l;
					while ((l = csv.next()) != null) {
						if (l.size() != COLUMNS || type(l.get(TYPE)) == null) continue;
						String id = baseId(l.get(MSGID));
						if (id == null) continue;
						r.cdrLines++;
						r.byMsgId.computeIfAbsent(id, k -> new ArrayList<>()).add(l.toArray(new String[0]));
						String in = l.get(IN_MSGID);
						if (in != null && !in.isEmpty()) r.msgIdByIn.putIfAbsent(in, id);
					}
				}
			}
		}
		Path log = dir.resolve("log");
		if (Files.isDirectory(log)) {
			try (java.util.stream.Stream<Path> st = Files.list(log)) {
				for (Path f : (Iterable<Path>) st.filter(p -> p.toString().endsWith(".log") || p.toString().endsWith(".out")).sorted()::iterator) {
					String module = f.getFileName().toString().replaceAll("\\..*$", "");
					try (BufferedReader br = Files.newBufferedReader(f, StandardCharsets.ISO_8859_1)) {
						String l;
						while ((l = br.readLine()) != null) {
							if (!l.startsWith("ERROR ") && !l.startsWith("WARN ")) continue;
							r.logLines.computeIfAbsent(module + " " + normLog(l), k -> new long[1])[0]++;
						}
					}
				}
			}
		}
		return r;
	}

	/** a log line without its time, thread and numbers: "ERROR load customer failed, shortName=N" */
	static String normLog(String l) {
		String[] p = l.split("\\s+", 5); // LEVEL yyMMdd HH:mm:ss,SSS thread message
		String msg = p.length >= 5 ? p[4] : l;
		msg = msg.replaceAll("[0-9a-fA-F]{8,}", "X").replaceAll("\\d+", "N");
		return (p[0] + " " + msg).substring(0, Math.min(180, p[0].length() + 1 + msg.length()));
	}

	// ---------------- the view of a message ----------------
	static final class View {
		final Map<String, String> f = new LinkedHashMap<>();
		int cust;
		long drDelayMs = -1;
		String firstChannel = "";
	}

	@SuppressWarnings("unchecked")
	static View view(Run run, Map<String, Object> res) {
		View v = new View();
		v.cust = ((Number) res.get("cust")).intValue();
		String skipped = (String) res.get("skipped");
		v.f.put("skipped", skipped == null ? "" : skipped.replaceAll("\\d+", "N"));
		v.f.put("resp", String.valueOf(res.get("resp")));
		List<Map<String, Object>> vendor = (List<Map<String, Object>>) res.get("vendor");
		List<String> matches = new ArrayList<>();
		if (vendor != null) for (Map<String, Object> e : vendor) matches.add((String) e.get("match"));
		v.f.put("vendorMatch", matches.toString());
		List<Map<String, Object>> drs = (List<Map<String, Object>>) res.get("drs");
		List<String> stats = new ArrayList<>();
		if (drs != null) for (Map<String, Object> d : drs) stats.add(String.valueOf(d.get("stat")));
		Collections.sort(stats);
		v.f.put("custDr", stats.toString());
		Object sent = res.get("sentAtMs");
		if (drs != null && !drs.isEmpty() && sent != null) v.drDelayMs = ((Number) drs.get(0).get("atMs")).longValue() - ((Number) sent).longValue();
		// the CDRs: the InMsgIDs the customer got -> MsgIDs -> every line of them
		Set<String> ids = new LinkedHashSet<>();
		List<Object> gw = (List<Object>) res.get("gwIds");
		if (gw != null) for (Object g : gw) {
			String m = run.msgIdByIn.get(String.valueOf(g));
			if (m != null) ids.add(m);
			if (run.byMsgId.containsKey(String.valueOf(g))) ids.add(String.valueOf(g));
		}
		List<String[]> ls = new ArrayList<>();
		for (String id : ids) ls.addAll(run.byMsgId.get(id));
		ls.sort(Comparator.comparingLong(l -> num(l[MILLIS], 0)));
		StringBuilder pattern = new StringBuilder();
		String last = null;
		int n = 0;
		List<String> route = new ArrayList<>(), unrouted = new ArrayList<>(), vdr = new ArrayList<>(), idr = new ArrayList<>();
		Set<String> outFrom = new TreeSet<>(), outTo = new TreeSet<>(), outText = new TreeSet<>(), ctype = new TreeSet<>(), segs = new TreeSet<>(), ops = new TreeSet<>();
		boolean fake = false, retry = false;
		String priority = "";
		for (String[] l : ls) {
			if (l[TYPE].equals(last)) n++;
			else {
				if (last != null) pattern.append(last).append(n > 1 ? "×" + n : "").append(" → ");
				last = l[TYPE];
				n = 1;
			}
			byte c = type(l[TYPE]);
			if ((num(l[MILTER], 0) & FAKE_DR_BIT) != 0) fake = true;
			if (c == IS) {
				priority = String.valueOf(l[PRIORITY]);
				ops.add(l[OOPERATOR] + "/" + l[ROPERATOR]);
			} else if (c == OS) {
				long rssid = num(l[RSSID], -1);
				if (rssid <= 0) {
					unrouted.add(String.valueOf(num(l[STATUS], 0)));
					continue;
				}
				route.add(rssid + ":" + num(l[STATUS], 0) + (num(l[SAR_TOTAL], 1) > 1 ? "#" + num(l[SAR_SEQ], 1) : ""));
				if (v.firstChannel.isEmpty()) v.firstChannel = String.valueOf(rssid);
				if ("1".equals(l[RETRY])) retry = true;
				outFrom.add(String.valueOf(l[SENDER]));
				outTo.add(String.valueOf(l[RECIPIENT]));
				String t = Cdr.text(l[TEXT]);
				outText.add(t == null ? "null" : Integer.toHexString(t.hashCode()) + "/" + t.length());
				ctype.add(String.valueOf(l[CTYPE]));
				segs.add(String.valueOf(num(l[SAR_TOTAL], 1)));
			} else if (c == ODR) vdr.add(String.valueOf(num(l[STATUS], 0)));
			else if (c == IDR) idr.add(String.valueOf(num(l[STATUS], 0)));
		}
		if (last != null) pattern.append(last).append(n > 1 ? "×" + n : "");
		Collections.sort(idr);
		Collections.sort(vdr);
		v.f.put("pattern", pattern.toString());
		v.f.put("route", String.join(" > ", route));
		v.f.put("unrouted", unrouted.toString());
		v.f.put("outFrom", outFrom.toString());
		v.f.put("outTo", outTo.toString());
		v.f.put("outText", outText.toString());
		v.f.put("ctype", ctype.toString());
		v.f.put("segments", segs.toString());
		v.f.put("inDr", idr.toString());
		v.f.put("vendorDr", vdr.toString());
		v.f.put("fakeDr", String.valueOf(fake));
		v.f.put("retry", String.valueOf(retry));
		v.f.put("priority", priority);
		v.f.put("operators", ops.toString());
		v.f.put("drDelay", ""); // compared apart, with a tolerance
		return v;
	}

	/** the DR times differ: more than 5 s and more than half */
	static boolean delayDiffers(long a, long b) {
		if (a < 0 || b < 0) return a >= 0 != b >= 0;
		long d = Math.abs(a - b);
		return d > 5000 && d > Math.max(a, b) / 2;
	}

	// ---------------- differences ----------------
	static final class Diff {
		final String id, field, base, cand;
		final int cust;
		String cls = "未预期", reason = "";

		Diff(String id, int cust, String field, String base, String cand) {
			this.id = id;
			this.cust = cust;
			this.field = field;
			this.base = base;
			this.cand = cand;
		}

		String severity() {
			return FIELDS.get(field);
		}
	}

	static List<Diff> diff(Run a, Run b, Map<String, View> va, Map<String, View> vb) {
		List<Diff> out = new ArrayList<>();
		for (String id : a.results.keySet()) {
			View x = va.get(id), y = vb.get(id);
			if (y == null) continue;
			for (String f : FIELDS.keySet()) {
				if ("drDelay".equals(f)) {
					if (delayDiffers(x.drDelayMs, y.drDelayMs)) out.add(new Diff(id, x.cust, f, x.drDelayMs + " ms", y.drDelayMs + " ms"));
					continue;
				}
				String p = x.f.getOrDefault(f, ""), q = y.f.getOrDefault(f, "");
				if (!p.equals(q)) out.add(new Diff(id, x.cust, f, p, q));
			}
		}
		return out;
	}

	static Map<String, View> views(Run r) {
		Map<String, View> m = new LinkedHashMap<>();
		for (Map.Entry<String, Map<String, Object>> e : r.results.entrySet()) m.put(e.getKey(), view(r, e.getValue()));
		return m;
	}

	// ---------------- expected differences ----------------
	/** "cust=1001 field=inDr channel=81 | reason": every condition must hold; field may end with * */
	static final class Rule {
		final Map<String, String> cond = new LinkedHashMap<>();
		String reason = "", text;

		boolean matches(Diff d, View vb, View vc) {
			for (Map.Entry<String, String> c : cond.entrySet()) {
				String k = c.getKey(), v = c.getValue();
				if (k.equals("cust") && !v.equals(String.valueOf(d.cust))) return false;
				if (k.equals("field") && !(v.endsWith("*") ? d.field.startsWith(v.substring(0, v.length() - 1)) : d.field.equals(v))) return false;
				if (k.equals("channel")) {
					String r = (vb == null ? "" : vb.f.get("route")) + " " + (vc == null ? "" : vc.f.get("route"));
					if (!(" " + r).contains(" " + v + ":")) return false;
				}
				if (k.equals("id") && !v.equals(d.id)) return false;
			}
			return true;
		}
	}

	static List<Rule> rules(Path p) throws IOException {
		List<Rule> l = new ArrayList<>();
		if (p == null) return l;
		for (String s : Files.readAllLines(p, StandardCharsets.UTF_8)) {
			String t = s.trim();
			if (t.isEmpty() || t.startsWith("#")) continue;
			Rule r = new Rule();
			r.text = t;
			int bar = t.indexOf('|');
			if (bar >= 0) {
				r.reason = t.substring(bar + 1).trim();
				t = t.substring(0, bar).trim();
			}
			for (String c : t.split("\\s+")) {
				int eq = c.indexOf('=');
				if (eq > 0) r.cond.put(c.substring(0, eq), c.substring(eq + 1));
			}
			l.add(r);
		}
		return l;
	}

	// ---------------- main ----------------
	public static void main(String[] a) throws Exception {
		Path base = null, cand = null, noise = null, baseCdr = null, candCdr = null, noiseCdr = null, rulesFile = null, out = null;
		for (int i = 0; i < a.length; i++) {
			switch (a[i]) {
			case "--base": base = Paths.get(a[++i]); break;
			case "--cand": cand = Paths.get(a[++i]); break;
			case "--noise": noise = Paths.get(a[++i]); break;
			case "--base-cdr": baseCdr = Paths.get(a[++i]); break;
			case "--cand-cdr": candCdr = Paths.get(a[++i]); break;
			case "--noise-cdr": noiseCdr = Paths.get(a[++i]); break;
			case "--rules": rulesFile = Paths.get(a[++i]); break;
			case "--out": out = Paths.get(a[++i]); break;
			case "--selftest": System.exit(selftest()); break;
			default: System.err.println("unknown: " + a[i]); System.exit(2);
			}
		}
		if (base == null || cand == null || out == null) {
			System.err.println("usage: replay.Compare --base runs/A1 --cand runs/B1 [--noise runs/A2] [--rules expected.txt] [--base-cdr d] [--cand-cdr d] [--noise-cdr d] --out dir");
			System.exit(2);
		}
		Result r = compare(load(label(base), base, baseCdr), load(label(cand), cand, candCdr),
				noise == null ? null : load(label(noise), noise, noiseCdr), rules(rulesFile));
		Files.createDirectories(out);
		r.write(out);
		System.err.println(r.oneLine() + "; " + out.resolve("report.md"));
	}

	static String label(Path p) {
		return p.toAbsolutePath().normalize().getFileName().toString();
	}

	static final class Result {
		Run base, cand, noise;
		Map<String, View> vb, vc;
		List<Diff> diffs, noiseDiffs = new ArrayList<>();
		List<Rule> rules;
		int compared, onlyBase, onlyCand, same;

		String oneLine() {
			long unexpected = diffs.stream().filter(d -> d.cls.equals("未预期")).map(d -> d.id).distinct().count();
			return String.format("compared %d messages: %d the same, %d with unexpected differences (%d differences: %s)", compared, same, unexpected,
					diffs.size(), counts());
		}

		Map<String, Long> counts() {
			Map<String, Long> m = new TreeMap<>();
			for (Diff d : diffs) m.merge(d.cls, 1L, Long::sum);
			return m;
		}

		void write(Path out) throws IOException {
			try (Writer w = Files.newBufferedWriter(out.resolve("diffs.csv"), StandardCharsets.UTF_8)) {
				w.write("class,severity,field,id,cust," + base.label + "," + cand.label + ",reason\n");
				List<Diff> sorted = new ArrayList<>(diffs);
				sorted.sort(Comparator.comparing((Diff d) -> d.cls.equals("未预期") ? 0 : d.cls.equals("可能是噪声") ? 1 : d.cls.equals("噪声") ? 2 : 3)
						.thenComparing(d -> "高中低".indexOf(d.severity())).thenComparing(d -> d.field).thenComparing(d -> d.id));
				for (Diff d : sorted) w.write(String.join(",", d.cls, d.severity(), d.field, d.id, String.valueOf(d.cust), csv(d.base), csv(d.cand), csv(d.reason)) + "\n");
			}
			Files.write(out.resolve("report.md"), report().getBytes(StandardCharsets.UTF_8));
		}

		String report() {
			StringBuilder b = new StringBuilder("# 回放对比报告\n\n");
			b.append("> 生成时间 ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date()))
					.append("。工具 `tools/cdr-replay` 的 `replay.Compare`（《CDR回放第五阶段说明》）。号码是脱敏后的，内容只有哈希和长度。\n\n");
			b.append("## 1. 概况\n\n| 项 | ").append(base.label).append("（基线） | ").append(cand.label).append("（候选） |")
					.append(noise == null ? "" : " " + noise.label + "（噪声） |").append("\n| --- | --- | --- |").append(noise == null ? "" : " --- |").append('\n');
			b.append("| 回放结果的消息 | ").append(base.results.size()).append(" | ").append(cand.results.size()).append(" |").append(noise == null ? "" : " " + noise.results.size() + " |").append('\n');
			b.append("| CDR 行 | ").append(base.cdrLines).append(" | ").append(cand.cdrLines).append(" |").append(noise == null ? "" : " " + noise.cdrLines + " |").append('\n');
			b.append("| 开始 | ").append(started(base)).append(" | ").append(started(cand)).append(" |").append(noise == null ? "" : " " + started(noise) + " |").append("\n\n");
			b.append("对比 ").append(compared).append(" 条（只在基线：").append(onlyBase).append("，只在候选：").append(onlyCand).append("）。**完全相同 ").append(same)
					.append(" 条（").append(pct(same, compared)).append("）**。\n\n");
			Map<String, Long> cm = counts();
			b.append("| 差异的分类 | 处数 | 消息数 |\n| --- | --- | --- |\n");
			for (String c : new String[] { "未预期", "可能是噪声", "噪声", "预期内" }) {
				long msgs = diffs.stream().filter(d -> d.cls.equals(c)).map(d -> d.id).distinct().count();
				b.append("| ").append(c).append(" | ").append(cm.getOrDefault(c, 0L)).append(" | ").append(msgs).append(" |\n");
			}
			b.append("\n- **未预期**：要看的。\n- **噪声**：同一条消息的同一项，基线自己跑两次（基线对噪声）也不同。\n- **可能是噪声**：这条消息在基线对噪声里相同，但同一客户的同一项、同样的变化（基线的值 → 候选的值）在基线对噪声里出现过（比如按比例分流的客户，81 → 82）。\n- **预期内**：符合 `--rules` 的规则（新版本有意的改动）。\n");

			b.append("\n## 2. 回放自身的噪声（").append(base.label).append(" 对 ").append(noise == null ? "—" : noise.label).append("）\n\n");
			if (noise == null) b.append("没有给 `--noise`（基线版本的第二次回放）。差异里可能有回放本身造成的（随机分流、时间），没法分开。\n");
			else {
				long nm = noiseDiffs.stream().map(d -> d.id).distinct().count();
				b.append("基线版本两次回放，").append(nm).append(" 条消息有不同（").append(pct(nm, compared)).append("），").append(noiseDiffs.size()).append(" 处：\n\n");
				fieldTable(b, noiseDiffs, 20);
			}

			b.append("\n## 3. 未预期的差异（").append(base.label).append(" 对 ").append(cand.label).append("）\n");
			List<Diff> un = new ArrayList<>();
			for (Diff d : diffs) if (d.cls.equals("未预期")) un.add(d);
			if (un.isEmpty()) b.append("\n**没有未预期的差异。**\n");
			else {
				b.append("\n**按项**\n\n");
				fieldTable(b, un, 30);
				b.append("\n**按客户**\n\n| 客户 | 处数 | 消息数 |\n| --- | --- | --- |\n");
				Map<Integer, long[]> byCust = new TreeMap<>();
				Map<Integer, Set<String>> msgs = new HashMap<>();
				for (Diff d : un) {
					byCust.computeIfAbsent(d.cust, k -> new long[1])[0]++;
					msgs.computeIfAbsent(d.cust, k -> new HashSet<>()).add(d.id);
				}
				byCust.entrySet().stream().sorted((x, y) -> Long.compare(y.getValue()[0], x.getValue()[0])).limit(30)
						.forEach(e -> b.append("| ").append(e.getKey()).append(" | ").append(e.getValue()[0]).append(" | ").append(msgs.get(e.getKey()).size()).append(" |\n"));
				b.append("\n**例子**（每项最多 5 条）\n");
				Map<String, Integer> shown = new HashMap<>();
				for (Diff d : un) {
					if (shown.merge(d.field, 1, Integer::sum) > 5) continue;
					b.append("\n- `").append(d.id).append("` 客户 ").append(d.cust).append("，").append(FIELD_NAMES.get(d.field)).append("：")
							.append(base.label).append(" `").append(cut(d.base)).append("`，").append(cand.label).append(" `").append(cut(d.cand)).append("`\n");
					View x = vb.get(d.id), y = vc.get(d.id);
					b.append("  - 经历：").append(base.label).append(" `").append(cut(x.f.get("pattern"))).append("`；").append(cand.label).append(" `").append(cut(y.f.get("pattern"))).append("`\n");
					b.append("  - 外发：").append(base.label).append(" `").append(cut(x.f.get("route"))).append("`；").append(cand.label).append(" `").append(cut(y.f.get("route"))).append("`\n");
				}
			}

			b.append("\n## 4. 首个外发通道的分布（按客户，差 10 个百分点以上、20 条以上的客户）\n\n");
			b.append("按比例分流时，逐条的通道可能不同，比例应该相近。\n\n| 客户 | 通道 | ").append(base.label).append(" | ").append(cand.label).append(" |\n| --- | --- | --- | --- |\n");
			int rows = 0;
			Map<Integer, Map<String, int[]>> dist = new TreeMap<>();
			for (Map.Entry<String, View> e : vb.entrySet()) {
				View y = vc.get(e.getKey());
				if (y == null) continue;
				Map<String, int[]> m = dist.computeIfAbsent(e.getValue().cust, k -> new TreeMap<>());
				m.computeIfAbsent(e.getValue().firstChannel, k -> new int[2])[0]++;
				m.computeIfAbsent(y.firstChannel, k -> new int[2])[1]++;
			}
			for (Map.Entry<Integer, Map<String, int[]>> e : dist.entrySet()) {
				int na = 0, nb = 0;
				for (int[] c : e.getValue().values()) { na += c[0]; nb += c[1]; }
				if (na < 20) continue;
				for (Map.Entry<String, int[]> c : e.getValue().entrySet()) {
					double pa = 100.0 * c.getValue()[0] / na, pb = 100.0 * c.getValue()[1] / Math.max(1, nb);
					if (Math.abs(pa - pb) >= 10) {
						b.append(String.format("| %d | %s | %.1f%% | %.1f%% |%n", e.getKey(), c.getKey().isEmpty() ? "（没有外发）" : c.getKey(), pa, pb));
						rows++;
					}
				}
			}
			if (rows == 0) b.append("| — | 没有 | | |\n");

			b.append("\n## 5. 日志：候选里新出现或明显变多的 ERROR、WARN\n\n");
			if (base.logLines.isEmpty() && cand.logLines.isEmpty()) b.append("两次都没有 `log/` 目录。\n");
			else {
				b.append("| 模块和内容（数字换成 N） | ").append(base.label).append(" | ").append(cand.label).append(" |\n| --- | --- | --- |\n");
				int lrows = 0;
				List<Map.Entry<String, long[]>> ls = new ArrayList<>(cand.logLines.entrySet());
				ls.sort((x, y) -> Long.compare(y.getValue()[0], x.getValue()[0]));
				for (Map.Entry<String, long[]> e : ls) {
					long[] bv = base.logLines.get(e.getKey());
					long bn = bv == null ? 0 : bv[0], cn = e.getValue()[0];
					if (bn == 0 || cn >= 2 * bn + 10) {
						b.append("| ").append(e.getKey().replace("|", "\\|")).append(" | ").append(bn).append(" | ").append(cn).append(" |\n");
						if (++lrows >= 30) break;
					}
				}
				if (lrows == 0) b.append("| 没有 | | |\n");
			}

			b.append("\n## 6. 客户收到 DR 的时间\n\n| 次 | 条数 | 中位数 | 90% | 99% |\n| --- | --- | --- | --- | --- |\n");
			timeRow(b, base.label, vb);
			timeRow(b, cand.label, vc);

			b.append("\n## 7. 预期内的差异（规则）\n\n");
			if (rules.isEmpty()) b.append("没有给 `--rules`。\n");
			else {
				b.append("| 规则 | 符合的处数 |\n| --- | --- |\n");
				for (Rule r : rules) b.append("| `").append(r.text.replace("|", "\\|")).append("` | ").append(diffs.stream().filter(d -> d.reason.equals(r.reason) && d.cls.equals("预期内")).count()).append(" |\n");
			}
			b.append("\n全部差异的明细：`diffs.csv`（未预期的在前）。\n");
			return b.toString();
		}

		void fieldTable(StringBuilder b, List<Diff> l, int limit) {
			Map<String, long[]> m = new LinkedHashMap<>();
			for (String f : FIELDS.keySet()) m.put(f, new long[2]);
			Map<String, Set<String>> ids = new HashMap<>();
			for (Diff d : l) {
				m.get(d.field)[0]++;
				ids.computeIfAbsent(d.field, k -> new HashSet<>()).add(d.id);
			}
			b.append("| 项 | 严重程度 | 处数 |\n| --- | --- | --- |\n");
			int rows = 0;
			for (Map.Entry<String, long[]> e : m.entrySet()) {
				if (e.getValue()[0] == 0) continue;
				b.append("| ").append(FIELD_NAMES.get(e.getKey())).append("（`").append(e.getKey()).append("`） | ").append(FIELDS.get(e.getKey())).append(" | ").append(e.getValue()[0]).append(" |\n");
				if (++rows >= limit) break;
			}
			if (rows == 0) b.append("| 没有 | | |\n");
		}

		void timeRow(StringBuilder b, String label, Map<String, View> v) {
			List<Long> t = new ArrayList<>();
			for (View x : v.values()) if (x.drDelayMs >= 0) t.add(x.drDelayMs);
			Collections.sort(t);
			b.append("| ").append(label).append(" | ").append(t.size()).append(" | ").append(sec(t, 0.5)).append(" | ").append(sec(t, 0.9)).append(" | ").append(sec(t, 0.99)).append(" |\n");
		}
	}

	static String sec(List<Long> t, double q) {
		return t.isEmpty() ? "—" : String.format("%.1f 秒", t.get(Math.min(t.size() - 1, (int) (q * t.size()))) / 1000.0);
	}

	static String started(Run r) {
		return r.runHeader == null ? "—" : String.valueOf(r.runHeader.get("started"));
	}

	static String pct(long a, long b) {
		return b == 0 ? "—" : String.format("%.2f%%", 100.0 * a / b);
	}

	static String cut(String s) {
		return s == null ? "" : s.length() > 120 ? s.substring(0, 120) + "…" : s;
	}

	static String csv(String s) {
		return s == null ? "" : "\"" + s.replace("\"", "\"\"") + "\"";
	}

	static Result compare(Run base, Run cand, Run noise, List<Rule> rules) {
		Result r = new Result();
		r.base = base;
		r.cand = cand;
		r.noise = noise;
		r.rules = rules;
		r.vb = views(base);
		r.vc = views(cand);
		for (String id : base.results.keySet()) if (cand.results.containsKey(id)) r.compared++; else r.onlyBase++;
		for (String id : cand.results.keySet()) if (!base.results.containsKey(id)) r.onlyCand++;
		r.diffs = diff(base, cand, r.vb, r.vc);
		Set<String> noiseKeys = new HashSet<>(), noiseCust = new HashSet<>();
		if (noise != null) {
			r.noiseDiffs = diff(base, noise, r.vb, views(noise));
			for (Diff d : r.noiseDiffs) {
				noiseKeys.add(d.id + "|" + d.field);
				noiseCust.add(d.cust + "|" + d.field + "|" + d.base + "|" + d.cand);
			}
		}
		for (Diff d : r.diffs) {
			for (Rule rule : rules) {
				if (rule.matches(d, r.vb.get(d.id), r.vc.get(d.id))) {
					d.cls = "预期内";
					d.reason = rule.reason;
					break;
				}
			}
			if (!d.cls.equals("未预期")) continue;
			if (noiseKeys.contains(d.id + "|" + d.field)) d.cls = "噪声";
			else if (noiseCust.contains(d.cust + "|" + d.field + "|" + d.base + "|" + d.cand)) d.cls = "可能是噪声";
		}
		Set<String> differing = new HashSet<>();
		for (Diff d : r.diffs) differing.add(d.id);
		for (String id : base.results.keySet()) if (cand.results.containsKey(id) && !differing.contains(id)) r.same++;
		return r;
	}

	// ---------------- self test ----------------
	static String cdr(String type, String msgId, String inMsgId, int rssid, int status, String text, long t, int milter) {
		return Cdr.line(type, msgId, 1001, rssid, status, text, t, milter, 0).replace(",\"in\",", ",\"" + inMsgId + "\",");
	}

	static void run(Path dir, String results, String cdrs, String log) throws IOException {
		Files.createDirectories(dir.resolve("run"));
		Files.createDirectories(dir.resolve("cdr"));
		Files.write(dir.resolve("run/run.jsonl"), results.getBytes(StandardCharsets.UTF_8));
		Files.write(dir.resolve("cdr/CoreEngine1.asyn.cdr.20261211.100000.000"), cdrs.getBytes(StandardCharsets.UTF_8));
		if (log != null) {
			Files.createDirectories(dir.resolve("log"));
			Files.write(dir.resolve("log/CoreEngine1.log"), log.getBytes(StandardCharsets.UTF_8));
		}
	}

	static String res(String id, String gw, String stat, long sent, long dr) {
		return "{\"kind\":\"result\",\"id\":\"" + id + "\",\"type\":\"mt\",\"cust\":1001,\"sentAtMs\":" + sent + ",\"resp\":[0],\"gwIds\":[\"" + gw + "\"],"
				+ "\"vendor\":[{\"match\":\"data\"}],\"drs\":[{\"stat\":\"" + stat + "\",\"atMs\":" + dr + "}]}\n";
	}

	/** one MT: IN_SUBMIT, OUT_SUBMIT to rssid, the channel's DR, the customer's DR */
	static String mt(String msgId, String in, int rssid, int odr, String text, long t) {
		return cdr("IN_SUBMIT", msgId, in, 0, 0, text, t, 0) + cdr("OUT_SUBMIT", msgId, in, rssid, 0, text, t + 10, 0)
				+ cdr("OUT_DELI_REP", msgId, in, rssid, odr, "x", t + 300, 0) + cdr("IN_DELI_REP", msgId, in, rssid, odr, "x", t + 310, 0);
	}

	static int selftest() throws Exception {
		int fail = 0;
		Path d = Files.createTempDirectory("compare");
		String head = "{\"kind\":\"run\",\"started\":\"2026-12-11 10:00:00\"}\n";
		// A1, A2: the base version twice; m4 goes to 81 or 82 at random (noise). B1: m2 to another channel, m3 another DR, m5 another text
		String[][] chan = { { "81", "81", "81" }, { "81", "81", "83" }, { "81", "81", "81" }, { "81", "82", "82" }, { "81", "81", "81" }, { "81", "81", "82" } };
		String[] labels = { "A1", "A2", "B1" };
		for (int r = 0; r < 3; r++) {
			StringBuilder res = new StringBuilder(head), c = new StringBuilder();
			for (int i = 1; i <= 6; i++) {
				String gw = labels[r] + "-in" + i, mid = "1_" + labels[r] + i;
				int rssid = Integer.parseInt(chan[i - 1][r]);
				int odr = r == 2 && i == 3 ? 10400 : 10000;
				String text = r == 2 && i == 5 ? "changed text" : "text " + i;
				res.append(res("m" + i, gw, odr == 10000 ? "DELIVRD" : "UNDELIV", 100L * i, 100L * i + 400));
				c.append(mt(mid, gw, rssid, odr, text, 1000L * i));
			}
			String log = "ERROR 261211 10:00:01,000 main             load customer failed, shortName=X1\n"
					+ (r == 2 ? "ERROR 261211 10:00:02,000 CoreEngine1      new failure in 12345 routing\n" : "");
			run(d.resolve(labels[r]), res.toString(), c.toString(), log);
		}
		Path rulesFile = d.resolve("rules.txt");
		Files.write(rulesFile, "# intended\nid=m5 field=outText | 新版本的模板改了\n".getBytes(StandardCharsets.UTF_8));
		Result r = compare(load("A1", d.resolve("A1"), null), load("B1", d.resolve("B1"), null), load("A2", d.resolve("A2"), null), rules(rulesFile));
		Map<String, String> cls = new HashMap<>();
		for (Diff x : r.diffs) cls.put(x.id + "|" + x.field, x.cls);
		fail += check(r.compared == 6 && r.same == 1, "CO-01 6 compared, 1 the same (m1): " + r.compared + ", " + r.same);
		fail += check("未预期".equals(cls.get("m2|route")), "CO-02 m2 to channel 83 (never in the noise): unexpected route difference: " + cls);
		fail += check("可能是噪声".equals(cls.get("m6|route")), "CO-11 m6 81 -> 82, the change the noise has for this customer (m4): likely noise");
		fail += check("未预期".equals(cls.get("m3|inDr")) && "未预期".equals(cls.get("m3|custDr")), "CO-03 m3 another DR: inDr and custDr unexpected");
		fail += check("噪声".equals(cls.get("m4|route")), "CO-04 m4 differs in A1/A2 too: noise");
		fail += check("预期内".equals(cls.get("m5|outText")), "CO-05 m5 another text: expected by the rule");
		fail += check(r.noiseDiffs.stream().allMatch(x -> x.id.equals("m4")), "CO-06 the noise (A1 against A2) is only m4: " + r.noiseDiffs.size());
		Path out = d.resolve("out");
		Files.createDirectories(out);
		r.write(out);
		String rep = new String(Files.readAllBytes(out.resolve("report.md")), StandardCharsets.UTF_8);
		fail += check(rep.contains("new failure in N routing") && !rep.contains("load customer failed"), "CO-07 report: the new ERROR of B1, not the one both have");
		fail += check(!rep.contains("changed text") && !rep.contains("text 5"), "CO-08 report: no content, only hashes");
		String csvText = new String(Files.readAllBytes(out.resolve("diffs.csv")), StandardCharsets.UTF_8);
		fail += check(csvText.split("\n")[1].startsWith("未预期,高,"), "CO-09 diffs.csv: unexpected, high first");
		fail += check(!delayDiffers(1000, 1300) && delayDiffers(1000, 9000) && delayDiffers(-1, 500), "CO-10 DR time: within 5 s or half the same");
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
