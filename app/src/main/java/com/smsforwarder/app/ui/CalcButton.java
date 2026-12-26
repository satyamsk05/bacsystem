package com.smsforwarder.app.ui;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.TextView;

/**
 * A circular-looking text button that always measures as a square, so the oval
 * background stays a perfect circle on every screen width. Extends plain TextView
 * so the gradient/ripple background is never tinted by a support-library helper.
 */
public class CalcButton extends TextView {

    public CalcButton(Context context) {
        super(context);
    }

    public CalcButton(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public CalcButton(Context context, AttributeSet attrs, int defStyleAttr) {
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
