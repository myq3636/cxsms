package com.king.gmms.domain;

import java.util.Random;

/**
 * RecipientPrefixRule (docs/假DR方式1按前缀排除设计.md): the examples of 2.4, blanks and wrong entries, and lists without
 * "!" giving what the code of before gave.
 */
public class RecipientPrefixRuleCheck {
	static int failures = 0;

	static void check(boolean ok, String what) {
		System.out.println((ok ? "PASS " : "FAIL ") + what);
		if (!ok) failures++;
	}

	static final String[] NUMBERS = { "85212345678", "84912345678", "862112345678", "8613800000000", "14155550100" };

	/** way 1 for the five numbers as Y/N */
	static String way1(String option, boolean everyone) {
		RecipientPrefixRule r = RecipientPrefixRule.parse(option);
		StringBuilder b = new StringBuilder();
		for (String n : NUMBERS) b.append(r.decide(n, everyone) ? 'Y' : 'N');
		return b.toString();
	}

	static String allows(String option) {
		RecipientPrefixRule r = RecipientPrefixRule.parse(option);
		StringBuilder b = new StringBuilder();
		for (String n : NUMBERS) b.append(r.allows(n) ? 'Y' : 'N');
		return b.toString();
	}

	/** the code of before: way 1 = everyone or the recipient starts with an entry; ways 2, 3 = empty or starts with one */
	static boolean oldWay1(String option, boolean everyone, String n) {
		if (everyone) return true;
		if (option == null || option.isEmpty()) return false;
		for (String p : option.split(",")) if (n.startsWith(p)) return true;
		return false;
	}

	static boolean oldAllows(String option, String n) {
		if (option == null || option.isEmpty()) return true;
		for (String p : option.split(",")) if (n.startsWith(p)) return true;
		return false;
	}

	public static void main(String[] args) {
		// the numbers: 852, 84, 86 (not 8613), 8613, 1
		check("NNNNN".equals(way1(null, false)), "RP-01 not set: no fake DR");
		check("YYYYY".equals(way1(null, true)), "RP-02 not set, SMSOptionSendDRByInSubmitInCU: everyone");
		check("YNNYN".equals(way1("8613,852", false)), "RP-03 8613,852 (as before): 852 and 8613: " + way1("8613,852", false));
		check("NNYYY".equals(way1("!852,!84", false)), "RP-04 !852,!84: everyone but 852 and 84: " + way1("!852,!84", false));
		check("NNYYY".equals(way1("!852,!84", true)), "RP-05 SMSOptionSendDRByInSubmitInCU + !852,!84: the same");
		check("NNYNN".equals(way1("86,!8613", false)), "RP-06 86,!8613: 86 but not 8613: " + way1("86,!8613", false));
		check("YYNYY".equals(way1("!86,8613", true)), "RP-07 SMSOptionSendDRByInSubmitInCU + !86,8613: 86 only 8613, others all: " + way1("!86,8613", true));
		check("YNNYN".equals(way1("!86,8613,852", false)), "RP-08 !86,8613,852: inclusions there, so no match is no: " + way1("!86,8613,852", false));
		check("NNNYN".equals(way1("!86,8613", false)), "RP-09 !86,8613 without SMSOptionSendDRByInSubmitInCU: 8613 only: " + way1("!86,8613", false));

		// blanks, empty entries, wrong entries
		RecipientPrefixRule r = RecipientPrefixRule.parse(" 86 , 852 ,, ");
		check(r.getIncludes().size() == 2 && r.decide("85212345678", false) && r.getProblems().isEmpty(), "RP-10 blanks trimmed, empty entries ignored (\" 852\" did not match before)");
		r = RecipientPrefixRule.parse("852,!852");
		check(r.getIncludes().isEmpty() && r.getExcludes().contains("852") && !r.getProblems().isEmpty() && !r.decide("85212345678", false),
				"RP-11 852,!852: excluded, with a problem for the WARN: " + r.getProblems());
		r = RecipientPrefixRule.parse("!, ! ,86");
		check(r.getIncludes().size() == 1 && r.getExcludes().isEmpty() && r.getProblems().size() == 2, "RP-12 \"!\" alone: ignored, a problem each: " + r.getProblems());
		r = RecipientPrefixRule.parse("! 852");
		check(r.getExcludes().contains("852"), "RP-13 \"! 852\": the blank after ! trimmed");
		check(!RecipientPrefixRule.parse("86").decide(null, false) && RecipientPrefixRule.parse("!852").decide(null, false)
				&& RecipientPrefixRule.parse("86").match(null) == RecipientPrefixRule.Match.NONE, "RP-14 no recipient: no entry matches");

		// ways 2 and 3: empty means everyone
		check("YYYYY".equals(allows(null)) && "YYYYY".equals(allows("")), "RP-15 ways 2, 3 not set: everyone");
		check("NYNYN".equals(allows("8613,84")), "RP-16 ways 2, 3 8613,84: those: " + allows("8613,84"));
		check("NYYYY".equals(allows("!852")), "RP-17 ways 2, 3 !852: everyone but 852: " + allows("!852"));
		check("NNYNN".equals(allows("86,!8613")), "RP-18 ways 2, 3 86,!8613: " + allows("86,!8613"));

		// the longest entry decides, whatever the order written
		check(RecipientPrefixRule.parse("!8613,86").match("8613800000000") == RecipientPrefixRule.Match.EXCLUDE
				&& RecipientPrefixRule.parse("86,!8613").match("8613800000000") == RecipientPrefixRule.Match.EXCLUDE
				&& RecipientPrefixRule.parse("!86,861380").match("8613800000000") == RecipientPrefixRule.Match.INCLUDE, "RP-19 the longest entry decides, in any order");

		// lists without "!": the same as the code of before, for random lists and numbers
		Random rnd = new Random(20261210);
		int diff = 0, n = 0;
		for (int i = 0; i < 2000; i++) {
			StringBuilder opt = new StringBuilder();
			int k = rnd.nextInt(4);
			for (int j = 0; j < k; j++) {
				if (j > 0) opt.append(',');
				opt.append(1 + rnd.nextInt(9));
				for (int d = rnd.nextInt(4); d > 0; d--) opt.append(rnd.nextInt(10));
			}
			String o = opt.toString();
			boolean everyone = rnd.nextInt(4) == 0;
			StringBuilder num = new StringBuilder().append(1 + rnd.nextInt(9));
			for (int d = 0; d < 10; d++) num.append(rnd.nextInt(10));
			String number = num.toString();
			RecipientPrefixRule rule = RecipientPrefixRule.parse(o);
			n++;
			if (rule.decide(number, everyone) != oldWay1(o, everyone, number)) diff++;
			if (rule.allows(number) != oldAllows(o, number)) diff++;
		}
		check(diff == 0, "RP-20 lists without \"!\" (" + n + " random lists and numbers): the same as before, differences " + diff);

		System.out.println(failures == 0 ? "ALL CHECKS PASSED" : failures + " CHECK(S) FAILED");
		System.exit(failures == 0 ? 0 : 1);
	}
}
