package com.yangda.cardrecorder;

/**
 * Maps the mobile-landscape reference layout to a captured screenshot.
 *
 * The reference frame is 2048x945. A uniform scale is used so cards do not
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
    private static final float REFERENCE_HEIGHT = 945f;

    // Bounds are [left, top, right, bottom] in reference-image pixels.
    private static final float[][] REFERENCE_REGIONS = {
            {370f, 615f, 1678f, 875f}, // Hand
            {744f, 80f, 1294f, 295f},   // Opposite
            {216f, 248f, 744f, 465f},   // Left
            {1294f, 248f, 1824f, 465f}, // Right
            {750f, 380f, 1294f, 605f}   // Self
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

        float scale = scale(actualWidth, actualHeight);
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

        // Some games stretch to a shorter screen instead of letterboxing.
        if (region == TOP_PLAYER || region == LEFT_PLAYER || region == RIGHT_PLAYER) top = Math.min(top, Math.round(actualHeight * source[1] / REFERENCE_HEIGHT));
        return new int[]{left, top, right, bottom};
    }

    static float scale(int width, int height) {
        return Math.min(width / REFERENCE_WIDTH, height / REFERENCE_HEIGHT);
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(value, max));
    }
}
