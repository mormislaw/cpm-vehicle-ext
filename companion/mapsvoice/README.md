# Maps Voice — voice-search companion for the automotive Maps

A tiny stand-in for the Google app's voice proxy, so the **Voice search button** patch's microphone
actually does something on a head unit that has no Google app installed.

## Why it exists

The patched automotive Google Maps only shows its microphone, and on a tap fires the intent
`com.google.android.search.core.action.PROXY_VOICE_BUTTON` **targeted at package
`com.google.android.googlequicksearchbox`** (the Google app). That package is not installed on a
Morphe MicroG head unit, so:

- the mic is hidden (the *Voice search button* patch forces it visible), and
- even forced visible, a tap would resolve to nothing.

Maps hard-codes that target package, so the handler **must** use that exact package name — that is the
only reason this app carries the Google package name. It is a local compatibility shim, not the Google
app: a single transparent activity, debug-signed, that you install on your own head unit.

## What it does

1. Claims `PROXY_VOICE_BUTTON` (and `PROXY_VOICE_CANCEL`) for `com.google.android.googlequicksearchbox`.
2. On tap, launches the system speech recognizer (`android.speech.action.RECOGNIZE_SPEECH`, served by
   Google's Speech Services / Google TTS — install it and download a language for on-device use).
3. Hands the recognized text back to the patched Maps as a `geo:0,0?q=<text>` search.

## Build & install

```bat
companion\mapsvoice\build.bat
adb install -r -g companion\mapsvoice\build\mapsvoice.apk
```

It installs like any app and survives reboots. To remove it:
`adb uninstall com.google.android.googlequicksearchbox` (the mic then does nothing until reinstalled;
disable the *Voice search button* patch to hide it again).
