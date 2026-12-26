package com.yangda.cardrecorder;

/**
 * One detected playing-card corner in a cropped screenshot region.
 */
public final class CardMatchResult {
    public final String cardCode;
    byte star = StarDetector.NONE;

    static String label(String code) {
        if ("BJ".equals(code)) return "大王";
        if ("RJ".equals(code)) return "小王";
        int index = "CDHS".indexOf(code.charAt(0));
        return index < 0 ? code : "♣♦♥♠".charAt(index) + code.substring(1);
    }
    public final double confidence;
    public final int x;
    public final int y;
    public final int width;
    public final int height;

    public CardMatchResult(String cardCode, double confidence,
                           int x, int y, int width, int height) {
        this.cardCode = cardCode;
        this.confidence = confidence;
        this.x = x;
        this.y = y;
        this.width = width;
        this.height = height;
    }
}
