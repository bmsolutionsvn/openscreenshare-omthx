<p align="center"><img src="docs/logo.svg" width="128" alt="OMT Screen logo"></p>

# Open ScreenShare OMT-HX

Share an Android phone's screen **and game sound** over the network as an **OMT-HX** source (Open Media Transport, High Efficiency). It's built for capturing mobile games into a live production without the frame drops and in-game lag that phone casting causes.

The app is **OMT Screen**. It's the sister of [Open Camera OMT-HX](https://github.com/bmsolutionsvn/opencamera-omthx), which does the same for the phone's camera.

## Features

- **Hardware encoding.** The screen renders straight into the phone's H.265 (HEVC) encoder, or H.264 when the phone has no HEVC encoder. The app never touches the pixels, so the game keeps its frame rate.
- **The phone's own shape.** A 21:9 phone sends 21:9 at its native resolution. When the encoder can't keep up, the size is scaled down evenly, with the shape kept.
- **60 fps** by default; 30, 60, 90 or 120 where the display and the encoder can do it. A still screen keeps sending frames.
- **Fit to the Wi-Fi.** Cap the short side at Native, 1440, 1080 or 720; the phone's shape is kept in both orientations.
- **Codec and keyframe under your control.** Auto, H.265 or H.264, and a 0.5 s, 1 s or 2 s keyframe interval.
- **Live stats and warnings.** A live card shows fps, bitrate, dropped and recovered frames, viewers, sound, battery and phone temperature, with a banner when the phone is hot or the battery is low.
- **Named presets.** Save a named setup per event and load it back on any phone; anything the phone cannot do falls back to what it can.
- **Game sound** as standard OMT audio (32-bit float, 48 kHz stereo), in sync with the picture.
- **Encodes only while someone watches.** With no viewer connected, nothing is captured or encoded. Encoding stops 5 s after the last viewer leaves.
- **Game-only sharing on Android 14+.** Choose the game app in Android's prompt, and notifications, the status bar and other apps never reach the stream.
- **Automatic discovery.** The phone appears on the network by DNS-SD (`_omt._tcp`) under its name, default `<phone model> (Screen)`.
- **Sound meter** on the phone and a live status line: sent size and rate, viewer count, network.

## How the feed reaches vMix

```
Phone (OMT-HX) ──► BreadCamera or OMT-Bridge on the PC ──► vMix (plain OMT or NDI)
```

vMix can't decode OMT-HX itself. BreadCamera or OMT-Bridge converts it, picture and sound. Any OMT-HX receiver works, for example the OBS `omtplugin` with OMT-HX.

## Requirements

- Android 10 (API 29) or later, arm64-v8a. Game-only sharing needs Android 14.
- A **5 GHz or Wi-Fi 6 router**, or a **USB-C Ethernet adapter with charging pass-through**.
- Bandwidth: about **40 Mbps per phone** at Medium quality, 2400×1080 60 fps (Low 19, High 54). Ten phones need roughly **200–550 Mbps** in total.

## Usage

1. Install the APK and open **OMT Screen**.
2. Set the name and the picture: **Resolution** (Native, 1440, 1080 or 720 — caps the short side), **FPS** (30, 60, 90 or 120; only what this phone can do), **Quality** (Low / Medium / High, with a live Mbps estimate), **Codec** (Auto / H.265 / H.264) and **Keyframe** (0.5 s / 1 s / 2 s). Under **Sound** keep **Sound capture** on (off means no sound and no Record audio prompt); under **Phone** set **Keep the screen on while live**.
3. Optionally save the setup: **Save** next to the preset list names it, and picking that name later fills every control back in. Long-press the preset list to delete a preset.
4. Tap **Go Live** and allow Record audio. Android needs that permission to capture the phone's sound; the microphone is never used. Without it the stream has no sound.
5. Accept Android's **Start sharing?** prompt. On Android 14+, choose the game app.
6. Switch to the game. The phone shows `Idle: waiting for a viewer` until a receiver connects.
7. Add the source in BreadCamera or OMT-Bridge.

**No sound?** Some games block sound capture. Android then gives silence and no error, and the meter stays flat. The picture is unaffected.

To stop, tap **Stop** in the app or in its notification, or end sharing from Android's own controls.

## The live card

While a viewer is watching, the card under the status line shows one row per number:

- **Sending**: coded frames per second and the bitrate going out.
- **Dropped** / **Recovered**: frames the network queue dropped, and keyframes sent because a receiver lost a frame.
- **Viewers**: the IPv4 address of each receiver watching the picture.
- **Sound**: the sound meter, or `Sound off`.
- **Battery**: level, whether the phone is charging, and the battery temperature.
- **Warning banner** (amber, with an icon): `Phone is hot: lower the FPS or resolution.` or `Battery low: plug in the charger.` The notification carries the same warning.

Every setting is disabled while live: stop to change it.

## Build

```powershell
./gradlew.bat assembleDebug
```

`ANDROID_HOME` must point at the Android SDK. The build uses NDK 27.3.13750724 and CMake 3.22.1, and the APK is `app/build/outputs/apk/debug/OMTScreen-debug.apk`.

Release: `./gradlew.bat assembleRelease` gives `app/build/outputs/apk/release/OMTScreen.apk`. It is signed with the key named by `RELEASE_STORE_FILE`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS` and `RELEASE_KEY_PASSWORD` in `local.properties` (never committed), and with the debug key when those are missing; the build log says which.

Checks without a phone:

```powershell
./gradlew.bat testDebugUnitTest lintDebug
powershell -NoProfile -ExecutionPolicy Bypass -File qa/run-audio-frame.ps1   # OMT audio bytes, needs MSYS2 g++
```

## Testing on a real phone

1. The source appears in BreadCamera / OMT-Bridge after Go Live.
2. The phone shows `Idle: waiting for a viewer` until something connects.
3. The picture keeps the phone's native shape at 60 fps.
4. A real game shows no felt lag compared with not streaming.
5. Sound is in sync.
6. A game that blocks sound shows a flat meter, with video still fine.
7. Rotation changes the size cleanly.
8. On Android 14+, sharing only the game app keeps notifications off stream.
9. Ending sharing from Android's own controls stops the app.
10. Refusing Record audio still goes live, with the "Sound is off" message.
11. Stop, then Go Live again, asks consent again and works.
12. Each Resolution and FPS choice reaches the receiver at that size and rate.
13. 90 and 120 appear only on a high-refresh phone.
14. H.264 is forced when chosen.
15. A game's sound and a music app's sound both reach the receiver.
16. The live card's numbers match omthx-recv's within a few percent.
17. The screen stays on with Keep screen on.
18. The hot and the low-battery banners appear when they should.
19. A saved preset survives an app restart.

## License and credits

GPL-3.0 (see [LICENSE](LICENSE)).

- The streaming core comes from **Open Camera OMT** by [ysdede](https://github.com/ysdede/opencamera-omt), through [Open Camera OMT-HX](https://github.com/bmsolutionsvn/opencamera-omthx).
- **libomt** and **libvmx** are MIT-licensed, from [Open Media Transport](https://github.com/Open-Media-Transport).
