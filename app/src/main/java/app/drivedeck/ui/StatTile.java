package app.drivedeck.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/** A rounded panel with a small caption, a big value and a unit. Text shrinks to fit. */
public final class StatTile extends View {

    private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private String label;
    private String value = "—";
    private String unit = "";
    private int valueColor = Palette.TEXT;
    private int labelColor = Palette.DIM;

    public StatTile(Context context, String label) {
        super(context);
        this.label = label;
    }

    public void set(String value, String unit) {
        if (!value.equals(this.value) || !unit.equals(this.unit)) {
            this.value = value;
            this.unit = unit;
            invalidate();
        }
    }

    public void setValueColor(int color) {
        if (color != valueColor) {
            valueColor = color;
            invalidate();
        }
    }

    public void setLabel(String label, int color) {
        if (!label.equals(this.label) || color != labelColor) {
            this.label = label;
            this.labelColor = color;
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth();
        float h = getHeight();
        float d = getResources().getDisplayMetrics().density;
        float corner = 10 * d;
        float pad = Math.min(12 * d, h * 0.14f);

        rect.set(0.5f * d, 0.5f * d, w - 0.5f * d, h - 0.5f * d);
        bg.setStyle(Paint.Style.FILL);
        bg.setColor(Palette.PANEL);
        c.drawRoundRect(rect, corner, corner, bg);
        bg.setStyle(Paint.Style.STROKE);
        bg.setStrokeWidth(d);
        bg.setColor(Palette.PANEL_EDGE);
        c.drawRoundRect(rect, corner, corner, bg);

        float labelSize = Math.min(13 * d, h * 0.2f);
        text.setTypeface(Palette.bold());
        text.setTextSize(labelSize);
        text.setColor(labelColor);
        c.drawText(label, pad, pad + labelSize * 0.8f, text);

        // Value: as large as fits in the space left under the label.
        float unitSize = Math.min(14 * d, h * 0.2f);
        text.setTypeface(Palette.regular());
        text.setTextSize(unitSize);
        float unitWidth = unit.isEmpty() ? 0 : text.measureText(" " + unit);

        text.setTypeface(Palette.bold());
        float size = Math.min(h - pad * 2 - labelSize, h * 0.52f);
        text.setTextSize(size);
        float avail = w - pad * 2 - unitWidth;
        float vw = text.measureText(value);
        if (vw > avail && vw > 0) {
            size *= avail / vw;
            text.setTextSize(size);
            vw = text.measureText(value);
        }
        float baseline = h - pad - size * 0.05f;
        text.setColor(valueColor);
        c.drawText(value, pad, baseline, text);

        if (!unit.isEmpty()) {
            text.setTypeface(Palette.regular());
            text.setTextSize(unitSize);
            text.setColor(Palette.DIM);
            c.drawText(" " + unit, pad + vw, baseline, text);
        }
    }
}
