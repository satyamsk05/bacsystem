package com.smsforwarder.app.ui;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.ImageView;

/**
 * Square icon button used for the backspace key, so its oval background stays circular.
 */
public class CalcIconButton extends ImageView {

    public CalcIconButton(Context context) {
        super(context);
    }

    public CalcIconButton(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public CalcIconButton(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        int width = getMeasuredWidth();
        if (width > 0) {
            setMeasuredDimension(width, width);
        }
    }
}
