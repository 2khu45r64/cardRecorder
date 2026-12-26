package com.yangda.cardrecorder;

/** Mark only the timer face and bells. Preserve the suit below the rank. */
final class TopClock {
    static final byte HIDDEN = -3;

    static boolean mask(TableImage src, byte[] pixels, int w, int h, double scale, int center) {
        int reach = (int)Math.ceil(43*scale);
        int step = Math.max(1,(int)(2*scale));
        int left=w, right=-1, top=h, bottom=-1, count=0;
        for (int y=0; y<h; y+=step) {
            int rowCount=0, rowLeft=w, rowRight=-1;
            for (int x=Math.max(0,center-reach); x<Math.min(w,center+reach); x+=step) {
                int rgb=src.rgb(x,y), r=rgb>>16&255, g=rgb>>8&255, b=rgb&255;
                if (r<=200 || g<=85 || g>=218 || r-g<=32 || g-b<=60 || b>=100) continue;
                rowLeft=Math.min(rowLeft,x);
                rowRight=x;
                rowCount++;
            }
            // Ignore isolated orange dealer badges and stars outside the dial.
            if (rowCount*step < 22*scale) continue;
            left=Math.min(left,rowLeft);
            right=Math.max(right,rowRight);
            top=Math.min(top,y);
            bottom=y;
            count+=rowCount;
        }
        int width=right-left+1, height=bottom-top+1;
        if (width<52*scale || width>82*scale || height<48*scale || height>82*scale
                || count*step*step < .42*width*height || Math.abs(left+right-2*center)>18*scale)
            return false;
        double cx=center, cy=(top+bottom)*.5-1.5*scale;
        for (int y=Math.max(0,top-reach); y<Math.min(h,bottom+reach); y++) {
            for (int x=Math.max(0,left-reach); x<Math.min(w,right+reach); x++) {
                double dx=Math.abs(x-cx)/scale, dy=(y-cy)/scale;
                if (dx*dx+dy*dy<=39*39 || (dx-28)*(dx-28)+(dy+29)*(dy+29)<=14*14)
                    pixels[y*w+x]=HIDDEN;
            }
        }
        return true;
    }
}
