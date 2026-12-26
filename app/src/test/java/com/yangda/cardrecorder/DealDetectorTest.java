package com.yangda.cardrecorder;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class DealDetectorTest {
    private static List<CardMatchResult> cards(char suit, int n) {
        List<CardMatchResult> result = new ArrayList<>();
        String[] ranks = "A 2 3 4 5 6 7 8 9 10 J Q".split(" ");
        for (int i=0; i<n; i++) result.add(new CardMatchResult(suit+ranks[i],.98,45*i,0,24,70));
        return result;
    }

    @Test public void fullDealThenAnotherWithSameTrump() {
        DealDetector detector = new DealDetector();
        PlayTracker tracker = new PlayTracker();
        for (int n=12; n>0; n--) {
            for (int frame=0; frame<2; frame++) {
                assertFalse(detector.observe(cards('C',n),tracker.longestHistory()));
                for (int seat=0; seat<4; seat++) {
                    tracker.observe(seat,cards("CDHS".charAt(seat),n).subList(n-1,n));
                }
            }
            // Table and hand may temporarily disappear between tricks.
            assertFalse(detector.observe(Collections.emptyList(),tracker.longestHistory()));
        }
        for (String row : tracker.snapshot()) assertEquals(12,row.split(" ").length);
        assertFalse(detector.observe(cards('D',12),12));
        tracker.observe(0,cards('D',1));
        assertTrue(detector.observe(cards('D',12),12));
        tracker.newDeal();
        tracker.observe(0,cards('D',1));
        assertArrayEquals(new String[]{"♦A","空","空","空"},tracker.snapshot());
        assertFalse(detector.observe(cards('D',12),1));
    }

    @Test public void partialDealAndInterruptedFrames() {
        DealDetector detector = new DealDetector();
        assertFalse(detector.observe(cards('H',10),0));
        assertFalse(detector.observe(cards('H',10),0));
        assertFalse(detector.observe(cards('H',9),3));
        assertFalse(detector.observe(cards('D',12),3));
        detector.interrupt();
        assertFalse(detector.observe(cards('D',7),3));
        assertFalse(detector.observe(cards('D',7),3));
        assertFalse(detector.observe(cards('D',11),3));
        assertTrue(detector.observe(cards('D',11),3));
        assertFalse(detector.observe(cards('D',11),0));
    }

    @Test public void manualResetDoesNotRecountCardsStillOnTable() {
        PlayTracker tracker = new PlayTracker();
        for (int i=0; i<2; i++) tracker.observe(2,cards('S',2));
        tracker.manualReset();
        for (int i=0; i<4; i++) tracker.observe(2,cards('S',2));
        assertEquals("空",tracker.snapshot()[2]);
        tracker.observe(2,Collections.emptyList());
        tracker.observe(2,Collections.emptyList());
        tracker.observe(2,cards('S',1));
        tracker.observe(2,cards('S',1));
        assertEquals("♠A",tracker.snapshot()[2]);
    }
}
