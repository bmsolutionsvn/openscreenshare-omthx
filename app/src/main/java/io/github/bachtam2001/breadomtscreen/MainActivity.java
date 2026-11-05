package io.github.bachtam2001.breadomtscreen;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.media.projection.MediaProjectionManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

import io.github.bachtam2001.breadomtscreen.omt.OMTHXFormat;
import io.github.bachtam2001.breadomtscreen.omt.OMTStreamName;
import io.github.bachtam2001.breadomtscreen.settings.Presets;
import io.github.bachtam2001.breadomtscreen.settings.RateChoice;
import io.github.bachtam2001.breadomtscreen.settings.SizeCap;
import io.github.bachtam2001.breadomtscreen.settings.StatsFormat;
import io.github.bachtam2001.breadomtscreen.settings.StreamSettings;

/**
 * The one screen: whether it is live and healthy, what it is sending, and everything the stream was
 * built from. The encoder, the capture and the sender are built at Go Live, so every setting here is
 * disabled while live ("Stop to change settings.").
 */
public class MainActivity extends Activity {

    private static final int REQ_PERMISSIONS = 1;
    private static final int REQ_CAPTURE = 2;

    private static final String PREFS = "bread_omt_screen";
    private static final String PREF_SETTINGS = "settings";
    private static final String PREF_PRESETS = "presets";
    // The three preferences this screen used before settings were one JSON blob.
    private static final String PREF_NAME = "name";
    private static final String PREF_QUALITY = "quality";
    private static final String PREF_RATE = "rate";

    private static final int[] QUALITIES = {1, 50, 100};   // Low, Medium, High
    private static final int[] LEGACY_RATES = {60, 30};

    private static final String WHOLE_SCREEN_COPY =
            "This Android version shares the whole screen: notifications will show on stream.";

    /** API 29..33 share the whole screen; 34+ can share just the chosen app. */
    public static String wholeScreenNote(int sdk) {
        return sdk < 34 ? WHOLE_SCREEN_COPY : null;
    }

    private EditText nameField;
    private Spinner presetSpinner;
    private Button presetSave;
    private Button liveButton;
    private TextView statusText;
    private TextView networkText;
    private TextView wholeScreenText;
    private TextView stopNote;
    private TextView pill;

    private LinearLayout liveCard;
    private TextView cardFps;
    private TextView cardMbps;
    private TextView cardDropped;
    private TextView cardRecovered;
    private TextView cardViewers;
    private TextView cardBattery;
    private TextView cardSoundOff;
    private View warningRow;
    private TextView warningText;
    private ProgressBar meter;
    private TextView soundOffText;

    private RadioGroup sizeGroup;
    private RadioGroup rateGroup;
    private RadioGroup qualityGroup;
    private RadioGroup codecGroup;
    private RadioGroup keyframeGroup;
    private RadioGroup captureGroup;
    private TextView estimate;
    private Switch soundSwitch;
    private Switch keepScreenSwitch;

    private StreamSettings settings;
    private Presets presets = new Presets();
    private List<String> presetNames = new ArrayList<>();
    private int[] availableRates = new int[]{30};

    /** True while controls are being filled from {@link #settings}, so that is not read as a user edit. */
    private boolean binding;
    /** The live state the controls were last laid out for; the poll calls back four times a second. */
    private boolean liveShown;

    private final CaptureService.StatusListener statusListener = (line, level, soundOff, stats) ->
            runOnUiThread(() -> {
                statusText.setText(line);
                applyLiveState(CaptureService.isRunning());
                soundOffText.setVisibility(soundOff ? View.VISIBLE : View.GONE);
                meter.setProgress(Math.round(level * 100f));
                bindStats(stats);
                updateNetworkName();
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        applyInsets();

        nameField = findViewById(R.id.name);
        presetSpinner = findViewById(R.id.preset);
        presetSave = findViewById(R.id.preset_save);
        liveButton = findViewById(R.id.live);
        statusText = findViewById(R.id.status);
        networkText = findViewById(R.id.network);
        wholeScreenText = findViewById(R.id.whole_screen);
        stopNote = findViewById(R.id.stop_note);
        pill = findViewById(R.id.pill);

        liveCard = findViewById(R.id.live_card);
        cardFps = findViewById(R.id.card_fps);
        cardMbps = findViewById(R.id.card_mbps);
        cardDropped = findViewById(R.id.card_dropped);
        cardRecovered = findViewById(R.id.card_recovered);
        cardViewers = findViewById(R.id.card_viewers);
        cardBattery = findViewById(R.id.card_battery);
        cardSoundOff = findViewById(R.id.card_sound_off);
        warningRow = findViewById(R.id.warning_row);
        warningText = findViewById(R.id.warning);
        meter = findViewById(R.id.meter);
        soundOffText = findViewById(R.id.sound_off);

        sizeGroup = findViewById(R.id.size_group);
        rateGroup = findViewById(R.id.rate_group);
        qualityGroup = findViewById(R.id.quality_group);
        codecGroup = findViewById(R.id.codec_group);
        keyframeGroup = findViewById(R.id.keyframe_group);
        captureGroup = findViewById(R.id.capture_group);
        estimate = findViewById(R.id.estimate);
        soundSwitch = findViewById(R.id.sound);
        keepScreenSwitch = findViewById(R.id.keep_screen_on);
        soundOffText.setText(CaptureService.SOUND_OFF_COPY);

        buildSegments();
        loadSettings();
        loadPresets();
        wireListeners();
        refreshPresetSpinner(null);
        applySettingsToControls();

        String note = wholeScreenNote(Build.VERSION.SDK_INT);
        wholeScreenText.setText(note);
        wholeScreenText.setVisibility(note == null ? View.GONE : View.VISIBLE);

        updateNetworkName();
    }

    @Override
    protected void onResume() {
        super.onResume();
        CaptureService.setStatusListener(statusListener);
        if (CaptureService.isRunning()) {
            applyLiveState(true);
        } else {
            // No service to report: seed the idle state rather than leaving a stale "Stop".
            applyLiveState(false);
            statusText.setText(CaptureService.statusLine(false, 0, 0, 0, 0));
            meter.setProgress(0);
            soundOffText.setVisibility(View.GONE);
            bindStats(null);
        }
        updateNetworkName();
    }

    @Override
    protected void onPause() {
        CaptureService.setStatusListener(null);
        super.onPause();
    }

    /** Edge-to-edge is the default from Android 15: keep the gutters clear of the system bars. */
    @SuppressWarnings("deprecation")
    private void applyInsets() {
        View root = findViewById(R.id.root);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets;
        });
    }

    // ===== Controls =====

    private void buildSegments() {
        addSegments(sizeGroup, new Object[][]{
                {0, "Native"}, {1440, "1440"}, {1080, "1080"}, {720, "720"}});
        addSegments(qualityGroup, new Object[][]{
                {1, "Low"}, {50, "Medium"}, {100, "High"}});
        addSegments(codecGroup, new Object[][]{
                {"auto", "Auto"}, {"hevc", "H.265"}, {"h264", "H.264"}});
        addSegments(keyframeGroup, new Object[][]{
                {0.5f, "0.5 s"}, {1f, "1 s"}, {2f, "2 s"}});
        addSegments(captureGroup, new Object[][]{
                {"game", "Game only"}, {"media", "Game + media"}});

        if (!Codecs.hasHevc()) {
            // No encoder, no offer: a button that cannot work is worse than no button.
            for (int i = codecGroup.getChildCount() - 1; i >= 0; i--) {
                if ("hevc".equals(codecGroup.getChildAt(i).getTag())) codecGroup.removeViewAt(i);
            }
        }
    }

    private void addSegments(RadioGroup group, Object[][] options) {
        group.removeAllViews();
        for (Object[] option : options) {
            addSegment(group, (String) option[1], option[0]);
        }
    }

    private void addSegment(RadioGroup group, String text, Object tag) {
        RadioButton button = new RadioButton(this);
        button.setText(text);
        button.setTag(tag);
        button.setButtonDrawable(null);
        button.setBackgroundResource(R.drawable.segment_bg);
        button.setTextColor(getColorStateList(R.color.segment_text));
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        button.setGravity(Gravity.CENTER);
        button.setPadding(dp(6), 0, dp(6), 0);
        button.setMinHeight(dp(48));
        RadioGroup.LayoutParams params = new RadioGroup.LayoutParams(0, dp(48), 1f);
        if (group.getChildCount() > 0) params.setMarginStart(dp(4));
        button.setLayoutParams(params);
        group.addView(button);
    }

    private void wireListeners() {
        sizeGroup.setOnCheckedChangeListener((group, id) -> onSettingChanged());
        rateGroup.setOnCheckedChangeListener((group, id) -> onSettingChanged());
        qualityGroup.setOnCheckedChangeListener((group, id) -> onSettingChanged());
        codecGroup.setOnCheckedChangeListener((group, id) -> onSettingChanged());
        keyframeGroup.setOnCheckedChangeListener((group, id) -> onSettingChanged());
        captureGroup.setOnCheckedChangeListener((group, id) -> onSettingChanged());
        soundSwitch.setOnCheckedChangeListener((button, checked) -> onSettingChanged());
        keepScreenSwitch.setOnCheckedChangeListener((button, checked) -> onSettingChanged());

        nameField.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (binding) return;
                settings.name = s.toString();
                persist();
            }
        });

        liveButton.setOnClickListener(v -> {
            if (CaptureService.isRunning()) {
                startService(new Intent(this, CaptureService.class)
                        .setAction(CaptureService.ACTION_STOP));
            } else {
                requestGoLive();
            }
        });

        presetSave.setOnClickListener(v -> savePreset());
        presetSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (binding || position <= 0 || position > presetNames.size()) return;
                StreamSettings preset = presets.get(presetNames.get(position - 1));
                if (preset == null) return;
                settings = StreamSettings.fromJson(preset.toJson(), defaultName());
                applySettingsToControls();
                persist();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
        presetSpinner.setOnLongClickListener(v -> {
            deletePreset();
            return true;
        });
    }

    private void onSettingChanged() {
        if (binding) return;
        readControls();
        refreshRateChoices();
        updateEstimate();
        persist();
    }

    /** Pull every control's value into {@link #settings}. */
    private void readControls() {
        settings.name = nameField.getText().toString();
        settings.shortSideCap = intTag(sizeGroup, settings.shortSideCap);
        settings.fps = intTag(rateGroup, settings.fps);
        settings.quality = intTag(qualityGroup, settings.quality);
        settings.codec = stringTag(codecGroup, settings.codec);
        settings.keyframeSeconds = floatTag(keyframeGroup, settings.keyframeSeconds);
        settings.gameOnly = "game".equals(stringTag(captureGroup,
                settings.gameOnly ? "game" : "media"));
        settings.soundOn = soundSwitch.isChecked();
        settings.keepScreenOn = keepScreenSwitch.isChecked();
    }

    /** Fill every control from {@link #settings}. */
    private void applySettingsToControls() {
        binding = true;
        if (!Codecs.hasHevc() && "hevc".equals(settings.codec)) {
            settings.codec = "auto";
        }
        nameField.setText(settings.name);
        checkTag(sizeGroup, settings.shortSideCap);
        checkTag(qualityGroup, settings.quality);
        checkTag(codecGroup, settings.codec);
        checkTag(keyframeGroup, settings.keyframeSeconds);
        checkTag(captureGroup, settings.gameOnly ? "game" : "media");
        soundSwitch.setChecked(settings.soundOn);
        keepScreenSwitch.setChecked(settings.keepScreenOn);
        binding = false;
        refreshRateChoices();
        updateEstimate();
    }

    /**
     * Rebuild the Rate group from what this phone can do at the capped size, and fall a saved rate
     * down to the highest one still offered (a preset from a 120 Hz phone lands on 60 here).
     */
    private void refreshRateChoices() {
        binding = true;
        int[] size = cappedNativeSize();
        String mime = CaptureService.usesHevc(settings.codec, Codecs.hasHevc())
                ? "video/hevc" : "video/avc";
        availableRates = Codecs.availableRates(this, mime, size[0], size[1]);
        settings.fps = RateChoice.fallback(settings.fps, availableRates);

        rateGroup.removeAllViews();
        for (int rate : availableRates) {
            addSegment(rateGroup, String.valueOf(rate), rate);
        }
        checkTag(rateGroup, settings.fps);
        binding = false;
    }

    private void updateEstimate() {
        int[] size = cappedNativeSize();
        boolean hevc = CaptureService.usesHevc(settings.codec, Codecs.hasHevc());
        int bits = OMTHXFormat.bitrate(size[0], size[1], settings.fps, settings.quality, hevc);
        estimate.setText(StatsFormat.mbpsEstimate(bits));
    }

    /** The phone's own size with the Size cap applied, which is what the rate list is measured at. */
    private int[] cappedNativeSize() {
        WindowManager windowManager = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        DisplayMetrics metrics = new DisplayMetrics();
        if (windowManager != null) {
            windowManager.getDefaultDisplay().getRealMetrics(metrics);
        } else {
            metrics = getResources().getDisplayMetrics();
        }
        return SizeCap.cap(metrics.widthPixels, metrics.heightPixels, settings.shortSideCap);
    }

    private void setControlsEnabled(boolean enabled) {
        nameField.setEnabled(enabled);
        nameField.setAlpha(enabled ? 1f : 0.45f);
        presetSpinner.setEnabled(enabled);
        presetSpinner.setAlpha(enabled ? 1f : 0.45f);
        presetSave.setEnabled(enabled);
        presetSave.setAlpha(enabled ? 1f : 0.45f);
        soundSwitch.setEnabled(enabled);
        soundSwitch.setAlpha(enabled ? 1f : 0.45f);
        keepScreenSwitch.setEnabled(enabled);
        keepScreenSwitch.setAlpha(enabled ? 1f : 0.45f);
        RadioGroup[] groups = {sizeGroup, rateGroup, qualityGroup, codecGroup, keyframeGroup,
                captureGroup};
        for (RadioGroup group : groups) {
            group.setEnabled(enabled);
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = group.getChildAt(i);
                child.setEnabled(enabled);
                child.setAlpha(enabled ? 1f : 0.45f);
            }
        }
    }

    // ===== Live state =====

    private void applyLiveState(boolean live) {
        if (live == liveShown) return;
        liveShown = live;
        liveButton.setText(live ? "Stop" : "Go Live");
        liveButton.setBackgroundResource(live ? R.drawable.button_live : R.drawable.button_go);
        // Dark text on the live red reaches 5.2:1; white on it would be 3.8:1.
        liveButton.setTextColor(getColor(live ? R.color.bg : android.R.color.white));
        pill.setSelected(live);
        pill.setText(live ? "● LIVE" : "IDLE");
        pill.setTextColor(getColor(live ? R.color.bg : R.color.text_secondary));
        stopNote.setVisibility(live ? View.VISIBLE : View.GONE);
        setControlsEnabled(!live);
    }

    private void bindStats(LiveStats stats) {
        liveCard.setVisibility(stats == null ? View.GONE : View.VISIBLE);
        if (stats == null) return;
        cardFps.setText(StatsFormat.fps(stats.fps));
        cardMbps.setText(StatsFormat.mbps(stats.bytesPerSecond));
        cardDropped.setText(String.valueOf(stats.dropped));
        cardRecovered.setText(String.valueOf(stats.recovered));
        cardViewers.setText(stats.viewers.length == 0 ? "None" : TextUtils.join("\n", stats.viewers));
        meter.setVisibility(stats.soundOn ? View.VISIBLE : View.GONE);
        cardSoundOff.setVisibility(stats.soundOn ? View.GONE : View.VISIBLE);
        cardBattery.setText(stats.batteryPercent < 0
                ? "—"
                : StatsFormat.battery(stats.batteryPercent, stats.charging, stats.batteryTempC));
        warningRow.setVisibility(stats.warning == null ? View.GONE : View.VISIBLE);
        warningText.setText(stats.warning == null ? "" : stats.warning);
    }

    // ===== Settings storage =====

    private void loadSettings() {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        String json = prefs.getString(PREF_SETTINGS, null);
        if (json != null) {
            try {
                settings = StreamSettings.fromJson(new JSONObject(json), defaultName());
                return;
            } catch (JSONException ignored) {
                // fall through to the old preferences, the same way a first launch does
            }
        }
        settings = StreamSettings.defaults(defaultName());
        settings.name = prefs.getString(PREF_NAME, defaultName());
        settings.quality = QUALITIES[clamp(prefs.getInt(PREF_QUALITY, 1), QUALITIES.length)];
        settings.fps = LEGACY_RATES[clamp(prefs.getInt(PREF_RATE, 0), LEGACY_RATES.length)];
    }

    private void loadPresets() {
        presets = Presets.parse(
                getSharedPreferences(PREFS, MODE_PRIVATE).getString(PREF_PRESETS, null),
                defaultName());
    }

    private void persist() {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString(PREF_SETTINGS, settings.toJson().toString())
                .apply();
    }

    private void persistPresets() {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString(PREF_PRESETS, presets.toJson())
                .apply();
    }

    private void refreshPresetSpinner(String selected) {
        presetNames = presets.names();
        List<String> items = new ArrayList<>();
        items.add("Current");
        items.addAll(presetNames);
        binding = true;
        presetSpinner.setAdapter(spinnerAdapter(items.toArray(new String[0])));
        presetSpinner.setSelection(selected == null ? 0 : Math.max(0, items.indexOf(selected)));
        binding = false;
    }

    private void savePreset() {
        int position = presetSpinner.getSelectedItemPosition();
        String suggested = position > 0 && position <= presetNames.size()
                ? presetNames.get(position - 1)
                : settings.name;

        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setText(suggested);
        input.setSelection(input.getText().length());

        new AlertDialog.Builder(this)
                .setTitle("Save preset")
                .setView(input)
                .setPositiveButton("Save", (dialog, which) -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty()) return;
                    readControls();
                    // The label names the preset; the source name inside it is the stream's.
                    presets.put(name, StreamSettings.fromJson(settings.toJson(), defaultName()));
                    persistPresets();
                    refreshPresetSpinner(name);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void deletePreset() {
        int position = presetSpinner.getSelectedItemPosition();
        if (position <= 0 || position > presetNames.size()) return;
        final String name = presetNames.get(position - 1);
        new AlertDialog.Builder(this)
                .setTitle("Delete preset")
                .setMessage("Delete \"" + name + "\"?")
                .setPositiveButton("Delete", (dialog, which) -> {
                    presets.remove(name);
                    persistPresets();
                    refreshPresetSpinner(null);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    // ===== Go Live =====

    private void requestGoLive() {
        onSettingChanged();
        List<String> needed = new ArrayList<>();
        // No sound, no permission prompt: the mic is never touched when the switch is off.
        if (settings.soundOn && checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.RECORD_AUDIO);
        }
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS);
        }

        if (!needed.isEmpty()) {
            requestPermissions(needed.toArray(new String[0]), REQ_PERMISSIONS);
        } else {
            askForCapture();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        if (requestCode == REQ_PERMISSIONS) {
            // Whatever the answer: sound may be off, but the session still goes live.
            askForCapture();
        } else {
            super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        }
    }

    private void askForCapture() {
        MediaProjectionManager manager =
                (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        if (manager == null) {
            return;
        }
        startActivityForResult(manager.createScreenCaptureIntent(), REQ_CAPTURE);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode != REQ_CAPTURE) {
            super.onActivityResult(requestCode, resultCode, data);
            return;
        }
        if (resultCode != RESULT_OK || data == null) {
            return;   // a refusal leaves the screen exactly as it was
        }

        settings.name = normalizedName();
        persist();
        Intent start = new Intent(this, CaptureService.class)
                .setAction(CaptureService.ACTION_START)
                .putExtra(CaptureService.EXTRA_RESULT_CODE, resultCode)
                .putExtra(CaptureService.EXTRA_DATA, data)
                .putExtra(CaptureService.EXTRA_SETTINGS, settings.toJson().toString());
        startForegroundService(start);
    }

    // ===== Small helpers =====

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private static int intTag(RadioGroup group, int fallback) {
        Object tag = checkedTag(group);
        return tag instanceof Integer ? (Integer) tag : fallback;
    }

    private static float floatTag(RadioGroup group, float fallback) {
        Object tag = checkedTag(group);
        return tag instanceof Float ? (Float) tag : fallback;
    }

    private static String stringTag(RadioGroup group, String fallback) {
        Object tag = checkedTag(group);
        return tag instanceof String ? (String) tag : fallback;
    }

    private static Object checkedTag(RadioGroup group) {
        int id = group.getCheckedRadioButtonId();
        if (id == View.NO_ID) return null;
        return group.findViewById(id).getTag();
    }

    private static void checkTag(RadioGroup group, Object tag) {
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (tag != null && tag.equals(child.getTag())) {
                ((RadioButton) child).setChecked(true);
                return;
            }
        }
    }

    private ArrayAdapter<String> spinnerAdapter(String... values) {
        ArrayAdapter<String> adapter =
                new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, values);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        return adapter;
    }

    private static int clamp(int value, int length) {
        return Math.max(0, Math.min(length - 1, value));
    }

    private String defaultName() {
        String name = OMTStreamName.normalize(Build.MODEL);
        return name == null ? "Phone (Screen)" : name;
    }

    /** The name the user typed, made visible to OMT receivers, falling back to the model. */
    private String normalizedName() {
        String name = OMTStreamName.normalize(nameField.getText().toString());
        if (name == null) {
            name = defaultName();
        }
        nameField.setText(name);
        return name;
    }

    private void updateNetworkName() {
        String name = "Wi-Fi";
        ConnectivityManager manager =
                (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        if (manager != null) {
            Network network = manager.getActiveNetwork();
            NetworkCapabilities capabilities =
                    network == null ? null : manager.getNetworkCapabilities(network);
            if (capabilities != null
                    && capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) {
                name = "Ethernet";
            } else if (capabilities != null
                    && capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                WifiManager wifi =
                        (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
                String ssid = wifi == null ? null : wifi.getConnectionInfo().getSSID();
                if (ssid != null && ssid.length() >= 2 && ssid.startsWith("\"")
                        && ssid.endsWith("\"")) {
                    ssid = ssid.substring(1, ssid.length() - 1);
                }
                if (ssid != null && !ssid.isEmpty() && !"<unknown ssid>".equals(ssid)) {
                    name = ssid;
                }
            }
        }
        networkText.setText(name);
    }
}