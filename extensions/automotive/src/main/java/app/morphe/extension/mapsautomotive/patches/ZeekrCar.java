package app.morphe.extension.mapsautomotive.patches;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Process;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Locale;

/**
 * Zeekr fork: the vehicle-data layer for Zeekr / Geely (ECARX) head units, in place of BYD's proprietary SDK.
 * <p>
 * Zeekr runs Android Automotive with the standard {@code android.car} framework, so the signals come from
 * {@code CarPropertyManager} and standard {@code VehiclePropertyIds}, not from {@code android.hardware.bydauto.*}.
 * Verified present on the Zeekr 9X (OS 7.2.5b, Android 12L): speed, gear, ignition, EV battery level and capacity,
 * range remaining, outside temperature and charging (port connected + charge rate; the constants below).
 * <p>
 * Everything here is reflection against {@code android.car} (a boot-classpath shared library on AAOS), the same way
 * {@link CarSpeedProbe} connects, so the extension needs no compile-time dependency on the car API and degrades to
 * "unavailable" on a head unit without it. Read-only: named getters only, no setter, no listener registration into
 * Maps. The Car is made with a lifecycle listener (the variant without one ends the process when the car service
 * restarts), and the property manager is fetched again after a reconnect.
 * <p>
 * The car properties are privileged; the patched app holds them only once a system grant gives them to it (the
 * install guide grants them from root in plfix.sh). Without the grant each read fails and the Zeekr features stay off,
 * exactly like BYD battery without its SDK.
 */
@SuppressWarnings({"unused", "deprecation"})
final class ZeekrCar {
    private static final String TAG = "MorpheZeekrCar";

    /** Standard android.car VehiclePropertyIds (decimal), all verified present on the Zeekr 9X VHAL. */
    static final int PERF_VEHICLE_SPEED = 291504647;        // m/s, float, CONTINUOUS
    static final int PERF_ODOMETER = 291504644;             // km, float
    static final int GEAR_SELECTION = 289408000;            // int bitflag
    static final int CURRENT_GEAR = 289408001;              // int bitflag
    static final int IGNITION_STATE = 289408009;            // int
    static final int EV_BATTERY_LEVEL = 291504905;          // Wh, float (current remaining energy)
    static final int INFO_EV_BATTERY_CAPACITY = 291504390;  // Wh, float (nominal usable capacity), STATIC
    static final int RANGE_REMAINING = 291504904;           // m, float
    static final int ENV_OUTSIDE_TEMPERATURE = 291505923;   // °C, float
    static final int EV_BATTERY_CHARGE_RATE = 291504908;    // mW, float (EV_BATTERY_INSTANTANEOUS_CHARGE_RATE)
    static final int EV_CHARGE_PORT_CONNECTED = 287310603;  // boolean
    static final int EV_CHARGE_PORT_OPEN = 287310602;       // boolean
    static final int FUEL_LEVEL = 291504903;                // ml, float (0 on this BEV)

    /** GLOBAL area: the signals above are whole-vehicle, area id 0. */
    private static final int GLOBAL_AREA = 0;

    /** The car permissions the reads need; granted to the patched app from root (install guide). */
    static final String[] CAR_PERMISSIONS = {
            "android.car.permission.CAR_SPEED",
            "android.car.permission.CAR_POWERTRAIN",
            "android.car.permission.CAR_ENERGY",
            "android.car.permission.CAR_ENERGY_PORTS",
            "android.car.permission.CAR_EXTERIOR_ENVIRONMENT",
    };

    /** How long Car.createCar may wait for the car service, on the worker thread. */
    private static final long CAR_WAIT_MS = 3000;

    private static volatile boolean started;
    private static volatile Object car;
    private static volatile Object propertyManager;
    /** Bumped on every car-service disconnect so a manager fetched across one is discarded. */
    private static volatile int carGeneration;
    private static Handler handler;
    private static Method createCar, isConnected, getCarManager, disconnectCar;
    private static Method getFloatProperty, getIntProperty, getBooleanProperty, getCarPropertyConfig;
    private static volatile String status = "not started";

    private ZeekrCar() {
    }

    /** A short status for the log and the report. */
    static String status() {
        return status;
    }

    /**
     * Whether this head unit is a Zeekr / Geely (ECARX) one, so the Zeekr data layer should run in place of BYD's.
     * Build identity first (cheap, no car service); the actual reads still degrade to off if the grant is missing.
     */
    static boolean isZeekr() {
        String brand = lower(Build.BRAND);
        String manufacturer = lower(Build.MANUFACTURER);
        String product = lower(Build.PRODUCT);
        String fingerprint = lower(Build.FINGERPRINT);
        for (String s : new String[]{brand, manufacturer, product, fingerprint}) {
            if (s.contains("zeekr") || s.contains("geely") || s.contains("ecarx") || s.contains("lynkco")) return true;
        }
        return false;
    }

    private static String lower(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT);
    }

    /** True once a Car has been made (not necessarily connected right now). */
    static boolean ready() {
        return car != null;
    }

    /** Whether the app holds every car permission the reads need. */
    static boolean hasPermissions(Context context) {
        if (context == null) return false;
        for (String permission : CAR_PERMISSIONS) {
            if (context.checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) return false;
        }
        return true;
    }

    /**
     * Makes the Car (once per process) on a background thread of its own. Safe to call more than once. Never throws.
     */
    static synchronized void start(Context context) {
        if (started || context == null) return;
        started = true;
        try {
            HandlerThread thread = new HandlerThread(TAG, Process.THREAD_PRIORITY_BACKGROUND);
            thread.start();
            handler = new Handler(thread.getLooper());
            connectCar(context.getApplicationContext());
        } catch (Throwable error) {
            status = "start error " + BydEnergyReader.describe(error);
        }
    }

    /** Car.createCar(Context, Handler, long, CarServiceLifecycleListener): never the variant that ends its process. */
    private static void connectCar(Context context) {
        Object made = null;
        try {
            Class<?> carClass = Class.forName("android.car.Car");
            Class<?> listenerType = Class.forName("android.car.Car$CarServiceLifecycleListener");
            createCar = carClass.getMethod("createCar", Context.class, Handler.class, long.class, listenerType);
            isConnected = carClass.getMethod("isConnected");
            getCarManager = carClass.getMethod("getCarManager", String.class);
            disconnectCar = carClass.getMethod("disconnect");
            Object listener = Proxy.newProxyInstance(
                    listenerType.getClassLoader(), new Class<?>[]{listenerType}, (proxy, method, args) -> {
                        switch (method.getName()) {
                            case "onLifecycleChanged":
                                // Not ready: the car service went away; the Car connects again by itself.
                                if (!(args != null && args.length > 1 && Boolean.TRUE.equals(args[1]))) {
                                    propertyManager = null;
                                    carGeneration++;
                                }
                                return null;
                            case "hashCode":
                                return System.identityHashCode(proxy);
                            case "equals":
                                return args != null && args.length == 1 && proxy == args[0];
                            case "toString":
                                return "MorpheZeekrCar car lifecycle";
                            default:
                                return null;
                        }
                    });
            made = createCar.invoke(null, context, handler, CAR_WAIT_MS, listener);
            if (made == null) {
                status = "Car.createCar returned null";
                return;
            }
            car = made;
            status = "Car made";
        } catch (Throwable error) {
            status = "connect error " + BydEnergyReader.describe(cause(error));
            disconnect(made);
        }
    }

    private static boolean connected(Object made) {
        try {
            return made != null && Boolean.TRUE.equals(isConnected.invoke(made));
        } catch (Throwable error) {
            return false;
        }
    }

    /** The property manager of a connected Car, re-fetched after a reconnect; null when not connected. */
    private static Object manager() {
        Object cached = propertyManager;
        if (cached != null) return cached;
        Object made = car;
        int fetchedIn = carGeneration;
        try {
            if (!connected(made)) {
                status = "not connected";
                return null;
            }
            Object m = getCarManager.invoke(made, "property");
            if (m == null) {
                status = "no property manager";
                return null;
            }
            if (getFloatProperty == null) {
                Class<?> type = m.getClass();
                getFloatProperty = type.getMethod("getFloatProperty", int.class, int.class);
                getIntProperty = type.getMethod("getIntProperty", int.class, int.class);
                getBooleanProperty = type.getMethod("getBooleanProperty", int.class, int.class);
                getCarPropertyConfig = type.getMethod("getCarPropertyConfig", int.class);
            }
            if (fetchedIn != carGeneration) {
                status = "not connected";
                return null;
            }
            propertyManager = m;
            status = "connected";
            return m;
        } catch (Throwable error) {
            status = "manager error " + BydEnergyReader.describe(cause(error));
            car = null;
            disconnect(made);
            return null;
        }
    }

    /** Whether the car lists a property (its VHAL exposes it), once a manager exists. Null-safe. */
    static boolean listed(int propId) {
        Object m = manager();
        if (m == null) return false;
        try {
            return getCarPropertyConfig.invoke(m, propId) != null;
        } catch (Throwable error) {
            return false;
        }
    }

    /** A float property's value, or NaN when it cannot be read now. Never throws. */
    static double getFloat(int propId) {
        Object m = manager();
        if (m == null) return Double.NaN;
        try {
            Object value = getFloatProperty.invoke(m, propId, GLOBAL_AREA);
            return value instanceof Number ? ((Number) value).doubleValue() : Double.NaN;
        } catch (Throwable error) {
            return Double.NaN;
        }
    }

    /** An int property's value, or {@link Integer#MIN_VALUE} when it cannot be read now. Never throws. */
    static int getInt(int propId) {
        Object m = manager();
        if (m == null) return Integer.MIN_VALUE;
        try {
            Object value = getIntProperty.invoke(m, propId, GLOBAL_AREA);
            return value instanceof Number ? ((Number) value).intValue() : Integer.MIN_VALUE;
        } catch (Throwable error) {
            return Integer.MIN_VALUE;
        }
    }

    /** A boolean property's value, or null when it cannot be read now. Never throws. */
    static Boolean getBoolean(int propId) {
        Object m = manager();
        if (m == null) return null;
        try {
            Object value = getBooleanProperty.invoke(m, propId, GLOBAL_AREA);
            return value instanceof Boolean ? (Boolean) value : null;
        } catch (Throwable error) {
            return null;
        }
    }

    /** Vehicle speed in km/h (from PERF_VEHICLE_SPEED m/s), or NaN. */
    static double speedKmh() {
        double ms = getFloat(PERF_VEHICLE_SPEED);
        return Double.isNaN(ms) ? Double.NaN : Math.abs(ms) * 3.6;
    }

    /**
     * Whether the car is charging now: the charge port is connected and some charge power flows. There is no explicit
     * charge-state enum on this VHAL, so it is inferred. Null when neither signal can be read.
     */
    static Boolean charging() {
        Boolean connected = getBoolean(EV_CHARGE_PORT_CONNECTED);
        if (connected == null) return null;
        if (!connected) return Boolean.FALSE;
        double rate = getFloat(EV_BATTERY_CHARGE_RATE);
        return Double.isNaN(rate) ? Boolean.TRUE : (Math.abs(rate) > 0);
    }

    private static void disconnect(Object made) {
        if (made == null || disconnectCar == null) return;
        try {
            disconnectCar.invoke(made);
        } catch (Throwable ignored) {
        }
    }

    private static Throwable cause(Throwable error) {
        return error != null && error.getCause() != null ? error.getCause() : error;
    }
}
