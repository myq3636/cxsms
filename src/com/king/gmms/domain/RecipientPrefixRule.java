package com.king.gmms.domain;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * A recipient prefix list of the fake DR options, with exclusions (docs/假DR方式1按前缀排除设计.md):
 * "8613,852", "!852,!84", "86,!8613". Comma separated, blanks trimmed; "!" in front: an exclusion.
 * The longest entry the recipient starts with decides: an inclusion yes, an exclusion no. When no entry matches, the
 * caller decides ({@link #decide}, {@link #allows}); a list of exclusions only means "every other recipient".
 * A prefix both included and excluded is excluded. Immutable.
 */
public final class RecipientPrefixRule {
	public enum Match { INCLUDE, EXCLUDE, NONE }

	public static final RecipientPrefixRule EMPTY = parse(null);

	/** the entries, longest first: the first one the recipient starts with is the longest match */
	private final String[] prefixes;
	private final boolean[] excluded;
	private final List<String> includes;
	private final List<String> excludes;
	private final List<String> problems;

	private RecipientPrefixRule(List<String> includes, List<String> excludes, List<String> problems) {
		this.includes = Collections.unmodifiableList(includes);
		this.excludes = Collections.unmodifiableList(excludes);
		this.problems = Collections.unmodifiableList(problems);
		List<String> all = new ArrayList<String>(includes);
		all.addAll(excludes);
		Collections.sort(all, new Comparator<String>() {
			public int compare(String a, String b) {
				return b.length() - a.length();
			}
		});
		prefixes = all.toArray(new String[0]);
		excluded = new boolean[prefixes.length];
		for (int i = 0; i < prefixes.length; i++) {
			excluded[i] = excludes.contains(prefixes[i]);
		}
	}

	public static RecipientPrefixRule parse(String value) {
		Set<String> in = new LinkedHashSet<String>(), ex = new LinkedHashSet<String>();
		List<String> problems = new ArrayList<String>();
		if (value != null) {
			for (String part : value.split(",")) {
				String p = part.trim();
				if (p.isEmpty()) {
					continue;
				}
				if (p.startsWith("!")) {
					String x = p.substring(1).trim();
					if (x.isEmpty()) {
						problems.add("\"!\" without a prefix ignored");
					} else {
						ex.add(x);
					}
				} else {
					in.add(p);
				}
			}
		}
		for (String p : ex) {
			if (in.remove(p)) {
				problems.add(p + " both included and excluded: excluded");
			}
		}
		return new RecipientPrefixRule(new ArrayList<String>(in), new ArrayList<String>(ex), problems);
	}

	/** the longest entry the recipient starts with */
	public Match match(String recipient) {
		if (recipient != null) {
			for (int i = 0; i < prefixes.length; i++) {
				if (recipient.startsWith(prefixes[i])) {
					return excluded[i] ? Match.EXCLUDE : Match.INCLUDE;
				}
			}
		}
		return Match.NONE;
	}

	/**
	 * Fake DR way 1 (SMSOptionSendFakeDRByInSubmitRecPrefixInCU): an entry decides; no entry: yes when everyone is on
	 * (SMSOptionSendDRByInSubmitInCU) or the list has exclusions only, else no. An empty list: everyone.
	 */
	public boolean decide(String recipient, boolean everyone) {
		switch (match(recipient)) {
		case INCLUDE:
			return true;
		case EXCLUDE:
			return false;
		default:
			return everyone || (includes.isEmpty() && !excludes.isEmpty());
		}
	}

	/** the options where empty means everyone (SMSOptionRecPrefixForFakeDR, SMSOptionDRSuccessRatioPrefix) */
	public boolean allows(String recipient) {
		return isEmpty() || decide(recipient, false);
	}

	public boolean isEmpty() {
		return prefixes.length == 0;
	}

	public boolean hasExcludes() {
		return !excludes.isEmpty();
	}

	public List<String> getIncludes() {
		return includes;
	}

	public List<String> getExcludes() {
		return excludes;
	}

	/** what was not taken as written: for a WARN at load */
	public List<String> getProblems() {
		return problems;
	}

	@Override
	public String toString() {
		return "include=" + includes + ", exclude=" + excludes;
	}
}
