package com.yangda.cardrecorder;

import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;

/** Keep the full rank and suit together when highlighting a starred card. */
final class CardText {
    static final int RED = 0xffff5555;

    static CharSequence styled(String text, boolean compact) {
        SpannableStringBuilder out = new SpannableStringBuilder();
        for (int i=0; i<text.length();) {
            char c = text.charAt(i++);
            if (c != '★') {
                out.append(c);
                continue;
            }
            int start = out.length();
            if (!compact) out.append(c);
            while (i<text.length() && !Character.isWhitespace(text.charAt(i)))
                out.append(text.charAt(i++));
            if (out.length() > start) out.setSpan(new ForegroundColorSpan(RED), start,
                    out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return out;
    }
}
