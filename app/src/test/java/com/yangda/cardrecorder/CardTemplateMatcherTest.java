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

    @Test public void loadFullDeckAndRecognizeAdjacentCorners() throws Exception {
        CardTemplateMatcher matcher = new CardTemplateMatcher();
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
        for (String code : deck.keySet()) {
            Corner image = deck.get(code);
            int w = image.w, h = image.h;
            // S4 also includes the large face symbol, unlike the corner-only crops.
            List<CardMatchResult> cards = matcher.recognize(image.mask.clone(),w,h,
                    code.equals("S4") ? 1.4 : h/110.0);
            assertEquals(code,1,cards.size());
            assertEquals(code,cards.get(0).cardCode);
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

    private static CardMatchResult card(String code, byte star) {
        CardMatchResult card = new CardMatchResult(code,0.95,40,5,26,70);
        card.star = star;
        return card;
    }

    @Test public void ignoreTransientAndRepeatedPlays() {
        PlayTracker tracker = new PlayTracker();
        List<CardMatchResult> three = java.util.Collections.singletonList(card("C3",StarDetector.NONE));
        tracker.observe(0,three);
        tracker.observe(0,java.util.Collections.emptyList());
        tracker.observe(0,three);
        assertEquals("空",tracker.snapshot()[0]);
        tracker.observe(0,three);
        tracker.observe(0,three);
        assertEquals("♣3",tracker.snapshot()[0]);
        tracker.clearPending();
        List<CardMatchResult> group = java.util.Arrays.asList(card("C3",StarDetector.YELLOW),
                card("C8",StarDetector.BLUE),card("H9",StarDetector.NONE));
        tracker.observe(0,group);
        tracker.observe(0,group);
        tracker.observe(0,three);
        tracker.observe(0,three);
        tracker.observe(0,java.util.Collections.emptyList());
        assertArrayEquals(new String[]{"★♣3 ★♣8 ♥9","空","空","空"},tracker.snapshot());
        tracker.reset();
        assertEquals("空",tracker.snapshot()[0]);
    }

    @Test public void keepTwelvePlaysForEachSeatInOrder() {
        PlayTracker tracker = new PlayTracker();
        String[] ranks = "A 9 2 10 Q K J 8 3 4 6 7 5".split(" ");
        for (int seat=0; seat<4; seat++) {
            for (String rank : ranks) {
                List<CardMatchResult> play = java.util.Collections.singletonList(
                        card("CDHS".charAt(seat)+rank,StarDetector.NONE));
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

    @Test public void matchBothBadgeColorsOnlyUnderTheirCard() throws Exception {
        StarDetector detector = new StarDetector();
        Map<Byte,int[]> images = new HashMap<>();
        Map<Byte,Integer> widths = new HashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new FileInputStream("src/main/assets/card_templates.zip"))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                String name = entry.getName();
                if (!name.matches("stars/(blue|yellow)[.]png")) continue;
                byte kind = name.contains("blue") ? StarDetector.BLUE : StarDetector.YELLOW;
                PngReader png = new PngReader(zip);
                png.setShouldCloseStream(false);
                int w = png.imgInfo.cols, h = png.imgInfo.rows;
                int[] image = new int[w*h];
                for (int y=0; y<h; y++) {
                    int[] row = ((ImageLineInt)png.readRow()).getScanline();
                    for (int x=0; x<w; x++) {
                        int i=x*png.imgInfo.channels;
                        image[y*w+x]=(row[i]<<16)|(row[i+1]<<8)|row[i+2];
                    }
                }
                png.end();
                detector.add(kind,image,w,h);
                images.put(kind,image);
                widths.put(kind,w);
            }
        }
        assertTrue(detector.ready());
        for (byte kind : images.keySet()) {
            int[] src = images.get(kind);
            int w = widths.get(kind), h = src.length/w;
            byte[] colors = new byte[220*200];
            for (int y=0; y<29; y++) {
                for (int x=0; x<29; x++) {
                    int c=src[y*h/29*w+x*w/29];
                    colors[(134+y)*220+36+x] = StarDetector.color(c>>16&255,c>>8&255,c&255);
                }
            }
            assertEquals(kind,detector.find(colors,220,200,card("H9",StarDetector.NONE),1));
            assertEquals(StarDetector.NONE,detector.find(colors,220,200,
                    new CardMatchResult("C8",1,100,5,26,70),1));
        }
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
