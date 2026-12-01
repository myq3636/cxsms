package com.king.gmms.domain;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.king.framework.SystemLogger;
import com.king.message.gmms.GmmsMessage;

/**
 * The sender pool of a SenderReplacement rule of senderReplacement.cfg (docs/发送方替换sender池设计.md):
 * {@code ReplaceTo=A|B|C}, with weights {@code A:70|B:30}, number ranges as the channel's …Prefix4NewMT
 * ({@code 855%4}: 855 and 4 random digits; {@code 1586666-1586669%4}), and {@code PoolMode=random} (default, each MT
 * at random) or {@code recipient} (the recipient decides: the same recipient always gets the same one).
 */
final class SenderPool {
	private static final SystemLogger log = SystemLogger.getSystemLogger(SenderPool.class);
	private static final Pattern WEIGHT = Pattern.compile("(.+):(\\d+)");
	private static final Pattern RANGE = Pattern.compile("(\\d+)(?:-(\\d+))?%(\\d+)");

	enum Mode { RANDOM, RECIPIENT }

	/** a sender, or a number range [low, high] when low >= 0 */
	private static final class Item {
		final String sender;
		final long low, high;
		final int weight;

		Item(String sender, long low, long high, int weight) {
			this.sender = sender;
			this.low = low;
			this.high = high;
			this.weight = weight;
		}

		@Override
		public String toString() {
			return (sender != null ? sender : low + "-" + high) + (weight == 1 ? "" : ":" + weight);
		}
	}

	private final List<Item> items;
	private final int total;
	final Mode mode;

	private SenderPool(List<Item> items, Mode mode) {
		this.items = items;
		this.mode = mode;
		int t = 0;
		for (Item i : items) {
			t += i.weight;
		}
		this.total = t;
	}

	/**
	 * The pool of ReplaceTo (and PoolMode) of a rule, null when ReplaceTo is one sender as before (no |, no range, no
	 * PoolMode); an empty pool (every item wrong) when the rule is not to be used. text: the rule, for the WARNs.
	 */
	static SenderPool parse(String replaceTo, String poolMode, String text) {
		Mode mode = Mode.RANDOM;
		if (poolMode != null) {
			if ("recipient".equalsIgnoreCase(poolMode)) {
				mode = Mode.RECIPIENT;
			} else if (!"random".equalsIgnoreCase(poolMode)) {
				log.warn("{}: PoolMode {} is not random or recipient, random is used", text, poolMode);
			}
		}
		if (poolMode == null && !replaceTo.contains("|") && !RANGE.matcher(replaceTo.trim()).matches()) {
			return null;
		}
		List<Item> items = new ArrayList<Item>();
		Set<String> seen = new LinkedHashSet<String>();
		for (String raw : replaceTo.split("\\|", -1)) {
			String v = raw.trim();
			if (v.isEmpty()) {
				log.warn("{}: an empty item of ReplaceTo left out", text);
				continue;
			}
			int weight = 1;
			Matcher w = WEIGHT.matcher(v);
			if (w.matches()) {
				try {
					weight = Integer.parseInt(w.group(2));
				} catch (NumberFormatException e) {
					weight = 0;
				}
				if (weight <= 0) {
					log.warn("{}: ReplaceTo item {} left out, its weight is not a positive number", text, v);
					continue;
				}
				v = w.group(1).trim();
			} else if (v.contains(":")) {
				log.warn("{}: ReplaceTo item {} left out, its weight is not a positive number", text, v);
				continue;
			}
			if (!seen.add(v)) {
				log.warn("{}: ReplaceTo item {} written twice, the second left out", text, v);
				continue;
			}
			if (v.contains("%")) {
				long[] r = range(v);
				if (r == null) {
					log.warn("{}: ReplaceTo item {} left out: a number range is written start%digits or start-end%digits (as 855%4)", text, v);
					continue;
				}
				items.add(new Item(null, r[0], r[1], weight));
			} else {
				items.add(new Item(v, -1, -1, weight));
			}
		}
		if (items.isEmpty()) {
			log.warn("{} not used: no usable item in its ReplaceTo", text);
		}
		return new SenderPool(items, mode);
	}

	/** start%n / start-end%n: [start000…, end999…] as the channel's …Prefix4NewMT; null when written wrong */
	static long[] range(String v) {
		Matcher m = RANGE.matcher(v);
		if (!m.matches()) {
			return null;
		}
		String start = m.group(1), end = m.group(2) == null ? m.group(1) : m.group(2);
		int digits = Integer.parseInt(m.group(3));
		if (digits < 1 || digits > 15 || start.length() + digits > 18 || end.length() + digits > 18) {
			return null;
		}
		StringBuilder lo = new StringBuilder(start), hi = new StringBuilder(end);
		for (int i = 0; i < digits; i++) {
			lo.append('0');
			hi.append('9');
		}
		long l = Long.parseLong(lo.toString()), h = Long.parseLong(hi.toString());
		return l <= h ? new long[] { l, h } : null;
	}

	boolean isEmpty() {
		return items.isEmpty();
	}

	/** a sender of the pool for msg: at random, or by its recipient */
	String pick(GmmsMessage msg) {
		long h;
		if (mode == Mode.RECIPIENT) {
			String r = msg.getRecipientAddress() == null ? "" : msg.getRecipientAddress().trim();
			h = hash(r.startsWith("+") ? r.substring(1) : r);
		} else {
			h = ThreadLocalRandom.current().nextLong();
		}
		long w = Math.floorMod(h, (long) total);
		Item chosen = items.get(items.size() - 1);
		for (Item i : items) {
			if (w < i.weight) {
				chosen = i;
				break;
			}
			w -= i.weight;
		}
		if (chosen.sender != null) {
			return chosen.sender;
		}
		// a number of the range: another draw, independent of the one choosing the item
		long n = mode == Mode.RECIPIENT ? mix(h) : ThreadLocalRandom.current().nextLong();
		return String.valueOf(chosen.low + Math.floorMod(n, chosen.high - chosen.low + 1));
	}

	/** FNV-1a 64 of the recipient, spread by mix */
	static long hash(String s) {
		long h = 0xcbf29ce484222325L;
		for (byte b : s.getBytes(StandardCharsets.UTF_8)) {
			h ^= b;
			h *= 0x100000001b3L;
		}
		return mix(h);
	}

	/** splitmix64 finaliser */
	static long mix(long z) {
		z = (z ^ (z >>> 30)) * 0xbf58476d1ce4e5b9L;
		z = (z ^ (z >>> 27)) * 0x94d049bb133111ebL;
		return z ^ (z >>> 31);
	}

	@Override
	public String toString() {
		return items + " " + mode.name().toLowerCase();
	}
}
