package com.yangda.cardrecorder;

import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class CardText {
    static final int RED = 0xffff5555;
    private static final Pattern CARD = Pattern.compile("[♣♦♥♠](?:10|[2-9JQKA])|大王|小王");

    static CharSequence styled(String text, TrumpSuit trump) {
        SpannableString out = new SpannableString(text);
        Matcher cards = CARD.matcher(text);
        while (cards.find()) {
            if (trump.highlights(cards.group()))
                out.setSpan(new ForegroundColorSpan(RED),cards.start(),cards.end(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return out;
    }
}
