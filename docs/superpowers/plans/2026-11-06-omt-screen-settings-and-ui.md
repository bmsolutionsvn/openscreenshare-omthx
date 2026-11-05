# OMT Screen settings and screen redesign: implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** add size, rate, codec, keyframe, sound, keep-awake and preset settings, a live stats card and warnings, and a dark redesign of the one screen.

**Architecture:**
- The pure rules live in a new Android-free package, `io.github.bachtam2001.breadomtscreen.settings`, with JVM tests.
- `CaptureService` takes one `StreamSettings` (as JSON in the start intent) and publishes a `LiveStats` with every status.
- `MainActivity` is rewritten around a new layout of framework Views.

**Tech stack:** Java 17, Android framework only (minSdk 29, target/compile 36), JUnit 4, NDK C++17 for one native call.

**Spec (binding):** `F:/Coding/BreadMedia/openscreenshare-omthx/docs/superpowers/specs/2026-11-06-omt-screen-settings-and-ui-design.md`

## Global Constraints

- Repo `F:\Coding\BreadMedia\openscreenshare-omthx`, branch `screen-settings-ui` from `main`. Never push.
- No new app dependencies; framework Views only, no AndroidX or Material Components. The one test-only addition is `testImplementation 'org.json:json:20231013'`, because the android.jar `org.json` stubs return defaults on the JVM.
- Plain OMT (VMX) frames stay unchanged on the wire. `qa/run-hx-metadata.ps1` and `qa/run-audio-frame.ps1` keep passing.
- The existing copy stays character for character:
  - `"Idle: waiting for a viewer"`
  - `"Live: <w>×<h> <fps> fps · <n> viewer(s)"`
  - `SOUND_OFF_COPY`
  - `"No sound? Some games block sound capture."`
  - the whole-screen note
- New copy, exact:
  - `"Stop to change settings."`
  - `"Phone is hot: lower the rate or size."`
  - `"Battery low: plug in the charger."`
  - `"Sound off"`
  - `"Current"`
- Colours, exact, in `res/values/colors.xml`:
  - `bg #0B0B14`, `surface #16161F`, `border #2A2A38`
  - `text #F5F5F7`, `text_secondary #A1A1AA`
  - `accent #6366F1`
  - `live #EF4444`, `good #22C55E`, `warn #F59E0B`
- Interactive controls are at least 48 dp tall. Spacing follows an 8 dp rhythm (16 dp gutters, 24 dp between sections). No emoji; the warning icon is a vector drawable.
- Suite: `./gradlew.bat --no-daemon testDebugUnitTest assembleDebug lintDebug`, plus both `qa/run-*.ps1`.

## Review Focus

1. A preset saved on a 120 Hz phone and loaded on a 60 Hz phone: the rate falls back to the highest available rate at or below the saved one (120 → 60). The receiver never gets a shrunk picture caused by an impossible rate.
2. A size cap at or above the phone's short side (1440 on a 1080×2400 phone) is a no-op: there's never an upscale.
3. Portrait and landscape, and rotation while live: the cap always applies to the short side, so a rotated 2712×1220 capped at 720 gives 1600×720 and then 720×1600.
4. Sound off: Go Live doesn't ask for Record audio, no AudioRecord is created, and the stats card reads `Sound off` (not the SOUND_OFF_COPY permission message).
5. A corrupt or old preset JSON (garbage, missing fields, unknown fields, a rate of 45): no crash. Garbage gives no presets, a missing field gets its default, and unknown fields are ignored.

---

### Task 1: Pure settings rules

**Files:**
- Create in `app/src/main/java/io/github/bachtam2001/breadomtscreen/settings/`: `StreamSettings.java`, `SizeCap.java`, `RateChoice.java`, `Warnings.java`, `Presets.java`, `StatsFormat.java`
- Create tests in `app/src/test/java/io/github/bachtam2001/breadomtscreen/settings/`: `StreamSettingsTest.java`, `SizeCapTest.java`, `RateChoiceTest.java`, `WarningsTest.java`, `PresetsTest.java`, `StatsFormatTest.java`
- Modify: `app/build.gradle` (the test-only org.json line)

**Interfaces (produces):**
- `final class StreamSettings`, with public mutable fields and these defaults:

  | Field | Type | Default | Allowed values |
  |---|---|---|---|
  | `name` | String | (caller's default) | |
  | `shortSideCap` | int | 0 | 0 = Native, 1440, 1080, 720 |
  | `fps` | int | 60 | 30, 60, 90, 120 |
  | `quality` | int | 50 | 1, 50, 100 |
  | `codec` | String | `"auto"` | `"auto"`, `"hevc"`, `"h264"` |
  | `keyframeSeconds` | float | 1.0f | 0.5f, 1f, 2f |
  | `soundOn` | boolean | true | |
  | `gameOnly` | boolean | false | |
  | `keepScreenOn` | boolean | true | |

  Methods:
  - `static StreamSettings defaults(String name)`
  - `JSONObject toJson()`
  - `static StreamSettings fromJson(JSONObject o, String defaultName)`: a missing or invalid field takes its default; a value outside its allowed set takes its default; unknown keys are ignored.
- `SizeCap.cap(int width, int height, int shortSideCap) -> int[] {w, h}`
  - Even sides, and the shape is kept.
  - `shortSideCap == 0`, or a short side at or below the cap, only evens the sides.
  - Otherwise the short side becomes exactly the cap, and the long side is `round(long * cap / short)` rounded down to even.
- `RateChoice.RATES = {30, 60, 90, 120}`
- `RateChoice.available(float displayMaxHz, java.util.function.IntPredicate encoderCan) -> int[]`
  - Keeps a rate when `rate <= Math.round(displayMaxHz)` and `encoderCan.test(rate)`.
  - Returns `{30}` when nothing qualifies.
- `RateChoice.fallback(int saved, int[] available) -> int`: the highest available rate at or below `saved`, otherwise the lowest available.
- `Warnings.THERMAL_SEVERE = 3` (the value of `PowerManager.THERMAL_STATUS_SEVERE`)
- `Warnings.pick(int thermalStatus, int batteryPercent, boolean charging) -> String` (or null):
  - The hot copy when `thermalStatus >= 3`.
  - Otherwise the battery copy when `batteryPercent <= 20 && !charging`.
  - Otherwise null.
  - A negative `batteryPercent` means unknown and never warns.
- `final class Presets`:
  - backed by a `LinkedHashMap<String, StreamSettings>`;
  - `static Presets parse(String json, String defaultName)`: null or garbage gives an empty set;
  - `String toJson()`, `void put(String name, StreamSettings s)` (which overwrites), `void remove(String name)`, `List<String> names()` (insertion order), `StreamSettings get(String name)`.
- `StatsFormat`:
  - `fps(double fps)` gives `"59.8 fps"`: one decimal, `Locale.ROOT`.
  - `mbps(long bytesPerSecond)` gives `"20.1 Mbps"`: one decimal, using `bytes*8/1e6`.
  - `battery(int percent, boolean charging, float tempC)` gives `"64% · charging · 38 °C"`, or `"64% · 38 °C"` when not charging. The temperature is rounded to whole degrees.
  - `mbpsEstimate(int bitsPerSecond)` gives `"~15 Mbps"`, rounded to the nearest whole number.

- [ ] **Step 1: Write the failing tests** with these exact assertions:
  - `SizeCap.cap(2712, 1220, 720)` → `{1600, 720}`; `cap(1220, 2712, 720)` → `{720, 1600}`.
  - `cap(1080, 2400, 1440)` → `{1080, 2400}`; `cap(2400, 1080, 0)` → `{2400, 1080}`; `cap(2401, 1081, 0)` → `{2400, 1080}`.
  - `cap(3200, 1440, 1080)` → `{2400, 1080}`.
  - `RateChoice.available(60.0f, r -> true)` → `{30, 60}`; `available(120.0f, r -> r <= 90)` → `{30, 60, 90}`; `available(59.94f, r -> true)` → `{30, 60}`; `available(60f, r -> false)` → `{30}`.
  - `RateChoice.fallback(120, {30, 60})` → 60; `fallback(45, {30, 60})` → 30; `fallback(30, {60})` → 60.
  - `Warnings.pick(3, 90, false)` → the hot copy; `pick(4, 10, false)` → the hot copy; `pick(2, 20, false)` → the battery copy; `pick(2, 20, true)` → null; `pick(0, -1, false)` → null.
  - JSON round-trip: `fromJson(s.toJson(), "X")` equals every field of `s`, for a non-default `s` (cap 720, fps 30, quality 100, `"h264"`, 0.5f, soundOn false, gameOnly true, keepScreenOn false).
  - `fromJson(new JSONObject("{\"fps\":45,\"codec\":\"vp9\",\"extra\":1}"), "X")` gives fps 60, codec `"auto"` and name `"X"`.
  - Presets: `parse("not json", "X").names()` is empty, and `parse(null, "X").names()` is empty. Two puts and a remove keep insertion order. `parse(p.toJson(), "X")` keeps the names and the values.
  - StatsFormat: `fps(59.84)` → `"59.8 fps"`; `mbps(2_512_500)` → `"20.1 Mbps"`; `battery(64, true, 37.6f)` → `"64% · charging · 38 °C"`; `battery(64, false, 37.4f)` → `"64% · 37 °C"`; `mbpsEstimate(15_500_000)` → `"~16 Mbps"`.
- [ ] **Step 2:** Run `./gradlew.bat --no-daemon testDebugUnitTest`. It must fail because the classes are missing.
- [ ] **Step 3: Implement the classes** with the signatures above. They may import only `java.*` and `org.json.*`.
- [ ] **Step 4: Run the full suite.** It must be green.
- [ ] **Step 5: Commit** with the message `feat: pure rules for size cap, rate choice, presets, warnings and stats text`.

### Task 2: Viewer addresses from the native sender

**Files:**
- Modify in `libomt/cpp/`: `OMTChannel.h`, `OMTSender.h`, `OMTSender.cpp`, `libomt_android.cpp`
- Modify: `app/src/main/cpp/OMTBridge.cpp`, `app/src/main/java/io/github/bachtam2001/breadomtscreen/omt/OMTSender.java`

**Interfaces (produces):**
- `Channel::peerAddress() const -> std::string`: dotted IPv4 from `address_`, using `inet_ntop`.
- `Sender::viewerAddresses() const -> std::vector<std::string>`:
  - connected, video-subscribed channels only, under `channelsMutex_`;
  - duplicates removed, because each receiver opens two connections.
- `int omt_send_viewer_addresses(omt_send_t*, char* out, int capacity)`: the addresses joined by `\n` and null-terminated. It returns the length written, or 0.
- JNI `Java_io_github_bachtam2001_breadomtscreen_omt_OMTSender_nativeGetViewerAddresses` returns a `jstring`. It takes `g_senderMutex`, like `nativeTakeKeyframeRequest`.
- Java `public String[] getViewerAddresses()`: an empty array when not initialised or when there are no viewers.

- [ ] **Step 1:** Implement the native call as described, following the pattern of `omt_send_take_keyframe_request`.
- [ ] **Step 2: Run the suite and both qa scripts.** They must be green, and `libomtbridge.so` (arm64) must contain the string `nativeGetViewerAddresses`.
- [ ] **Step 3: Commit** with the message `feat: list viewer addresses from the sender`.

### Task 3: The service applies the settings and publishes stats

**Files:**
- Create: `app/src/main/java/io/github/bachtam2001/breadomtscreen/Codecs.java`
- Create: `app/src/main/java/io/github/bachtam2001/breadomtscreen/LiveStats.java`
- Modify: `CaptureService.java`, `omt/OMTHXEncoder.java`
- Test: `app/src/test/java/io/github/bachtam2001/breadomtscreen/ServiceStatusTest.java` (extend it)

**Interfaces:**
- Consumes: Task 1's classes, and Task 2's `getViewerAddresses()`.
- Produces:
  - `Codecs` (Android-dependent), moved out of CaptureService:
    - `static MediaCodecInfo.CodecCapabilities encoderCapabilities(String mime)`
    - `static OMTHXFormat.Limits limits(MediaCodecInfo.CodecCapabilities c)`
    - `static boolean hasHevc()`
    - `static float displayMaxHz(Context)`: the largest `getRefreshRate()` over `Display.getSupportedModes()` of the default display.
    - `static int[] availableRates(Context, String mime, int w, int h)`: `RateChoice.available(displayMaxHz, r -> limits(caps).maxFpsAt(w, h) >= r)`.
  - `final class LiveStats` (plain fields):
    - `double fps`, `long bytesPerSecond`, `long dropped`, `long recovered`
    - `String[] viewers`
    - `boolean soundOn`
    - `int batteryPercent`, `boolean charging`, `float batteryTempC`
    - `String warning` (null when none)
  - `CaptureService.EXTRA_SETTINGS`: the JSON string of a `StreamSettings`. It replaces EXTRA_NAME/EXTRA_QUALITY/EXTRA_FPS.
  - `StatusListener.onStatus(String line, float level, boolean soundOff, LiveStats stats)`: `stats` is null while not live.
  - `OMTHXEncoder(String mime, int codecTag, int w, int h, int fps, int bitrate, float keyframeSeconds)`: uses `format.setFloat(MediaFormat.KEY_I_FRAME_INTERVAL, keyframeSeconds)` and deletes the `IFRAME_INTERVAL_S` constant.
  - `static boolean CaptureService.usesHevc(String codecSetting, boolean hasHevc)`:
    - `"hevc"` gives `hasHevc`;
    - `"h264"` gives false;
    - `"auto"` gives `hasHevc`.

- [ ] **Step 1: Write the failing test** in ServiceStatusTest:
  - `usesHevc("auto", true)` is true; `usesHevc("auto", false)` is false.
  - `usesHevc("h264", true)` is false.
  - `usesHevc("hevc", false)` is false.
- [ ] **Step 2: Run it.** It must fail.
- [ ] **Step 3: Implement.**
  - **Start:** startSession parses EXTRA_SETTINGS with `StreamSettings.fromJson` (default name `"Phone (Screen)"`).
  - **Size and rate:** the captured size is `SizeCap.cap(display)`, then `fitSize`. That applies in `startSession` and in `handleSizeChange`. The fps is `RateChoice.fallback(settings.fps, Codecs.availableRates(...))`, computed at the capped size.
  - **Codec and keyframe:** the codec follows `usesHevc`, and the keyframe interval goes to the encoder.
  - **Sound:**
    - With `soundOn` false, startAudio is never called and `soundOff` stays false (the permission message is not shown).
    - `gameOnly` adds only `USAGE_GAME`.
  - **Keep screen on:** while `keepScreenOn` is set, a `PowerManager` `SCREEN_BRIGHT_WAKE_LOCK | ACQUIRE_CAUSES_WAKEUP` wake lock (`@SuppressWarnings("deprecation")`, tag `"OMTScreen:live"`) is acquired after `running = true` and released in stopSession.
  - **Stats:**
    - The encoder sink counts frames and bytes into AtomicLongs; the sink also counts `recovered` when `takeKeyframeRequest()` is true.
    - The poll computes fps and bytes per second over the last ≥1000 ms window, and keeps the previous value between windows.
    - `dropped` comes from `getFramesDropped()`, and `viewers` from `getViewerAddresses()`.
    - Battery level, plugged state and `EXTRA_TEMPERATURE / 10f` come from `registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED))`, read once per second.
    - The warning is `Warnings.pick(powerManager.getCurrentThermalStatus(), ...)`.
  - **Notification:** its text is the status line, followed by `" · " + warning` when there's a warning.
- [ ] **Step 4: Run the suite and both qa scripts.** They must be green.
- [ ] **Step 5: Commit** with the message `feat: the service applies size, rate, codec, keyframe, sound and keep-awake settings and reports live stats`.

### Task 4: The redesigned screen

**Files:**
- Modify: `app/src/main/res/layout/activity_main.xml` (rewrite), `MainActivity.java` (rewrite), `AndroidManifest.xml` (the theme)
- Create:
  - `res/values/colors.xml`, `res/values/styles.xml`
  - `res/drawable/segment_bg.xml` (a selector: accent fill when checked, surface plus a border otherwise, with a ripple)
  - `res/drawable/card_bg.xml`, `res/drawable/button_live.xml`, `res/drawable/button_go.xml`, `res/drawable/pill_live.xml`, `res/drawable/ic_warning.xml` (vector)
- Test: `app/src/test/java/io/github/bachtam2001/breadomtscreen/MainCopyTest.java` (it keeps passing: `wholeScreenNote` stays a public static on MainActivity)

**Interfaces:** consumes Tasks 1 and 3.

- [ ] **Step 1: Theme.** The manifest uses `@style/Theme.OMTScreen`, whose parent is `android:Theme.Material.NoActionBar`. It sets the window background, status and navigation bar colours to `bg`, and `colorAccent` to `accent`.
- [ ] **Step 2: Layout**, laid out as in the spec's sketch, top to bottom:
  1. Header: title, a status pill (`● LIVE` on red while live, `IDLE` on border grey otherwise) and the network text.
  2. The Go Live / Stop button: 56 dp, full width. It uses `button_go` (accent) when idle, and `button_live` (red) with the text "Stop" when live.
  3. The status line.
  4. The Live card, `card_bg`, gone while idle. Its rows are Sending, Dropped / Recovered, Viewers, Sound (the existing meter, or "Sound off"), Battery, and an amber warning row with `ic_warning`, gone when there's no warning. The numbers use `fontFeatureSettings="tnum"`.
  5. The Preset row: a Spinner (`"Current"` first, then `Presets.names()`) and a Save button.
  6. The source name.
  7. The section headers Picture / Sound / Phone, each with these controls:
     - **Picture:** Size, a RadioGroup Native/1440/1080/720. Rate, a RadioGroup built in code from `Codecs.availableRates` at the capped native size. Quality, a RadioGroup Low/Medium/High, plus an estimate TextView. Codec, a RadioGroup Auto/H.265/H.264, with H.265 hidden when `!Codecs.hasHevc()`. Keyframe, a RadioGroup 0.5 s/1 s/2 s.
     - **Sound:** a "Send sound" Switch, a Capture RadioGroup Game only/Game + media, and the existing sound hint.
     - **Phone:** a "Keep the screen on while live" Switch.
  8. The whole-screen note, and the `"Stop to change settings."` note, which shows only while live.
- [ ] **Step 3: Behaviour.**
  - **Saving:** any change saves the current settings (SharedPreferences `bread_omt_screen`, key `settings`, as `StreamSettings` JSON) and refreshes the Rate group and the estimate. The estimate is `StatsFormat.mbpsEstimate(OMTHXFormat.bitrate(cappedW, cappedH, fps, quality, usesHevc))`.
  - **Presets:**
    - Save opens an `AlertDialog` with an EditText (prefilled with the selected preset's name), stored in the key `presets`.
    - Choosing a preset fills every control. The rate goes through `RateChoice.fallback`.
    - Long-pressing the spinner, when a preset is selected, opens a confirm dialog that deletes it.
  - **While live:** every settings control and the preset row are `setEnabled(false)`.
  - **Live card:** it's bound from `LiveStats`.
  - **Go Live:** it only asks for RECORD_AUDIO when `soundOn` is set, then puts EXTRA_SETTINGS on the start intent.
  - **Old settings:** the previous `name` / `quality` / `rate` prefs are read once as a migration when `settings` is absent.
- [ ] **Step 4: Run the suite.** It must be green, and lint must report no new Error-severity issues (compare with `main`).
- [ ] **Step 5: Commit** with the message `feat: dark one-screen redesign with settings, presets and the live card`.

### Task 5: README and merge

**Files:** modify `README.md`

- [ ] **Step 1: Update the README.**
  - **Usage step 2:** list the settings (Size, Rate, Quality, Codec, Keyframe, Sound, Capture, Keep screen on) and presets.
  - **New "Live card" section:** one line per row.
  - **Real-phone checklist:** add the spec's "Owner checks" items, numbered on from 11.
- [ ] **Step 2: Run the full suite and both qa scripts.** They must be green.
- [ ] **Step 3: Commit** with the message `docs: settings, presets and the live card`.
- [ ] **Step 4: Review and merge.**
  - Review the branch diff against Review Focus.
  - Then run `git checkout main && git merge --no-ff screen-settings-ui -m "Merge screen-settings-ui: settings, presets, live stats and the dark redesign"`.
  - Check the merge with `git log -1 --format=%s`.
