package io.github.sspanak.tt9.db.words;

import android.content.Context;
import android.os.CancellationSignal;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;

import io.github.sspanak.tt9.db.BaseSyncStore;
import io.github.sspanak.tt9.db.entities.AddWordResult;
import io.github.sspanak.tt9.db.entities.CustomWord;
import io.github.sspanak.tt9.db.entities.NormalizationList;
import io.github.sspanak.tt9.db.entities.Word;
import io.github.sspanak.tt9.db.entities.WordList;
import io.github.sspanak.tt9.db.sqlite.DeleteOps;
import io.github.sspanak.tt9.db.sqlite.InsertOps;
import io.github.sspanak.tt9.db.sqlite.ReadOps;
import io.github.sspanak.tt9.db.sqlite.UpdateOps;
import io.github.sspanak.tt9.db.sqlite.WordDbOpener;
import io.github.sspanak.tt9.languages.Language;
import io.github.sspanak.tt9.languages.NullLanguage;
import io.github.sspanak.tt9.preferences.settings.SettingsStore;
import io.github.sspanak.tt9.util.Logger;
import io.github.sspanak.tt9.util.Text;
import io.github.sspanak.tt9.util.TextTools;
import io.github.sspanak.tt9.util.Timer;
import io.github.sspanak.tt9.util.TypoTools;


public class WordStore extends BaseSyncStore {
	private final String LOG_TAG = "sqlite.WordStore";
	private static final int CORRECTION_CANDIDATES_LIMIT = 80;
	private final ReadOps readOps;


	public WordStore(@NonNull Context context) {
		super(context);
		readOps = new ReadOps();
	}


	@NonNull
	@Override
	protected WordDbOpener openDb(Context context) {
		return WordDbOpener.getInstance(context);
	}


	/**
	 * Returns a list of the languages that are already loaded in the database.
	 */
	public ArrayList<Integer> exists(ArrayList<Language> languages) {
		ArrayList<Integer> loadedLanguages = new ArrayList<>();

		if (!checkOrNotify()) {
			return loadedLanguages;
		}

		for (Language language : languages) {
			if (readOps.exists(sqlite.getDb(), language.getId())) {
				loadedLanguages.add(language.getId());
			}
		}

		return loadedLanguages;
	}


	/**
	 * Checks if the given word exists in the factory dictionary for the specified language
	 * (case-insensitive).
	 */
	@Nullable
	public String getWord(@NonNull Language language, @NonNull String word, @NonNull String sequence) {
		if (checkOrNotify()) {
			return readOps.getWord(sqlite.getDb(), language, word, sequence);
		} else {
			return null;
		}
	}


	/**
	 * Loads words matching and similar to a given digit sequence
	 * For example: "7655" -> "roll" (exact match), but also: "rolled", "roller", "rolling", ...
	 * and other similar. When "onlyExactSequence" is TRUE, the word list is constrained only to
	 * the words with length equal to the digit sequence length (exact matches).
	 */
	public ArrayList<String> getMany(@NonNull CancellationSignal cancel, Language language, String sequence, boolean onlyExactSequence, String wordFilter, boolean orderByLength, int minimumWords, int maximumWords) {
		if (!checkOrNotify()) {
			return new ArrayList<>();
		}

		if (sequence == null || sequence.isEmpty()) {
			Logger.w(LOG_TAG, "Attempting to get words for an empty sequence.");
			return new ArrayList<>();
		}

		if (language == null || language instanceof NullLanguage) {
			Logger.w(LOG_TAG, "Attempting to get words for NULL language.");
			return new ArrayList<>();
		}

		final int minWords = Math.max(minimumWords, 0);
		final int maxWords = maximumWords >= 0 ? Math.max(maximumWords, minWords) : maximumWords;
		final String filter = wordFilter == null ? "" : wordFilter;

		Timer.start("get_positions");
		String positions = readOps.getSimilarWordPositions(sqlite.getDb(), cancel, language, sequence, onlyExactSequence, filter, minWords, maxWords);
		long positionsTime = Timer.stop("get_positions");

		Timer.start("get_words");
		ArrayList<String> words = readOps.getWords(sqlite.getDb(), cancel, language, positions, filter, orderByLength, false).toStringList();
		long wordsTime = Timer.stop("get_words");

		printLoadingSummary(sequence, words, positionsTime, wordsTime);
		if (!cancel.isCanceled()) { // do not cache empty results from aborted queries
			SlowQueryStats.add(language, sequence, wordFilter, minWords, (int) (positionsTime + wordsTime), positions);
		}

		return words;
	}


	/**
	 * Returns dictionary words whose digit sequence is one key mistake away from the given one
	 * (wrong, swapped, extra or missing key), best first. Used to display corrections in the
	 * suggestion list.
	 */
	@NonNull
	public ArrayList<String> getCorrections(@Nullable CancellationSignal cancel, @NonNull Language language, @NonNull String sequence, int maxWords) {
		ArrayList<String> corrections = new ArrayList<>();
		if (maxWords <= 0 || language instanceof NullLanguage || !TypoTools.canCorrect(sequence) || !checkOrNotify()) {
			return corrections;
		}

		Timer.start("typo_corrections");
		final int validPrefixLength = readOps.getLongestValidPrefixLength(sqlite.getDb(), language, sequence);
		LinkedHashMap<String, Integer> variants = TypoTools.sequenceVariants(sequence, validPrefixLength);
		ArrayList<TypoTools.Candidate> candidates = readOps.getWordsForSequences(sqlite.getDb(), cancel, language, variants.keySet(), CORRECTION_CANDIDATES_LIMIT);
		for (TypoTools.Candidate c : TypoTools.rankByKeys(candidates, variants, language.getLocale())) {
			// do not offer corrections with a different length when the user has typed only a few keys,
			// they are most likely the beginning of a longer word and not a typo
			if (sequence.length() < 4 && c.sequence.length() != sequence.length()) {
				continue;
			}
			corrections.add(c.word);
			if (corrections.size() >= maxWords) {
				break;
			}
		}
		Logger.d(LOG_TAG, "Typo corrections for: " + sequence + ": " + corrections + ". Time: " + Timer.stop("typo_corrections") + " ms");

		return corrections;
	}


	/**
	 * Returns a replacement for the given word, if it is not in the dictionary and there is a
	 * confident correction. Otherwise, returns null.
	 * When "lettersAreAccurate" is TRUE (ABC mode), the user chose each letter, so the correction
	 * with the closest spelling wins. Otherwise (Predictive mode), the letters were guessed from
	 * the keys, so only the key mistakes matter.
	 */
	@Nullable
	public String getAutoCorrection(@NonNull Language language, @NonNull String typedWord, boolean lettersAreAccurate) {
		if (language instanceof NullLanguage || typedWord.isEmpty() || !checkOrNotify()) {
			return null;
		}

		final String sequence;
		try {
			sequence = language.getDigitSequenceForWord(typedWord);
		} catch (Exception e) {
			return null;
		}

		if (!TypoTools.canCorrect(sequence) || readOps.exists(sqlite.getDb(), language, typedWord, sequence)) {
			return null;
		}

		Timer.start("typo_auto_correction");
		// In ABC mode, the spelling tells us where the mistake is. In Predictive mode, the dictionary does.
		final int validPrefixLength = lettersAreAccurate ? -1 : readOps.getLongestValidPrefixLength(sqlite.getDb(), language, sequence);
		LinkedHashMap<String, Integer> variants = TypoTools.sequenceVariants(sequence, validPrefixLength);
		if (lettersAreAccurate) {
			variants.put(sequence, TypoTools.COST_EXACT); // e.g. "bst" -> "bat", wrong letter on the right key
		}

		ArrayList<TypoTools.Candidate> candidates = readOps.getWordsForSequences(sqlite.getDb(), null, language, variants.keySet(), CORRECTION_CANDIDATES_LIMIT);

		String correction = null;
		if (lettersAreAccurate) {
			ArrayList<TypoTools.Candidate> ranked = TypoTools.rankByLetters(candidates, typedWord, variants, language.getLocale());
			if (!ranked.isEmpty() && TypoTools.isConfidentLetterCorrection(ranked.get(0), typedWord.length())) {
				correction = ranked.get(0).word;
			}
		} else {
			ArrayList<TypoTools.Candidate> ranked = TypoTools.rankByKeys(candidates, variants, language.getLocale());
			if (!ranked.isEmpty() && TypoTools.isConfidentKeyCorrection(ranked.get(0), sequence.length())) {
				correction = ranked.get(0).word;
			}
		}

		Logger.d(LOG_TAG, "Auto-correction: " + typedWord + " -> " + correction + ". Time: " + Timer.stop("typo_auto_correction") + " ms");
		return correction == null ? null : TypoTools.matchCase(typedWord, correction, language.getLocale());
	}


	@NonNull public ArrayList<CustomWord> getSimilarCustom(@NonNull String wordFilter, int maxWords, int offset) {
		return checkOrNotify() ? readOps.getCustomWords(sqlite.getDb(), wordFilter, maxWords, offset) : new ArrayList<>();
	}


	public long countCustom() {
		return checkOrNotify() ? readOps.countCustomWords(sqlite.getDb()) : 0;
	}


	public long countSimilarCustom(@NonNull String wordFilter) {
		return checkOrNotify() ? readOps.countCustomWords(sqlite.getDb(), wordFilter) : 0;
	}


	@NonNull public String getLanguageFileHash(Language language) {
		return language != null && !(language instanceof NullLanguage) && checkOrNotify() ? readOps.getLanguageFileHash(sqlite.getDb(), language.getId()) : "";
	}


	public void removeCustomWord(Language language, String word) {
		if (language == null || language instanceof NullLanguage || !checkOrNotify()) {
			return;
		}

		try {
			sqlite.beginTransaction();
			DeleteOps.deleteCustomWord(sqlite.getDb(), language.getId(), word);
			sqlite.finishTransaction();
		} catch (Exception e) {
			sqlite.failTransaction();
			Logger.e(LOG_TAG, "Failed deleting custom word: '" + word + "' for language: " + language.getId() + ". " + e.getMessage());
		}
	}


	/**
	 * Replaces an existing custom word with a new one. The operation is atomic: if the new word can
	 * not be added, the old one is kept.
	 */
	@NonNull public AddWordResult editCustomWord(@Nullable Language language, @NonNull String oldWord, @Nullable String newWord) {
		newWord = newWord == null ? "" : newWord.trim();
		if (newWord.isEmpty()) {
			return new AddWordResult(AddWordResult.CODE_BLANK_WORD, newWord);
		}

		if (language == null || language instanceof NullLanguage) {
			return new AddWordResult(AddWordResult.CODE_INVALID_LANGUAGE, newWord);
		}

		if (newWord.equals(oldWord)) {
			return new AddWordResult(AddWordResult.CODE_SUCCESS, newWord);
		}

		if (!checkOrNotify()) {
			return new AddWordResult(AddWordResult.CODE_GENERAL_ERROR, newWord);
		}

		final String sequence;
		try {
			if (TextTools.containsPunctuation(newWord)) {
				throw new IllegalArgumentException("Word contains punctuation.");
			}
			sequence = language.getDigitSequenceForWord(newWord);
		} catch (Exception e) {
			Logger.d(LOG_TAG, "Invalid replacement word: '" + newWord + "' for language: " + language.getId() + ". " + e.getMessage());
			return new AddWordResult(AddWordResult.CODE_INVALID_WORD, newWord);
		}

		// a case-only change would match the old word itself, so skip the check in that case
		if (!newWord.equalsIgnoreCase(oldWord) && readOps.exists(sqlite.getDb(), language, newWord, sequence)) {
			return new AddWordResult(AddWordResult.CODE_WORD_EXISTS, newWord);
		}

		try {
			sqlite.beginTransaction();
			DeleteOps.deleteCustomWord(sqlite.getDb(), language.getId(), oldWord);
			if (!InsertOps.insertCustomWord(sqlite.getDb(), language, sequence, newWord)) {
				throw new Exception("SQLite INSERT failure.");
			}
			sqlite.finishTransaction();
		} catch (Exception e) {
			sqlite.failTransaction();
			Logger.e(LOG_TAG, "Failed replacing custom word: '" + oldWord + "' with: '" + newWord + "' for language: " + language.getId() + ". " + e.getMessage());
			return new AddWordResult(AddWordResult.CODE_GENERAL_ERROR, newWord);
		}

		return new AddWordResult(AddWordResult.CODE_SUCCESS, newWord);
	}


	@NonNull public AddWordResult put(Language language, String word, boolean makeTopWord) {
		if (word == null || word.isEmpty()) {
			return new AddWordResult(AddWordResult.CODE_BLANK_WORD, word);
		}

		if (language == null || language instanceof NullLanguage) {
			return new AddWordResult(AddWordResult.CODE_INVALID_LANGUAGE, word);
		}

		if (!checkOrNotify()) {
			return new AddWordResult(AddWordResult.CODE_GENERAL_ERROR, word);
		}

		try {
			final String sequence = language.getDigitSequenceForWord(word);

			if (readOps.exists(sqlite.getDb(), language, word, sequence)) {
				return new AddWordResult(AddWordResult.CODE_WORD_EXISTS, word);
			}

			if (InsertOps.insertCustomWord(sqlite.getDb(), language, sequence, word)) {
				if (makeTopWord) {
					makeTopWord(language, word, sequence);
				}
			} else {
				throw new Exception("SQLite INSERT failure.");
			}
		} catch (Exception e) {
			String msg = "Failed inserting word: '" + word + "' for language: " + language.getId() + ". " + e.getMessage();
			Logger.e("insertWord", msg);
			return new AddWordResult(AddWordResult.CODE_GENERAL_ERROR, word);
		}

		return new AddWordResult(AddWordResult.CODE_SUCCESS, word);
	}


	public void makeTopWord(@NonNull Language language, @NonNull String word, @NonNull String sequence) {
		if (!checkOrNotify() || word.isEmpty() || sequence.isEmpty() || language instanceof NullLanguage) {
			return;
		}

		try {
			Timer.start(LOG_TAG);

			String topWordPositions = readOps.getWordPositions(sqlite.getDb(), null, language, sequence, 0, 0, Integer.MAX_VALUE, "");
			WordList topWords = readOps.getWords(sqlite.getDb(), null, language, topWordPositions, "", false, true);
			if (topWords.isEmpty()) {
				throw new Exception("No such word");
			}

			Word topWord = topWords.get(0);
			if (topWord.word.toUpperCase(language.getLocale()).equals(word.toUpperCase(language.getLocale()))) {
				Logger.d(LOG_TAG, "Word '" + word + "' is already the top word. Time: " + Timer.stop(LOG_TAG) + " ms");
				return;
			}

			int wordPosition = 0;
			for (Word tw : topWords) {
				if (tw.word.toUpperCase(language.getLocale()).equals(word.toUpperCase(language.getLocale()))) {
					wordPosition = tw.position;
					break;
				}
			}

			int newTopFrequency = topWord.frequency + 1;
			Text wordFilter = new Text(language, word.length() == 1 ? word : null);
			if (!UpdateOps.changeFrequency(sqlite.getDb(), language, wordFilter, wordPosition, newTopFrequency)) {
				throw new Exception("No such word");
			}

			if (newTopFrequency > SettingsStore.WORD_FREQUENCY_MAX) {
				scheduleNormalization(language, topWordPositions);
			}

			Logger.d(LOG_TAG, "Changed frequency of '" + word + "' to: " + newTopFrequency + ". Time: " + Timer.stop(LOG_TAG) + " ms");
		} catch (Exception e) {
			Logger.e(LOG_TAG,"Frequency change failed. Word: '" + word + "'. " + e.getMessage());
		}
	}


	public void normalizeNext() {
		if (!checkOrNotify()) {
			return;
		}

		Timer.start(LOG_TAG);

		try {
			sqlite.beginTransaction();
			NormalizationList normalizationList = readOps.getNextInNormalizationQueue(sqlite.getDb());
			UpdateOps.normalize(sqlite.getDb(), normalizationList);
			sqlite.finishTransaction();

			String message = normalizationList.langId > 0 ? "Normalized language: " + normalizationList.langId + ", positions: " + normalizationList.positions : "No languages to normalize";
			Logger.d(LOG_TAG, message + ". Time: " + Timer.stop(LOG_TAG) + " ms");
		} catch (Exception e) {
			sqlite.failTransaction();
			Logger.e(LOG_TAG, "Normalization failed. " + e.getMessage());
		}
	}


	public void scheduleNormalization(Language language, String positions) {
		if (language != null && !(language instanceof NullLanguage) && positions != null && !positions.isEmpty() && checkOrNotify()) {
			UpdateOps.scheduleNormalization(sqlite.getDb(), language, positions);
		}
	}


	private void printLoadingSummary(String sequence, ArrayList<String> words, long positionIndexTime, long wordsTime) {
		if (!Logger.isDebugLevel()) {
			return;
		}

		StringBuilder debugText = new StringBuilder("===== Word Loading Summary =====");
		debugText
			.append("\nWord Count: ").append(words.size())
			.append(".\nTime: ").append(positionIndexTime + wordsTime)
			.append(" ms (positions: ").append(positionIndexTime)
			.append(" ms, words: ").append(wordsTime).append(" ms).");

		if (words.isEmpty()) {
			debugText.append(" Sequence: ").append(sequence);
		} else {
			debugText.append("\n").append(words);
		}

		Logger.d(LOG_TAG, debugText.toString());
	}
}
