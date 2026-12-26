package com.yangda.cardrecorder;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** One ordered history per seat. A rank and suit identify one card in the deck. */
final class PlayTracker {
    static final int LIMIT = 12;
    private final List<Map<String, Boolean>> pending = new ArrayList<>();
    private final List<Map<String, Boolean>> history = new ArrayList<>();

    PlayTracker() {
        for (int i=0; i<4; i++) {
            pending.add(new LinkedHashMap<>());
            history.add(new LinkedHashMap<>());
        }
    }

    void reset() {
        clearPending();
        for (Map<String, Boolean> row : history) row.clear();
    }

    void clearPending() {
        for (Map<String, Boolean> row : pending) row.clear();
    }

    void observe(int seat, List<CardMatchResult> cards) {
        Map<String, Boolean> previous = pending.get(seat);
        Map<String, Boolean> row = history.get(seat);
        Map<String, Boolean> current = new LinkedHashMap<>();
        for (CardMatchResult card : cards) {
            String code = card.cardCode;
            current.put(code,card.star != StarDetector.NONE || Boolean.TRUE.equals(current.get(code)));
        }
        for (Map.Entry<String, Boolean> item : current.entrySet()) {
            String code = item.getKey();
            if (!previous.containsKey(code)) continue;
            if (row.containsKey(code) || row.size() < LIMIT) {
                // A later unobstructed view can reveal a star. Never erase it on a missed frame.
                row.put(code,item.getValue() || previous.get(code) || Boolean.TRUE.equals(row.get(code)));
            }
        }
        pending.set(seat,current);
    }

    String[] snapshot() {
        String[] result = new String[4];
        for (int seat=0; seat<4; seat++) {
            StringBuilder text = new StringBuilder();
            for (Map.Entry<String, Boolean> item : history.get(seat).entrySet()) {
                if (text.length()>0) text.append(' ');
                if (item.getValue()) text.append('★');
                text.append(CardMatchResult.label(item.getKey()));
            }
            result[seat] = text.length()==0 ? "空" : text.toString();
        }
        return result;
    }
}
