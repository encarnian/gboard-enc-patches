package dev.custom.gboardpatches.ui;

import android.app.Dialog;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.inputmethodservice.InputMethodService;
import android.os.Build;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.WeakHashMap;

/**
 * Runtime controller for Encarnian Frosted & Liquid Glass.
 *
 * Provides real-time behind-keyboard Gaussian blur on Android 12+ (API 31+, including ColorOS)
 * using {@code ViewRootImpl.createBackgroundBlurDrawable()} (with safe fallback to
 * {@code Window.setBackgroundBlurRadius()}), unified seamless surface opacity across the
 * rounded keyboard panel, per-key opacity, and optional Liquid Glass optical refraction layers
 * (curved specular rim, top meniscus glow, surface sheen, and Liquid Glass keycaps).
 *
 * Behind-window IME blur architecture inspired by jasonwu1994/Gboard-patches (GPLv3).
 */
public final class FrostedGlassRuntime {

    public static final int STYLE_LIQUID_GLASS = 0;
    public static final int STYLE_CLASSIC_FROSTED = 1;

    private static final int MAX_BLUR_RADIUS_PX = 120;

    // Coalescing & state tracking (WeakHashMaps prevent any View/Drawable/Window memory leaks)
    private static final WeakHashMap<View, Boolean> PENDING_REFRESH = new WeakHashMap<View, Boolean>();
    private static final WeakHashMap<View, Integer> LAST_APPLIED_GEN = new WeakHashMap<View, Integer>();
    private static final WeakHashMap<View, Long> LAST_APPLIED_TIME = new WeakHashMap<View, Long>();
    private static final WeakHashMap<View, Object> LAST_BLUR_TOKEN = new WeakHashMap<View, Object>();
    private static final WeakHashMap<Drawable, Integer> ORIG_DRAWABLE_ALPHA = new WeakHashMap<Drawable, Integer>();
    private static final WeakHashMap<Window, Drawable> ORIG_WINDOW_BG = new WeakHashMap<Window, Drawable>();
    private static final WeakHashMap<Window, Boolean> WINDOW_BLUR_ACTIVE = new WeakHashMap<Window, Boolean>();

    private static volatile WeakReference<Window> sLastWindow = new WeakReference<Window>(null);
    private static volatile boolean sLocalBlurBlacklisted = false;

    // Cached preferences & generation counter
    private static volatile int sConfigGeneration = 1;
    private static volatile long sLastPrefCheckMs = 0L;
    private static volatile boolean sEnabled = true;
    private static volatile int sStyle = STYLE_LIQUID_GLASS;
    private static volatile int sBlurStrength = 50;    // 0..100
    private static volatile int sBgOpacity = 45;       // 0..100
    private static volatile int sKeyOpacity = 60;      // 0..100
    private static volatile int sSheenIntensity = 65;  // 0..100
    private static volatile boolean sGlassKeycaps = true;
    private static volatile int sTintColor = 0;        // 0 = theme auto

    // Reflection caches for API 21+/31+ framework methods (zero compile-time stubs needed)
    private static final Method METHOD_IS_CROSS_WINDOW_BLUR_ENABLED;
    private static final Method METHOD_GET_VIEW_ROOT_IMPL;
    private static final Method METHOD_SET_WINDOW_BLUR_RADIUS;
    private static final Method METHOD_DRAWABLE_GET_ALPHA;
    private static final Method METHOD_DRAWABLE_WRAPPER_GET;

    static {
        Method crossBlur = null;
        Method viewRoot = null;
        Method winBlur = null;
        Method getAlpha = null;
        Method getWrapped = null;
        try {
            crossBlur = WindowManager.class.getMethod("isCrossWindowBlurEnabled");
        } catch (Throwable ignored) {}
        try {
            viewRoot = View.class.getMethod("getViewRootImpl");
        } catch (Throwable ignored) {}
        try {
            winBlur = Window.class.getMethod("setBackgroundBlurRadius", int.class);
        } catch (Throwable ignored) {}
        try {
            getAlpha = Drawable.class.getMethod("getAlpha");
        } catch (Throwable ignored) {}
        try {
            Class<?> dw = Class.forName("android.graphics.drawable.DrawableWrapper");
            getWrapped = dw.getMethod("getDrawable");
        } catch (Throwable ignored) {}
        METHOD_IS_CROSS_WINDOW_BLUR_ENABLED = crossBlur;
        METHOD_GET_VIEW_ROOT_IMPL = viewRoot;
        METHOD_SET_WINDOW_BLUR_RADIUS = winBlur;
        METHOD_DRAWABLE_GET_ALPHA = getAlpha;
        METHOD_DRAWABLE_WRAPPER_GET = getWrapped;
    }

    private FrostedGlassRuntime() {}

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
            boolean en = GlideTrailPreferences.getPrefBoolean(ctx, GlideTrailPreferences.PREF_GLASS_ENABLED, true);
            int st = clamp(GlideTrailPreferences.getPrefInt(ctx, GlideTrailPreferences.PREF_GLASS_STYLE, STYLE_LIQUID_GLASS), 0, 1);
            int blur = clamp(GlideTrailPreferences.getPrefInt(ctx, GlideTrailPreferences.PREF_GLASS_BLUR_STRENGTH, 50), 0, 100);
            int bgOp = clamp(GlideTrailPreferences.getPrefInt(ctx, GlideTrailPreferences.PREF_GLASS_BG_OPACITY, 45), 0, 100);
            int keyOp = clamp(GlideTrailPreferences.getPrefInt(ctx, GlideTrailPreferences.PREF_GLASS_KEY_OPACITY, 60), 0, 100);
            int sheen = clamp(GlideTrailPreferences.getPrefInt(ctx, GlideTrailPreferences.PREF_GLASS_SHEEN, 65), 0, 100);
            boolean keycaps = GlideTrailPreferences.getPrefBoolean(ctx, GlideTrailPreferences.PREF_GLASS_KEYCAPS, true);
            int tint = GlideTrailPreferences.getPrefInt(ctx, GlideTrailPreferences.PREF_GLASS_TINT_COLOR, 0);

            if (en != sEnabled || st != sStyle || blur != sBlurStrength || bgOp != sBgOpacity
                || keyOp != sKeyOpacity || sheen != sSheenIntensity || keycaps != sGlassKeycaps || tint != sTintColor) {
                sEnabled = en;
                sStyle = st;
                sBlurStrength = blur;
                sBgOpacity = bgOp;
                sKeyOpacity = keyOp;
                sSheenIntensity = sheen;
                sGlassKeycaps = keycaps;
                sTintColor = tint;
                sConfigGeneration++;
            }
        } catch (Throwable ignored) {}
    }

    // =========================================================================
    // InputMethodService Lifecycle Hooks (unobfuscated Android SDK overrides)
    // =========================================================================

    public static void onConfigureWindow(Object serviceObj, Window window) {
        try {
            if (serviceObj instanceof Context) {
                GlideTrailPreferences.rememberContext((Context) serviceObj);
            }
            if (window != null) {
                sLastWindow = new WeakReference<Window>(window);
                scheduleDecorRefresh(window, (serviceObj instanceof Context) ? (Context) serviceObj : null, 0L);
            }
        } catch (Throwable ignored) {}
    }

    public static void onInputViewStarted(Object serviceObj) {
        try {
            Window window = extractWindow(serviceObj);
            Context ctx = (serviceObj instanceof Context) ? (Context) serviceObj : null;
            if (ctx != null) GlideTrailPreferences.rememberContext(ctx);
            if (window != null) {
                sLastWindow = new WeakReference<Window>(window);
                scheduleDecorRefresh(window, ctx, 0L);
                scheduleDecorRefresh(window, ctx, 80L);
            }
        } catch (Throwable ignored) {}
    }

    public static void onWindowShown(Object serviceObj) {
        try {
            Window window = extractWindow(serviceObj);
            Context ctx = (serviceObj instanceof Context) ? (Context) serviceObj : null;
            if (ctx != null) GlideTrailPreferences.rememberContext(ctx);
            if (window != null) {
                sLastWindow = new WeakReference<Window>(window);
                scheduleDecorRefresh(window, ctx, 0L);
                scheduleDecorRefresh(window, ctx, 60L);
            }
        } catch (Throwable ignored) {}
    }

    public static void onWindowHidden(Object serviceObj) {
        try {
            Window window = extractWindow(serviceObj);
            if (window != null) {
                sLastWindow = new WeakReference<Window>(window);
            }
        } catch (Throwable ignored) {}
    }

    /**
     * Hooked onto KeyboardHolder.onMeasure(II)V — strictly READ-ONLY during onMeasure().
     * Schedules a coalesced View.post() glass refresh when configuration changed or periodic
     * view-tree re-sync is needed (e.g. layout switch, emoji panel, or first attach).
     */
    public static void onKeyboardMeasure(final View keyboardHolder) {
        if (keyboardHolder == null) return;
        try {
            final Context ctx = keyboardHolder.getContext();
            refreshPrefsIfNeeded(ctx);
            final View outlineContainer = RoundedPanelRuntime.findRoundedOutlineContainer(keyboardHolder);
            if (outlineContainer == null) return;

            // Quick dirty check so steady-state typing does zero allocations and zero posts
            long now = SystemClock.uptimeMillis();
            int gen = sConfigGeneration;
            boolean needsSync = false;

            synchronized (LAST_APPLIED_GEN) {
                Integer prevGen = LAST_APPLIED_GEN.get(outlineContainer);
                Long prevTime = LAST_APPLIED_TIME.get(outlineContainer);
                if (prevGen == null || prevGen != gen) {
                    needsSync = true;
                } else if (sEnabled && !(outlineContainer.getBackground() instanceof LiquidGlassDrawable)) {
                    needsSync = true;
                } else if (!sEnabled && (outlineContainer.getBackground() instanceof LiquidGlassDrawable)) {
                    needsSync = true;
                } else if (sEnabled && (prevTime == null || (now - prevTime) > 350L)) {
                    // Periodic lightweight re-sync catches newly inflated key/header views after layout switch
                    needsSync = true;
                }
            }

            if (!needsSync) return;

            scheduleRootRefresh(outlineContainer, ctx);
        } catch (Throwable ignored) {}
    }

    private static void scheduleDecorRefresh(final Window window, final Context ctx, long delayMs) {
        if (window == null) return;
        try {
            final View decor = window.getDecorView();
            if (decor == null) return;
            Runnable task = new Runnable() {
                @Override
                public void run() {
                    try {
                        View root = findOutlineContainerDownward(decor, 0);
                        if (root != null) {
                            applyGlassToRoot(root, window, ctx != null ? ctx : root.getContext());
                        }
                    } catch (Throwable ignored) {}
                }
            };
            if (delayMs > 0L) {
                decor.postDelayed(task, delayMs);
            } else {
                decor.post(task);
            }
        } catch (Throwable ignored) {}
    }

    private static void scheduleRootRefresh(final View outlineContainer, final Context ctx) {
        synchronized (PENDING_REFRESH) {
            if (Boolean.TRUE.equals(PENDING_REFRESH.get(outlineContainer))) {
                return;
            }
            PENDING_REFRESH.put(outlineContainer, Boolean.TRUE);
        }

        boolean posted = false;
        try {
            posted = outlineContainer.post(new Runnable() {
                @Override
                public void run() {
                    synchronized (PENDING_REFRESH) {
                        PENDING_REFRESH.remove(outlineContainer);
                    }
                    try {
                        Window win = resolveWindowForView(outlineContainer);
                        applyGlassToRoot(outlineContainer, win, ctx != null ? ctx : outlineContainer.getContext());
                    } catch (Throwable ignored) {}
                }
            });
        } catch (Throwable ignored) {}
        if (!posted) {
            synchronized (PENDING_REFRESH) {
                PENDING_REFRESH.remove(outlineContainer);
            }
        }
    }

    // =========================================================================
    // Core Glass Application & Restoration
    // =========================================================================

    private static void applyGlassToRoot(final View root, final Window window, final Context ctx) {
        if (root == null || ctx == null) return;
        refreshPrefsIfNeeded(ctx);

        // Coexistence guard: if Jason's Frosted Glass ThemeBlurBackground is active, back off cleanly
        Drawable currentBg = root.getBackground();
        if (currentBg != null && currentBg.getClass().getName().contains("ThemeBlurBackground")) {
            return;
        }

        synchronized (LAST_APPLIED_GEN) {
            LAST_APPLIED_GEN.put(root, sConfigGeneration);
            LAST_APPLIED_TIME.put(root, SystemClock.uptimeMillis());
        }

        if (!sEnabled) {
            restoreRoot(root, window);
            return;
        }

        final boolean liquidMode = (sStyle == STYLE_LIQUID_GLASS);
        final int blurRadiusPx = Math.round((sBlurStrength / 100.0f) * MAX_BLUR_RADIUS_PX);
        final int bgOpacityAlpha = Math.round(sBgOpacity * 2.55f);
        final int keyOpacityAlpha = Math.round(sKeyOpacity * 2.55f);
        final int sheenIntensity = liquidMode ? sSheenIntensity : 0;
        final boolean applyKeycaps = liquidMode && sGlassKeycaps;
        final int tintColor = sTintColor;

        float density = 3.0f;
        try {
            DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
            if (dm != null && dm.density > 0.0f) density = dm.density;
        } catch (Throwable ignored) {}

        // Sync corner radii directly with RoundedPanelRuntime so blur + specular rim match 1:1
        float topR = RoundedPanelRuntime.getEffectiveTopRadiusPx(ctx);
        float bottomR = RoundedPanelRuntime.getEffectiveBottomRadiusPx(ctx);

        boolean lightSurface = isLightSurface(ctx, tintColor);
        boolean canHardwareBlur = (blurRadiusPx > 0) && canUseCrossWindowBlur(ctx);

        // 1. Setup / update LiquidGlassDrawable on .keyboard-base-area.keyboard-outline
        Object winToken = root.getWindowToken();
        boolean tokenChanged = false;
        synchronized (LAST_BLUR_TOKEN) {
            Object prevTok = LAST_BLUR_TOKEN.get(root);
            if (winToken != null && prevTok != winToken) {
                tokenChanged = true;
            }
        }

        LiquidGlassDrawable glassBg = (currentBg instanceof LiquidGlassDrawable)
            ? (LiquidGlassDrawable) currentBg
            : null;

        boolean needNewGlassBg = (glassBg == null);
        if (!needNewGlassBg) {
            boolean hasBlurLayer = (glassBg.getBlurLayer() != null);
            boolean wantLocalBlur = canHardwareBlur && !sLocalBlurBlacklisted && winToken != null;
            if (wantLocalBlur && (!hasBlurLayer || tokenChanged)) {
                needNewGlassBg = true;
            } else if (!wantLocalBlur && hasBlurLayer) {
                needNewGlassBg = true;
            }
        }

        boolean localBlurActive = false;
        if (needNewGlassBg) {
            Drawable origThemeBg = (glassBg != null) ? glassBg.getThemeLayer() : currentBg;
            if (origThemeBg != null) {
                recordOriginalAlpha(origThemeBg);
            }

            Drawable blurDrawable = null;
            if (canHardwareBlur && !sLocalBlurBlacklisted && winToken != null) {
                blurDrawable = createAndConfigureBlurDrawable(root, blurRadiusPx, topR, bottomR);
            }

            LiquidGlassDrawable newBg = LiquidGlassDrawable.create(blurDrawable, origThemeBg, density);
            newBg.setBlurFailureCallback(new Runnable() {
                @Override
                public void run() {
                    sLocalBlurBlacklisted = true;
                    sConfigGeneration++;
                    scheduleRootRefresh(root, ctx);
                }
            });
            newBg.configure(liquidMode, bgOpacityAlpha, sheenIntensity, tintColor, lightSurface, topR, bottomR);
            root.setBackground(newBg);
            glassBg = newBg;
            localBlurActive = (blurDrawable != null);
            if (winToken != null) {
                synchronized (LAST_BLUR_TOKEN) {
                    LAST_BLUR_TOKEN.put(root, winToken);
                }
            }
        } else {
            Drawable blurLayer = glassBg.getBlurLayer();
            if (blurLayer != null && canHardwareBlur) {
                configureBlurDrawable(blurLayer, blurRadiusPx, topR, bottomR);
                localBlurActive = true;
            }
            glassBg.configure(liquidMode, bgOpacityAlpha, sheenIntensity, tintColor, lightSurface, topR, bottomR);
        }

        // 2. Fallback to Window.setBackgroundBlurRadius() if local BackgroundBlurDrawable unavailable
        if (window != null) {
            if (canHardwareBlur && !localBlurActive) {
                applyWindowBlurFallback(window, blurRadiusPx, topR, bottomR);
            } else {
                clearWindowBlurFallback(window);
            }
        }

        // 3. Apply unified surface opacity + key opacity + Liquid Glass keycaps across children
        boolean separateHeaderColor = CustomColorsRuntime.hasSeparateHeaderColor(ctx);
        traverseAndStyleChildren(
            root,
            root,
            bgOpacityAlpha,
            keyOpacityAlpha,
            sheenIntensity,
            applyKeycaps,
            lightSurface,
            density,
            separateHeaderColor,
            0
        );
    }

    private static void restoreRoot(View root, Window window) {
        try {
            Drawable bg = root.getBackground();
            if (bg instanceof LiquidGlassDrawable) {
                Drawable orig = ((LiquidGlassDrawable) bg).getThemeLayer();
                if (orig != null) {
                    restoreOriginalAlpha(orig);
                }
                root.setBackground(orig);
            }
        } catch (Throwable ignored) {}

        if (window != null) {
            clearWindowBlurFallback(window);
        }
        traverseAndRestoreChildren(root, 0);
    }

    private static void traverseAndStyleChildren(
        View view,
        View root,
        int bgOpacityAlpha,
        int keyOpacityAlpha,
        int sheenIntensity,
        boolean applyKeycaps,
        boolean lightSurface,
        float density,
        boolean separateHeaderColor,
        int depth
    ) {
        if (view == null || depth > 14) return;
        if (view != root) {
            Object tagObj = view.getTag();
            if (tagObj instanceof String) {
                String tag = (String) tagObj;
                if (isSecondarySurfaceTag(tag)) {
                    // Eliminate double-alpha stacking seam! Unified glass canvas on root draws the backdrop,
                    // unless user explicitly configured a separate custom header color.
                    int targetAlpha = (separateHeaderColor && tag.contains(".keyboard-header-area"))
                        ? bgOpacityAlpha
                        : 0;
                    applyAlphaToViewBackground(view, targetAlpha);
                } else if (isKeyBackgroundTag(tag)) {
                    boolean circular = tag.contains(".background-icon.for-action-key")
                        || tag.contains(".background-icon.for-mic");
                    styleKeyView(view, keyOpacityAlpha, sheenIntensity, applyKeycaps, lightSurface, density, circular);
                }
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) view;
            int count = vg.getChildCount();
            for (int i = 0; i < count; i++) {
                traverseAndStyleChildren(
                    vg.getChildAt(i), root, bgOpacityAlpha, keyOpacityAlpha,
                    sheenIntensity, applyKeycaps, lightSurface, density, separateHeaderColor, depth + 1
                );
            }
        }
    }

    private static void traverseAndRestoreChildren(View view, int depth) {
        if (view == null || depth > 14) return;
        try {
            Drawable bg = view.getBackground();
            if (bg instanceof LiquidGlassKeyDrawable) {
                Drawable base = ((LiquidGlassKeyDrawable) bg).getBaseDrawable();
                restoreOriginalAlpha(base);
                view.setBackground(base);
            } else if (bg != null) {
                restoreOriginalAlpha(bg);
            }
        } catch (Throwable ignored) {}
        if (view instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) view;
            int count = vg.getChildCount();
            for (int i = 0; i < count; i++) {
                traverseAndRestoreChildren(vg.getChildAt(i), depth + 1);
            }
        }
    }

    private static void styleKeyView(
        View view,
        int keyOpacityAlpha,
        int sheenIntensity,
        boolean applyKeycaps,
        boolean lightSurface,
        float density,
        boolean circular
    ) {
        try {
            Drawable bg = view.getBackground();
            if (bg == null) return;

            if (bg instanceof LiquidGlassKeyDrawable) {
                LiquidGlassKeyDrawable keyGlass = (LiquidGlassKeyDrawable) bg;
                Drawable base = keyGlass.getBaseDrawable();
                if (applyKeycaps) {
                    applyAlphaToDrawable(base, keyOpacityAlpha);
                    keyGlass.configure(sheenIntensity, lightSurface);
                } else {
                    applyAlphaToDrawable(base, keyOpacityAlpha);
                    view.setBackground(base);
                }
            } else {
                applyAlphaToDrawable(bg, keyOpacityAlpha);
                if (applyKeycaps) {
                    LiquidGlassKeyDrawable wrapped = new LiquidGlassKeyDrawable(bg, density, circular);
                    wrapped.configure(sheenIntensity, lightSurface);
                    view.setBackground(wrapped);
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void applyAlphaToViewBackground(View view, int alpha) {
        try {
            Drawable bg = view.getBackground();
            if (bg == null) return;
            applyAlphaToDrawable(bg, alpha);
        } catch (Throwable ignored) {}
    }

    private static void applyAlphaToDrawable(Drawable drawable, int targetAlpha) {
        if (drawable == null) return;
        try {
            Drawable target = unwrapOpacityTarget(drawable, 0);
            if (target == null) return;
            recordOriginalAlpha(target);
            int cur = readDrawableAlpha(target);
            if (cur != targetAlpha) {
                target.setAlpha(targetAlpha);
            }
        } catch (Throwable ignored) {}
    }

    private static Drawable unwrapOpacityTarget(Drawable d, int depth) {
        if (d == null || depth > 4) return d;
        if (d instanceof LayerDrawable) {
            try {
                Drawable bg = ((LayerDrawable) d).findDrawableByLayerId(android.R.id.background);
                if (bg != null && bg != d) {
                    return unwrapOpacityTarget(bg, depth + 1);
                }
            } catch (Throwable ignored) {}
            return d;
        }
        if (METHOD_DRAWABLE_WRAPPER_GET != null && METHOD_DRAWABLE_WRAPPER_GET.getDeclaringClass().isInstance(d)) {
            try {
                Object inner = METHOD_DRAWABLE_WRAPPER_GET.invoke(d);
                if (inner instanceof Drawable && inner != d) {
                    return unwrapOpacityTarget((Drawable) inner, depth + 1);
                }
            } catch (Throwable ignored) {}
        }
        return d;
    }

    private static void recordOriginalAlpha(Drawable d) {
        if (d == null) return;
        synchronized (ORIG_DRAWABLE_ALPHA) {
            if (!ORIG_DRAWABLE_ALPHA.containsKey(d)) {
                ORIG_DRAWABLE_ALPHA.put(d, readDrawableAlpha(d));
            }
        }
    }

    private static void restoreOriginalAlpha(Drawable d) {
        if (d == null) return;
        Drawable target = unwrapOpacityTarget(d, 0);
        if (target == null) return;
        Integer orig;
        synchronized (ORIG_DRAWABLE_ALPHA) {
            orig = ORIG_DRAWABLE_ALPHA.remove(target);
        }
        if (orig != null) {
            try {
                target.setAlpha(orig);
            } catch (Throwable ignored) {}
        }
    }

    private static int readDrawableAlpha(Drawable d) {
        if (METHOD_DRAWABLE_GET_ALPHA != null) {
            try {
                Object res = METHOD_DRAWABLE_GET_ALPHA.invoke(d);
                if (res instanceof Integer) return (Integer) res;
            } catch (Throwable ignored) {}
        }
        return 255;
    }

    // =========================================================================
    // Android 12+ BackgroundBlurDrawable & Window Blur Reflection Helpers
    // =========================================================================

    private static boolean canUseCrossWindowBlur(Context ctx) {
        if (Build.VERSION.SDK_INT < 31 || ctx == null) return false;
        if (METHOD_IS_CROSS_WINDOW_BLUR_ENABLED == null) return true;
        try {
            Object wm = ctx.getSystemService(Context.WINDOW_SERVICE);
            if (wm != null) {
                Object res = METHOD_IS_CROSS_WINDOW_BLUR_ENABLED.invoke(wm);
                if (res instanceof Boolean) return (Boolean) res;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static Drawable createAndConfigureBlurDrawable(View view, int blurRadiusPx, float topR, float bottomR) {
        if (Build.VERSION.SDK_INT < 31 || METHOD_GET_VIEW_ROOT_IMPL == null || view == null) return null;
        try {
            Object viewRoot = METHOD_GET_VIEW_ROOT_IMPL.invoke(view);
            if (viewRoot == null) return null;
            Method createMethod = viewRoot.getClass().getMethod("createBackgroundBlurDrawable");
            Object obj = createMethod.invoke(viewRoot);
            if (!(obj instanceof Drawable)) return null;
            configureBlurDrawable(obj, blurRadiusPx, topR, bottomR);
            return (Drawable) obj;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void configureBlurDrawable(Object blurDrawable, int blurRadiusPx, float topR, float bottomR) {
        if (blurDrawable == null) return;
        Class<?> cls = blurDrawable.getClass();
        try {
            Method setBlur = cls.getMethod("setBlurRadius", int.class);
            setBlur.invoke(blurDrawable, Math.max(0, blurRadiusPx));
        } catch (Throwable ignored) {}
        try {
            Method setColor = cls.getMethod("setColor", int.class);
            setColor.invoke(blurDrawable, 0);
        } catch (Throwable ignored) {}
        boolean cornersSet = false;
        try {
            Method setCorners4 = cls.getMethod("setCornerRadius", float.class, float.class, float.class, float.class);
            setCorners4.invoke(blurDrawable, topR, topR, bottomR, bottomR);
            cornersSet = true;
        } catch (Throwable ignored) {}
        if (!cornersSet) {
            try {
                Method setCorner1 = cls.getMethod("setCornerRadius", float.class);
                setCorner1.invoke(blurDrawable, Math.max(topR, bottomR));
            } catch (Throwable ignored) {}
        }
    }

    private static void applyWindowBlurFallback(Window window, int blurRadiusPx, float topR, float bottomR) {
        if (Build.VERSION.SDK_INT < 31 || METHOD_SET_WINDOW_BLUR_RADIUS == null || window == null) return;
        try {
            synchronized (ORIG_WINDOW_BG) {
                if (!ORIG_WINDOW_BG.containsKey(window)) {
                    View decor = window.getDecorView();
                    ORIG_WINDOW_BG.put(window, decor != null ? decor.getBackground() : null);
                }
            }
            GradientDrawable mask = new GradientDrawable();
            mask.setColor(Color.TRANSPARENT);
            mask.setCornerRadii(new float[] { topR, topR, topR, topR, bottomR, bottomR, bottomR, bottomR });
            window.setBackgroundDrawable(mask);
            METHOD_SET_WINDOW_BLUR_RADIUS.invoke(window, Math.max(0, blurRadiusPx));
            synchronized (WINDOW_BLUR_ACTIVE) {
                WINDOW_BLUR_ACTIVE.put(window, Boolean.TRUE);
            }
        } catch (Throwable ignored) {}
    }

    private static void clearWindowBlurFallback(Window window) {
        if (window == null) return;
        boolean wasActive;
        synchronized (WINDOW_BLUR_ACTIVE) {
            wasActive = Boolean.TRUE.equals(WINDOW_BLUR_ACTIVE.remove(window));
        }
        if (!wasActive) return;
        try {
            if (METHOD_SET_WINDOW_BLUR_RADIUS != null) {
                METHOD_SET_WINDOW_BLUR_RADIUS.invoke(window, 0);
            }
        } catch (Throwable ignored) {}
        try {
            Drawable orig;
            synchronized (ORIG_WINDOW_BG) {
                orig = ORIG_WINDOW_BG.remove(window);
            }
            window.setBackgroundDrawable(orig != null ? orig : new ColorDrawable(Color.TRANSPARENT));
        } catch (Throwable ignored) {}
    }

    // =========================================================================
    // Selector & Context Helpers
    // =========================================================================

    private static boolean isSecondarySurfaceTag(String tag) {
        return tag.equals(".keyboard-header-area")
            || tag.startsWith(".keyboard-header-area.")
            || tag.contains(".keyboard-header-area")
            || tag.equals(".keyboard-body-area")
            || tag.startsWith(".keyboard-body-area.")
            || tag.equals(".candidates-area")
            || tag.startsWith(".candidates-area.")
            || tag.equals(".navbar.for-expression-footer")
            || tag.startsWith(".navbar.for-expression-footer.");
    }

    private static boolean isKeyBackgroundTag(String tag) {
        if (tag.contains(".for-candidate-key")) return false;
        return tag.equals(".keytop")
            || tag.startsWith(".keytop.")
            || tag.equals(".space_bar")
            || tag.startsWith(".space_bar.")
            || tag.equals(".background-icon.for-action-key")
            || tag.startsWith(".background-icon.for-action-key.")
            || tag.equals(".background-icon.for-mic")
            || tag.startsWith(".background-icon.for-mic.")
            || tag.contains(".access-point-item-background")
            || tag.contains(".bg-chip-item-suggestion")
            || tag.contains(".keyboard-clipboard-item");
    }

    private static boolean isLightSurface(Context ctx, int customTint) {
        if (customTint != 0) {
            float lum = (0.2126f * Color.red(customTint)
                + 0.7152f * Color.green(customTint)
                + 0.0722f * Color.blue(customTint)) / 255.0f;
            return lum > 0.58f;
        }
        int customBg = CustomColorsRuntime.getEffectiveBackgroundColor(ctx);
        if (customBg != 0) {
            float lum = (0.2126f * Color.red(customBg)
                + 0.7152f * Color.green(customBg)
                + 0.0722f * Color.blue(customBg)) / 255.0f;
            return lum > 0.58f;
        }
        try {
            int uiMode = ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
            return uiMode != Configuration.UI_MODE_NIGHT_YES;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static Window extractWindow(Object serviceObj) {
        if (serviceObj instanceof InputMethodService) {
            try {
                Dialog d = ((InputMethodService) serviceObj).getWindow();
                if (d != null) return d.getWindow();
            } catch (Throwable ignored) {}
        }
        return null;
    }

    private static Window resolveWindowForView(View view) {
        if (view != null) {
            Context c = view.getContext();
            int guard = 0;
            while (c != null && guard < 8) {
                if (c instanceof InputMethodService) {
                    Window w = extractWindow(c);
                    if (w != null) return w;
                }
                if (c instanceof ContextWrapper) {
                    Context base = ((ContextWrapper) c).getBaseContext();
                    if (base == c) break;
                    c = base;
                } else {
                    break;
                }
                guard++;
            }
        }
        return sLastWindow.get();
    }

    private static View findOutlineContainerDownward(View view, int depth) {
        if (view == null || depth > 8) return null;
        Object tag = view.getTag();
        if (tag instanceof String && ((String) tag).contains("keyboard-outline")) {
            return view;
        }
        if (view instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) view;
            int count = vg.getChildCount();
            for (int i = 0; i < count; i++) {
                View found = findOutlineContainerDownward(vg.getChildAt(i), depth + 1);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static int clamp(int v, int min, int max) {
        if (v < min) return min;
        if (v > max) return max;
        return v;
    }
}
