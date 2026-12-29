package com.google.android.googlequicksearchbox;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;

import java.util.ArrayList;

/**
 * Minimal stand-in for the Google app's voice proxy.
 *
 * The patched automotive Google Maps only shows its microphone button when the
 * intent "com.google.android.search.core.action.PROXY_VOICE_BUTTON", targeted at
 * package com.google.android.googlequicksearchbox, resolves to an activity
 * (Maps checks this with PackageManager.resolveActivity). The Google app is not
 * installed on this head unit, so the button stays hidden.
 *
 * This activity claims that intent (hence the Google package name - it is the
 * exact name Maps hard-codes as the target) and, instead of running the Google
 * assistant overlay, launches the system speech recognizer
 * (android.speech.action.RECOGNIZE_SPEECH, served here by Google TTS) and feeds
 * the recognized text back to the patched Maps as a "geo:0,0?q=..." search.
 */
public class VoiceShim extends Activity {

    private static final String TAG = "MapsVoiceShim";
    private static final int REQ_RECOGNIZE = 4711;
    private static final String MAPS_PKG = "app.morphe.android.apps.maps.automotive";

    private static final String ACTION_RECOGNIZE = "android.speech.action.RECOGNIZE_SPEECH";
    private static final String EXTRA_LANGUAGE_MODEL = "android.speech.extra.LANGUAGE_MODEL";
    private static final String LANGUAGE_MODEL_FREE_FORM = "free_form";
    private static final String EXTRA_PROMPT = "android.speech.extra.PROMPT";
    private static final String EXTRA_RESULTS = "android.speech.extra.RESULTS";
    private static final String ACTION_CANCEL =
            "com.google.android.search.core.action.PROXY_VOICE_CANCEL";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        final Intent in = getIntent();
        final String action = in != null ? in.getAction() : null;

        // Maps fires the cancel intent when it dismisses the voice session; just close.
        if (ACTION_CANCEL.equals(action)) {
            finish();
            return;
        }

        try {
            Intent recognize = new Intent(ACTION_RECOGNIZE);
            recognize.putExtra(EXTRA_LANGUAGE_MODEL, LANGUAGE_MODEL_FREE_FORM);
            recognize.putExtra(EXTRA_PROMPT, "Mów, aby wyszukać");
            startActivityForResult(recognize, REQ_RECOGNIZE);
        } catch (Exception e) {
            Log.w(TAG, "No speech recognizer activity available", e);
            finish();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        try {
            if (requestCode == REQ_RECOGNIZE && resultCode == RESULT_OK && data != null) {
                ArrayList<String> results = data.getStringArrayListExtra(EXTRA_RESULTS);
                if (results != null && !results.isEmpty()) {
                    String query = results.get(0);
                    if (query != null && query.trim().length() > 0) {
                        Intent search = new Intent(Intent.ACTION_VIEW,
                                Uri.parse("geo:0,0?q=" + Uri.encode(query)));
                        search.setPackage(MAPS_PKG);
                        search.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        startActivity(search);
                    }
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Failed to hand voice result to Maps", e);
        }
        finish();
    }
}
