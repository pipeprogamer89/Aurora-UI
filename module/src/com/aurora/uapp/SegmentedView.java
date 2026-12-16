package com.aurora.uapp;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/** Accessible, animated-looking segmented control with auto-fitting labels. */
public class SegmentedView extends View {
    public interface OnChangeListener { void onChanged(int index); }

    private String[] options = new String[0];
    private int selected = 0;
    private int pressed = -1;
    private ThemePalette palette;
    private String family = "inter";
    private float textSizeSp = 11.5f;
    private OnChangeListener listener;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;

    public SegmentedView(Context context) {
        super(context);
        density = context.getResources().getDisplayMetrics().density;
        setClickable(true);
        setFocusable(true);
    }

    public void configure(String[] options, int selected, float textSizeSp, OnChangeListener listener) {
        this.options = options == null ? new String[0] : options;
        this.selected = Math.max(0, Math.min(selected, this.options.length - 1));
        this.textSizeSp = textSizeSp;
        this.listener = listener;
        updateDescription();
        requestLayout();
        invalidate();
    }

    public void setTheme(ThemePalette palette, String family) {
        this.palette = palette;
        this.family = family;
        invalidate();
    }

    public void setSelectedIndex(int index, boolean notify) {
        int clamped = Math.max(0, Math.min(index, options.length - 1));
        if (selected == clamped) return;
        selected = clamped;
        updateDescription();
        invalidate();
        if (notify && listener != null) listener.onChanged(selected);
    }

    public int getSelectedIndex() { return selected; }

    private void updateDescription() {
        if (options.length > 0 && selected >= 0 && selected < options.length) {
            setContentDescription("Seleccionado: " + options[selected]);
        }
    }

    @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = MeasureSpec.getSize(widthMeasureSpec);
        if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) w = Math.round(300 * density);
        int h = Math.round(42 * density);
        int hMode = MeasureSpec.getMode(heightMeasureSpec);
        if (hMode == MeasureSpec.EXACTLY) h = MeasureSpec.getSize(heightMeasureSpec);
        setMeasuredDimension(w, h);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (palette == null || options.length == 0) return;
        float w = getWidth(), h = getHeight();
        float inset = 2.2f * density;
        float radius = Math.min((h - inset * 2f) / 2f, 17f * density);
        ThemePalette p = palette;

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(p.dark ? ColorUtils.alpha(p.surfaceContainerHigh, 0.68f) : ColorUtils.alpha(0xFFFFFFFF, 0.50f));
        canvas.drawRoundRect(new RectF(inset, inset, w - inset, h - inset), radius, radius, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, 0.6f * density));
        paint.setColor(p.dark ? ColorUtils.alpha(p.onSurface, 0.06f) : ColorUtils.alpha(p.outline, 0.18f));
        canvas.drawRoundRect(new RectF(inset, inset, w - inset, h - inset), radius, radius, paint);
        paint.setStyle(Paint.Style.FILL);

        float cellW = (w - inset * 2f) / options.length;
        float selLeft = inset + cellW * selected;
        float selTop = 4.5f * density;
        float selBottom = h - 4.5f * density;
        float selR = Math.min((selBottom - selTop) / 2f, 14f * density);
        if (selected >= 0) {
            // soft shadow
            paint.setColor(ColorUtils.alpha(p.primary, 0.20f));
            canvas.drawRoundRect(new RectF(selLeft + 1.5f * density, selTop + 1.5f * density, selLeft + cellW - 1.5f * density, selBottom + 2f * density), selR, selR, paint);
            paint.setColor(p.primary);
            canvas.drawRoundRect(new RectF(selLeft + 1.5f * density, selTop, selLeft + cellW - 1.5f * density, selBottom), selR, selR, paint);
        }
        paint.setTextAlign(Paint.Align.CENTER);
        Paint.FontMetrics fm = paint.getFontMetrics();
        float baseSp = textSizeSp;
        for (int i = 0; i < options.length; i++) {
            boolean isSel = i == selected;
            paint.setTypeface(FontManager.get(getContext(), family, isSel ? 700 : 500));
            float sp = baseSp;
            paint.setTextSize(sp * density);
            float maxW = cellW - 8f * density;
            while (paint.measureText(options[i]) > maxW && sp > 8f) {
                sp -= 0.3f;
                paint.setTextSize(sp * density);
            }
            fm = paint.getFontMetrics();
            float baseline = h / 2f - (fm.ascent + fm.descent) / 2f;
            paint.setColor(isSel ? p.onPrimary : p.onSurfaceVariant);
            canvas.drawText(options[i], inset + cellW * (i + 0.5f), baseline, paint);
        }
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (!isEnabled() || options.length == 0) return false;
        float x = event.getX(), y = event.getY();
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            pressed = indexAt(x, y);
            if (pressed >= 0) { getParent().requestDisallowInterceptTouchEvent(true); return true; }
            return false;
        } else if (action == MotionEvent.ACTION_MOVE) {
            int idx = indexAt(x, y);
            if (idx != pressed) { pressed = idx; invalidate(); }
            return true;
        } else if (action == MotionEvent.ACTION_UP) {
            int idx = indexAt(x, y);
            int oldPressed = pressed;
            pressed = -1;
            if (idx >= 0 && idx == oldPressed) {
                performClick();
                setSelectedIndex(idx, true);
            }
            getParent().requestDisallowInterceptTouchEvent(false);
            invalidate();
            return true;
        } else if (action == MotionEvent.ACTION_CANCEL) {
            pressed = -1;
            invalidate();
            return true;
        }
        return super.onTouchEvent(event);
    }

    private int indexAt(float x, float y) {
        float inset = 2.2f * density;
        if (y < 0 || y > getHeight() || x < inset || x > getWidth() - inset) return -1;
        float cellW = (getWidth() - inset * 2f) / options.length;
        int idx = (int) ((x - inset) / cellW);
        return Math.max(0, Math.min(options.length - 1, idx));
    }

    @Override public boolean performClick() {
        return super.performClick();
    }
}
