package com.yangda.cardrecorder;

import java.util.Arrays;

/** Accept two consecutive observations per seat and keep its last play on blank frames. */
final class PlayTracker {
    private final String[] pending = new String[4];
    private final String[] confirmed = new String[4];

    PlayTracker() { reset(); }

    void reset() {
        clearPending();
        Arrays.fill(confirmed, "空");
    }

    void clearPending() { Arrays.fill(pending, null); }

    boolean observe(int seat, String play) {
        boolean changed = play != null && play.equals(pending[seat]) && !play.equals(confirmed[seat]);
        pending[seat] = play;
        if (changed) confirmed[seat] = play;
        return changed;
    }

    // Give immediate feedback without committing a transient animation as a play.
    String[] preview() {
        String[] visible = snapshot();
        for (int i = 0; i < visible.length; i++) {
            if (pending[i] != null && !pending[i].equals(confirmed[i])) {
                visible[i] = pending[i] + "？";
            }
        }
        return visible;
    }

    String[] snapshot() { return confirmed.clone(); }
}
