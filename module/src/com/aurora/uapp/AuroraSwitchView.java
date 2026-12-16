package com.aurora.uapp;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

/** Material-You style toggle with a springy thumb and fully controlled colors. */
public class AuroraSwitchView extends View {
    public interface OnCheckedChangeListener { void onCheckedChanged(boolean checked); }

    private boolean checked;
    private float progress;
    private ThemePalette palette;
    private OnCheckedChangeListener listener;
    private ValueAnimator animator;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final float density;

    public AuroraSwitchView(Context context) {
        super(context);
        density = context.getResources().getDisplayMetrics().density;
        setClickable(true);
        setFocusable(true);
    }

    public void setPalette(ThemePalette p) {
        palette = p;
        invalidate();
    }

    public boolean isChecked() { return checked; }

    public void setChecked(boolean value) {
        setChecked(value, false);
    }

    public void setChecked(boolean value, boolean animate) {
        if (checked == value && !animate) {
            progress = value ? 1f : 0f;
            updateDescription();
            invalidate();
            return;
        }
        if (checked == value) return;
        checked = value;
        updateDescription();
        if (animator != null) animator.cancel();
        if (!animate) {
            progress = checked ? 1f : 0f;
            invalidate();
            return;
        }
        animator = ValueAnimator.ofFloat(progress, checked ? 1f : 0f);
        animator.setDuration(190);
        animator.setInterpolator(new DecelerateInterpolator(1.6f));
        animator.addUpdateListener(a -> {
            progress = (float) a.getAnimatedValue();
            invalidate();
        });
        animator.start();
    }

    public void setOnCheckedChangeListener(OnCheckedChangeListener l) {
        listener = l;
    }

    private void updateDescription() {
        setContentDescription(checked ? "Activado" : "Desactivado");
    }

    @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = Math.round(48 * density);
        int h = Math.round(30 * density);
        setMeasuredDimension(resolveSize(w, widthMeasureSpec), resolveSize(h, heightMeasureSpec));
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (palette == null) return;
        float w = getWidth(), h = getHeight();
        float trackH = 28 * density;
        float trackW = 48 * density;
        float left = (w - trackW) / 2f;
        float top = (h - trackH) / 2f;
        rect.set(left, top, left + trackW, top + trackH);
        float t = ColorUtils.clamp(progress, 0f, 1f);

        int offTrack = palette.dark ? ColorUtils.alpha(palette.onSurface, 0.20f) : ColorUtils.alpha(palette.onSurface, 0.16f);
        int trackColor = ColorUtils.mix(offTrack, palette.primary, t);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(trackColor);
        float radius = trackH / 2f;
        canvas.drawRoundRect(rect, radius, radius, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, 0.8f * density));
        paint.setColor(ColorUtils.mix(ColorUtils.alpha(palette.onSurface, 0.14f), ColorUtils.alpha(palette.onPrimary, 0.10f), t));
        canvas.drawRoundRect(rect, radius, radius, paint);
        paint.setStyle(Paint.Style.FILL);

        float thumbR = 10.5f * density;
        float startX = rect.left + radius;
        float endX = rect.right - radius;
        float cx = ColorUtils.lerp(startX, endX, t);
        float cy = rect.centerY();
        // subtle thumb shadow
        paint.setColor(ColorUtils.alpha(0xFF000000, 0.18f));
        canvas.drawCircle(cx, cy + 1.2f * density, thumbR + 0.8f * density, paint);
        int thumbOff = palette.dark ? palette.onSurfaceVariant : palette.surface;
        int thumbColor = ColorUtils.mix(thumbOff, palette.onPrimary, t);
        paint.setColor(thumbColor);
        canvas.drawCircle(cx, cy, thumbR, paint);
        // tiny highlight
        paint.setColor(ColorUtils.alpha(0xFFFFFFFF, 0.20f));
        canvas.drawCircle(cx - thumbR * 0.28f, cy - thumbR * 0.32f, thumbR * 0.34f, paint);
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (!isEnabled()) return false;
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            paint.setAlpha(255);
            return true;
        }
        if (action == MotionEvent.ACTION_UP) {
            float slop = 24 * density;
            if (event.getX() >= -slop && event.getX() <= getWidth() + slop && event.getY() >= -slop && event.getY() <= getHeight() + slop) {
                performClick();
                setChecked(!checked, true);
                if (listener != null) listener.onCheckedChanged(checked);
            }
            return true;
        }
        if (action == MotionEvent.ACTION_CANCEL) return true;
        return super.onTouchEvent(event);
    }

    @Override public boolean performClick() {
        return super.performClick();
    }
}
