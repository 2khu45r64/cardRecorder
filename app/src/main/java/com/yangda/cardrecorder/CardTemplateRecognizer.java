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

/** Owned by the capture thread. Only the bid icon and four play areas are read from each frame. */
final class CardTemplateRecognizer {
    private final CardTemplateMatcher matcher = new CardTemplateMatcher();
    private int[] bidPixels = new int[0];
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

    private static TableImage source(Image frame, int left, int top) {
        Image.Plane plane = frame.getPlanes()[0];
        ByteBuffer src = plane.getBuffer();
        int stride=plane.getRowStride(), step=plane.getPixelStride();
        int base=src.position()+top*stride+left*step;
        return (x,y) -> {
            int p=base+y*stride+x*step;
            return ((src.get(p)&255)<<16) | ((src.get(p+1)&255)<<8) | (src.get(p+2)&255);
        };
    }

    static boolean settlement(Image frame) {
        return source(frame,0,0).settlement(frame.getWidth(),frame.getHeight());
    }

    List<CardMatchResult> read(Image image, int region) {
        int[] bounds = ScreenRegionMapper.getRegion(region,image.getWidth(),image.getHeight());
        int w = bounds[2]-bounds[0], h = bounds[3]-bounds[1];
        if (pixels.length < w*h) {
            pixels = new byte[w*h];
        }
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
                int red = src.get(offset)&255, blue = src.get(offset+2)&255;
                pixels[y*w+x] = CardTemplateMatcher.ink(red,green,blue);
            }
        }
        edgeCount = edges;
        return matchRegion(source(image,bounds[0],bounds[1]),region,image.getWidth(),image.getHeight(),bounds[0],w,h);
    }

    // Raw horizontal contrast transitions, before thumbnail scaling. Not a card count.
    private int edgeCount;
    int edgeCount() { return edgeCount; }

    List<CardMatchResult> readBitmap(Bitmap image, int region) {
        int[] bounds = ScreenRegionMapper.getRegion(region,image.getWidth(),image.getHeight());
        int w = bounds[2]-bounds[0], h = bounds[3]-bounds[1];
        if (pixels.length < w*h) {
            pixels = new byte[w*h];
        }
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
        return matchRegion(((TableImage)(x,y) -> image.getPixel(bounds[0]+x,bounds[1]+y)),region,image.getWidth(),image.getHeight(),bounds[0],w,h);
    }

    private List<CardMatchResult> matchRegion(TableImage source,int region,int width,int height,
                                              int left,int w,int h) {
        double scale=ScreenRegionMapper.scale(width,height);
        boolean clock=region==ScreenRegionMapper.TOP_PLAYER &&
                TopClock.mask(source,pixels,w,h,scale,width/2-left);
        List<CardMatchResult> cards=matcher.recognize(pixels,w,h,scale,clock);
        source.verifyJokers(cards);
        return cards;
    }

    private final int[] handSample = new int[654*130];
    private final byte[] handMask = new byte[654*130];

    List<CardMatchResult> hand(Image frame) {
        // Sample at half reference resolution. Hand glyphs are about 4/3
        // the height of played glyphs. Never submit these to the play history.
        sampleRegion(frame,ScreenRegionMapper.HAND,handSample,654,130);
        for (int i=0; i<handMask.length; i++) {
            int c=handSample[i];
            handMask[i]=CardTemplateMatcher.ink(c>>16&255,c>>8&255,c&255);
        }
        return matcher.recognize(handMask,654,130,.67);
    }

    TrumpSuit bid(Image frame) {
        return bid(frame,null,frame.getWidth(),frame.getHeight());
    }

    TrumpSuit bid(Bitmap image) {
        return bid(null,image,image.getWidth(),image.getHeight());
    }

    static boolean bidPanelOnly(Bitmap image) {
        return image.getWidth() > 3.0 * image.getHeight() && image.getHeight() <= 500;
    }

    private TrumpSuit bid(Image frame, Bitmap image, int width, int height) {
        double scale=ScreenRegionMapper.scale(width,height);
        // Full-screen and centered letterbox layouts, both measured from the bid panel.
        int x0=(int)Math.round(Math.min(width*0.2856,width/2.0-439*scale)-76*scale);
        int y0=(int)Math.round(Math.min(height*0.068,height/2.0-408*scale)-46*scale);
        int x1=(int)Math.round(Math.max(width*0.2856,width/2.0-439*scale)+76*scale);
        int y1=(int)Math.round(Math.max(height*0.068,height/2.0-408*scale)+46*scale);
        if (image!=null && bidPanelOnly(image)) {
            // A cropped scoreboard has no screen reference. Search the right half of the panel.
            scale=height/235.0;
            x0=width/2;
            y0=0;
            x1=width;
            y1=height*2/3;
        }
        x0=Math.max(0,x0);
        y0=Math.max(0,y0);
        int w=Math.min(width,x1)-x0, h=Math.min(height,y1)-y0;
        if (w<8 || h<8) return TrumpSuit.UNKNOWN;
        if (bidPixels.length<w*h) bidPixels=new int[w*h];
        if (pixels.length<w*h) pixels=new byte[w*h];
        if (image!=null) image.getPixels(bidPixels,0,w,x0,y0,w,h);
        else {
            Image.Plane plane=frame.getPlanes()[0];
            ByteBuffer src=plane.getBuffer();
            int step=plane.getPixelStride();
            for (int y=0; y<h; y++) {
                int offset=src.position()+(y0+y)*plane.getRowStride()+x0*step;
                for (int x=0; x<w; x++,offset+=step)
                    bidPixels[y*w+x]=((src.get(offset)&255)<<16)|((src.get(offset+1)&255)<<8)|(src.get(offset+2)&255);
            }
        }
        return matcher.bidIcon(bidPixels,w,h,scale,pixels);
    }

    static String formatCards(List<CardMatchResult> matches) {
        if (matches == null || matches.isEmpty()) return "空";
        StringBuilder result = new StringBuilder();
        for (CardMatchResult match : matches) {
            if (result.length() > 0) result.append(" ");
            result.append(CardMatchResult.label(match.cardCode));
        }
        return result.toString();
    }
}
