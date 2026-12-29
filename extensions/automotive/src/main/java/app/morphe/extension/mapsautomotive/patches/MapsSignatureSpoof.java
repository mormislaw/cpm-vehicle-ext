package app.morphe.extension.mapsautomotive.patches;

import java.util.Locale;

/**
 * The genuine Google Maps identity used in the request identity headers, so Google's backend authorizes this
 * repackaged, MicroG-spoofed build <em>without a signed-in Google account</em>.
 * <p>
 * MicroG spoofs the signing certificate to Maps at the {@code PackageManager} level (manifest metadata), but it cannot
 * change the app's own package name, so Maps otherwise sends its repackaged name in {@code X-Android-Package} and
 * Google's Maps API rejects the anonymous request. {@code MapsIdentityHeadersPatch} rewrites the two header writes to
 * call the methods here, giving the original package name and the original certificate fingerprint instead.
 */
@SuppressWarnings("unused")
public final class MapsSignatureSpoof {
    /** The stock Google Maps package. */
    private static final String ORIGINAL_PACKAGE = "com.google.android.apps.maps";
    /** SHA-1 of the stock Google Maps signing certificate (the one MicroG spoofs to Maps), as X-Android-Cert wants it. */
    private static final String LOWER_SHA1 = "38918a453d07199354f8b19af05ec6562ced5788";
    private static final String UPPER_SHA1 = LOWER_SHA1.toUpperCase(Locale.ROOT);

    private MapsSignatureSpoof() {
    }

    /** The value for the {@code X-Android-Package} header. */
    public static String packageHeaderValue() {
        return ORIGINAL_PACKAGE;
    }

    /** The value for the {@code X-Android-Cert} header, keeping the hexadecimal case Maps built the original with. */
    public static String certificateHeaderValue(Object previous) {
        if (previous instanceof String) {
            String value = (String) previous;
            if (value.length() == 40 && value.equals(value.toLowerCase(Locale.ROOT))) return LOWER_SHA1;
        }
        return UPPER_SHA1;
    }
}
