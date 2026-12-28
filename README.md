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
3. Open Gear Market, put the phone in the headset and enter your list address.

## Your app list

Example app list: https://raw.githubusercontent.com/Poyrik/GearMarket/refs/heads/main/example-list.json
On every launch the app asks for the address of a JSON list (see `example-list.json`). The last one
that worked is filled in, so you can just click **Load**. To avoid typing in VR, copy the address on
the phone first and click **Paste**.

Each app needs a `name` and a direct https `url` to a single APK. `description` is optional.
`package` and `sha256` are optional too, but add them if you can: the app then refuses a file that
does not match. Without them it installs whatever the link serves, so only use lists you trust.
Split APKs and separate OBB data are not handled.

## Not yet tested
Nothing has run on a phone or headset. The C++ has only been type-checked, not built. If the panel is upside
down, set `FLIP_V` to -1 in `app/src/main/cpp/vr.cpp`.
