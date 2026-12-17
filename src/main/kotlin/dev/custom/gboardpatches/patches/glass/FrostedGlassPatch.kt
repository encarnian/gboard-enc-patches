package dev.custom.gboardpatches.patches.glass

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import dev.custom.gboardpatches.patches.shared.EncarnianSettingsHubRegistry
import dev.custom.gboardpatches.patches.shared.EncarnianSettingsSection
import dev.custom.gboardpatches.patches.shared.GboardCompatibility
import dev.custom.gboardpatches.patches.shared.encarnianSettingsHubPatch
import dev.custom.gboardpatches.patches.shared.gboardSettingsUiBridgePatch

private const val GLASS_RUNTIME_CLASS = "Ldev/custom/gboardpatches/ui/FrostedGlassRuntime;"
private const val IMS_SUPERCLASS = "Landroid/inputmethodservice/InputMethodService;"
private const val KEYBOARD_HOLDER_TYPE = "Lcom/google/android/libraries/inputmethod/widgets/KeyboardHolder;"

internal val frostedGlassSettingsPatch = resourcePatch(
    description = "Registers Frosted & Liquid Glass controls under Encarnian Patches."
) {
    compatibleWith(GboardCompatibility.GBOARD)
    dependsOn(encarnianSettingsHubPatch)

    execute {
        EncarnianSettingsHubRegistry.register(EncarnianSettingsSection.FROSTED_GLASS)
    }
}

/**
 * Adds real-time behind-keyboard Frosted Glass and Liquid Glass blur to Gboard on Android 12+
 * (including ColorOS), with seamless panel & keycap transparency, curved specular rim highlights,
 * top meniscus refraction glow, glass sheen, and optional Liquid Glass keycaps.
 *
 * 100% dynamic bytecode discovery across Gboard 18.8.3, 18.0.3, and future builds.
 * Behind-window IME blur architecture inspired by jasonwu1994/Gboard-patches (GPLv3).
 */
val frostedGlassPatch = bytecodePatch(
    name = "Frosted & Liquid Glass",
    description = "Adds live behind-keyboard blur with Liquid Glass (curved specular rim, refraction meniscus, glossy keycaps) and Classic Frosted styles, plus seamless panel & keycap opacity controls.",
    default = true
) {
    compatibleWith(GboardCompatibility.GBOARD)
    dependsOn(frostedGlassSettingsPatch, gboardSettingsUiBridgePatch)

    execute {
        // =====================================================================
        // 1. Dynamically discover Gboard's InputMethodService subclass
        // =====================================================================
        var imsClassDef: ClassDef? = null
        classDefForEach { cls ->
            if (imsClassDef != null) return@classDefForEach
            if (cls.superclass == IMS_SUPERCLASS) {
                val hasLifecycle = cls.methods.any { it.name == "onStartInputView" } ||
                    cls.methods.any { it.name == "onConfigureWindow" }
                if (hasLifecycle) {
                    imsClassDef = cls
                }
            }
        }

        val imsClass = mutableClassDefBy(
            imsClassDef?.type ?: error("Could not locate Gboard InputMethodService subclass")
        )

        fun paramOffset(m: MutableMethod): Int {
            val totalRegs = m.implementation!!.registerCount
            val paramSlots = 1 + m.parameterTypes.sumOf {
                val t = it.toString()
                if (t == "J" || t == "D") 2 else 1
            }
            return totalRegs - paramSlots
        }

        // 1a. onConfigureWindow(Window, boolean, boolean)V
        imsClass.methods.firstOrNull { m ->
            m.name == "onConfigureWindow" &&
                m.returnType == "V" &&
                m.parameterTypes.size == 3 &&
                m.parameterTypes[0].toString() == "Landroid/view/Window;" &&
                m.implementation != null
        }?.let { m ->
            val p0Abs = paramOffset(m)
            val p1Abs = p0Abs + 1
            val call = if (p1Abs < 16) {
                "invoke-static {p0, p1}, $GLASS_RUNTIME_CLASS->onConfigureWindow(Ljava/lang/Object;Landroid/view/Window;)V"
            } else {
                "invoke-static/range {p0 .. p1}, $GLASS_RUNTIME_CLASS->onConfigureWindow(Ljava/lang/Object;Landroid/view/Window;)V"
            }
            m.addInstructions(0, call)
        }

        // 1b. onStartInputView(EditorInfo, boolean)V
        imsClass.methods.firstOrNull { m ->
            m.name == "onStartInputView" &&
                m.returnType == "V" &&
                m.parameterTypes.size == 2 &&
                m.implementation != null
        }?.let { m ->
            val p0Abs = paramOffset(m)
            val call = if (p0Abs < 16) {
                "invoke-static {p0}, $GLASS_RUNTIME_CLASS->onInputViewStarted(Ljava/lang/Object;)V"
            } else {
                "invoke-static/range {p0 .. p0}, $GLASS_RUNTIME_CLASS->onInputViewStarted(Ljava/lang/Object;)V"
            }
            m.addInstructions(0, call)
        }

        // 1c. onWindowShown()V
        imsClass.methods.firstOrNull { m ->
            m.name == "onWindowShown" &&
                m.returnType == "V" &&
                m.parameterTypes.isEmpty() &&
                m.implementation != null
        }?.let { m ->
            val p0Abs = paramOffset(m)
            val call = if (p0Abs < 16) {
                "invoke-static {p0}, $GLASS_RUNTIME_CLASS->onWindowShown(Ljava/lang/Object;)V"
            } else {
                "invoke-static/range {p0 .. p0}, $GLASS_RUNTIME_CLASS->onWindowShown(Ljava/lang/Object;)V"
            }
            m.addInstructions(0, call)
        }

        // 1d. onWindowHidden()V
        imsClass.methods.firstOrNull { m ->
            m.name == "onWindowHidden" &&
                m.returnType == "V" &&
                m.parameterTypes.isEmpty() &&
                m.implementation != null
        }?.let { m ->
            val p0Abs = paramOffset(m)
            val call = if (p0Abs < 16) {
                "invoke-static {p0}, $GLASS_RUNTIME_CLASS->onWindowHidden(Ljava/lang/Object;)V"
            } else {
                "invoke-static/range {p0 .. p0}, $GLASS_RUNTIME_CLASS->onWindowHidden(Ljava/lang/Object;)V"
            }
            m.addInstructions(0, call)
        }

        // =====================================================================
        // 2. Hook KeyboardHolder.onMeasure(II)V (strictly read-only coalesced post)
        // =====================================================================
        val keyboardHolderClass = mutableClassDefBy(KEYBOARD_HOLDER_TYPE)
        val existingOnMeasure = keyboardHolderClass.methods.firstOrNull { m ->
            m.name == "onMeasure" &&
                m.returnType == "V" &&
                m.parameterTypes.size == 2 &&
                m.parameterTypes[0].toString() == "I" &&
                m.parameterTypes[1].toString() == "I" &&
                m.implementation != null
        }

        if (existingOnMeasure != null) {
            val omP0 = existingOnMeasure.implementation!!.registerCount - 3
            val callLine = if (omP0 < 16) {
                "invoke-static {p0}, $GLASS_RUNTIME_CLASS->onKeyboardMeasure(Landroid/view/View;)V"
            } else {
                "invoke-static/range {p0 .. p0}, $GLASS_RUNTIME_CLASS->onKeyboardMeasure(Landroid/view/View;)V"
            }
            existingOnMeasure.addInstructions(0, callLine)
        } else {
            val superType = keyboardHolderClass.superclass ?: "Landroid/widget/LinearLayout;"
            val onMeasureMethod = ImmutableMethod(
                keyboardHolderClass.type,
                "onMeasure",
                listOf(
                    ImmutableMethodParameter("I", null, null),
                    ImmutableMethodParameter("I", null, null)
                ),
                "V",
                AccessFlags.PROTECTED.value,
                null,
                null,
                MutableMethodImplementation(3)
            ).toMutable().apply {
                addInstructions(
                    0,
                    """
                    invoke-static {p0}, $GLASS_RUNTIME_CLASS->onKeyboardMeasure(Landroid/view/View;)V
                    invoke-super {p0, p1, p2}, $superType->onMeasure(II)V
                    return-void
                    """.trimIndent()
                )
            }
            keyboardHolderClass.methods.add(onMeasureMethod)
        }
    }
}
