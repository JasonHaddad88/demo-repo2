package app.drivedeck.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

import java.util.Locale;

/** A slim bar that fills as the engine warms up, with advice on how hard to drive. */
public final class WarmupBar extends View {

    private static final float FROM_C = 20f;
    private static final float READY_C = 70f;

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private float coolant = Float.NaN;
    private String advice = "";

    public WarmupBar(Context context) {
        super(context);
    }

    public void set(float coolantC, String advice) {
        if (Float.compare(coolantC, coolant) != 0 || !advice.equals(this.advice)) {
            this.coolant = coolantC;
            this.advice = advice;
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth();
        float h = getHeight();
        float d = getResources().getDisplayMetrics().density;
        float r = h / 2f;
        boolean ready = coolant >= READY_C;
        int color = coolant >= 105 ? Palette.HOT
                : ready ? Palette.GOOD : coolant >= 40 ? Palette.WARN : Palette.ACCENT;

        rect.set(0, 0, w, h);
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(Palette.PANEL);
        c.drawRoundRect(rect, r, r, p);

        float frac = Float.isNaN(coolant) ? 0 : Math.max(0.04f, Math.min(1f, (coolant - FROM_C) / (READY_C - FROM_C)));
        rect.set(0, 0, w * frac, h);
        p.setShader(new LinearGradient(0, 0, w, 0, Palette.alpha(Palette.ACCENT, 110),
                Palette.alpha(color, 150), Shader.TileMode.CLAMP));
        c.drawRoundRect(rect, r, r, p);
        p.setShader(null);

        rect.set(0, 0, w, h);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(d);
        p.setColor(Palette.alpha(color, 160));
        c.drawRoundRect(rect, r, r, p);

        p.setStyle(Paint.Style.FILL);
        p.setTypeface(Palette.bold());
        p.setTextSize(h * 0.42f);
        float base = h / 2f + p.getTextSize() * 0.36f;
        String temp = Float.isNaN(coolant) ? "" : String.format(Locale.US, "%d °C", Math.round(coolant));
        float tw = p.measureText(temp);
        p.setColor(Palette.TEXT);
        c.drawText(temp, w - r - tw, base, p);

        // Shrink the advice if it would collide with the temperature.
        float avail = w - r * 2 - tw - h * 0.4f;
        float aw = p.measureText(advice);
        if (aw > avail && aw > 0) p.setTextSize(p.getTextSize() * avail / aw);
        c.drawText(advice, r, base, p);
    }
}
