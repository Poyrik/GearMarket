# Gear Market

A floating VR list of games for Gear VR. Point the controller, click once to select, click again to
install through Shizuku. The back button opens the quit prompt.

## Signature file
If sideloaded Gear VR apps already run on your phone without one, skip this. Otherwise put your
`oculussig_<deviceid>` file in `app/src/main/assets/`.

## Build
GitHub Actions builds the APK on every push (`.github/workflows/build.yml`). Open the run under the
Actions tab and download `gearmarket-apk` (both APKs). Pushes to `main` also publish the APK under Releases.

Each run may sign the APK with a new debug key. If an update will not install, uninstall the old app
first.

The workflow uses Oculus Mobile SDK 1.32.0. Meta ended Gear VR support after 1.26.0, so if the app
builds but will not enter VR, try 1.26.0 from Meta.

To build locally, set `ovrSdk` in `gradle.properties` and build in Android Studio.

## Run
Both apps are VR only, with no flat screen.

| APK | Headset | Controller |
|---|---|---|
| `GearMarket-gearvr.apk` | Gear VR | Gear VR |
| `GearMarket-daydream.apk` | Daydream View, on a Daydream-ready phone with Google VR Services | Daydream |

1. Install the Shizuku app and start it. Below Android 11 (without root) this needs a computer with
   adb, again after every reboot.
2. In Shizuku, open the list of authorised apps and turn Gear Market on.
3. Open Gear Market and put the phone in the headset.

## Your game list
Edit `shared/assets/catalog.json` and rebuild. Each entry needs a direct https link to a single
APK, its real package name, and its SHA-256 (`sha256sum game.apk`, or on Windows
`certutil -hashfile game.apk SHA256`). Split APKs and games with separate OBB data are not handled.
Only list games you are allowed to distribute.

## Not yet tested
Nothing has run on a phone or headset. The C++ has only been type-checked, not built. If the panel is upside
down, set `FLIP_V` to -1 in `app/src/main/cpp/vr.cpp`.
