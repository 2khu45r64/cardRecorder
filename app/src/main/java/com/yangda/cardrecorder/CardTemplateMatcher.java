package com.yangda.cardrecorder;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Single-worker matcher. Pixels are 0 for background, 1 for black, 2 for red. */
final class CardTemplateMatcher {
    private static final int N = 20;
    private final List<Sample> samples = new ArrayList<>();
    private int[] queue = new int[0];

    static byte ink(int r, int g, int b) {
        if (g < 120 && r > g + 50 && r > b + 45) return 2;
        return (byte)(Math.max(r, Math.max(g, b)) < 107 ? 1 : 0);
    }

    private static final class Box {
        int x, y, right, bottom, color;
        Box(int x, int y, int color) {
            this.x = right = x;
            this.y = bottom = y;
            this.color = color;
        }
        int w() { return right - x + 1; }
        int h() { return bottom - y + 1; }
        void include(int a, int b) {
            x = Math.min(x, a);
            y = Math.min(y, b);
            right = Math.max(right, a);
            bottom = Math.max(bottom, b);
        }
    }

    private List<Box> components(byte[] pixels, int w, int h, int min) {
        int size = w * h;
        if (queue.length < size) queue = new int[size];
        List<Box> boxes = new ArrayList<>();
        for (int i = 0; i < size; i++) {
            if (pixels[i] <= 0) continue;
            Box box = new Box(i % w, i / w, pixels[i]);
            int end = 1;
            queue[0] = i;
            pixels[i] *= -1;
            for (int j = 0; j < end; j++) {
                int x = queue[j] % w, y = queue[j] / w;
                box.include(x, y);
                for (int a = Math.max(0, y-1); a <= Math.min(h-1, y+1); a++) {
                    for (int b = Math.max(0, x-1); b <= Math.min(w-1, x+1); b++) {
                        int k = a*w+b;
                        if (pixels[k] == box.color) {
                            pixels[k] *= -1;
                            queue[end++] = k;
                        }
                    }
                }
            }
            if (box.h() >= min && (box.w() >= 2 || box.h() >= 8) && end >= 6) boxes.add(box);
        }
        return boxes;
    }

    // Integrate ink over each normalized cell. A single center pixel can
    // erase a thin stroke or the valleys of a club after device scaling.
    private static float[] shape(byte[] pixels, int stride, Box box) {
        int w = box.w(), h = box.h();
        float[] data = new float[N*N];
        for (int y = 0; y < N; y++) {
            int y0 = y*h, y1 = y0+h;
            for (int x = 0; x < N; x++) {
                int x0 = x*w, x1 = x0+w, ink = 0;
                for (int v = y0/N; v*N < y1; v++) {
                    int dy = Math.min(y1,(v+1)*N) - Math.max(y0,v*N);
                    int row = (box.y+v)*stride + box.x;
                    for (int u = x0/N; u*N < x1; u++) {
                        if (pixels[row+u] == -box.color)
                            ink += dy*(Math.min(x1,(u+1)*N) - Math.max(x0,u*N));
                    }
                }
                data[y*N+x] = (float)ink/(w*h);
            }
        }
        return data;
    }

    private static final class Sample {
        String code;
        int color;
        float[] rank, suit;
        float[] word;
    }

    // Each letter gets 10 rows. Average coverage instead of sampling only
    // four pixels per letter, which lost thin strokes on smaller displays.
    private static float[] verticalWord(byte[] pixels, int stride, Box box) {
        final int cols = 10, rows = 50;
        float[] grid = new float[cols*rows];
        for (int y=0; y<rows; y++) {
            int y0 = box.y+y*box.h()/rows;
            int y1 = Math.max(y0+1,box.y+(y+1)*box.h()/rows);
            for (int x=0; x<cols; x++) {
                int x0 = box.x+x*box.w()/cols;
                int x1 = Math.max(x0+1,box.x+(x+1)*box.w()/cols);
                int ink = 0;
                for (int v=y0; v<y1; v++)
                    for (int u=x0; u<x1; u++)
                        if (pixels[v*stride+u] == -box.color) ink++;
                grid[y*cols+x] = (float)ink / ((x1-x0)*(y1-y0));
            }
        }
        return grid;
    }

    private static double similarity(float[] a, float[] b) {
        double dot=0, aa=0, bb=0;
        for (int i=0; i<a.length; i++) {
            dot+=a[i]*b[i];
            aa+=a[i]*a[i];
            bb+=b[i]*b[i];
        }
        return dot/Math.sqrt(Math.max(1,aa*bb));
    }

    // Combine the two digits of 10 before comparing the rank.
    private static void mergeTen(List<Box> boxes) {
        for (Box one : boxes) {
            if (one.w()*4 > one.h()) continue;
            for (Box zero : boxes) {
                int gap = zero.x - one.right;
                // Tiny captures can reduce the 1 to one column and shorten its ends.
                int tolerance = Math.max(2, (int)Math.ceil(zero.h()*.15));
                if (one.color == zero.color && gap > 0 && gap <= one.h()*.28
                        && Math.abs(one.y-zero.y) <= tolerance
                        && Math.abs(one.bottom-zero.bottom) <= tolerance
                        && zero.w() > zero.h()*.43 && zero.w() < zero.h()*.82) {
                    zero.include(one.x, one.y);
                    zero.include(one.right, one.bottom);
                    break;
                }
            }
        }
    }

    void add(String code, byte[] pixels, int w, int h) {
        List<Box> boxes = components(pixels, w, h, 5);
        mergeTen(boxes);
        Sample s = new Sample();
        s.code = code;
        s.color = "HDR".indexOf(code.charAt(0)) >= 0 ? 2 : 1;
        Box first = null;
        for (Box box : boxes) {
            if (box.color != s.color || box.x > w*.42 || box.w() < 4 || box.w()*4 <= box.h() && code.endsWith("10")) continue;
            if (first == null) first = box;
            else if (code.equals("BJ") || code.equals("RJ")) {
                first.include(box.x, box.y);
                first.include(box.right, box.bottom);
            } else if (box.y > first.bottom) {
                s.suit = shape(pixels, w, box);
                break;
            }
        }
        if (first == null || (s.suit == null && !code.equals("BJ") && !code.equals("RJ")))
            throw new IllegalArgumentException("Bad template " + code);
        s.rank = shape(pixels, w, first);
        if (s.suit == null) s.word = verticalWord(pixels,w,first);
        samples.add(s);
    }

    // Reuse the deck's suit silhouettes, independent of rank and badge art.
    TrumpSuit bidIcon(int[] rgb, int w, int h, double scale, byte[] mask) {
        for (int i=0; i<w*h; i++) {
            int c=rgb[i], r=c>>16&255, g=c>>8&255, b=c&255;
            mask[i] = (byte)(r-g>50 && r-b>50 && g<185 ? 2 :
                    Math.max(r,Math.max(g,b))<126 ? 1 : 0);
        }
        TrumpSuit found = TrumpSuit.UNKNOWN;
        for (Box box : components(mask,w,h,Math.max(5,(int)(17*scale)))) {
            if (box.w()<17*scale || box.w()>46*scale || box.h()>44*scale
                    || box.w()<box.h()*.68 || box.w()>box.h()*1.48) continue;
            // Require light card stock above and below the icon to reject text and controls.
            int pad=Math.max(2,(int)Math.round(5*scale)), light=0;
            if (box.y<pad || box.bottom+pad>=h) continue;
            for (int x=box.x; x<=box.right; x++) {
                if (white(rgb[(box.y-pad)*w+x])) light++;
                if (white(rgb[(box.bottom+pad)*w+x])) light++;
            }
            if (light<1.45*box.w()) continue;
            float[] icon=shape(mask,w,box);
            double best=0, other=0;
            TrumpSuit suit=TrumpSuit.UNKNOWN;
            for (Sample sample : samples) {
                if (sample.suit==null || sample.color!=box.color) continue;
                double score=similarity(icon,sample.suit);
                TrumpSuit candidate=TrumpSuit.fromCode(sample.code.charAt(0));
                if (score>best) {
                    if (candidate!=suit) other=best;
                    best=score;
                    suit=candidate;
                } else if (candidate!=suit) other=Math.max(other,score);
            }
            if (best<.79 || best-other<.025) continue;
            if (found!=TrumpSuit.UNKNOWN && found!=suit) return TrumpSuit.UNKNOWN;
            found=suit;
        }
        return found;
    }

    private static boolean white(int rgb) {
        return (rgb>>16&255)>155 && (rgb>>8&255)>155 && (rgb&255)>155;
    }

    List<CardMatchResult> recognize(byte[] pixels, int w, int h, double scale) {
        return recognize(pixels,w,h,scale,false);
    }

    List<CardMatchResult> recognize(byte[] pixels, int w, int h, double scale, boolean clock) {
        List<Box> boxes = components(pixels, w, h, Math.max(4, (int)(9*scale)));
        mergeTen(boxes);
        List<CardMatchResult> result = new ArrayList<>();
        for (Box rank : boxes) {
            if (rank.h() < 23*scale || rank.h() > 62*scale
                    || rank.w() < rank.h()*.36 || rank.w() > rank.h()*1.15) continue;
            for (Box suit : boxes) {
                int gap = suit.y-rank.bottom;
                if (suit.color != rank.color || gap < 1 || gap > rank.h()*.37
                        || Math.abs(suit.x+suit.right-rank.x-rank.right) > rank.h()*.48
                        || suit.h() < rank.h()*.4 || suit.h() > rank.h()*1.05
                        || suit.w() < suit.h()*.68 || suit.w() > suit.h()*1.55) continue;
                float[] a = shape(pixels,w,rank), b = shape(pixels,w,suit);
                double bestRank = 0, bestSuit = 0, runnerUp = 0, otherSuit = 0;
                String face = "", symbol = "";
                for (Sample s : samples) {
                    if (s.color != rank.color || s.suit == null) continue;
                    double r = similarity(a,s.rank), u = similarity(b,s.suit);
                    String value = s.code.substring(1);
                    if (r > bestRank) {
                        if (!face.equals(value)) runnerUp = bestRank;
                        face = value;
                        bestRank = r;
                    } else if (!face.equals(value)) runnerUp = Math.max(runnerUp,r);
                    if (u > bestSuit) {
                        if (!s.code.startsWith(symbol)) otherSuit = bestSuit;
                        symbol = s.code.substring(0,1);
                        bestSuit = u;
                    } else if (!s.code.startsWith(symbol)) otherSuit = Math.max(otherSuit,u);
                }
                if (bestRank >= .78 && bestRank-runnerUp >= .025
                        && bestSuit >= .82 && bestSuit-otherSuit >= .014) {
                    String code = symbol + face;
                    double best = Math.min(bestRank,bestSuit);
                    result.add(new CardMatchResult(code,best,rank.x,rank.y,rank.w(),suit.bottom-rank.y+1));
                    break;
                }
            }
        }
        // Match the word against both typefaces. Only ink color determines
        // which joker it is. Some phones merge neighboring vertical strokes.
        for (Box top : boxes) {
            if (top.w() < 5*scale || top.w() > 23*scale || top.h() < top.w()) continue;
            Box word = new Box(top.x,top.y,top.color);
            word.include(top.right,top.bottom);
            int pieces=1;
            for (Box next : boxes) {
                if (next.color != word.color || next.y <= word.bottom
                        || next.y-word.bottom > top.w()*.65 || Math.abs(next.x-top.x)>top.w()*.36
                        || Math.abs(next.w()-top.w())>top.w()*.45) continue;
                pieces++;
                word.include(next.x,next.y);
                word.include(next.right,next.bottom);
                if (word.h()>210*scale || word.h()>12*word.w()) break;
            }
            if (pieces<2 || pieces>6 || word.h()<98*scale || word.h()>210*scale
                    || word.h()<6.0*word.w() || word.h()>12*word.w()) continue;
            float[] grid=verticalWord(pixels,w,word);
            double score=0;
            for (Sample s : samples) {
                if (s.word != null) score=Math.max(score,similarity(grid,s.word));
            }
            if (score < (word.h()<72 ? .71 : .74)) continue;
            String code = word.color == 2 ? "RJ" : "BJ";
            result.add(new CardMatchResult(code,score,word.x,word.y,word.w(),word.h()));
        }
        if (clock) recoverCoveredRanks(pixels,w,scale,boxes,result);
        result.sort(Comparator.comparingInt(m -> m.x));
        return result;
    }

    // The bounding box of an interrupted rank is unreliable. Anchor a
    // reference-size grid to the intact suit, skipping cells behind the timer.
    private void recoverCoveredRanks(byte[] pixels, int w, double scale, List<Box> boxes,
                                     List<CardMatchResult> result) {
        for (Box suit : boxes) {
            if (suit.h()<19*scale || suit.h()>31*scale || suit.w()<20*scale || suit.w()>34*scale)
                continue;
            int cx=(suit.x+suit.right)/2, y0=suit.y-(int)Math.round(46*scale);
            int pad=(int)Math.ceil(18*scale);
            if (y0<0 || cx<pad || cx+pad>=w) continue;
            boolean covered=false;
            for (int y=y0; y<suit.y && !covered; y++)
                for (int x=cx-pad; x<=cx+pad; x++)
                    if (pixels[y*w+x]==TopClock.HIDDEN) { covered=true; break; }
            if (!covered) continue;
            float[] icon=shape(pixels,w,suit);
            double first=0, second=0;
            char symbol=' ';
            for (Sample s : samples) {
                if (s.suit==null || s.color!=suit.color) continue;
                double score=similarity(icon,s.suit);
                char candidate=s.code.charAt(0);
                if (score>first) {
                    if (candidate!=symbol) second=first;
                    first=score;
                    symbol=candidate;
                } else if (candidate!=symbol) second=Math.max(second,score);
            }
            if (first<.86 || first-second<.018) continue;
            double best=0, runner=0;
            String rank="";
            for (Sample s : samples) {
                if (s.suit==null || s.color!=suit.color) continue;
                String value=s.code.substring(1);
                double score=0;
                int offset=Math.max(1,(int)Math.round(scale));
                for (int dx=-offset; dx<=offset; dx+=offset) {
                    for (int dy=-offset; dy<=offset; dy+=offset) {
                        if (y0+dy>=0 && cx+dx>=pad && cx+dx+pad<w)
                            score=Math.max(score,partialScore(pixels,w,cx+dx,y0+dy,suit.color,scale,
                                    s.rank,value.equals("10")));
                    }
                }
                if (score>best) {
                    if (!rank.equals(value)) runner=best;
                    best=score;
                    rank=value;
                } else if (!rank.equals(value)) runner=Math.max(runner,score);
            }
            if (best<.84 || best-runner<.035) continue;
            result.removeIf(card -> Math.abs(card.x+card.width/2-cx)<pad && Math.abs(card.y-y0)<pad);
            result.add(new CardMatchResult(symbol+rank,Math.min(first,best),cx-pad,y0,2*pad,suit.bottom-y0+1));
        }
    }

    private static double partialScore(byte[] pixels,int stride,int cx,int top,int color,
                                       double scale,float[] rank,boolean ten) {
        int width=ten ? 32 : 27;
        double dot=0, ink=0, ref=0;
        int visible=0;
        for (int y=0; y<N; y++) {
            int row=(top+(int)((y+.5)*42*scale/N))*stride;
            for (int x=0; x<N; x++) {
                int col=cx+(int)Math.round(((x+.5)/N-.5)*width*scale);
                byte pixel=pixels[row+col];
                if (pixel==TopClock.HIDDEN) continue;
                visible++;
                double expected=rank[y*N+x];
                ref+=expected*expected;
                if (pixel==-color) {
                    dot+=expected;
                    ink++;
                }
            }
        }
        return visible<N*N*.50 ? 0 : dot/Math.sqrt(Math.max(1,ink*ref));
    }
}
