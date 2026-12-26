package com.yangda.cardrecorder;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Only hand cards participate here. A cleared trick or a changed bid alone never resets play. */
final class DealDetector {
    private final Set<String> known = new HashSet<>();
    private Set<String> previous = new HashSet<>();

    void reset() {
        known.clear();
        interrupt();
    }

    void interrupt() {
        previous.clear();
    }

    boolean observe(List<CardMatchResult> hand, int longestHistory) {
        Set<String> current = new HashSet<>();
        for (CardMatchResult card : hand) current.add(card.cardCode);
        previous.retainAll(current);
        Set<String> stable = previous;
        previous = current;
        int unseen = 0;
        for (String code : stable) if (!known.contains(code)) unseen++;

        // After six plays the old hand cannot contain nine cards. For a
        // shortened game also require a substantial change of hand identity.
        boolean newDeal = stable.size() >= 9 && (longestHistory >= 6 ||
                (longestHistory > 0 && known.size() >= 5 && unseen >= 5));
        if (newDeal) known.clear();
        // A deal animation may pause partway through. Do not learn the
        // replacement cards as part of the old hand before it is complete.
        if (newDeal || longestHistory == 0 || known.size() < 5 || unseen < 3)
            known.addAll(stable);
        return newDeal;
    }
}
