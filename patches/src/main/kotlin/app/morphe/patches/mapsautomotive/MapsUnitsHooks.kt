package app.morphe.patches.mapsautomotive

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction35c
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import java.util.logging.Logger

// Miles or kilometres as Maps shows them, part of the BYD battery patch (its dialog and the speed on the map). One class
// of Maps writes every distance text, and one of its methods picks the unit: the car's own setting, else the unit that
// came with the distance, else the language's. The hook gives the first two to MapsUnits.
//   300005.E: qbi (its c(String) reads the language's "imperial" / "imperial_yards"), b(aisu) picks, h(sup) reads the
//   car's setting; aisu is the unit (KILOMETERS, MILES, MILES_YARDS, REGIONAL).
// Required: a missing anchor, an ambiguity or an unknown layout fails the patch.
//
// ZEEKR FIX (2026-12-29): the upstream comment assumed "a car property these cars do not have", but the Zeekr head unit
// DOES expose AAOS DISTANCE_DISPLAY_UNITS (0x11400600) and reports MILE (36) even though its dashboard and the system
// locale (pl-PL) are metric. Maps reads that car setting FIRST, so it showed miles/mph everywhere. We null the car
// setting right after Maps reads it, so Maps falls through to the unit that came with the distance (Google returns it by
// the route's country) and then the language — metric in Poland. The null is passed to MapsUnits.picked too, so the
// speed/battery pill stays consistent with what Maps shows.

internal const val MAPS_UNITS_CLASS = "Lapp/morphe/extension/mapsautomotive/patches/MapsUnits;"
private val LANGUAGE_UNITS = listOf("imperial", "imperial_yards")
private val UNIT_NAMES = listOf("KILOMETERS", "MILES", "MILES_YARDS")
// AAOS DISTANCE_DISPLAY_UNITS (VehiclePropertyIds); the central reader registers a callback on it.
private const val DISTANCE_DISPLAY_UNITS = 0x11400600
private const val CAR_PROPERTY_MANAGER = "Landroid/car/hardware/property/CarPropertyManager;"
private val mapsUnitsLogger = Logger.getLogger("app.morphe.patches.mapsautomotive.MapsUnitsHooks")

private fun Method.strings() = implementation?.instructions?.mapNotNull {
    ((it as? ReferenceInstruction)?.reference as? StringReference)?.string
}?.toSet().orEmpty()

internal fun BytecodePatchContext.followMapsUnits() {
    requireExtensionMethod(MAPS_UNITS_CLASS, "picked", listOf("Ljava/lang/Object;", "Ljava/lang/Object;"), "V")
    requireExtensionMethod(MAPS_UNITS_CLASS, "forcedUnitKm", listOf("Ljava/lang/Object;"), "V")
    requireExtensionMethod(MAPS_UNITS_CLASS, "forcedUnitResolve", listOf("Ljava/lang/Object;"), "Ljava/lang/Object;")

    val writers = mutableListOf<String>()
    classDefForEach { classDef ->
        if (classDef.type.startsWith("Lapp/morphe/extension/")) return@classDefForEach
        if (classDef.methods.any { it.strings().containsAll(LANGUAGE_UNITS) }) writers += classDef.type
    }
    val writer = writers.singleOrNull()
        ?: throw PatchException("Expected one class that writes distances, found ${writers.joinToString()}")

    // The one method that takes a unit and returns one.
    val pick = classDefByOrNull(writer)!!.methods.filter { method ->
        !AccessFlags.STATIC.isSet(method.accessFlags) && method.parameterTypes.size == 1 &&
            method.parameterTypes.single().toString() == method.returnType &&
            classDefByOrNull(method.returnType)?.methods?.any {
                it.name == "<clinit>" && it.strings().containsAll(UNIT_NAMES)
            } == true
    }.let { it.singleOrNull() ?: throw PatchException("Expected one method picking the unit in $writer, found ${it.joinToString()}") }

    // "setting = read(...); if (setting == null) ...": the given unit is still in its parameter there.
    val code = pick.implementation!!.instructions.toList()
    val given = pick.implementation!!.registerCount - 1
    val read = code.indices.singleOrNull {
        code[it].opcode == Opcode.INVOKE_STATIC &&
            ((code[it] as ReferenceInstruction).reference as MethodReference).returnType == pick.returnType
    } ?: throw PatchException("$pick does not read the car's setting once")
    val setting = (code.getOrNull(read + 1) as? OneRegisterInstruction)?.registerA
    val check = code.getOrNull(read + 2)
    if (code[read + 1].opcode != Opcode.MOVE_RESULT_OBJECT || check?.opcode !in setOf(Opcode.IF_EQZ, Opcode.IF_NEZ) ||
        (check as OneRegisterInstruction).registerA != setting || setting == given || given > 15 ||
        // Nothing before it but the setting's reader from a field.
        code.take(read).any { it.opcode != Opcode.IGET_OBJECT || (it as OneRegisterInstruction).registerA == given } ||
        (code[read] as? Instruction35c)?.registerCount != 1
    ) {
        throw PatchException("Unexpected start of $pick")
    }
    // Replace the car setting with the one the units mode asks for (MapsUnits.forcedUnit): the KILOMETERS or MILES
    // enum constant for KM/MILES, or null for AUTO. Null makes the following if-on-setting take the "no car setting"
    // branch, so Maps uses the distance's own unit / the language (metric for a metric locale), as before; a forced
    // constant makes Maps use it directly. The chosen value is also handed to MapsUnits.picked (the speed/battery pill).
    val settingRegister = setting!!
    val unitEnum = pick.returnType
    val kilometers = enumConstant(unitEnum, "KILOMETERS")
    val miles = enumConstant(unitEnum, "MILES")
    val method = mutableMethodOf(pick)
    // Register-free injection. The "pick" method on these Maps builds is extremely tight (300005.E: class
    // qbi, method b, register count 3 -- the car setting, one temp, and the given-unit parameter), so there
    // is no free 4-bit register to borrow: getFreeRegisterProvider threw "Could not find a free register".
    // Rather than widen the method, we reuse settingRegister itself -- its value (the car's wrong unit) is
    // being discarded -- and hand the two enum constants to the extension ONE AT A TIME: forcedUnitKm stashes
    // KILOMETERS, forcedUnitResolve takes MILES and returns the forced unit (null for AUTO). move-result then
    // overwrites settingRegister, exactly as before, so the following if-on-setting branches on the new value.
    // Every injected invoke uses only registers the method already owns (settingRegister and given).
    method.addInstructions(
        read + 2,
        """
            sget-object v$settingRegister, $kilometers
            invoke-static { v$settingRegister }, $MAPS_UNITS_CLASS->forcedUnitKm(Ljava/lang/Object;)V
            sget-object v$settingRegister, $miles
            invoke-static { v$settingRegister }, $MAPS_UNITS_CLASS->forcedUnitResolve(Ljava/lang/Object;)Ljava/lang/Object;
            move-result-object v$settingRegister
            invoke-static { v$settingRegister, v$given }, $MAPS_UNITS_CLASS->picked(Ljava/lang/Object;Ljava/lang/Object;)V
        """,
    )
    mapsUnitsLogger.info("Maps' units: $pick at ${read + 2}, car setting v$settingRegister from MapsUnits.forcedUnit ($unitEnum), given v$given")
}

// The static field of enum [enumType] for the constant named [name] (KILOMETERS / MILES), read from its <clinit>:
// the sput-object that stores the instance built right after the constant's name string. The field name itself may be
// obfuscated, so it is found by the name string, not by assuming the field is called [name].
private fun BytecodePatchContext.enumConstant(enumType: String, name: String): FieldReference {
    val clinit = classDefByOrNull(enumType)?.methods?.singleOrNull { it.name == "<clinit>" }
        ?: throw PatchException("No <clinit> for unit enum $enumType")
    val instructions = clinit.implementation!!.instructions.toList()
    val nameAt = instructions.indices.firstOrNull {
        ((instructions[it] as? ReferenceInstruction)?.reference as? StringReference)?.string == name
    } ?: throw PatchException("Unit enum $enumType has no constant named $name")
    val storeAt = (nameAt + 1 until instructions.size).firstOrNull {
        instructions[it].opcode == Opcode.SPUT_OBJECT &&
            ((instructions[it] as ReferenceInstruction).reference as FieldReference).type == enumType
    } ?: throw PatchException("Unit enum $enumType does not store its $name constant")
    return (instructions[storeAt] as ReferenceInstruction).reference as FieldReference
}

// The native speedometer (and the rest of Maps) takes its unit from one central reader of the car's
// DISTANCE_DISPLAY_UNITS: a class that registers a CarPropertyManager callback on 0x11400600 and reads it with
// getIntProperty, then hands the raw unit code to one (int)->void method that caches it (in an Integer field) and
// resolves the unit for every consumer. We remap that raw code at the top of that method through
// MapsUnits.carUnitInt, so the chosen units mode governs the speedometer too (AUTO ignores the car's wrong MILE and
// follows the region). Required: this is what fixes mph on the Zeekr's native speed readout.
internal fun BytecodePatchContext.forceCarUnit() {
    requireExtensionMethod(MAPS_UNITS_CLASS, "carUnitInt", listOf("I"), "I")

    val readers = mutableListOf<String>()
    classDefForEach { classDef ->
        if (classDef.type.startsWith("Lapp/morphe/extension/")) return@classDefForEach
        val reads = classDef.methods.any { method ->
            val instructions = method.implementation?.instructions ?: return@any false
            var hasProperty = false
            var hasRead = false
            instructions.forEach { instruction ->
                if ((instruction as? NarrowLiteralInstruction)?.narrowLiteral == DISTANCE_DISPLAY_UNITS) hasProperty = true
                val reference = (instruction as? ReferenceInstruction)?.reference as? MethodReference
                if (reference?.definingClass == CAR_PROPERTY_MANAGER && reference.name == "getIntProperty") hasRead = true
            }
            hasProperty && hasRead
        }
        if (reads) readers += classDef.type
    }
    val reader = readers.singleOrNull()
        ?: throw PatchException("Expected one DISTANCE_DISPLAY_UNITS reader, found ${readers.joinToString()}")

    // The distributor: the one non-static (int)->void method that caches the code in an Integer field.
    val distributors = classDefByOrNull(reader)!!.methods.filter { method ->
        !AccessFlags.STATIC.isSet(method.accessFlags) && method.returnType == "V" &&
            method.parameterTypes.size == 1 && method.parameterTypes.single().toString() == "I" &&
            method.implementation?.instructions?.any { instruction ->
                instruction.opcode == Opcode.IPUT_OBJECT &&
                    ((instruction as ReferenceInstruction).reference as FieldReference).type == "Ljava/lang/Integer;"
            } == true
    }
    val distribute = distributors.singleOrNull()
        ?: throw PatchException("Expected one unit distributor (I)V in $reader, found ${distributors.joinToString { it.name }}")

    val method = mutableMethodOf(distribute)
    // The single int parameter of an instance method is the last register.
    val raw = method.implementation!!.registerCount - 1
    val invoke = if (raw < 16) "invoke-static { v$raw }" else "invoke-static/range { v$raw .. v$raw }"
    method.addInstructions(
        0,
        """
            $invoke, $MAPS_UNITS_CLASS->carUnitInt(I)I
            move-result v$raw
        """,
    )
    mapsUnitsLogger.info("Car units: remapped $distribute in $reader at 0 (raw unit v$raw) through MapsUnits.carUnitInt")
}
