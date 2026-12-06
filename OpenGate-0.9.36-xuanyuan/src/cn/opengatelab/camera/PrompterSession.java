package cn.opengatelab.camera;

import android.content.SharedPreferences;
import android.os.SystemClock;

/** Shared reading position across displays. Diagnostics also read it from the camera worker. */
final class PrompterSession {
    static final int MIN_FONT = 16, MAX_FONT = 36;
    static final int MIN_SPEED = 2, MAX_SPEED = 16;
    static final int MAX_SCRIPT = 12000;

    private final SharedPreferences preferences;
    private String script;
    private int font, speed;
    private boolean enabled, autoStart, playing;
    private double position;
    private long anchorTime;

    PrompterSession(SharedPreferences preferences) {
        this.preferences = preferences;
        script = preferences.getString("script", "");
        font = preferences.getInt("font", 24);
        speed = preferences.getInt("speed", 4);
        autoStart = preferences.getBoolean("autoStart", true);
    }

    synchronized String script() { return script; }
    synchronized int font() { return font; }
    synchronized int speed() { return speed; }
    synchronized boolean enabled() { return enabled; }
    synchronized boolean autoStart() { return autoStart; }

    synchronized void configure(String script, int font, int speed, boolean autoStart) {
        boolean resume = playing() && this.script.equals(script);
        pause();
        if (!this.script.equals(script)) position = 0;
        this.script = script;
        this.font = font;
        this.speed = speed;
        this.autoStart = autoStart;
        enabled = !script.isEmpty();
        preferences.edit().putString("script", script).putInt("font", font)
                .putInt("speed", speed).putBoolean("autoStart", autoStart).apply();
        if (resume) play();
    }

    synchronized double position() {
        if (!playing) return position;
        double next = position + (SystemClock.uptimeMillis() - anchorTime) * speed / 1000.0;
        if (next < script.length()) return next;
        position = script.length();
        playing = false;
        return position;
    }

    synchronized boolean playing() {
        position();
        return playing;
    }

    synchronized void seek(double offset) {
        position = Math.max(0, Math.min(script.length(), offset));
        anchorTime = SystemClock.uptimeMillis();
    }

    synchronized void pause() {
        position = position();
        playing = false;
    }

    private void play() {
        if (!enabled || playing()) return;
        if (position >= script.length()) seek(0);
        anchorTime = SystemClock.uptimeMillis();
        playing = true;
    }

    synchronized void toggle() {
        if (playing()) pause();
        else play();
    }

    synchronized void recordingStarted() {
        if (autoStart) play();
    }

    synchronized void show() {
        enabled = !script.isEmpty();
    }

    synchronized void hide() {
        pause();
        enabled = false;
    }
}
