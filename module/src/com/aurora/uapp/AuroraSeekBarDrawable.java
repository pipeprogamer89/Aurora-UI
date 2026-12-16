package com.aurora.uapp;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/** Rounded, customisable progress track for SeekBar. */
public class AuroraSeekBarDrawable extends Drawable {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int trackColor;
    private final int progressColor;
    private final float thickness;

    public AuroraSeekBarDrawable(int trackColor, int progressColor, float thicknessPx) {
        this.trackColor = trackColor;
        this.progressColor = progressColor;
        this.thickness = Math.max(2f, thicknessPx);
        paint.setStyle(Paint.Style.FILL);
    }

    @Override
    public void draw(Canvas canvas) {
        RectF b = new RectF(getBounds());
        if (b.width() <= 0 || b.height() <= 0) return;
        float cy = b.centerY();
        float half = Math.min(thickness, b.height()) / 2f;
        float r = half;
        paint.setColor(trackColor);
        canvas.drawRoundRect(new RectF(b.left, cy - half, b.right, cy + half), r, r, paint);
        float frac = getLevel() / 10000f;
        if (frac > 0f) {
            frac = Math.max(0f, Math.min(1f, frac));
            float end = b.left + (b.right - b.left) * frac;
            paint.setColor(progressColor);
            canvas.drawRoundRect(new RectF(b.left, cy - half, Math.max(b.left + thickness, end), cy + half), r, r, paint);
        }
    }

    @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
    @Override public void setColorFilter(ColorFilter colorFilter) { paint.setColorFilter(colorFilter); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
