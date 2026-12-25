package io.github.sspanak.tt9.util.chars;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.function.Predicate;

/**
 * All Unicode emoji with English, French and Darija keywords, searchable with T9 key sequences.
 * For example, "43278" finds ❤️ (heart), "925244" finds ❤️ (9albi) and "2867" finds 😍 (amour).
 * The data comes from res/raw/emoji_index.txt. Each line is: emoji TAB group TAB keywords.
 * <p>
 * This class has no Android dependencies, so it can be tested without a device. Checking whether
 * the phone can display an emoji is done with the "isDisplayable" predicate.
 */
public class EmojiIndex {
	public static final int MAX_RESULTS = 80;

	// emojibase group IDs. Group 2 (skin tone swatches) is not included in the data.
	private static final int[] CATEGORY_GROUPS = { 0, 1, 3, 4, 5, 6, 7, 8, 9 };
	private static final String[] CATEGORY_NAMES = {
		"Smileys", "People", "Animals & Nature", "Food & Drink", "Travel & Places", "Activities", "Objects", "Symbols", "Flags"
	};

	private static EmojiIndex self;

	private final ArrayList<Entry> entries = new ArrayList<>();
	private final HashMap<String, Boolean> displayableCache = new HashMap<>();
	@NonNull private Predicate<String> isDisplayable = emoji -> true;


	private static class Entry {
		final String emoji;
		final int group;
		final String[] keywords;
		final String[] sequences;
		final int popularity; // 0 = the most used emoji, -1 = not among the most used

		Entry(String emoji, int group, String[] keywords, int popularity) {
			this.emoji = emoji;
			this.group = group;
			this.popularity = popularity;
			this.keywords = keywords;
			this.sequences = new String[keywords.length];
			for (int i = 0; i < keywords.length; i++) {
				sequences[i] = toSequence(keywords[i]);
			}
		}
	}


	public static class SearchResult {
		@NonNull public final ArrayList<String> emojis;
		@NonNull public final String matchedText;

		SearchResult(@NonNull ArrayList<String> emojis, @NonNull String matchedText) {
			this.emojis = emojis;
			this.matchedText = matchedText;
		}
	}


	@Nullable
	public static synchronized EmojiIndex getInstance() {
		return self;
	}


	/**
	 * Loads the index once. Safe to call many times.
	 */
	public static synchronized void init(@NonNull InputStream data, @NonNull Predicate<String> isDisplayable) throws IOException {
		if (self != null) {
			return;
		}

		EmojiIndex index = new EmojiIndex();
		index.isDisplayable = isDisplayable;
		index.load(data);
		self = index;
	}


	void load(@NonNull InputStream data) throws IOException {
		try (BufferedReader reader = new BufferedReader(new InputStreamReader(data, StandardCharsets.UTF_8))) {
			String line;
			while ((line = reader.readLine()) != null) {
				if (line.isEmpty() || line.startsWith("#")) {
					continue;
				}

				String[] parts = line.split("\t");
				if (parts.length < 3) {
					continue;
				}

				try {
					int popularity = parts.length > 3 && !parts[3].isEmpty() ? Integer.parseInt(parts[3].trim()) : -1;
					entries.add(new Entry(parts[0], Integer.parseInt(parts[1]), parts[2].split(" "), popularity));
				} catch (NumberFormatException ignored) {}
			}
		}
	}


	public int size() {
		return entries.size();
	}


	/**
	 * Converts a keyword to the keys one would press on a phone keypad: "heart" -> "43278".
	 * Digits stay as they are, so Arabizi keywords work too: "9albi" -> "925244".
	 */
	@NonNull
	public static String toSequence(@NonNull String word) {
		StringBuilder sb = new StringBuilder(word.length());
		for (int i = 0; i < word.length(); i++) {
			char c = word.charAt(i);
			if (c >= '0' && c <= '9') {
				sb.append(c);
			} else if (c >= 'a' && c <= 'z') {
				sb.append(LETTER_KEYS.charAt(c - 'a'));
			}
		}
		return sb.toString();
	}

	private static final String LETTER_KEYS = "22233344455566677778889999";


	/**
	 * Finds the emoji that have a keyword starting with the given key sequence. Whole-keyword matches
	 * come first, then the most used emoji, then emoji whose name (the first keywords) matches,
	 * rather than some other tag.
	 */
	@NonNull
	public SearchResult search(@NonNull String sequence) {
		if (sequence.isEmpty()) {
			return new SearchResult(new ArrayList<>(), "");
		}

		ArrayList<int[]> scored = new ArrayList<>(); // [entry index, score, keyword index]
		for (int e = 0; e < entries.size(); e++) {
			final Entry entry = entries.get(e);
			int bestScore = -1, bestKeyword = -1;

			for (int k = 0; k < entry.sequences.length; k++) {
				final String keySequence = entry.sequences[k];
				if (!keySequence.startsWith(sequence)) {
					continue;
				}

				int score = keySequence.length() == sequence.length() ? 10000 : 0;
				score += Math.max(0, 200 - 10 * k); // the first keywords are the name of the emoji
				score += entry.popularity >= 0 ? Math.max(0, 1000 - 5 * entry.popularity) : 0;
				if (score > bestScore) {
					bestScore = score;
					bestKeyword = k;
				}
			}

			if (bestScore >= 0) {
				scored.add(new int[] { e, bestScore, bestKeyword });
			}
		}

		// best score first, then the standard emoji order (most common emoji first)
		Collections.sort(scored, (a, b) -> a[1] != b[1] ? b[1] - a[1] : a[0] - b[0]);

		ArrayList<String> results = new ArrayList<>();
		String matchedText = "";
		for (int[] s : scored) {
			Entry entry = entries.get(s[0]);
			if (!isDisplayableCached(entry.emoji)) {
				continue;
			}

			if (results.isEmpty()) {
				String keyword = entry.keywords[s[2]];
				matchedText = keyword.substring(0, Math.min(keyword.length(), sequence.length()));
			}

			results.add(entry.emoji);
			if (results.size() >= MAX_RESULTS) {
				break;
			}
		}

		return new SearchResult(results, matchedText);
	}


	public static int getCategoryCount() {
		return CATEGORY_GROUPS.length;
	}


	@NonNull
	public static String getCategoryName(int category) {
		return category >= 0 && category < CATEGORY_NAMES.length ? CATEGORY_NAMES[category] : "";
	}


	@NonNull
	public ArrayList<String> getCategory(int category) {
		ArrayList<String> emojis = new ArrayList<>();
		if (category < 0 || category >= CATEGORY_GROUPS.length) {
			return emojis;
		}

		final int group = CATEGORY_GROUPS[category];
		for (Entry entry : entries) {
			if (entry.group == group && isDisplayableCached(entry.emoji)) {
				emojis.add(entry.emoji);
			}
		}

		return emojis;
	}


	@NonNull
	public ArrayList<String> filterDisplayable(@NonNull List<String> emojis) {
		ArrayList<String> result = new ArrayList<>();
		for (String emoji : emojis) {
			if (!emoji.isEmpty() && isDisplayableCached(emoji)) {
				result.add(emoji);
			}
		}
		return result;
	}


	private synchronized boolean isDisplayableCached(@NonNull String emoji) {
		Boolean cached = displayableCache.get(emoji);
		if (cached == null) {
			boolean displayable;
			try {
				displayable = isDisplayable.test(emoji);
			} catch (Exception e) {
				displayable = true;
			}
			displayableCache.put(emoji, displayable);
			return displayable;
		}
		return cached;
	}
}
