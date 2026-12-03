package io.github.sspanak.tt9.util;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Pure helpers for typo correction on a 12-key keypad. There are no Android dependencies here,
 * so the logic can be tested without a device.
 * <p>
 * A typo is modeled at the key level: a wrong key (substitution), two keys swapped (transposition),
 * an extra key (the user pressed one key too many) or a missing key (the user skipped one).
 * Costs are integers, where 10 = "one cheap mistake".
 */
public class TypoTools {
	public static final int COST_EXACT = 0;
	public static final int COST_ADJACENT_KEY = 10;
	public static final int COST_TRANSPOSITION = 10;
	public static final int COST_OTHER_KEY = 15;
	public static final int COST_EXTRA_KEY = 20;
	public static final int COST_MISSING_KEY = 20;

	public static final int MIN_SEQUENCE_LENGTH = 3;

	// Phone keypad coordinates: [row, column]. 0 is under 8.
	private static final int[][] KEY_POSITIONS = {
		{3, 1}, // 0
		{0, 0}, {0, 1}, {0, 2}, // 1 2 3
		{1, 0}, {1, 1}, {1, 2}, // 4 5 6
		{2, 0}, {2, 1}, {2, 2}, // 7 8 9
	};


	public static class Candidate {
		public final String word;
		public final String sequence;
		public final int frequency;
		public int cost;
		public int letterDistance;

		public Candidate(String word, String sequence, int frequency) {
			this.word = word;
			this.sequence = sequence;
			this.frequency = frequency;
		}

		@Override
		public String toString() {
			return word + "(seq=" + sequence + ", freq=" + frequency + ", cost=" + cost + ", dist=" + letterDistance + ")";
		}
	}


	public static boolean isLetterKey(char c) {
		return c >= '2' && c <= '9';
	}


	public static boolean canCorrect(String sequence) {
		if (sequence == null || sequence.length() < MIN_SEQUENCE_LENGTH) {
			return false;
		}

		for (int i = 0; i < sequence.length(); i++) {
			if (!isLetterKey(sequence.charAt(i))) {
				return false;
			}
		}

		return true;
	}


	public static boolean areKeysAdjacent(char a, char b) {
		if (a < '0' || a > '9' || b < '0' || b > '9' || a == b) {
			return false;
		}

		int[] p1 = KEY_POSITIONS[a - '0'];
		int[] p2 = KEY_POSITIONS[b - '0'];
		return Math.abs(p1[0] - p2[0]) <= 1 && Math.abs(p1[1] - p2[1]) <= 1;
	}


	/**
	 * Generates all digit sequences that are one key mistake away from the given one, mapped to the
	 * cost of that mistake. The original sequence is not included. When the same variant can be
	 * produced in more than one way, the cheapest cost is kept.
	 */
	public static LinkedHashMap<String, Integer> sequenceVariants(String sequence) {
		return sequenceVariants(sequence, -1);
	}


	/**
	 * Same as above, but takes into account the length of the longest beginning of the sequence
	 * that matches some dictionary words ("validPrefixLength"). The first wrong key can not be after
	 * that point, and it is most likely right at it. Use -1 when unknown.
	 */
	public static LinkedHashMap<String, Integer> sequenceVariants(String sequence, int validPrefixLength) {
		LinkedHashMap<String, Integer> variants = new LinkedHashMap<>();
		if (!canCorrect(sequence)) {
			return variants;
		}

		final int len = sequence.length();
		final char[] chars = sequence.toCharArray();

		// wrong key
		for (int i = 0; i < len; i++) {
			final char original = chars[i];
			for (char key = '2'; key <= '9'; key++) {
				if (key != original) {
					chars[i] = key;
					put(variants, new String(chars), (areKeysAdjacent(original, key) ? COST_ADJACENT_KEY : COST_OTHER_KEY) + positionPenalty(i, validPrefixLength));
				}
			}
			chars[i] = original;
		}

		// swapped keys
		for (int i = 0; i < len - 1; i++) {
			if (chars[i] != chars[i + 1]) {
				char[] swapped = sequence.toCharArray();
				swapped[i] = chars[i + 1];
				swapped[i + 1] = chars[i];
				put(variants, new String(swapped), COST_TRANSPOSITION + positionPenalty(i, validPrefixLength));
			}
		}

		// an extra key was pressed -> remove one key
		if (len > MIN_SEQUENCE_LENGTH) {
			for (int i = 0; i < len; i++) {
				put(variants, sequence.substring(0, i) + sequence.substring(i + 1), COST_EXTRA_KEY + positionPenalty(i, validPrefixLength));
			}
		}

		// a key was missed -> insert one key
		for (int i = 0; i <= len; i++) {
			for (char key = '2'; key <= '9'; key++) {
				put(variants, sequence.substring(0, i) + key + sequence.substring(i), COST_MISSING_KEY + positionPenalty(i, validPrefixLength));
			}
		}

		variants.remove(sequence);
		return variants;
	}


	/**
	 * The first mistake at "position" means all keys before it were correct, so the beginning
	 * of length "position" must be valid. If the valid beginning is shorter, this is very unlikely.
	 * If it is much longer, it is possible, but less likely.
	 */
	static int positionPenalty(int position, int validPrefixLength) {
		if (validPrefixLength < 0) {
			return 0;
		}

		if (position > validPrefixLength) {
			return 25;
		}

		int distance = validPrefixLength - position;
		return distance <= 1 ? 0 : Math.min(12, 3 * distance);
	}


	private static void put(LinkedHashMap<String, Integer> variants, String variant, int cost) {
		Integer existing = variants.get(variant);
		if (existing == null || existing > cost) {
			variants.put(variant, cost);
		}
	}


	/**
	 * Optimal string alignment distance (Damerau-Levenshtein, where each substring is edited once).
	 * Comparison is case-insensitive.
	 */
	public static int letterDistance(String a, String b, Locale locale) {
		if (a == null || b == null) {
			return Integer.MAX_VALUE;
		}

		a = a.toLowerCase(locale);
		b = b.toLowerCase(locale);

		final int n = a.length(), m = b.length();
		int[][] d = new int[n + 1][m + 1];
		for (int i = 0; i <= n; i++) d[i][0] = i;
		for (int j = 0; j <= m; j++) d[0][j] = j;

		for (int i = 1; i <= n; i++) {
			for (int j = 1; j <= m; j++) {
				int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
				d[i][j] = Math.min(Math.min(d[i - 1][j] + 1, d[i][j - 1] + 1), d[i - 1][j - 1] + cost);
				if (i > 1 && j > 1 && a.charAt(i - 1) == b.charAt(j - 2) && a.charAt(i - 2) == b.charAt(j - 1)) {
					d[i][j] = Math.min(d[i][j], d[i - 2][j - 2] + 1);
				}
			}
		}

		return d[n][m];
	}


	/**
	 * Removes duplicates (case-insensitive) and sorts the candidates for display in predictive mode:
	 * cheapest key mistake first, then most frequent.
	 */
	public static ArrayList<Candidate> rankByKeys(List<Candidate> candidates, LinkedHashMap<String, Integer> variantCosts, Locale locale) {
		ArrayList<Candidate> ranked = dedupe(candidates, locale);
		for (Candidate c : ranked) {
			Integer cost = variantCosts.get(c.sequence);
			c.cost = cost == null ? COST_EXACT : cost;
		}

		// a cheaper mistake is more likely, but a much more common word may still win
		Collections.sort(ranked, (a, b) -> {
			int scoreA = keyScore(a), scoreB = keyScore(b);
			return scoreA != scoreB ? scoreA - scoreB : b.frequency - a.frequency;
		});
		return ranked;
	}


	private static int keyScore(Candidate c) {
		return c.cost * 8 - Math.min(c.frequency, 255);
	}


	/**
	 * Sorts candidates for correcting a word typed letter by letter (ABC mode), where we know
	 * the actual letters: closest spelling first, then cheapest key mistake, then most frequent.
	 */
	public static ArrayList<Candidate> rankByLetters(List<Candidate> candidates, String typedWord, LinkedHashMap<String, Integer> variantCosts, Locale locale) {
		ArrayList<Candidate> ranked = rankByKeys(candidates, variantCosts, locale);
		for (Candidate c : ranked) {
			c.letterDistance = letterDistance(typedWord, c.word, locale);
		}

		Collections.sort(ranked, (a, b) -> {
			if (a.letterDistance != b.letterDistance) return a.letterDistance - b.letterDistance;
			if (a.frequency != b.frequency) return b.frequency - a.frequency;
			return a.cost - b.cost;
		});

		return ranked;
	}


	/**
	 * Decides whether the best candidate is good enough to replace the typed word automatically.
	 */
	public static boolean isConfidentKeyCorrection(Candidate best, int typedLength) {
		if (best == null) return false;
		return best.cost <= COST_OTHER_KEY + 3 || (best.cost <= COST_MISSING_KEY + 3 && typedLength >= 5);
	}


	public static boolean isConfidentLetterCorrection(Candidate best, int typedLength) {
		if (best == null) return false;
		return best.letterDistance == 1 || (best.letterDistance == 2 && typedLength >= 7);
	}


	/**
	 * Makes the correction look like what the user typed: "Hellp" -> "Hello", "HELLP" -> "HELLO".
	 */
	public static String matchCase(String typed, String correction, Locale locale) {
		if (typed == null || typed.isEmpty() || correction == null || correction.isEmpty()) {
			return correction;
		}

		boolean hasLetters = false, allUpper = true;
		for (int i = 0; i < typed.length(); i++) {
			char c = typed.charAt(i);
			if (Character.isLetter(c)) {
				hasLetters = true;
				if (!Character.isUpperCase(c)) {
					allUpper = false;
				}
			}
		}

		if (hasLetters && allUpper && typed.length() > 1) {
			return correction.toUpperCase(locale);
		}

		// find the first letter of each word (Arabizi words may start with a digit, e.g. "3lach")
		int firstTyped = firstLetterIndex(typed);
		int firstCorrection = firstLetterIndex(correction);
		if (firstTyped >= 0 && firstCorrection >= 0 && Character.isUpperCase(typed.charAt(firstTyped))) {
			return correction.substring(0, firstCorrection)
				+ correction.substring(firstCorrection, firstCorrection + 1).toUpperCase(locale)
				+ correction.substring(firstCorrection + 1);
		}

		return correction;
	}


	private static int firstLetterIndex(String s) {
		for (int i = 0; i < s.length(); i++) {
			if (Character.isLetter(s.charAt(i))) return i;
		}
		return -1;
	}


	private static ArrayList<Candidate> dedupe(List<Candidate> candidates, Locale locale) {
		ArrayList<Candidate> unique = new ArrayList<>();
		Set<String> seen = new HashSet<>();
		for (Candidate c : candidates) {
			if (c == null || c.word == null || c.word.isEmpty()) continue;
			String key = c.word.toLowerCase(locale);
			if (seen.add(key)) {
				unique.add(c);
			}
		}
		return unique;
	}
}
