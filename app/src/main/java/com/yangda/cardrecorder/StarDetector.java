package com.yangda.cardrecorder;

/** Compares the lower-left badge of a matched card with the two packaged star masks. */
final class StarDetector {
    static final byte NONE = 0, YELLOW = 1, BLUE = 2;
    private static final int N = 16;
    private final boolean[][] templates = new boolean[3][];
    private final boolean[] sample = new boolean[N*N];

    static byte color(int r, int g, int b) {
        if (r > 170 && g > 110 && r-b > 54 && g-b > 22 && r-g < 100) return YELLOW;
        if (b > 140 && g > 110 && b-r > 42 && g-r > 18) return BLUE;
        return NONE;
    }

    void add(byte kind, int[] argb, int w, int h) {
        byte[] pixels = new byte[w*h];
        for (int i=0; i<pixels.length; i++) {
            int c = argb[i];
            pixels[i] = color(c>>16&255,c>>8&255,c&255);
        }
        boolean[] mask = new boolean[N*N];
        if (!normalize(pixels,w,0,0,w,h,kind,mask,0))
            throw new IllegalArgumentException("Empty star template");
        templates[kind] = mask;
    }

    boolean ready() { return templates[YELLOW] != null && templates[BLUE] != null; }

    byte find(byte[] pixels, int w, int h, CardMatchResult card, double scale) {
        // Offsets measured from the rank, not the screen or the large central suit.
        int left = Math.max(0,card.x-(int)Math.round(10*scale));
        int right = Math.min(w,card.x+(int)Math.round(33*scale));
        int top = Math.max(0,card.y+(int)Math.round(119*scale));
        int bottom = Math.min(h,card.y+(int)Math.round(166*scale));
        for (byte kind=YELLOW; kind<=BLUE; kind++) {
            if (!normalize(pixels,w,left,top,right,bottom,kind,sample,scale)) continue;
            int total = 0, common = 0;
            for (int i=0; i<sample.length; i++) {
                if (sample[i]) total++;
                if (templates[kind][i]) total++;
                if (sample[i] && templates[kind][i]) common++;
            }
            if (2*common >= .74*total) return kind;
        }
        return NONE;
    }

    private static boolean normalize(byte[] pixels, int stride, int left, int top, int right,
                                     int bottom, byte kind, boolean[] mask, double scale) {
        int x0=right, y0=bottom, x1=-1, y1=-1, count=0;
        for (int y=top; y<bottom; y++) {
            for (int x=left; x<right; x++) {
                if (pixels[y*stride+x] != kind) continue;
                x0=Math.min(x0,x); x1=Math.max(x1,x);
                y0=Math.min(y0,y); y1=Math.max(y1,y);
                count++;
            }
        }
        if (count == 0) return false;
        int w=x1-x0+1, h=y1-y0+1;
        if (scale > 0 && (w < 12*scale || h < 12*scale || w > 30*scale || h > 30*scale
                || w < .68*h || w > 1.45*h || count < .31*w*h || count > .86*w*h)) return false;
        for (int y=0; y<N; y++) {
            int row = (y0+(2*y+1)*h/(2*N))*stride;
            for (int x=0; x<N; x++)
                mask[y*N+x] = pixels[row+x0+(2*x+1)*w/(2*N)] == kind;
        }
        return true;
    }
}
