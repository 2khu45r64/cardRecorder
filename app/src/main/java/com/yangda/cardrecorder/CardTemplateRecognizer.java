package com.yangda.cardrecorder;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.Image;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Owned by the capture thread. Only the four play areas are read from each frame. */
final class CardTemplateRecognizer {
    private final CardTemplateMatcher matcher = new CardTemplateMatcher();
    private byte[] pixels = new byte[0];

    CardTemplateRecognizer(Context context) throws IOException {
        Set<String> codes = new HashSet<>();
        try (ZipInputStream zip = new ZipInputStream(context.getAssets().open("card_templates.zip"))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                String name = entry.getName();
                if (!name.startsWith("cards/") || !name.endsWith(".png")) continue;
                String code = name.substring(6,name.length()-4);
                if (!code.matches("[CDHS](10|[2-9JQKA])|[BR]J") || !codes.add(code))
                    throw new IOException("Unexpected card " + code);
                Bitmap bitmap = BitmapFactory.decodeStream(zip);
                if (bitmap == null) throw new IOException("Cannot decode " + code);
                try {
                    int w = bitmap.getWidth(), h = bitmap.getHeight();
                    int[] argb = new int[w*h];
                    bitmap.getPixels(argb,0,w,0,0,w,h);
                    byte[] mask = new byte[w*h];
                    for (int y = 2; y < h-2; y++) {
                        for (int x = 2; x < w-2; x++) {
                            int c = argb[y*w+x];
                            mask[y*w+x] = CardTemplateMatcher.ink(c>>16&255,c>>8&255,c&255);
                        }
                    }
                    matcher.add(code,mask,w,h);
                } finally {
                    bitmap.recycle();
                }
            }
        }
        if (codes.size() != 54) throw new IOException("Loaded " + codes.size() + "/54");
    }

    // Sample the same pixels as the recognizer, respecting the row padding on the phone.
    static void sampleRegion(Image image, int region, int[] out, int width, int height) {
        int[] bounds = ScreenRegionMapper.getRegion(region,image.getWidth(),image.getHeight());
        Image.Plane plane = image.getPlanes()[0];
        ByteBuffer src = plane.getBuffer();
        for (int y = 0; y < height; y++) {
            int row = bounds[1] + y*(bounds[3]-bounds[1])/height;
            int start = src.position() + row*plane.getRowStride();
            for (int x = 0; x < width; x++) {
                int col = bounds[0] + x*(bounds[2]-bounds[0])/width;
                int pos = start + col*plane.getPixelStride();
                out[y*width+x] = 0xff000000 | ((src.get(pos)&255)<<16)
                        | ((src.get(pos+1)&255)<<8) | (src.get(pos+2)&255);
            }
        }
    }

    List<CardMatchResult> read(Image image, int region) {
        int[] bounds = ScreenRegionMapper.getRegion(region,image.getWidth(),image.getHeight());
        int w = bounds[2]-bounds[0], h = bounds[3]-bounds[1];
        if (pixels.length < w*h) pixels = new byte[w*h];
        Image.Plane plane = image.getPlanes()[0];
        ByteBuffer src = plane.getBuffer();
        int stride = plane.getPixelStride();
        int edges = 0;
        for (int y = 0; y < h; y++) {
            int offset = src.position() + (bounds[1]+y)*plane.getRowStride() + bounds[0]*stride;
            int last = 0;
            for (int x = 0; x < w; x++, offset += stride) {
                int green = src.get(offset+1)&255;
                if (x > 0 && Math.abs(last-green) >= 48) edges++;
                last = green;
                pixels[y*w+x] = CardTemplateMatcher.ink(src.get(offset)&255,green,src.get(offset+2)&255);
            }
        }
        edgeCount = edges;
        return matcher.recognize(pixels,w,h,ScreenRegionMapper.scale(image.getWidth(),image.getHeight()));
    }

    // Raw horizontal contrast transitions, before thumbnail scaling. Not a card count.
    private int edgeCount;
    int edgeCount() { return edgeCount; }

    List<CardMatchResult> readBitmap(Bitmap image, int region) {
        int[] bounds = ScreenRegionMapper.getRegion(region,image.getWidth(),image.getHeight());
        int w = bounds[2]-bounds[0], h = bounds[3]-bounds[1];
        if (pixels.length < w*h) pixels = new byte[w*h];
        int[] row = new int[w];
        edgeCount = 0;
        for (int y = 0; y < h; y++) {
            image.getPixels(row,0,w,bounds[0],bounds[1]+y,w,1);
            int last = 0;
            for (int x = 0; x < w; x++) {
                int c = row[x], green = (c>>8)&255;
                if (x > 0 && Math.abs(last-green) >= 48) edgeCount++;
                last = green;
                pixels[y*w+x] = CardTemplateMatcher.ink(c>>16&255,green,c&255);
            }
        }
        return matcher.recognize(pixels,w,h,ScreenRegionMapper.scale(image.getWidth(),image.getHeight()));
    }

    static String formatCards(List<CardMatchResult> matches) {
        if (matches == null || matches.isEmpty()) return "空";
        StringBuilder result = new StringBuilder();
        for (CardMatchResult match : matches) {
            if (result.length() > 0) result.append(" ");
            String code = match.cardCode;
            if ("BJ".equals(code)) result.append("大王");
            else if ("RJ".equals(code)) result.append("小王");
            else {
                String suit = code.substring(0, 1);
                String rank = code.substring(1);
                String symbol;
                switch (suit) {
                    case "C": symbol = "♣"; break;
                    case "D": symbol = "♦"; break;
                    case "H": symbol = "♥"; break;
                    case "S": symbol = "♠"; break;
                    default: symbol = suit; break;
                }
                result.append(symbol).append(rank);
            }
        }
        return result.toString();
    }

}
