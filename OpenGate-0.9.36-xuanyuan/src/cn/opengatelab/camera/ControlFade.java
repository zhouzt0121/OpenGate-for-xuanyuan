package cn.opengatelab.camera;

/** Clock-based opacity for camera controls that share the HUD drawing loop. */
final class ControlFade {
    private static final int DURATION_MS = 260;
    private float from;
    private float target;
    private long start;
    private int duration;

    ControlFade(float opacity) {
        from = target = opacity;
    }

    float value(long now) {
        if (!running(now)) return target;
        float progress = Math.max(0f, (now - start) / (float) duration);
        return from + (target - from) * MenuMotion.EXIT.getInterpolation(progress);
    }

    boolean running(long now) {
        return duration > 0 && now - start < duration;
    }

    void toward(float next, long now, boolean animate) {
        if (target != next) restart(value(now), next, now, animate);
        else if (!animate) duration = 0;
    }

    void restart(float initial, float next, long now, boolean animate) {
        from = initial;
        target = next;
        start = now;
        duration = animate ? Math.round(DURATION_MS * Math.abs(next - initial)) : 0;
    }

    static final class Label {
        private final ControlFade fade = new ControlFade(1f);
        String previous, current;

        float update(String value, long now, boolean animate) {
            if (current == null) {
                current = value;
                return 1f;
            }
            if (!current.equals(value)) {
                float progress = fade.value(now);
                boolean reverse = value.equals(previous) && progress < 1f;
                previous = reverse || progress >= .5f ? current : previous;
                current = value;
                fade.restart(reverse ? 1f - progress : 0f, 1f, now, animate);
            } else fade.toward(1f, now, animate);
            return fade.value(now);
        }

        boolean running(long now) {
            return fade.running(now);
        }
    }
}
