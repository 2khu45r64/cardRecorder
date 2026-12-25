package com.yangda.cardrecorder;

/**
 * Mobile landscape reference layout.
 *
 * Reference image: 2048 x 921 pixels.
 * Coordinates are normalized to the reference image so they can be mapped
 * to the actual MediaProjection bitmap size.
 *
 * NOTE: These are initial observation zones from one screenshot. They must
 * be validated against additional in-game frames before being treated as
 * final detection bounds.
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
            {520f, 535f, 1330f, 770f},  // Own hand
            {805f, 75f, 1045f, 260f},   // Top player's played cards
            {345f, 220f, 585f, 405f},   // Left player's played cards
            {1255f, 220f, 1500f, 405f}, // Right player's played cards
            {805f, 340f, 1045f, 530f}   // Own played cards
    };

    private ScreenRegionMapper() {
    }

    /**
     * Maps a reference region to the actual screenshot dimensions.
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

        float scaleX = actualWidth / REFERENCE_WIDTH;
        float scaleY = actualHeight / REFERENCE_HEIGHT;
        float[] source = REFERENCE_REGIONS[region];

        int left = clamp(Math.round(source[0] * scaleX), 0, actualWidth - 1);
        int top = clamp(Math.round(source[1] * scaleY), 0, actualHeight - 1);
        int right = clamp(Math.round(source[2] * scaleX), left + 1, actualWidth);
        int bottom = clamp(Math.round(source[3] * scaleY), top + 1, actualHeight);

        return new int[]{left, top, right, bottom};
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(value, max));
    }
}
