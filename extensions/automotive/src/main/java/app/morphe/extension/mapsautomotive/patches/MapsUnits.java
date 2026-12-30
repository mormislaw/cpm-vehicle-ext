package app.morphe.extension.mapsautomotive.patches;

import android.app.Activity;
import android.content.Context;
import android.view.View;

import org.json.JSONException;
import org.json.JSONObject;

import app.morphe.extension.shared.Utils;

/**
 * Whether Maps shows distances in miles or kilometres, for the texts of Maps Car (patch "BYD battery": its dialog and the
 * speed on the map). Maps has no setting for it on these cars: each route and place comes from Google with its unit, by
 * country. One method of Maps picks the unit of every distance text, and tells here what it picked from.
 * <p>
 * Only a unit that came with a distance counts. One without takes the unit of Maps' language (miles for English
 * (United States) in any country), so it says nothing about the country. Kilometres until a first unit came; the last one
 * is kept over a restart. Values in records, the report and the log stay in km.
 */
@SuppressWarnings("unused")
public final class MapsUnits {
    static final double KM_PER_MILE = 1.609344;
    private static final String TAG = "MorpheMapsUnits";
    private static final String PREFERENCES = "morphe_maps_units", KEY_MILES = "miles";
    private static final char NBSP = '\u00a0';

    /** A unit of Maps and what it is; the same one again, nearly every time, costs one comparison. */
    private static final class Picked {
        final Object unit;
        final boolean miles;

        Picked(Object unit, boolean miles) {
            this.unit = unit;
            this.miles = miles;
        }
    }

    /** The unit that counted last, null: none came in this process, the stored one counts. */
    private static volatile Picked current;
    private static volatile Boolean stored;
    private static volatile boolean loaded, unknown;
    private static volatile int changes;

    private MapsUnits() {
    }

    /**
     * Injection point: Maps picks the unit of a distance: the car's own unit setting [setting], else the unit [given]
     * with the distance (null without one). On Zeekr MapsUnitsHooks nulls [setting] (the head unit reports MILE in
     * DISTANCE_DISPLAY_UNITS; we ignore it and follow the route/locale), so [setting] arrives null here. Any thread,
     * often: cheap, never throws.
     */
    public static void picked(Object setting, Object given) {
        Object unit = setting != null ? setting : given;
        Picked before = current;
        if (unit == null || before != null && unit == before.unit) return;
        try {
            String name = ((Enum<?>) unit).name();
            // KILOMETERS, MILES and MILES_YARDS; REGIONAL says nothing.
            boolean miles = name.startsWith("MILES");
            if (!miles && !name.equals("KILOMETERS")) return;
            current = new Picked(unit, miles);
            if (before != null && before.miles != miles) changes++;
        } catch (Throwable error) {
            if (unknown) return;
            unknown = true;
            ReportLog.w(TAG, "unknown unit " + unit.getClass().getName(), error);
        }
    }

    /** Whether Maps shows miles. */
    static boolean miles() {
        Picked now = current;
        if (now != null) return now.miles;
        load();
        Boolean kept = stored;
        return kept != null && kept;
    }

    private static void load() {
        if (loaded) return;
        try {
            Context context = Utils.isContextSet() ? Utils.getContext() : null;
            if (context == null) return;
            android.content.SharedPreferences preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
            stored = preferences.contains(KEY_MILES) ? preferences.getBoolean(KEY_MILES, false) : null;
        } catch (RuntimeException error) {
            ReportLog.w(TAG, "stored unit unavailable", error);
        }
        loaded = true;
    }

    /** With each battery reading (10 s), not where Maps picks a unit: a new unit is written once. */
    static void store(Context context) {
        try {
            Picked picked = current;
            if (picked == null) return;
            Boolean now = picked.miles;
            load();
            if (now.equals(stored)) return;
            context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit().putBoolean(KEY_MILES, now).apply();
            stored = now;
            loaded = true;
            ReportLog.i(TAG, "Maps shows " + (now ? "miles" : "kilometres"));
        } catch (RuntimeException error) {
            ReportLog.w(TAG, "unit not stored", error);
        }
    }

    static Shown shown(boolean thai) {
        return new Shown(miles(), thai);
    }

    static JSONObject report() throws JSONException {
        Picked now = current;
        return new JSONObject()
                .put("shown", miles() ? "miles" : "km")
                .put("from_maps", now == null ? JSONObject.NULL : now.miles ? "miles" : "km")
                .put("changes", changes);
    }

    /** The names and numbers of one unit. */
    static final class Shown {
        final boolean miles, thai;
        /** "km", "km/h" and, with a no-break space or a plain one, "kWh/100 km". */
        final String distance, speed, per100, per100Plain;

        Shown(boolean miles, boolean thai) {
            this.miles = miles;
            this.thai = thai;
            distance = thai ? miles ? "ไมล์" : "กม." : miles ? "mi" : "km";
            speed = thai ? miles ? "ไมล์/ชม." : "กม./ชม." : miles ? "mph" : "km/h";
            per100Plain = miles ? "kWh/100 mi" : "kWh/100 km";
            per100 = per100Plain.replace(' ', NBSP);
        }

        /** A distance in km or a speed in km/h, in this unit. */
        double of(double km) {
            return miles ? km / KM_PER_MILE : km;
        }

        /** A consumption in kWh/100 km, in this unit. */
        double consumption(double kwhPer100Km) {
            return miles ? kwhPer100Km * KM_PER_MILE : kwhPer100Km;
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Units setting (row "Units" in Maps' Settings) + the forcing used by MapsUnitsHooks.
    //
    // Why: the Zeekr head unit reports DISTANCE_DISPLAY_UNITS = MILE (36) even though it is a metric-market
    // car (dashboard and pl-PL locale are metric), so Maps showed mph on its native speedometer. Nulling the
    // car setting in the distance-TEXT path (MapsUnitsHooks.followMapsUnits) fixed the texts but not the
    // speedometer, which takes its unit from a SEPARATE central reader (class gzc, registers a callback on the
    // property and resolves the unit for the whole app). This setting lets the user choose, and the hooks make
    // every unit follow it:
    //   AUTO   – ignore the car, follow the region/locale (metric in Poland): fixes the speedometer by default.
    //   KM     – always kilometres / km/h.
    //   MILES  – always miles / mph.
    // The choice is read once per process (Maps resolves the unit early and caches it), so it applies after a
    // restart, like "Driver side".

    static final String MODE_AUTO = "auto", MODE_KM = "km", MODE_MILES = "miles";
    private static final String[] MODES = {MODE_AUTO, MODE_KM, MODE_MILES};
    private static final String KEY_MODE = "mode";
    /** AAOS VehicleUnit: KILOMETER (0x23 = 35) and MILE (0x24 = 36); the raw values of DISTANCE_DISPLAY_UNITS. */
    private static final int UNIT_KM = 0x23, UNIT_MILE = 0x24;

    /** The mode this process uses, read at Maps' first ask; cached because Maps resolves the unit once. */
    private static volatile String modeApplied;

    /** The stored mode, read once per process. AUTO until a context is available. */
    static String mode() {
        String value = modeApplied;
        if (value != null) return value;
        if (!Utils.isContextSet()) return MODE_AUTO;
        value = storedMode(Utils.getContext());
        modeApplied = value;
        ReportLog.i(TAG, "Units mode " + value);
        return value;
    }

    /** The stored mode, AUTO when none or unknown. */
    static String storedMode(Context context) {
        try {
            String value = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getString(KEY_MODE, null);
            if (value != null) {
                for (String mode : MODES) if (mode.equals(value)) return value;
                ReportLog.w(TAG, "Ignoring unknown stored units mode " + value);
            }
        } catch (RuntimeException error) {
            ReportLog.w(TAG, "Could not read the units mode", error);
        }
        return MODE_AUTO;
    }

    /**
     * Injection point (MapsUnitsHooks.forceCarUnit): the raw DISTANCE_DISPLAY_UNITS value the central reader got
     * from the car. Returns the value every consumer (native speedometer included) should see: forced by the mode,
     * or in AUTO the unit Maps itself resolved for distances ({@link #miles()}, from the route/language, km by
     * default) — so the speedometer matches the distance texts. The car's own value is ignored because the Zeekr
     * reports MILE wrongly even in a metric region.
     */
    public static int carUnitInt(int raw) {
        String mode = mode();
        if (MODE_KM.equals(mode)) return UNIT_KM;
        if (MODE_MILES.equals(mode)) return UNIT_MILE;
        return miles() ? UNIT_MILE : UNIT_KM; // AUTO: follow what Maps shows for distances, not the car.
    }

    /**
     * Injection point (MapsUnitsHooks.followMapsUnits): the unit to use for distance texts. [km] and [mi] are the
     * KILOMETERS and MILES enum constants. KM/MILES force them; AUTO returns null so Maps falls through to the unit
     * that came with the distance and then the language (metric for a metric locale).
     */
    public static Object forcedUnit(Object km, Object mi) {
        String mode = mode();
        if (MODE_KM.equals(mode)) return km;
        if (MODE_MILES.equals(mode)) return mi;
        return null;
    }

    // The "pick" method on recent Maps builds (e.g. 300005.E, class qbi) is register-tight: there is no free
    // 4-bit register to load both unit constants at once for {@link #forcedUnit}. So the hook hands them over one
    // at a time, reusing a single register it already owns: forcedUnitKm stashes KILOMETERS, then forcedUnitResolve
    // takes MILES and returns the forced unit. The stash is thread-local because Maps formats distances off several
    // threads, and the two calls always run back to back on the same thread.
    private static final ThreadLocal<Object> stashedKm = new ThreadLocal<>();

    /** Injection point (MapsUnitsHooks.followMapsUnits), first of the pair: remember the KILOMETERS constant. */
    public static void forcedUnitKm(Object km) {
        stashedKm.set(km);
    }

    /**
     * Injection point (MapsUnitsHooks.followMapsUnits), second of the pair: [mi] is the MILES constant; the
     * KILOMETERS one was stashed by {@link #forcedUnitKm}. Same result as {@link #forcedUnit}: KM/MILES force a
     * constant, AUTO returns null. Always clears the stash.
     */
    public static Object forcedUnitResolve(Object mi) {
        Object km = stashedKm.get();
        stashedKm.remove();
        String mode = mode();
        if (MODE_KM.equals(mode)) return km;
        if (MODE_MILES.equals(mode)) return mi;
        return null;
    }

    // ---- Settings row ----

    /** Injection point: the row title. */
    public static String getSettingsTitle(Context context) {
        return UiDensityPatch.isThai(context) ? "หน่วย" : "Units";
    }

    /** Injection point: the row subtitle, the current choice. */
    public static String getSettingsSummary(Context context) {
        return modeLabel(context, storedMode(context));
    }

    /** Injection point: the row's click action. */
    public static Runnable getSettingsAction(Context context, View container) {
        return () -> showChooser(context, container);
    }

    private static void showChooser(Context context, View container) {
        Activity activity = UiDensityPatch.findActivity(context);
        if (activity == null && container != null) activity = UiDensityPatch.findActivity(container.getContext());
        if (activity == null || activity.isFinishing()) {
            ReportLog.w(TAG, "No activity for the units chooser: " + context);
            return;
        }
        Activity host = activity;
        boolean thai = UiDensityPatch.isThai(host);
        String current = storedMode(host);
        String[] labels = new String[MODES.length];
        int checked = 0;
        for (int index = 0; index < MODES.length; index++) {
            labels[index] = modeLabel(host, MODES[index]);
            if (MODES[index].equals(current)) checked = index;
        }
        new M3.Builder(host)
                .setTitle(getSettingsTitle(host))
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    dialog.dismiss();
                    if (MODES[which].equals(current)) return;
                    confirmRestart(host, MODES[which]);
                })
                .setNegativeButton(thai ? "ยกเลิก" : "Cancel", null)
                .show();
    }

    // Maps resolves and caches the unit early, so it restarts to use a new choice.
    private static void confirmRestart(Activity activity, String mode) {
        boolean thai = UiDensityPatch.isThai(activity);
        String label = modeLabel(activity, mode);
        new M3.Builder(activity)
                .setTitle(getSettingsTitle(activity))
                .setMessage(thai
                        ? "Maps จะเริ่มใหม่เพื่อใช้ " + label + " การนำทางที่กำลังทำงานจะหยุด"
                        : "Maps restarts to use " + label + ". Active navigation stops.")
                .setPositiveButton(thai ? "เริ่มใหม่" : "Restart", (dialog, which) -> {
                    // commit, not apply: the process exits right after.
                    boolean saved = activity.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
                            .edit().putString(KEY_MODE, mode).commit();
                    ReportLog.i(TAG, "Units mode set to " + mode + " (saved " + saved + "), restarting");
                    Utils.restartApp(activity);
                })
                .setNegativeButton(thai ? "ยกเลิก" : "Cancel", null)
                .show();
    }

    private static String modeLabel(Context context, String mode) {
        boolean thai = UiDensityPatch.isThai(context);
        if (MODE_KM.equals(mode)) return thai ? "กิโลเมตร (กม., กม./ชม.)" : "Kilometers (km, km/h)";
        if (MODE_MILES.equals(mode)) return thai ? "ไมล์ (ไมล์, ไมล์/ชม.)" : "Miles (mi, mph)";
        String shown = miles() ? (thai ? "ไมล์" : "miles") : (thai ? "กิโลเมตร" : "km");
        return thai ? "อัตโนมัติ (ตาม Maps: " + shown + ")" : "Auto (follows Maps: " + shown + ")";
    }
}
