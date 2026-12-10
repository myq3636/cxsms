package replay;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.SecureRandom;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Masking of the replay data (docs/CDR回放第二阶段说明.md 3): keyed (HMAC-SHA256), so the same number always becomes
 * the same masked number, and nobody without the key can go back. The key stays where the CDRs are.
 * <ul>
 * <li>numbers: the first keepDigits digits stay (country, operator range: routing, number rules, MNP use them), the
 * other digits are replaced, the length stays;</li>
 * <li>content, mode "mask": every letter becomes another letter of the same kind (ASCII lower / upper case, the same
 * Unicode block), every digit another digit; blanks, punctuation, symbols and the GSM 7-bit letters (é, Δ: they decide
 * GSM or UCS2) stay, so the length, the encoding and the number of parts stay. Position-keyed per message: a part of a
 * long message masks to the same text as that piece of the whole message. Mode "keep": as it is; "length": only "x"s.</li>
 * </ul>
 */
public final class Masker {
	public enum Content { KEEP, MASK, LENGTH }

	/** the GSM 03.38 letters outside ASCII: kept, they decide GSM 7-bit or UCS2 */
	private static final String GSM_NON_ASCII = "£¥èéùìòÇØøÅåΔΦΓΛΩΠΨΣΘΞÆæßÉÄÖÑÜ§¿äöñüà€";

	private final Mac mac;
	private final int keepDigits;
	private final Content content;

	public Masker(byte[] key, int keepDigits, Content content) throws Exception {
		mac = Mac.getInstance("HmacSHA256");
		mac.init(new SecretKeySpec(key, "HmacSHA256"));
		this.keepDigits = keepDigits;
		this.content = content;
	}

	/** a new random key, hex, in a file only the owner can read */
	public static void newKey(Path file) throws Exception {
		byte[] k = new byte[32];
		new SecureRandom().nextBytes(k);
		StringBuilder b = new StringBuilder();
		for (byte x : k) b.append(String.format("%02x", x));
		Files.write(file, (b + "\n").getBytes(StandardCharsets.US_ASCII), StandardOpenOption.CREATE_NEW);
		try {
			Files.setPosixFilePermissions(file, java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"));
		} catch (UnsupportedOperationException e) {
			// not a POSIX file system
		}
	}

	public static byte[] readKey(Path file) throws Exception {
		String h = new String(Files.readAllBytes(file), StandardCharsets.US_ASCII).trim();
		if (h.length() < 32 || !h.matches("[0-9a-fA-F]+")) throw new IllegalArgumentException("key file: hex, at least 16 bytes");
		byte[] k = new byte[h.length() / 2];
		for (int i = 0; i < k.length; i++) k[i] = (byte) Integer.parseInt(h.substring(2 * i, 2 * i + 2), 16);
		return k;
	}

	private synchronized byte[] hmac(String s) {
		return mac.doFinal(s.getBytes(StandardCharsets.UTF_8));
	}

	/** a phone number: the first keepDigits digits stay, the others are replaced; '+', blanks stay */
	public String number(String n) {
		if (n == null || n.isEmpty()) return n;
		String digits = n.replaceAll("[^0-9]", "");
		if (digits.length() <= keepDigits) return n;
		byte[] h = hmac("n:" + digits);
		StringBuilder b = new StringBuilder(n.length());
		int d = 0, hi = 0;
		for (int i = 0; i < n.length(); i++) {
			char c = n.charAt(i);
			if (c >= '0' && c <= '9') {
				if (d++ < keepDigits) b.append(c);
				else b.append((char) ('0' + Math.floorMod(h[hi++ % h.length] + (hi / h.length) * 7, 10)));
			} else b.append(c);
		}
		return b.toString();
	}

	/** a sender: numbers longer than 6 digits like {@link #number}; short codes and names stay (routing, sender rules) */
	public String sender(String s) {
		if (s == null) return null;
		String d = s.startsWith("+") ? s.substring(1) : s;
		if (d.length() > 6 && d.chars().allMatch(Character::isDigit)) return number(s);
		return s;
	}

	/** the content of message msgId, the piece starting at offset (0 for the whole message) */
	public String text(String t, String msgId, int offset) {
		if (t == null || content == Content.KEEP) return t;
		StringBuilder b = new StringBuilder(t.length());
		if (content == Content.LENGTH) {
			for (int i = 0; i < t.length(); i++) {
				char c = t.charAt(i);
				b.append(Character.isWhitespace(c) || GSM_NON_ASCII.indexOf(c) >= 0 || c > 0x7f && !Character.isLetter(c) ? c : c > 0x7f ? '中' : 'x');
			}
			return b.toString();
		}
		byte[] h = null;
		int block = -1;
		for (int i = 0; i < t.length(); i++) {
			int pos = offset + i;
			if (pos / 32 != block) {
				block = pos / 32;
				h = hmac("t:" + msgId + ":" + block);
			}
			int r = h[pos % 32] & 0xff;
			char c = t.charAt(i);
			if (c >= 'a' && c <= 'z') b.append((char) ('a' + r % 26));
			else if (c >= 'A' && c <= 'Z') b.append((char) ('A' + r % 26));
			else if (c >= '0' && c <= '9') b.append((char) ('0' + r % 10));
			else if (c > 0x7f && GSM_NON_ASCII.indexOf(c) < 0 && Character.isLetter(c) && !Character.isSurrogate(c)) b.append(sameBlock(c, r));
			else b.append(c);
		}
		return b.toString();
	}

	/** another letter of the same Unicode block (CJK stays CJK, Cyrillic Cyrillic) */
	private static char sameBlock(char c, int r) {
		Character.UnicodeBlock blk = Character.UnicodeBlock.of(c);
		int base = c & ~0xff;
		for (int k = 0; k < 256; k++) {
			char x = (char) (base + ((r + k * 37) & 0xff));
			if (x != c && Character.isLetter(x) && Character.UnicodeBlock.of(x) == blk && GSM_NON_ASCII.indexOf(x) < 0) return x;
		}
		return c;
	}
}
