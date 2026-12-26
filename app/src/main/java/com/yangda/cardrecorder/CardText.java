package com.yangda.cardrecorder;

import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class CardText {
    static final int RED = 0xffff5555;
    private static final Pattern CARD = Pattern.compile("[♣♦♥♠](?:10|[2-9JQKA])|大王|小王");

    // Force text presentation so emoji fonts do not override our foreground color.
    static String plainSuits(String text) {
        StringBuilder out = new StringBuilder();
        for (int i=0; i<text.length(); i++) {
            char c=text.charAt(i);
            out.append(c);
            if ("♣♦♥♠".indexOf(c)>=0) out.append('\uFE0E');
        }
        return out.toString();
    }

    static CharSequence styled(String text, TrumpSuit trump) {
        SpannableStringBuilder out = new SpannableStringBuilder();
        int last=0;
        Matcher cards = CARD.matcher(text);
        while (cards.find()) {
            out.append(plainSuits(text.substring(last,cards.start())));
            int start = out.length();
            out.append(plainSuits(cards.group()));
            if (trump.highlights(cards.group()))
                out.setSpan(new ForegroundColorSpan(RED),start,out.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            last=cards.end();
        }
        return out.append(plainSuits(text.substring(last)));
    }
}
