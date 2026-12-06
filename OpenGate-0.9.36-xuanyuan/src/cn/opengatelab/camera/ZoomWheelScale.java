package cn.opengatelab.camera;

import android.util.Range;

/**
 * Log-spaced ruler for the zoom wheel: every octave (1x, 2x, 4x, 8x...)
 * gets the same travel, so the wheel never jumps when zoom crosses 3x or 5x.
 */
final class ZoomWheelScale {
    static final float SPAN = 480f;

    private float low;
    private float high;
    private double logLow;
    private double spanPerLog;
    private double logPerSpan;
    private boolean valid;

    /** 返回 true 表示 range 发生变化，上层需重建刻度缓存 */
    boolean update(Range<Float> range) {
        float newLow = range.getLower();
        float newHigh = range.getUpper();
        if (valid && newLow == low && newHigh == high) return false;
        low = newLow;
        high = newHigh;
        valid = high - low >= 1e-4f && low > 0f;
        if (valid) {
            logLow = Math.log(low);
            double logSpan = Math.log(high / low);
            spanPerLog = SPAN / logSpan;
            logPerSpan = logSpan / SPAN;
        } else {
            logLow = 0d;
            spanPerLog = 0d;
            logPerSpan = 0d;
        }
        return true;
    }

    float position(float zoom) {
        if (!valid) return 0f;
        double z = Math.max(low, Math.min(high, zoom));
        return (float) ((Math.log(z) - logLow) * spanPerLog);
    }

    float zoom(float position) {
        if (!valid) return low;
        double p = Math.max(0d, Math.min(SPAN, position));
        return (float) Math.exp(logLow + p * logPerSpan);
    }

    static float position(float zoom, Range<Float> range) {
        float low = range.getLower(), high = range.getUpper();
        if (high - low < 1e-4f || low <= 0f) return 0f;
        double z = Math.max(low, Math.min(high, zoom));
        return (float) (Math.log(z / low) / Math.log(high / low) * SPAN);
    }

    static float zoom(float position, Range<Float> range) {
        float low = range.getLower(), high = range.getUpper();
        if (high - low < 1e-4f || low <= 0f) return low;
        double t = Math.max(0d, Math.min(1d, position / SPAN));
        return (float) (low * Math.exp(t * Math.log(high / low)));
    }
}