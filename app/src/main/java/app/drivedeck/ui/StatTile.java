package app.drivedeck.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/**
 * A rounded panel with a caption, a big value and a unit. It can also show the ideal range
 * ("hint") and a status dot that colours the value and border (green/amber/red). Text shrinks
 * to fit.
 */
public final class StatTile extends View {

    private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private String label;
    private String hint = "";
    private String value = "—";
    private String unit = "";
    private int valueColor = Palette.TEXT;
    private int labelColor = Palette.DIM;
    private int dotColor;
    private boolean emphasize;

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
        setStatus(0, color, false);
    }

    /**
     * @param dot status dot colour, or 0 for none
     * @param valueColor colour of the big number
     * @param emphasize tint the border too (for warnings)
     */
    public void setStatus(int dot, int valueColor, boolean emphasize) {
        if (dot != dotColor || valueColor != this.valueColor || emphasize != this.emphasize) {
            this.dotColor = dot;
            this.valueColor = valueColor;
            this.emphasize = emphasize;
            invalidate();
        }
    }

    /** The ideal range, shown small next to the caption. */
    public void setHint(String hint) {
        if (!hint.equals(this.hint)) {
            this.hint = hint;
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
        if (emphasize) {
            bg.setColor(Palette.alpha(dotColor, 26)); // warning tint
            c.drawRoundRect(rect, corner, corner, bg);
        }
        bg.setStyle(Paint.Style.STROKE);
        bg.setStrokeWidth(emphasize ? 1.5f * d : d);
        bg.setColor(emphasize ? Palette.alpha(dotColor, 190) : Palette.PANEL_EDGE);
        c.drawRoundRect(rect, corner, corner, bg);

        float labelSize = Math.min(13 * d, h * 0.2f);
        float labelBase = pad + labelSize * 0.8f;
        text.setTypeface(Palette.bold());
        text.setTextSize(labelSize);
        text.setColor(labelColor);
        c.drawText(label, pad, labelBase, text);
        float labelEnd = pad + text.measureText(label);

        // Status dot and ideal range on the right of the caption line.
        float right = w - pad;
        if (dotColor != 0) {
            float r = labelSize * 0.32f;
            bg.setStyle(Paint.Style.FILL);
            bg.setColor(Palette.alpha(dotColor, 70));
            c.drawCircle(right - r, labelBase - labelSize * 0.32f, r * 1.9f, bg);
            bg.setColor(dotColor);
            c.drawCircle(right - r, labelBase - labelSize * 0.32f, r, bg);
            right -= r * 2 + labelSize * 0.45f;
        }
        if (!hint.isEmpty()) {
            text.setTypeface(Palette.regular());
            text.setTextSize(labelSize * 0.92f);
            float hw = text.measureText(hint);
            if (right - hw > labelEnd + labelSize * 0.6f) {
                text.setColor(Palette.alpha(Palette.DIM, 200));
                c.drawText(hint, right - hw, labelBase, text);
            }
        }

        // Value: as large as fits in the space left under the caption.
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
