package dev.custom.gboardpatches.ui;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;

/**
 * Composite background Drawable for Encarnian Frosted & Liquid Glass.
 *
 * Extends {@link LayerDrawable} so Android's internal {@code BackgroundBlurDrawable} (layer 0)
 * receives native Callback, visibility, state, and bounds propagation from the View hierarchy
 * (required for SurfaceFlinger / RenderEngine live behind-window blur on Android 12-16 & ColorOS).
 *
 * In Liquid Glass mode, renders three cached, zero-allocation optical refraction layers on top
 * of the live blurred surface:
 * 1. Curved top meniscus refraction glow hugging the rounded top arch.
 * 2. Soft upper glass sheen + subtle bottom bounce for curved lens depth.
 * 3. Crisp directional specular rim stroke along the exact rounded contour.
 */
public final class LiquidGlassDrawable extends LayerDrawable {

    private final Drawable blurLayer;
    private final Drawable themeLayer;
    private final float density;
    private Runnable blurFailureCallback;

    private boolean blurDisabled = false;
    private boolean liquidMode = true;
    private int bgOpacityAlpha = 115;   // 0..255
    private int sheenIntensity = 65;    // 0..100
    private int customTintColor = 0;    // 0 = use themeLayer, else 0xFFRRGGBB
    private boolean lightSurface = false;
    private float topRadiusPx = 0.0f;
    private float bottomRadiusPx = 0.0f;

    // Cached geometry & paints (rebuilt only when dimensions or visual config change)
    private int cachedW = -1;
    private int cachedH = -1;
    private boolean geometryDirty = true;

    private final Path clipPath = new Path();
    private final Path rimPath = new Path();
    private final RectF tempRect = new RectF();

    private final Paint tintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint meniscusPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint lightContrastPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public static LiquidGlassDrawable create(Drawable blurLayer, Drawable themeLayer, float density) {
        Drawable[] layers;
        if (blurLayer != null && themeLayer != null) {
            layers = new Drawable[] { blurLayer, themeLayer };
        } else if (blurLayer != null) {
            layers = new Drawable[] { blurLayer };
        } else if (themeLayer != null) {
            layers = new Drawable[] { themeLayer };
        } else {
            layers = new Drawable[0];
        }
        return new LiquidGlassDrawable(layers, blurLayer, themeLayer, density);
    }

    private LiquidGlassDrawable(Drawable[] layers, Drawable blurLayer, Drawable themeLayer, float density) {
        super(layers);
        this.blurLayer = blurLayer;
        this.themeLayer = themeLayer;
        this.density = (density > 0.0f) ? density : 3.0f;

        tintPaint.setStyle(Paint.Style.FILL);
        sheenPaint.setStyle(Paint.Style.FILL);
        meniscusPaint.setStyle(Paint.Style.FILL);

        rimPaint.setStyle(Paint.Style.STROKE);
        rimPaint.setStrokeCap(Paint.Cap.ROUND);
        rimPaint.setStrokeJoin(Paint.Join.ROUND);

        lightContrastPaint.setStyle(Paint.Style.STROKE);
        lightContrastPaint.setStrokeCap(Paint.Cap.ROUND);
        lightContrastPaint.setStrokeJoin(Paint.Join.ROUND);
    }

    public Drawable getBlurLayer() {
        return blurLayer;
    }

    public Drawable getThemeLayer() {
        return themeLayer;
    }

    public void setBlurFailureCallback(Runnable callback) {
        this.blurFailureCallback = callback;
    }

    public boolean configure(
        boolean liquidMode,
        int bgOpacityAlpha,
        int sheenIntensity,
        int customTintColor,
        boolean lightSurface,
        float topRadiusPx,
        float bottomRadiusPx
    ) {
        int clampedAlpha = clamp(bgOpacityAlpha, 0, 255);
        int clampedSheen = clamp(sheenIntensity, 0, 100);
        float clampedTop = Math.max(0.0f, topRadiusPx);
        float clampedBottom = Math.max(0.0f, bottomRadiusPx);

        boolean changed =
            this.liquidMode != liquidMode
                || this.bgOpacityAlpha != clampedAlpha
                || this.sheenIntensity != clampedSheen
                || this.customTintColor != customTintColor
                || this.lightSurface != lightSurface
                || Math.abs(this.topRadiusPx - clampedTop) > 0.5f
                || Math.abs(this.bottomRadiusPx - clampedBottom) > 0.5f;

        this.liquidMode = liquidMode;
        this.bgOpacityAlpha = clampedAlpha;
        this.sheenIntensity = clampedSheen;
        this.customTintColor = customTintColor;
        this.lightSurface = lightSurface;
        this.topRadiusPx = clampedTop;
        this.bottomRadiusPx = clampedBottom;

        if (changed) {
            geometryDirty = true;
            if (themeLayer != null) {
                try {
                    themeLayer.setAlpha(customTintColor != 0 ? 0 : clampedAlpha);
                } catch (Throwable ignored) {}
            }
            invalidateSelf();
        }
        return changed;
    }

    @Override
    protected void onBoundsChange(Rect bounds) {
        super.onBoundsChange(bounds);
        geometryDirty = true;
    }

    @Override
    public void draw(Canvas canvas) {
        if (canvas == null) return;
        Rect bounds = getBounds();
        int w = bounds.width();
        int h = bounds.height();
        if (w <= 0 || h <= 0) return;

        if (geometryDirty || w != cachedW || h != cachedH) {
            rebuildGeometry(bounds.left, bounds.top, w, h);
        }

        // 1. Live behind-window Gaussian blur layer (guarded against ROM draw failures)
        if (blurLayer != null && !blurDisabled) {
            try {
                blurLayer.setBounds(bounds);
                blurLayer.draw(canvas);
            } catch (Throwable t) {
                blurDisabled = true;
                Runnable cb = blurFailureCallback;
                if (cb != null) {
                    try {
                        cb.run();
                    } catch (Throwable ignored) {}
                }
            }
        }

        // 2. Translucent keyboard surface (either custom Glass Tint or Gboard theme background)
        if (customTintColor != 0) {
            if (bgOpacityAlpha > 0) {
                canvas.drawPath(clipPath, tintPaint);
            }
        } else if (themeLayer != null && bgOpacityAlpha > 0) {
            try {
                themeLayer.setAlpha(bgOpacityAlpha);
                themeLayer.setBounds(bounds);
                themeLayer.draw(canvas);
            } catch (Throwable ignored) {}
        }

        // 3. Liquid Glass optical refraction layers
        if (liquidMode && sheenIntensity > 0) {
            int save = canvas.save();
            try {
                canvas.clipPath(clipPath);
                // 3a. Soft upper glass sheen + bottom bounce
                canvas.drawRect(bounds, sheenPaint);
                // 3b. Curved top meniscus refraction glow
                canvas.drawRect(bounds, meniscusPaint);
                // 3c. Optional subtle dark edge definition on light glass
                if (lightSurface) {
                    canvas.drawPath(rimPath, lightContrastPaint);
                }
                // 3d. Crisp directional specular glass rim
                canvas.drawPath(rimPath, rimPaint);
            } catch (Throwable ignored) {
            } finally {
                canvas.restoreToCount(save);
            }
        }
    }

    private void rebuildGeometry(int left, int top, int w, int h) {
        cachedW = w;
        cachedH = h;
        geometryDirty = false;

        float maxHalfW = w * 0.5f;
        float tr = Math.min(topRadiusPx, maxHalfW);
        float br = Math.min(bottomRadiusPx, maxHalfW);
        if (tr + br > (float) h && (tr + br) > 0.0f) {
            float scale = (float) h / (tr + br);
            tr *= scale;
            br *= scale;
        }

        float[] radii = new float[] { tr, tr, tr, tr, br, br, br, br };
        clipPath.reset();
        tempRect.set(left, top, left + w, top + h);
        clipPath.addRoundRect(tempRect, radii, Path.Direction.CW);

        float strokeW = Math.max(1.5f, density * 1.35f);
        float inset = strokeW * 0.5f;
        float rimTr = Math.max(0.0f, tr - inset);
        float rimBr = Math.max(0.0f, br - inset);
        float[] rimRadii = new float[] { rimTr, rimTr, rimTr, rimTr, rimBr, rimBr, rimBr, rimBr };
        rimPath.reset();
        tempRect.set(left + inset, top + inset, left + w - inset, top + h - inset);
        rimPath.addRoundRect(tempRect, rimRadii, Path.Direction.CW);

        // Custom glass tint fill
        if (customTintColor != 0) {
            int rgb = customTintColor & 0x00FFFFFF;
            tintPaint.setColor((bgOpacityAlpha << 24) | rgb);
        }

        float s = sheenIntensity / 100.0f;
        int highlightRgb = lightSurface ? 0x00FFFFFF : 0x00F2F7FF;

        // Upper glass sheen + whisper bottom ambient bounce
        int sheenTopA = clamp(Math.round((lightSurface ? 56.0f : 34.0f) * s), 0, 255);
        int sheenMidA = clamp(Math.round((lightSurface ? 18.0f : 10.0f) * s), 0, 255);
        int sheenBotA = clamp(Math.round((lightSurface ? 22.0f : 14.0f) * s), 0, 255);
        sheenPaint.setShader(new LinearGradient(
            left, top,
            left, top + h,
            new int[] {
                (sheenTopA << 24) | highlightRgb,
                (sheenMidA << 24) | highlightRgb,
                0x00FFFFFF,
                0x00FFFFFF,
                (sheenBotA << 24) | highlightRgb
            },
            new float[] { 0.0f, 0.16f, 0.44f, 0.88f, 1.0f },
            Shader.TileMode.CLAMP
        ));

        // Top meniscus refraction glow (tight luminous band under top curved edge)
        float meniscusHeight = Math.min(h * 0.24f, Math.max(density * 14.0f, tr * 0.45f));
        int menTopA = clamp(Math.round((lightSurface ? 82.0f : 52.0f) * s), 0, 255);
        int menMidA = clamp(Math.round((lightSurface ? 26.0f : 16.0f) * s), 0, 255);
        meniscusPaint.setShader(new LinearGradient(
            left, top,
            left, top + Math.max(1.0f, meniscusHeight),
            new int[] {
                (menTopA << 24) | 0x00FFFFFF,
                (menMidA << 24) | highlightRgb,
                0x00FFFFFF
            },
            new float[] { 0.0f, 0.38f, 1.0f },
            Shader.TileMode.CLAMP
        ));

        // Directional specular rim stroke along exact rounded contour
        rimPaint.setStrokeWidth(strokeW);
        int rimTopA = clamp(Math.round((lightSurface ? 215.0f : 155.0f) * s), 0, 255);
        int rimSideA = clamp(Math.round((lightSurface ? 95.0f : 56.0f) * s), 0, 255);
        int rimLowA = clamp(Math.round((lightSurface ? 36.0f : 22.0f) * s), 0, 255);
        int rimBotA = (br > 1.0f) ? clamp(Math.round((lightSurface ? 75.0f : 44.0f) * s), 0, 255) : 0;
        rimPaint.setShader(new LinearGradient(
            left, top,
            left, top + h,
            new int[] {
                (rimTopA << 24) | 0x00FFFFFF,
                (rimSideA << 24) | highlightRgb,
                (rimLowA << 24) | highlightRgb,
                (rimBotA << 24) | highlightRgb
            },
            new float[] { 0.0f, 0.20f, 0.72f, 1.0f },
            Shader.TileMode.CLAMP
        ));

        // Subtle outer contrast hairline on light glass so the white specular rim stays sharp
        lightContrastPaint.setStrokeWidth(strokeW + density * 0.8f);
        int contrastA = clamp(Math.round(28.0f * s), 0, 255);
        lightContrastPaint.setColor((contrastA << 24));
    }

    private static int clamp(int v, int min, int max) {
        if (v < min) return min;
        if (v > max) return max;
        return v;
    }
}
