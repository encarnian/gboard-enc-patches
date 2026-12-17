package dev.custom.gboardpatches.patches.shared

import app.morphe.patcher.patch.ResourcePatchContext
import app.morphe.patcher.patch.resourcePatch
import org.w3c.dom.Document
import org.w3c.dom.Element
import java.util.Collections
import java.util.EnumSet

private const val SETTINGS_XML = "res/xml/settings.xml"
private const val SETTINGS_LEGACY_XML = "res/xml/settings_legacy.xml"
private const val HUB_SETTINGS_XML = "res/xml/encarnian_patches_settings.xml"
private const val HUB_ICON_XML = "res/drawable/encarnian_patches_icon.xml"
private const val HUB_ENTRY_KEY = "encarnian_patches_entry"
private const val HUB_FRAGMENT_CLASS = "dev.custom.gboardpatches.ui.EncarnianSettingsFragment"
private const val HEADER_PREF_TAG = "com.google.android.libraries.inputmethod.settings.widget.HeaderPreference"

// Shared preference keys used across settings hub and runtime hooks
const val PREF_KEY_MODERN_KEYPRESS_HAPTICS = "pref_key_enc_modern_keypress_haptics"
const val PREF_KEY_ROUNDED_PANEL_ENABLED = "pref_key_enc_rounded_panel_enabled"
const val PREF_KEY_ROUNDED_TOP_DP = "pref_key_enc_rounded_top_dp"
const val PREF_KEY_ROUNDED_BOTTOM_DP = "pref_key_enc_rounded_bottom_dp"
const val PREF_KEY_ROUNDED_AUTO_CLEARANCE = "pref_key_enc_rounded_auto_clearance"
const val PREF_KEY_ROUNDED_EXTRA_TOP_DP = "pref_key_enc_rounded_extra_top_dp"
const val PREF_KEY_DISABLE_ONE_HANDED_ENTER = "pref_key_enc_disable_one_handed_enter"
const val PREF_KEY_TRY_KEYBOARD = "pref_key_enc_try_keyboard"

// Frosted & Liquid Glass preference keys
const val PREF_KEY_GLASS_ENABLED = "pref_key_enc_glass_enabled"
const val PREF_KEY_GLASS_STYLE = "pref_key_enc_glass_style"
const val PREF_KEY_GLASS_BLUR_STRENGTH = "pref_key_enc_glass_blur_strength"
const val PREF_KEY_GLASS_BG_OPACITY = "pref_key_enc_glass_bg_opacity"
const val PREF_KEY_GLASS_KEY_OPACITY = "pref_key_enc_glass_key_opacity"
const val PREF_KEY_GLASS_SHEEN = "pref_key_enc_glass_sheen"
const val PREF_KEY_GLASS_KEYCAPS = "pref_key_enc_glass_keycaps"
const val PREF_KEY_GLASS_TINT_COLOR = "pref_key_enc_glass_tint_color"

// Custom Keyboard Colors preference keys
const val PREF_KEY_COLORS_ENABLED = "pref_key_enc_colors_enabled"
const val PREF_KEY_COLOR_BG = "pref_key_enc_color_bg"
const val PREF_KEY_COLOR_HEADER = "pref_key_enc_color_header"
const val PREF_KEY_COLOR_KEY = "pref_key_enc_color_key"
const val PREF_KEY_COLOR_MODIFIER = "pref_key_enc_color_modifier"
const val PREF_KEY_COLOR_SPACEBAR = "pref_key_enc_color_spacebar"
const val PREF_KEY_COLOR_ACTION = "pref_key_enc_color_action"
const val PREF_KEY_COLOR_TEXT = "pref_key_enc_color_text"
const val PREF_KEY_COLOR_ACTION_TEXT = "pref_key_enc_color_action_text"

internal enum class EncarnianSettingsSection {
    MODERN_HAPTICS,
    BACKSPACE_HAPTICS,
    GLIDE_TRAIL,
    ROUNDED_PANEL,
    FROSTED_GLASS,
    CUSTOM_COLORS,
    DISABLE_ONE_HANDED_ENTER,
    ENTER_TASKER_EVENT
}

internal object EncarnianSettingsHubRegistry {
    private val sections: MutableSet<EncarnianSettingsSection> =
        Collections.synchronizedSet(EnumSet.noneOf(EncarnianSettingsSection::class.java))

    fun clear() {
        sections.clear()
    }

    fun register(section: EncarnianSettingsSection) {
        sections.add(section)
    }

    fun snapshot(): Set<EncarnianSettingsSection> {
        synchronized(sections) {
            return EnumSet.copyOf(sections)
        }
    }
}

/**
 * Shared internal resource patch that creates the dedicated "Encarnian Patches" settings screen
 * (`res/xml/encarnian_patches_settings.xml`) and adds a single native entry row to Gboard's main
 * settings menu (`res/xml/settings.xml` and `res/xml/settings_legacy.xml`).
 *
 * Each feature patch's settings dependency registers its section during `execute`, and `finalize`
 * emits only the categories for patches selected by the user — keeping Gboard's stock menus clean
 * and coexisting cleanly beside other third-party patch hubs (and immune to Package Rename).
 */
internal val encarnianSettingsHubPatch = resourcePatch(
    description = "Adds the dedicated Encarnian Patches hub to Gboard's main settings menu."
) {
    compatibleWith(GboardCompatibility.GBOARD)
    dependsOn(gboardSettingsUiBridgePatch)

    execute {
        EncarnianSettingsHubRegistry.clear()
    }

    finalize {
        val enabled = EncarnianSettingsHubRegistry.snapshot()
        if (enabled.isEmpty()) return@finalize

        // 1. Write Material tune vector icon
        writeVectorIcon()

        // 2. Write dynamic Encarnian Patches PreferenceScreen XML
        writeHubSettingsXml(enabled)

        // 3. Inject "Encarnian Patches" HeaderPreference into main settings screens
        patchMainSettingsMenu(SETTINGS_XML, required = true)
        patchMainSettingsMenu(SETTINGS_LEGACY_XML, required = false)
    }
}

private fun ResourcePatchContext.writeVectorIcon() {
    val iconFile = get(HUB_ICON_XML, copy = true)
    iconFile.parentFile?.mkdirs()
    iconFile.writeText(
        """
        <?xml version="1.0" encoding="utf-8"?>
        <vector xmlns:android="http://schemas.android.com/apk/res/android"
            android:width="24dp"
            android:height="24dp"
            android:viewportWidth="24"
            android:viewportHeight="24"
            android:tint="?android:attr/colorControlNormal">
            <path
                android:fillColor="#FF000000"
                android:pathData="M3,17v2h6v-2L3,17zM3,5v2h10L13,5L3,5zM13,21v-2h8v-2h-8v-2h-2v6h2zM7,9v2L3,11v2h4v2h2L9,9L7,9zM21,13v-2L11,11v2h10zM15,9h2L17,7h4L21,5h-4L17,3h-2v6z" />
        </vector>
        """.trimIndent() + "\n"
    )
}

private fun ResourcePatchContext.writeHubSettingsXml(enabled: Set<EncarnianSettingsSection>) {
    val sb = StringBuilder()
    sb.appendLine("""<?xml version="1.0" encoding="utf-8"?>""")
    sb.appendLine("""<PreferenceScreen xmlns:android="http://schemas.android.com/apk/res/android" android:title="Encarnian Patches" android:key="encarnian_patches_screen">""")

    // --- Category 1: Haptics ---
    val hasModernHaptics = EncarnianSettingsSection.MODERN_HAPTICS in enabled
    val hasBackspaceHaptics = EncarnianSettingsSection.BACKSPACE_HAPTICS in enabled
    if (hasModernHaptics || hasBackspaceHaptics) {
        sb.appendLine("""    <androidx.preference.PreferenceCategory android:title="Haptics">""")
        if (hasModernHaptics) {
            sb.appendLine(
                """        <SwitchPreferenceCompat android:persistent="true" android:title="Modern keypress haptics" android:summary="Use crisp Android VibrationEffect primitives (PRIMITIVE_CLICK) on supported devices" android:key="$PREF_KEY_MODERN_KEYPRESS_HAPTICS" android:defaultValue="true" />"""
            )
        }
        if (hasBackspaceHaptics) {
            sb.appendLine(
                """        <SwitchPreferenceCompat android:persistent="true" android:title="Backspace repeat haptic feedback" android:summary="Vibrate continuously when holding down backspace to delete text" android:key="pref_key_backspace_repeat_haptic" android:defaultValue="true" />"""
            )
            sb.appendLine(
                """        <Preference android:persistent="false" android:title="Backspace repeat haptic style" android:summary="Match Gboard keypress (Default)" android:key="pref_key_backspace_repeat_haptic_style" android:dependency="pref_key_backspace_repeat_haptic" />"""
            )
            sb.appendLine(
                """        <Preference android:persistent="false" android:title="Backspace repeat haptic interval" android:summary="Every delete tick (0 ms throttle)" android:key="pref_key_backspace_repeat_haptic_interval" android:dependency="pref_key_backspace_repeat_haptic" />"""
            )
        }
        sb.appendLine("""    </androidx.preference.PreferenceCategory>""")
    }

    // --- Category 2: Glide Trail ---
    if (EncarnianSettingsSection.GLIDE_TRAIL in enabled) {
        sb.appendLine("""    <androidx.preference.PreferenceCategory android:title="Glide Trail">""")
        sb.appendLine(
            """        <SwitchPreferenceCompat android:persistent="true" android:title="Customize glide trail" android:summary="Adjust glide typing trail color, opacity, speed, thickness, and length" android:key="pref_key_glide_trail_custom_enabled" android:defaultValue="true" />"""
        )
        sb.appendLine(
            """        <SwitchPreferenceCompat android:persistent="true" android:title="Rainbow RGB effect" android:summary="Continuously cycle vibrant rainbow colors across the spectrum while gliding" android:key="pref_key_glide_trail_rainbow" android:defaultValue="false" android:dependency="pref_key_glide_trail_custom_enabled" />"""
        )
        sb.appendLine(
            """        <Preference android:persistent="false" android:title="Rainbow cycle speed" android:summary="Cycle speed: 2200 ms per loop (Tap to adjust)" android:key="pref_key_glide_trail_rainbow_speed" android:dependency="pref_key_glide_trail_rainbow" />"""
        )
        sb.appendLine(
            """        <Preference android:persistent="false" android:title="Trail color wheel" android:summary="Tap to choose custom color with color wheel or hex code" android:key="pref_key_glide_trail_color_wheel" android:dependency="pref_key_glide_trail_custom_enabled" />"""
        )
        sb.appendLine(
            """        <Preference android:persistent="false" android:title="Trail opacity" android:summary="Opacity: 98% (Tap to adjust)" android:key="pref_key_glide_trail_opacity" android:dependency="pref_key_glide_trail_custom_enabled" />"""
        )
        sb.appendLine(
            """        <Preference android:persistent="false" android:title="Trail fade duration" android:summary="Current: 1000 ms (Tap to adjust)" android:key="pref_key_glide_trail_speed_ms" android:dependency="pref_key_glide_trail_custom_enabled" />"""
        )
        sb.appendLine(
            """        <Preference android:persistent="false" android:title="Trail width &amp; thickness" android:summary="Current: 13 dp (Tap to adjust)" android:key="pref_key_glide_trail_width_dp" android:dependency="pref_key_glide_trail_custom_enabled" />"""
        )
        sb.appendLine(
            """        <Preference android:persistent="false" android:title="Trail length &amp; tail retention" android:summary="Current: 20 points (Tap to adjust)" android:key="pref_key_glide_trail_length_pts" android:dependency="pref_key_glide_trail_custom_enabled" />"""
        )
        sb.appendLine("""    </androidx.preference.PreferenceCategory>""")
    }

    // --- Category 3: Rounded Keyboard Panel ---
    if (EncarnianSettingsSection.ROUNDED_PANEL in enabled) {
        sb.appendLine("""    <androidx.preference.PreferenceCategory android:title="Rounded Keyboard Panel">""")
        sb.appendLine(
            """        <SwitchPreferenceCompat android:persistent="true" android:title="Enable rounded corners" android:summary="Round the keyboard panel corners with hardware child clipping (applies live on next keyboard open)" android:key="$PREF_KEY_ROUNDED_PANEL_ENABLED" android:defaultValue="true" />"""
        )
        sb.appendLine(
            """        <Preference android:persistent="false" android:title="Top corner radius" android:summary="24 dp (Auto toolbar clearance: +11 dp)" android:key="$PREF_KEY_ROUNDED_TOP_DP" android:dependency="$PREF_KEY_ROUNDED_PANEL_ENABLED" />"""
        )
        sb.appendLine(
            """        <Preference android:persistent="false" android:title="Bottom corner radius" android:summary="0 dp — Sharp bottom corners (Tap to adjust)" android:key="$PREF_KEY_ROUNDED_BOTTOM_DP" android:dependency="$PREF_KEY_ROUNDED_PANEL_ENABLED" />"""
        )
        sb.appendLine(
            """        <SwitchPreferenceCompat android:persistent="true" android:title="Auto top toolbar clearance" android:summary="Automatically raises the top toolbar above rounded corners so icons aren&apos;t clipped" android:key="$PREF_KEY_ROUNDED_AUTO_CLEARANCE" android:defaultValue="true" android:dependency="$PREF_KEY_ROUNDED_PANEL_ENABLED" />"""
        )
        sb.appendLine(
            """        <Preference android:persistent="false" android:title="Extra top toolbar height" android:summary="+0 dp extra (Auto clearance only — Tap to adjust)" android:key="$PREF_KEY_ROUNDED_EXTRA_TOP_DP" />"""
        )
        sb.appendLine("""    </androidx.preference.PreferenceCategory>""")
    }

    // --- Category 3b: Frosted & Liquid Glass ---
    if (EncarnianSettingsSection.FROSTED_GLASS in enabled) {
        sb.appendLine("""    <androidx.preference.PreferenceCategory android:title="Frosted &amp; Liquid Glass">""")
        sb.appendLine(
            """        <SwitchPreferenceCompat android:persistent="true" android:title="Enable Frosted / Liquid Glass" android:summary="Live behind-keyboard blur with seamless panel &amp; key transparency (Android 12+ / ColorOS)" android:key="$PREF_KEY_GLASS_ENABLED" android:defaultValue="true" />"""
        )
        sb.appendLine(
            """        <Preference android:persistent="false" android:title="Glass style" android:summary="Liquid Glass (Blur + specular rim &amp; refraction sheen)" android:key="$PREF_KEY_GLASS_STYLE" android:dependency="$PREF_KEY_GLASS_ENABLED" />"""
        )
        sb.appendLine(
            """        <Preference android:persistent="false" android:title="Backdrop blur strength" android:summary="Blur strength: 50% (Tap to adjust)" android:key="$PREF_KEY_GLASS_BLUR_STRENGTH" android:dependency="$PREF_KEY_GLASS_ENABLED" />"""
        )
        sb.appendLine(
            """        <Preference android:persistent="false" android:title="Keyboard background opacity" android:summary="Background opacity: 45% (Tap to adjust)" android:key="$PREF_KEY_GLASS_BG_OPACITY" android:dependency="$PREF_KEY_GLASS_ENABLED" />"""
        )
        sb.appendLine(
            """        <Preference android:persistent="false" android:title="Keycap opacity" android:summary="Keycap opacity: 60% (Tap to adjust)" android:key="$PREF_KEY_GLASS_KEY_OPACITY" android:dependency="$PREF_KEY_GLASS_ENABLED" />"""
        )
        sb.appendLine(
            """        <Preference android:persistent="false" android:title="Liquid glass sheen &amp; rim" android:summary="Sheen &amp; rim intensity: 65% (Tap to adjust)" android:key="$PREF_KEY_GLASS_SHEEN" android:dependency="$PREF_KEY_GLASS_ENABLED" />"""
        )
        sb.appendLine(
            """        <SwitchPreferenceCompat android:persistent="true" android:title="Liquid glass keycaps" android:summary="Add curved specular glass rim &amp; soft top sheen to individual keys in Liquid Glass mode" android:key="$PREF_KEY_GLASS_KEYCAPS" android:defaultValue="true" android:dependency="$PREF_KEY_GLASS_ENABLED" />"""
        )
        sb.appendLine(
            """        <Preference android:persistent="false" android:title="Glass tint color" android:summary="Auto — Uses keyboard theme / custom background color" android:key="$PREF_KEY_GLASS_TINT_COLOR" android:dependency="$PREF_KEY_GLASS_ENABLED" />"""
        )
        sb.appendLine("""    </androidx.preference.PreferenceCategory>""")
    }

    // --- Category 3c: Custom Keyboard Colors ---
    if (EncarnianSettingsSection.CUSTOM_COLORS in enabled) {
        sb.appendLine("""    <androidx.preference.PreferenceCategory android:title="Custom Keyboard Colors">""")
        sb.appendLine(
            """        <SwitchPreferenceCompat android:persistent="true" android:title="Enable custom keyboard colors" android:summary="Override background, key, and label colors (auto-enables when you pick a color; stacks cleanly with Frosted / Liquid Glass)" android:key="$PREF_KEY_COLORS_ENABLED" android:defaultValue="false" />"""
        )
        sb.appendLine(
            """        <Preference android:persistent="false" android:title="Keyboard background color" android:summary="Using Gboard theme color (Tap to pick)" android:key="$PREF_KEY_COLOR_BG" />"""
        )
        sb.appendLine(
            """        <Preference android:persistent="false" android:title="Toolbar / header color" android:summary="Auto — Matches keyboard background color" android:key="$PREF_KEY_COLOR_HEADER" />"""
        )
        sb.appendLine(
            """        <Preference android:persistent="false" android:title="Letter key color" android:summary="Using Gboard theme color (Tap to pick)" android:key="$PREF_KEY_COLOR_KEY" />"""
        )
        sb.appendLine(
            """        <Preference android:persistent="false" android:title="Modifier &amp; function key color" android:summary="Theme default (or matches Letter key color)" android:key="$PREF_KEY_COLOR_MODIFIER" />"""
        )
        sb.appendLine(
            """        <Preference android:persistent="false" android:title="Spacebar color" android:summary="Theme default (or matches Letter key color)" android:key="$PREF_KEY_COLOR_SPACEBAR" />"""
        )
        sb.appendLine(
            """        <Preference android:persistent="false" android:title="Enter / action key color" android:summary="Using Gboard theme color (Tap to pick)" android:key="$PREF_KEY_COLOR_ACTION" />"""
        )
        sb.appendLine(
            """        <Preference android:persistent="false" android:title="Key text &amp; icon color" android:summary="Using Gboard theme color (Tap to pick)" android:key="$PREF_KEY_COLOR_TEXT" />"""
        )
        sb.appendLine(
            """        <Preference android:persistent="false" android:title="Enter / action icon color" android:summary="Theme default (or matches Key text color)" android:key="$PREF_KEY_COLOR_ACTION_TEXT" />"""
        )
        sb.appendLine("""    </androidx.preference.PreferenceCategory>""")
    }

    // --- Category 4: Enter Key ---
    val hasOneHanded = EncarnianSettingsSection.DISABLE_ONE_HANDED_ENTER in enabled
    val hasTasker = EncarnianSettingsSection.ENTER_TASKER_EVENT in enabled
    if (hasOneHanded || hasTasker) {
        sb.appendLine("""    <androidx.preference.PreferenceCategory android:title="Enter Key">""")
        if (hasOneHanded) {
            sb.appendLine(
                """        <SwitchPreferenceCompat android:persistent="true" android:title="Disable one-handed mode on long-press Enter" android:summary="Prevents holding the Enter key from switching to one-handed mode (toolbar shortcut still works)" android:key="$PREF_KEY_DISABLE_ONE_HANDED_ENTER" android:defaultValue="true" />"""
            )
        }
        if (hasTasker) {
            sb.appendLine(
                """        <SwitchPreferenceCompat android:persistent="true" android:title="Send Enter key to Tasker" android:summary="Broadcasts an Intent event to Tasker when Enter or IME action key is pressed" android:key="pref_key_send_enter_tasker_event" android:defaultValue="true" />"""
            )
        }
        sb.appendLine("""    </androidx.preference.PreferenceCategory>""")
    }

    // --- Category 5: Tools ---
    sb.appendLine("""    <androidx.preference.PreferenceCategory android:title="Tools">""")
    sb.appendLine(
        """        <Preference android:persistent="false" android:title="Try keyboard" android:summary="Open a quick input box to test haptics, glide trail, rounded corners, and Enter key" android:key="$PREF_KEY_TRY_KEYBOARD" />"""
    )
    sb.appendLine("""    </androidx.preference.PreferenceCategory>""")
    sb.appendLine("""</PreferenceScreen>""")

    val xmlFile = get(HUB_SETTINGS_XML, copy = true)
    xmlFile.parentFile?.mkdirs()
    xmlFile.writeText(sb.toString())
}

private fun ResourcePatchContext.patchMainSettingsMenu(xmlPath: String, required: Boolean) {
    val document = try {
        document(xmlPath)
    } catch (e: Throwable) {
        if (required) throw e
        return
    }
    try {
        insertHubEntry(document)
    } finally {
        document.close()
    }
}

private fun insertHubEntry(document: Document) {
    val root = document.documentElement ?: return
    if (findPreferenceByKey(root, HUB_ENTRY_KEY) != null) return

    val headerPref = document.createElement(HEADER_PREF_TAG).apply {
        setAttributeNS(ANDROID_NS, "android:icon", "@drawable/encarnian_patches_icon")
        setAttributeNS(ANDROID_NS, "android:persistent", "false")
        setAttributeNS(ANDROID_NS, "android:title", "Encarnian Patches")
        setAttributeNS(ANDROID_NS, "android:key", HUB_ENTRY_KEY)
        setAttributeNS(ANDROID_NS, "android:fragment", HUB_FRAGMENT_CLASS)
    }

    val directChildren = mutableListOf<Element>()
    val childNodes = root.childNodes
    for (i in 0 until childNodes.length) {
        val child = childNodes.item(i)
        if (child is Element) {
            directChildren.add(child)
        }
    }

    val footerPref = directChildren.lastOrNull { it.tagName.endsWith("FooterPreference") }
    val usesCategories = directChildren.any { it.tagName.endsWith("PreferenceCategory") }

    val nodeToInsert: Element = if (usesCategories) {
        document.createElement("androidx.preference.PreferenceCategory").apply {
            appendChild(headerPref)
        }
    } else {
        headerPref
    }

    if (footerPref != null) {
        root.insertBefore(nodeToInsert, footerPref)
    } else {
        root.appendChild(nodeToInsert)
    }
}
