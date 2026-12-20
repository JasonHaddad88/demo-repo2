package app.drivedeck.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.SweepGradient;
import android.os.SystemClock;
import android.view.View;

import java.util.Locale;

/**
 * A 240-degree arc gauge: a glowing gradient arc fills up to the value, with a bright tip,
 * tick marks, an optional red zone and a big digital readout in the middle. The arc eases
 * smoothly toward new values instead of jumping.
 */
public final class GaugeView extends View {

    private static final float START = 150f;
    private static final float SWEEP = 240f;

    private float min;
    private float max = 100;
    private float majorStep = 10;
    private int minorPerMajor = 2;
    private float redFrom = Float.NaN;
    private float tickLabelDivisor = 1;
    private int decimals;
    private String label = "";
    private String unit = "";

    private float target = Float.NaN;
    private float shown;
    private long lastFrameMs;

    private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tick = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();
    private final Matrix matrix = new Matrix();
    private SweepGradient gradient;
    private float gradientCx = -1;
    private float gradientCy = -1;

    public GaugeView(Context context) {
        super(context);
        arc.setStyle(Paint.Style.STROKE);
        arc.setStrokeCap(Paint.Cap.ROUND);
        tick.setStrokeCap(Paint.Cap.ROUND);
        text.setTextAlign(Paint.Align.CENTER);
    }

    /** Sets the scale: range, tick spacing, where the red zone starts (NaN for none). */
    public GaugeView scale(float min, float max, float majorStep, int minorPerMajor, float redFrom) {
        this.min = min;
        this.max = max;
        this.majorStep = majorStep;
        this.minorPerMajor = Math.max(1, minorPerMajor);
        this.redFrom = redFrom;
        this.shown = min;
        invalidate();
        return this;
    }

    /** Tick labels are divided by this, e.g. 1000 so an RPM gauge reads 0..7. */
    public GaugeView tickLabels(float divisor) {
        this.tickLabelDivisor = divisor;
        return this;
    }

    public GaugeView text(String label, String unit, int decimals) {
        this.label = label;
        this.unit = unit;
        this.decimals = decimals;
        invalidate();
        return this;
    }

    public void setLabel(String label) {
        if (!label.equals(this.label)) {
            this.label = label;
            invalidate();
        }
    }

    /** New reading; NaN means "no data" and shows a dash. */
    public void setValue(float value) {
        if (Float.compare(value, target) != 0) {
            target = value;
            invalidate();
        }
    }

    /** Jumps straight to the target without animating (for screenshots). */
    public void snap() {
        if (!Float.isNaN(target)) shown = clamp(target);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;

        // The arc spans the full width but only 1.5 radii of height (it is open at the bottom).
        float r = Math.min(w / 2f, h / 1.5f) * 0.94f;
        float cx = w / 2f;
        float cy = (h - 1.5f * r) / 2f + r;
        float stroke = r * 0.085f;
        float ra = r - stroke;
        oval.set(cx - ra, cy - ra, cx + ra, cy + ra);

        animateTowardTarget();
        boolean hasValue = !Float.isNaN(target);
        float frac = (shown - min) / (max - min);

        // Background track.
        arc.setShader(null);
        arc.setStrokeWidth(stroke);
        arc.setColor(Palette.TRACK);
        c.drawArc(oval, START, SWEEP, false, arc);

        // Red zone on the outside edge.
        if (!Float.isNaN(redFrom)) {
            float a0 = angleFor(redFrom);
            RectF outer = new RectF(oval);
            outer.inset(-stroke * 0.95f, -stroke * 0.95f);
            arc.setStrokeWidth(stroke * 0.28f);
            arc.setColor(Palette.alpha(Palette.HOT, 200));
            c.drawArc(outer, a0, START + SWEEP - a0, false, arc);
        }

        // Ticks and numbers.
        float minorStep = majorStep / minorPerMajor;
        int steps = Math.round((max - min) / minorStep);
        text.setTypeface(Palette.bold());
        text.setTextSize(r * 0.105f);
        for (int i = 0; i <= steps; i++) {
            float v = min + i * minorStep;
            boolean major = i % minorPerMajor == 0;
            double ang = Math.toRadians(angleFor(v));
            float cos = (float) Math.cos(ang);
            float sin = (float) Math.sin(ang);
            float r1 = ra - stroke * 0.95f;
            float r2 = r1 - (major ? r * 0.10f : r * 0.05f);
            boolean red = !Float.isNaN(redFrom) && v >= redFrom;
            boolean lit = hasValue && v <= shown;
            tick.setStrokeWidth(major ? r * 0.018f : r * 0.009f);
            tick.setColor(red ? Palette.HOT : lit ? Palette.TEXT : Palette.DIM);
            c.drawLine(cx + cos * r1, cy + sin * r1, cx + cos * r2, cy + sin * r2, tick);
            if (major) {
                float rl = r2 - r * 0.11f;
                text.setColor(red ? Palette.HOT : Palette.DIM);
                float value = v / tickLabelDivisor;
                String s = value == Math.round(value)
                        ? String.valueOf(Math.round(value))
                        : String.format(Locale.US, "%.1f", value);
                c.drawText(s, cx + cos * rl, cy + sin * rl + text.getTextSize() * 0.35f, text);
            }
        }

        // Value arc with a soft glow underneath.
        if (hasValue && frac > 0.001f) {
            float sweep = SWEEP * frac;
            arc.setShader(null);
            arc.setColor(Palette.alpha(Palette.ACCENT, 28));
            arc.setStrokeWidth(stroke * 2.6f);
            c.drawArc(oval, START, sweep, false, arc);
            arc.setColor(Palette.alpha(Palette.ACCENT, 55));
            arc.setStrokeWidth(stroke * 1.7f);
            c.drawArc(oval, START, sweep, false, arc);

            arc.setColor(0xFFFFFFFF); // the paint's alpha would otherwise fade the gradient
            arc.setShader(gradient(cx, cy));
            arc.setStrokeWidth(stroke);
            c.drawArc(oval, START, sweep, false, arc);
            arc.setShader(null);

            // Bright tip.
            double tipAng = Math.toRadians(START + sweep);
            float tx = cx + (float) Math.cos(tipAng) * ra;
            float ty = cy + (float) Math.sin(tipAng) * ra;
            tick.setStyle(Paint.Style.FILL);
            tick.setColor(Palette.alpha(Palette.TEXT, 60));
            c.drawCircle(tx, ty, stroke * 1.1f, tick);
            tick.setColor(Palette.TEXT);
            c.drawCircle(tx, ty, stroke * 0.55f, tick);
            tick.setStyle(Paint.Style.STROKE);
        }

        // Centre readout.
        text.setColor(Palette.ACCENT);
        text.setTypeface(Palette.bold());
        text.setTextSize(r * 0.11f);
        c.drawText(label, cx, cy - r * 0.34f, text);

        text.setColor(hasValue ? Palette.TEXT : Palette.DIM);
        text.setTextSize(r * 0.44f);
        String value = hasValue ? format(target) : "—";
        c.drawText(value, cx, cy + r * 0.15f, text);

        text.setColor(Palette.DIM);
        text.setTypeface(Palette.regular());
        text.setTextSize(r * 0.12f);
        c.drawText(unit, cx, cy + r * 0.36f, text);
    }

    private void animateTowardTarget() {
        long now = SystemClock.uptimeMillis();
        float dt = lastFrameMs == 0 ? 0.016f : Math.min(0.1f, (now - lastFrameMs) / 1000f);
        lastFrameMs = now;
        float goal = Float.isNaN(target) ? min : clamp(target);
        float diff = goal - shown;
        if (Math.abs(diff) > (max - min) * 0.001f) {
            shown += diff * Math.min(1f, dt * 9f);
            postInvalidateOnAnimation();
        } else {
            shown = goal;
            lastFrameMs = 0;
        }
    }

    private SweepGradient gradient(float cx, float cy) {
        if (gradient == null || cx != gradientCx || cy != gradientCy) {
            float end = SWEEP / 360f;
            gradient = new SweepGradient(cx, cy,
                    new int[]{Palette.ACCENT, Palette.ACCENT2, Palette.HOT, Palette.ACCENT},
                    new float[]{0f, end * 0.55f, end, 1f});
            matrix.setRotate(START, cx, cy);
            gradient.setLocalMatrix(matrix);
            gradientCx = cx;
            gradientCy = cy;
        }
        return gradient;
    }

    private float angleFor(float v) {
        return START + SWEEP * (clamp(v) - min) / (max - min);
    }

    private float clamp(float v) {
        return Math.max(min, Math.min(max, v));
    }

    private String format(float v) {
        return decimals == 0
                ? String.valueOf(Math.round(v))
                : String.format(Locale.US, "%." + decimals + "f", v);
    }
}
