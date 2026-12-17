package dev.custom.gboardpatches.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import java.lang.reflect.Method;
import java.util.List;
import java.util.WeakHashMap;

/**
 * Runtime controller for Encarnian Custom Keyboard Colors.
 *
 * Works at two coordinated layers:
 * 1. Native Gboard style-sheet engine ({@code StylePropertyManager.b(String, List)List}):
 *    Provides press-aware {@link ColorStateList} overrides for background/key surfaces and
 *    key text/icons so Gboard builds native drawables with zero theme or Frosted Glass conflicts.
 * 2. Live cached-view sync (via coalesced {@code View.post()} from {@code KeyboardHolder.onMeasure}):
 *    Immediately reflects color picker changes on already-inflated keyboard views (including
 *    right inside "Try keyboard") without requiring a theme switch or Gboard force-stop.
 */
public final class CustomColorsRuntime {

    private static volatile int sConfigGeneration = 1;
    private static volatile long sLastPrefCheckMs = 0L;

    private static volatile boolean sEnabled = false;
    private static volatile int sColorBg = 0;
    private static volatile int sColorHeader = 0;
    private static volatile int sColorKey = 0;
    private static volatile int sColorModifier = 0;
    private static volatile int sColorSpacebar = 0;
    private static volatile int sColorAction = 0;
    private static volatile int sColorText = 0;
    private static volatile int sColorActionText = 0;

    private static final WeakHashMap<View, Boolean> PENDING_LIVE = new WeakHashMap<View, Boolean>();
    private static final WeakHashMap<View, Integer> LAST_LIVE_GEN = new WeakHashMap<View, Integer>();
    private static final Method METHOD_DRAWABLE_WRAPPER_GET;

    static {
        Method gw = null;
        try {
            Class<?> dw = Class.forName("android.graphics.drawable.DrawableWrapper");
            gw = dw.getMethod("getDrawable");
        } catch (Throwable ignored) {}
        METHOD_DRAWABLE_WRAPPER_GET = gw;
    }

    private CustomColorsRuntime() {}

    public static void invalidateCache() {
        sLastPrefCheckMs = 0L;
        sConfigGeneration++;
    }

    private static void refreshPrefsIfNeeded(Context ctx) {
        long now = SystemClock.uptimeMillis();
        if (sLastPrefCheckMs != 0L && (now - sLastPrefCheckMs) < 400L) {
            return;
        }
        if (ctx != null) {
            GlideTrailPreferences.rememberContext(ctx);
        } else {
            ctx = GlideTrailPreferences.resolveProcessContext();
        }
        if (ctx == null) return;
        sLastPrefCheckMs = now;
        try {
            boolean en = GlideTrailPreferences.getPrefBoolean(ctx, GlideTrailPreferences.PREF_COLORS_ENABLED, false);
            int bg = GlideTrailPreferences.getPrefInt(ctx, GlideTrailPreferences.PREF_COLOR_BG, 0);
            int hdr = GlideTrailPreferences.getPrefInt(ctx, GlideTrailPreferences.PREF_COLOR_HEADER, 0);
            int key = GlideTrailPreferences.getPrefInt(ctx, GlideTrailPreferences.PREF_COLOR_KEY, 0);
            int mod = GlideTrailPreferences.getPrefInt(ctx, GlideTrailPreferences.PREF_COLOR_MODIFIER, 0);
            int spc = GlideTrailPreferences.getPrefInt(ctx, GlideTrailPreferences.PREF_COLOR_SPACEBAR, 0);
            int act = GlideTrailPreferences.getPrefInt(ctx, GlideTrailPreferences.PREF_COLOR_ACTION, 0);
            int txt = GlideTrailPreferences.getPrefInt(ctx, GlideTrailPreferences.PREF_COLOR_TEXT, 0);
            int actTxt = GlideTrailPreferences.getPrefInt(ctx, GlideTrailPreferences.PREF_COLOR_ACTION_TEXT, 0);

            if (en != sEnabled || bg != sColorBg || hdr != sColorHeader || key != sColorKey
                || mod != sColorModifier || spc != sColorSpacebar || act != sColorAction
                || txt != sColorText || actTxt != sColorActionText) {
                sEnabled = en;
                sColorBg = bg;
                sColorHeader = hdr;
                sColorKey = key;
                sColorModifier = mod;
                sColorSpacebar = spc;
                sColorAction = act;
                sColorText = txt;
                sColorActionText = actTxt;
                sConfigGeneration++;
            }
        } catch (Throwable ignored) {}
    }

    public static boolean hasSeparateHeaderColor(Context ctx) {
        try {
            refreshPrefsIfNeeded(ctx);
            return sEnabled && sColorHeader != 0 && sColorHeader != sColorBg;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static int getEffectiveBackgroundColor(Context ctx) {
        try {
            refreshPrefsIfNeeded(ctx);
            return sEnabled ? sColorBg : 0;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    /**
     * Hooked from StylePropertyManager.b(String selector, List ancestors)List.
     *
     * @return {@code ColorStateList[2]} where {@code [0]} is background override (or null)
     *         and {@code [1]} is foreground/text/icon override (or null), or {@code null} when
     *         no override applies to this selector.
     */
    public static ColorStateList[] resolveColorOverrides(String selector, List<?> ancestors) {
        try {
            if (selector == null || selector.length() == 0) return null;
            refreshPrefsIfNeeded(null);
            if (!sEnabled) return null;
            if (sColorBg == 0 && sColorHeader == 0 && sColorKey == 0 && sColorModifier == 0
                && sColorSpacebar == 0 && sColorAction == 0 && sColorText == 0 && sColorActionText == 0) {
                return null;
            }

            boolean ancestorAction = hasAncestorToken(ancestors, ".for-action-key");
            boolean ancestorModifier = hasAncestorToken(ancestors, ".for-modifier-key")
                || hasAncestorToken(ancestors, ".for-capslock-key")
                || hasAncestorToken(ancestors, ".dark");

            int bg = resolveBgColor(selector, ancestorAction, ancestorModifier);
            int fg = resolveFgColor(selector, ancestorAction);

            if (bg == 0 && fg == 0) return null;

            ColorStateList bgCsl = null;
            if (bg != 0) {
                boolean isKey = selector.startsWith(".keytop")
                    || selector.startsWith(".space_bar")
                    || selector.startsWith(".background-icon.for-action-key");
                bgCsl = isKey ? makePressAwareColorStateList(bg) : ColorStateList.valueOf(bg);
            }
            ColorStateList fgCsl = (fg != 0) ? ColorStateList.valueOf(fg) : null;
            return new ColorStateList[] { bgCsl, fgCsl };
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static int resolveBgColor(String sel, boolean ancestorAction, boolean ancestorModifier) {
        // 1. Keyboard surfaces
        if (sel.equals(".keyboard-header-area") || sel.startsWith(".keyboard-header-area.") || sel.contains(".keyboard-header-area")) {
            return (sColorHeader != 0) ? sColorHeader : sColorBg;
        }
        if (sel.equals(".keyboard-base-area") || sel.startsWith(".keyboard-base-area.")
            || sel.equals(".keyboard-body-area") || sel.startsWith(".keyboard-body-area.")
            || sel.equals(".candidates-area") || sel.startsWith(".candidates-area.")
            || sel.equals(".navbar.for-expression-footer") || sel.startsWith(".navbar.for-expression-footer.")) {
            return sColorBg;
        }

        // 2. Action / Enter key background
        if (sel.equals(".background-icon.for-action-key") || sel.startsWith(".background-icon.for-action-key.")) {
            return sColorAction;
        }
        if (sel.startsWith(".keytop") && (sel.contains(".for-action-key") || ancestorAction)) {
            return sColorAction;
        }

        // 3. Spacebar
        if (sel.equals(".space_bar") || sel.startsWith(".space_bar.")
            || (sel.startsWith(".keytop") && sel.contains(".for-space-bar"))) {
            return (sColorSpacebar != 0) ? sColorSpacebar : sColorKey;
        }

        // 4. Modifier / function keys (Shift, Backspace, Symbols, CapsLock, Bottom row modifiers)
        if (sel.equals(".keytop") || sel.startsWith(".keytop.")) {
            if (sel.contains(".for-candidate-key")) {
                return 0;
            }
            boolean isMod = ancestorModifier
                || sel.contains(".dark")
                || sel.contains(".for-modifier-key")
                || sel.contains(".for-capslock-key")
                || sel.contains(".for-bottom-key")
                || sel.contains(".for-candidates-expansion-key");
            if (isMod) {
                return (sColorModifier != 0) ? sColorModifier : sColorKey;
            }
            return sColorKey;
        }

        return 0;
    }

    private static int resolveFgColor(String sel, boolean ancestorAction) {
        if (sel.equals(".label") || sel.startsWith(".label.")
            || sel.equals(".icon") || sel.startsWith(".icon.")) {
            if (sel.contains(".for-action-key") || ancestorAction) {
                return (sColorActionText != 0) ? sColorActionText : sColorText;
            }
            return sColorText;
        }
        return 0;
    }

    /**
     * Builds a 2-state ColorStateList with subtle brightness shift when pressed so custom key
     * colors retain crisp tactile press feedback even on themes without ripple layers.
     */
    private static ColorStateList makePressAwareColorStateList(int color) {
        float[] hsv = new float[3];
        Color.colorToHSV(color, hsv);
        if (hsv[2] > 0.55f) {
            hsv[2] = Math.max(0.0f, hsv[2] - 0.12f);
        } else {
            hsv[2] = Math.min(1.0f, hsv[2] + 0.14f);
        }
        int pressed = Color.HSVToColor(Color.alpha(color), hsv);
        return new ColorStateList(
            new int[][] {
                new int[] { android.R.attr.state_pressed },
                new int[0]
            },
            new int[] { pressed, color }
        );
    }

    private static boolean hasAncestorToken(List<?> ancestors, String token) {
        if (ancestors == null || ancestors.isEmpty()) return false;
        int n = ancestors.size();
        for (int i = 0; i < n; i++) {
            Object item = ancestors.get(i);
            if (item instanceof String && ((String) item).contains(token)) {
                return true;
            }
        }
        return false;
    }

    // =========================================================================
    // Live View-Tree Color Sync (so Try Keyboard updates immediately on color pick)
    // =========================================================================

    /**
     * Hooked onto KeyboardHolder.onMeasure(II)V — strictly READ-ONLY during onMeasure().
     * Only schedules a coalesced View.post() pass when custom colors are enabled and
     * configuration generation has changed since this container was last painted.
     */
    public static void onKeyboardMeasure(final View keyboardHolder) {
        if (keyboardHolder == null) return;
        try {
            final Context ctx = keyboardHolder.getContext();
            refreshPrefsIfNeeded(ctx);
            if (!sEnabled) return;

            final View root = RoundedPanelRuntime.findRoundedOutlineContainer(keyboardHolder);
            final View targetRoot = (root != null) ? root : keyboardHolder;
            final int gen = sConfigGeneration;

            synchronized (LAST_LIVE_GEN) {
                Integer prev = LAST_LIVE_GEN.get(targetRoot);
                if (prev != null && prev == gen) {
                    return;
                }
            }

            synchronized (PENDING_LIVE) {
                if (Boolean.TRUE.equals(PENDING_LIVE.get(targetRoot))) {
                    return;
                }
                PENDING_LIVE.put(targetRoot, Boolean.TRUE);
            }

            boolean posted = false;
            try {
                posted = targetRoot.post(new Runnable() {
                    @Override
                    public void run() {
                        synchronized (PENDING_LIVE) {
                            PENDING_LIVE.remove(targetRoot);
                        }
                        try {
                            refreshPrefsIfNeeded(ctx);
                            synchronized (LAST_LIVE_GEN) {
                                LAST_LIVE_GEN.put(targetRoot, sConfigGeneration);
                            }
                            if (sEnabled) {
                                applyLiveRecursive(targetRoot, false, false, 0);
                            }
                        } catch (Throwable ignored) {}
                    }
                });
            } catch (Throwable ignored) {}
            if (!posted) {
                synchronized (PENDING_LIVE) {
                    PENDING_LIVE.remove(targetRoot);
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void applyLiveRecursive(View view, boolean ancestorAction, boolean ancestorModifier, int depth) {
        if (view == null || depth > 14) return;
        boolean curAction = ancestorAction;
        boolean curMod = ancestorModifier;

        Object tagObj = view.getTag();
        if (tagObj instanceof String) {
            String tag = (String) tagObj;
            if (tag.contains(".for-action-key")) curAction = true;
            if (tag.contains(".for-modifier-key") || tag.contains(".for-capslock-key") || tag.contains(".dark")) {
                curMod = true;
            }

            int bgColor = resolveBgColor(tag, curAction, curMod);
            if (bgColor != 0) {
                tintBackgroundDrawable(view.getBackground(), bgColor, 0);
            }

            int fgColor = resolveFgColor(tag, curAction);
            if (fgColor != 0) {
                if (view instanceof TextView) {
                    try {
                        ((TextView) view).setTextColor(fgColor);
                    } catch (Throwable ignored) {}
                } else if (view instanceof ImageView) {
                    try {
                        ((ImageView) view).setColorFilter(fgColor, PorterDuff.Mode.SRC_IN);
                    } catch (Throwable ignored) {}
                }
            }
        }

        if (view instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) view;
            int count = vg.getChildCount();
            for (int i = 0; i < count; i++) {
                applyLiveRecursive(vg.getChildAt(i), curAction, curMod, depth + 1);
            }
        }
    }

    private static void tintBackgroundDrawable(Drawable drawable, int color, int depth) {
        if (drawable == null || depth > 4) return;
        try {
            if (drawable.getClass().getName().contains("ThemeBlurBackground")) {
                return;
            }
            if (drawable instanceof LiquidGlassDrawable) {
                tintBackgroundDrawable(((LiquidGlassDrawable) drawable).getThemeLayer(), color, depth + 1);
                return;
            }
            if (drawable instanceof LiquidGlassKeyDrawable) {
                tintBackgroundDrawable(((LiquidGlassKeyDrawable) drawable).getBaseDrawable(), color, depth + 1);
                return;
            }
            if (drawable instanceof GradientDrawable) {
                GradientDrawable gd = (GradientDrawable) drawable;
                gd.mutate();
                gd.setColor(color);
                return;
            }
            if (drawable instanceof ColorDrawable) {
                ColorDrawable cd = (ColorDrawable) drawable;
                cd.mutate();
                cd.setColor(color);
                return;
            }
            if (drawable instanceof LayerDrawable) {
                LayerDrawable ld = (LayerDrawable) drawable;
                Drawable bg = ld.findDrawableByLayerId(android.R.id.background);
                if (bg != null && bg != drawable) {
                    tintBackgroundDrawable(bg, color, depth + 1);
                    return;
                }
                int count = ld.getNumberOfLayers();
                for (int i = 0; i < count; i++) {
                    Drawable child = ld.getDrawable(i);
                    if (child != null && child != drawable) {
                        tintBackgroundDrawable(child, color, depth + 1);
                    }
                }
                return;
            }
            if (METHOD_DRAWABLE_WRAPPER_GET != null && METHOD_DRAWABLE_WRAPPER_GET.getDeclaringClass().isInstance(drawable)) {
                Object inner = METHOD_DRAWABLE_WRAPPER_GET.invoke(drawable);
                if (inner instanceof Drawable && inner != drawable) {
                    tintBackgroundDrawable((Drawable) inner, color, depth + 1);
                }
            }
        } catch (Throwable ignored) {}
    }
}
