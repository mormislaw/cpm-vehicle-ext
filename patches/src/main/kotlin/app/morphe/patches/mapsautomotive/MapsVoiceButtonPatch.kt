package app.morphe.patches.mapsautomotive

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import java.util.logging.Logger

// Voice search button. Maps for Android Automotive shows the microphone (voice search) only when it can
// proxy the voice session to the Google app. One method decides this: it returns true when the intent
// "com.google.android.search.core.action.PROXY_VOICE_BUTTON", targeted at the Google app package
// (com.google.android.googlequicksearchbox), resolves to an activity AND a client-parameters flag is on.
// On a head unit with Morphe MicroG the Google app is not installed, so the method always returns false
// and the mic never appears.
//
// This patch forces that method to return true, so the mic shows. The button then fires the
// PROXY_VOICE_BUTTON intent, which a tiny companion app (package com.google.android.googlequicksearchbox,
// label "Maps Voice") claims; that app runs the system speech recognizer (RECOGNIZE_SPEECH, served by
// Google's Speech Services) and hands the recognized text back to Maps as a "geo:0,0?q=..." search.
// Without the companion app installed the button shows but does nothing, so ship them together.
//
// The method is found by the one string only it holds: the CLIENT_PACKAGE_NAME extra it adds to the
// proxy intent. A missing method, or more than one, fails the patch.

private const val CLIENT_PACKAGE_EXTRA = "com.google.android.search.core.extra.CLIENT_PACKAGE_NAME"
private const val CONTEXT = "Landroid/content/Context;"
private val voiceLogger = Logger.getLogger("app.morphe.patches.mapsautomotive.MapsVoiceButtonPatch")

@Suppress("unused")
val mapsVoiceButtonPatch = bytecodePatch(
    name = "Voice search button",
    description = "Shows the microphone (voice search) in Maps' search bar, which Google hides on a head " +
        "unit without the Google app. Tapping it runs the head unit's speech recognizer through the " +
        "companion \"Maps Voice\" app and searches for what you say. Install that app too, or the " +
        "button does nothing.",
    default = true,
) {
    compatibleWith(compatibility)
    dependsOn(automotiveMicroGPatch)

    execute {
        forceVoiceButtonAvailable()
        IncludedFeatures.features += "voice_button"
    }
}

private fun Instruction.string() = ((this as? ReferenceInstruction)?.reference as? StringReference)?.string

private fun BytecodePatchContext.forceVoiceButtonAvailable() {
    val matches = mutableListOf<Method>()
    classDefForEach { classDef ->
        if (classDef.type.startsWith("Lapp/morphe/extension/")) return@classDefForEach
        classDef.methods.forEach { method ->
            val code = method.implementation?.instructions ?: return@forEach
            if (method.returnType == "Z" &&
                method.parameterTypes.firstOrNull() == CONTEXT &&
                code.any { it.string() == CLIENT_PACKAGE_EXTRA }
            ) {
                matches += method
            }
        }
    }
    val method = matches.singleOrNull()
        ?: throw PatchException(
            "Expected one voice-button availability method (returns Z, first parameter Context, adds the " +
                "$CLIENT_PACKAGE_EXTRA extra), found ${matches.size}: ${matches.map { "${it.definingClass}->${it.name}" }}",
        )

    // Return true before anything else runs; the original body becomes unreachable. v0 is overwritten,
    // which is safe because the method returns immediately.
    mutableMethodOf(method).addInstructions(
        0,
        """
            const/4 v0, 0x1
            return v0
        """.trimIndent(),
    )
    voiceLogger.info("Voice search button: forced ${method.definingClass}->${method.name} to return true")
}
