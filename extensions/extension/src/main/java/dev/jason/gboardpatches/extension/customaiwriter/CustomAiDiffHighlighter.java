package dev.jason.gboardpatches.extension.customaiwriter;

import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Pure client-side diff highlighter that compares an original input against an AI suggestion and
 * identifies only newly added or modified spans in the suggestion. Reused words remain plain and
 * removed words are omitted.
 */
final class CustomAiDiffHighlighter {
    /** Hard cap on LCS DP cells so pathological multi-thousand-word texts fail closed quickly. */
    private static final long MAX_LCS_CELLS = 250_000L;
    /** Minimum word count before the zero-shared-words full-translation guard applies. */
    private static final int FULL_REWRITE_GUARD_MIN_WORDS = 3;

    /** Immutable character range {@code [start, end)} inside the suggestion string. */
    static final class HighlightRange {
        final int start;
        final int end;

        HighlightRange(int start, int end) {
            this.start = start;
            this.end = end;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof HighlightRange that)) {
                return false;
            }
            return this.start == that.start && this.end == that.end;
        }

        @Override
        public int hashCode() {
            return 31 * start + end;
        }

        @Override
        public String toString() {
            return "[" + start + "," + end + ")";
        }
    }

    private static final class Token {
        final int start;
        final int end;
        final String text;
        final boolean isWord;

        Token(int start, int end, String text, boolean isWord) {
            this.start = start;
            this.end = end;
            this.text = text;
            this.isWord = isWord;
        }
    }

    private CustomAiDiffHighlighter() {
    }

    /**
     * Computes merged character highlight ranges in {@code suggestion} representing additions and
     * modifications relative to {@code original}.
     */
    static List<HighlightRange> computeHighlights(String original, String suggestion) {
        if (original == null || original.isEmpty() || suggestion == null || suggestion.isEmpty()) {
            return Collections.emptyList();
        }
        if (original.equals(suggestion)) {
            return Collections.emptyList();
        }

        List<Token> origTokens = tokenize(original);
        List<Token> suggTokens = tokenize(suggestion);
        int n = origTokens.size();
        int m = suggTokens.size();
        if (n == 0 || m == 0) {
            return Collections.emptyList();
        }

        int minLen = Math.min(n, m);
        int prefix = 0;
        while (prefix < minLen
                && origTokens.get(prefix).text.equals(suggTokens.get(prefix).text)) {
            prefix++;
        }

        int suffix = 0;
        while (suffix < (minLen - prefix)
                && origTokens.get(n - 1 - suffix).text.equals(
                        suggTokens.get(m - 1 - suffix).text)) {
            suffix++;
        }

        boolean[] matched = new boolean[m];
        for (int i = 0; i < prefix; i++) {
            matched[i] = true;
        }
        for (int i = 0; i < suffix; i++) {
            matched[m - 1 - i] = true;
        }

        int aLen = n - prefix - suffix;
        int bLen = m - prefix - suffix;
        if (bLen == 0) {
            // Every token in the suggestion existed in order in the original (e.g. pure removal).
            return Collections.emptyList();
        }

        if (aLen > 0) {
            if ((long) aLen * (long) bLen > MAX_LCS_CELLS) {
                return Collections.emptyList();
            }
            // Contiguity-aware LCS DP:
            // Primary objective: maximize LCS length (weight = 1 << 12).
            // Tie-breaker: minimize matched-run starts so unchanged anchors stay contiguous and
            // consecutive edits stay grouped together instead of splitting around stray stopwords.
            final int cols = bLen + 1;
            final int totalCells = (aLen + 1) * cols;
            final int[] bestFromGap = new int[totalCells];
            final int[] bestFromMatch = new int[totalCells];
            final boolean hasSuffixAnchor = suffix > 0;

            for (int i = aLen - 1; i >= 0; i--) {
                String origText = origTokens.get(prefix + i).text;
                int rowOffset = i * cols;
                int nextRowOffset = (i + 1) * cols;
                for (int j = bLen - 1; j >= 0; j--) {
                    int skipOrigGap = bestFromGap[nextRowOffset + j];
                    int skipSuggGap = bestFromGap[rowOffset + j + 1];
                    int bestSkip = Math.max(skipOrigGap, skipSuggGap);

                    int gapScore = bestSkip;
                    int matchScore = bestSkip;
                    if (origText.equals(suggTokens.get(prefix + j).text)) {
                        boolean connectsToSuffix = hasSuffixAnchor
                                && (i == aLen - 1) && (j == bLen - 1);
                        int tailScore = bestFromMatch[nextRowOffset + j + 1];
                        int continueMatch = (1 << 12) + tailScore;
                        int startNewRun = (1 << 12) - (connectsToSuffix ? 0 : 1) + tailScore;
                        if (startNewRun > gapScore) {
                            gapScore = startNewRun;
                        }
                        if (continueMatch > matchScore) {
                            matchScore = continueMatch;
                        }
                    }
                    bestFromGap[rowOffset + j] = gapScore;
                    bestFromMatch[rowOffset + j] = matchScore;
                }
            }

            // Backtrack using the contiguity-optimal state (prefix > 0 starts in matched state).
            int i = 0;
            int j = 0;
            boolean prevMatched = prefix > 0;
            while (i < aLen && j < bLen) {
                int idx = i * cols + j;
                int targetScore = prevMatched ? bestFromMatch[idx] : bestFromGap[idx];
                String origText = origTokens.get(prefix + i).text;
                String suggText = suggTokens.get(prefix + j).text;

                if (origText.equals(suggText)) {
                    boolean connectsToSuffix = hasSuffixAnchor
                            && (i == aLen - 1) && (j == bLen - 1);
                    int tailScore = bestFromMatch[(i + 1) * cols + j + 1];
                    int matchChoice = prevMatched
                            ? ((1 << 12) + tailScore)
                            : ((1 << 12) - (connectsToSuffix ? 0 : 1) + tailScore);
                    if (matchChoice == targetScore) {
                        matched[prefix + j] = true;
                        i++;
                        j++;
                        prevMatched = true;
                        continue;
                    }
                }
                int skipOrig = bestFromGap[(i + 1) * cols + j];
                int skipSugg = bestFromGap[i * cols + j + 1];
                if (skipOrig >= skipSugg) {
                    i++;
                } else {
                    j++;
                }
                prevMatched = false;
            }
        }

        // Semantic cleanup: absorb isolated single punctuation sandwiched directly between two
        // changed words (e.g. a rewritten clause with a reused comma) so the edit stays grouped.
        for (int k = 1; k < m - 1; k++) {
            if (matched[k] && !suggTokens.get(k).isWord && !matched[k - 1] && !matched[k + 1]) {
                matched[k] = false;
            }
        }

        // Guard against full translations / complete rewrites where zero words are reused.
        int suggestionWordCount = 0;
        int unchangedWordCount = 0;
        for (int k = 0; k < m; k++) {
            if (suggTokens.get(k).isWord) {
                suggestionWordCount++;
                if (matched[k]) {
                    unchangedWordCount++;
                }
            }
        }
        if (suggestionWordCount >= FULL_REWRITE_GUARD_MIN_WORDS && unchangedWordCount == 0) {
            return Collections.emptyList();
        }

        List<HighlightRange> ranges = new ArrayList<HighlightRange>();
        int runStart = -1;
        int runEnd = -1;
        boolean runHasWord = false;
        int prevTokenIndex = -1;

        for (int k = 0; k < m; k++) {
            if (matched[k]) {
                continue;
            }
            Token token = suggTokens.get(k);
            if (runStart < 0) {
                runStart = token.start;
                runEnd = token.end;
                runHasWord = token.isWord;
                prevTokenIndex = k;
                continue;
            }

            boolean consecutiveToken = (k == prevTokenIndex + 1);
            boolean directlyAdjacent = (runEnd == token.start);
            boolean canMergeAcrossSpace = consecutiveToken
                    && runHasWord
                    && !containsLineBreak(suggestion, runEnd, token.start);

            if (consecutiveToken && (directlyAdjacent || canMergeAcrossSpace)) {
                runEnd = token.end;
                runHasWord = runHasWord || token.isWord;
                prevTokenIndex = k;
            } else {
                ranges.add(new HighlightRange(runStart, runEnd));
                runStart = token.start;
                runEnd = token.end;
                runHasWord = token.isWord;
                prevTokenIndex = k;
            }
        }

        if (runStart >= 0) {
            ranges.add(new HighlightRange(runStart, runEnd));
        }
        return ranges;
    }

    /**
     * Applies subtle foreground tint spans to {@code suggestion} for use with a custom rounded-pill
     * renderer such as {@code DiffHighlightTextView}.
     */
    static CharSequence buildTintedText(String suggestion, List<HighlightRange> ranges,
            int highlightTextColor) {
        if (suggestion == null || suggestion.isEmpty() || ranges == null || ranges.isEmpty()) {
            return suggestion == null ? "" : suggestion;
        }
        SpannableString spannable = new SpannableString(suggestion);
        int length = suggestion.length();
        for (HighlightRange range : ranges) {
            int start = Math.max(0, Math.min(range.start, length));
            int end = Math.max(start, Math.min(range.end, length));
            if (start < end) {
                spannable.setSpan(
                        new ForegroundColorSpan(highlightTextColor),
                        start,
                        end,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        return spannable;
    }

    /**
     * Builds a styled {@link CharSequence} using standard background and foreground spans for plain
     * {@link android.widget.TextView} surfaces such as the Settings inline prompt tester.
     */
    static CharSequence buildInlinePreviewText(String original, String suggestion,
            CustomAiOverlayPalette palette) {
        if (suggestion == null || suggestion.isEmpty() || palette == null) {
            return suggestion == null ? "" : suggestion;
        }
        List<HighlightRange> ranges = computeHighlights(original, suggestion);
        if (ranges.isEmpty()) {
            return suggestion;
        }
        SpannableString spannable = new SpannableString(suggestion);
        int length = suggestion.length();
        for (HighlightRange range : ranges) {
            int start = Math.max(0, Math.min(range.start, length));
            int end = Math.max(start, Math.min(range.end, length));
            if (start < end) {
                spannable.setSpan(
                        new BackgroundColorSpan(palette.diffHighlightBg),
                        start,
                        end,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                spannable.setSpan(
                        new ForegroundColorSpan(palette.diffHighlightText),
                        start,
                        end,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        return spannable;
    }

    private static List<Token> tokenize(String text) {
        List<Token> tokens = new ArrayList<Token>();
        int length = text.length();
        int index = 0;
        while (index < length) {
            int cp = text.codePointAt(index);
            int charCount = Character.charCount(cp);
            if (Character.isWhitespace(cp)) {
                index += charCount;
                continue;
            }
            if (isIdeographic(cp)) {
                int end = index + charCount;
                tokens.add(new Token(index, end, text.substring(index, end), true));
                index = end;
                continue;
            }
            if (isWordChar(cp)) {
                int start = index;
                int cursor = index + charCount;
                while (cursor < length) {
                    int nextCp = text.codePointAt(cursor);
                    if (isIdeographic(nextCp)) {
                        break;
                    }
                    if (isWordChar(nextCp)) {
                        cursor += Character.charCount(nextCp);
                    } else if (isApostrophe(nextCp)
                            && hasFollowingWordChar(text, cursor + Character.charCount(nextCp))) {
                        cursor += Character.charCount(nextCp);
                    } else {
                        break;
                    }
                }
                tokens.add(new Token(start, cursor, text.substring(start, cursor), true));
                index = cursor;
                continue;
            }

            // Punctuation or symbol (keep variation selectors / combining marks attached to emojis).
            int start = index;
            int end = index + charCount;
            while (end < length) {
                int nextCp = text.codePointAt(end);
                if (isVariationSelector(nextCp) || isCombiningMark(nextCp)) {
                    end += Character.charCount(nextCp);
                } else {
                    break;
                }
            }
            tokens.add(new Token(start, end, text.substring(start, end), false));
            index = end;
        }
        return tokens;
    }

    private static boolean isWordChar(int cp) {
        return Character.isLetterOrDigit(cp) || isCombiningMark(cp);
    }

    private static boolean isCombiningMark(int cp) {
        int type = Character.getType(cp);
        return type == Character.NON_SPACING_MARK
                || type == Character.COMBINING_SPACING_MARK
                || type == Character.ENCLOSING_MARK;
    }

    private static boolean isIdeographic(int cp) {
        return Character.isIdeographic(cp);
    }

    private static boolean isApostrophe(int cp) {
        return cp == '\'' || cp == '\u2019';
    }

    private static boolean isVariationSelector(int cp) {
        return cp == 0xFE0E || cp == 0xFE0F;
    }

    private static boolean hasFollowingWordChar(String text, int index) {
        if (index >= text.length()) {
            return false;
        }
        int cp = text.codePointAt(index);
        return !isIdeographic(cp) && isWordChar(cp);
    }

    private static boolean containsLineBreak(String text, int start, int end) {
        for (int i = start; i < end; i++) {
            char ch = text.charAt(i);
            if (ch == '\n' || ch == '\r') {
                return true;
            }
        }
        return false;
    }
}
