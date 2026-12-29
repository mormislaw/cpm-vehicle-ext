package app.morphe.extension.mapsautomotive.patches;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.os.Parcel;

/**
 * Zeekr fork: the real traction-battery / fuel / range source, read from Zeekr's own SOA bus rather than the standard
 * Android Automotive {@code CarPropertyManager}. On this plug-in hybrid the AAOS EV properties are static placeholders
 * (EV_BATTERY_LEVEL == INFO_EV_BATTERY_CAPACITY, a constant), so the displayed state of charge and the ranges are taken
 * from the Zeekr SOA service instead, where they match the dashboard exactly.
 * <p>
 * The SOA service ({@code com.zeekrlife.soa/.SoaService}, system uid, registered as {@code soa_service}) is exported
 * with no permission guard, so a normal app may use it. Its client library is a boot-classpath class blocked from a
 * sideloaded app by the hidden-API policy, so this talks to the binder directly with public {@link Parcel} /
 * {@link IBinder#transact} calls only — no boot-classpath classes, no reflection, no permissions, no root. Verified
 * on the Zeekr 9X (OS 7.2.5b): SOC, EV range, fuel range and total range all match the instrument cluster.
 * <p>
 * Read-only. Every method is null-safe and never throws out. Values are cached nowhere; each getter does one binder
 * round trip (called at the battery worker's 10 s cadence, never on the map's fast path — speed stays on
 * {@link ZeekrCar}).
 */
@SuppressWarnings("unused")
final class ZeekrSoa {
    private static final String TAG = "MorpheZeekrSoa";

    /** SOA service identity (com.zeekrlife.soalib.ISoa / com.zeekrlife.soa). */
    private static final String SOA_PACKAGE = "com.zeekrlife.soa";
    private static final String SOA_ACTION = "com.zeekrlife.soalib.ISoa";
    private static final String ISOA_DESCRIPTOR = "com.zeekrlife.soalib.ISoa";
    private static final String IPROP_DESCRIPTOR = "com.zeekrlife.soalib.property.ISoaProperty";
    /** ISoa.getSoaService(String) / ISoaProperty.getProperty(int,int) transaction codes. */
    private static final int TX_GET_SOA_SERVICE = 1;
    private static final int TX_GET_PROPERTY = 4;
    /** SoaPropertyZone.ZONE_ALL (whole vehicle). */
    private static final int ZONE_ALL = Integer.MIN_VALUE;
    /** SoaPropertyValue.STATUS_AVAILABLE. */
    private static final int STATUS_AVAILABLE = 0;

    /** SOA property ids (from com.zeekrlife.soalib.SoaPropertyIds), verified on the Zeekr 9X. */
    static final int DISP_HV_BATT_LV = 847348993;          // displayed SOC %, Float (e.g. 66.0)
    static final int ELEC_DST_TO_EMPTY = 843158274;        // EV range km, Int
    static final int FUEL_DST_TO_EMPTY = 843158275;        // fuel range km, Int
    static final int COMBINED_DST_TO_EMPTY = 843158273;    // total range km, Int

    private static volatile Context appContext;
    private static volatile IBinder soaBinder;        // com.zeekrlife.soalib.ISoa
    private static volatile IBinder propertyBinder;    // com.zeekrlife.soalib.property.ISoaProperty
    private static volatile boolean bound;
    private static volatile String status = "not started";

    private static final ServiceConnection CONNECTION = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            soaBinder = service;
            propertyBinder = null; // fetched lazily on first read
            status = "connected";
            ReportLog.i(TAG, "SOA service connected: " + name);
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            soaBinder = null;
            propertyBinder = null;
            status = "disconnected";
        }
    };

    private ZeekrSoa() {
    }

    static String status() {
        return status;
    }

    /** Binds the SOA service once. Safe to call repeatedly. Never throws. */
    static synchronized void start(Context context) {
        if (bound || context == null) return;
        appContext = context.getApplicationContext();
        try {
            Intent intent = new Intent(SOA_ACTION).setPackage(SOA_PACKAGE);
            bound = appContext.bindService(intent, CONNECTION, Context.BIND_AUTO_CREATE);
            status = bound ? "binding" : "bind refused";
            if (!bound) ReportLog.w(TAG, "bindService(" + SOA_PACKAGE + ") refused");
        } catch (Throwable error) {
            status = "bind error " + BydEnergyReader.describe(error);
        }
    }

    /** True once the service is connected and the property binder is reachable. */
    static boolean ready() {
        return soaBinder != null;
    }

    /** The {@code property} sub-service binder, fetched once per connection. Null when not reachable now. */
    private static IBinder property() {
        IBinder cached = propertyBinder;
        if (cached != null) return cached.isBinderAlive() ? cached : (propertyBinder = null);
        IBinder soa = soaBinder;
        if (soa == null) return null;
        Parcel data = Parcel.obtain(), reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(ISOA_DESCRIPTOR);
            data.writeString("property");
            soa.transact(TX_GET_SOA_SERVICE, data, reply, 0);
            reply.readException();
            IBinder p = reply.readStrongBinder();
            propertyBinder = p;
            return p;
        } catch (Throwable error) {
            status = "property error " + BydEnergyReader.describe(error);
            return null;
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    /**
     * One SOA property read, returning the raw value (Float or Integer) when the service reports it available, else
     * null. Only Float/Integer values are parsed (every id above is one); a String value is not expected and would be
     * returned null. Never throws.
     */
    private static Object read(int propId) {
        IBinder prop = property();
        if (prop == null) return null;
        Parcel data = Parcel.obtain(), reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(IPROP_DESCRIPTOR);
            data.writeInt(propId);
            data.writeInt(ZONE_ALL);
            prop.transact(TX_GET_PROPERTY, data, reply, 0);
            reply.readException();
            if (reply.readInt() == 0) return null; // no SoaPropertyValue
            reply.readInt();                        // propertyId
            reply.readInt();                        // areaId
            int propertyStatus = reply.readInt();   // status
            reply.readLong();                       // timestamp
            reply.readString();                     // value class name
            if (propertyStatus != STATUS_AVAILABLE) return null;
            return reply.readValue(ZeekrSoa.class.getClassLoader());
        } catch (Throwable error) {
            status = "read error " + BydEnergyReader.describe(error);
            propertyBinder = null; // force a re-fetch next time
            return null;
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    /** A SOA property as a double, or NaN when it cannot be read now. */
    static double getDouble(int propId) {
        Object value = read(propId);
        return value instanceof Number ? ((Number) value).doubleValue() : Double.NaN;
    }

    /** A SOA property as an int, or {@link Integer#MIN_VALUE} when it cannot be read now. */
    static int getInt(int propId) {
        Object value = read(propId);
        return value instanceof Number ? ((Number) value).intValue() : Integer.MIN_VALUE;
    }
}
