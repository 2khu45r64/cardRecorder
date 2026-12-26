package com.yangda.cardrecorder;

import org.junit.Test;

import ar.com.hjg.pngj.PngReader;
import java.io.File;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.io.FileInputStream;
import ar.com.hjg.pngj.ImageLineInt;

import static org.junit.Assert.*;

public class CardTemplateMatcherTest {
    private static final class Corner {
        final int w, h;
        final byte[] mask;
        Corner(ZipInputStream zip) {
            PngReader png = new PngReader(zip);
            png.setShouldCloseStream(false);
            w = png.imgInfo.cols;
            h = png.imgInfo.rows;
            mask = new byte[w*h];
            for (int y = 0; y < h; y++) {
                int[] row = ((ImageLineInt) png.readRow()).getScanline();
                if (y < 2 || y >= h-2) continue;
                for (int x = 2; x < w-2; x++) {
                    int i = x * png.imgInfo.channels;
                    mask[y*w+x] = CardTemplateMatcher.ink(row[i],row[i+1],row[i+2]);
                }
            }
            png.end();
        }

        void paste(byte[] dest, int offset) {
            for (int y = 0; y < h; y++) System.arraycopy(mask,y*w,dest,y*200+offset,w);
        }
    }

    private Map<String, Corner> loadDeck(CardTemplateMatcher matcher) throws Exception {
        Map<String, Corner> deck = new HashMap<>();
        File asset = new File("src/main/assets/card_templates.zip");
        try (ZipInputStream zip = new ZipInputStream(new FileInputStream(asset))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                String name = entry.getName();
                if (!name.startsWith("cards/") || !name.endsWith(".png")) continue;
                String code = name.substring(6,name.length()-4);
                Corner image = new Corner(zip);
                matcher.add(code,image.mask.clone(),image.w,image.h);
                deck.put(code,image);
            }
        }
        assertEquals(54,deck.size());
        return deck;
    }

    @Test public void thinOneRemainsPartOfTen() throws Exception {
        CardTemplateMatcher matcher = new CardTemplateMatcher();
        loadDeck(matcher);
        // A downscaled red 10. The 1 is one pixel wide and ends two rows early.
        String[] rows = {
                "......###...", ".#..######..", ".#..##...##.",
                ".#.##....##.", ".#.##....##.", ".#.##....##.",
                ".#.##....##.", ".#.##....##.", ".#.##....##.",
                ".#..##...##.", ".....#####..", "......###...",
                "............", "............", "..#.....#...",
                "#####.#####.", "############", "############",
                "############", "###########.", ".#########..",
                "..#######...", "....###....."
        };
        byte[] pixels = new byte[12*rows.length];
        for (int y=0; y<rows.length; y++)
            for (int x=0; x<12; x++)
                if (rows[y].charAt(x)=='#') pixels[y*12+x]=2;
        List<CardMatchResult> cards = matcher.recognize(pixels,12,rows.length,.33);
        assertEquals(1,cards.size());
        assertEquals("H10",cards.get(0).cardCode);
    }

    @Test public void ordinaryCardsAcrossDisplaySizes() throws Exception {
        CardTemplateMatcher matcher = new CardTemplateMatcher();
        Map<String, Corner> deck = loadDeck(matcher);
        for (String code : deck.keySet()) {
            if (code.equals("BJ") || code.equals("RJ")) continue;
            Corner image = deck.get(code);
            for (int width : new int[]{1280, 1920, 2400, 2772}) {
                double scale = width/2048.0;
                double factor = scale*(code.equals("S4") ? 187 : 110)/image.h;
                int w = (int)Math.round(image.w*factor);
                int h = (int)Math.round(image.h*factor);
                byte[] scaled = new byte[w*h];
                for (int y=0; y<h; y++) {
                    for (int x=0; x<w; x++) {
                        int row = (2*y+1)*image.h/(2*h);
                        int col = (2*x+1)*image.w/(2*w);
                        scaled[y*w+x] = image.mask[row*image.w+col];
                    }
                }
                List<CardMatchResult> cards = matcher.recognize(scaled,w,h,scale);
                assertEquals(code+" at "+width,1,cards.size());
                assertEquals("width "+width,code,cards.get(0).cardCode);
            }
        }
    }

    @Test public void loadFullDeckAndRecognizeAdjacentCorners() throws Exception {
        CardTemplateMatcher matcher = new CardTemplateMatcher();
        Map<String, Corner> deck = loadDeck(matcher);
        int[] panel = new int[100*80];
        java.util.Arrays.fill(panel,0xffeeeeee);
        assertEquals(TrumpSuit.UNKNOWN,matcher.bidIcon(panel,100,80,1,new byte[panel.length]));
        // Place a single scaled suit silhouette on a white panel, with no rank.
        for (String code : new String[]{"C3","D3","H3","S3"}) {
            Corner corner = deck.get(code);
            java.util.Arrays.fill(panel,0xffeeeeee);
            int top = corner.h/2;
            for (int y=0; y<48; y++) {
                for (int x=0; x<66; x++) {
                    byte color = corner.mask[(top+y*(corner.h-top)/48)*corner.w+x*corner.w/66];
                    if (color!=0) panel[(y+12)*100+x+16]=color==1 ? 0xff181818 : 0xfff44840;
                }
            }
            assertEquals(code,TrumpSuit.fromCode(code.charAt(0)),
                    matcher.bidIcon(panel,100,80,1,new byte[panel.length]));
        }
        for (String code : deck.keySet()) {
            Corner image = deck.get(code);
            int w = image.w, h = image.h;
            // S4 also includes the large face symbol, unlike the corner-only crops.
            List<CardMatchResult> cards = matcher.recognize(image.mask.clone(),w,h,
                    code.equals("S4") ? 1.4 : h/110.0);
            assertEquals(code,1,cards.size());
            assertEquals(code,cards.get(0).cardCode);
        }
        // The same glyphs must also classify correctly on a device with the other ink color.
        for (String word : new String[]{"BJ","RJ"}) {
            Corner source = deck.get(word);
            for (int factor=1; factor<=2; factor++) {
                int w=source.w*factor,h=source.h*factor;
                byte[] recolored = new byte[w*h];
                for (int y=0; y<h; y++) {
                    for (int x=0; x<w; x++) {
                        if (source.mask[y/factor*source.w+x/factor]!=0)
                            recolored[y*w+x]=word.equals("BJ") ? CardTemplateMatcher.ink(163,5,7)
                                    : CardTemplateMatcher.ink(14,12,16);
                    }
                }
                List<CardMatchResult> read=matcher.recognize(recolored,w,h,h/150.0);
                assertEquals(1,read.size());
                assertEquals(word.equals("BJ") ? "RJ" : "BJ",read.get(0).cardCode);
            }
        }
        assertTrue(matcher.recognize(new byte[200*120],200,120,1).isEmpty());
        byte[] pair = new byte[200*120];
        deck.get("C10").paste(pair,0);
        deck.get("C3").paste(pair,64);
        List<CardMatchResult> cards = matcher.recognize(pair,200,120,1);
        assertEquals(2,cards.size());
        assertEquals("C10",cards.get(0).cardCode);
        assertEquals("C3",cards.get(1).cardCode);
    }

    private static CardMatchResult card(String code) {
        CardMatchResult card = new CardMatchResult(code,0.95,40,5,26,70);
        return card;
    }

    @Test public void ignoreTransientAndRepeatedPlays() {
        PlayTracker tracker = new PlayTracker();
        List<CardMatchResult> three = java.util.Collections.singletonList(card("C3"));
        tracker.observe(0,three);
        tracker.observe(0,java.util.Collections.emptyList());
        tracker.observe(0,java.util.Collections.emptyList());
        tracker.observe(0,three);
        assertEquals("空",tracker.snapshot()[0]);
        tracker.observe(0,three);
        tracker.observe(0,three);
        assertEquals("♣3",tracker.snapshot()[0]);
        tracker.clearPending();
        List<CardMatchResult> group = java.util.Arrays.asList(card("C3"),
                card("C8"),card("H9"));
        tracker.observe(0,group);
        tracker.observe(0,group);
        tracker.observe(0,three);
        tracker.observe(0,three);
        tracker.observe(0,java.util.Collections.emptyList());
        assertArrayEquals(new String[]{"♣3 ♣8 ♥9","空","空","空"},tracker.snapshot());
        tracker.reset();
        assertEquals("空",tracker.snapshot()[0]);
    }

    @Test public void bothJokersStayDistinctAcrossOneMissedFrame() {
        assertEquals("大王",CardMatchResult.label("RJ"));
        assertEquals("小王",CardMatchResult.label("BJ"));
        PlayTracker tracker = new PlayTracker();
        List<CardMatchResult> black = java.util.Collections.singletonList(card("BJ"));
        List<CardMatchResult> red = java.util.Collections.singletonList(card("RJ"));
        tracker.observe(1,black);
        tracker.observe(1,java.util.Collections.emptyList());
        assertEquals("空",tracker.snapshot()[1]);
        tracker.observe(1,black);
        tracker.observe(1,red);
        tracker.observe(1,red);
        assertEquals("小王 大王",tracker.snapshot()[1]);
        tracker.reset();
        tracker.observe(1,black);
        tracker.clearPending();
        tracker.observe(1,black);
        assertEquals("空",tracker.snapshot()[1]);
    }

    @Test public void keepTwelvePlaysForEachSeatInOrder() {
        PlayTracker tracker = new PlayTracker();
        String[] ranks = "A 9 2 10 Q K J 8 3 4 6 7 5".split(" ");
        for (int seat=0; seat<4; seat++) {
            for (String rank : ranks) {
                List<CardMatchResult> play = java.util.Collections.singletonList(
                        card("CDHS".charAt(seat)+rank));
                tracker.observe(seat,play);
                tracker.observe(seat,play);
                tracker.clearPending();
            }
        }
        for (int seat=0; seat<4; seat++) {
            String[] row = tracker.snapshot()[seat].split(" ");
            assertEquals(12,row.length);
            for (int i=0; i<12; i++) assertEquals("♣♦♥♠".charAt(seat)+ranks[i],row[i]);
        }
    }

    @Test public void everySuitAndBothJokersFollowTheBid() {
        for (TrumpSuit trump : TrumpSuit.values()) {
            int count = 0;
            for (char suit : "CDHS".toCharArray()) {
                for (String rank : "A 2 3 4 5 6 7 8 9 10 J Q K".split(" ")) {
                    boolean red = trump.highlights(CardMatchResult.label(suit+rank));
                    assertEquals(TrumpSuit.fromCode(suit)==trump || rank.equals("2") || rank.equals("7"),red);
                    if (red) count++;
                }
            }
            assertTrue(trump.highlights(CardMatchResult.label("BJ")));
            assertTrue(trump.highlights(CardMatchResult.label("RJ")));
            assertEquals(trump==TrumpSuit.UNKNOWN ? 8 : 19,count);
            assertFalse(trump.highlights("边缘72"));
        }
    }

    @Test public void bidMustStabilizeAndSurvivesOcclusion() {
        TrumpSuit.State state = new TrumpSuit.State();
        state.observe(TrumpSuit.DIAMOND);
        assertEquals(TrumpSuit.UNKNOWN,state.current());
        state.observe(TrumpSuit.DIAMOND);
        state.observe(TrumpSuit.HEART);
        state.observe(TrumpSuit.UNKNOWN);
        assertEquals(TrumpSuit.DIAMOND,state.current());
        state.observe(TrumpSuit.SPADE);
        state.observe(TrumpSuit.SPADE);
        assertEquals(TrumpSuit.SPADE,state.current());
        state.reset();
        assertEquals(TrumpSuit.UNKNOWN,state.current());
    }

    @Test public void seatsAndHandStaySeparate() {
        for (int[] screen : new int[][]{{2048,945},{2048,921},{1800,832},{2340,1080},{1280,720}}) {
            for (int i = 0; i < 5; i++) {
                int[] a = ScreenRegionMapper.getRegion(i,screen[0],screen[1]);
                assertTrue(a[0] < a[2] && a[1] < a[3]);
                for (int j = 0; j < i; j++) {
                    int[] b = ScreenRegionMapper.getRegion(j,screen[0],screen[1]);
                    assertTrue(a[2]<=b[0] || b[2]<=a[0] || a[3]<=b[1] || b[3]<=a[1]);
                }
            }
        }
    }
}
