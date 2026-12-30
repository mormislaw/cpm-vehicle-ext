package app.morphe.patches.mapsautomotive

import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction21c
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableStringReference
import java.util.logging.Logger

// Voice search button (microphone) for Maps on Android Automotive.
//
// How Maps decides to show the mic (verified by decompiling the installed build, 2026-12-29):
// the one-bar mic is the AssistantMicController, created only when a gate returns true. That gate is
// `ComponentName != null`, where the ComponentName is built, in ONE method, from two hard-coded strings:
//     "com.google.android.carassistant"
//     "com.google.android.apps.gsa.binaries.auto.app.voiceplate.VoicePlateActivity"
// and kept only if PackageManager.queryIntentActivities resolves it. The SAME ComponentName is the tap
// target: tapping the mic fires an Intent (extra "gmm_mic_button"=true, launchDisplayId 0) at it.
// So the whole mic — both the show-gate and the launch — hangs on that one ComponentName.
//
// On a head unit the Google "Assistant in the car" app (com.google.android.carassistant) is not installed
// (and under Morphe MicroG it cannot authenticate the Assistant even if sideloaded), so the component never
// resolves and the mic never appears.
//
// This patch REPOINTS that ComponentName to our own voice entry — the Zeekr assistant
// (pl.supercars.assistant / .VoiceEntryActivity). Once that app is installed the component resolves, so:
//   * the mic appears (gate sees a non-null, resolvable component), and
//   * tapping it launches our VoiceEntryActivity with the "gmm_mic_button" extra on display 0.
// Our app then listens offline (Vosk, pl-PL) and either searches Maps (geo:0,0?q=...) or controls the car.
// Install that app too, or the mic shows but there is nothing to launch.
//
// The method is found by the one string only it holds: the VoicePlateActivity class name. A missing method,
// or more than one, fails the patch. Within it, the two const-strings are rewritten in place (register kept).

private const val CARASSISTANT_PACKAGE = "com.google.android.carassistant"
private const val VOICEPLATE_ACTIVITY =
    "com.google.android.apps.gsa.binaries.auto.app.voiceplate.VoicePlateActivity"

// Our voice entry. VoiceEntryActivity must be exported with an intent-filter carrying CATEGORY_DEFAULT,
// so PackageManager.queryIntentActivities(..., MATCH_DEFAULT_ONLY) resolves it.
private const val ASSISTANT_PACKAGE = "pl.supercars.assistant"
private const val ASSISTANT_ACTIVITY = "pl.supercars.assistant.VoiceEntryActivity"

private val voiceLogger = Logger.getLogger("app.morphe.patches.mapsautomotive.MapsVoiceButtonPatch")

@Suppress("unused")
val mapsVoiceButtonPatch = bytecodePatch(
    name = "Voice search button",
    description = "Shows the microphone (voice search) in Maps' search bar, which Google hides on a head " +
        "unit without the \"Assistant in the car\" app, and makes it open the Zeekr voice assistant " +
        "(pl.supercars.assistant) instead. That app listens offline (Polish) and either searches Maps " +
        "or controls the car. Install that app too, or the mic shows but does nothing.",
    default = true,
) {
    compatibleWith(compatibility)
    dependsOn(automotiveMicroGPatch)

    execute {
        repointVoiceComponent()
        IncludedFeatures.features += "voice_button"
    }
}

private fun Instruction.string() = ((this as? ReferenceInstruction)?.reference as? StringReference)?.string

private fun BytecodePatchContext.repointVoiceComponent() {
    val matches = mutableListOf<Method>()
    classDefForEach { classDef ->
        if (classDef.type.startsWith("Lapp/morphe/extension/")) return@classDefForEach
        classDef.methods.forEach { method ->
            val code = method.implementation?.instructions ?: return@forEach
            if (code.any { it.string() == VOICEPLATE_ACTIVITY }) {
                matches += method
            }
        }
    }
    val method = matches.singleOrNull()
        ?: throw PatchException(
            "Expected exactly one method holding the VoicePlateActivity string, found ${matches.size}: " +
                matches.map { "${it.definingClass}->${it.name}" },
        )

    // Rewrite both const-strings in place, keeping each original destination register. Collect the
    // targets first, then replace, so the instruction list is not mutated mid-iteration.
    val mutableMethod = mutableMethodOf(method)
    val targets = mutableMethod.implementation!!.instructions.mapIndexedNotNull { index, insn ->
        val register = (insn as? OneRegisterInstruction)?.registerA ?: return@mapIndexedNotNull null
        when (insn.string()) {
            CARASSISTANT_PACKAGE -> Triple(index, register, ASSISTANT_PACKAGE)
            VOICEPLATE_ACTIVITY -> Triple(index, register, ASSISTANT_ACTIVITY)
            else -> null
        }
    }

    val rewrotePackage = targets.any { it.third == ASSISTANT_PACKAGE }
    val rewroteActivity = targets.any { it.third == ASSISTANT_ACTIVITY }
    if (!rewrotePackage || !rewroteActivity) {
        throw PatchException(
            "Voice component repoint incomplete (package=$rewrotePackage, activity=$rewroteActivity) in " +
                "${method.definingClass}->${method.name}",
        )
    }

    targets.forEach { (index, register, value) ->
        mutableMethod.replaceInstruction(
            index,
            BuilderInstruction21c(Opcode.CONST_STRING, register, ImmutableStringReference(value)),
        )
    }
    voiceLogger.info(
        "Voice search button: repointed ${method.definingClass}->${method.name} to " +
            "$ASSISTANT_PACKAGE/$ASSISTANT_ACTIVITY",
    )
}
