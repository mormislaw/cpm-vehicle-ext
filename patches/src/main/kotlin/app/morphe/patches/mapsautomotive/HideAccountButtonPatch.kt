package app.morphe.patches.mapsautomotive

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.resource.ResourceType
import app.morphe.patcher.resource.resourceId
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import java.util.logging.Logger

// Hide the account button in Maps' search header. The car build keeps a Google account avatar at the
// top-right of the search bar; tapping it opens the account switcher. On a Morphe MicroG head unit the
// account is chosen in Maps' Settings (and over the switch broadcast, see AccountSwitchPatch.kt), so the
// avatar is redundant and its switcher confusing. Maps builds the search header by looking up the
// account-particle view by its "account_particle_view" id; this patch hides that view right where the
// header controller finds it, so the icon disappears and nothing happens where it used to be.
//
// Exactly one place looks the view up with findViewById (the header controller). A different number of
// sites, or none, fails the patch.

private const val MAPS_UI = "Lapp/morphe/extension/mapsautomotive/patches/MapsUi;"
private const val ACCOUNT_PARTICLE_VIEW = "account_particle_view"
private val hideAccountLogger = Logger.getLogger("app.morphe.patches.mapsautomotive.HideAccountButtonPatch")

@Suppress("unused")
val hideAccountButtonPatch = bytecodePatch(
    name = "Hide account button",
    description = "Hides the Google account avatar in Maps' search bar and the switcher it opens. " +
        "Change the account in Maps' Settings (Google account) instead.",
    default = true,
) {
    compatibleWith(compatibility)
    dependsOn(automotiveMicroGPatch)

    execute {
        requireExtensionMethod(MAPS_UI, "hideAccountButton", listOf("Landroid/view/View;"), "V")
        hideAccountButton(resourceId(ResourceType.ID, ACCOUNT_PARTICLE_VIEW))
        IncludedFeatures.features += "hide_account_button"
    }
}

private fun Instruction.registers(): List<Int> = when (this) {
    is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
    is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
    else -> emptyList()
}

private fun BytecodePatchContext.hideAccountButton(id: Long) {
    // Each site: the index of the move-result-object that holds the account-particle view, and its register.
    val sites = mutableListOf<Triple<Method, Int, Int>>()
    classDefForEach { classDef ->
        if (classDef.type.startsWith("Lapp/morphe/extension/")) return@classDefForEach
        classDef.methods.forEach { method ->
            val code = method.implementation?.instructions?.toList() ?: return@forEach
            for (index in code.indices) {
                val load = code[index]
                if ((load as? NarrowLiteralInstruction)?.narrowLiteral?.toLong() != id) continue
                val idRegister = (load as OneRegisterInstruction).registerA
                val call = (index + 1 until minOf(code.size, index + 4)).firstOrNull { j ->
                    val reference = (code[j] as? ReferenceInstruction)?.reference as? MethodReference
                    code[j].opcode == Opcode.INVOKE_VIRTUAL && reference?.name == "findViewById" &&
                        reference.parameterTypes.map { it.toString() } == listOf("I") &&
                        reference.returnType == "Landroid/view/View;" &&
                        code[j].registers().lastOrNull() == idRegister
                } ?: continue
                val result = code.getOrNull(call + 1)
                if (result?.opcode != Opcode.MOVE_RESULT_OBJECT) continue
                sites += Triple(method, call + 1, (result as OneRegisterInstruction).registerA)
            }
        }
    }

    val (method, resultIndex, viewRegister) = sites.singleOrNull()
        ?: throw PatchException(
            "Expected one findViewById($ACCOUNT_PARTICLE_VIEW) site, found ${sites.size}: ${sites.map { it.first }}",
        )

    // The view is read straight into a register used right after (check-cast, then stored). Inserting the
    // hide call there must not land on a branch target, or a jump could skip it.
    val mutable = mutableMethodOf(method)
    val next = mutable.implementation!!.instructions.getOrNull(resultIndex + 1)
    if (next?.location?.labels?.isNotEmpty() != false) {
        throw PatchException("No straight-line point after the $ACCOUNT_PARTICLE_VIEW read in $method")
    }

    mutable.addInstructions(
        resultIndex + 1,
        "invoke-static/range { v$viewRegister .. v$viewRegister }, $MAPS_UI->hideAccountButton(Landroid/view/View;)V",
    )
    hideAccountLogger.info(
        "Hide account button: $method hides v$viewRegister after findViewById($ACCOUNT_PARTICLE_VIEW) at $resultIndex",
    )
}
