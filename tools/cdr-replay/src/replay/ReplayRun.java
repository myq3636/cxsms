package replay;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.zip.GZIPInputStream;

/**
 * CDR replay, stage 3 (docs/CDR回放第三阶段说明.md): plays the customers and the channels of the replay data against
 * one gateway. The customers bind to the gateway's SMPP Server and send each MT at its time (--speed faster); the
 * channels take the gateway's binds and answer each MT as that MT was answered in production: the n-th attempt of a
 * segment gets the submit status and the DR of the n-th attempt in the data. Writes one result per message (what
 * the gateway answered, what the channels got, the DRs the customer got) for the comparison of stage 5.
 *
 *   java -cp cdr-replay.jar replay.ReplayRun --data replay.jsonl.gz --accounts snap/replay-accounts.json
 *       --server host:port --vendor-port P [--password replay] [--speed 1] [--window 100]
 *       [--wait-bind 60] [--idle 60] [--max-wait S] --out dir
 */
public class ReplayRun {
	// ---------------- options ----------------
	String serverHost, password = "replay";
	int serverPort, vendorPort, window = 100, waitBindSec = 60, idleSec = 60;
	double speed = 1;
	long maxWaitSec = -1;
	Path out;

	// ---------------- data ----------------
	Map<String, Object> header;
	final List<Msg> msgs = new ArrayList<>();
	final Map<String, List<Msg>> byNumber = new ConcurrentHashMap<>();
	final Map<String, Msg> byGwId = new ConcurrentHashMap<>();
	final Map<String, List<Integer>> vendorSsids = new HashMap<>(); // system_id -> ssids
	final Map<Integer, String> customerSystemId = new HashMap<>(); // ssid -> system_id
	final Map<Integer, String> vendorSystemId = new HashMap<>();
	final List<Map<String, Object>> unmatched = new CopyOnWriteArrayList<>();
	final AtomicLong lastEvent = new AtomicLong();
	long start;

	/** a message of the replay data and what happened to it in this run */
	static final class Msg {
		final Map<String, Object> rec;
		final String id, kind, via, to, text, numberKey;
		final long t;
		final int cust;
		/** channel attempts by segment: the ones a channel answered (statuses of the gateway itself never reach one) */
		final Map<Integer, List<Map<String, Object>>> attempts = new HashMap<>();
		final Map<Integer, Integer> seen = new HashMap<>();
		final List<String> gwIds = new CopyOnWriteArrayList<>();
		final List<Integer> resp = new CopyOnWriteArrayList<>();
		final List<Map<String, Object>> vendor = new CopyOnWriteArrayList<>(), drs = new CopyOnWriteArrayList<>();
		volatile long sentAt = -1;
		volatile String skipped;
		final int expectedDrs;
		final String finalStat;

		@SuppressWarnings("unchecked")
		Msg(Map<String, Object> r) {
			rec = r;
			id = (String) r.get("id");
			kind = (String) r.get("kind");
			via = (String) r.get("via");
			to = (String) r.get("to");
			text = (String) r.get("text");
			t = ((Number) r.get("t")).longValue();
			cust = ((Number) r.get("cust")).intValue();
			numberKey = numberKey(to);
			List<Map<String, Object>> at = (List<Map<String, Object>>) r.get("attempts");
			if (at != null) {
				for (Map<String, Object> a : at) {
					if (Smpp.commandStatus(((Number) a.get("status")).intValue()) == null) continue;
					attempts.computeIfAbsent(((Number) a.get("seq")).intValue(), k -> new ArrayList<>()).add(a);
				}
			}
			List<Map<String, Object>> in = (List<Map<String, Object>>) r.get("inDr");
			expectedDrs = in == null ? 0 : in.size();
			finalStat = in == null || in.isEmpty() ? "DELIVRD" : Smpp.stat(((Number) in.get(in.size() - 1).get("status")).intValue());
		}
	}

	/** the masked part of a number (its last 6 digits): a rewrite of the prefix by the gateway does not change it */
	static String numberKey(String n) {
		if (n == null) return "";
		String d = n.replaceAll("[^0-9]", "");
		return d.length() <= 6 ? d : d.substring(d.length() - 6);
	}

	/** letters and digits only: the same text whatever the encoding on the way */
	static String norm(String s) {
		if (s == null) return "";
		StringBuilder b = new StringBuilder();
		for (char c : s.toCharArray()) if (Character.isLetterOrDigit(c)) b.append(c);
		return b.toString();
	}

	long now() {
		return System.currentTimeMillis() - start;
	}

	void event() {
		lastEvent.set(System.currentTimeMillis());
	}

	// ---------------- main ----------------
	public static void main(String[] a) throws Exception {
		ReplayRun r = new ReplayRun();
		String data = null, accounts = null;
		for (int i = 0; i < a.length; i++) {
			switch (a[i]) {
			case "--data": data = a[++i]; break;
			case "--accounts": accounts = a[++i]; break;
			case "--server": { String[] hp = a[++i].split(":"); r.serverHost = hp[0]; r.serverPort = Integer.parseInt(hp[1]); break; }
			case "--vendor-port": r.vendorPort = Integer.parseInt(a[++i]); break;
			case "--password": r.password = a[++i]; break;
			case "--speed": r.speed = Double.parseDouble(a[++i]); break;
			case "--window": r.window = Integer.parseInt(a[++i]); break;
			case "--wait-bind": r.waitBindSec = Integer.parseInt(a[++i]); break;
			case "--idle": r.idleSec = Integer.parseInt(a[++i]); break;
			case "--max-wait": r.maxWaitSec = Long.parseLong(a[++i]); break;
			case "--out": r.out = Paths.get(a[++i]); break;
			case "--selftest": System.exit(selftest()); break;
			default: System.err.println("unknown: " + a[i]); System.exit(2);
			}
		}
		if (data == null || accounts == null || r.serverHost == null || r.vendorPort == 0 || r.out == null) {
			System.err.println("usage: replay.ReplayRun --data replay.jsonl[.gz] --accounts replay-accounts.json --server host:port --vendor-port P [--password pw] [--speed 1] [--window 100] [--wait-bind 60] [--idle 60] [--max-wait S] --out dir");
			System.exit(2);
		}
		r.load(Paths.get(data), Paths.get(accounts));
		System.err.print(r.run());
	}

	@SuppressWarnings("unchecked")
	void load(Path data, Path accounts) throws IOException {
		InputStream in = Files.newInputStream(data);
		if (data.toString().endsWith(".gz")) in = new GZIPInputStream(in);
		try (BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
			String l;
			while ((l = br.readLine()) != null) {
				if (l.trim().isEmpty()) continue;
				Map<String, Object> rec = (Map<String, Object>) Json.parse(l);
				if ("header".equals(rec.get("kind"))) header = rec;
				else msgs.add(new Msg(rec));
			}
		}
		msgs.sort(Comparator.comparingLong(m -> m.t));
		Map<String, Object> acc = (Map<String, Object>) Json.parse(new String(Files.readAllBytes(accounts), StandardCharsets.UTF_8));
		for (Map<String, Object> v : (List<Map<String, Object>>) acc.get("vendors")) {
			String sys = (String) v.get("systemId"), ssid = (String) v.get("ssid");
			if (sys == null || ssid == null) continue;
			vendorSsids.computeIfAbsent(sys, k -> new ArrayList<>()).add(Integer.parseInt(ssid));
			vendorSystemId.putIfAbsent(Integer.parseInt(ssid), sys);
		}
		for (Map<String, Object> c : (List<Map<String, Object>>) acc.get("customers")) {
			String sys = (String) c.get("systemId"), ssid = (String) c.get("ssid");
			if (sys != null && ssid != null) customerSystemId.putIfAbsent(Integer.parseInt(ssid), sys);
		}
	}

	// ---------------- the channels ----------------
	final Map<String, List<VLink>> vendorLinks = new ConcurrentHashMap<>();
	final ScheduledExecutorService later = Executors.newScheduledThreadPool(4, r -> {
		Thread t = new Thread(r, "replay-later");
		t.setDaemon(true);
		return t;
	});
	final AtomicInteger vendorIds = new AtomicInteger(), drSeq = new AtomicInteger(1);
	ServerSocket vendorServer;

	static final class VLink {
		final Smpp.Link link;
		final String sys;
		final boolean receives;

		VLink(Smpp.Link link, String sys, boolean receives) {
			this.link = link;
			this.sys = sys;
			this.receives = receives;
		}
	}

	void startVendors() throws IOException {
		vendorServer = new ServerSocket();
		vendorServer.setReuseAddress(true);
		vendorServer.bind(new InetSocketAddress(vendorPort), 4096);
		Thread t = new Thread(() -> {
			while (!vendorServer.isClosed()) {
				try {
					Socket s = vendorServer.accept();
					Thread c = new Thread(() -> serveVendor(s), "replay-vendor");
					c.setDaemon(true);
					c.start();
				} catch (IOException e) {
					return;
				}
			}
		}, "replay-vendor-accept");
		t.setDaemon(true);
		t.start();
	}

	void serveVendor(Socket s) {
		Smpp.Link k = null;
		VLink v = null;
		try {
			k = new Smpp.Link(s);
			while (true) {
				Smpp.Pdu p = k.read();
				if (p.cmd == Smpp.BIND_TRX || p.cmd == Smpp.BIND_TX || p.cmd == Smpp.BIND_RX) {
					String sys = Smpp.cstr(p.body, new int[] { 0 });
					v = new VLink(k, sys, p.cmd != Smpp.BIND_TX);
					vendorLinks.computeIfAbsent(sys, x -> new CopyOnWriteArrayList<>()).add(v);
					k.pdu(p.cmd | Smpp.RESP, 0, p.seq, "replay\0".getBytes(StandardCharsets.US_ASCII));
				} else if (p.cmd == Smpp.ENQUIRE) {
					k.pdu(Smpp.ENQUIRE | Smpp.RESP, 0, p.seq, new byte[0]);
				} else if (p.cmd == Smpp.SUBMIT && v != null) {
					onVendorSubmit(v, p);
				} else if (p.cmd == Smpp.UNBIND) {
					k.pdu(Smpp.UNBIND | Smpp.RESP, 0, p.seq, new byte[0]);
					break;
				} else if ((p.cmd & Smpp.RESP) == 0) {
					k.pdu(p.cmd | Smpp.RESP, 0, p.seq, new byte[0]);
				}
			}
		} catch (Exception e) {
			// closed
		} finally {
			if (v != null) vendorLinks.getOrDefault(v.sys, Collections.emptyList()).remove(v);
			if (k != null) k.close();
		}
	}

	/** which message: the number's masked part, then the text; the earliest that still waits for this attempt */
	Msg match(Smpp.Sm sm) {
		List<Msg> c = byNumber.get(numberKey(sm.dest));
		if (c == null || c.isEmpty()) return null;
		String got = norm(sm.text);
		Msg best = null, anyText = null, any = null;
		synchronized (c) {
			for (Msg m : c) {
				if (m.sentAt < 0) continue;
				boolean textOk = !got.isEmpty() && (norm(m.text).contains(got) || norm(outText(m)).contains(got));
				int seq = sm.udhSeq;
				List<Map<String, Object>> at = m.attempts.get(seq);
				boolean waits = at != null && m.seen.getOrDefault(seq, 0) < at.size();
				if (textOk && waits && best == null) best = m;
				if (textOk && anyText == null) anyText = m;
				if (any == null) any = m;
			}
		}
		return best != null ? best : anyText != null ? anyText : any;
	}

	@SuppressWarnings("unchecked")
	static String outText(Msg m) {
		for (List<Map<String, Object>> l : m.attempts.values()) for (Map<String, Object> a : l) if (a.get("outText") != null) return (String) a.get("outText");
		return "";
	}

	@SuppressWarnings("unchecked")
	void onVendorSubmit(VLink v, Smpp.Pdu p) throws IOException {
		event();
		Smpp.Sm sm = Smpp.parseSm(p.body);
		Msg m = match(sm);
		List<Integer> ssids = vendorSsids.getOrDefault(v.sys, Collections.emptyList());
		int status = 0;
		Map<String, Object> dr = null;
		String how;
		int n = 0;
		if (m == null) {
			how = "unmatched";
			unmatched.add(Json.obj("sys", v.sys, "numberKey", numberKey(sm.dest), "seq", sm.udhSeq, "atMs", now()));
		} else {
			synchronized (m) {
				n = m.seen.merge(sm.udhSeq, 1, Integer::sum);
			}
			List<Map<String, Object>> at = m.attempts.get(sm.udhSeq);
			Map<String, Object> a = at != null && n <= at.size() ? at.get(n - 1) : null;
			if (a != null && ssids.contains(((Number) a.get("ssid")).intValue())) {
				how = "data";
				status = ((Number) a.get("status")).intValue();
				dr = (Map<String, Object>) a.get("vendorDr");
			} else {
				how = a == null ? "extra" : "route-differs"; // more attempts than in production, or another channel: a default answer
				dr = Json.obj("status", "DELIVRD".equals(m.finalStat) ? 10000 : 10400, "afterMs", 500L);
			}
			m.vendor.add(Json.obj("sys", v.sys, "ssids", ssids, "seq", sm.udhSeq, "n", n, "status", status, "match", how,
					"from", sm.source, "to", sm.dest, "atMs", now()));
		}
		int cs = Smpp.commandStatus(status);
		String vid = "R" + vendorIds.incrementAndGet();
		v.link.pdu(Smpp.SUBMIT | Smpp.RESP, cs, p.seq, cs == 0 ? (vid + "\0").getBytes(StandardCharsets.US_ASCII) : new byte[] { 0 });
		if (cs == 0 && dr != null && sm.registered != 0) {
			int drStatus = ((Number) dr.get("status")).intValue();
			long delay = (long) (((Number) dr.get("afterMs")).longValue() / speed);
			final Smpp.Sm fsm = sm;
			later.schedule(() -> vendorDr(v.sys, v, vid, fsm, drStatus), Math.max(0, delay), TimeUnit.MILLISECONDS);
		}
	}

	/** the channel's DR: on a link of the system that receives (the submit's own link when it does) */
	void vendorDr(String sys, VLink preferred, String vid, Smpp.Sm sm, int status) {
		VLink to = preferred.receives && preferred.link.open ? preferred : null;
		if (to == null) for (VLink l : vendorLinks.getOrDefault(sys, Collections.emptyList())) if (l.receives && l.link.open) to = l;
		if (to == null) return;
		String stat = Smpp.stat(status);
		String text = Smpp.receipt(vid, stat, "DELIVRD".equals(stat) ? "000" : "001");
		byte[] body = Smpp.sm("", 1, 1, sm.dest, sm.source, 0x04, 0, "", "", 0, 0, text.getBytes(StandardCharsets.US_ASCII), null);
		try {
			to.link.pdu(Smpp.DELIVER, 0, drSeq.incrementAndGet(), body);
		} catch (IOException e) {
			// the link went away
		}
	}

	/** an MO of the data: from a link of the channel */
	void vendorMo(Msg m) {
		int ssid = ((Number) m.rec.get("vendor")).intValue();
		String sys = vendorSystemId.get(ssid);
		VLink to = null;
		if (sys != null) for (VLink l : vendorLinks.getOrDefault(sys, Collections.emptyList())) if (l.receives && l.link.open) to = l;
		if (to == null) {
			m.skipped = "no bound link of channel " + ssid;
			return;
		}
		int dc = Smpp.dataCoding((String) m.rec.get("ctype"));
		if (dc == 0 && !Smpp.Gsm7.fits(m.text == null ? "" : m.text)) dc = 3;
		byte[] body = Smpp.sm("", 1, 1, (String) m.rec.get("from"), m.to, 0, 0, "", "", 0, dc, Smpp.encode(m.text, dc), null);
		try {
			to.link.pdu(Smpp.DELIVER, 0, drSeq.incrementAndGet(), body);
			m.sentAt = now();
		} catch (IOException e) {
			m.skipped = "MO not sent: " + e.getMessage();
		}
	}

	// ---------------- the customers ----------------
	final Map<Integer, Customer> customers = new ConcurrentHashMap<>();
	final List<Map<String, Object>> moReceived = new CopyOnWriteArrayList<>();

	final class Customer {
		final int ssid;
		final String sys;
		Smpp.Link link;
		volatile int bindStatus = -1;
		final AtomicInteger seq = new AtomicInteger(1);
		final Map<Integer, Msg> bySeq = new ConcurrentHashMap<>();
		final Semaphore inFlight;

		Customer(int ssid, String sys) {
			this.ssid = ssid;
			this.sys = sys;
			inFlight = new Semaphore(window);
		}

		void bind() throws Exception {
			link = new Smpp.Link(new Socket(serverHost, serverPort));
			Thread t = new Thread(this::read, "replay-customer-" + sys);
			t.setDaemon(true);
			t.start();
			link.pdu(Smpp.BIND_TRX, 0, seq.getAndIncrement(), Smpp.bind(sys, password));
			long end = System.currentTimeMillis() + 15000;
			while (bindStatus < 0 && System.currentTimeMillis() < end) Thread.sleep(20);
			if (bindStatus != 0) throw new IllegalStateException("bind status " + bindStatus);
			later.scheduleAtFixedRate(() -> {
				try {
					link.pdu(Smpp.ENQUIRE, 0, seq.getAndIncrement(), new byte[0]);
				} catch (IOException e) {
					// closed
				}
			}, 30, 30, TimeUnit.SECONDS);
		}

		void read() {
			try {
				while (true) {
					Smpp.Pdu p = link.read();
					if (p.cmd == (Smpp.BIND_TRX | Smpp.RESP)) bindStatus = p.status;
					else if (p.cmd == (Smpp.SUBMIT | Smpp.RESP)) {
						event();
						Msg m = bySeq.remove(p.seq);
						inFlight.release();
						if (m != null) {
							m.resp.add(p.status);
							if (p.status == 0) {
								String gw = Smpp.cstr(p.body, new int[] { 0 });
								m.gwIds.add(gw);
								byGwId.put(gw, m);
							}
						}
					} else if (p.cmd == Smpp.DELIVER) {
						event();
						Smpp.Sm sm = Smpp.parseSm(p.body);
						if ((sm.esm & 0x04) != 0) {
							String receipt = new String(sm.sm, StandardCharsets.ISO_8859_1);
							String id = Smpp.receiptField(receipt, "id");
							Msg m = id == null ? null : byGwId.get(id);
							Map<String, Object> d = Json.obj("stat", Smpp.receiptField(receipt, "stat"), "err", Smpp.receiptField(receipt, "err"), "atMs", now());
							if (m != null) m.drs.add(d);
							else unmatched.add(Json.obj("customerDr", ssid, "id", id, "atMs", now()));
						} else {
							moReceived.add(Json.obj("cust", ssid, "numberKey", numberKey(sm.dest), "text", sm.text, "atMs", now()));
						}
						link.pdu(Smpp.DELIVER | Smpp.RESP, 0, p.seq, new byte[] { 0 });
					} else if (p.cmd == Smpp.ENQUIRE) {
						link.pdu(Smpp.ENQUIRE | Smpp.RESP, 0, p.seq, new byte[0]);
					}
				}
			} catch (Exception e) {
				if (link != null) link.open = false;
			}
		}

		@SuppressWarnings("unchecked")
		void submit(Msg m) throws Exception {
			Map<String, Object> r = m.rec;
			int dc = Smpp.dataCoding((String) r.get("ctype"));
			String ton = (String) r.get("fromTon");
			int srcTon = ton == null || !ton.matches("\\d+") ? 5 : Integer.parseInt(ton);
			String from = (String) r.get("from");
			int srcNpi = from != null && from.replace("+", "").matches("\\d+") ? 1 : 0;
			String validity = Smpp.relTime(r.get("validitySec") == null ? null : ((Number) r.get("validitySec")).longValue());
			String schedule = Smpp.relTime(r.get("scheduleSec") == null ? null : ((Number) r.get("scheduleSec")).longValue());
			int pri = r.get("pri") == null ? 0 : ((Number) r.get("pri")).intValue();
			int registered = Boolean.TRUE.equals(r.get("dr")) ? 1 : 0;
			List<Map<String, Object>> parts = (List<Map<String, Object>>) r.get("parts");
			List<String[]> chunks = new ArrayList<>(); // text, ref, total, seq
			if (parts == null || parts.isEmpty()) chunks.add(new String[] { m.text, null, null, null });
			else {
				String ref = String.valueOf(1 + Math.floorMod(m.id.hashCode(), 255));
				for (Map<String, Object> p : parts) chunks.add(new String[] { (String) p.get("text"), ref, String.valueOf(p.get("total")), String.valueOf(p.get("seq")) });
			}
			for (String[] c : chunks) {
				int d = dc;
				if (d == 0 && !Smpp.Gsm7.fits(c[0] == null ? "" : c[0])) d = 3;
				int[] udh = c[1] == null ? null : new int[] { Integer.parseInt(c[1]), Integer.parseInt(c[2]), Integer.parseInt(c[3]) };
				byte[] body = Smpp.sm("", srcTon, srcNpi, from, m.to, 0, pri, schedule, validity, registered, d, Smpp.encode(c[0], d), udh);
				inFlight.acquire();
				int s = seq.getAndIncrement();
				bySeq.put(s, m);
				link.pdu(Smpp.SUBMIT, 0, s, body);
			}
		}
	}

	Customer customer(int ssid) {
		Customer c = customers.get(ssid);
		if (c != null) return c.bindStatus == 0 ? c : null;
		String sys = customerSystemId.get(ssid);
		if (sys == null) return null;
		c = new Customer(ssid, sys);
		customers.put(ssid, c);
		try {
			c.bind();
		} catch (Exception e) {
			System.err.println("customer " + ssid + " (" + sys + ") bind failed: " + e.getMessage());
			return null;
		}
		return c;
	}

	// ---------------- the run ----------------
	String run() throws Exception {
		Files.createDirectories(out);
		if (start == 0) start = System.currentTimeMillis();
		event();
		if (vendorServer == null) startVendors();
		Set<String> neededVendors = new TreeSet<>();
		for (Msg m : msgs) {
			for (List<Map<String, Object>> l : m.attempts.values()) {
				for (Map<String, Object> a : l) {
					String sys = vendorSystemId.get(((Number) a.get("ssid")).intValue());
					if (sys != null) neededVendors.add(sys);
				}
			}
		}
		long bindEnd = System.currentTimeMillis() + waitBindSec * 1000L;
		while (System.currentTimeMillis() < bindEnd && !vendorLinks.keySet().containsAll(neededVendors)) Thread.sleep(200);
		Set<String> missing = new TreeSet<>(neededVendors);
		missing.removeAll(vendorLinks.keySet());
		long sendStart = System.currentTimeMillis();
		long maxDrMs = 0;
		for (Msg m : msgs) {
			long due = sendStart + (long) (m.t / speed);
			long wait = due - System.currentTimeMillis();
			if (wait > 0) Thread.sleep(wait);
			if ("mo".equals(m.kind)) {
				vendorMo(m);
				continue;
			}
			if (m.via != null && !m.via.contains("Server")) {
				m.skipped = "via " + m.via + " (not a customer of the SMPP Server)";
				continue;
			}
			Customer c = customer(m.cust);
			if (c == null) {
				m.skipped = customerSystemId.containsKey(m.cust) ? "customer bind failed" : "no account of customer " + m.cust;
				continue;
			}
			byNumber.computeIfAbsent(m.numberKey, k -> Collections.synchronizedList(new ArrayList<>())).add(m);
			m.sentAt = now();
			c.submit(m);
			event();
			@SuppressWarnings("unchecked")
			List<Map<String, Object>> in = (List<Map<String, Object>>) m.rec.get("inDr");
			if (in != null) for (Map<String, Object> d : in) maxDrMs = Math.max(maxDrMs, ((Number) d.get("afterMs")).longValue());
		}
		long sentAll = now();
		long limit = System.currentTimeMillis() + (maxWaitSec >= 0 ? maxWaitSec * 1000 : (long) (maxDrMs / speed) + 120_000);
		while (System.currentTimeMillis() < limit) {
			boolean done = true;
			for (Msg m : msgs) if (m.skipped == null && "mt".equals(m.kind) && m.drs.size() < m.expectedDrs) done = false;
			if (done || System.currentTimeMillis() - lastEvent.get() > idleSec * 1000L) break;
			Thread.sleep(200);
		}
		long ended = now();
		for (Customer c : customers.values()) {
			try {
				c.link.pdu(Smpp.UNBIND, 0, c.seq.getAndIncrement(), new byte[0]);
			} catch (Exception e) {
				// closed
			}
		}
		vendorServer.close();
		later.shutdownNow();
		return write(missing, sentAll, ended);
	}

	String write(Set<String> missingVendors, long sentAll, long ended) throws IOException {
		SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
		long sent = 0, respOk = 0, respFail = 0, withDr = 0, drMissing = 0, drSame = 0, drDiff = 0, mo = 0;
		Map<String, Integer> skipped = new TreeMap<>(), matchKinds = new TreeMap<>(), respStatus = new TreeMap<>();
		try (Writer w = new OutputStreamWriter(new BufferedOutputStream(Files.newOutputStream(out.resolve("run.jsonl"))), StandardCharsets.UTF_8)) {
			w.write(Json.write(Json.obj("kind", "run", "started", f.format(new Date(start)), "server", serverHost + ":" + serverPort,
					"speed", speed, "data", header, "sentAllMs", sentAll, "endedMs", ended, "missingVendors", new ArrayList<>(missingVendors))));
			w.write('\n');
			for (Msg m : msgs) {
				if (m.skipped != null) skipped.merge(m.skipped.replaceAll("\\d+", "N"), 1, Integer::sum);
				else if ("mo".equals(m.kind)) mo++;
				else {
					sent++;
					boolean ok = !m.resp.isEmpty() && m.resp.stream().allMatch(x -> x == 0);
					if (ok) respOk++;
					else respFail++;
					for (int s : m.resp) respStatus.merge(String.format("0x%02X", s), 1, Integer::sum);
					for (Map<String, Object> v : m.vendor) matchKinds.merge((String) v.get("match"), 1, Integer::sum);
					if (!m.drs.isEmpty()) withDr++;
					if (m.drs.size() < m.expectedDrs) drMissing++;
					if (!m.drs.isEmpty() && m.expectedDrs > 0) {
						if (m.finalStat.equals(m.drs.get(m.drs.size() - 1).get("stat"))) drSame++;
						else drDiff++;
					}
				}
				w.write(Json.write(Json.obj("kind", "result", "id", m.id, "type", m.kind, "cust", m.cust, "skipped", m.skipped,
						"sentAtMs", m.sentAt < 0 ? null : m.sentAt, "resp", m.resp, "gwIds", m.gwIds, "vendor", m.vendor, "drs", m.drs)));
				w.write('\n');
			}
			for (Map<String, Object> u : unmatched) {
				Map<String, Object> x = new LinkedHashMap<>(u);
				x.put("kind", "unmatched");
				w.write(Json.write(x));
				w.write('\n');
			}
			for (Map<String, Object> x : moReceived) {
				Map<String, Object> y = new LinkedHashMap<>(x);
				y.put("kind", "mo-received");
				w.write(Json.write(y));
				w.write('\n');
			}
		}
		StringBuilder b = new StringBuilder("# 回放运行\n\n");
		b.append("| 项 | 值 |\n| --- | --- |\n");
		b.append("| 开始 | ").append(f.format(new Date(start))).append(" |\n");
		b.append("| 网关 Server | ").append(serverHost).append(':').append(serverPort).append(" |\n");
		b.append("| 回放数据 | ").append(header == null ? "—" : header.get("from") + " ～ " + header.get("to") + "，" + header.get("messages") + " 条，内容 " + header.get("content")).append(" |\n");
		b.append("| 速度 | ").append(speed).append(" 倍 |\n");
		b.append("| 发完 / 结束 | ").append(sentAll / 1000).append(" 秒 / ").append(ended / 1000).append(" 秒 |\n");
		b.append("| 没有 bind 上来的通道 | ").append(missingVendors.isEmpty() ? "没有" : missingVendors.toString()).append(" |\n");
		b.append("| 客户 bind | ").append(customers.values().stream().filter(c -> c.bindStatus == 0).count()).append(" 个成功，")
				.append(customers.values().stream().filter(c -> c.bindStatus != 0).count()).append(" 个失败 |\n\n");
		b.append("| MT | 条数 |\n| --- | --- |\n");
		b.append("| 发出 | ").append(sent).append(" |\n");
		b.append("| 网关的 submit_sm_resp 都成功 | ").append(respOk).append(" |\n");
		b.append("| 有失败的 submit_sm_resp | ").append(respFail).append(" |\n");
		b.append("| 收到 DR | ").append(withDr).append(" |\n");
		b.append("| DR 比线上少 | ").append(drMissing).append(" |\n");
		b.append("| 最后一条 DR 的状态和线上相同 / 不同 | ").append(drSame).append(" / ").append(drDiff).append(" |\n");
		b.append("| MO 发出 / 客户收到 | ").append(mo).append(" / ").append(moReceived.size()).append(" |\n\n");
		b.append("**没有发的**\n\n| 原因 | 条数 |\n| --- | --- |\n");
		for (Map.Entry<String, Integer> e : skipped.entrySet()) b.append("| ").append(e.getKey()).append(" | ").append(e.getValue()).append(" |\n");
		b.append("\n**通道收到的（按和线上的对应）**\n\n| 对应 | 次数 |\n| --- | --- |\n");
		for (Map.Entry<String, Integer> e : matchKinds.entrySet()) b.append("| ").append(e.getKey()).append(" | ").append(e.getValue()).append(" |\n");
		b.append("| 认不出是哪条消息（unmatched） | ").append(unmatched.stream().filter(u -> u.containsKey("sys")).count()).append(" |\n");
		b.append("| 客户收到、认不出的 DR | ").append(unmatched.stream().filter(u -> u.containsKey("customerDr")).count()).append(" |\n");
		b.append("\n`data`：和线上同一次外发、同一个通道，按线上的结果回；`route-differs`：线上这一次是别的通道；`extra`：线上没有这么多次。后两种按默认回（成功，DR 用线上最后的状态）。\n");
		b.append("\n**网关回客户的 submit_sm_resp**\n\n| command_status | 次数 |\n| --- | --- |\n");
		for (Map.Entry<String, Integer> e : respStatus.entrySet()) b.append("| ").append(e.getKey()).append(" | ").append(e.getValue()).append(" |\n");
		String s = b.toString();
		Files.write(out.resolve("run-summary.md"), s.getBytes(StandardCharsets.UTF_8));
		return "run: sent " + sent + ", resp ok " + respOk + ", with DR " + withDr + ", DR missing " + drMissing + ", unmatched " + unmatched.size()
				+ ", skipped " + skipped + "; " + out.resolve("run-summary.md") + "\n";
	}

	// ---------------- self test: a small gateway between the customers and the channels ----------------
	/** accepts customers, relays each submit to the channel of its number (86: v1 then v2 when v1 refuses), the DRs back */
	static final class FakeGateway {
		final ServerSocket server;
		final Map<String, Smpp.Link> vendor = new ConcurrentHashMap<>();
		final Map<Integer, Object[]> pending = new ConcurrentHashMap<>(); // vendor seq -> customer link, gw id, body, next vendors
		final Map<String, Object[]> byVendorId = new ConcurrentHashMap<>(); // vendor msg id -> customer link, gw id
		final AtomicInteger ids = new AtomicInteger(), seqs = new AtomicInteger(1);

		FakeGateway(int vendorPort) throws Exception {
			server = new ServerSocket(0);
			for (String sys : new String[] { "v1sys", "v2sys" }) {
				Smpp.Link l = new Smpp.Link(new Socket("127.0.0.1", vendorPort));
				vendor.put(sys, l);
				Thread t = new Thread(() -> readVendor(l), "fake-gw-vendor");
				t.setDaemon(true);
				t.start();
				l.pdu(Smpp.BIND_TRX, 0, seqs.getAndIncrement(), Smpp.bind(sys, "replay"));
			}
			Thread a = new Thread(() -> {
				while (true) {
					try {
						Smpp.Link c = new Smpp.Link(server.accept());
						Thread t = new Thread(() -> readCustomer(c), "fake-gw-customer");
						t.setDaemon(true);
						t.start();
					} catch (IOException e) {
						return;
					}
				}
			});
			a.setDaemon(true);
			a.start();
		}

		void readCustomer(Smpp.Link c) {
			try {
				while (true) {
					Smpp.Pdu p = c.read();
					if (p.cmd == Smpp.BIND_TRX) {
						String sys = Smpp.cstr(p.body, new int[] { 0 });
						c.pdu(p.cmd | Smpp.RESP, "c1".equals(sys) ? 0 : 0x0E, p.seq, "gw\0".getBytes(StandardCharsets.US_ASCII));
					} else if (p.cmd == Smpp.SUBMIT) {
						String gw = "G" + ids.incrementAndGet();
						c.pdu(Smpp.SUBMIT | Smpp.RESP, 0, p.seq, (gw + "\0").getBytes(StandardCharsets.US_ASCII));
						forward(c, gw, p.body, new ArrayDeque<>(Arrays.asList("v1sys", "v2sys")));
					} else if (p.cmd == Smpp.ENQUIRE || p.cmd == Smpp.UNBIND) {
						c.pdu(p.cmd | Smpp.RESP, 0, p.seq, new byte[0]);
					}
				}
			} catch (Exception e) {
				// closed
			}
		}

		void forward(Smpp.Link c, String gw, byte[] body, Deque<String> next) throws IOException {
			String sys = next.poll();
			int s = seqs.getAndIncrement();
			pending.put(s, new Object[] { c, gw, body, next });
			vendor.get(sys).pdu(Smpp.SUBMIT, 0, s, body);
		}

		@SuppressWarnings("unchecked")
		void readVendor(Smpp.Link l) {
			try {
				while (true) {
					Smpp.Pdu p = l.read();
					if (p.cmd == (Smpp.SUBMIT | Smpp.RESP)) {
						Object[] x = pending.remove(p.seq);
						if (x == null) continue;
						Smpp.Link c = (Smpp.Link) x[0];
						String gw = (String) x[1];
						Deque<String> next = (Deque<String>) x[3];
						if (p.status == 0) byVendorId.put(Smpp.cstr(p.body, new int[] { 0 }), new Object[] { c, gw });
						else if (!next.isEmpty()) forward(c, gw, (byte[]) x[2], next);
						else customerDr(c, gw, "UNDELIV");
					} else if (p.cmd == Smpp.DELIVER) {
						l.pdu(Smpp.DELIVER | Smpp.RESP, 0, p.seq, new byte[] { 0 });
						Smpp.Sm sm = Smpp.parseSm(p.body);
						String receipt = new String(sm.sm, StandardCharsets.ISO_8859_1);
						Object[] x = byVendorId.get(Smpp.receiptField(receipt, "id"));
						if (x != null) customerDr((Smpp.Link) x[0], (String) x[1], Smpp.receiptField(receipt, "stat"));
					}
				}
			} catch (Exception e) {
				// closed
			}
		}

		void customerDr(Smpp.Link c, String gw, String stat) throws IOException {
			byte[] text = Smpp.receipt(gw, stat, "000").getBytes(StandardCharsets.US_ASCII);
			c.pdu(Smpp.DELIVER, 0, seqs.getAndIncrement(), Smpp.sm("", 1, 1, "x", "y", 0x04, 0, "", "", 0, 0, text, null));
		}
	}

	@SuppressWarnings("unchecked")
	static int selftest() throws Exception {
		int fail = 0;
		Path d = Files.createTempDirectory("replayrun");
		String data = String.join("\n",
				"{\"kind\":\"header\",\"messages\":4,\"from\":\"2026-12-10 10:00:00\",\"to\":\"2026-12-10 11:00:00\",\"content\":\"mask\"}",
				"{\"kind\":\"mt\",\"id\":\"m1\",\"t\":0,\"cust\":1001,\"via\":\"MultiSmppServer\",\"from\":\"Brand\",\"fromTon\":\"5\",\"to\":\"8613812345678\",\"ctype\":\"ASCII\",\"text\":\"hello one\",\"dr\":true,\"validitySec\":172800,"
						+ "\"attempts\":[{\"ssid\":2001,\"status\":2500,\"seq\":1},{\"ssid\":2002,\"status\":0,\"seq\":1,\"vendorDr\":{\"status\":10000,\"afterMs\":100}}],\"inDr\":[{\"status\":10000,\"afterMs\":300}]}",
				"{\"kind\":\"mt\",\"id\":\"m2\",\"t\":50,\"cust\":1001,\"via\":\"MultiSmppServer\",\"from\":\"Brand\",\"to\":\"8613899999999\",\"ctype\":\"UnicodeBigUnmarked\",\"text\":\"你好世界\",\"dr\":true,"
						+ "\"attempts\":[{\"ssid\":2001,\"status\":2240,\"seq\":1},{\"ssid\":2001,\"status\":0,\"seq\":1,\"vendorDr\":{\"status\":10400,\"afterMs\":50}}],\"inDr\":[{\"status\":10400,\"afterMs\":200}]}",
				"{\"kind\":\"mt\",\"id\":\"m3\",\"t\":60,\"cust\":1002,\"via\":\"MultiSmppServer\",\"from\":\"Brand\",\"to\":\"8613811111111\",\"ctype\":\"ASCII\",\"text\":\"no account\",\"dr\":true,\"attempts\":[],\"inDr\":[]}",
				"{\"kind\":\"mt\",\"id\":\"m4\",\"t\":80,\"cust\":1001,\"via\":\"MultiSmppServer\",\"from\":\"Brand\",\"to\":\"8613822222222\",\"ctype\":\"ASCII\",\"text\":\"part one part two\",\"dr\":true,\"sarTotal\":2,"
						+ "\"parts\":[{\"seq\":1,\"total\":2,\"text\":\"part one \"},{\"seq\":2,\"total\":2,\"text\":\"part two\"}],"
						+ "\"attempts\":[{\"ssid\":2001,\"status\":0,\"seq\":1,\"vendorDr\":{\"status\":10000,\"afterMs\":20}},{\"ssid\":2001,\"status\":0,\"seq\":2,\"vendorDr\":{\"status\":10000,\"afterMs\":20}}],"
						+ "\"inDr\":[{\"status\":10000,\"afterMs\":100},{\"status\":10000,\"afterMs\":100}]}",
				"{\"kind\":\"mt\",\"id\":\"m5\",\"t\":90,\"cust\":9811,\"via\":\"MultiSmppClient\",\"from\":\"1\",\"to\":\"2\",\"ctype\":\"ASCII\",\"text\":\"x\",\"attempts\":[],\"inDr\":[]}") + "\n";
		Files.write(d.resolve("data.jsonl"), data.getBytes(StandardCharsets.UTF_8));
		Files.write(d.resolve("acc.json"), ("{\"vendors\":[{\"systemId\":\"v1sys\",\"ssid\":\"2001\"},{\"systemId\":\"v2sys\",\"ssid\":\"2002\"}],"
				+ "\"customers\":[{\"systemId\":\"c1\",\"ssid\":\"1001\"}]}").getBytes(StandardCharsets.UTF_8));
		ReplayRun r = new ReplayRun();
		try (ServerSocket probe = new ServerSocket(0)) {
			r.vendorPort = probe.getLocalPort();
		}
		r.out = d.resolve("out");
		r.idleSec = 3;
		r.waitBindSec = 10;
		r.load(d.resolve("data.jsonl"), d.resolve("acc.json"));
		r.start = System.currentTimeMillis();
		r.startVendors();
		FakeGateway g = new FakeGateway(r.vendorPort);
		r.serverHost = "127.0.0.1";
		r.serverPort = g.server.getLocalPort();
		r.run();
		Map<String, Map<String, Object>> res = new HashMap<>();
		for (String l : Files.readAllLines(r.out.resolve("run.jsonl"), StandardCharsets.UTF_8)) {
			Map<String, Object> x = (Map<String, Object>) Json.parse(l);
			if ("result".equals(x.get("kind"))) res.put((String) x.get("id"), x);
		}
		List<Map<String, Object>> v1 = (List<Map<String, Object>>) res.get("m1").get("vendor");
		fail += check(v1.size() == 2 && "v1sys".equals(v1.get(0).get("sys")) && (Long) v1.get(0).get("status") == 2500 && "data".equals(v1.get(0).get("match"))
				&& "v2sys".equals(v1.get(1).get("sys")) && (Long) v1.get(1).get("status") == 0, "RR-01 m1: v1 refuses with 2500 (0x11) as in production, the gateway goes to v2: " + v1);
		List<Map<String, Object>> dr1 = (List<Map<String, Object>>) res.get("m1").get("drs");
		fail += check(dr1.size() == 1 && "DELIVRD".equals(dr1.get(0).get("stat")), "RR-02 m1: the customer gets DELIVRD from v2's DR: " + dr1);
		List<Map<String, Object>> v2 = (List<Map<String, Object>>) res.get("m2").get("vendor");
		List<Map<String, Object>> dr2 = (List<Map<String, Object>>) res.get("m2").get("drs");
		fail += check(v2.size() == 1 && (Long) v2.get(0).get("status") == 0 && dr2.size() == 1 && "UNDELIV".equals(dr2.get(0).get("stat")),
				"RR-03 m2 (UCS2): 2240 was the gateway's own, not an attempt; the channel answers the second: DR UNDELIV: " + v2 + " " + dr2);
		fail += check(String.valueOf(res.get("m3").get("skipped")).contains("no account"), "RR-04 m3: customer without an account skipped");
		List<Map<String, Object>> v4 = (List<Map<String, Object>>) res.get("m4").get("vendor");
		fail += check(v4.size() == 2 && (Long) v4.get(0).get("seq") + (Long) v4.get(1).get("seq") == 3 && v4.stream().allMatch(x -> "data".equals(x.get("match")))
				&& ((List<Object>) res.get("m4").get("drs")).size() == 2, "RR-05 m4: two segments with UDH, each matched to its attempt, two DRs: " + v4);
		fail += check(String.valueOf(res.get("m5").get("skipped")).contains("MultiSmppClient"), "RR-06 m5: via MultiSmppClient skipped");
		fail += check(r.unmatched.isEmpty(), "RR-07 nothing unmatched: " + r.unmatched);
		String sum = new String(Files.readAllBytes(r.out.resolve("run-summary.md")), StandardCharsets.UTF_8);
		fail += check(sum.contains("| 发出 | 3 |") && sum.contains("| DR 比线上少 | 0 |") && sum.contains("| 最后一条 DR 的状态和线上相同 / 不同 | 3 / 0 |"), "RR-08 summary: 3 sent, no DR missing, 3 final DRs as in production");
		fail += check(Smpp.relTime(172800L).equals("000002000000000R") && Smpp.commandStatus(2240) == null && Smpp.commandStatus(2300) == 0x45
				&& "REJECTD".equals(Smpp.stat(10800)) && "UNDELIV".equals(Smpp.stat(10402)), "RR-09 relative time, status mappings");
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
