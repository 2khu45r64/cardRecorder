package com.yangda.cardrecorder;

/**
 * One detected playing-card corner in a cropped screenshot region.
 */
public final class CardMatchResult {
    public final String cardCode;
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
