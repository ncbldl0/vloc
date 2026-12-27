package com.ncbldl.vloc;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.TypedValue;
import android.view.View;
import android.widget.EditText;

/**
 * 液态玻璃输入框：半透明圆角底 + 白描边，聚焦时描边变成绿色。
 */
class GlassEditText extends EditText {
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    GlassEditText(Context context) {
        super(context);
        setBackground(null);
        setPadding((int) dp(14), (int) dp(12), (int) dp(14), (int) dp(12));
        setTextColor(0xFF0F172A);
        setHintTextColor(0x9964748B);
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        setSingleLine(true);
        setSelectAllOnFocus(false);
        setOnFocusChangeListener(new OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                invalidate();
            }
        });
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth();
        float h = getHeight();
        float r = dp(16);
        rect.set(0, 0, w, h);

        fillPaint.setColor(isFocused() ? 0xA6FFFFFF : 0x80FFFFFF);
        canvas.drawRoundRect(rect, r, r, fillPaint);

        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeWidth(isFocused() ? dp(1.8f) : dp(1f));
        strokePaint.setColor(isFocused() ? 0xCC34C759 : 0xCCFFFFFF);
        rect.inset(dp(0.8f), dp(0.8f));
        canvas.drawRoundRect(rect, r - dp(0.8f), r - dp(0.8f), strokePaint);
        rect.inset(-dp(0.8f), -dp(0.8f));

        super.onDraw(canvas);
    }

    float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }
}
