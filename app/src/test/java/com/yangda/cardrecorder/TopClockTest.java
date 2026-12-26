package com.yangda.cardrecorder;

import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import static org.junit.Assert.*;

public class TopClockTest {
    @Test public void dialAndBellsAreMaskedButNotTheSuitOrOtherCards() {
        for (double scale : new double[]{.5,1,1.35,1.6}) {
            int w=(int)(550*scale), h=(int)(215*scale), center=(int)(280*scale);
            byte[] mask=new byte[w*h];
            Arrays.fill(mask,(byte)1);
            TableImage dial=(x,y)->Math.hypot(x-center,y-62*scale)<33*scale ? 0xfba51c : 0xeeeeee;
            assertTrue(TopClock.mask(dial,mask,w,h,scale,center));
            assertEquals(TopClock.HIDDEN,mask[(int)(62*scale)*w+center]);
            assertEquals(TopClock.HIDDEN,mask[(int)(33*scale)*w+center-(int)(28*scale)]);
            assertEquals(1,mask[(int)(92*scale)*w+center-(int)(44*scale)]);
            assertEquals(1,mask[(int)(62*scale)*w+center-(int)(88*scale)]);
        }
    }

    @Test public void isolatedStarAndOrangeButtonDoNotTriggerMask() {
        byte[] pixels=new byte[550*215];
        TableImage star=(x,y)->Math.hypot(x-250,y-170)<11 ? 0xfba51c : 0xeeeeee;
        assertFalse(TopClock.mask(star,pixels,550,215,1,280));
        assertFalse(TopClock.mask((x,y)->0xfba51c,pixels,550,215,1,280));
        assertArrayEquals(new byte[pixels.length],pixels);
    }

    @Test public void briefPlayStillNeedsTwoMatchingFrames() {
        PlayTracker tracker=new PlayTracker();
        List<CardMatchResult> play=Collections.singletonList(new CardMatchResult("D7",.93,220,33,27,71));
        tracker.observe(2,play);
        assertTrue(tracker.awaitingConfirmation(2));
        assertEquals("空",tracker.snapshot()[2]);
        tracker.observe(2,Collections.emptyList());
        tracker.observe(2,play);
        assertFalse(tracker.awaitingConfirmation(2));
        tracker.observe(2,play);
        assertEquals("♦7",tracker.snapshot()[2]);
    }
}
