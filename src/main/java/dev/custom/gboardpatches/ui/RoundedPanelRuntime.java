package dev.custom.gboardpatches.ui;

import android.content.Context;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewParent;
import java.util.WeakHashMap;

/**
 * Runtime controller for Rounded Keyboard Panel + Top Toolbar Clearance.
 *
 * Works across Gboard's style-sheet engine (ThemeFlags + StylePropertyManager) and
 * KeyboardHolder.onMeasure to:
 * 1. Enable customizable top/bottom corner radii (0-48 dp, converted to px for Gboard's Radii)
 *    on the keyboard panel.
 * 2. Automatically raise the top toolbar inside KeyboardHolder proportionally to the top
 *    corner radius (plus optional manual extra height) so the curved top corners sit cleanly
 *    above toolbar icons instead of curving behind them.
 */
public final class RoundedPanelRuntime {

    private static final String MAIN_PANEL_SELECTOR = ".keyboard-base-area.keyboard-outline";
    private static final String BOTTOM_OUTLINE_SELECTOR =
        ".keyboard-body-area.keyboard-outline-bottom.clip-to-outline-for-old-android";

    // Fraction of top corner radius added as automatic top toolbar clearance (~11dp at 24dp, ~14dp at 32dp).
    public static final float AUTO_CLEARANCE_RATIO = 0.45f;

    private static final WeakHashMap<View, Integer> ORIG_PADDING_TOP = new WeakHashMap<View, Integer>();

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
                GlideTrailPreferences.getPrefInt(ctx, GlideTrailPreferences.PREF_ROUNDED_TOP_DP, 24), 0, 48);
            cachedBottomRadiusDp = clamp(
                GlideTrailPreferences.getPrefInt(ctx, GlideTrailPreferences.PREF_ROUNDED_BOTTOM_DP, 0), 0, 48);
            cachedAutoClearance = GlideTrailPreferences.getPrefBoolean(
                ctx, GlideTrailPreferences.PREF_ROUNDED_AUTO_CLEARANCE, true);
            cachedExtraTopDp = clamp(
                GlideTrailPreferences.getPrefInt(ctx, GlideTrailPreferences.PREF_ROUNDED_EXTRA_TOP_DP, 0), 0, 32);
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
        int total = clamp(extraTopDp, 0, 32);
        if (roundedEnabled && autoClearance && topRadiusDp > 0) {
            total += Math.round(clamp(topRadiusDp, 0, 48) * AUTO_CLEARANCE_RATIO);
        }
        return total;
    }

    /**
     * Hooked onto KeyboardHolder.onMeasure(II)V right before super.onMeasure.
     * Pads KeyboardHolder's top so the rounded outer panel background stretches seamlessly up
     * while toolbar icons (and any second toolbar row) sit comfortably below the corner arc.
     */
    public static void applyTopToolbarClearance(View keyboardHolder) {
        if (keyboardHolder == null) return;
        try {
            Context ctx = keyboardHolder.getContext();
            if (ctx != null) {
                GlideTrailPreferences.rememberContext(ctx);
            }
            if (!isInsideRoundedOutlinePanel(keyboardHolder)) {
                return;
            }
            refreshPrefsIfNeeded(ctx);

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
     * Matches only the main docked rounded panel (whose ancestor FrameLayout carries
     * android:tag=".keyboard-base-area.keyboard-outline"), excluding floating, one-handed,
     * and superinsert holders which have no keyboard-outline tag.
     */
    private static boolean isInsideRoundedOutlinePanel(View view) {
        ViewParent p = view.getParent();
        int depth = 0;
        while (p instanceof View && depth < 5) {
            Object tag = ((View) p).getTag();
            if (tag instanceof String) {
                String s = (String) tag;
                if (s.contains("keyboard-outline")) {
                    return true;
                }
            }
            p = p.getParent();
            depth++;
        }
        return false;
    }

    private static int clamp(int val, int min, int max) {
        if (val < min) return min;
        if (val > max) return max;
        return val;
    }
}
