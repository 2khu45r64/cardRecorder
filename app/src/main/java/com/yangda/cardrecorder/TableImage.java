package com.yangda.cardrecorder;

import java.util.List;

/** Read only selected pixels, shared by live frames and screenshot self-checks. */
interface TableImage {
    int rgb(int x, int y);

    // The score sheet has a cyan header, a wide cream table and a dark
    // teal strip just above the controls. Avoid the overlay and player IDs.
    default boolean settlement(int w, int h) {
        if (w <= h || w > 3*h) return false;
        if (scoreSheet(0,0,w,h)) return true;
        float scale = Math.min(w/1274f,h/581f);
        int cw = Math.round(1274*scale), ch = Math.round(581*scale);
        return scoreSheet((w-cw)/2,(h-ch)/2,cw,ch);
    }

    default boolean scoreSheet(int left, int top, int w, int h) {
        for (int band=0; band<7; band++) {
            int y = top + h*(band==0 ? 12 : band==1 ? 80 : 25+(band-2)*11)/100;
            int matches = 0;
            for (int x=32; x<92; x+=2) {
                int c = rgb(left+w*x/100,y);
                int r=c>>16&255, g=c>>8&255, b=c&255;
                boolean hit;
                if (band==0) hit = g>140 && b>130 && g-r>30 && Math.abs(b-g)<40;
                else if (band==1) hit = r<105 && g>92 && g-r>45 && b-r>32 && Math.abs(b-g)<50;
                else hit = r>207 && g>185 && b>150 && r>=g-6 && g>=b-6 && r-b>6;
                if (hit) matches++;
            }
            if (matches < (band==0 ? 15 : 20)) return false;
        }
        return true;
    }

    // Check original stroke colors in five sections of the vertical JOKER.
    // A dark red letter can pass the black threshold in the binary shape mask.
    // Ignore pale paper and ambiguous colors rather than guessing from one pixel.
    default void verifyJokers(List<CardMatchResult> cards) {
        for (int i=cards.size()-1; i>=0; i--) {
            CardMatchResult word=cards.get(i);
            if (!word.cardCode.equals("RJ") && !word.cardCode.equals("BJ")) continue;
            int reds=0, blacks=0;
            for (int part=0; part<5; part++) {
                int red=0, black=0;
                for (int y=word.y+part*word.height/5; y<word.y+(part+1)*word.height/5; y++) {
                    for (int x=word.x; x<word.x+word.width; x++) {
                        int c=rgb(x,y), r=c>>16&255, g=c>>8&255, b=c&255;
                        if (g<135 && r-Math.max(g,b)>=24) red++;
                        else if (Math.max(r,Math.max(g,b))<125 && Math.abs(r-g)<20
                                && Math.abs(r-b)<20) black++;
                    }
                }
                if (red>=3 && red>2*black) reds++;
                if (black>=3 && black>2*red) blacks++;
            }
            if (reds<3 && blacks<3) {
                cards.remove(i);
                continue;
            }
            String code=reds>=3 ? "RJ" : "BJ";
            if (!word.cardCode.equals(code))
                cards.set(i,new CardMatchResult(code,word.confidence,word.x,word.y,word.width,word.height));
        }
    }
}
