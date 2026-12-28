package app.morphe.extension.mapsautomotive.patches;

import android.content.Context;
import android.os.SystemClock;

/**
 * Zeekr fork: the traction-battery and odometer source for {@link BydBatteryPatch}, in place of the BYD SDK
 * ({@link BydEnergyReader}) or the TS car adapter ({@link TsEnergyReader}). Reads the standard Android Automotive
 * {@code CarPropertyManager} through {@link ZeekrCar}.
 * <ul>
 * <li>SOC % = EV_BATTERY_LEVEL (Wh) / INFO_EV_BATTERY_CAPACITY (Wh) × 100. Capacity is STATIC, read once.</li>
 * <li>Remaining energy kWh = EV_BATTERY_LEVEL / 1000.</li>
 * <li>Odometer 0.1 km = PERF_ODOMETER (km) × 10.</li>
 * <li>Speed km/h = PERF_VEHICLE_SPEED, carried in the sample for the map display (data only).</li>
 * </ul>
 * Read-only, never throws out of {@link #read()} except to match the interface. The consumption tables and the
 * finer SOC counter that the BYD SDK offers are left unset; Maps' EV forecast then falls back to its own model until a
 * Zeekr energy model is added (phase 2). The first few reads are logged raw so the Wh/km scaling can be checked on the car.
 */
final class ZeekrEnergyReader implements BydBatterySource {
    private static final String TAG = "MorpheZeekrBattery";

    /** INFO_EV_BATTERY_CAPACITY is STATIC; cache it once in Wh. NaN until read. */
    private double capacityWh = Double.NaN;
    private int logged;

    @Override
    public String init(Context context) {
        ZeekrCar.start(context);
        boolean perms = ZeekrCar.hasPermissions(context);
        String status = "ZeekrCar " + ZeekrCar.status() + (perms ? "" : " (car permissions NOT granted)");
        ReportLog.i(TAG, "Zeekr battery source init: " + status);
        return status;
    }

    @Override
    public boolean ready() {
        return ZeekrCar.ready();
    }

    private double capacityWh() {
        if (!(capacityWh > 0)) {
            double wh = ZeekrCar.getFloat(ZeekrCar.INFO_EV_BATTERY_CAPACITY);
            if (wh > 0) capacityWh = wh;
        }
        return capacityWh;
    }

    @Override
    public BydEnergyReader.Sample read() throws Exception {
        if (!ready()) return null;
        double levelWh = ZeekrCar.getFloat(ZeekrCar.EV_BATTERY_LEVEL);
        double capWh = capacityWh();
        double odometerKm = ZeekrCar.getFloat(ZeekrCar.PERF_ODOMETER);
        double speedKmh = ZeekrCar.speedKmh();

        if (logged < 3) {
            logged++;
            ReportLog.i(TAG, "raw levelWh=" + levelWh + " capWh=" + capWh + " odoKm=" + odometerKm + " speedKmh=" + speedKmh);
        }

        if (Double.isNaN(levelWh) || !(capWh > 0) || Double.isNaN(odometerKm)) return null;

        BydEnergyReader.Sample sample = new BydEnergyReader.Sample();
        sample.elapsed = SystemClock.elapsedRealtime();
        sample.wall = System.currentTimeMillis();
        sample.soc = levelWh / capWh * 100.0;
        sample.energy = levelWh / 1000.0;
        sample.raw = -1;                                   // no finer SOC counter on this VHAL
        sample.mileage = (int) Math.round(odometerKm * 10.0);
        if (!Double.isNaN(speedKmh)) sample.speedKmh = speedKmh;
        sample.telemetryStatus = "zeekr_car_property";

        // Match BydEnergyReader.read()'s validity gate: SOC 0..100, energy 0..150 kWh, odometer > 0.
        if (!valid(sample.soc, 0, 100) || !valid(sample.energy, 0, 150) || sample.mileage <= 0) return null;
        return sample;
    }

    private static boolean valid(double value, double low, double high) {
        return !Double.isNaN(value) && value >= low && value <= high;
    }
}
