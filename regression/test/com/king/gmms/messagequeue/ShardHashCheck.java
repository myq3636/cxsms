package com.king.gmms.messagequeue;

import java.util.Random;

/**
 * ShardHash: keys of phone numbers spread evenly over 64 shards (String.hashCode alone piled them up on a few: PF007),
 * and the same key always gives the same shard.
 */
public class ShardHashCheck {
	static int failures = 0;

	static void check(boolean ok, String what) {
		System.out.println((ok ? "PASS " : "FAIL ") + what);
		if (!ok) failures++;
	}

	public static void main(String[] args) {
		int shards = 64, keys = 640000;
		int[] mixed = new int[shards], plain = new int[shards];
		Random r = new Random(7);
		for (int i = 0; i < keys; i++) {
			String key = "9981_MKT_86138" + String.format("%08d", r.nextInt(100000000));
			mixed[ShardHash.of(key, shards)]++;
			plain[(key.hashCode() & Integer.MAX_VALUE) % shards]++;
		}
		check(ratio(plain) > 2.0, "SH-01 String.hashCode % 64 on phone numbers: busiest / emptiest shard = "
				+ String.format("%.2f", ratio(plain)) + " (the old spread)");
		check(ratio(mixed) < 1.1, "SH-02 ShardHash: busiest / emptiest shard = " + String.format("%.2f", ratio(mixed)));
		String csm = "9971_MKT_8613857543388_42";
		check(ShardHash.of(csm, shards) == ShardHash.of(new String(csm.toCharArray()), shards) && ShardHash.of(csm, 1) == 0
				&& ShardHash.of(null, shards) == 0, "SH-03 same key, same shard; one shard or no key: 0");
		// ---- StreamShards: an ssid on S of the shards, the ssids spread over all of them ----
		java.util.Set<Integer> one = new java.util.HashSet<>();
		boolean same = true;
		for (int i = 0; i < 10000; i++) {
			String key = "20007_MC0007_870007" + String.format("%07d", r.nextInt(10000000));
			int g = ShardHash.of(20007, key, shards, 4);
			one.add(g);
			same &= g == ShardHash.of(20007, key, shards, 4);
		}
		java.util.List<Integer> sorted = new java.util.ArrayList<>(one);
		java.util.Collections.sort(sorted);
		int b0 = ShardHash.of(String.valueOf(20007), shards);
		java.util.Set<Integer> expect = new java.util.HashSet<>();
		for (int k = 0; k < 4; k++) expect.add((b0 + k * 16) % shards);
		check(same && one.equals(expect), "SH-04 StreamShards 4: 10000 keys of one ssid on its 4 shards, 64 / 4 = 16 apart from its offset "
				+ b0 + ", the same key on the same one: " + sorted);
		// SH-07 the S shards of an ssid go round the MQ masters (ShardHash.masterOf)
		boolean balanced = true;
		String worst = "";
		for (int ssid = 30001; ssid <= 30300 && balanced; ssid++) {
			for (int sn : new int[] { 4, 8, 16, 32 }) {
				java.util.Set<Integer> mine = new java.util.TreeSet<>();
				for (int i = 0; i < 1500 && mine.size() < sn; i++) mine.add(ShardHash.of(ssid, ssid + "_S_" + i, shards, sn));
				for (int m : new int[] { 2, 4 }) {
					int[] per = new int[m];
					for (int g : mine) per[ShardHash.masterOf(ssid, g, shards, sn, m)]++;
					for (int x : per) if (mine.size() != sn || x != sn / m) { balanced = false; worst = ssid + " S=" + sn + " masters=" + m + " " + mine; }
				}
			}
		}
		check(balanced, "SH-07 TotalShards 64: the shards of each of 300 ssids (S 4, 8, 16, 32) evenly over 2 and 4 masters" + (balanced ? "" : ": " + worst));
		int[] global = new int[shards];
		for (int ssid = 20001; ssid <= 22000; ssid++) {
			for (int i = 0; i < 4; i++) global[ShardHash.of(ssid, ssid + "_K" + i + "_" + r.nextInt(1000000), shards, 4)]++;
		}
		java.util.Set<String> used = new java.util.HashSet<>();
		for (int ssid = 20001; ssid <= 22000; ssid++) {
			for (int i = 0; i < 200; i++) used.add(ssid + ":" + ShardHash.of(ssid, "k" + i, shards, 4));
		}
		check(ratio(global) < 2.0 && used.size() == 2000 * 4,
				"SH-05 2000 ssids x 4 shards: every one of the 64 used, busiest / emptiest = " + String.format("%.2f", ratio(global))
						+ ", streams " + used.size());
		check(ShardHash.of(9981, "9981_MKT_8613857543388", shards, 64) == ShardHash.of("9981_MKT_8613857543388", shards)
				&& ShardHash.of(9981, "9981_MKT_8613857543388", shards, 0) == ShardHash.of("9981_MKT_8613857543388", shards),
				"SH-06 StreamShards 0 or >= TotalShards: the same shard as before");
		layout120();
		System.out.println(failures == 0 ? "ALL CHECKS PASSED" : failures + " CHECK(S) FAILED");
		System.exit(failures == 0 ? 0 : 1);
	}

	/** the shards an ssid uses, from its keys */
	static java.util.TreeSet<Integer> shardsOf(int ssid, int total, int s) {
		java.util.TreeSet<Integer> mine = new java.util.TreeSet<>();
		for (int i = 0; i < 4000 && mine.size() < s; i++) mine.add(ShardHash.of(ssid, ssid + "_K_" + i, total, s));
		return mine;
	}

	/** most / average over n buckets */
	static double skew(int[] per) {
		int max = 0, sum = 0;
		for (int x : per) { max = Math.max(max, x); sum += x; }
		return sum == 0 ? 0 : max / ((double) sum / per.length);
	}

	/** TotalShards 120 (docs/分片与Redis主库个数重新设计.md) */
	static void layout120() {
		int t = 120;
		// SH-08 an ssid's S shards T / S apart from its offset; distinct; the same key the same shard
		boolean spaced = true;
		String bad = "";
		for (int ssid = 40001; ssid <= 40300; ssid++) {
			for (int sn : new int[] { 8, 10, 12, 15, 20, 24 }) {
				java.util.TreeSet<Integer> mine = shardsOf(ssid, t, sn);
				int b0 = ShardHash.of(String.valueOf(ssid), t);
				java.util.Set<Integer> expect = new java.util.TreeSet<>();
				for (int k = 0; k < sn; k++) expect.add((b0 + k * (t / sn)) % t);
				if (!mine.equals(expect) || ShardHash.of(ssid, "x", t, sn) != ShardHash.of(ssid, "x", t, sn)) { spaced = false; bad = ssid + " S=" + sn + " " + mine; }
			}
		}
		check(spaced, "SH-08 TotalShards 120: the S shards (8, 10, 12, 15, 20, 24) of each of 300 ssids T / S apart" + (spaced ? "" : ": " + bad));
		// SH-09 the shards of each ssid round-robin over the masters: S a multiple of M even, else at most one more
		boolean even = true;
		bad = "";
		for (int ssid = 40001; ssid <= 40300; ssid++) {
			for (int sn : new int[] { 8, 10, 12, 15, 20, 24 }) {
				java.util.TreeSet<Integer> mine = shardsOf(ssid, t, sn);
				for (int m = 2; m <= 8; m++) {
					int[] per = new int[m];
					for (int g : mine) per[ShardHash.masterOf(ssid, g, t, sn, m)]++;
					int lo = Integer.MAX_VALUE, hi = 0;
					for (int x : per) { lo = Math.min(lo, x); hi = Math.max(hi, x); }
					if (hi - lo > 1 || (sn % m == 0 && hi != lo)) { even = false; bad = ssid + " S=" + sn + " M=" + m + " " + java.util.Arrays.toString(per); }
				}
			}
		}
		check(even, "SH-09 the shards of each ssid over 2..8 masters at most one apart, equal when M divides S (3 and 5 masters too)"
				+ (even ? "" : ": " + bad));
		// SH-10 the design's table: S 12 over 3 masters and 4 Cores, S 20 over 5 masters, S 12 over 5 at most 1.25
		double m3 = 0, m5s12 = 0, m5s20 = 0, c4 = 0, c2 = 0;
		for (int ssid = 40001; ssid <= 40300; ssid++) {
			java.util.TreeSet<Integer> s12 = shardsOf(ssid, t, 12), s20 = shardsOf(ssid, t, 20);
			int[] a3 = new int[3], a5 = new int[5], b5 = new int[5], cores = new int[4], clients = new int[2];
			for (int g : s12) { a3[ShardHash.masterOf(ssid, g, t, 12, 3)]++; a5[ShardHash.masterOf(ssid, g, t, 12, 5)]++; cores[g / 30]++; clients[g / 60]++; }
			for (int g : s20) b5[ShardHash.masterOf(ssid, g, t, 20, 5)]++;
			m3 = Math.max(m3, skew(a3)); m5s12 = Math.max(m5s12, skew(a5)); m5s20 = Math.max(m5s20, skew(b5));
			c4 = Math.max(c4, skew(cores)); c2 = Math.max(c2, skew(clients));
		}
		check(m3 == 1.0 && m5s20 == 1.0 && c4 == 1.0 && c2 == 1.0 && m5s12 <= 1.25,
				String.format("SH-10 TotalShards 120, worst ssid: S 12 over 3 masters %.2f, 4 Cores (0-29, 30-59, 60-89, 90-119) %.2f, 2 Clients %.2f; "
						+ "S 20 over 5 masters %.2f; S 12 over 5 masters %.2f", m3, c4, c2, m5s20, m5s12));
		// SH-11 all ssids together even over 3 and 5 masters (the offsets differ)
		int[] all3 = new int[3], all5 = new int[5];
		for (int ssid = 50001; ssid <= 52000; ssid++) {
			for (int g : shardsOf(ssid, t, 12)) { all3[ShardHash.masterOf(ssid, g, t, 12, 3)]++; all5[ShardHash.masterOf(ssid, g, t, 12, 5)]++; }
		}
		check(skew(all3) < 1.01 && skew(all5) < 1.05, String.format("SH-11 2000 ssids x 12 shards: over 3 masters %.3f, over 5 masters %.3f "
				+ "(most / average)", skew(all3), skew(all5)));
		// SH-12 S not dividing T: the largest divisor below it
		check(ShardHash.usable(16, 120) == 15 && ShardHash.usable(12, 120) == 12 && ShardHash.usable(0, 120) == 0
				&& ShardHash.usable(200, 120) == 200 && shardsOf(40001, 120, 16).size() == 15,
				"SH-12 StreamShards 16 of 120 uses 15 (warned once), 0 and >= TotalShards all shards");
		// SH-13 one master, or one shard: master 0 / the ssid's offset
		check(ShardHash.masterOf(40001, 7, 120, 12, 1) == 0 && ShardHash.masterOf(40001, 0, 1, 0, 3) == ShardHash.of("40001", 3),
				"SH-13 one master: 0; one shard: the master of the ssid's offset");
	}

	static double ratio(int[] c) {
		int min = Integer.MAX_VALUE, max = 0;
		for (int v : c) { min = Math.min(min, v); max = Math.max(max, v); }
		return (double) max / Math.max(1, min);
	}
}
