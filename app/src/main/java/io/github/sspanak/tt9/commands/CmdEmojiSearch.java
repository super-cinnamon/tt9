package io.github.sspanak.tt9.commands;

import android.graphics.Paint;

import androidx.annotation.Nullable;

import java.io.InputStream;

import io.github.sspanak.tt9.R;
import io.github.sspanak.tt9.ime.TraditionalT9;
import io.github.sspanak.tt9.ime.modes.InputMode;
import io.github.sspanak.tt9.ime.modes.InputModeKind;
import io.github.sspanak.tt9.ime.modes.ModeEmojiSearch;
import io.github.sspanak.tt9.ui.UI;
import io.github.sspanak.tt9.util.Logger;
import io.github.sspanak.tt9.util.chars.EmojiIndex;

/**
 * Opens the Emoji Search: type a keyword with the number keys (in English, French or Darija), or
 * press 1 to browse all emoji by category. Available from the Command Palette (hold *, then 7) or
 * as a hotkey of your choice.
 */
public class CmdEmojiSearch implements Command {
	public static final String ID = "key_emoji_search";
	@Override public String getId() { return ID; }
	@Override public int getIcon() { return R.drawable.ic_fn_show_emojis; }
	@Override public int getName() { return R.string.function_emoji_search; }
	@Override public int getHardKey() { return 7; }
	@Override public int getPaletteKey() { return R.id.soft_key_7; }


	@Override
	public boolean isAvailable(@Nullable TraditionalT9 tt9) {
		return
			tt9 != null
			&& !tt9.shouldBeOff()
			&& tt9.getLanguage() != null
			&& !InputModeKind.isNumeric(tt9.getInputMode())
			&& !InputModeKind.isRecomposing(tt9.getInputMode())
			&& !tt9.isVoiceInputActive();
	}


	@Override
	public boolean run(@Nullable TraditionalT9 tt9) {
		if (tt9 == null || !isAvailable(tt9)) {
			return false;
		}

		new CmdCommandPalette().hideCommandPalette(tt9);

		final InputMode currentMode = tt9.getInputMode();
		if (InputModeKind.isEmojiSearch(currentMode)) {
			// pressing the hotkey again closes the search
			tt9.getSuggestionOps().clear();
			((ModeEmojiSearch) currentMode).finish();
			return true;
		}

		if (!loadIndex(tt9)) {
			UI.toastShortSingle(tt9, R.string.emoji_search_not_available);
			return true;
		}

		final int previousMode = currentMode.getId();
		tt9.getSuggestionOps().cancelDelayedAccept();
		tt9.setInputMode(InputMode.MODE_EMOJI_SEARCH); // this also types the current word, if any

		if (!InputModeKind.isEmojiSearch(tt9.getInputMode())) {
			Logger.w(getClass().getSimpleName(), "Could not start Emoji Search.");
			return true;
		}

		ModeEmojiSearch emojiSearch = (ModeEmojiSearch) tt9.getInputMode();
		emojiSearch.setOnFinishListener(() -> tt9.setInputMode(previousMode));
		emojiSearch.start();
		tt9.getSuggestions(0, "", null);
		tt9.resetStatus();

		return true;
	}


	private boolean loadIndex(TraditionalT9 tt9) {
		if (EmojiIndex.getInstance() != null) {
			return true;
		}

		try (InputStream data = tt9.getResources().openRawResource(R.raw.emoji_index)) {
			final Paint paint = new Paint();
			EmojiIndex.init(data, paint::hasGlyph); // only show what this phone can display
			return EmojiIndex.getInstance() != null;
		} catch (Exception e) {
			Logger.e(getClass().getSimpleName(), "Failed loading the emoji index. " + e.getMessage());
			return false;
		}
	}
}
