package com.yangda.cardrecorder;

/**
 * Maps the mobile-landscape reference layout to a captured screenshot.
 *
 * The reference frame is 2048x921. A uniform scale is used so cards do not
 * become distorted when a device has a different aspect ratio. Any unused
 * space is treated as centered letterboxing.
 *
 * Player-play regions are deliberately wider than the initial observation
 * boxes to tolerate moderate layout and card-position differences. The hand
 * region remains separate and is not expanded into the played-card regions.
 */
public final class ScreenRegionMapper {

    public static final int HAND = 0;
    public static final int TOP_PLAYER = 1;
    public static final int LEFT_PLAYER = 2;
    public static final int RIGHT_PLAYER = 3;
    public static final int SELF_PLAYED = 4;

    private static final float REFERENCE_WIDTH = 2048f;
    private static final float REFERENCE_HEIGHT = 921f;

    // Bounds are [left, top, right, bottom] in reference-image pixels.
    private static final float[][] REFERENCE_REGIONS = {
            {520f, 535f, 1330f, 770f},   // Own hand
            {775f, 55f, 1075f, 285f},    // Top player's played cards (expanded)
            {305f, 190f, 635f, 435f},    // Left player's played cards (expanded)
            {1215f, 190f, 1545f, 435f},  // Right player's played cards (expanded)
            {755f, 315f, 1095f, 555f}    // Own played cards (expanded)
    };

    private ScreenRegionMapper() {
    }

    /**
     * Maps a reference region into the actual screenshot dimensions.
     * The reference frame is uniformly scaled and centered, preserving its
     * aspect ratio instead of stretching coordinates independently.
     *
     * @param region one of HAND, TOP_PLAYER, LEFT_PLAYER, RIGHT_PLAYER,
     *               or SELF_PLAYED
     * @param actualWidth actual screenshot bitmap width
     * @param actualHeight actual screenshot bitmap height
     * @return [left, top, right, bottom], or null for invalid input
     */
    public static int[] getRegion(int region, int actualWidth, int actualHeight) {
        if (region < 0 || region >= REFERENCE_REGIONS.length
                || actualWidth <= 0 || actualHeight <= 0) {
            return null;
        }

        float scale = Math.min(
                actualWidth / REFERENCE_WIDTH,
                actualHeight / REFERENCE_HEIGHT);
        float offsetX = (actualWidth - REFERENCE_WIDTH * scale) / 2f;
        float offsetY = (actualHeight - REFERENCE_HEIGHT * scale) / 2f;
        float[] source = REFERENCE_REGIONS[region];

        int left = clamp(Math.round(offsetX + source[0] * scale),
                0, actualWidth - 1);
        int top = clamp(Math.round(offsetY + source[1] * scale),
                0, actualHeight - 1);
        int right = clamp(Math.round(offsetX + source[2] * scale),
                left + 1, actualWidth);
        int bottom = clamp(Math.round(offsetY + source[3] * scale),
                top + 1, actualHeight);

        return new int[]{left, top, right, bottom};
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(value, max));
    }
}
