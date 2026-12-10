package replay;

import java.util.*;

/** A minimal JSON writer and reader for the replay data (objects, arrays, strings, numbers, booleans, null). */
public final class Json {
	private Json() {
	}

	public static String write(Object o) {
		StringBuilder b = new StringBuilder();
		write(b, o);
		return b.toString();
	}

	@SuppressWarnings("unchecked")
	static void write(StringBuilder b, Object o) {
		if (o == null) b.append("null");
		else if (o instanceof String) str(b, (String) o);
		else if (o instanceof Number || o instanceof Boolean) b.append(o);
		else if (o instanceof Map) {
			b.append('{');
			boolean first = true;
			for (Map.Entry<String, Object> e : ((Map<String, Object>) o).entrySet()) {
				if (e.getValue() == null) continue;
				if (!first) b.append(',');
				first = false;
				str(b, e.getKey());
				b.append(':');
				write(b, e.getValue());
			}
			b.append('}');
		} else if (o instanceof Collection) {
			b.append('[');
			boolean first = true;
			for (Object x : (Collection<Object>) o) {
				if (!first) b.append(',');
				first = false;
				write(b, x);
			}
			b.append(']');
		} else str(b, o.toString());
	}

	static void str(StringBuilder b, String s) {
		b.append('"');
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			switch (c) {
			case '"': b.append("\\\""); break;
			case '\\': b.append("\\\\"); break;
			case '\n': b.append("\\n"); break;
			case '\r': b.append("\\r"); break;
			case '\t': b.append("\\t"); break;
			default:
				if (c < 0x20) b.append(String.format("\\u%04x", (int) c));
				else b.append(c);
			}
		}
		b.append('"');
	}

	/** an ordered map for writing: obj("a", 1, "b", "x") */
	public static Map<String, Object> obj(Object... kv) {
		Map<String, Object> m = new LinkedHashMap<>();
		for (int i = 0; i + 1 < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
		return m;
	}

	// ---------------- reading ----------------
	public static Object parse(String s) {
		int[] p = { 0 };
		Object o = value(s, p);
		ws(s, p);
		if (p[0] != s.length()) throw new IllegalArgumentException("JSON: text after the value at " + p[0]);
		return o;
	}

	static void ws(String s, int[] p) {
		while (p[0] < s.length() && Character.isWhitespace(s.charAt(p[0]))) p[0]++;
	}

	static Object value(String s, int[] p) {
		ws(s, p);
		if (p[0] >= s.length()) throw new IllegalArgumentException("JSON: end of text");
		char c = s.charAt(p[0]);
		if (c == '{') {
			Map<String, Object> m = new LinkedHashMap<>();
			p[0]++;
			ws(s, p);
			if (s.charAt(p[0]) == '}') {
				p[0]++;
				return m;
			}
			while (true) {
				ws(s, p);
				String k = (String) value(s, p);
				ws(s, p);
				expect(s, p, ':');
				m.put(k, value(s, p));
				ws(s, p);
				if (s.charAt(p[0]) == ',') p[0]++;
				else {
					expect(s, p, '}');
					return m;
				}
			}
		}
		if (c == '[') {
			List<Object> l = new ArrayList<>();
			p[0]++;
			ws(s, p);
			if (s.charAt(p[0]) == ']') {
				p[0]++;
				return l;
			}
			while (true) {
				l.add(value(s, p));
				ws(s, p);
				if (s.charAt(p[0]) == ',') p[0]++;
				else {
					expect(s, p, ']');
					return l;
				}
			}
		}
		if (c == '"') {
			StringBuilder b = new StringBuilder();
			p[0]++;
			while (true) {
				char x = s.charAt(p[0]++);
				if (x == '"') return b.toString();
				if (x == '\\') {
					char e = s.charAt(p[0]++);
					switch (e) {
					case 'n': b.append('\n'); break;
					case 'r': b.append('\r'); break;
					case 't': b.append('\t'); break;
					case 'b': b.append('\b'); break;
					case 'f': b.append('\f'); break;
					case 'u': b.append((char) Integer.parseInt(s.substring(p[0], p[0] + 4), 16)); p[0] += 4; break;
					default: b.append(e);
					}
				} else b.append(x);
			}
		}
		if (s.startsWith("true", p[0])) { p[0] += 4; return Boolean.TRUE; }
		if (s.startsWith("false", p[0])) { p[0] += 5; return Boolean.FALSE; }
		if (s.startsWith("null", p[0])) { p[0] += 4; return null; }
		int st = p[0];
		while (p[0] < s.length() && "+-0123456789.eE".indexOf(s.charAt(p[0])) >= 0) p[0]++;
		String n = s.substring(st, p[0]);
		if (n.isEmpty()) throw new IllegalArgumentException("JSON: unexpected '" + c + "' at " + st);
		return n.contains(".") || n.contains("e") || n.contains("E") ? (Object) Double.parseDouble(n) : (Object) Long.parseLong(n);
	}

	static void expect(String s, int[] p, char c) {
		if (s.charAt(p[0]) != c) throw new IllegalArgumentException("JSON: expected '" + c + "' at " + p[0]);
		p[0]++;
	}
}
