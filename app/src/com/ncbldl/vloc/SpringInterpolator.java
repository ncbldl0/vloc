package com.ncbldl.vloc;

import android.animation.TimeInterpolator;

/**
 * 弹簧插值器（解析解，无需物理循环）。
 * 阻尼比默认 1（临界阻尼，无过冲、干净收尾）；ω 默认 8。
 */
final class SpringInterpolator implements TimeInterpolator {
    static final float DEFAULT_DAMPING = 1f;
    static final float DEFAULT_FREQUENCY = 8f;

    private final float damping;
    private final float frequency;

    SpringInterpolator() {
        this(DEFAULT_DAMPING, DEFAULT_FREQUENCY);
    }

    /** @param damping 阻尼比 ζ，1 = 临界阻尼；<1 会轻微回弹 */
    SpringInterpolator(float damping, float frequency) {
        this.damping = damping;
        this.frequency = frequency;
    }

    @Override
    public float getInterpolation(float t) {
        if (t <= 0f) return 0f;
        if (t >= 1f) return 1f;
        double w = frequency;
        double z = damping;
        double end, cur;
        if (z >= 0.999) {
            // 临界阻尼：1 - e^{-ωt}(1 + ωt)
            cur = Math.exp(-w * t) * (1 + w * t);
            end = Math.exp(-w) * (1 + w);
        } else {
            // 欠阻尼：带正弦回弹
            double wd = w * Math.sqrt(1 - z * z);
            double k = z * w / wd;
            cur = Math.exp(-z * w * t) * (Math.cos(wd * t) + k * Math.sin(wd * t));
            end = Math.exp(-z * w) * (Math.cos(wd) + k * Math.sin(wd));
        }
        // 归一化，保证 t=1 时正好到 1
        return (float) (1 - (cur - end) / (1 - end));
    }
}
