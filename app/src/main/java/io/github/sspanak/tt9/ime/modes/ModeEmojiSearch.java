package io.github.sspanak.tt9.ime.modes;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;

import io.github.sspanak.tt9.R;
import io.github.sspanak.tt9.hacks.InputType;
import io.github.sspanak.tt9.languages.Language;
import io.github.sspanak.tt9.preferences.settings.SettingsStore;
import io.github.sspanak.tt9.util.Logger;
import io.github.sspanak.tt9.util.chars.EmojiIndex;

/**
 * A temporary mode for finding any emoji, started with the "Emoji Search" command.
 * - 2-9: type a keyword, like in Predictive mode (43278 = "heart", 925244 = "9albi", 26687 = "amour").
 * - 1: browse the categories (Recent, Smileys, People, Animals...).
 * - Left/Right: choose an emoji.
 * - OK: type it. 0: type it and a space.
 * - Backspace: delete the last key, or exit when there is nothing to delete.
 */
public class ModeEmojiSearch extends InputMode {
	private static final String LOG_TAG = ModeEmojiSearch.class.getSimpleName();
	private static final int CATEGORY_RECENT = -1;

	@Nullable private Runnable onFinishListener = null;
	private boolean isFinished = false;

	@NonNull private String query = "";
	@NonNull private String label = "";
	private int category = CATEGORY_RECENT;


	@Override public int getId() { return MODE_EMOJI_SEARCH; }


	protected ModeEmojiSearch(@NonNull SettingsStore settings, @NonNull Language lang, @Nullable InputType inputType) {
		super(settings, inputType);
		setLanguage(lang);
	}


	public void setOnFinishListener(@Nullable Runnable listener) {
		onFinishListener = listener;
	}


	/**
	 * Shows the recently used emoji, or the first category, if there are no recent ones.
	 */
	public void start() {
		query = "";
		category = CATEGORY_RECENT;
		search();
		if (suggestions.isEmpty()) {
			category = 0;
			search();
		}
	}


	public void finish() {
		if (isFinished) {
			return;
		}

		isFinished = true;
		query = "";
		suggestions = new ArrayList<>();
		if (onFinishListener != null) {
			onFinishListener.run();
		}
	}


	@Override
	public void reset() {
		// Called by the IME after a suggestion is typed or the text is changed. Either way, we are done.
		super.reset();
		finish();
	}


	@Override
	public boolean onNumber(int number, boolean hold, int repeat, @NonNull String[] surroundingChars) {
		if (hold || number == 0) {
			return true; // 0 with emoji is handled by shouldAcceptPreviousSuggestion()
		}

		if (number == 1) {
			// browse: Recent -> Smileys -> People -> ... -> Flags -> Recent
			query = "";
			category++;
			if (category >= EmojiIndex.getCategoryCount()) {
				category = CATEGORY_RECENT;
			}
			search();
			if (suggestions.isEmpty() && category == CATEGORY_RECENT) {
				category = 0;
				search();
			}
			return true;
		}

		query += number;
		search();
		return true;
	}


	@Override
	public boolean onBackspace() {
		if (!query.isEmpty()) {
			query = query.substring(0, query.length() - 1);
			search();
			if (query.isEmpty() && suggestions.isEmpty()) {
				start();
			}
			return true;
		}

		return false; // nothing to delete, the IME will close the emoji search
	}


	@Override
	public boolean shouldAcceptPreviousSuggestion(String currentWord, int nextKey, boolean hold) {
		return nextKey == 0 && !hold && currentWord != null && !currentWord.isEmpty() && !suggestions.isEmpty();
	}


	@Override
	public void onAcceptSuggestion(@NonNull String emoji, boolean preserveWordList) {
		if (!emoji.isEmpty() && !isFinished) {
			settings.addRecentEmoji(emoji);
		}
		finish();
	}


	@Override
	public void onCursorMove(@NonNull String word) {
		finish();
	}


	@Override
	public void loadSuggestions(String currentWord) {
		super.loadSuggestions(currentWord);
	}


	@Override protected boolean loadEmojisIfNeeded() { return false; }
	@Override public void loadEmojis() {}
	@Override public boolean containsEmojis() { return true; }
	@Override public int getSequenceLength() { return -1; } // never cut the emoji in the text field
	@Override public boolean shouldIgnoreText(String text) { return true; }


	private void search() {
		EmojiIndex index = EmojiIndex.getInstance();
		if (index == null) {
			Logger.w(LOG_TAG, "Emoji index not loaded. Cannot search.");
			suggestions = new ArrayList<>();
			label = "";
			return;
		}

		if (!query.isEmpty()) {
			EmojiIndex.SearchResult result = index.search(query);
			suggestions = result.emojis;
			label = result.matchedText.isEmpty() ? query : result.matchedText;
		} else if (category == CATEGORY_RECENT) {
			suggestions = index.filterDisplayable(settings.getRecentEmojis());
			label = "Recent";
		} else {
			suggestions = index.getCategory(category);
			label = EmojiIndex.getCategoryName(category);
		}
	}


	@NonNull
	@Override
	public String toString() {
		if (!query.isEmpty() && suggestions.isEmpty()) {
			return "🔍 " + label + " ?";
		}
		return "🔍 " + label;
	}


	@NonNull
	@Override
	public String toAccessibilityString(@NonNull Context ctx) {
		return ctx.getString(R.string.function_emoji_search) + ": " + label;
	}
}
