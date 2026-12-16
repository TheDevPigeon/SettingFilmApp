# SettingFilmApp

Android light meter for film cameras. Point the phone and it gives the balanced shutter speed (or f-stop) for your film's ISO.

- Pick film ISO and f-stop: the amber shutter speed is the balanced setting.
- Tap a shutter speed instead to get the f-stop for it.
- Tap the preview to spot meter there, double-tap to go back to center.
- Compensation slider: +1 = one stop more light.
- Calibrate once against a light meter you trust: phones differ by up to about a stop.

Build: `./gradlew assembleDebug` (needs the Android SDK), APK in `app/build/outputs/apk/debug/`.
