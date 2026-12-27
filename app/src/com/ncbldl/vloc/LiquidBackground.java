package com.ncbldl.vloc;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.os.Build;
import android.view.View;

/**
 * 液态玻璃背景：柔和竖向渐变 + 多团彩色光斑。
 * Android 12+ 用 RenderEffect 对光斑做真实高斯模糊，低版本用径向渐变本身的柔边。
 */
final class LiquidBackground extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    LiquidBackground(Context context) {
        super(context);
        setWillNotDraw(false);
        if (Build.VERSION.SDK_INT >= 31) {
            float r = 80f * context.getResources().getDisplayMetrics().density;
            setRenderEffect(RenderEffect.createBlurEffect(r, r, Shader.TileMode.CLAMP));
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        // 底色
        paint.setShader(new LinearGradient(0, 0, 0, h,
                new int[]{0xFFF2FAFF, 0xFFE9F7F9, 0xFFE6F5F1},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, w, h, paint);
        // 光斑：蓝 / 青 / 绿 三色系
        drawBlob(canvas, 0.08f * w, 0.06f * h, 0.62f * w, 0xB88FD8FF); // 天蓝
        drawBlob(canvas, 1.02f * w, 0.18f * h, 0.60f * w, 0xB47FE9DC); // 青绿
        drawBlob(canvas, 0.00f * w, 0.58f * h, 0.64f * w, 0xB47FF0C4); // 翠绿
        drawBlob(canvas, 0.98f * w, 0.78f * h, 0.62f * w, 0xB47FD9F2); // 青
        drawBlob(canvas, 0.45f * w, 1.02f * h, 0.78f * w, 0xB88FBEFF); // 蓝
        paint.setShader(null);
    }

    /** 画一团径向渐变的柔光 */
    private void drawBlob(Canvas canvas, float cx, float cy, float r, int color) {
        int edge = color & 0x00FFFFFF; // 同色但完全透明
        paint.setShader(new RadialGradient(cx, cy, r,
                new int[]{color, (color & 0x00FFFFFF) | 0x66000000, edge},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawCircle(cx, cy, r, paint);
    }
}
