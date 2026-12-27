package com.ncbldl.vloc;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.text.TextPaint;
import android.view.MotionEvent;
import android.view.View;
import android.animation.TimeInterpolator;

/**
 * 液态玻璃按钮：
 * - primary：绿色渐变胶囊 + 白字，带投影
 * - secondary：半透明白玻璃胶囊 + 深色字
 * 按下时用弹簧动画缩放到 0.965，松手回弹。
 */
class GlassButton extends View {
    private final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final TimeInterpolator spring = new SpringInterpolator();

    private String text = "";
    private boolean primary;
    private float textSizeSp = 15f;
    private float heightDp = 52f;
    private float radiusDp = 26f;

    GlassButton(Context context) {
        super(context);
        setClickable(true);
        setFocusable(true);
        setWillNotDraw(false);
        textPaint.setTextAlign(Paint.Align.CENTER);
        strokePaint.setStyle(Paint.Style.STROKE);
    }

    void setText(String t) {
        text = t == null ? "" : t;
        invalidate();
    }

    void setPrimary(boolean p) {
        primary = p;
        setElevation(dp(p ? 8 : 2));
        textPaint.setTypeface(Typeface.create(Typeface.DEFAULT, p ? Typeface.BOLD : Typeface.NORMAL));
        invalidate();
    }

    void setTextSizeSp(float sp) {
        textSizeSp = sp;
        invalidate();
    }

    void setButtonHeightDp(float dp) {
        heightDp = dp;
        requestLayout();
    }

    void setRadiusDp(float dp) {
        radiusDp = dp;
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = resolveSize((int) dp(120), widthMeasureSpec);
        int h = resolveSize((int) dp(heightDp), heightMeasureSpec);
        setMeasuredDimension(w, h);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth();
        float h = getHeight();
        float r = Math.min(dp(radiusDp), h / 2f);
        rect.set(0, 0, w, h);

        if (primary) {
            bgPaint.setShader(new LinearGradient(0, 0, w, h,
                    new int[]{0xFF4ADE80, 0xFF22C55E, 0xFF16A34A},
                    new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawRoundRect(rect, r, r, bgPaint);
            // 顶部高光
            sheenPaint.setShader(new LinearGradient(0, 0, 0, h * 0.55f, 0x55FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
            canvas.drawRoundRect(new RectF(0, 0, w, h * 0.55f), r, r, sheenPaint);
            // 内描边
            strokePaint.setStrokeWidth(dp(1.2f));
            strokePaint.setColor(0x66FFFFFF);
            rect.inset(dp(0.8f), dp(0.8f));
            canvas.drawRoundRect(rect, r - dp(0.8f), r - dp(0.8f), strokePaint);
            rect.inset(-dp(0.8f), -dp(0.8f));
            textPaint.setColor(0xFFFFFFFF);
        } else {
            bgPaint.setShader(null);
            bgPaint.setColor(0x8CFFFFFF);
            canvas.drawRoundRect(rect, r, r, bgPaint);
            sheenPaint.setShader(new LinearGradient(0, 0, 0, h * 0.5f, 0x55FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
            canvas.drawRoundRect(new RectF(0, 0, w, h * 0.5f), r, r, sheenPaint);
            strokePaint.setStrokeWidth(dp(1.2f));
            strokePaint.setColor(0xCCFFFFFF);
            rect.inset(dp(0.8f), dp(0.8f));
            canvas.drawRoundRect(rect, r - dp(0.8f), r - dp(0.8f), strokePaint);
            rect.inset(-dp(0.8f), -dp(0.8f));
            textPaint.setColor(0xFF0F172A);
        }

        textPaint.setTextSize(sp(textSizeSp));
        Paint.FontMetrics fm = textPaint.getFontMetrics();
        float baseline = h / 2f - (fm.ascent + fm.descent) / 2f;
        canvas.drawText(text, w / 2f, baseline, textPaint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                setPressed(true);
                animateScale(0.965f);
                return true;
            case MotionEvent.ACTION_UP:
                setPressed(false);
                animateScale(1f);
                performClick();
                return true;
            case MotionEvent.ACTION_CANCEL:
                setPressed(false);
                animateScale(1f);
                return true;
            default:
                return super.onTouchEvent(event);
        }
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    /** 弹簧缩放 */
    private void animateScale(float target) {
        animate().scaleX(target).scaleY(target).setDuration(320).setInterpolator(spring).start();
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        setAlpha(enabled ? 1f : 0.45f);
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    private float sp(float v) {
        return v * getResources().getDisplayMetrics().scaledDensity;
    }
}
