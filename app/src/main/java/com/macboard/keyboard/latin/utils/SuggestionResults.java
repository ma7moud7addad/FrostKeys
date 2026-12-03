/*
 * Copyright (C) 2014 The Android Open Source Project
 * modified
 * SPDX-License-Identifier: Apache-2.0 AND GPL-3.0-only
 */

package com.macboard.keyboard.latin.utils;

import androidx.annotation.Nullable;
import com.macboard.keyboard.latin.SuggestedWords.SuggestedWordInfo;
import com.macboard.keyboard.latin.define.ProductionFlags;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.TreeSet;
import java.util.concurrent.ThreadLocalRandom;

/**
 * A TreeSet of SuggestedWordInfo that is bounded in size and throws everything that's smaller
 * than its limit
 */
public final class SuggestionResults extends TreeSet<SuggestedWordInfo> {
    public final ArrayList<SuggestedWordInfo> mRawSuggestions;
    // TODO: Instead of a boolean , we may want to include the context of this suggestion results,
    // such as {@link NgramContext}.
    public final boolean mIsBeginningOfSentence;
    public final boolean mFirstSuggestionExceedsConfidenceThreshold;
    private final int mCapacity;

    public SuggestionResults(final int capacity, final boolean isBeginningOfSentence,
            final boolean firstSuggestionExceedsConfidenceThreshold) {
        this(sSuggestedWordInfoComparator, capacity, isBeginningOfSentence,
                firstSuggestionExceedsConfidenceThreshold);
    }

    private SuggestionResults(final Comparator<SuggestedWordInfo> comparator, final int capacity,
            final boolean isBeginningOfSentence,
            final boolean firstSuggestionExceedsConfidenceThreshold) {
        super(comparator);
        mCapacity = capacity;
        if (ProductionFlags.INCLUDE_RAW_SUGGESTIONS) {
            mRawSuggestions = new ArrayList<>();
        } else {
            mRawSuggestions = null;
        }
        mIsBeginningOfSentence = isBeginningOfSentence;
        mFirstSuggestionExceedsConfidenceThreshold = firstSuggestionExceedsConfidenceThreshold;
    }

    @Override
    public boolean add(final SuggestedWordInfo e) {
        if (size() < mCapacity) return super.add(e);
        if (comparator().compare(e, last()) > 0) return false;
        super.add(e);
        pollLast(); // removes the last element
        return true;
    }

    @Override
    public boolean addAll(@Nullable final Collection<? extends SuggestedWordInfo> e) {
        if (null == e) return false;
        return super.addAll(e);
    }

    static final class SuggestedWordInfoComparator implements Comparator<SuggestedWordInfo> {
        /**
         * A new seed per keyboard process makes equal-frequency predictions vary naturally,
         * while keeping the comparator stable for the lifetime of this TreeSet. This is used
         * only after score and word length have tied, so learned frequency and context remain
         * the primary ranking signals.
         */
        private static final int RANDOM_TIE_BREAKER_SEED = ThreadLocalRandom.current().nextInt();

        // This comparator ranks the word info with the higher frequency first. That's because
        // that's the order we want our elements in.
        @Override
        public int compare(final SuggestedWordInfo o1, final SuggestedWordInfo o2) {
            if (o1.mScore > o2.mScore) return -1;
            if (o1.mScore < o2.mScore) return 1;
            if (o1.mCodePointCount < o2.mCodePointCount) return -1;
            if (o1.mCodePointCount > o2.mCodePointCount) return 1;
            if (o1.isKindOf(SuggestedWordInfo.KIND_PREDICTION)
                    && o2.isKindOf(SuggestedWordInfo.KIND_PREDICTION)
                    && !o1.mWord.equals(o2.mWord)) {
                final int randomOrder1 = randomOrder(o1.mWord);
                final int randomOrder2 = randomOrder(o2.mWord);
                if (randomOrder1 != randomOrder2) {
                    return Integer.compare(randomOrder1, randomOrder2);
                }
            }
            return o1.mWord.compareTo(o2.mWord);
        }

        private static int randomOrder(final String word) {
            int value = word.hashCode() ^ RANDOM_TIE_BREAKER_SEED;
            value ^= value >>> 16;
            value *= 0x45d9f3b;
            value ^= value >>> 16;
            return value;
        }
    }

    private static final SuggestedWordInfoComparator sSuggestedWordInfoComparator =
            new SuggestedWordInfoComparator();
}
