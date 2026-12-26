package com.yangda.cardrecorder;

/** Display order of the four history cells, from the local player's perspective. */
enum Seat {
    SELF("自己", ScreenRegionMapper.SELF_PLAYED),
    NEXT("下家", ScreenRegionMapper.RIGHT_PLAYER),
    OPPOSITE("对家", ScreenRegionMapper.TOP_PLAYER),
    PREVIOUS("上家", ScreenRegionMapper.LEFT_PLAYER);

    final String label;
    final int region;

    Seat(String label, int region) {
        this.label = label;
        this.region = region;
    }
}
