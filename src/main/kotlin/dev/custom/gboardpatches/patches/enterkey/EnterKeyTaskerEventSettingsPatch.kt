package dev.custom.gboardpatches.patches.enterkey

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
const val PREF_KEY_SEND_ENTER_TASKER_EVENT = "pref_key_send_enter_tasker_event"

/**
 * Resource patch that injects a dedicated toggle switch into Gboard Settings
 * under Preferences -> Key tap for enabling/disabling the Tasker Enter key event.
 */
val enterKeyTaskerEventSettingsPatch = resourcePatch(
    description = "Adds Enter key Tasker event toggle to Gboard Preferences."
) {
    compatibleWith(GboardCompatibility.GBOARD)

    execute {
        val stringTable = loadStringTableReadOnly()
        val document = document(SETTING_PREFERENCES_XML)
        try {
            applyEnterKeySettingsPatch(document, stringTable)
        } finally {
            document.close()
        }
    }
}

internal fun applyEnterKeySettingsPatch(document: Document, stringTable: Map<String, String>) {
    val root = document.documentElement ?: return

    // Avoid duplicate insertions if applied more than once
    if (findPreferenceByKey(root, PREF_KEY_SEND_ENTER_TASKER_EVENT) != null) {
        return
    }

    var keyTapCategory: Element? = null
    var lastPrefInKeyTap: Element? = null

    val allElements = getAllElements(root)
    for (el in allElements) {
        val rawKey = el.getAndroidAttr("key")
        val resolvedKey = resolveStringRef(rawKey, stringTable)
        val resolvedTitle = resolveStringRef(el.getAndroidAttr("title"), stringTable)

        if (el.tagName.endsWith("PreferenceCategory")) {
            if (resolvedKey == "setting_key_press_category_key" ||
                resolvedKey.contains("key_press") ||
                resolvedTitle.equals("Key tap", ignoreCase = true)
            ) {
                keyTapCategory = el
            }
        }
        if (resolvedKey == "key_long_press_delay" ||
            resolvedKey.contains("long_press_delay") ||
            el.tagName.endsWith("LongPressDelayPreference")
        ) {
            lastPrefInKeyTap = el
        }
    }

    val switchPref = document.createElement("SwitchPreferenceCompat").apply {
        setAttributeNS(ANDROID_NS, "android:persistent", "true")
        setAttributeNS(ANDROID_NS, "android:title", "Send Enter key to Tasker")
        setAttributeNS(ANDROID_NS, "android:summary", "Broadcasts an Intent event to Tasker when Enter or IME action key is pressed")
        setAttributeNS(ANDROID_NS, "android:key", PREF_KEY_SEND_ENTER_TASKER_EVENT)
        setAttributeNS(ANDROID_NS, "android:defaultValue", "true")
    }

    if (lastPrefInKeyTap != null && lastPrefInKeyTap.parentNode != null) {
        val parent = lastPrefInKeyTap.parentNode
        val next = lastPrefInKeyTap.nextSibling
        if (next == null) {
            parent.appendChild(switchPref)
        } else {
            parent.insertBefore(switchPref, next)
        }
    } else if (keyTapCategory != null) {
        keyTapCategory.appendChild(switchPref)
    } else {
        root.appendChild(switchPref)
    }
}
