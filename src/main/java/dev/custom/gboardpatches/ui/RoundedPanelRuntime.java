package dev.custom.gboardpatches.ui;

import android.content.Context;
import android.graphics.Outline;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Build;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.ViewParent;
import java.lang.reflect.Method;
import java.util.WeakHashMap;

/**
 * Runtime controller for Rounded Keyboard Panel + Top Toolbar Clearance.
 *
 * Works across Gboard's style-sheet engine (ThemeFlags + StylePropertyManager) and
 * KeyboardHolder.onMeasure to:
 * 1. Enable customizable top/bottom corner radii (0-80 dp, converted to px) on the keyboard panel.
 * 2. Enforce a true hardware-clippable ViewOutlineProvider + setClipToOutline(true) on the
 *    .keyboard-base-area.keyboard-outline container so opaque child views (such as
 *    .keyboard-header-area / .keyboard-body-area) never protrude as flat edges past the curved
 *    corners, and update both outline and background GradientDrawable live on slider changes.
 * 3. Automatically raise the top toolbar inside KeyboardHolder proportionally to the top
 *    corner radius (plus optional manual extra height) so the curved top corners sit cleanly
 *    above toolbar icons instead of curving behind them.
 */
public final class RoundedPanelRuntime {

    private static final String MAIN_PANEL_SELECTOR = ".keyboard-base-area.keyboard-outline";
    private static final String BOTTOM_OUTLINE_SELECTOR =
        ".keyboard-body-area.keyboard-outline-bottom.clip-to-outline-for-old-android";

    public static final int MAX_RADIUS_DP = 80;
    public static final int MAX_EXTRA_TOP_DP = 48;

    // Fraction of top corner radius added as automatic top toolbar clearance (~11dp at 24dp, ~22dp at 48dp, ~29dp at 64dp).
    public static final float AUTO_CLEARANCE_RATIO = 0.45f;

    private static final WeakHashMap<View, Integer> ORIG_PADDING_TOP = new WeakHashMap<View, Integer>();

    private static final Method METHOD_GET_OUTLINE_PROVIDER;
    private static final Method METHOD_SET_OUTLINE_PROVIDER;
    private static final Method METHOD_SET_CLIP_TO_OUTLINE;
    private static final Method METHOD_INVALIDATE_OUTLINE;
    private static final Method METHOD_GET_WRAPPED_DRAWABLE;

    static {
        Method getOp = null;
        Method setOp = null;
        Method setClip = null;
        Method invOp = null;
        Method getWrapped = null;
        try {
            getOp = View.class.getMethod("getOutlineProvider");
            setOp = View.class.getMethod("setOutlineProvider", ViewOutlineProvider.class);
            setClip = View.class.getMethod("setClipToOutline", boolean.class);
            invOp = View.class.getMethod("invalidateOutline");
        } catch (Throwable ignored) {}
        try {
            Class<?> dw = Class.forName("android.graphics.drawable.DrawableWrapper");
            getWrapped = dw.getMethod("getDrawable");
        } catch (Throwable ignored) {}
        METHOD_GET_OUTLINE_PROVIDER = getOp;
        METHOD_SET_OUTLINE_PROVIDER = setOp;
        METHOD_SET_CLIP_TO_OUTLINE = setClip;
        METHOD_INVALIDATE_OUTLINE = invOp;
        METHOD_GET_WRAPPED_DRAWABLE = getWrapped;
    }

    private static volatile long lastPrefCheckMs = 0L;
    private static volatile boolean cachedEnabled = true;
    private static volatile int cachedTopRadiusDp = 24;
    private static volatile int cachedBottomRadiusDp = 0;
    private static volatile boolean cachedAutoClearance = true;
    private static volatile int cachedExtraTopDp = 0;

    private RoundedPanelRuntime() {}

    public static void invalidateCache() {
        lastPrefCheckMs = 0L;
    }

    private static Context resolveContext(Context hint) {
        if (hint != null) {
            GlideTrailPreferences.rememberContext(hint);
            return hint;
        }
        return GlideTrailPreferences.resolveProcessContext();
    }

    private static void refreshPrefsIfNeeded(Context ctx) {
        long now = SystemClock.uptimeMillis();
        if (lastPrefCheckMs != 0L && (now - lastPrefCheckMs) < 500L) {
            return;
        }
        ctx = resolveContext(ctx);
        if (ctx == null) return;
        lastPrefCheckMs = now;
        try {
            cachedEnabled = GlideTrailPreferences.getPrefBoolean(
                ctx, GlideTrailPreferences.PREF_ROUNDED_ENABLED, true);
            cachedTopRadiusDp = clamp(
                GlideTrailPreferences.getPrefInt(ctx, GlideTrailPreferences.PREF_ROUNDED_TOP_DP, 24),
                0, MAX_RADIUS_DP);
            cachedBottomRadiusDp = clamp(
                GlideTrailPreferences.getPrefInt(ctx, GlideTrailPreferences.PREF_ROUNDED_BOTTOM_DP, 0),
                0, MAX_RADIUS_DP);
            cachedAutoClearance = GlideTrailPreferences.getPrefBoolean(
                ctx, GlideTrailPreferences.PREF_ROUNDED_AUTO_CLEARANCE, true);
            cachedExtraTopDp = clamp(
                GlideTrailPreferences.getPrefInt(ctx, GlideTrailPreferences.PREF_ROUNDED_EXTRA_TOP_DP, 0),
                0, MAX_EXTRA_TOP_DP);
        } catch (Throwable ignored) {}
    }

    /**
     * Hooked onto ThemeFlags rounded-keyboard admission method (Context)Z.
     * Ensures Gboard builds the rounded outline style applier whenever our rounding is enabled.
     */
    public static boolean applyThemeAdmission(boolean stockResult) {
        if (stockResult) return true;
        try {
            refreshPrefsIfNeeded(null);
            return cachedEnabled && (cachedTopRadiusDp > 0 || cachedBottomRadiusDp > 0);
        } catch (Throwable ignored) {
            return stockResult;
        }
    }

    /**
     * Hooked onto StylePropertyManager.b(String selector, List ancestors)List.
     * Returns pixel radii [topLeftPx, topRightPx, bottomRightPx, bottomLeftPx] when active
     * (matching Gboard's Radii(FFFF) px units), or null to preserve stock radii.
     */
    public static float[] resolveEffectiveRadiiPx(String selector) {
        try {
            if (!MAIN_PANEL_SELECTOR.equals(selector) && !BOTTOM_OUTLINE_SELECTOR.equals(selector)) {
                return null;
            }
            Context ctx = resolveContext(null);
            refreshPrefsIfNeeded(ctx);
            if (!cachedEnabled) {
                return null;
            }
            float topDp = (float) cachedTopRadiusDp;
            float bottomDp = (float) cachedBottomRadiusDp;
            if (BOTTOM_OUTLINE_SELECTOR.equals(selector)) {
                topDp = 0.0f;
            }
            float topPx = dpToPxFloat(ctx, topDp);
            float bottomPx = dpToPxFloat(ctx, bottomDp);
            return new float[] { topPx, topPx, bottomPx, bottomPx };
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static float dpToPxFloat(Context ctx, float dp) {
        if (dp <= 0.0f) return 0.0f;
        try {
            if (ctx != null && ctx.getResources() != null) {
                DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
                if (dm != null) {
                    return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dp, dm);
                }
            }
        } catch (Throwable ignored) {}
        return dp * 3.0f;
    }

    /**
     * Computes total extra top toolbar clearance in dp (auto from top radius + manual extra).
     */
    public static int computeTotalClearanceDp(boolean roundedEnabled, int topRadiusDp, boolean autoClearance, int extraTopDp) {
        int total = clamp(extraTopDp, 0, MAX_EXTRA_TOP_DP);
        if (roundedEnabled && autoClearance && topRadiusDp > 0) {
            total += Math.round(clamp(topRadiusDp, 0, MAX_RADIUS_DP) * AUTO_CLEARANCE_RATIO);
        }
        return total;
    }

    /**
     * Hooked onto KeyboardHolder.onMeasure(II)V right before super.onMeasure.
     * 1. Enforces true hardware clip-to-outline + live rounded background on the outer
     *    .keyboard-base-area.keyboard-outline FrameLayout so child views (.keyboard-header-area,
     *    .keyboard-body-area, top divider) never poke out as straight edges past the curved corners.
     * 2. Pads KeyboardHolder's top so toolbar icons sit comfortably below the corner arc.
     */
    public static void applyTopToolbarClearance(View keyboardHolder) {
        if (keyboardHolder == null) return;
        try {
            Context ctx = keyboardHolder.getContext();
            if (ctx != null) {
                GlideTrailPreferences.rememberContext(ctx);
            }
            View outlineContainer = findRoundedOutlineContainer(keyboardHolder);
            if (outlineContainer == null) {
                return;
            }
            refreshPrefsIfNeeded(ctx);

            // 1. Hardware clip-to-outline + live corner radius sync on .keyboard-base-area.keyboard-outline
            applyLiveOutlineAndBackground(outlineContainer, ctx);

            // 2. Top toolbar clearance padding on KeyboardHolder
            Integer origTopObj;
            synchronized (ORIG_PADDING_TOP) {
                origTopObj = ORIG_PADDING_TOP.get(keyboardHolder);
                if (origTopObj == null) {
                    origTopObj = keyboardHolder.getPaddingTop();
                    ORIG_PADDING_TOP.put(keyboardHolder, origTopObj);
                }
            }
            int origTop = origTopObj;

            int clearanceDp = computeTotalClearanceDp(
                cachedEnabled, cachedTopRadiusDp, cachedAutoClearance, cachedExtraTopDp);
            int targetTop = origTop + Math.round(dpToPxFloat(ctx, clearanceDp));

            if (keyboardHolder.getPaddingTop() != targetTop) {
                keyboardHolder.setPadding(
                    keyboardHolder.getPaddingLeft(),
                    targetTop,
                    keyboardHolder.getPaddingRight(),
                    keyboardHolder.getPaddingBottom()
                );
            }
        } catch (Throwable ignored) {}
    }

    /**
     * Applies a hardware-clippable RoundRect/Path ViewOutlineProvider + setClipToOutline(true)
     * and keeps the container's background GradientDrawable corner radii live-synced.
     */
    private static void applyLiveOutlineAndBackground(View outlineContainer, Context ctx) {
        if (METHOD_GET_OUTLINE_PROVIDER == null || METHOD_SET_OUTLINE_PROVIDER == null
            || METHOD_SET_CLIP_TO_OUTLINE == null || METHOD_INVALIDATE_OUTLINE == null) {
            return;
        }
        try {
            boolean enabled = cachedEnabled;
            float topPxF = enabled ? dpToPxFloat(ctx, cachedTopRadiusDp) : 0.0f;
            float bottomPxF = enabled ? dpToPxFloat(ctx, cachedBottomRadiusDp) : 0.0f;
            int topPx = Math.round(topPxF);
            int bottomPx = Math.round(bottomPxF);
            boolean shouldClip = enabled && (topPx > 0 || bottomPx > 0);

            Object currentProvider = METHOD_GET_OUTLINE_PROVIDER.invoke(outlineContainer);
            Drawable bg = outlineContainer.getBackground();
            int bgHash = (bg != null) ? System.identityHashCode(bg) : 0;

            if (shouldClip) {
                if (currentProvider instanceof EncarnianOutlineProvider) {
                    EncarnianOutlineProvider p = (EncarnianOutlineProvider) currentProvider;
                    boolean changed = !p.active || p.topPx != topPx || p.bottomPx != bottomPx;
                    boolean bgChanged = (p.lastBgHash != bgHash);
                    if (changed || bgChanged) {
                        p.active = true;
                        p.topPx = topPx;
                        p.bottomPx = bottomPx;
                        p.lastBgHash = bgHash;
                        updateBackgroundGradientDrawable(bg, topPxF, bottomPxF, 0);
                        METHOD_SET_CLIP_TO_OUTLINE.invoke(outlineContainer, Boolean.TRUE);
                        METHOD_INVALIDATE_OUTLINE.invoke(outlineContainer);
                        outlineContainer.invalidate();
                    }
                } else {
                    EncarnianOutlineProvider p = new EncarnianOutlineProvider(true, topPx, bottomPx, bgHash);
                    updateBackgroundGradientDrawable(bg, topPxF, bottomPxF, 0);
                    METHOD_SET_OUTLINE_PROVIDER.invoke(outlineContainer, p);
                    METHOD_SET_CLIP_TO_OUTLINE.invoke(outlineContainer, Boolean.TRUE);
                    METHOD_INVALIDATE_OUTLINE.invoke(outlineContainer);
                    outlineContainer.invalidate();
                }
            } else if (currentProvider instanceof EncarnianOutlineProvider) {
                updateBackgroundGradientDrawable(bg, 0.0f, 0.0f, 0);
                METHOD_SET_OUTLINE_PROVIDER.invoke(outlineContainer, ViewOutlineProvider.BACKGROUND);
                METHOD_SET_CLIP_TO_OUTLINE.invoke(outlineContainer, Boolean.FALSE);
                METHOD_INVALIDATE_OUTLINE.invoke(outlineContainer);
                outlineContainer.invalidate();
            }
        } catch (Throwable ignored) {}
    }

    private static void updateBackgroundGradientDrawable(Drawable drawable, float topPx, float bottomPx, int depth) {
        if (drawable == null || depth > 3) return;
        try {
            if (drawable instanceof GradientDrawable) {
                GradientDrawable gd = (GradientDrawable) drawable;
                gd.mutate();
                gd.setCornerRadii(new float[] {
                    topPx, topPx,
                    topPx, topPx,
                    bottomPx, bottomPx,
                    bottomPx, bottomPx
                });
                return;
            }
            if (drawable instanceof LayerDrawable) {
                LayerDrawable ld = (LayerDrawable) drawable;
                int count = ld.getNumberOfLayers();
                for (int i = 0; i < count; i++) {
                    updateBackgroundGradientDrawable(ld.getDrawable(i), topPx, bottomPx, depth + 1);
                }
                return;
            }
            if (METHOD_GET_WRAPPED_DRAWABLE != null && METHOD_GET_WRAPPED_DRAWABLE.getDeclaringClass().isInstance(drawable)) {
                Object inner = METHOD_GET_WRAPPED_DRAWABLE.invoke(drawable);
                if (inner instanceof Drawable && inner != drawable) {
                    updateBackgroundGradientDrawable((Drawable) inner, topPx, bottomPx, depth + 1);
                }
            }
        } catch (Throwable ignored) {}
    }

    /**
     * Hardware-clippable ViewOutlineProvider for the main keyboard panel.
     *
     * Key trick for top-only (or bottom-only) rounding: Android's Outline.setRoundRect()
     * is guaranteed to support hardware setClipToOutline(true) on every Android version/OEM
     * (including ColorOS), whereas GradientDrawable's asymmetric Path outline often fails to
     * clip child views. Extending the sharp side past the view bounds by +r gives a razor-sharp
     * square edge on that side and a true anti-aliased circular clip on the rounded side!
     */
    private static final class EncarnianOutlineProvider extends ViewOutlineProvider {
        volatile boolean active;
        volatile int topPx;
        volatile int bottomPx;
        volatile int lastBgHash;

        EncarnianOutlineProvider(boolean active, int topPx, int bottomPx, int lastBgHash) {
            this.active = active;
            this.topPx = topPx;
            this.bottomPx = bottomPx;
            this.lastBgHash = lastBgHash;
        }

        @Override
        public void getOutline(View view, Outline outline) {
            int w = view.getWidth();
            int h = view.getHeight();
            if (w <= 0 || h <= 0) return;

            int t = active ? topPx : 0;
            int b = active ? bottomPx : 0;
            if (t <= 0 && b <= 0) {
                outline.setRect(0, 0, w, h);
                return;
            }

            // Case 1: Top corners only (most common) -> pure RoundRect extended below view bottom
            if (t > 0 && b <= 0) {
                int r = Math.min(t, Math.min(w / 2, h));
                outline.setRoundRect(0, 0, w, h + r, (float) r);
                return;
            }

            // Case 2: Bottom corners only -> pure RoundRect extended above view top
            if (t <= 0 && b > 0) {
                int r = Math.min(b, Math.min(w / 2, h));
                outline.setRoundRect(0, -r, w, h, (float) r);
                return;
            }

            // Case 3: Equal top and bottom radii -> pure RoundRect
            if (t == b) {
                int r = Math.min(t, Math.min(w, h) / 2);
                outline.setRoundRect(0, 0, w, h, (float) r);
                return;
            }

            // Case 4: Distinct non-zero top and bottom radii
            float maxHalfW = w * 0.5f;
            float tf = Math.min((float) t, maxHalfW);
            float bf = Math.min((float) b, maxHalfW);
            if (tf + bf > (float) h) {
                float scale = (float) h / (tf + bf);
                tf *= scale;
                bf *= scale;
            }
            if (Build.VERSION.SDK_INT >= 30) {
                Path path = new Path();
                path.addRoundRect(
                    new RectF(0.0f, 0.0f, (float) w, (float) h),
                    new float[] { tf, tf, tf, tf, bf, bf, bf, bf },
                    Path.Direction.CW
                );
                outline.setPath(path);
            } else {
                outline.setRoundRect(0, 0, w, h, Math.max(tf, bf));
            }
        }
    }

    /**
     * Locates the main docked rounded panel container (whose FrameLayout carries
     * android:tag=".keyboard-base-area.keyboard-outline"), returning null for floating,
     * one-handed, and superinsert holders which have no keyboard-outline tag.
     */
    private static View findRoundedOutlineContainer(View view) {
        ViewParent p = view.getParent();
        int depth = 0;
        while (p instanceof View && depth < 5) {
            View v = (View) p;
            Object tag = v.getTag();
            if (tag instanceof String) {
                String s = (String) tag;
                if (s.contains("keyboard-outline")) {
                    return v;
                }
            }
            p = p.getParent();
            depth++;
        }
        return null;
    }

    private static int clamp(int val, int min, int max) {
        if (val < min) return min;
        if (val > max) return max;
        return val;
    }
}
