package com.yangda.cardrecorder;

import org.junit.Test;
import java.util.ArrayList;
import java.util.List;
import static org.junit.Assert.*;

public class TableImageTest {
    @Test public void settlementNeedsAllThreeBandsAboveOverlay() {
        TableImage sheet=(x,y)-> y<120 ? 0x63b6be : y<438 ? 0xfdf5e5 :
                y<500 ? 0x309788 : 0x202630;
        assertTrue(sheet.settlement(1274,581));
        TableImage table=(x,y)-> y<200 ? sheet.rgb(x,y) : 0x508f90;
        assertFalse(table.settlement(1274,581));
        TableImage noFooter=(x,y)-> y<438 ? sheet.rgb(x,y) : 0xffffff;
        assertFalse(noFooter.settlement(1274,581));
        assertFalse(sheet.settlement(581,1274));
    }

    @Test public void readOriginalJokerInkAndIgnoreMinorityColor() {
        for (int ink : new int[]{0xb80510,0x56252b,0x151417}) {
            boolean red=ink!=0x151417;
            List<CardMatchResult> cards=new ArrayList<>();
            cards.add(new CardMatchResult(red?"BJ":"RJ",.9,3,5,16,100));
            TableImage image=(x,y)-> x>12 ? 0xeeeeee : y<25 ? (red?0x101010:0xb80510) : ink;
            image.verifyJokers(cards);
            assertEquals(red?"RJ":"BJ",cards.get(0).cardCode);
        }
    }

    @Test public void uncertainWordDoesNotOverrideOrdinaryCards() {
        List<CardMatchResult> cards=new ArrayList<>();
        cards.add(new CardMatchResult("SJ",.9,0,0,16,40));
        cards.add(new CardMatchResult("RJ",.9,30,0,16,100));
        TableImage faded=(x,y)->0xbbbbbb;
        faded.verifyJokers(cards);
        assertEquals(1,cards.size());
        assertEquals("SJ",cards.get(0).cardCode);
    }

    @Test public void settlementDropsAllPreviousEvidence() {
        PlayTracker tracker=new PlayTracker();
        List<CardMatchResult> cards=new ArrayList<>();
        cards.add(new CardMatchResult("BJ",.9,3,5,16,100));
        for(int seat=0;seat<4;seat++) {
            tracker.observe(seat,cards);
            tracker.observe(seat,cards);
        }
        tracker.reset();
        tracker.observe(0,cards);
        assertArrayEquals(new String[]{"空","空","空","空"},tracker.snapshot());
        tracker.observe(0,cards);
        assertEquals("小王",tracker.snapshot()[0]);
    }
}
