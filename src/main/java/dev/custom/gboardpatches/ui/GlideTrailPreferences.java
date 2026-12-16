package dev.custom.gboardpatches.ui;

import android.content.Context;
import android.content.SharedPreferences;
import android.preference.PreferenceManager;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Central preference bridge for Gboard Glide Trail and Backspace Repeat Haptics settings.
 * Obfuscated AndroidX Preference field/method names are populated dynamically at patch time
 * via {@link #initPatchBindings()}, ensuring resilience across Gboard releases.
 */
public class GlideTrailPreferences {

    // --- Glide Trail Preference Keys ---
    public static final String PREF_MASTER_ENABLED = "pref_key_glide_trail_custom_enabled";
    public static final String PREF_RAINBOW = "pref_key_glide_trail_rainbow";
    public static final String PREF_RAINBOW_SPEED = "pref_key_glide_trail_rainbow_speed";
    public static final String PREF_COLOR_WHEEL = "pref_key_glide_trail_color_wheel";
    public static final String PREF_CUSTOM_COLOR = "pref_key_glide_trail_custom_color";
    public static final String PREF_OPACITY = "pref_key_glide_trail_opacity";
    public static final String PREF_SPEED_MS = "pref_key_glide_trail_speed_ms";
    public static final String PREF_WIDTH_DP = "pref_key_glide_trail_width_dp";
    public static final String PREF_LENGTH_PTS = "pref_key_glide_trail_length_pts";

    // --- Backspace Repeat Haptics Preference Keys ---
    public static final String PREF_BACKSPACE_ENABLED = "pref_key_backspace_repeat_haptic";
    public static final String PREF_BACKSPACE_STYLE = "pref_key_backspace_repeat_haptic_style";
    public static final String PREF_BACKSPACE_STRENGTH_MS = "pref_key_backspace_repeat_haptic_strength_ms";
    public static final String PREF_BACKSPACE_INTERVAL = "pref_key_backspace_repeat_haptic_interval";

    // --- Dynamically injected obfuscated AndroidX Preference symbols ---
    public static String FIELD_PREF_KEY = "r";
    public static String FIELD_PREF_CONTEXT = "j";
    public static String METHOD_SET_SUMMARY = "n";
    public static String METHOD_FIND_PREF = "t";
    public static String METHOD_GROUP_COUNT = "k";
    public static String METHOD_GROUP_GET = "o";
    public static String METHOD_SET_CHECKED = "k";

    static {
        initPatchBindings();
    }

    /**
     * Populated at patch time by GboardSettingsUiBridgePatch with exact target APK symbols.
     */
    private static void initPatchBindings() {
        // Default values above are replaced at patch time if obfuscated names change.
    }

    /**
     * Called from PreferenceFragmentCompat.onPreferenceTreeClick(Preference)Z when a preference is tapped.
     * @return true if the click was handled by one of our custom dialogs, false to fall through to Gboard.
     */
    public static boolean onPreferenceClick(Object preference) {
        if (preference == null) return false;
        try {
            String key = getKey(preference);
            if (key == null) return false;

            if (PREF_COLOR_WHEEL.equals(key)) {
                Context context = getContext(preference);
                if (context != null) {
                    ColorWheelDialog.show(context, preference);
                }
                return true;
            }

            if (PREF_SPEED_MS.equals(key)
                || PREF_WIDTH_DP.equals(key)
                || PREF_LENGTH_PTS.equals(key)
                || PREF_OPACITY.equals(key)
                || PREF_RAINBOW_SPEED.equals(key)
                || PREF_BACKSPACE_INTERVAL.equals(key)) {
                Context context = getContext(preference);
                if (context != null) {
                    GlideTrailSliderDialog.show(context, preference, key);
                }
                return true;
            }

            if (PREF_BACKSPACE_STYLE.equals(key)) {
                Context context = getContext(preference);
                if (context != null) {
                    BackspaceHapticsDialog.show(context, preference);
                }
                return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    /**
     * Called during PreferenceGroup traversal in CommonPreferenceFragment's base class
     * to initialize dynamic summaries for all custom preferences.
     */
    public static void initSummaries(Object preferenceGroup) {
        if (preferenceGroup == null) return;
        try {
            traverseAndInit(preferenceGroup);
        } catch (Throwable ignored) {}
    }

    private static void traverseAndInit(Object preference) {
        if (preference == null) return;
        try {
            String key = getKey(preference);
            if (key != null) {
                Context context = getContext(preference);
                if (context != null) {
                    updateSummaryForKey(context, preference, key);
                }
            }

            Method getCountMethod = findMethod(preference.getClass(), METHOD_GROUP_COUNT);
            if (getCountMethod == null) {
                getCountMethod = findMethod(preference.getClass(), "getPreferenceCount");
            }
            Method getPrefMethod = findMethod(preference.getClass(), METHOD_GROUP_GET, int.class);
            if (getPrefMethod == null) {
                getPrefMethod = findMethod(preference.getClass(), "getPreference", int.class);
            }

            if (getCountMethod != null && getPrefMethod != null) {
                int count = (Integer) getCountMethod.invoke(preference);
                for (int i = 0; i < count; i++) {
                    Object child = getPrefMethod.invoke(preference, i);
                    traverseAndInit(child);
                }
            }
        } catch (Throwable ignored) {}
    }

    public static void updateSummaryForKey(Context context, Object preference, String key) {
        if (context == null || preference == null || key == null) return;
        if (PREF_COLOR_WHEEL.equals(key)) {
            int color = getPrefInt(context, PREF_CUSTOM_COLOR, 0);
            if (color != 0) {
                setSummary(preference, "Active color: " + String.format("#%06X", (0xFFFFFF & color)) + " (Tap to change)");
            } else {
                setSummary(preference, "Using Gboard stock theme color (Tap to pick custom)");
            }
        } else if (PREF_RAINBOW_SPEED.equals(key)) {
            int ms = getPrefInt(context, PREF_RAINBOW_SPEED, 2200);
            setSummary(preference, formatSliderSummary(key, ms));
        } else if (PREF_OPACITY.equals(key)) {
            int pct = getPrefInt(context, PREF_OPACITY, 98);
            setSummary(preference, formatSliderSummary(key, pct));
        } else if (PREF_SPEED_MS.equals(key)) {
            int ms = getPrefInt(context, PREF_SPEED_MS, 1000);
            setSummary(preference, formatSliderSummary(key, ms));
        } else if (PREF_WIDTH_DP.equals(key)) {
            int dp = getPrefInt(context, PREF_WIDTH_DP, 13);
            setSummary(preference, formatSliderSummary(key, dp));
        } else if (PREF_LENGTH_PTS.equals(key)) {
            int pts = getPrefInt(context, PREF_LENGTH_PTS, 20);
            setSummary(preference, formatSliderSummary(key, pts));
        } else if (PREF_BACKSPACE_STYLE.equals(key)) {
            int style = getPrefInt(context, PREF_BACKSPACE_STYLE, 0);
            int strengthMs = getPrefInt(context, PREF_BACKSPACE_STRENGTH_MS, 15);
            setSummary(preference, formatBackspaceStyleSummary(style, strengthMs));
        } else if (PREF_BACKSPACE_INTERVAL.equals(key)) {
            int ms = getPrefInt(context, PREF_BACKSPACE_INTERVAL, 0);
            setSummary(preference, formatSliderSummary(key, ms));
        }
    }

    public static String formatSliderSummary(String key, int value) {
        if (PREF_BACKSPACE_INTERVAL.equals(key)) {
            if (value <= 0) {
                return "Every delete tick (0 ms throttle)";
            }
            return "Minimum " + value + " ms between pulses";
        }
        if (PREF_OPACITY.equals(key)) {
            return "Opacity: " + value + "% (Tap to adjust)";
        }
        if (PREF_RAINBOW_SPEED.equals(key)) {
            return "Cycle speed: " + value + " ms per loop (Tap to adjust)";
        }
        if (PREF_SPEED_MS.equals(key)) {
            return "Current: " + value + " ms (Tap to adjust)";
        }
        if (PREF_WIDTH_DP.equals(key)) {
            return "Current: " + value + " dp (Tap to adjust)";
        }
        if (PREF_LENGTH_PTS.equals(key)) {
            return "Current: " + value + " points (Tap to adjust)";
        }
        return "Current: " + value;
    }

    public static String formatBackspaceStyleSummary(int style, int strengthMs) {
        switch (style) {
            case 1:
                return "Light crisp tick (Text handle click)";
            case 2:
                return "Subtle release (Soft key-up click)";
            case 3:
                return "Custom strength (" + strengthMs + " ms)";
            default:
                return "Match Gboard keypress (Default)";
        }
    }

    public static String getKey(Object preference) {
        if (preference == null) return null;
        try {
            Field f = getField(preference.getClass(), FIELD_PREF_KEY);
            if (f != null) {
                f.setAccessible(true);
                Object val = f.get(preference);
                if (val instanceof String) return (String) val;
            }
        } catch (Throwable ignored) {}

        try {
            Method m = preference.getClass().getMethod("getKey");
            Object val = m.invoke(preference);
            if (val instanceof String) return (String) val;
        } catch (Throwable ignored) {}

        return null;
    }

    public static Context getContext(Object preference) {
        if (preference == null) return null;
        try {
            Field f = getField(preference.getClass(), FIELD_PREF_CONTEXT);
            if (f != null) {
                f.setAccessible(true);
                Object val = f.get(preference);
                if (val instanceof Context) return (Context) val;
            }
        } catch (Throwable ignored) {}

        try {
            Method m = preference.getClass().getMethod("getContext");
            Object val = m.invoke(preference);
            if (val instanceof Context) return (Context) val;
        } catch (Throwable ignored) {}

        return null;
    }

    public static void setSummary(Object preference, CharSequence summary) {
        if (preference == null) return;
        try {
            Method m = findMethod(preference.getClass(), METHOD_SET_SUMMARY, CharSequence.class);
            if (m != null) {
                m.setAccessible(true);
                m.invoke(preference, summary);
                return;
            }
        } catch (Throwable ignored) {}

        try {
            Method m = findMethod(preference.getClass(), "setSummary", CharSequence.class);
            if (m != null) {
                m.setAccessible(true);
                m.invoke(preference, summary);
            }
        } catch (Throwable ignored) {}
    }

    /**
     * Visually updates a sibling TwoStatePreference (e.g., SwitchPreferenceCompat) in the same hierarchy.
     */
    public static void setSiblingSwitchChecked(Object anchorPreference, String targetKey, boolean checked) {
        if (anchorPreference == null || targetKey == null) return;
        try {
            Object target = null;
            Method findPref = findMethod(anchorPreference.getClass(), METHOD_FIND_PREF, String.class);
            if (findPref != null) {
                findPref.setAccessible(true);
                target = findPref.invoke(anchorPreference, targetKey);
            }
            if (target == null) {
                Method stdFind = findMethod(anchorPreference.getClass(), "findPreferenceInHierarchy", String.class);
                if (stdFind != null) {
                    stdFind.setAccessible(true);
                    target = stdFind.invoke(anchorPreference, targetKey);
                }
            }
            if (target != null) {
                Method setChecked = findMethod(target.getClass(), METHOD_SET_CHECKED, boolean.class);
                if (setChecked != null) {
                    setChecked.setAccessible(true);
                    setChecked.invoke(target, checked);
                    return;
                }
                Method stdSetChecked = findMethod(target.getClass(), "setChecked", boolean.class);
                if (stdSetChecked != null) {
                    stdSetChecked.setAccessible(true);
                    stdSetChecked.invoke(target, checked);
                }
            }
        } catch (Throwable ignored) {}
    }

    public static SharedPreferences getPrefs(Context context) {
        if (context == null) return null;
        try {
            Context deContext = getDeviceProtectedContext(context);
            if (deContext != null) {
                SharedPreferences p = PreferenceManager.getDefaultSharedPreferences(deContext);
                if (p != null) return p;
            }
        } catch (Throwable ignored) {}
        return PreferenceManager.getDefaultSharedPreferences(context);
    }

    public static int getPrefInt(Context context, String key, int defValue) {
        if (context == null || key == null) return defValue;
        try {
            Context deContext = getDeviceProtectedContext(context);
            if (deContext != null) {
                SharedPreferences dePrefs = PreferenceManager.getDefaultSharedPreferences(deContext);
                if (dePrefs != null && dePrefs.contains(key)) {
                    return dePrefs.getInt(key, defValue);
                }
            }
        } catch (Throwable ignored) {}

        try {
            SharedPreferences cePrefs = PreferenceManager.getDefaultSharedPreferences(context);
            if (cePrefs != null && cePrefs.contains(key)) {
                return cePrefs.getInt(key, defValue);
            }
        } catch (Throwable ignored) {}

        return defValue;
    }

    public static boolean getPrefBoolean(Context context, String key, boolean defValue) {
        if (context == null || key == null) return defValue;
        try {
            Context deContext = getDeviceProtectedContext(context);
            if (deContext != null) {
                SharedPreferences dePrefs = PreferenceManager.getDefaultSharedPreferences(deContext);
                if (dePrefs != null && dePrefs.contains(key)) {
                    return dePrefs.getBoolean(key, defValue);
                }
            }
        } catch (Throwable ignored) {}

        try {
            SharedPreferences cePrefs = PreferenceManager.getDefaultSharedPreferences(context);
            if (cePrefs != null && cePrefs.contains(key)) {
                return cePrefs.getBoolean(key, defValue);
            }
        } catch (Throwable ignored) {}

        return defValue;
    }

    public static void saveCustomColor(Context context, Object preference, int color) {
        if (context == null) return;
        savePrefInt(context, PREF_CUSTOM_COLOR, color);
        if (color != 0) {
            // Selecting a solid color disables Rainbow RGB both in storage and visually in the UI
            savePrefBoolean(context, PREF_RAINBOW, false);
            setSiblingSwitchChecked(preference, PREF_RAINBOW, false);
        }
    }

    public static void saveCustomColor(Context context, int color) {
        saveCustomColor(context, null, color);
    }

    public static void savePrefInt(Context context, String key, int value) {
        if (context == null || key == null) return;
        boolean enableGlideMaster = key.startsWith("pref_key_glide_trail_");
        try {
            SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
            if (prefs != null) {
                SharedPreferences.Editor ed = prefs.edit().putInt(key, value);
                if (enableGlideMaster) {
                    ed.putBoolean(PREF_MASTER_ENABLED, true);
                }
                ed.commit();
            }
        } catch (Throwable ignored) {}

        try {
            Context deContext = getDeviceProtectedContext(context);
            if (deContext != null && deContext != context) {
                SharedPreferences dePrefs = PreferenceManager.getDefaultSharedPreferences(deContext);
                if (dePrefs != null) {
                    SharedPreferences.Editor ed = dePrefs.edit().putInt(key, value);
                    if (enableGlideMaster) {
                        ed.putBoolean(PREF_MASTER_ENABLED, true);
                    }
                    ed.commit();
                }
            }
        } catch (Throwable ignored) {}
    }

    public static void savePrefBoolean(Context context, String key, boolean value) {
        if (context == null || key == null) return;
        try {
            SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
            if (prefs != null) {
                prefs.edit().putBoolean(key, value).commit();
            }
        } catch (Throwable ignored) {}

        try {
            Context deContext = getDeviceProtectedContext(context);
            if (deContext != null && deContext != context) {
                SharedPreferences dePrefs = PreferenceManager.getDefaultSharedPreferences(deContext);
                if (dePrefs != null) {
                    dePrefs.edit().putBoolean(key, value).commit();
                }
            }
        } catch (Throwable ignored) {}
    }

    private static Context getDeviceProtectedContext(Context context) {
        try {
            Method isDeMethod = context.getClass().getMethod("isDeviceProtectedStorage");
            Boolean isDe = (Boolean) isDeMethod.invoke(context);
            if (Boolean.TRUE.equals(isDe)) {
                return context;
            }
            Method createDeMethod = context.getClass().getMethod("createDeviceProtectedStorageContext");
            return (Context) createDeMethod.invoke(context);
        } catch (Throwable ignored) {}
        return null;
    }

    private static Field getField(Class<?> clazz, String name) {
        if (name == null) return null;
        Class<?> cur = clazz;
        while (cur != null && cur != Object.class) {
            try {
                return cur.getDeclaredField(name);
            } catch (NoSuchFieldException e) {
                cur = cur.getSuperclass();
            }
        }
        return null;
    }

    private static Method findMethod(Class<?> clazz, String name, Class<?>... paramTypes) {
        if (name == null) return null;
        Class<?> cur = clazz;
        while (cur != null && cur != Object.class) {
            try {
                return cur.getDeclaredMethod(name, paramTypes);
            } catch (NoSuchMethodException e) {
                cur = cur.getSuperclass();
            }
        }
        return null;
    }
}
