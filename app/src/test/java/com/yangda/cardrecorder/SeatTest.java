package com.yangda.cardrecorder;

import java.util.Collections;
import org.junit.Test;
import static org.junit.Assert.*;

public class SeatTest {
    @Test public void rightIsNextAndLeftIsPrevious() {
        Seat[] seats = Seat.values();
        assertArrayEquals(new Seat[]{Seat.SELF, Seat.NEXT, Seat.OPPOSITE, Seat.PREVIOUS}, seats);
        assertEquals("下家", seats[1].label);
        assertEquals("上家", seats[3].label);
        assertEquals(ScreenRegionMapper.SELF_PLAYED, seats[0].region);
        assertEquals(ScreenRegionMapper.TOP_PLAYER, seats[2].region);
        for (int[] size : new int[][]{{2048,945},{2048,921},{2772,1280},{1280,720}}) {
            int mid = size[0]/2;
            assertTrue(ScreenRegionMapper.getRegion(seats[1].region,size[0],size[1])[0] > mid);
            assertTrue(ScreenRegionMapper.getRegion(seats[3].region,size[0],size[1])[2] < mid);
        }
        // Reference screenshot: left plays club 8 and right plays club Q.
        PlayTracker tracker = new PlayTracker();
        for (int frame=0; frame<2; frame++) {
            for (int i=0; i<seats.length; i++) {
                String code;
                switch (seats[i].region) {
                    case ScreenRegionMapper.LEFT_PLAYER: code="C8"; break;
                    case ScreenRegionMapper.RIGHT_PLAYER: code="CQ"; break;
                    case ScreenRegionMapper.TOP_PLAYER: code="H9"; break;
                    case ScreenRegionMapper.SELF_PLAYED: code="C3"; break;
                    default: throw new AssertionError();
                }
                tracker.observe(i, Collections.singletonList(new CardMatchResult(code,1,0,0,27,71)));
            }
        }
        assertArrayEquals(new String[]{"♣3","♣Q","♥9","♣8"}, tracker.snapshot());
    }
}
