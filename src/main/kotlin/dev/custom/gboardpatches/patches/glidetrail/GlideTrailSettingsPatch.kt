package dev.custom.gboardpatches.patches.glidetrail

import app.morphe.patcher.patch.resourcePatch
import dev.custom.gboardpatches.patches.shared.ANDROID_NS
import dev.custom.gboardpatches.patches.shared.GboardCompatibility
import dev.custom.gboardpatches.patches.shared.findPreferenceByKey
import dev.custom.gboardpatches.patches.shared.getAllElements
import dev.custom.gboardpatches.patches.shared.getAndroidAttr
import dev.custom.gboardpatches.patches.shared.loadStringTableReadOnly
import dev.custom.gboardpatches.patches.shared.resolveStringRef
import org.w3c.dom.Document
import org.w3c.dom.Element

private const val SETTING_GESTURE_XML = "res/xml/setting_gesture.xml"

// Master Toggle
const val PREF_KEY_GLIDE_TRAIL_CUSTOM_ENABLED = "pref_key_glide_trail_custom_enabled"

// Color & Rainbow
const val PREF_KEY_GLIDE_TRAIL_RAINBOW = "pref_key_glide_trail_rainbow"
const val PREF_KEY_GLIDE_TRAIL_RAINBOW_SPEED = "pref_key_glide_trail_rainbow_speed"
const val PREF_KEY_GLIDE_TRAIL_COLOR_WHEEL = "pref_key_glide_trail_color_wheel"
const val PREF_KEY_GLIDE_TRAIL_CUSTOM_COLOR = "pref_key_glide_trail_custom_color"

// Sliders (Continuous control)
const val PREF_KEY_GLIDE_TRAIL_OPACITY = "pref_key_glide_trail_opacity"
const val PREF_KEY_GLIDE_TRAIL_SPEED_MS = "pref_key_glide_trail_speed_ms"
const val PREF_KEY_GLIDE_TRAIL_WIDTH_DP = "pref_key_glide_trail_width_dp"
const val PREF_KEY_GLIDE_TRAIL_LENGTH_PTS = "pref_key_glide_trail_length_pts"

/**
 * Resource patch that injects comprehensive glide typing trail customization options
 * into Gboard Settings under Glide typing (`res/xml/setting_gesture.xml`).
 */
val glideTrailSettingsPatch = resourcePatch(
    description = "Adds glide typing trail customization preferences to Gboard Settings."
) {
    compatibleWith(GboardCompatibility.GBOARD)

    execute {
        val stringTable = loadStringTableReadOnly()
        val document = document(SETTING_GESTURE_XML)
        try {
            applyGlideTrailSettingsPatch(document, stringTable)
        } finally {
            document.close()
        }
    }
}

internal fun applyGlideTrailSettingsPatch(document: Document, stringTable: Map<String, String>) {
    val root = document.documentElement ?: return

    // Avoid duplicate insertions
    if (findPreferenceByKey(root, PREF_KEY_GLIDE_TRAIL_CUSTOM_ENABLED) != null) {
        return
    }

    // 1. Dynamically locate the stock "Glide trail" preference by resolved string key
    var gestureTrailPref: Element? = null
    val allElements = getAllElements(root)
    for (el in allElements) {
        val rawKey = el.getAndroidAttr("key")
        val resolvedKey = resolveStringRef(rawKey, stringTable)
        if (resolvedKey == "pref_gesture_preview_trail" ||
            resolvedKey.contains("gesture_preview_trail") ||
            rawKey.contains("pref_gesture_preview_trail")
        ) {
            gestureTrailPref = el
            break
        }
    }

    // Fallback: 2nd preference element inside PreferenceScreen (right after "Glide typing")
    val anchorNode = gestureTrailPref ?: root.childNodes.run {
        var count = 0
        var found: Element? = null
        for (i in 0 until length) {
            val item = item(i)
            if (item is Element) {
                count++
                if (count == 2) {
                    found = item
                    break
                }
            }
        }
        found
    }

    val dependencyKey = gestureTrailPref?.getAndroidAttr("key")?.takeIf { it.isNotEmpty() }
        ?: anchorNode?.getAndroidAttr("key")?.takeIf { it.isNotEmpty() }

    fun createSwitch(
        key: String,
        title: String,
        summary: String,
        defaultValue: String = "false",
        dependency: String? = PREF_KEY_GLIDE_TRAIL_CUSTOM_ENABLED
    ): Element {
        return document.createElement("SwitchPreferenceCompat").apply {
            setAttributeNS(ANDROID_NS, "android:persistent", "true")
            setAttributeNS(ANDROID_NS, "android:title", title)
            setAttributeNS(ANDROID_NS, "android:summary", summary)
            setAttributeNS(ANDROID_NS, "android:key", key)
            setAttributeNS(ANDROID_NS, "android:defaultValue", defaultValue)
            if (!dependency.isNullOrEmpty()) {
                setAttributeNS(ANDROID_NS, "android:dependency", dependency)
            }
        }
    }

    fun createPreference(
        key: String,
        title: String,
        summary: String,
        dependency: String? = PREF_KEY_GLIDE_TRAIL_CUSTOM_ENABLED
    ): Element {
        return document.createElement("Preference").apply {
            setAttributeNS(ANDROID_NS, "android:persistent", "false")
            setAttributeNS(ANDROID_NS, "android:title", title)
            setAttributeNS(ANDROID_NS, "android:summary", summary)
            setAttributeNS(ANDROID_NS, "android:key", key)
            if (!dependency.isNullOrEmpty()) {
                setAttributeNS(ANDROID_NS, "android:dependency", dependency)
            }
        }
    }

    fun createCategory(title: String, dependency: String? = null): Element {
        return document.createElement("androidx.preference.PreferenceCategory").apply {
            setAttributeNS(ANDROID_NS, "android:title", title)
            if (!dependency.isNullOrEmpty()) {
                setAttributeNS(ANDROID_NS, "android:dependency", dependency)
            }
        }
    }

    // Consolidated Category: Glide Trail Customizations
    val trailCategory = createCategory("Glide Trail Customizations", dependencyKey).apply {
        // 1. Master Toggle
        appendChild(createSwitch(
            key = PREF_KEY_GLIDE_TRAIL_CUSTOM_ENABLED,
            title = "Customize glide trail",
            summary = "Adjust glide typing trail color, opacity, speed, thickness, and length",
            defaultValue = "true",
            dependency = null
        ))

        // 2. Rainbow RGB Switch & Cycle Speed
        appendChild(createSwitch(
            key = PREF_KEY_GLIDE_TRAIL_RAINBOW,
            title = "Rainbow RGB effect",
            summary = "Continuously cycle vibrant rainbow colors across the spectrum while gliding",
            defaultValue = "false",
            dependency = PREF_KEY_GLIDE_TRAIL_CUSTOM_ENABLED
        ))

        appendChild(createPreference(
            key = PREF_KEY_GLIDE_TRAIL_RAINBOW_SPEED,
            title = "Rainbow cycle speed",
            summary = "Cycle speed: 2200 ms per loop (Tap to adjust)",
            dependency = PREF_KEY_GLIDE_TRAIL_RAINBOW
        ))

        // 3. Color Wheel Dialog Preference
        appendChild(createPreference(
            key = PREF_KEY_GLIDE_TRAIL_COLOR_WHEEL,
            title = "Trail color wheel",
            summary = "Tap to choose custom color with color wheel or hex code",
            dependency = PREF_KEY_GLIDE_TRAIL_CUSTOM_ENABLED
        ))

        // 4. Opacity Slider
        appendChild(createPreference(
            key = PREF_KEY_GLIDE_TRAIL_OPACITY,
            title = "Trail opacity",
            summary = "Opacity: 98% (Tap to adjust)",
            dependency = PREF_KEY_GLIDE_TRAIL_CUSTOM_ENABLED
        ))

        // 5. Fade Duration, Width, Length Sliders
        appendChild(createPreference(
            key = PREF_KEY_GLIDE_TRAIL_SPEED_MS,
            title = "Trail fade duration",
            summary = "Fade time: 200ms (fast) to 4000ms (lingering ribbon)",
            dependency = PREF_KEY_GLIDE_TRAIL_CUSTOM_ENABLED
        ))

        appendChild(createPreference(
            key = PREF_KEY_GLIDE_TRAIL_WIDTH_DP,
            title = "Trail width & thickness",
            summary = "Stroke thickness: 2dp (hairline) to 40dp (thick glow)",
            dependency = PREF_KEY_GLIDE_TRAIL_CUSTOM_ENABLED
        ))

        appendChild(createPreference(
            key = PREF_KEY_GLIDE_TRAIL_LENGTH_PTS,
            title = "Trail length & tail retention",
            summary = "Stroke retention: 5 (compact) to 100 (extended ribbon) points",
            dependency = PREF_KEY_GLIDE_TRAIL_CUSTOM_ENABLED
        ))
    }

    // Insert the consolidated category right after the stock "Glide trail" toggle
    val parent = anchorNode?.parentNode ?: root
    val insertReference = anchorNode?.nextSibling
    if (insertReference == null) {
        parent.appendChild(trailCategory)
    } else {
        parent.insertBefore(trailCategory, insertReference)
    }
}
