package cn.opengatelab.camera;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.Range;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

final class ZoomWheel {
    /** 潜望 4.3x–17.2x 的对数中点：sqrt(4.3 * 17.2) ≈ 8.60，作为高倍段的主刻度。 */
    private static final float MID_ZOOM = 8.6f;
    /** 只有四摄逻辑范围（上限 17.2x）才需要这根中点刻度。 */
    private static final float MID_MIN_UPPER = 16f;
    /** 15 Ultra 实测 3x 长焦切到潜望的真实交接点约 4.6x（HAL 原生比约 4.1，偏小不可用）。 */
    private static final float PERI_SWITCH_ZOOM = 4.6f;
    /** HAL 报出的潜望原生比若落在此区间，视为不可靠并丢弃，改用实测交接点。 */
    private static final float PERI_NATIVE_MIN = 3.9f;
    private static final float PERI_NATIVE_MAX = 5.0f;
    /** 四摄胶襄：0.6/1/2/3/4.6/8.6/17.2。 */
    private static final float[] CAPS_FOUR = {0.6f, 1f, 2f, 3f, 4.6f, 8.6f, 17.2f};
    /** 单镜头胶襄：1/2/4。 */
    private static final float[] CAPS_SINGLE = {1f, 2f, 4f};

    private final float density;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Typeface mediumBold = Typeface.create("sans-serif-medium", Typeface.BOLD);
    private final ZoomWheelScale scale = new ZoomWheelScale();

    // 复用几何对象，仅在 bounds 变化时重建
    private final RectF cachedBounds = new RectF();
    private final Path arcPath = new Path();
    private final Path pinPath = new Path();

    private final float dp4, dp5, dp6, dp7, dp9, dp10, dp11, dp12, dp14;
    private final float dp16, dp18, dp20, dp23, dp26, dp30, dp40, dp46;
    private final float strokeArc, strokeMajor, strokeMinor;
    private final float textSizeNative, textSizeRegular;

    private float[] cachedNativeRatios;
    private float[] tickPos = new float[0];
    private boolean[] tickMajor = new boolean[0];
    private int tickCount;

    private float[] labelVal = new float[0];
    private float[] labelPos = new float[0];
    private String[] labelText = new String[0];
    private boolean[] labelNative = new boolean[0];
    private boolean[] labelEdge = new boolean[0];
    private float[] labelX = new float[0];
    private boolean[] labelVisible = new boolean[0];
    private int labelCount;

    // 最近一帧实际绘制出的可见标签，直接用于命中测试（所见即所得）
    private float[] hitX = new float[0];
    private float[] hitY = new float[0];
    private float[] hitVal = new float[0];
    private int hitCount;

    // 待机态胶囊：常用倍数的小胶囊，替代常驻齿轮
    private float[] capCX = new float[0];
    private float[] capCY = new float[0];
    private float[] capHW = new float[0];
    private float[] capHH = new float[0];
    private float[] capVal = new float[0];
    private int capCount;
    private final RectF capRect = new RectF();

    ZoomWheel(float density) {
        this.density = density;
        dp4 = dp(4f);
        dp5 = dp(5f);
        dp6 = dp(6f);   dp7 = dp(7f);   dp9 = dp(9f);   dp10 = dp(10f); dp11 = dp(11f);
        dp12 = dp(12f); dp14 = dp(14f); dp16 = dp(16f);
        dp18 = dp(18f); dp20 = dp(20f); dp23 = dp(23f); dp26 = dp(26f);
        dp30 = dp(30f); dp40 = dp(40f);
        dp46 = dp(46f);

        strokeArc = dp(1.1f);
        strokeMajor = dp(1.6f);
        strokeMinor = dp(0.7f);

        textSizeNative = dp(16f);
        textSizeRegular = dp(12f);

        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTypeface(mediumBold);
    }

    private float dp(float value) {
        return value * density;
    }

    void draw(Canvas canvas, RectF bounds, Range<Float> range, float visibleZoom,
              float angle, float[] nativeRatios, boolean gear, boolean fourCam) {
        ensureGeometry(bounds);
        ensureMarks(range, nativeRatios);
        if (!gear) { drawCapsules(canvas, bounds, range, visibleZoom, fourCam); return; }

        float center = bounds.centerX();
        boolean rotated = Math.abs(angle) >= 0.01f;

        // 1. 弓形轨道（不再绘制半透明底板与金色已走过段）
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(strokeArc);
        paint.setColor(0x8C9FA59C);
        canvas.drawPath(arcPath, paint);

        int saved = 0;

        float pos = scale.position(visibleZoom);

        // 3. 刻度（无对象分配、无对数计算）
        float tickMinX = bounds.left + dp10;
        float tickMaxX = bounds.right - dp10;
        float lastTickX = -1e9f;
        for (int i = 0; i < tickCount; i++) {
            float x = center + (tickPos[i] - pos) * density;
            if (x < tickMinX) continue;
            if (x > tickMaxX) break; // tickPos 单调递增，超右界直接退出

            boolean major = tickMajor[i];
            if (!major) {
                if (x - lastTickX < dp6) continue;
                if (i + 1 < tickCount && tickMajor[i + 1]
                        && (center + (tickPos[i + 1] - pos) * density) - x < dp6) {
                    continue;
                }
            }
            lastTickX = x;
            float y = markY(bounds, x);
            paint.setStrokeWidth(major ? strokeMajor : strokeMinor);
            paint.setColor(major ? 0xFFE2E3DC : 0x669FA59C);
            canvas.drawLine(x, y, x, y + (major ? dp7 : dp4), paint);
        }

        // 4. 数字标签（两遍筛选：优先保原生与端点，再填普通整数）
        float labelMinX = bounds.left + dp14;
        float labelMaxX = bounds.right - dp14;
        float lastPriorityX = -1e9f;
        for (int i = 0; i < labelCount; i++) {
            float x = center + (labelPos[i] - pos) * density;
            labelX[i] = x;
            boolean inBounds = x >= labelMinX && x <= labelMaxX;
            if (inBounds && (labelNative[i] || labelEdge[i]) && x - lastPriorityX >= dp26) {
                labelVisible[i] = true;
                lastPriorityX = x;
            } else {
                labelVisible[i] = false;
            }
        }

        float lastVisibleX = -1e9f;
        int nextPriority = 0;
        for (int i = 0; i < labelCount; i++) {
            if (labelVisible[i]) {
                lastVisibleX = labelX[i];
                continue;
            }
            float x = labelX[i];
            if (x < labelMinX) continue;
            if (x > labelMaxX) break;
            if (x - lastVisibleX < dp46) continue;

            while (nextPriority <= i || (nextPriority < labelCount && !labelVisible[nextPriority])) {
                nextPriority++;
            }
            if (nextPriority < labelCount && labelX[nextPriority] - x < dp46) continue;

            labelVisible[i] = true;
            lastVisibleX = x;
        }

        paint.setStyle(Paint.Style.FILL);
        hitCount = 0;
        for (int i = 0; i < labelCount; i++) {
            if (!labelVisible[i]) continue;
            float x = labelX[i];
            float y = markY(bounds, x);
            float baselineY = y + dp23;

            hitX[hitCount] = x;
            hitY[hitCount] = y + dp18;
            hitVal[hitCount] = labelVal[i];
            hitCount++;

            boolean nativeLens = labelNative[i];
            boolean current = Math.abs(labelVal[i] - visibleZoom) < 0.06f;
            paint.setTextSize(nativeLens ? textSizeNative : textSizeRegular);
            paint.setColor(current ? 0xFFEEDBAD : (nativeLens ? 0xFFF4F5F2 : 0xFFD8DAD4));

            if (rotated) {
                saved = canvas.save();
                canvas.translate(x, baselineY);
                canvas.rotate(angle);
                canvas.drawText(labelText[i], 0f, 0f, paint);
                canvas.restoreToCount(saved);
            } else {
                canvas.drawText(labelText[i], x, baselineY, paint);
            }
        }

        // 5. 指针
        paint.setColor(0xFFEEDBAD);
        canvas.drawPath(pinPath, paint);

    }

    /** 命中最近一帧实际绘制出的可见标签，避免点到不可见或硬编码的倍率 */
    /** 待机态胶囊命中的倍数，未命中返回 0。 */
    float capsuleValueAt(float x, float y) {
        for (int i = 0; i < capCount; i++) {
            if (Math.abs(x - capCX[i]) <= capHW[i] && Math.abs(y - capCY[i]) <= capHH[i]) return capVal[i];
        }
        return 0f;
    }

    /** 待机态：一排小胶囊，只显示常用倍数；齿轮拖动时才出现。 */
    private void drawCapsules(Canvas canvas, RectF bounds, Range<Float> range,
                              float visibleZoom, boolean fourCam) {
        capCount = 0;
        float low = range.getLower(), high = range.getUpper();
        float[] src = fourCam ? CAPS_FOUR : CAPS_SINGLE;
        int[] idx = new int[src.length];
        int n = 0;
        // 与上次绘制相同的倍数直接复用几何，避免待机时反复算文字宽度
        for (int i = 0; i < src.length; i++) {
            if (src[i] < low - .001f || src[i] > high + .001f) continue;
            idx[n++] = i;
        }
        if (n == 0) return;

        float gap = dp6, padX = dp(8f), size = dp11, h = dp(24f);
        // 胶囊行可以比齿轮轨道宽：轨道 62%，胶囊最多到画面的 88%
        float available = Math.min(bounds.width() * 1.45f, bounds.centerX() * 2f - dp(24f));
        float total = 0;
        for (int pass = 0; pass < 4; pass++) {
            total = 0;
            for (int k = 0; k < n; k++) {
                paint.setTextSize(size);
                total += paint.measureText(formatZoom(src[idx[k]])) + padX * 2;
            }
            total += gap * (n - 1);
            if (total <= available) break;
            if (pass == 0) { size = dp10; padX = dp7; gap = dp5; }
            else if (pass == 1) { size = dp9; padX = dp(6f); gap = dp4; }
            else { size = dp(8f); padX = dp5; gap = dp4; }
        }
        paint.setTextSize(size);
        float cy = bounds.centerY();
        float x = bounds.centerX() - total / 2f;
        float halfH = h / 2f;
        for (int k = 0; k < n; k++) {
            float value = src[idx[k]];
            String text = formatZoom(value);
            float w = paint.measureText(text) + padX * 2;
            capRect.set(x, cy - halfH, x + w, cy + halfH);
            boolean current = Math.abs((float) Math.log(value / visibleZoom)) < .04f;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(current ? 0x59EEDBAD : 0x4D000000);
            canvas.drawRoundRect(capRect, halfH, halfH, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(1f));
            paint.setColor(current ? 0xFFEEDBAD : 0x40FFFFFF);
            canvas.drawRoundRect(capRect, halfH, halfH, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(current ? 0xFFEEDBAD : 0xF0F4F5F2);
            float baseline = cy - (paint.ascent() + paint.descent()) / 2f;
            canvas.drawText(text, x + w / 2f, baseline, paint);

            if (capCount >= capCX.length) {
                int cap = Math.max(8, capCX.length * 2);
                capCX = Arrays.copyOf(capCX, cap);
                capCY = Arrays.copyOf(capCY, cap);
                capHW = Arrays.copyOf(capHW, cap);
                capHH = Arrays.copyOf(capHH, cap);
                capVal = Arrays.copyOf(capVal, cap);
            }
            capCX[capCount] = x + w / 2f;
            capCY[capCount] = cy;
            capHW[capCount] = w / 2f;
            capHH[capCount] = halfH;
            capVal[capCount] = value;
            capCount++;
            x += w + gap;
        }
    }

    float hitTestLabel(float x, float y) {
        if (!cachedBounds.contains(x, y) || hitCount == 0) return 0f;
        float bestDistSq = dp30 * dp30;
        float choice = 0f;
        for (int i = 0; i < hitCount; i++) {
            float dx = x - hitX[i];
            float dy = y - hitY[i];
            float distSq = dx * dx + dy * dy;
            if (distSq <= bestDistSq) {
                bestDistSq = distSq;
                choice = hitVal[i];
            }
        }
        return choice;
    }

    /** 拖拽换算：dx = touchX - downX */
    float zoomForDrag(Range<Float> range, float startZoom, float dx, boolean fine) {
        scale.update(range);
        float travel = dx * (fine ? 0.25f : 1f) / density;
        return scale.zoom(scale.position(startZoom) - travel);
    }

    /** 点击轨道换算：offsetFromCenter = touchX - zoomBar.centerX() */
    float zoomForTap(Range<Float> range, float currentZoom, float offsetFromCenter) {
        scale.update(range);
        return scale.zoom(scale.position(currentZoom) + offsetFromCenter / density);
    }

    private float markY(RectF bounds, float x) {
        float p = (x - bounds.centerX()) / Math.max(1f, bounds.width() * 0.5f);
        return bounds.top + bounds.height() * (0.46f + 0.10f * p * p);
    }

    private void ensureGeometry(RectF bounds) {
        if (cachedBounds.equals(bounds)) return;
        cachedBounds.set(bounds);

        float center = bounds.centerX();
        float top = bounds.top;
        // 轨道与刻度共用同一套弧线：由 markY 反推二次贝塞尔控制点，
        // 保证任何屏宽/高度下刻度起点都精确落在轨道上。
        float xEdge = bounds.left + dp12;
        float yEdge = markY(bounds, xEdge);
        float yCenter = markY(bounds, center);
        float yCtrl = 2f * yCenter - yEdge;
        arcPath.rewind();
        arcPath.moveTo(xEdge, yEdge);
        arcPath.quadTo(center, yCtrl, bounds.right - dp12, yEdge);

        float y0 = markY(bounds, center);
        pinPath.rewind();
        pinPath.moveTo(center, y0 - dp(2f));
        pinPath.lineTo(center - dp5, y0 - dp11);
        pinPath.lineTo(center + dp5, y0 - dp11);
        pinPath.close();
    }

    private void ensureMarks(Range<Float> range, float[] nativeRatios) {
        boolean rangeChanged = scale.update(range);
        boolean ratiosChanged = !Arrays.equals(cachedNativeRatios, nativeRatios);
        if (!rangeChanged && !ratiosChanged) return;

        cachedNativeRatios = nativeRatios == null ? new float[0] : nativeRatios.clone();
        float low = range.getLower();
        float high = range.getUpper();

        // 只保留原生镜头点、范围端点与 8.6x 中点，其余刻度全部去掉
        boolean premium = high >= MID_MIN_UPPER;
        List<MarkEntry> rawTicks = new ArrayList<>();
        rawTicks.add(new MarkEntry(low, true, false, true));
        rawTicks.add(new MarkEntry(high, true, false, true));
        if (premium && MID_ZOOM >= low && MID_ZOOM <= high)
            rawTicks.add(new MarkEntry(MID_ZOOM, true, false, false));
        // 四摄：潜望实际交接点 4.6x（不用 HAL 的 4.1）
        if (premium && PERI_SWITCH_ZOOM >= low && PERI_SWITCH_ZOOM <= high)
            rawTicks.add(new MarkEntry(PERI_SWITCH_ZOOM, true, false, false));
        // 单镜头 1–4x：补 2x，使 1–2、2–4 在对数刻度上等距
        if (!premium && high <= 6f && low <= 1.01f)
            rawTicks.add(new MarkEntry(2f, true, false, false));
        for (float v : cachedNativeRatios) {
            if (premium && v >= PERI_NATIVE_MIN && v <= PERI_NATIVE_MAX) continue;
            if (v >= low && v <= high) {
                rawTicks.add(new MarkEntry(Math.round(v * 100f) / 100f, true, true, false));
            }
        }
        List<MarkEntry> mergedTicks = mergeSorted(rawTicks);
        tickCount = mergedTicks.size();
        tickPos = new float[tickCount];
        tickMajor = new boolean[tickCount];
        for (int i = 0; i < tickCount; i++) {
            MarkEntry e = mergedTicks.get(i);
            tickPos[i] = scale.position(e.value);
            tickMajor[i] = e.major;
        }

        // 标签与刻度一一对应：原生点、两端、8.6x 中点
        List<MarkEntry> rawLabels = new ArrayList<>();
        rawLabels.add(new MarkEntry(low, true, LensSet.isNative(low), true));
        rawLabels.add(new MarkEntry(high, true, LensSet.isNative(high), true));
        if (premium && MID_ZOOM >= low && MID_ZOOM <= high)
            rawLabels.add(new MarkEntry(MID_ZOOM, true, true, true));
        // 四摄：潜望实际交接点 4.6x（不用 HAL 的 4.1）
        if (premium && PERI_SWITCH_ZOOM >= low && PERI_SWITCH_ZOOM <= high)
            rawLabels.add(new MarkEntry(PERI_SWITCH_ZOOM, true, true, true));
        // 单镜头 1–4x：显示 1、2、4，间距一致
        if (!premium && high <= 6f && low <= 1.01f)
            rawLabels.add(new MarkEntry(2f, true, false, false));
        for (float v : cachedNativeRatios) {
            if (premium && v >= PERI_NATIVE_MIN && v <= PERI_NATIVE_MAX) continue;
            if (v >= low && v <= high) {
                rawLabels.add(new MarkEntry(v, true, true, false));
            }
        }
        List<MarkEntry> mergedLabels = mergeSorted(rawLabels);
        labelCount = mergedLabels.size();
        labelVal = new float[labelCount];
        labelPos = new float[labelCount];
        labelText = new String[labelCount];
        labelNative = new boolean[labelCount];
        labelEdge = new boolean[labelCount];
        labelX = new float[labelCount];
        labelVisible = new boolean[labelCount];
        hitX = new float[labelCount];
        hitY = new float[labelCount];
        hitVal = new float[labelCount];
        hitCount = 0;

        for (int i = 0; i < labelCount; i++) {
            MarkEntry e = mergedLabels.get(i);
            labelVal[i] = e.value;
            labelPos[i] = scale.position(e.value);
            labelText[i] = formatZoom(e.value);
            labelNative[i] = e.nativeLens;
            labelEdge[i] = e.edge;
        }
    }

    private static String formatZoom(float value) {
        int rounded = Math.round(value);
        // 3.03 这类接近整数的原生比也显示整数，避免出现 3.0×
        if (Math.abs(value - rounded) < 0.05f) return rounded + "×";
        int tenths = Math.max(0, Math.round(value * 10f));
        return (tenths / 10) + "." + (tenths % 10) + "×";
    }

    private static List<MarkEntry> mergeSorted(List<MarkEntry> entries) {
        entries.sort(Comparator.comparingDouble(e -> e.value));
        List<MarkEntry> out = new ArrayList<>(entries.size());
        for (MarkEntry cur : entries) {
            if (!out.isEmpty()) {
                MarkEntry prev = out.get(out.size() - 1);
                if (Math.abs(cur.value - prev.value) < 0.01f) {
                    boolean keepCurVal = (cur.nativeLens && !prev.nativeLens) || (cur.edge && !prev.edge);
                    prev.value = keepCurVal ? cur.value : prev.value;
                    prev.major |= cur.major;
                    prev.nativeLens |= cur.nativeLens;
                    prev.edge |= cur.edge;
                    continue;
                }
            }
            out.add(cur);
        }
        return out;
    }

    private static final class MarkEntry {
        float value;
        boolean major;
        boolean nativeLens;
        boolean edge;

        MarkEntry(float value, boolean major, boolean nativeLens, boolean edge) {
            this.value = value;
            this.major = major;
            this.nativeLens = nativeLens;
            this.edge = edge;
        }
    }
}