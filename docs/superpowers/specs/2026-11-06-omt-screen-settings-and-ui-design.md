# OMT Screen: settings and screen redesign

## Why

OMT Screen works, but the crew can only set name, quality and rate. At events with up to 10 phones they need to fit the feed to the Wi-Fi, see at a glance whether a phone is healthy, and get the same setup back on every launch **(owner)**. The owner asked for the redesign to be done with the ui-ux-pro-max design guidance.

## Goals

1. New settings **(owner picked)**: resolution limit, more frame rates, codec and keyframe interval, sound options, live stats, keep awake and battery/heat warnings, and settings remembered per phone with named presets.
2. Not chosen: custom bitrate. The quality presets stay.
3. One screen that a crew member reads in a second: is it live, is it healthy, what is it sending.
4. Nothing here may cost the game frames. The stats are read every 250 ms on the existing poll; there is no overlay over the game.

## Anti-goals

- Settings that look selectable but that the phone cannot do, such as 120 fps on a 60 Hz screen.
- A changed setting that silently does nothing while live.
- New libraries. The app stays plain Android framework Views, with no AndroidX or Material Components.

## Screen (my calls, from the ui-ux-pro-max design system: Dark Mode (OLED), WCAG AA+)

```
┌──────────────────────────────────────┐
│ OMT Screen            ● LIVE   Wi-Fi │  header: status pill + network chip
│                                      │
│ ┌──────────────────────────────────┐ │
│ │            ■  Stop               │ │  56dp, full width: red Stop / indigo Go Live
│ └──────────────────────────────────┘ │
│ Live: 2712×1220 60 fps · 1 viewer(s) │  existing status copy
│                                      │
│ ┌ Live ────────────────────────────┐ │  only while running
│ │ Sending   59.8 fps   20.1 Mbps   │ │
│ │ Dropped   0   Recovered   2      │ │  network drops / keyframes asked for
│ │ Viewers   192.168.1.20           │ │
│ │ Sound     ▮▮▮▮▮▮▯▯▯▯             │ │
│ │ Battery   64% · charging · 38 °C │ │
│ │ ⚠ Phone is hot: lower the rate    │ │  amber banner, only when a warning holds
│ └──────────────────────────────────┘ │
│                                      │
│ Preset  [ Match 1080p        ▾] Save │
│                                      │
│ Source name [ 2407FPN8EG (Screen) ]  │
│ ── Picture ───────────────────────── │
│ Size     [Native][1440][1080][ 720]  │  segmented, 48dp
│ Rate     [ 30 ][ 60 ][ 90 ][120 ]    │  only what this phone can do
│ Quality  [Low][Medium][High] ~15 Mbps│  live estimate for the chosen size and rate
│ Codec    [Auto][H.265][H.264]        │
│ Keyframe [0.5 s][1 s][2 s]           │
│ ── Sound ─────────────────────────── │
│ Send sound            [ on ]         │
│ Capture  [Game only][Game + media]   │
│ No sound? Some games block sound capture.
│ ── Phone ─────────────────────────── │
│ Keep the screen on while live [ on ] │
└──────────────────────────────────────┘
```

- **Colours (tokens in `res/values/colors.xml`):**
  - Background `#0B0B14`, surface `#16161F` and border `#2A2A38`.
  - Text `#F5F5F7`, secondary text `#A1A1AA`.
  - Accent and selection `#6366F1`.
  - Live red `#EF4444`, good green `#22C55E`, warning amber `#F59E0B`.
  - Primary text reaches at least 4.5:1, secondary at least 3:1.
- **Type:** the system font (Roboto); no font files. Sizes are 22sp for the title, 16sp for body text, 14sp for labels and 13sp for secondary text. Numbers use tabular figures (`fontFeatureSettings="tnum"`), so the stats don't jitter.
- **Controls:**
  - Segmented choices are RadioGroups of RadioButtons with a custom selector drawable, at least 48 dp tall. Pressed feedback is a ripple.
  - Switches are framework `Switch` widgets.
  - Every control has a visible label. No emoji anywhere: the warning sign is a vector drawable.
- **Spacing:** an 8 dp rhythm: 16 dp gutters, 24 dp between sections, and edge-to-edge insets respected.
- **While live:** every setting is disabled and greyed, with the note "Stop to change settings." The disabled state is real, not just a look. **(my call: the encoder, capture and sender are built at Go Live.)**

## Settings: what each one does

| Setting | Values | Default | Effect |
|---|---|---|---|
| Size | Native, 1440, 1080, 720 | Native | Caps the **short side** at that many pixels and keeps the phone's shape (even sides). Native means no cap. The existing SizeFit shrink still applies after the cap. |
| Rate | 30, 60, 90, 120 | 60 | Only rates the phone can do are listed: the display's highest refresh rate (`Display.getSupportedModes`) must be at least the rate, and the encoder must reach it at the capped size (`getSupportedFrameRatesFor`). If a saved rate isn't available, the next lower one is used. |
| Quality | Low, Medium, High | Medium | As today (0.06 / 0.10 / 0.15 bits per pixel per frame). The estimate label is `OMTHXFormat.bitrate` for the size and rate actually chosen, in Mbps rounded to whole numbers. |
| Codec | Auto, H.265, H.264 | Auto | Auto picks H.265 when there's an encoder for it, as today. H.265 isn't offered without an HEVC encoder. |
| Keyframe | 0.5 s, 1 s, 2 s | 1 s | `KEY_I_FRAME_INTERVAL` (a float on API 25+). It's the longest wait for a newly joining viewer. Lost frames are recovered at once by the keyframe request either way. |
| Send sound | on / off | on | Off: no AudioRecord, and the RECORD_AUDIO request is skipped at Go Live. |
| Capture | Game only, Game + media | Game + media | Game only: USAGE_GAME. Game + media: USAGE_GAME, USAGE_MEDIA and USAGE_UNKNOWN, as today. |
| Keep screen on | on / off | on | While live, a `SCREEN_BRIGHT_WAKE_LOCK \| ON_AFTER_RELEASE` wake lock is held by the service (WAKE_LOCK is already declared) and released at Stop. **(my call: the game's window owns the screen, so a window flag from our activity can't do it.)** |

## Live stats (read on the service's existing 250 ms poll; the shown values change once a second)

- **Sending fps:** coded frames the encoder output in the last second, counted in Java.
- **Mbps:** bytes sent in the last second, from `getBytesSent`.
- **Dropped:** frames the network queue dropped since Go Live, from `getFramesDropped`.
- **Recovered:** keyframe requests answered since Go Live. This counts in the Java sink, where `takeKeyframeRequest()` is true.
- **Viewers:** the IPv4 address of each video-subscribed receiver. This needs a new native call (`nativeGetViewerAddresses`, returning a String[]) and a `Sender::viewerAddresses()` that reads each Channel's peer address.
- **Sound:** the existing meter. When sound is off it reads "Sound off".
- **Battery:** the level, whether it's charging, and the temperature, from the sticky `ACTION_BATTERY_CHANGED`.
- **Warnings** (one amber banner; the most serious shows first; the notification text gets it too):
  - `PowerManager.getCurrentThermalStatus() >= THERMAL_STATUS_SEVERE` gives "Phone is hot: lower the rate or size."
  - Battery 20% or below and not charging gives "Battery low: plug in the charger."

## Remembered per phone

- **Auto-save:** the current settings (all of the above, plus the source name) are saved on every change in SharedPreferences, as today, and restored at launch.
- **Presets:**
  - Named sets of the same fields, stored as one JSON string (framework `org.json`).
  - The Preset spinner lists "Current" first, then the presets.
  - Save asks for a name in a framework `AlertDialog` with an EditText. Saving under an existing name overwrites that preset.
  - Long-pressing a preset offers Delete.
  - Choosing a preset fills the controls; anything unavailable falls back as described in the Rate row.

## Constraints

- Repo `F:\Coding\BreadMedia\openscreenshare-omthx`. Never push.
- minSdk 29, targetSdk 36.
- No new dependencies.
- Plain OMT (VMX) frames stay unchanged on the wire.
- The status copy that the tests pin stays exactly as it is.
- Pure rules live in Android-free classes with JVM tests, like SizeFit:
  - the short-side cap;
  - the rate list from (display max Hz, encoder limits);
  - the saved-rate fallback;
  - preset JSON round-trip and unknown-field tolerance;
  - the warning rules;
  - the stats line formatting.
- The build must pass `./gradlew.bat testDebugUnitTest assembleDebug lintDebug` and `qa/run-audio-frame.ps1` / `qa/run-hx-metadata.ps1`.

## Owner checks on a real phone

- Each Size and Rate choice reaches the receiver at that size and rate.
- 90/120 appear only on a high-refresh phone.
- H.264 is forced when chosen.
- "Game only" drops a music app's sound.
- The stats match omthx-recv's numbers within a few percent.
- The screen stays on with Keep screen on.
- The hot and low-battery banners appear.
- A preset survives an app restart.

## Left to the builder

- The XML structure, styles and drawables.
- How the activity reads stats: extend `StatusListener` with a stats object.
- The exact segmented-control drawable.
