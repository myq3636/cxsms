package replay;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.zip.GZIPInputStream;

/** The gateway CDR line (CDRManager.makeCDR): columns, the CSV reader, file listing. */
public final class Cdr {
	private Cdr() {
	}

	// columns, 0-based
	public static final int TYPE = 1, IN_MSGID = 4, OUT_MSGID = 5, OSSID = 6, RSSID = 7, SIZE = 10, ORIG_SENDER = 11,
			SENDER_TYPE = 12, MNCMCC = 13, SENDER = 14, RECIPIENT = 15, TIMESTAMP = 16, EXPIRY = 17, DR_WANTED = 18,
			PRIORITY = 19, CTYPE = 20, TEXT = 21, STATUS = 22, STATUS_TEXT = 23, PATH = 26, MILTER = 28, OOPERATOR = 29,
			ROPERATOR = 30, MSGID = 35, SPLIT = 36, SAR_REF = 37, SAR_TOTAL = 38, SAR_SEQ = 39, MILLIS = 40, IN_CSM = 41,
			SERVICE_TYPE = 42, SCHEDULE = 43, RETRY = 44, COLUMNS = 45;
	/** FakeDr.GIVEN_BIT (15, counted from 1) in the MilterActionCode column */
	public static final int FAKE_DR_BIT = 1 << 14;

	public static final String[] TYPES = { "IN_SUBMIT", "IN_SUBMIT_PARTIAL", "OUT_SUBMIT", "OUT_DELI_REP", "IN_DELI_REP",
			"IN_DELI", "IN_DELI_PARTIAL", "OUT_DELI", "IN_READ_REPLY_REP", "OUT_READ_REPLY_REP" };
	public static final byte IS = 0, ISP = 1, OS = 2, ODR = 3, IDR = 4, ID = 5, IDP = 6, OD = 7;
	private static final Map<String, Byte> TYPE_CODE = new HashMap<>();
	static {
		for (byte i = 0; i < TYPES.length; i++) TYPE_CODE.put(TYPES[i], i);
	}

	/** the type code, or null for a type not in TYPES */
	public static Byte type(String name) {
		return TYPE_CODE.get(name);
	}

	/** the MsgID column; on a backup route CDRManager.cdrMsgId adds "-{rssid}" */
	public static String baseId(String id) {
		if (id == null || id.isEmpty()) return null;
		int dash = id.lastIndexOf('-');
		if (dash > 0 && id.substring(dash + 1).chars().allMatch(Character::isDigit) && id.indexOf('_') >= 0 && id.indexOf('_') < dash) {
			return id.substring(0, dash);
		}
		return id;
	}

	public static long num(String s, long dflt) {
		if (s == null || s.isEmpty() || "NULL".equals(s)) return dflt;
		try {
			return Long.parseLong(s.trim());
		} catch (NumberFormatException e) {
			return dflt;
		}
	}

	/** "yyyy-MM-dd HH:mm[:ss]" */
	public static long time(String s) throws java.text.ParseException {
		return new SimpleDateFormat(s.length() > 16 ? "yyyy-MM-dd HH:mm:ss" : "yyyy-MM-dd HH:mm").parse(s).getTime();
	}

	/** a date column ("yyyy-MM-dd HH:mm:ss" or NULL), -1 when none */
	public static long date(String s) {
		if (s == null || "NULL".equals(s) || s.isEmpty()) return -1;
		try {
			return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").parse(s).getTime();
		} catch (java.text.ParseException e) {
			return -1;
		}
	}

	/** the CDR files of a file or directory (directory: files with ".cdr" in the name, sorted) */
	public static List<Path> files(Path p) throws IOException {
		List<Path> l = new ArrayList<>();
		if (Files.isDirectory(p)) {
			try (DirectoryStream<Path> ds = Files.newDirectoryStream(p)) {
				for (Path f : ds) if (Files.isRegularFile(f) && f.getFileName().toString().contains(".cdr")) l.add(f);
			}
			Collections.sort(l);
		} else {
			l.add(p);
		}
		return l;
	}

	public static Reader open(Path p) throws IOException {
		InputStream in = new BufferedInputStream(Files.newInputStream(p), 1 << 16);
		if (p.toString().endsWith(".gz")) in = new GZIPInputStream(in, 1 << 16);
		return new InputStreamReader(in, StandardCharsets.UTF_8);
	}

	/** CSV of CDRManager: "..." with "" for a quote, fields may span lines; NULL (unquoted) becomes null */
	public static final class CsvReader {
		final Reader r;
		int peeked = -2;

		public CsvReader(Reader r) {
			this.r = r;
		}

		int read() throws IOException {
			if (peeked != -2) {
				int c = peeked;
				peeked = -2;
				return c;
			}
			return r.read();
		}

		/** the fields of the next record, null at the end */
		public List<String> next() throws IOException {
			List<String> f = new ArrayList<>(COLUMNS);
			StringBuilder cur = new StringBuilder();
			boolean quoted = false, inQuotes = false, any = false;
			while (true) {
				int c = read();
				if (c == -1) {
					if (!any && cur.length() == 0 && f.isEmpty()) return null;
					add(f, cur, quoted);
					return f;
				}
				any = true;
				if (inQuotes) {
					if (c == '"') {
						int d = read();
						if (d == '"') cur.append('"');
						else {
							inQuotes = false;
							peeked = d;
						}
					} else cur.append((char) c);
				} else if (c == '"' && cur.length() == 0) {
					inQuotes = true;
					quoted = true;
				} else if (c == ',') {
					add(f, cur, quoted);
					cur.setLength(0);
					quoted = false;
				} else if (c == '\n') {
					if (f.isEmpty() && cur.length() == 0) {
						any = false;
						continue; // empty line
					}
					add(f, cur, quoted);
					return f;
				} else if (c != '\r') cur.append((char) c);
			}
		}

		static void add(List<String> f, StringBuilder cur, boolean quoted) {
			String s = cur.toString();
			f.add(!quoted && "NULL".equals(s) ? null : s);
		}
	}

	/** the content column: CDRManager doubles backslashes (GmmsUtility.modifybackslash mode 1) */
	public static String text(String col) {
		return col == null ? null : col.replace("\\\\", "\\");
	}

	/** a CDR line as the gateway writes it, for the self tests */
	public static String line(String type, String msgId, int ossid, int rssid, int status, String text, long t, int milter, int retry) {
		String[] c = new String[COLUMNS];
		Arrays.fill(c, "0");
		c[TYPE] = type; c[IN_MSGID] = "\"in\""; c[OUT_MSGID] = "NULL"; c[OSSID] = "" + ossid; c[RSSID] = "" + rssid;
		c[ORIG_SENDER] = "NULL"; c[SENDER_TYPE] = "5"; c[MNCMCC] = "NULL";
		c[SENDER] = "\"Brand\""; c[RECIPIENT] = "8613812345678"; c[TIMESTAMP] = "2026-12-10 10:00:00";
		c[EXPIRY] = "2026-12-12 10:00:00"; c[DR_WANTED] = "1"; c[CTYPE] = "\"ASCII\"";
		c[TEXT] = "\"" + text.replace("\\", "\\\\").replace("\"", "\"\"") + "\""; c[STATUS] = "" + status; c[STATUS_TEXT] = "x";
		c[PATH] = "\"MultiSmppServer1:CoreEngine1\""; c[MILTER] = "" + milter; c[MSGID] = "\"" + msgId + "\"";
		c[SAR_REF] = "NULL"; c[SAR_TOTAL] = "1"; c[SAR_SEQ] = "1"; c[MILLIS] = "" + t; c[SERVICE_TYPE] = "0";
		c[SCHEDULE] = "NULL"; c[RETRY] = "" + retry;
		return String.join(",", c) + "\n";
	}
}
