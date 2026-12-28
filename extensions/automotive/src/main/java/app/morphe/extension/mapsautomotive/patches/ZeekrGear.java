package app.morphe.extension.mapsautomotive.patches;

import android.content.Context;

/**
 * Zeekr fork: the car's gear for {@link FloatingMaps}, read from the standard Android Automotive
 * {@code GEAR_SELECTION} property through {@link ZeekrCar}, in place of the BYD gearbox SDK ({@link BydGear}).
 * <p>
 * AAOS reports the gear as a {@code VehicleGear} bit flag, not BYD's 1..6: PARK 4, REVERSE 2, NEUTRAL 1, DRIVE 8 and
 * the manual forward gears 16, 32, 64, ... (verified in the Zeekr VHAL configArray for GEAR_SELECTION). They are
 * mapped to {@link BydGear}'s constants so the floating-window gear rule needs no change. Read-only; never throws.
 */
final class ZeekrGear {
    /** android.car VehicleGear bit flags. */
    private static final int GEAR_NEUTRAL = 0x0001, GEAR_REVERSE = 0x0002, GEAR_PARK = 0x0004, GEAR_DRIVE = 0x0008;
    /** Manual forward gears GEAR_1..GEAR_9 occupy 0x0010 and up; any of them counts as a forward gear. */
    private static final int FORWARD_MASK = ~(GEAR_NEUTRAL | GEAR_REVERSE | GEAR_PARK | GEAR_DRIVE);

    private ZeekrGear() {
    }

    /** Whether this is a Zeekr head unit that lists GEAR_SELECTION, so {@link BydGear} should read gear from here. */
    static boolean available(Context context) {
        if (!ZeekrCar.isZeekr()) return false;
        ZeekrCar.start(context);
        return ZeekrCar.listed(ZeekrCar.GEAR_SELECTION);
    }

    /** The current gear as a {@link BydGear} constant, or {@link BydGear#UNKNOWN}. Never throws. */
    static int read() {
        return classify(ZeekrCar.getInt(ZeekrCar.GEAR_SELECTION));
    }

    /** Maps a VehicleGear bit flag to BydGear's PARK/REVERSE/NEUTRAL/DRIVE/FORWARD/UNKNOWN. Plain Java. */
    static int classify(int gear) {
        if (gear == GEAR_PARK) return BydGear.PARK;
        if (gear == GEAR_REVERSE) return BydGear.REVERSE;
        if (gear == GEAR_NEUTRAL) return BydGear.NEUTRAL;
        if (gear == GEAR_DRIVE) return BydGear.DRIVE;
        if (gear > 0 && (gear & FORWARD_MASK) != 0) return BydGear.FORWARD;
        return BydGear.UNKNOWN;
    }
}
