package cn.opengatelab.camera;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** App overlay drawn above the preview surface, outside the video encoder. */
final class PrompterPanel extends LinearLayout {
    private final PrompterSession session;
    private final boolean rear;
    private final ScriptView reader;
    private TextView playButton;
    private enum Handle { MOVE, HEIGHT, LEFT_CORNER, RIGHT_CORNER }

    private final RectF placementBounds = new RectF(), placed = new RectF();
    private final RectF[] customAreas = new RectF[4];
    private final Matrix toReadingAxes = new Matrix(), toScreenAxes = new Matrix();
    private int placementQuarter;

    PrompterPanel(Context context, PrompterSession session, boolean rear, Runnable changed,
                  Runnable settings) {
        super(context);
        this.session = session;
        this.rear = rear;
        setOrientation(VERTICAL);
        setPadding(dp(rear ? 8 : 12), dp(6), dp(rear ? 8 : 12), dp(4));
        GradientDrawable background = new GradientDrawable();
        background.setColor(0xDD181C1D);
        background.setCornerRadius(dp(rear ? 10 : 16));
        setBackground(background);
        if (!rear) addView(new Grip(context, Handle.MOVE, "移动提词框"),
                new LayoutParams(-1, dp(24)));
        reader = new ScriptView(context, changed);
        addView(reader, new LayoutParams(-1, 0, 1));
        if (!rear) {
            LinearLayout actions = new LinearLayout(context);
            playButton = action(actions, "播放", () -> { session.toggle(); changed.run(); });
            action(actions, "重头", () -> { session.seek(0); changed.run(); });
            action(actions, "设置", settings).setContentDescription("提词设置");
            action(actions, "关闭", () -> { session.hide(); changed.run(); })
                    .setContentDescription("关闭提词器");
            addView(actions, new LayoutParams(-1, dp(40)));
            LinearLayout grips = new LinearLayout(context);
            grips.addView(new Grip(context, Handle.LEFT_CORNER, "左下角等比例缩放"),
                    new LayoutParams(dp(44), -1));
            grips.addView(new Grip(context, Handle.HEIGHT, "拉高或压低提词框"),
                    new LayoutParams(0, -1, 1));
            grips.addView(new Grip(context, Handle.RIGHT_CORNER, "右下角等比例缩放"),
                    new LayoutParams(dp(44), -1));
            addView(grips, new LayoutParams(-1, dp(28)));
        }
        setVisibility(GONE);
    }

    private TextView action(LinearLayout row, String label, Runnable onClick) {
        TextView button = new TextView(getContext());
        button.setText(label);
        button.setTextColor(0xFFF4E2B8);
        button.setTextSize(13);
        button.setGravity(Gravity.CENTER);
        button.setOnClickListener(view -> onClick.run());
        row.addView(button, new LayoutParams(0, -1, 1));
        return button;
    }

    private int dp(float size) {
        return Math.round(size * getResources().getDisplayMetrics().density);
    }

    void refresh() {
        refresh(session.enabled());
    }

    void refresh(boolean visible) {
        setVisibility(visible ? VISIBLE : GONE);
        reader.rebuildIfNeeded();
        reader.invalidate();
        updatePlayButton();
    }

    private void updatePlayButton() {
        if (playButton == null) return;
        String label = session.playing() ? "暂停" : "播放";
        if (!label.contentEquals(playButton.getText())) playButton.setText(label);
    }

    void placeMain(RectF area, RectF bounds, int quarter) {
        placementQuarter = quarter;
        toReadingAxes.setRotate(-quarter * 90f);
        toScreenAxes.setRotate(quarter * 90f);
        toReadingAxes.mapRect(placementBounds, bounds);
        RectF saved = customAreas[quarter];
        if (saved == null) toReadingAxes.mapRect(placed, area);
        else placed.set(saved);
        keepInside(placed);
        placeInReadingAxes();
    }

    private void keepInside(RectF box) {
        // Preserve proportions if the available space shrinks on a different display.
        float scale = Math.min(1f, Math.min(placementBounds.width() / box.width(),
                placementBounds.height() / box.height()));
        float width = box.width() * scale, height = box.height() * scale;
        float left = clamp(box.left, placementBounds.left, placementBounds.right - width);
        float top = clamp(box.top, placementBounds.top, placementBounds.bottom - height);
        box.set(left, top, left + width, top + height);
    }

    private void placeInReadingAxes() {
        RectF physicalArea = new RectF();
        toScreenAxes.mapRect(physicalArea, placed);
        place(physicalArea, placementQuarter);
    }

    private static float clamp(float value, float low, float high) {
        return Math.max(low, Math.min(high, value));
    }

    private final class Grip extends View {
        private final Handle handle;
        private final Paint marker = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF start = new RectF();
        private final float[] delta = new float[2];
        private float x, y;
        private int quarter;

        Grip(Context context, Handle handle, String description) {
            super(context);
            this.handle = handle;
            marker.setColor(0xFFD9C99F);
            marker.setStrokeWidth(dp(2));
            marker.setStrokeCap(Paint.Cap.ROUND);
            setContentDescription(description);
            setClickable(true);
        }

        @Override protected void onDraw(Canvas canvas) {
            float x = getWidth() / 2f, y = getHeight() / 2f;
            if (handle == Handle.MOVE || handle == Handle.HEIGHT) {
                float radius = dp(handle == Handle.MOVE ? 15 : 12);
                canvas.drawLine(x - radius, y, x + radius, y, marker);
            } else {
                float sign = handle == Handle.LEFT_CORNER ? 1 : -1;
                x -= sign * dp(10);
                canvas.drawLine(x, y - dp(6), x, y + dp(4), marker);
                canvas.drawLine(x, y + dp(4), x + sign * dp(10), y + dp(4), marker);
            }
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            if (launching) return false;
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    x = event.getRawX();
                    y = event.getRawY();
                    quarter = placementQuarter;
                    start.set(placed);
                    return true;
                case MotionEvent.ACTION_MOVE:
                case MotionEvent.ACTION_UP:
                    if (quarter != placementQuarter) return true;
                    delta[0] = event.getRawX() - x;
                    delta[1] = event.getRawY() - y;
                    toReadingAxes.mapVectors(delta);
                    applyDrag(delta[0], delta[1]);
                    return true;
                default:
                    return true;
            }
        }

        private void applyDrag(float dx, float dy) {
            placed.set(start);
            float minimumHeight = Math.min(dp(136), start.height());
            if (handle == Handle.MOVE) {
                placed.offset(dx, dy);
                keepInside(placed);
            } else if (handle == Handle.HEIGHT) {
                placed.bottom = clamp(start.bottom + dy,
                        start.top + minimumHeight, placementBounds.bottom);
            } else {
                boolean left = handle == Handle.LEFT_CORNER;
                float width = start.width(), height = start.height();
                // Project the drag onto the diagonal, anchored at the opposite upper corner.
                float scale = 1f + ((left ? -dx : dx) * width + dy * height)
                        / (width * width + height * height);
                float min = Math.max(Math.min(dp(168), width) / width, minimumHeight / height);
                float room = left ? start.right - placementBounds.left
                        : placementBounds.right - start.left;
                float max = Math.min(room / width, (placementBounds.bottom - start.top) / height);
                scale = clamp(scale, Math.min(min, max), max);
                if (left) placed.left = start.right - width * scale;
                else placed.right = start.left + width * scale;
                placed.bottom = start.top + height * scale;
            }
            if (customAreas[quarter] == null) customAreas[quarter] = new RectF();
            customAreas[quarter].set(placed);
            placeInReadingAxes();
        }
    }

    private boolean launching;

    void followPreview(float translation, float alpha, boolean moving) {
        setTranslationY(translation);
        setAlpha(alpha);
        launching = moving;
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent event) {
        return launching || super.onInterceptTouchEvent(event);
    }

    void place(RectF physicalArea, int quarter) {
        boolean sideways = (quarter & 1) != 0;
        int width = Math.max(1, Math.round(sideways ? physicalArea.height() : physicalArea.width()));
        int height = Math.max(1, Math.round(sideways ? physicalArea.width() : physicalArea.height()));
        int left = Math.round(physicalArea.centerX() - width / 2f);
        int top = Math.round(physicalArea.centerY() - height / 2f);
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) getLayoutParams();
        if (params.width != width || params.height != height
                || params.leftMargin != left || params.topMargin != top) {
            FrameLayout.LayoutParams next = new FrameLayout.LayoutParams(width, height, Gravity.TOP | Gravity.LEFT);
            next.leftMargin = left;
            next.topMargin = top;
            setLayoutParams(next);
        }
        setRotation(quarter * 90f);
    }

    private final class ScriptView extends View {
        private final TextPaint paint = new TextPaint(TextPaint.ANTI_ALIAS_FLAG);
        private final Runnable changed;
        private StaticLayout layout;
        private String laidOutScript;
        private int laidOutFont, laidOutWidth;
        private float downY, downScroll;
        private boolean dragging;

        ScriptView(Context context, Runnable changed) {
            super(context);
            this.changed = changed;
            paint.setColor(Color.WHITE);
            setContentDescription(rear ? "提词文稿，点按播放或暂停，拖动定位" : "提词文稿，拖动定位");
            setClickable(true);
        }

        void rebuildIfNeeded() {
            int width = getWidth();
            int font = session.font();
            String script = session.script();
            if (width <= 0 || (width == laidOutWidth && font == laidOutFont
                    && script.equals(laidOutScript))) return;
            laidOutWidth = width;
            laidOutFont = font;
            laidOutScript = script;
            float sp = rear ? font * .68f : font;
            paint.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp,
                    getResources().getDisplayMetrics()));
            layout = StaticLayout.Builder.obtain(script, 0, script.length(), paint, width)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setLineSpacing(dp(3), 1.12f).setIncludePad(false).build();
        }

        private float scrollPosition() {
            double offset = session.position();
            int line = layout.getLineForOffset((int) offset);
            if (line == layout.getLineCount() - 1) return layout.getLineTop(line);
            int start = layout.getLineStart(line);
            int length = Math.max(1, layout.getLineEnd(line) - start);
            float fraction = (float) ((offset - start) / length);
            return layout.getLineTop(line) + fraction * (layout.getLineBottom(line) - layout.getLineTop(line));
        }

        @Override protected void onDraw(Canvas canvas) {
            rebuildIfNeeded();
            if (layout == null) return;
            canvas.save();
            canvas.clipRect(0, 0, getWidth(), getHeight());
            canvas.translate(0, dp(4) - scrollPosition());
            layout.draw(canvas);
            canvas.restore();
            updatePlayButton();
            if (session.playing()) postInvalidateOnAnimation();
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            if (layout == null) return false;
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downY = event.getY();
                    downScroll = scrollPosition();
                    dragging = false;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float delta = downY - event.getY();
                    if (!dragging && Math.abs(delta) < ViewConfiguration.get(getContext()).getScaledTouchSlop()) return true;
                    dragging = true;
                    session.pause();
                    float y = Math.max(0, Math.min(layout.getHeight() - 1, downScroll + delta));
                    int line = layout.getLineForVertical((int) y);
                    float part = (y - layout.getLineTop(line))
                            / Math.max(1, layout.getLineBottom(line) - layout.getLineTop(line));
                    session.seek(layout.getLineStart(line)
                            + part * (layout.getLineEnd(line) - layout.getLineStart(line)));
                    changed.run();
                    return true;
                case MotionEvent.ACTION_UP:
                    if (!dragging) performClick();
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    return true;
                default:
                    return true;
            }
        }

        @Override public boolean performClick() {
            super.performClick();
            if (rear) {
                session.toggle();
                changed.run();
            }
            return true;
        }
    }
}
