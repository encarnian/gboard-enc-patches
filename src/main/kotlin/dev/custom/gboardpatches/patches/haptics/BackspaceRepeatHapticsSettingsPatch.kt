package dev.custom.gboardpatches.patches.haptics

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

private const val SETTING_PREFERENCES_XML = "res/xml/setting_preferences.xml"
const val PREF_KEY_BACKSPACE_REPEAT_HAPTIC = "pref_key_backspace_repeat_haptic"
const val PREF_KEY_BACKSPACE_REPEAT_HAPTIC_STYLE = "pref_key_backspace_repeat_haptic_style"
const val PREF_KEY_BACKSPACE_REPEAT_HAPTIC_STRENGTH_MS = "pref_key_backspace_repeat_haptic_strength_ms"
const val PREF_KEY_BACKSPACE_REPEAT_HAPTIC_INTERVAL = "pref_key_backspace_repeat_haptic_interval"

/**
 * Resource patch that injects Backspace Repeat Haptic Feedback controls into Gboard Settings
 * under Preferences -> Key tap (right after keypress vibration settings).
 */
val backspaceRepeatHapticsSettingsPatch = resourcePatch(
    description = "Adds backspace repeat haptic feedback toggle, style, and interval controls to Gboard Preferences."
) {
    compatibleWith(GboardCompatibility.GBOARD)

    execute {
        val stringTable = loadStringTableReadOnly()
        val document = document(SETTING_PREFERENCES_XML)
        try {
            applySettingsPatch(document, stringTable)
        } finally {
            document.close()
        }
    }
}

internal fun applySettingsPatch(document: Document, stringTable: Map<String, String>) {
    val root = document.documentElement ?: return

    // Avoid duplicate insertions if applied more than once
    if (findPreferenceByKey(root, PREF_KEY_BACKSPACE_REPEAT_HAPTIC) != null) {
        return
    }

    // 1. Dynamically locate vibration duration, vibrate-on-keypress, and Key tap category
    var vibrationDurationPref: Element? = null
    var vibrationSwitchPref: Element? = null
    var keyTapCategory: Element? = null

    val allElements = getAllElements(root)
    for (el in allElements) {
        val rawKey = el.getAndroidAttr("key")
        val resolvedKey = resolveStringRef(rawKey, stringTable)
        val resolvedTitle = resolveStringRef(el.getAndroidAttr("title"), stringTable)

        if (resolvedKey == "vibration_duration" ||
            el.tagName.endsWith("VibrationDurationPreference") ||
            resolvedKey.contains("vibration_duration")
        ) {
            vibrationDurationPref = el
        }
        if (resolvedKey == "enable_vibrate_on_keypress" ||
            resolvedKey.contains("vibrate_on_keypress")
        ) {
            vibrationSwitchPref = el
        }
        if (el.tagName.endsWith("PreferenceCategory")) {
            if (resolvedKey == "setting_key_press_category_key" ||
                resolvedKey.contains("key_press") ||
                resolvedTitle.equals("Key tap", ignoreCase = true)
            ) {
                keyTapCategory = el
            }
        }
    }

    val anchorNode = vibrationDurationPref ?: vibrationSwitchPref

    val switchPref = document.createElement("SwitchPreferenceCompat").apply {
        setAttributeNS(ANDROID_NS, "android:persistent", "true")
        setAttributeNS(ANDROID_NS, "android:title", "Backspace repeat haptic feedback")
        setAttributeNS(ANDROID_NS, "android:summary", "Vibrate continuously when holding down backspace to delete text")
        setAttributeNS(ANDROID_NS, "android:key", PREF_KEY_BACKSPACE_REPEAT_HAPTIC)
        setAttributeNS(ANDROID_NS, "android:defaultValue", "true")
    }

    val stylePref = document.createElement("Preference").apply {
        setAttributeNS(ANDROID_NS, "android:persistent", "false")
        setAttributeNS(ANDROID_NS, "android:title", "Backspace repeat haptic style")
        setAttributeNS(ANDROID_NS, "android:summary", "Match Gboard keypress (Default)")
        setAttributeNS(ANDROID_NS, "android:key", PREF_KEY_BACKSPACE_REPEAT_HAPTIC_STYLE)
        setAttributeNS(ANDROID_NS, "android:dependency", PREF_KEY_BACKSPACE_REPEAT_HAPTIC)
    }

    val intervalPref = document.createElement("Preference").apply {
        setAttributeNS(ANDROID_NS, "android:persistent", "false")
        setAttributeNS(ANDROID_NS, "android:title", "Backspace repeat haptic interval")
        setAttributeNS(ANDROID_NS, "android:summary", "Every delete tick (0 ms throttle)")
        setAttributeNS(ANDROID_NS, "android:key", PREF_KEY_BACKSPACE_REPEAT_HAPTIC_INTERVAL)
        setAttributeNS(ANDROID_NS, "android:dependency", PREF_KEY_BACKSPACE_REPEAT_HAPTIC)
    }

    val newElements = listOf(switchPref, stylePref, intervalPref)

    if (anchorNode != null && anchorNode.parentNode != null) {
        val parent = anchorNode.parentNode
        val next = anchorNode.nextSibling
        for (el in newElements) {
            if (next == null) {
                parent.appendChild(el)
            } else {
                parent.insertBefore(el, next)
            }
        }
    } else if (keyTapCategory != null) {
        for (el in newElements) {
            keyTapCategory.appendChild(el)
        }
    } else {
        for (el in newElements) {
            root.appendChild(el)
        }
    }
}
