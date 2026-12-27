package com.ncbldl.vloc;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/**
 * iOS 风格开关：胶囊轨道 + 白色圆钮，切换走弹簧动画（阻尼默认 1）。
 */
class IosSwitch extends View {
    interface OnCheckedChangeListener {
        void onCheckedChanged(IosSwitch view, boolean checked);
    }

    private static final int COLOR_OFF = 0xFFDDE2EA;
    private static final int COLOR_ON = 0xFF34C759;

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final ArgbEvaluator evaluator = new ArgbEvaluator();
    private final RectF track = new RectF();

    private boolean checked;
    private float progress;
    private ValueAnimator animator;
    private OnCheckedChangeListener listener;

    IosSwitch(Context context) {
        super(context);
        setClickable(true);
        setFocusable(true);
        thumbPaint.setColor(0xFFFFFFFF);
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(dp(1f));
        borderPaint.setColor(0x80FFFFFF);
    }

    void setOnCheckedChangeListener(OnCheckedChangeListener l) {
        listener = l;
    }

    boolean isChecked() {
        return checked;
    }

    /** 静默设置状态（不通知监听器），加载配置时用 */
    void setChecked(boolean value) {
        setChecked(value, false);
    }

    void setChecked(boolean value, boolean animate) {
        if (checked == value && Math.abs(progress - (value ? 1f : 0f)) < 0.0001f) return;
        checked = value;
        if (animator != null) animator.cancel();
        if (!animate) {
            progress = value ? 1f : 0f;
            invalidate();
            return;
        }
        animator = ValueAnimator.ofFloat(progress, value ? 1f : 0f);
        animator.setDuration(380);
        animator.setInterpolator(new SpringInterpolator());
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                progress = (Float) animation.getAnimatedValue();
                invalidate();
            }
        });
        animator.start();
    }

    /** 点击切换并通知监听器 */
    void toggle() {
        setChecked(!checked, true);
        if (listener != null) listener.onCheckedChanged(this, checked);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension((int) dp(52), (int) dp(32));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth();
        float h = getHeight();
        float r = h / 2f;
        track.set(0, 0, w, h);
        int color = (Integer) evaluator.evaluate(progress, COLOR_OFF, COLOR_ON);
        trackPaint.setColor(color);
        canvas.drawRoundRect(track, r, r, trackPaint);
        canvas.drawRoundRect(track, r, r, borderPaint);

        float thumbR = r - dp(2.5f);
        float cx = dp(2.5f) + thumbR + (w - 2 * (dp(2.5f) + thumbR)) * progress;
        // 圆钮柔和投影（径向渐变，避免 setShadowLayer 的软件层）
        float sr = thumbR + dp(3.5f);
        shadowPaint.setShader(new android.graphics.RadialGradient(cx, h / 2f + dp(1.2f), sr,
                new int[]{0x33000000, 0x1A000000, 0x00000000}, new float[]{0f, 0.72f, 1f},
                android.graphics.Shader.TileMode.CLAMP));
        canvas.drawCircle(cx, h / 2f + dp(1.2f), sr, shadowPaint);
        canvas.drawCircle(cx, h / 2f, thumbR, thumbPaint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                setPressed(true);
                return true;
            case MotionEvent.ACTION_UP:
                setPressed(false);
                performClick();
                return true;
            case MotionEvent.ACTION_CANCEL:
                setPressed(false);
                return true;
            default:
                return super.onTouchEvent(event);
        }
    }

    @Override
    public boolean performClick() {
        toggle();
        return super.performClick();
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }
}
