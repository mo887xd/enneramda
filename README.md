# Moaad’s Tucson – OBD-II scanner app (Android)

Dark Tucson-style theme (Hyundai navy + cyan, parametric diamond header), RPM/speed gauges, live data,
read/clear fault codes. Needs a Bluetooth Classic ELM327 adapter paired with your phone.

## Get the APK (no Android Studio needed)
1. Make a free GitHub account → New repository (private is fine).
2. Unzip this project. On the repo page: Add file → Upload files → drag in everything inside the
   `MoaadsTucson` folder (including the `.github` folder) → Commit.
   If `.github` doesn’t upload: Add file → Create new file, name it `.github/workflows/build.yml`
   and paste the contents of that file.
3. Open the repo’s **Actions** tab → "Build APK" run (starts automatically; ~5 min).
4. Open the finished run → **Artifacts** → `MoaadsTucson-apk` → download, unzip → `app-debug.apk`.
5. Send the APK to your phone, allow "install unknown apps", install. If Play Protect warns
   (debug-signed app), choose Install anyway.

If the build fails, open the failed step, copy the red error lines, and send them to Claude.

## Use
Adapter in OBD port → ignition ON → open app → pick adapter → codes load automatically.
Clearing resets emissions readiness monitors; only clear after the repair. Generic OBD-II only
(engine/transmission P-codes), not Hyundai ABS/airbag/body modules.
