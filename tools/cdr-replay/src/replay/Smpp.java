package replay;

import java.io.*;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;

/** The SMPP 3.4 the simulators need (as regression/routetest RouteCase does it): PDUs, submit_sm, receipts, GSM 7-bit. */
public final class Smpp {
	private Smpp() {
	}

	public static final int BIND_RX = 1, BIND_TX = 2, BIND_TRX = 9, SUBMIT = 4, DELIVER = 5, ENQUIRE = 0x15, UNBIND = 6, RESP = 0x80000000;

	/** one connection: PDUs written whole, one at a time */
	public static final class Link {
		public final Socket s;
		final DataOutputStream out;
		final DataInputStream in;
		public volatile boolean open = true;

		public Link(Socket s) throws IOException {
			this.s = s;
			s.setTcpNoDelay(true);
			out = new DataOutputStream(new BufferedOutputStream(s.getOutputStream()));
			in = new DataInputStream(new BufferedInputStream(s.getInputStream()));
		}

		public synchronized void pdu(int cmd, int status, int seq, byte[] body) throws IOException {
			out.writeInt(16 + body.length);
			out.writeInt(cmd);
			out.writeInt(status);
			out.writeInt(seq);
			out.write(body);
			out.flush();
		}

		/** {cmd, status, seq} and the body */
		public Pdu read() throws IOException {
			int len = in.readInt(), cmd = in.readInt(), st = in.readInt(), seq = in.readInt();
			if (len < 16 || len > 1 << 20) throw new IOException("bad PDU length " + len);
			byte[] body = new byte[len - 16];
			in.readFully(body);
			return new Pdu(cmd, st, seq, body);
		}

		public void close() {
			open = false;
			try {
				s.close();
			} catch (IOException e) {
				// closed
			}
		}
	}

	public static final class Pdu {
		public final int cmd, status, seq;
		public final byte[] body;

		Pdu(int cmd, int status, int seq, byte[] body) {
			this.cmd = cmd;
			this.status = status;
			this.seq = seq;
			this.body = body;
		}
	}

	public static String cstr(byte[] b, int[] i) {
		int s = i[0];
		while (i[0] < b.length && b[i[0]] != 0) i[0]++;
		String r = new String(b, s, i[0] - s, StandardCharsets.ISO_8859_1);
		i[0]++;
		return r;
	}

	static void cstr(ByteArrayOutputStream b, String s) {
		if (s != null) {
			byte[] x = s.getBytes(StandardCharsets.ISO_8859_1);
			b.write(x, 0, x.length);
		}
		b.write(0);
	}

	public static byte[] bind(String systemId, String password) {
		ByteArrayOutputStream b = new ByteArrayOutputStream();
		cstr(b, systemId);
		cstr(b, password);
		cstr(b, "");
		b.write(0x34);
		b.write(0);
		b.write(0);
		cstr(b, "");
		return b.toByteArray();
	}

	/** a submit_sm or deliver_sm as parsed from the wire */
	public static final class Sm {
		public String serviceType, source, dest, schedule, validity;
		public int sourceTon, sourceNpi, esm, priority, registered, dc, udhRef = -1, udhTotal = 1, udhSeq = 1;
		public byte[] sm;
		public String text;
	}

	public static Sm parseSm(byte[] body) {
		int[] i = { 0 };
		Sm x = new Sm();
		x.serviceType = cstr(body, i);
		x.sourceTon = body[i[0]++] & 0xff;
		x.sourceNpi = body[i[0]++] & 0xff;
		x.source = cstr(body, i);
		i[0] += 2;
		x.dest = cstr(body, i);
		x.esm = body[i[0]++] & 0xff;
		i[0]++; // protocol_id
		x.priority = body[i[0]++] & 0xff;
		x.schedule = cstr(body, i);
		x.validity = cstr(body, i);
		x.registered = body[i[0]++] & 0xff;
		i[0]++; // replace_if_present
		x.dc = body[i[0]++] & 0xff;
		i[0]++; // sm_default_msg_id
		int n = body[i[0]++] & 0xff;
		byte[] sm = Arrays.copyOfRange(body, i[0], i[0] + n);
		i[0] += n;
		while (i[0] + 4 <= body.length) { // message_payload, SAR
			int tag = ((body[i[0]] & 0xff) << 8) | (body[i[0] + 1] & 0xff), l = ((body[i[0] + 2] & 0xff) << 8) | (body[i[0] + 3] & 0xff);
			int v = i[0] + 4;
			if (tag == 0x0424 && sm.length == 0) sm = Arrays.copyOfRange(body, v, v + l);
			if (tag == 0x020C) x.udhRef = l == 2 ? ((body[v] & 0xff) << 8) | (body[v + 1] & 0xff) : body[v] & 0xff;
			if (tag == 0x020E) x.udhTotal = body[v] & 0xff;
			if (tag == 0x020F) x.udhSeq = body[v] & 0xff;
			i[0] += 4 + l;
		}
		int from = 0;
		if ((x.esm & 0x40) != 0 && sm.length > 0) { // UDH: concatenation IE 0x00 or 0x08
			int udhl = sm[0] & 0xff;
			for (int j = 1; j + 1 < 1 + udhl;) {
				int ie = sm[j] & 0xff, il = sm[j + 1] & 0xff;
				if (ie == 0x00 && il == 3) { x.udhRef = sm[j + 2] & 0xff; x.udhTotal = sm[j + 3] & 0xff; x.udhSeq = sm[j + 4] & 0xff; }
				if (ie == 0x08 && il == 4) { x.udhRef = ((sm[j + 2] & 0xff) << 8) | (sm[j + 3] & 0xff); x.udhTotal = sm[j + 4] & 0xff; x.udhSeq = sm[j + 5] & 0xff; }
				j += 2 + il;
			}
			from = Math.min(sm.length, 1 + udhl);
		}
		x.sm = Arrays.copyOfRange(sm, from, sm.length);
		x.text = decode(x.sm, x.dc);
		return x;
	}

	/** the text of a short message by its data_coding; data_coding 0 as GSM 7-bit (unpacked) when it reads as such */
	public static String decode(byte[] sm, int dc) {
		if (dc == 8) return new String(sm, StandardCharsets.UTF_16BE);
		if (dc == 0) {
			boolean septets = true;
			for (byte b : sm) if ((b & 0x80) != 0) septets = false;
			return septets ? Gsm7.text(sm) : new String(sm, StandardCharsets.ISO_8859_1);
		}
		return new String(sm, StandardCharsets.ISO_8859_1);
	}

	/** the CDR ContentType: data_coding and the bytes */
	public static int dataCoding(String ctype) {
		if (ctype == null) return 0;
		String c = ctype.toLowerCase();
		if (c.contains("unicode") || c.contains("ucs") || c.contains("utf-16") || c.contains("utf16") || c.contains("utf-8") || c.contains("gb")) return 8;
		if (c.contains("8859-1") || c.contains("latin")) return 3;
		return 0;
	}

	public static byte[] encode(String text, int dc) {
		if (text == null) return new byte[0];
		if (dc == 8) return text.getBytes(StandardCharsets.UTF_16BE);
		if (dc == 0) return Gsm7.unpacked(text);
		return text.getBytes(StandardCharsets.ISO_8859_1);
	}

	/** submit_sm or deliver_sm; udh: the concatenation header (ref, total, seq) or null */
	public static byte[] sm(String serviceType, int srcTon, int srcNpi, String src, String dest, int esm, int priority, String schedule,
			String validity, int registered, int dc, byte[] content, int[] udh) {
		ByteArrayOutputStream b = new ByteArrayOutputStream();
		cstr(b, serviceType);
		b.write(srcTon);
		b.write(srcNpi);
		cstr(b, src);
		b.write(1);
		b.write(1);
		cstr(b, dest);
		b.write(esm | (udh != null ? 0x40 : 0));
		b.write(0);
		b.write(priority);
		cstr(b, schedule);
		cstr(b, validity);
		b.write(registered);
		b.write(0);
		b.write(dc);
		b.write(0);
		byte[] sm = content;
		if (udh != null) {
			ByteArrayOutputStream u = new ByteArrayOutputStream();
			u.write(5); u.write(0); u.write(3); u.write(udh[0] & 0xff); u.write(udh[1]); u.write(udh[2]);
			u.write(content, 0, content.length);
			sm = u.toByteArray();
		}
		if (sm.length <= 254) {
			b.write(sm.length);
			b.write(sm, 0, sm.length);
		} else { // message_payload
			b.write(0);
			b.write(0x04); b.write(0x24); b.write(sm.length >> 8); b.write(sm.length & 0xff);
			b.write(sm, 0, sm.length);
		}
		return b.toByteArray();
	}

	/** SMPP relative time ("YYMMDDhhmmss000R") of seconds; null for none */
	public static String relTime(Long sec) {
		if (sec == null || sec <= 0) return "";
		long s = sec;
		long days = s / 86400, h = s % 86400 / 3600, m = s % 3600 / 60, ss = s % 60;
		long years = days / 365, rest = days % 365, months = rest / 30, d = rest % 30;
		return String.format("%02d%02d%02d%02d%02d%02d000R", Math.min(years, 99), months, d, h, m, ss);
	}

	/** the receipt text of a vendor DR */
	public static String receipt(String id, String stat, String err) {
		String now = new SimpleDateFormat("yyMMddHHmm").format(new Date());
		boolean ok = "DELIVRD".equals(stat);
		return "id:" + id + " sub:001 dlvrd:" + (ok ? "001" : "000") + " submit date:" + now + " done date:" + now + " stat:" + stat + " err:" + err + " text:";
	}

	public static String receiptField(String receipt, String name) {
		int i = receipt.indexOf(name + ":");
		if (i < 0) return null;
		int s = i + name.length() + 1, e = receipt.indexOf(' ', s);
		return receipt.substring(s, e < 0 ? receipt.length() : e);
	}

	// ---------------- statuses ----------------
	/** the command_status a channel answers for an internal submit status (SMPPRespStatus.getGmmsStatus backwards); null: the gateway's own, not a channel's */
	public static Integer commandStatus(int internal) {
		switch (internal) {
		case 0: return 0;
		case 2010: return 0x03;    // OPER_UNAVAILABLE
		case 2100: return 0x0C;    // INVALID_MSG_FIELD
		case 2110: return 0x0A;    // SENDER_ADDR_ERROR
		case 2120: return 0x0B;    // RECIPIENT_ADDR_ERROR
		case 2200: return 0x66;    // POLICY_DENIED
		case 2300: return 0x45;    // UNDELIVERED
		case 2500: return 0x11;    // COMMUNICATION_ERROR
		case 2600: return 0x58;    // Throttled
		case 3000: return 0x08;    // SERVER_ERROR
		case 5000: return 0x0E;    // AUTHENTICATION_ERROR
		case 9000: return 0x6F;    // UNKNOWN_ERROR (any code not mapped)
		default: return null;
		}
	}

	/** the receipt stat of an internal DR status (DrErrorConfig.stateOf) */
	public static String stat(int status) {
		if (status == 10000) return "DELIVRD";
		if (status == 10001) return "ACCEPTD";
		if (status == 10105) return "ENROUTE";
		if (status / 100 == 102) return "EXPIRED";
		if (status / 100 == 103) return "DELETED";
		if (status / 100 == 104) return "UNDELIV";
		if (status / 100 == 105 || status / 100 == 107 || status / 100 == 108) return "REJECTD";
		return "UNKNOWN";
	}

	// ---------------- GSM 03.38 ----------------
	public static final class Gsm7 {
		static final String BASIC = "@£$¥èéùìòÇ\nØø\rÅåΔ_ΦΓΛΩΠΨΣΘΞ\u001bÆæßÉ"
				+ " !\"#¤%&'()*+,-./0123456789:;<=>?¡ABCDEFGHIJKLMNOPQRSTUVWXYZÄÖÑÜ§¿abcdefghijklmnopqrstuvwxyzäöñüà";
		static final String EXT_CHARS = "\f^{}\\[~]|€";
		static final int[] EXT_CODES = { 0x0A, 0x14, 0x28, 0x29, 0x2F, 0x3C, 0x3D, 0x3E, 0x40, 0x65 };

		public static boolean fits(String t) {
			for (char ch : t.toCharArray()) if (BASIC.indexOf(ch) < 0 && EXT_CHARS.indexOf(ch) < 0) return false;
			return true;
		}

		static byte[] unpacked(String t) {
			ByteArrayOutputStream b = new ByteArrayOutputStream();
			for (char ch : t.toCharArray()) {
				int e = EXT_CHARS.indexOf(ch);
				if (e >= 0) { b.write(0x1B); b.write(EXT_CODES[e]); continue; }
				int i = BASIC.indexOf(ch);
				b.write(i >= 0 ? i : 0x3F);
			}
			return b.toByteArray();
		}

		static String text(byte[] septets) {
			StringBuilder s = new StringBuilder();
			for (int i = 0; i < septets.length; i++) {
				int v = septets[i] & 0x7F;
				if (v == 0x1B && i + 1 < septets.length) {
					int n = septets[++i] & 0x7F, e = -1;
					for (int j = 0; j < EXT_CODES.length; j++) if (EXT_CODES[j] == n) e = j;
					s.append(e >= 0 ? EXT_CHARS.charAt(e) : '?');
				} else s.append(BASIC.charAt(v));
			}
			return s.toString();
		}
	}
}
