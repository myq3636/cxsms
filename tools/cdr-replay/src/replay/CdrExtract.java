package replay;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.zip.GZIPOutputStream;

import static replay.Cdr.*;

/**
 * CDR replay, stage 2 (docs/CDR回放第二阶段说明.md): the messages of a time window from the CDRs of a whole cluster,
 * masked, as replay data: one JSON line per message (first line: a header). For each MT what the customer sent, each
 * attempt to a channel with the channel's answer and DR, the DRs the customer got; for each MO what the channel sent.
 *
 *   java -cp cdr-replay.jar replay.CdrExtract --key key.hex --from t --to t [options] --out replay.jsonl[.gz] file|dir ...
 *     --new-key key.hex          make a key and stop
 *     --content mask|keep|length content (default mask)
 *     --keep-digits N            digits of a number that stay (default 7)
 *     --sample N                 1 message in N (by MsgID)
 *     --per-stratum N            at most N messages per customer, channels and history (stratified sample)
 *     --selftest
 */
public class CdrExtract {
	long from = Long.MIN_VALUE, to = Long.MAX_VALUE;
	int sample = 1, perStratum = 0;
	Masker masker;
	Masker.Content contentMode = Masker.Content.MASK;
	int keepDigits = 7;
	String keyId = "";
	final Map<String, List<String[]>> msgs = new HashMap<>();
	long files, lines, badLines;

	public static void main(String[] a) throws Exception {
		CdrExtract x = new CdrExtract();
		List<String> inputs = new ArrayList<>();
		String out = null, key = null;
		for (int i = 0; i < a.length; i++) {
			switch (a[i]) {
			case "--new-key": Masker.newKey(Paths.get(a[++i])); System.out.println("key written: " + a[i]); return;
			case "--key": key = a[++i]; break;
			case "--from": x.from = time(a[++i]); break;
			case "--to": x.to = time(a[++i]); break;
			case "--content": x.contentMode = Masker.Content.valueOf(a[++i].toUpperCase()); break;
			case "--keep-digits": x.keepDigits = Integer.parseInt(a[++i]); break;
			case "--sample": x.sample = Math.max(1, Integer.parseInt(a[++i])); break;
			case "--per-stratum": x.perStratum = Integer.parseInt(a[++i]); break;
			case "--out": out = a[++i]; break;
			case "--selftest": System.exit(selftest()); break;
			default: inputs.add(a[i]);
			}
		}
		if (key == null || out == null || inputs.isEmpty() || x.from == Long.MIN_VALUE || x.to == Long.MAX_VALUE) {
			System.err.println("usage: replay.CdrExtract --key key.hex --from t --to t [--content mask|keep|length] [--keep-digits N] [--sample N] [--per-stratum N] --out f.jsonl[.gz] file|dir ...");
			System.err.println("       replay.CdrExtract --new-key key.hex");
			System.exit(2);
		}
		x.init(Masker.readKey(Paths.get(key)));
		for (String in : inputs) x.read(Paths.get(in));
		try (Writer w = writer(Paths.get(out))) {
			String summary = x.write(w);
			System.err.print(summary);
		}
	}

	void init(byte[] key) throws Exception {
		masker = new Masker(key, keepDigits, contentMode);
		keyId = new Masker(key, 0, Masker.Content.MASK).number("00000000").substring(0, 8); // tells keys apart, says nothing of the key
	}

	static Writer writer(Path p) throws IOException {
		OutputStream o = new BufferedOutputStream(Files.newOutputStream(p), 1 << 16);
		if (p.toString().endsWith(".gz")) o = new GZIPOutputStream(o, 1 << 16);
		return new OutputStreamWriter(o, StandardCharsets.UTF_8);
	}

	void read(Path p) throws IOException {
		for (Path f : files(p)) {
			files++;
			try (Reader r = open(f)) {
				CsvReader csv = new CsvReader(r);
				List<String> l;
				while ((l = csv.next()) != null) {
					lines++;
					if (l.size() != COLUMNS || type(l.get(TYPE)) == null) {
						badLines++;
						continue;
					}
					String id = baseId(l.get(MSGID));
					if (id == null || sample > 1 && Math.floorMod(id.hashCode(), sample) != 0) continue;
					msgs.computeIfAbsent(id, k -> new ArrayList<>(5)).add(l.toArray(new String[0]));
				}
			}
		}
	}

	static long t(String[] l) {
		return num(l[MILLIS], -1);
	}

	static byte code(String[] l) {
		return type(l[TYPE]);
	}

	static Map<String, Object> status(String[] l) {
		return Json.obj("status", (int) num(l[STATUS], 0), "statusText", l[STATUS_TEXT]);
	}

	/** one message as replay data, null when it did not start in the window */
	Map<String, Object> record(String id, List<String[]> ls) {
		ls.sort(Comparator.comparingLong(CdrExtract::t));
		String[] in = null;
		List<String[]> partials = new ArrayList<>();
		boolean mo = false;
		for (String[] l : ls) {
			byte c = code(l);
			if (c == IS || c == ID) {
				if (in == null || code(in) != c) in = l;
				if (c == ID) mo = true;
			} else if (c == ISP || c == IDP) partials.add(l);
		}
		if (in == null && !partials.isEmpty()) in = partials.get(0);
		if (in == null) return null;
		long inT = t(in);
		if (inT < from || inT >= to) return null;
		Map<String, Object> r = Json.obj("kind", mo ? "mo" : "mt", "id", id, "t", inT - from,
				"at", new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS").format(new Date(inT)));
		if (mo) {
			r.put("vendor", (int) num(in[OSSID], -1));
			r.put("cust", (int) num(in[RSSID], -1));
		} else {
			r.put("cust", (int) num(in[OSSID], -1));
			String path = in[PATH];
			r.put("via", path == null ? null : path.split(":")[0].replaceAll("\\d+$", ""));
		}
		r.put("from", masker.sender(in[SENDER]));
		r.put("fromTon", in[SENDER_TYPE]);
		r.put("to", masker.number(in[RECIPIENT]));
		r.put("ctype", in[CTYPE]);
		String text = Cdr.text(in[TEXT]);
		r.put("text", masker.text(text, id, 0));
		r.put("dr", "1".equals(in[DR_WANTED]));
		r.put("pri", (int) num(in[PRIORITY], 0));
		long ts = date(in[TIMESTAMP]), exp = date(in[EXPIRY]), sch = date(in[SCHEDULE]);
		r.put("validitySec", ts > 0 && exp > 0 ? (exp - ts) / 1000 : null);
		r.put("scheduleSec", ts > 0 && sch > 0 ? (sch - ts) / 1000 : null);
		r.put("serviceType", in[SERVICE_TYPE]);
		r.put("sarTotal", (int) num(in[SAR_TOTAL], 1));
		if (!partials.isEmpty()) {
			partials.sort(Comparator.comparingLong(l -> num(l[SAR_SEQ], 0)));
			List<Object> parts = new ArrayList<>();
			int offset = 0;
			for (String[] p : partials) {
				String pt = Cdr.text(p[TEXT]);
				parts.add(Json.obj("seq", (int) num(p[SAR_SEQ], 0), "total", (int) num(p[SAR_TOTAL], 1),
						"ref", p[SAR_REF], "text", masker.text(pt, id, offset)));
				offset += pt == null ? 0 : pt.length();
			}
			r.put("parts", parts);
		}
		List<Map<String, Object>> attempts = new ArrayList<>(), unrouted = new ArrayList<>(), inDr = new ArrayList<>(), moOut = new ArrayList<>();
		String mncmcc = null;
		for (String[] l : ls) {
			byte c = code(l);
			if (l[MNCMCC] != null && l[MNCMCC].matches("\\d{5,6}")) mncmcc = l[MNCMCC];
			if (c == OS) {
				int rssid = (int) num(l[RSSID], -1);
				Map<String, Object> s = status(l);
				if (rssid <= 0) {
					unrouted.add(s);
					continue;
				}
				Map<String, Object> at = Json.obj("ssid", rssid);
				at.putAll(s);
				at.put("afterMs", t(l) - inT);
				at.put("seq", (int) num(l[SAR_SEQ], 1));
				at.put("retry", "1".equals(l[RETRY]));
				at.put("outFrom", masker.sender(l[SENDER]));
				at.put("outTo", masker.number(l[RECIPIENT]));
				String ot = Cdr.text(l[TEXT]);
				if (ot != null && !ot.equals(text)) at.put("outText", masker.text(ot, id, 0));
				at.put("_t", t(l));
				attempts.add(at);
			} else if (c == ODR) {
				int rssid = (int) num(l[RSSID], -1);
				Map<String, Object> target = null;
				for (Map<String, Object> at : attempts) {
					if ((Integer) at.get("ssid") == rssid && !at.containsKey("vendorDr") && (Long) at.get("_t") <= t(l)) target = at;
				}
				if (target == null) {
					for (Map<String, Object> at : attempts) if ((Integer) at.get("ssid") == rssid) target = at;
				}
				Map<String, Object> d = status(l);
				if (target == null) {
					d.put("ssid", rssid);
					d.put("afterMs", t(l) - inT);
					unrouted.add(Json.obj("orphanDr", d));
				} else {
					d.put("afterMs", t(l) - (Long) target.get("_t"));
					target.put("vendorDr", d);
				}
			} else if (c == IDR) {
				Map<String, Object> d = status(l);
				d.put("afterMs", t(l) - inT);
				d.put("fake", (num(l[MILTER], 0) & FAKE_DR_BIT) != 0);
				inDr.add(d);
			} else if (c == OD) {
				Map<String, Object> d = status(l);
				d.put("afterMs", t(l) - inT);
				moOut.add(d);
			}
		}
		for (Map<String, Object> at : attempts) at.remove("_t");
		if (!mo) {
			r.put("attempts", attempts);
			if (!unrouted.isEmpty()) r.put("unrouted", unrouted);
			r.put("inDr", inDr);
		} else {
			r.put("delivered", moOut);
		}
		r.put("mncmcc", mncmcc);
		r.put("ooperator", (int) num(in[OOPERATOR], 0));
		r.put("roperator", (int) num(in[ROPERATOR], 0));
		r.put("pattern", pattern(ls));
		return r;
	}

	static String pattern(List<String[]> ls) {
		StringBuilder b = new StringBuilder();
		String last = null;
		int n = 0;
		for (String[] l : ls) {
			if (l[TYPE].equals(last)) {
				n++;
				continue;
			}
			if (last != null) b.append(last).append(n > 1 ? "×" + n : "").append(" → ");
			last = l[TYPE];
			n = 1;
		}
		if (last != null) b.append(last).append(n > 1 ? "×" + n : "");
		return b.toString();
	}

	@SuppressWarnings("unchecked")
	static String stratum(Map<String, Object> r) {
		StringBuilder b = new StringBuilder().append(r.get("kind")).append('|').append(r.get("cust")).append('|');
		Object at = r.get("attempts");
		if (at != null) for (Map<String, Object> a : (List<Map<String, Object>>) at) b.append(a.get("ssid")).append(',');
		return b.append('|').append(r.get("pattern")).toString();
	}

	/** writes the header and the messages in time order; returns a summary */
	String write(Writer w) throws IOException {
		List<Map<String, Object>> out = new ArrayList<>();
		long noStart = 0, outside = 0, dropped = 0, mt = 0, mo = 0;
		Map<String, Integer> strata = new HashMap<>();
		List<String> ids = new ArrayList<>(msgs.keySet());
		Collections.sort(ids);
		for (String id : ids) {
			List<String[]> ls = msgs.get(id);
			boolean hasStart = false;
			for (String[] l : ls) {
				byte c = code(l);
				if (c == IS || c == ISP || c == ID || c == IDP) hasStart = true;
			}
			if (!hasStart) {
				noStart++;
				continue;
			}
			Map<String, Object> r = record(id, ls);
			if (r == null) {
				outside++;
				continue;
			}
			out.add(r);
		}
		out.sort(Comparator.comparingLong(r -> (Long) r.get("t")));
		List<Map<String, Object>> kept = new ArrayList<>();
		for (Map<String, Object> r : out) {
			if (perStratum > 0 && strata.merge(stratum(r), 1, Integer::sum) > perStratum) {
				dropped++;
				continue;
			}
			kept.add(r);
			if ("mo".equals(r.get("kind"))) mo++;
			else mt++;
		}
		SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
		w.write(Json.write(Json.obj("kind", "header", "version", 1, "from", f.format(new Date(from)), "to", f.format(new Date(to)),
				"messages", mt + mo, "mt", mt, "mo", mo, "content", contentMode.name().toLowerCase(), "keepDigits", keepDigits,
				"keyId", keyId, "sample", sample, "perStratum", perStratum, "files", files, "lines", lines,
				"created", f.format(new Date()))));
		w.write('\n');
		for (Map<String, Object> r : kept) {
			w.write(Json.write(r));
			w.write('\n');
		}
		return String.format("files %d, lines %d (bad %d); messages %d (MT %d, MO %d); only the later part %d, outside the window %d, over --per-stratum %d; strata %d%n",
				files, lines, badLines, mt + mo, mt, mo, noStart, outside, dropped, strata.size());
	}

	// ---------------- self test ----------------
	@SuppressWarnings("unchecked")
	static int selftest() throws Exception {
		int fail = 0;
		long t0 = time("2026-12-10 10:00");
		String data = Cdr.line("IN_SUBMIT", "20005_1", 1001, 0, 0, "Your code is 123456, \"ok\"\\", t0 + 1000, 0, 0)
				+ Cdr.line("OUT_SUBMIT", "20005_1", 1001, 2001, 2500, "Your code is 123456, \"ok\"\\", t0 + 1100, 0, 0)
				+ Cdr.line("OUT_SUBMIT", "20005_1-2002", 1001, 2002, 0, "Your code is 123456, \"ok\"\\", t0 + 1200, 0, 1)
				+ Cdr.line("OUT_DELI_REP", "20005_1-2002", 1001, 2002, 10000, "x", t0 + 4200, 0, 0)
				+ Cdr.line("IN_DELI_REP", "20005_1", 1001, 2002, 10000, "x", t0 + 4300, 0, 0)
				+ Cdr.line("IN_SUBMIT_PARTIAL", "20005_2", 1001, 0, 0, "Привет мир ", t0 + 2000, 0, 0).replace(",1,1,", ",2,1,")
				+ Cdr.line("IN_SUBMIT_PARTIAL", "20005_2", 1001, 0, 0, "второй", t0 + 2001, 0, 0).replace(",1,1,", ",2,2,")
				+ Cdr.line("IN_SUBMIT", "20005_2", 1001, 0, 0, "Привет мир второй", t0 + 2002, 0, 0)
				+ Cdr.line("IN_SUBMIT", "20005_3", 1001, 0, 0, "before", t0 - 5000, 0, 0)
				+ Cdr.line("OUT_DELI_REP", "20005_4", 1001, 2001, 10000, "x", t0 + 3000, 0, 0)
				+ Cdr.line("OUT_SUBMIT", "20005_5", 1001, 0, 2120, "x", t0 + 3500, 0, 0)
				+ Cdr.line("IN_SUBMIT", "20005_5", 1001, 0, 0, "y", t0 + 3400, 0, 0);
		Path tmp = Files.createTempFile("cdrextract", ".cdr.1");
		Files.write(tmp, data.getBytes(StandardCharsets.UTF_8));
		byte[] key = new byte[32];
		Arrays.fill(key, (byte) 7);
		Map<String, Map<String, Object>> byId = new HashMap<>();
		String[] modes = { "mask", "keep" };
		Map<String, String> outs = new HashMap<>();
		for (String mode : modes) {
			CdrExtract x = new CdrExtract();
			x.from = t0;
			x.to = t0 + 60000;
			x.contentMode = Masker.Content.valueOf(mode.toUpperCase());
			x.init(key);
			x.read(tmp);
			StringWriter sw = new StringWriter();
			x.write(sw);
			outs.put(mode, sw.toString());
		}
		Files.delete(tmp);
		String[] ls = outs.get("mask").split("\n");
		Map<String, Object> header = (Map<String, Object>) Json.parse(ls[0]);
		for (int i = 1; i < ls.length; i++) {
			Map<String, Object> r = (Map<String, Object>) Json.parse(ls[i]);
			byId.put((String) r.get("id"), r);
		}
		fail += check("header".equals(header.get("kind")) && (Long) header.get("mt") == 3 && byId.size() == 3,
				"CE-01 header; 3 MTs: 20005_3 before the window and 20005_4 (no start) left out: " + byId.keySet());
		Map<String, Object> m1 = byId.get("20005_1");
		List<Map<String, Object>> at = (List<Map<String, Object>>) m1.get("attempts");
		fail += check(at.size() == 2 && (Long) at.get(0).get("ssid") == 2001 && (Long) at.get(0).get("status") == 2500
				&& !at.get(0).containsKey("vendorDr") && (Long) at.get(1).get("ssid") == 2002
				&& (Long) ((Map<String, Object>) at.get(1).get("vendorDr")).get("afterMs") == 3000,
				"CE-02 two attempts (backup route), the DR of 2002 with the second, 3000 ms after it");
		fail += check((Long) m1.get("t") == 1000 && ((List<Object>) m1.get("inDr")).size() == 1, "CE-03 time from the window start; the customer's DR");
		String to = (String) m1.get("to"), text = (String) m1.get("text");
		fail += check(to.length() == 13 && to.startsWith("8613812") && !to.equals("8613812345678"), "CE-04 number: 7 digits kept, the rest masked: " + to);
		fail += check(text.length() == 26 && !text.contains("Your") && !text.contains("123456") && text.charAt(4) == ' '
				&& text.charAt(19) == ',' && text.charAt(21) == '"' && text.charAt(25) == '\\',
				"CE-05 content masked, length, blanks and punctuation stay: " + text);
		Map<String, Object> m2 = byId.get("20005_2");
		List<Map<String, Object>> parts = (List<Map<String, Object>>) m2.get("parts");
		String whole = (String) m2.get("text");
		fail += check(parts.size() == 2 && whole.equals(parts.get(0).get("text") + "" + parts.get(1).get("text")) && !whole.contains("Привет")
				&& Character.UnicodeBlock.of(whole.charAt(0)) == Character.UnicodeBlock.CYRILLIC,
				"CE-06 long message: the parts mask to the pieces of the whole; Cyrillic stays Cyrillic: " + whole);
		Map<String, Object> m5 = byId.get("20005_5");
		fail += check(((List<Object>) m5.get("attempts")).isEmpty() && m5.containsKey("unrouted"), "CE-07 OUT_SUBMIT of channel 0: unrouted, not an attempt");
		fail += check(outs.get("keep").contains("Your code is 123456, \\\"ok\\\"\\\\") && !outs.get("mask").contains("123456"),
				"CE-08 --content keep keeps the content (JSON escaped); mask does not");
		fail += check(!outs.get("keep").contains("8613812345678"), "CE-09 numbers masked in every content mode");
		Masker mk = new Masker(key, 7, Masker.Content.MASK);
		fail += check(mk.number("8613812345678").equals(mk.number("8613812345678")) && !mk.number("8613812345678").equals(mk.number("8613812345679"))
				&& mk.sender("Brand").equals("Brand") && mk.sender("106900") .equals("106900") && !mk.sender("+8613812345678").equals("+8613812345678"),
				"CE-10 the same number the same mask; names, short codes stay; long numeric senders masked");
		fail += check(mk.text("héllo Δ", "x", 0).charAt(1) == 'é' && mk.text("héllo Δ", "x", 0).charAt(6) == 'Δ', "CE-11 GSM letters (é, Δ) stay: GSM or UCS2 does not change");
		System.out.println(fail == 0 ? "ALL CHECKS PASSED" : fail + " CHECK(S) FAILED");
		return fail == 0 ? 0 : 1;
	}

	static int check(boolean ok, String what) {
		System.out.println((ok ? "PASS " : "FAIL ") + what);
		return ok ? 0 : 1;
	}
}
