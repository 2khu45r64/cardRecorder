package com.yangda.cardrecorder;

/** The small suit card beside the bid determines the current trump suit. */
enum TrumpSuit {
    UNKNOWN("—"), CLUB("♣"), DIAMOND("♦"), HEART("♥"), SPADE("♠");

    final String symbol;
    TrumpSuit(String symbol) { this.symbol = symbol; }

    static TrumpSuit fromCode(char code) {
        switch (code) {
            case 'C': return CLUB;
            case 'D': return DIAMOND;
            case 'H': return HEART;
            case 'S': return SPADE;
            default: return UNKNOWN;
        }
    }

    boolean highlights(String label) {
        if ("大王".equals(label) || "小王".equals(label)) return true;
        if (label.length()<2 || "♣♦♥♠".indexOf(label.charAt(0))<0) return false;
        String rank = label.substring(1);
        return "2".equals(rank) || "7".equals(rank) || label.startsWith(symbol);
    }

    static final class State {
        private TrumpSuit last = UNKNOWN;
        private TrumpSuit confirmed = UNKNOWN;
        TrumpSuit current() { return confirmed; }
        void observe(TrumpSuit suit) {
            if (suit != UNKNOWN && suit == last) confirmed = suit;
            last = suit;
        }
        void reset() { confirmed = last = UNKNOWN; }
    }
}
