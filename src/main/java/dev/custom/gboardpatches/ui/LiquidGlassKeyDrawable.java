package dev.custom.gboardpatches.ui;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import java.lang.reflect.Method;

/**
 * Lightweight {@link LayerDrawable} wrapper for individual Gboard keycaps in Liquid Glass mode.
 *
 * Preserves Gboard's underlying key drawable, ripple animations, and state colors (layer 0),
 * while painting a delicate top-lit specular glass rim + subtle upper gloss sheen aligned to
 * each key's exact corner radius (rounded rectangle, pill, or circular action/mic key).
 */
public final class LiquidGlassKeyDrawable extends LayerDrawable {

    private static final Method METHOD_GET_CORNER_RADIUS;
    private static final Method METHOD_GET_CORNER_RADII;
    private static final Method METHOD_GET_WRAPPED;

    static {
        Method r1 = null;
        Method r2 = null;
        Method gw = null;
        try {
            r1 = GradientDrawable.class.getMethod("getCornerRadius");
        } catch (Throwable ignored) {}
        try {
            r2 = GradientDrawable.class.getMethod("getCornerRadii");
        } catch (Throwable ignored) {}
        try {
            Class<?> dw = Class.forName("android.graphics.drawable.DrawableWrapper");
            gw = dw.getMethod("getDrawable");
        } catch (Throwable ignored) {}
        METHOD_GET_CORNER_RADIUS = r1;
        METHOD_GET_CORNER_RADII = r2;
        METHOD_GET_WRAPPED = gw;
    }

    private final Drawable baseDrawable;
    private final float density;
    private final boolean circularHint;

    private int sheenIntensity = 65; // 0..100
    private boolean lightSurface = false;

    private int cachedW = -1;
    private int cachedH = -1;
    private boolean dirty = true;

    private final Path clipPath = new Path();
    private final Path rimPath = new Path();
    private final RectF tempRect = new RectF();
    private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public LiquidGlassKeyDrawable(Drawable baseDrawable, float density, boolean circularHint) {
        super(new Drawable[] { baseDrawable });
        this.baseDrawable = baseDrawable;
        this.density = (density > 0.0f) ? density : 3.0f;
        this.circularHint = circularHint;

        sheenPaint.setStyle(Paint.Style.FILL);
        rimPaint.setStyle(Paint.Style.STROKE);
        rimPaint.setStrokeCap(Paint.Cap.ROUND);
        rimPaint.setStrokeJoin(Paint.Join.ROUND);
    }

    public Drawable getBaseDrawable() {
        return baseDrawable;
    }

    public boolean configure(int sheenIntensity, boolean lightSurface) {
        int clamped = clamp(sheenIntensity, 0, 100);
        boolean changed = (this.sheenIntensity != clamped || this.lightSurface != lightSurface);
        this.sheenIntensity = clamped;
        this.lightSurface = lightSurface;
        if (changed) {
            dirty = true;
            invalidateSelf();
        }
        return changed;
    }

    @Override
    protected void onBoundsChange(Rect bounds) {
        super.onBoundsChange(bounds);
        dirty = true;
    }

    @Override
    public void draw(Canvas canvas) {
        if (canvas == null) return;
        try {
            super.draw(canvas);
        } catch (Throwable ignored) {
            return;
        }
        if (sheenIntensity <= 0) return;

        Rect b = getBounds();
        int w = b.width();
        int h = b.height();
        if (w <= 4 || h <= 4) return;

        if (dirty || w != cachedW || h != cachedH) {
            rebuild(b.left, b.top, w, h);
        }

        int save = canvas.save();
        try {
            canvas.clipPath(clipPath);
            canvas.drawRect(b, sheenPaint);
            canvas.drawPath(rimPath, rimPaint);
        } catch (Throwable ignored) {
        } finally {
            canvas.restoreToCount(save);
        }
    }

    private void rebuild(int left, int top, int w, int h) {
        cachedW = w;
        cachedH = h;
        dirty = false;

        // Account for any drawable padding/inset (e.g. Gboard InsetDrawable around keytops)
        Rect pad = new Rect();
        try {
            baseDrawable.getPadding(pad);
        } catch (Throwable ignored) {}
        // Only apply small outer margins; ignore large internal content paddings
        int padL = (pad.left > 0 && pad.left < w / 4) ? pad.left : 0;
        int padT = (pad.top > 0 && pad.top < h / 4) ? pad.top : 0;
        int padR = (pad.right > 0 && pad.right < w / 4) ? pad.right : 0;
        int padB = (pad.bottom > 0 && pad.bottom < h / 4) ? pad.bottom : 0;

        float l = left + padL;
        float t = top + padT;
        float r = left + w - padR;
        float b = top + h - padB;
        float ew = Math.max(1.0f, r - l);
        float eh = Math.max(1.0f, b - t);

        float[] radii = resolveKeyRadii(baseDrawable, ew, eh);
        clipPath.reset();
        tempRect.set(l, t, r, b);
        clipPath.addRoundRect(tempRect, radii, Path.Direction.CW);

        float strokeW = Math.max(1.0f, density * 0.9f);
        float inset = strokeW * 0.5f;
        float[] rimRadii = new float[8];
        for (int i = 0; i < 8; i++) {
            rimRadii[i] = Math.max(0.0f, radii[i] - inset);
        }
        rimPath.reset();
        tempRect.set(l + inset, t + inset, r - inset, b - inset);
        rimPath.addRoundRect(tempRect, rimRadii, Path.Direction.CW);

        float s = sheenIntensity / 100.0f;
        int topSheenA = clamp(Math.round((lightSurface ? 46.0f : 26.0f) * s), 0, 255);
        sheenPaint.setShader(new LinearGradient(
            l, t, l, t + eh * 0.55f,
            new int[] { (topSheenA << 24) | 0x00FFFFFF, 0x00FFFFFF },
            new float[] { 0.0f, 1.0f },
            Shader.TileMode.CLAMP
        ));

        rimPaint.setStrokeWidth(strokeW);
        int rimTopA = clamp(Math.round((lightSurface ? 165.0f : 110.0f) * s), 0, 255);
        int rimMidA = clamp(Math.round((lightSurface ? 58.0f : 32.0f) * s), 0, 255);
        int rimBotA = clamp(Math.round((lightSurface ? 32.0f : 22.0f) * s), 0, 255);
        rimPaint.setShader(new LinearGradient(
            l, t, l, b,
            new int[] {
                (rimTopA << 24) | 0x00FFFFFF,
                (rimMidA << 24) | 0x00FFFFFF,
                (rimBotA << 24) | 0x00FFFFFF
            },
            new float[] { 0.0f, 0.35f, 1.0f },
            Shader.TileMode.CLAMP
        ));
    }

    private float[] resolveKeyRadii(Drawable drawable, float w, float h) {
        float maxR = Math.min(w, h) * 0.5f;
        if (circularHint) {
            return new float[] { maxR, maxR, maxR, maxR, maxR, maxR, maxR, maxR };
        }
        GradientDrawable gd = findGradientDrawable(drawable, 0);
        if (gd != null) {
            if (METHOD_GET_CORNER_RADII != null) {
                try {
                    Object res = METHOD_GET_CORNER_RADII.invoke(gd);
                    if (res instanceof float[]) {
                        float[] arr = (float[]) res;
                        if (arr.length == 8) {
                            float[] copy = new float[8];
                            for (int i = 0; i < 8; i++) {
                                copy[i] = Math.min(Math.max(0.0f, arr[i]), maxR);
                            }
                            return copy;
                        }
                    }
                } catch (Throwable ignored) {}
            }
            if (METHOD_GET_CORNER_RADIUS != null) {
                try {
                    Object res = METHOD_GET_CORNER_RADIUS.invoke(gd);
                    if (res instanceof Float) {
                        float rad = Math.min(Math.max(0.0f, (Float) res), maxR);
                        if (rad > 0.5f) {
                            return new float[] { rad, rad, rad, rad, rad, rad, rad, rad };
                        }
                    }
                } catch (Throwable ignored) {}
            }
        }
        // Fallback: Material 3 Gboard pill/rounded keycap radius
        float fallback = Math.min(maxR, Math.max(density * 8.0f, h * 0.24f));
        return new float[] { fallback, fallback, fallback, fallback, fallback, fallback, fallback, fallback };
    }

    private static GradientDrawable findGradientDrawable(Drawable d, int depth) {
        if (d == null || depth > 4) return null;
        if (d instanceof GradientDrawable) return (GradientDrawable) d;
        if (d instanceof LayerDrawable) {
            LayerDrawable ld = (LayerDrawable) d;
            try {
                Drawable bgLayer = ld.findDrawableByLayerId(android.R.id.background);
                if (bgLayer != null && bgLayer != d) {
                    GradientDrawable gd = findGradientDrawable(bgLayer, depth + 1);
                    if (gd != null) return gd;
                }
            } catch (Throwable ignored) {}
            int count = ld.getNumberOfLayers();
            for (int i = 0; i < count; i++) {
                Drawable child = ld.getDrawable(i);
                if (child != null && child != d) {
                    GradientDrawable gd = findGradientDrawable(child, depth + 1);
                    if (gd != null) return gd;
                }
            }
        }
        if (METHOD_GET_WRAPPED != null && METHOD_GET_WRAPPED.getDeclaringClass().isInstance(d)) {
            try {
                Object inner = METHOD_GET_WRAPPED.invoke(d);
                if (inner instanceof Drawable && inner != d) {
                    return findGradientDrawable((Drawable) inner, depth + 1);
                }
            } catch (Throwable ignored) {}
        }
        return null;
    }

    private static int clamp(int v, int min, int max) {
        if (v < min) return min;
        if (v > max) return max;
        return v;
    }
}
