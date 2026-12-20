package app.drivedeck.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/**
 * A "friction circle": a glowing dot shows which way the car is accelerating and how hard,
 * with a fading trail. Up = speeding up, down = braking, left/right = cornering.
 */
public final class GMeterView extends View {

    private static final float MAX_G = 1.0f;
    private static final int TRAIL = 48;

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float[] trailX = new float[TRAIL];
    private final float[] trailY = new float[TRAIL];
    private int trailHead;
    private int trailCount;
    private float lat;
    private float lon;
    private boolean available = true;

    public GMeterView(Context context) {
        super(context);
        p.setTextAlign(Paint.Align.CENTER);
    }

    /** Lateral g (positive = right) and longitudinal g (positive = accelerating). */
    public void setG(float lateral, float longitudinal) {
        lat = lateral;
        lon = longitudinal;
        trailX[trailHead] = lateral;
        trailY[trailHead] = longitudinal;
        trailHead = (trailHead + 1) % TRAIL;
        trailCount = Math.min(TRAIL, trailCount + 1);
        invalidate();
    }

    public void setAvailable(boolean available) {
        this.available = available;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth();
        float h = getHeight();
        float cx = w / 2f;
        float cy = h / 2f;
        float r = Math.min(w, h) / 2f * 0.82f;

        // Rings at 0.25 g steps.
        p.setStyle(Paint.Style.STROKE);
        for (int i = 1; i <= 4; i++) {
            p.setStrokeWidth(i == 4 ? r * 0.012f : r * 0.006f);
            p.setColor(i == 4 ? Palette.PANEL_EDGE : Palette.TRACK);
            c.drawCircle(cx, cy, r * i / 4f, p);
        }
        p.setStrokeWidth(r * 0.006f);
        p.setColor(Palette.TRACK);
        c.drawLine(cx - r, cy, cx + r, cy, p);
        c.drawLine(cx, cy - r, cx, cy + r, p);

        p.setStyle(Paint.Style.FILL);
        p.setTypeface(Palette.regular());
        p.setTextSize(r * 0.07f);
        p.setColor(Palette.DIM);
        c.drawText("0.5g", cx + r * 0.5f + r * 0.08f, cy - r * 0.03f, p);
        c.drawText("1.0g", cx + r - r * 0.09f, cy - r * 0.03f, p);

        p.setTypeface(Palette.bold());
        p.setTextSize(r * 0.085f);
        p.setColor(Palette.ACCENT);
        c.drawText("ACCEL", cx, cy - r - r * 0.06f, p);
        c.drawText("BRAKE", cx, cy + r + r * 0.13f, p);
        float mid = cy + p.getTextSize() * 0.35f;
        c.drawText("L", cx - r - r * 0.08f, mid, p);
        c.drawText("R", cx + r + r * 0.08f, mid, p);

        if (!available) {
            p.setColor(Palette.DIM);
            p.setTextSize(r * 0.09f);
            c.drawText("No motion sensor", cx, cy + r * 0.35f, p);
            return;
        }

        // Fading trail, oldest first.
        for (int i = 0; i < trailCount; i++) {
            int idx = (trailHead - trailCount + i + TRAIL) % TRAIL;
            float age = (i + 1) / (float) trailCount;
            p.setColor(Palette.alpha(Palette.ACCENT2, (int) (age * 110)));
            c.drawCircle(px(cx, r, trailX[idx]), py(cy, r, trailY[idx]), r * 0.025f * (0.4f + age * 0.6f), p);
        }

        // The dot, coloured by how hard the car is working.
        float mag = (float) Math.sqrt(lat * lat + lon * lon);
        int color = mag < 0.3f ? Palette.ACCENT : mag < 0.6f ? Palette.WARN : Palette.HOT;
        float dx = px(cx, r, lat);
        float dy = py(cy, r, lon);
        p.setColor(Palette.alpha(color, 40));
        c.drawCircle(dx, dy, r * 0.13f, p);
        p.setColor(Palette.alpha(color, 90));
        c.drawCircle(dx, dy, r * 0.085f, p);
        p.setColor(color);
        c.drawCircle(dx, dy, r * 0.055f, p);
        p.setColor(Palette.TEXT);
        c.drawCircle(dx, dy, r * 0.022f, p);
    }

    private static float px(float cx, float r, float g) {
        return cx + clampG(g) / MAX_G * r;
    }

    private static float py(float cy, float r, float g) {
        return cy - clampG(g) / MAX_G * r;
    }

    private static float clampG(float g) {
        return Math.max(-MAX_G * 1.05f, Math.min(MAX_G * 1.05f, g));
    }
}
