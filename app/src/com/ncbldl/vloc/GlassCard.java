package com.ncbldl.vloc;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.widget.FrameLayout;

/**
 * 液态玻璃卡片：半透明白色渐变 + 细白描边 + 系统投影。
 * 用 GradientDrawable 当背景（标准路径，硬件加速下渲染稳定），不再自己 onDraw。
 */
class GlassCard extends FrameLayout {

    GlassCard(Context context) {
        super(context);
        float radius = dp(26);
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xCCFFFFFF, 0x8CFFFFFF, 0x9EFFFFFF});
        bg.setCornerRadius(radius);
        bg.setStroke(Math.max(1, (int) dp(1.2f)), 0xD9FFFFFF);
        setBackground(bg);
        setElevation(dp(10));
        setClipToOutline(false);
        int p = (int) dp(18);
        setPadding(p, p, p, p);
    }

    float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }
}
