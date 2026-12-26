package com.yangda.cardrecorder;

import android.content.Context;
import android.text.Layout;
import android.text.TextPaint;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.widget.TextView;

/** Fit the actual styled row, including device-specific suit glyphs and tens. */
public final class RecordView extends TextView {
    public RecordView(Context context, AttributeSet attrs) {
        super(context,attrs);
        setHorizontallyScrolling(true);
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w,h,oldw,oldh);
        fit();
    }

    @Override protected void onTextChanged(CharSequence text, int start, int before, int count) {
        super.onTextChanged(text,start,before,count);
        if (getWidth()>0) fit();
    }

    private void fit() {
        int width = getWidth()-getCompoundPaddingLeft()-getCompoundPaddingRight()-2;
        if (width<=0 || length()==0) return;
        float density = getResources().getDisplayMetrics().density;
        TextPaint probe = new TextPaint(getPaint());
        probe.setTextScaleX(1f);
        probe.setTextSize(11*density);
        float need = Math.max(1,Layout.getDesiredWidth(getText(),probe));
        float size = Math.max(8*density, (float)Math.floor(11*density*Math.min(1f,width/need)));
        probe.setTextSize(size);
        float scale = Math.min(1f,width/Math.max(1f,Layout.getDesiredWidth(getText(),probe)));
        setTextSize(TypedValue.COMPLEX_UNIT_PX,size);
        setTextScaleX(scale);
        scrollTo(0,0);
    }
}
