package com.yangda.cardrecorder;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** One ordered history per seat. A rank and suit identify one card in the deck. */
final class PlayTracker {
    static final int LIMIT = 12;
    private final List<Set<String>> pending = new ArrayList<>();
    private final List<Set<String>> older = new ArrayList<>();
    private final List<Set<String>> history = new ArrayList<>();

    PlayTracker() {
        for (int i=0; i<4; i++) {
            pending.add(new LinkedHashSet<>());
            older.add(new LinkedHashSet<>());
            history.add(new LinkedHashSet<>());
        }
    }

    void reset() {
        clearPending();
        newDeal();
    }

    // The preceding frame is the first observation of the new hand.
    // Retain it so an opening play visible for only two frames still counts.
    void newDeal() {
        for (Set<String> row : older) row.clear();
        for (Set<String> row : history) row.clear();
    }

    int longestHistory() {
        int count = 0;
        for (Set<String> row : history) count = Math.max(count,row.size());
        return count;
    }

    void clearPending() {
        for (Set<String> row : pending) row.clear();
        for (Set<String> row : older) row.clear();
    }

    void observe(int seat, List<CardMatchResult> cards) {
        Set<String> previous = pending.get(seat);
        Set<String> row = history.get(seat);
        Set<String> current = new LinkedHashSet<>();
        for (CardMatchResult card : cards) {
            current.add(card.cardCode);
            // A single dropped frame must not discard a short play.
            if ((previous.contains(card.cardCode) || older.get(seat).contains(card.cardCode))
                    && row.size() < LIMIT) row.add(card.cardCode);
        }
        older.set(seat,previous);
        pending.set(seat,current);
    }

    boolean awaitingConfirmation(int seat) {
        if (history.get(seat).size() >= LIMIT) return false;
        for (String code : pending.get(seat))
            if (!history.get(seat).contains(code)) return true;
        return false;
    }

    String[] snapshot() {
        String[] result = new String[4];
        for (int seat=0; seat<4; seat++) {
            StringBuilder text = new StringBuilder();
            for (String code : history.get(seat)) {
                if (text.length()>0) text.append(' ');
                text.append(CardMatchResult.label(code));
            }
            result[seat] = text.length()==0 ? "空" : text.toString();
        }
        return result;
    }
}
