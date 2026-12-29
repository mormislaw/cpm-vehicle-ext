package app.morphe.extension.mapsautomotive.patches;

import android.view.View;

/** Small UI helpers the Maps patches call at runtime. */
public final class MapsUi {

    private MapsUi() {}

    /**
     * Hides the account button in Maps' search header. On this build the account is chosen in Maps'
     * Settings (and over the switch broadcast), so the header avatar is just dead weight; hiding it
     * also stops the account switcher that a tap would otherwise open.
     */
    public static void hideAccountButton(View view) {
        if (view != null) {
            view.setVisibility(View.GONE);
        }
    }
}
