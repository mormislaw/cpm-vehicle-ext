package app.morphe.patches.mapsautomotive

import app.morphe.patcher.patch.PatchException
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.SwitchPayload

// Shared bytecode helpers used by several patches (SpeedLimits, VehicleIcon, StuckPosition, EvenMotion,
// GoogleFlags, MapRenderer, TrafficDelay, DisplayCurve). They were originally defined in the BYD GPS interval
// patch; the Zeekr fork removed that BYD-only patch and kept the helpers here.

// Indices of the instructions control can jump to in [method]: branch targets, switch cases and exception handlers.
internal fun jumpTargets(method: Method, code: List<Instruction>): Set<Int> = jumpTargets(method, code, handlers = true)

// The same without the exception handlers.
internal fun branchTargets(method: Method, code: List<Instruction>): Set<Int> = jumpTargets(method, code, handlers = false)

private fun jumpTargets(method: Method, code: List<Instruction>, handlers: Boolean): Set<Int> {
    val addresses = IntArray(code.size)
    var position = 0
    code.forEachIndexed { i, instruction -> addresses[i] = position; position += instruction.codeUnits }
    val indexAt = addresses.withIndex().associate { (i, address) -> address to i }
    fun at(address: Int, what: String): Int = indexAt[address] ?: throw PatchException("Invalid $what target in $method")
    val targets = mutableSetOf<Int>()
    code.forEachIndexed { i, instruction ->
        if (instruction !is OffsetInstruction) return@forEachIndexed
        val target = at(addresses[i] + instruction.codeOffset, "branch")
        when (instruction.opcode) {
            Opcode.PACKED_SWITCH, Opcode.SPARSE_SWITCH -> {
                val payload = code[target] as? SwitchPayload ?: throw PatchException("No switch payload for $i in $method")
                payload.switchElements.forEach { targets += at(addresses[i] + it.offset, "switch") }
            }
            Opcode.FILL_ARRAY_DATA -> Unit
            else -> targets += target
        }
    }
    if (handlers) {
        method.implementation?.tryBlocks?.forEach { block ->
            block.exceptionHandlers.forEach { targets += at(it.handlerCodeAddress, "handler") }
        }
    }
    return targets
}
