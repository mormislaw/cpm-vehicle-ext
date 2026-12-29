package app.morphe.extension.mapsautomotive.patches;

import android.content.Context;
import android.os.SystemClock;

/**
 * Zeekr fork: the traction-battery / range source for {@link BydBatteryPatch}, in place of the BYD SDK
 * ({@link BydEnergyReader}) or the TS car adapter ({@link TsEnergyReader}).
 * <p>
 * The Zeekr 9X is a plug-in hybrid, and on it the standard Android Automotive EV properties are static placeholders
 * (EV_BATTERY_LEVEL equals INFO_EV_BATTERY_CAPACITY, a constant), so a state of charge taken from them is meaningless.
 * The real, dashboard-matching state of charge and ranges live on Zeekr's own SOA bus, read here through
 * {@link ZeekrSoa}. Speed stays on the standard {@code CarProperty} path ({@link ZeekrCar}, CAR_SPEED), which is granted
 * and fast enough for the map's twice-a-second refresh.
 * <ul>
 * <li>SOC % = SOA {@code DISP_HV_BATT_LV} (the displayed state of charge, e.g. 66.0).</li>
 * <li>EV / fuel / total range km = SOA {@code *_DST_ESTIMD_TO_EMPTY} (carried for the record and phase-2 routing).</li>
 * <li>Speed km/h = {@code PERF_VEHICLE_SPEED} via {@link ZeekrCar}.</li>
 * </ul>
 * Because reliable pack energy (Wh) and capacity are not exposed, this reader does not feed Maps' EV routing energy
 * model; {@link BydBatteryPatch} takes the Zeekr display path (speed and battery on the map) directly from the sample.
 * Read-only, never throws out of {@link #read()} except to match the interface.
 */
final class ZeekrEnergyReader implements BydBatterySource {
    private static final String TAG = "MorpheZeekrBattery";

    private int logged;

    @Override
    public String init(Context context) {
        ZeekrCar.start(context);
        ZeekrSoa.start(context);
        boolean perms = ZeekrCar.hasPermissions(context);
        String status = "ZeekrCar " + ZeekrCar.status() + " / SOA " + ZeekrSoa.status()
                + (perms ? "" : " (speed permission CAR_SPEED not granted)");
        ReportLog.i(TAG, "Zeekr battery source init: " + status);
        return status;
    }

    @Override
    public boolean ready() {
        // The battery display needs the SOA state of charge; speed is a bonus on top of it.
        return ZeekrSoa.ready();
    }

    /** Vehicle speed in km/h from the standard CarProperty path, or NaN. Used on the map's fast refresh. */
    double speedKmh() {
        return ZeekrCar.speedKmh();
    }

    @Override
    public BydEnergyReader.Sample read() throws Exception {
        double soc = ZeekrSoa.getDouble(ZeekrSoa.DISP_HV_BATT_LV);
        int evRangeKm = ZeekrSoa.getInt(ZeekrSoa.ELEC_DST_TO_EMPTY);
        int fuelRangeKm = ZeekrSoa.getInt(ZeekrSoa.FUEL_DST_TO_EMPTY);
        double speedKmh = ZeekrCar.speedKmh();

        if (logged < 3) {
            logged++;
            ReportLog.i(TAG, "raw soc=" + soc + " evKm=" + evRangeKm + " fuelKm=" + fuelRangeKm + " speedKmh=" + speedKmh);
        }

        // Only the state of charge gates a reading; range and speed are optional extras.
        if (!valid(soc, 0, 100)) return null;

        BydEnergyReader.Sample sample = new BydEnergyReader.Sample();
        sample.elapsed = SystemClock.elapsedRealtime();
        sample.wall = System.currentTimeMillis();
        sample.soc = soc;
        sample.energy = Double.NaN;                        // no reliable pack Wh on this PHEV
        sample.raw = -1;
        sample.mileage = 0;                                // odometer is a privileged CarProperty, not read here
        if (!Double.isNaN(speedKmh)) sample.speedKmh = speedKmh;
        if (evRangeKm != Integer.MIN_VALUE && evRangeKm >= 0) sample.fuelRange = evRangeKm; // EV range (km) for the record
        sample.telemetryStatus = "zeekr_soa";
        return sample;
    }

    private static boolean valid(double value, double low, double high) {
        return !Double.isNaN(value) && value >= low && value <= high;
    }
}
