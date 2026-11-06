package io.github.bachtam2001.breadomtscreen;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioPlaybackCaptureConfiguration;
import android.media.AudioPlaybackConfiguration;
import android.media.AudioRecord;
import android.media.AudioTimestamp;
import android.media.MediaCodecInfo;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Display;
import android.view.WindowManager;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import io.github.bachtam2001.breadomtscreen.omt.OMTHXEncoder;
import io.github.bachtam2001.breadomtscreen.omt.OMTHXFormat;
import io.github.bachtam2001.breadomtscreen.omt.OMTSender;
import io.github.bachtam2001.breadomtscreen.settings.RateChoice;
import io.github.bachtam2001.breadomtscreen.settings.SizeCap;
import io.github.bachtam2001.breadomtscreen.settings.StreamSettings;
import io.github.bachtam2001.breadomtscreen.settings.Warnings;

/**
 * Owns the one MediaProjection session: a VirtualDisplay whose surface is attached only while a
 * viewer is connected, a hardware encoder fed by that display, and playback-capture audio on the
 * same monotonic clock.
 */
public class CaptureService extends Service {

    private static final String TAG = "CaptureService";

    public static final String ACTION_START =
            "io.github.bachtam2001.breadomtscreen.action.START";
    public static final String ACTION_STOP =
            "io.github.bachtam2001.breadomtscreen.action.STOP";

    public static final String EXTRA_RESULT_CODE = "resultCode";
    public static final String EXTRA_DATA = "data";
    /** The JSON of a {@link StreamSettings}; the only stream setting the service takes. */
    public static final String EXTRA_SETTINGS = "settings";

    private static final String DEFAULT_NAME = "Phone (Screen)";

    /** Shown while playback capture has no permission: the session still goes live, silently. */
    public static final String SOUND_OFF_COPY =
            "Sound is off: Android needs the Record audio permission to capture game sound.";

    private static final String CHANNEL_ID = "bread-omt-screen";
    private static final int NOTIFICATION_ID = 1;
    private static final int ANNOUNCE_PORT = 6400;
    private static final int SAMPLE_RATE = 48000;
    private static final int CHANNELS = 2;
    private static final int AUDIO_FRAMES = 960;          // 20 ms
    // How far the audio stamps may stray from the capture clock before they are re-aligned with it.
    // Above one mixer period (~21 ms): the reported capture position counts what sits in the system's
    // capture pipe, so it jumps by up to a period, and re-aligning on that jitter jumped the stamps.
    private static final long ANCHOR_TOLERANCE_NS = 40_000_000L;
    // A new probe measurement moves the sound only when it differs this much (a few ms of detection
    // jitter would otherwise jump the stamps every 20 s).
    private static final long PROBE_TOLERANCE_NS = 15_000_000L;
    private static final long POLL_MS = 250;
    private static final long VIEWER_HOLD_MS = 5000;

    /** One activity; it survives the service, which only pushes status. */
    public interface StatusListener {
        /** {@code stats} is null while not live. */
        void onStatus(String statusLine, float level, boolean soundOff, LiveStats stats);
    }

    private static volatile StatusListener statusListener;
    private static volatile boolean running;

    public static void setStatusListener(StatusListener listener) {
        statusListener = listener;
    }

    /** True between a successful start and teardown; the activity uses it to label the button. */
    public static boolean isRunning() {
        return running;
    }

    /** The exact copy the phone and its notification show. Pure, so the JVM test can pin it. */
    public static String statusLine(boolean live, int width, int height, int fps, int viewers) {
        if (!live) {
            return "Idle: waiting for a viewer";
        }
        return "Live: " + width + "×" + height + " " + fps + " fps · " + viewers + " viewer(s)";
    }

    /** A failed encoder is not retried until every viewer leaves; retrying every poll would reconfigure
     * a codec four times a second for as long as somebody watches. */
    static boolean shouldStartEncoder(boolean capture, boolean encoderRunning, boolean failed) {
        return capture && !encoderRunning && !failed;
    }

    static String encoderFailedLine(int width, int height) {
        return "Could not start the video encoder at " + width + "×" + height;
    }

    /** Whether this codec setting really picks H.265. "hevc" without an encoder falls back to H.264. */
    static boolean usesHevc(String codecSetting, boolean hasHevc) {
        return !"h264".equals(codecSetting) && hasHevc;
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ViewerGate viewerGate = new ViewerGate(VIEWER_HOLD_MS);

    private OMTSender sender;
    private Announcer announcer;
    private MediaProjection projection;
    private VirtualDisplay virtualDisplay;
    private OMTHXEncoder encoder;
    private DisplayManager displayManager;

    private String codecMime;
    private int codecTag;
    private boolean hevc;
    private StreamSettings settings = StreamSettings.defaults(DEFAULT_NAME);
    private int fps = 60;
    private int liveWidth;
    private int liveHeight;
    private int densityDpi;

    private AudioRecord audioRecord;
    // Picture and sound leave the phone together. Sound is stamped with when the phone's speaker plays
    // it (video players show each picture then), found by playing a chirp and hearing it come back,
    // and held until that time; the picture waits only when the sound would still come later.
    private final AvSync avSync = new AvSync();
    private TimedQueue videoQueue;
    private TimedQueue audioQueue;
    private SpeakerProbe speakerProbe;
    // Games show each picture at once instead of waiting for its sound to reach the speaker, so while
    // one plays sound is stamped with when the mixer took it, not when the speaker plays it.
    private AudioManager.AudioPlaybackCallback playbackWatch;
    private volatile boolean gameSound;
    private Thread audioThread;
    private volatile boolean audioRunning;
    private volatile float level;
    private volatile boolean soundOff;
    private boolean stopped;
    private boolean captureFailed;
    private String lastNotificationLine;
    private PowerManager.WakeLock wakeLock;

    // Live stats: counted where they happen, sampled once the window is at least a second long.
    private final AtomicLong codedFrames = new AtomicLong();
    private final AtomicLong codedBytes = new AtomicLong();
    private final AtomicLong recoveredFrames = new AtomicLong();
    private long windowStartMs;
    private long windowFrames;
    private long windowBytes;
    private double shownFps;
    private long shownBytesPerSecond;
    private long batteryReadMs;
    private int batteryPercent = -1;
    private boolean charging;
    private float batteryTempC;

    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            if (stopped) return;
            final long nowMs = SystemClock.elapsedRealtime();
            if (sender != null) {
                // getViewerCount() counts but does not reap a peer that hung up; this does, so an
                // idle announcement does not keep a dead viewer's socket for the whole session.
                sender.pollStatsForReaping();
            }
            final int viewers = sender == null ? 0 : sender.getViewerCount();
            final boolean capture = viewerGate.update(viewers, nowMs);
            if (!capture) {
                captureFailed = false;
            }
            if (shouldStartEncoder(capture, encoder != null, captureFailed)) {
                beginCapture();
            } else if (!capture && encoder != null) {
                endCapture();
            }
            updateRates(nowMs);
            publishStatus(viewers);
            handler.postDelayed(this, POLL_MS);
        }
    };

    private final MediaProjection.Callback projectionCallback = new MediaProjection.Callback() {
        @Override
        public void onStop() {
            // The user ended sharing from Android's own UI; that is Stop.
            Log.i(TAG, "MediaProjection stopped by the system");
            stopSession();
        }

        @Override
        public void onCapturedContentResize(int width, int height) {
            handleSizeChange(width, height);
        }
    };

    private final DisplayManager.DisplayListener displayListener =
            new DisplayManager.DisplayListener() {
                @Override
                public void onDisplayAdded(int displayId) {
                }

                @Override
                public void onDisplayRemoved(int displayId) {
                }

                @Override
                public void onDisplayChanged(int displayId) {
                    // Before Android 14 there is no onCapturedContentResize; rotation shows up
                    // here as a changed default display.
                    if (Build.VERSION.SDK_INT < 34 && displayId == Display.DEFAULT_DISPLAY) {
                        handleDisplaySize();
                    }
                }
            };

    @Override
    public void onCreate() {
        super.onCreate();
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null) {
            manager.createNotificationChannel(new NotificationChannel(
                    CHANNEL_ID, getString(R.string.app_name), NotificationManager.IMPORTANCE_LOW));
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (ACTION_STOP.equals(intent.getAction())) {
            stopSession();
            return START_NOT_STICKY;
        }
        if (ACTION_START.equals(intent.getAction())) {
            startSession(intent);
        }
        return START_NOT_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        stopSession();
        super.onDestroy();
    }

    private void startSession(Intent intent) {
        if (stopped || sender != null) return;

        final int resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0);
        final Intent data;
        if (Build.VERSION.SDK_INT >= 33) {
            data = intent.getParcelableExtra(EXTRA_DATA, Intent.class);
        } else {
            data = intent.getParcelableExtra(EXTRA_DATA);
        }
        if (resultCode == 0 || data == null) {
            Log.e(TAG, "No MediaProjection consent; nothing to start");
            stopSelf();
            return;
        }

        settings = parseSettings(intent.getStringExtra(EXTRA_SETTINGS));
        // With sound switched off there is nothing to warn about; only a missing permission is.
        soundOff = settings.soundOn
                && checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED;

        // startForeground must come first: from Android 14 getMediaProjection requires a running
        // mediaProjection foreground service.
        startForeground(NOTIFICATION_ID, buildNotification(statusLine(false, 0, 0, 0, 0)),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);

        MediaProjectionManager manager =
                (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        projection = manager == null ? null : manager.getMediaProjection(resultCode, data);
        if (projection == null) {
            Log.e(TAG, "Could not obtain MediaProjection");
            stopSession();
            return;
        }

        hevc = usesHevc(settings.codec, Codecs.hasHevc());
        codecMime = hevc ? "video/hevc" : "video/avc";
        codecTag = hevc ? OMTSender.CODEC_HEVC : OMTSender.CODEC_H264;

        int[] display = readDisplayMetrics();
        int[] capped = SizeCap.cap(display[0], display[1], settings.shortSideCap);
        densityDpi = display[2];
        // The rate list is measured at the capped size, before SizeFit shrinks it further: a rate
        // the codec cannot hold there would make the shrink undo the user's choice.
        fps = RateChoice.fallback(settings.fps,
                Codecs.availableRates(this, codecMime, capped[0], capped[1]));
        liveWidth = capped[0];
        liveHeight = capped[1];
        int[] fit = fitSize(liveWidth, liveHeight);
        if (fit != null) {
            liveWidth = fit[0];
            liveHeight = fit[1];
        }

        sender = new OMTSender();
        if (!sender.init(settings.name, liveWidth, liveHeight, fps, settings.quality)) {
            Log.e(TAG, "OMT sender failed to start");
            stopSession();
            return;
        }
        running = true;
        acquireWakeLock();

        announcer = new Announcer(this);
        announcer.start(settings.name, ANNOUNCE_PORT);

        projection.registerCallback(projectionCallback, handler);

        virtualDisplay = projection.createVirtualDisplay("OMT Screen",
                liveWidth, liveHeight, densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                null, null, handler);

        if (Build.VERSION.SDK_INT < 34) {
            displayManager = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
            if (displayManager != null) {
                displayManager.registerDisplayListener(displayListener, handler);
            }
        }

        publishStatus(0);
        handler.postDelayed(poll, POLL_MS);
    }

    private void stopSession() {
        if (stopped) return;
        stopped = true;
        running = false;

        handler.removeCallbacks(poll);

        if (displayManager != null) {
            displayManager.unregisterDisplayListener(displayListener);
            displayManager = null;
        }

        endCapture();

        if (virtualDisplay != null) {
            virtualDisplay.release();
            virtualDisplay = null;
        }

        if (projection != null) {
            try {
                projection.unregisterCallback(projectionCallback);
            } catch (Exception e) {
                Log.w(TAG, "projection.unregisterCallback failed", e);
            }
            projection.stop();
            projection = null;
        }

        if (announcer != null) {
            announcer.stop();
            announcer = null;
        }

        if (sender != null) {
            sender.cleanup();
            sender = null;
        }

        releaseWakeLock();

        // The activity may still be visible: give it the idle line so its button is not left on
        // Stop (which would otherwise look like Go Live is unavailable until the app restarts).
        StatusListener listener = statusListener;
        if (listener != null) {
            listener.onStatus(statusLine(false, 0, 0, 0, 0), 0f, false, null);
        }

        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    // ===== Encode only while someone watches =====

    private void beginCapture() {
        startEncoder();
        if (encoder != null && settings.soundOn) {
            startAudio();
        }
    }

    private void endCapture() {
        stopAudio();
        stopEncoder();
    }

    private void startEncoder() {
        if (encoder != null || virtualDisplay == null) return;
        try {
            encoder = new OMTHXEncoder(codecMime, codecTag, liveWidth, liveHeight, fps,
                    OMTHXFormat.bitrate(liveWidth, liveHeight, fps, settings.quality, hevc),
                    settings.keyframeSeconds);
            final OMTHXEncoder enc = encoder;
            final TimedQueue delay = new TimedQueue("OMTPictureDelay");
            videoQueue = delay;
            enc.start((data, offset, length, tag, width, height, fpsN, fpsD, ptsNs, keyframe) -> {
                codedFrames.incrementAndGet();
                codedBytes.addAndGet(length);
                OMTSender s = sender;
                if (s != null) {
                    final long now = System.nanoTime();
                    final long due = avSync.videoDueNs(ptsNs, now);
                    if (!delay.sendNowIfFree(due, now, () ->
                            s.sendCoded(data, offset, length, tag, width, height, fpsN, fpsD, ptsNs))) {
                        // Held: the encoder's buffer is only valid during this callback.
                        final ByteBuffer copy = copyOf(data, offset, length);
                        delay.push(due, () -> {
                            OMTSender later = sender;
                            if (later != null) {
                                later.sendCoded(copy, 0, length, tag, width, height, fpsN, fpsD, ptsNs);
                            }
                        });
                    }
                    // A receiver lost a frame: answer with a keyframe now instead of freezing up to
                    // the keyframe interval. This is the "Recovered" number on the live card.
                    if (s.takeKeyframeRequest()) {
                        recoveredFrames.incrementAndGet();
                        enc.requestKeyframe();
                    }
                }
            });
            virtualDisplay.setSurface(encoder.getInputSurface());
        } catch (IOException | RuntimeException e) {
            Log.e(TAG, "Encoder did not start at " + liveWidth + "x" + liveHeight, e);
            captureFailed = true;
            if (encoder != null) {
                encoder.stop();
                encoder = null;
            }
            if (videoQueue != null) {
                videoQueue.stop();
                videoQueue = null;
            }
            virtualDisplay.setSurface(null);
        }
    }

    private void stopEncoder() {
        if (virtualDisplay != null) {
            virtualDisplay.setSurface(null);
        }
        OMTHXEncoder victim = encoder;
        encoder = null;
        if (victim != null) {
            victim.stop();
        }
        TimedQueue delay = videoQueue;
        videoQueue = null;
        if (delay != null) {
            delay.stop();
        }
    }

    private static ByteBuffer copyOf(ByteBuffer src, int offset, int length) {
        ByteBuffer from = src.duplicate();
        from.limit(offset + length);
        from.position(offset);
        ByteBuffer copy = ByteBuffer.allocateDirect(length);
        copy.put(from);
        copy.flip();
        return copy;
    }

    // ===== Size changes =====

    private void handleDisplaySize() {
        int[] display = readDisplayMetrics();
        handleSizeChange(display[0], display[1]);
    }

    private void handleSizeChange(int width, int height) {
        if (virtualDisplay == null) return;
        int[] capped = SizeCap.cap(width, height, settings.shortSideCap);
        // The new size may allow a different rate (some encoders are not symmetric). Always start
        // from the user's choice, so rotating back can raise it again.
        final int oldFps = fps;
        fps = RateChoice.fallback(settings.fps,
                Codecs.availableRates(this, codecMime, capped[0], capped[1]));
        int[] fit = fitSize(capped[0], capped[1]);
        if (fit == null) {
            fps = oldFps;
            return;
        }
        if (fit[0] == liveWidth && fit[1] == liveHeight && fps == oldFps) return;

        boolean encoding = encoder != null;
        if (encoding) stopEncoder();
        liveWidth = fit[0];
        liveHeight = fit[1];
        virtualDisplay.resize(liveWidth, liveHeight, densityDpi);
        if (encoding) startEncoder();
    }

    private int[] readDisplayMetrics() {
        WindowManager windowManager = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        Display display = windowManager == null ? null : windowManager.getDefaultDisplay();
        DisplayMetrics metrics = new DisplayMetrics();
        if (display != null) {
            display.getRealMetrics(metrics);
        } else {
            metrics = getResources().getDisplayMetrics();
        }
        return new int[]{metrics.widthPixels, metrics.heightPixels, metrics.densityDpi};
    }

    private int[] fitSize(int width, int height) {
        MediaCodecInfo.CodecCapabilities capabilities = Codecs.encoderCapabilities(codecMime);
        if (capabilities != null) {
            int[] fit = SizeFit.fit(width, height, fps, Codecs.limits(capabilities));
            if (fit != null) return fit;
        }
        // No capability table (or nothing fits): send the request with even sides.
        int evenWidth = width & ~1;
        int evenHeight = height & ~1;
        if (evenWidth < 2 || evenHeight < 2) return null;
        return new int[]{evenWidth, evenHeight, fps};
    }

    private static StreamSettings parseSettings(String json) {
        if (json == null) return StreamSettings.defaults(DEFAULT_NAME);
        try {
            return StreamSettings.fromJson(new JSONObject(json), DEFAULT_NAME);
        } catch (JSONException e) {
            // A corrupt blob must not keep a phone off the air: the defaults are a valid stream.
            Log.w(TAG, "Unreadable settings; using defaults", e);
            return StreamSettings.defaults(DEFAULT_NAME);
        }
    }

    // ===== Audio =====

    private void startAudio() {
        if (audioRunning || projection == null) return;
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            soundOff = true;
            return;
        }
        try {
            AudioPlaybackCaptureConfiguration.Builder builder =
                    new AudioPlaybackCaptureConfiguration.Builder(projection)
                            .addMatchingUsage(AudioAttributes.USAGE_GAME);
            if (!settings.gameOnly) {
                builder.addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                        .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN);
            }
            AudioPlaybackCaptureConfiguration capture = builder.build();

            final int minBytes = AudioRecord.getMinBufferSize(SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_FLOAT);
            final int bufferBytes = Math.max(minBytes, AUDIO_FRAMES * CHANNELS * 4 * 4);

            audioRecord = new AudioRecord.Builder()
                    .setAudioFormat(new AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                            .setSampleRate(SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
                            .build())
                    .setBufferSizeInBytes(bufferBytes)
                    .setAudioPlaybackCaptureConfig(capture)
                    .build();

            audioRecord.startRecording();
            audioQueue = new TimedQueue("OMTSoundDelay");
            try {
                speakerProbe = new SpeakerProbe();
            } catch (RuntimeException e) {
                Log.w(TAG, "Cannot play the speaker probe; sound is not shifted", e);
            }
            final AudioManager audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            if (audioManager != null) {
                playbackWatch = new AudioManager.AudioPlaybackCallback() {
                    @Override
                    public void onPlaybackConfigChanged(List<AudioPlaybackConfiguration> configs) {
                        gameSound = anyGame(configs);
                    }
                };
                audioManager.registerAudioPlaybackCallback(playbackWatch, new Handler(Looper.getMainLooper()));
                gameSound = anyGame(audioManager.getActivePlaybackConfigurations());
            }
            soundOff = false;
            audioRunning = true;
            audioThread = new Thread(this::audioLoop, "OMTAudio");
            audioThread.setDaemon(true);
            audioThread.start();
        } catch (RuntimeException e) {
            Log.e(TAG, "Playback capture did not start", e);
            soundOff = true;
            releaseAudio();
        }
    }

    private void stopAudio() {
        audioRunning = false;
        if (audioRecord != null) {
            try {
                audioRecord.stop();
            } catch (IllegalStateException e) {
                Log.w(TAG, "AudioRecord.stop failed", e);
            }
        }
        if (audioThread != null) {
            try {
                audioThread.join(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            audioThread = null;
        }
        if (audioQueue != null) {
            audioQueue.stop();
            audioQueue = null;
        }
        if (speakerProbe != null) {
            speakerProbe.stop();
            speakerProbe = null;
        }
        if (playbackWatch != null) {
            final AudioManager audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            if (audioManager != null) audioManager.unregisterAudioPlaybackCallback(playbackWatch);
            playbackWatch = null;
        }
        gameSound = false;
        releaseAudio();
        level = 0f;
    }

    private static boolean anyGame(List<AudioPlaybackConfiguration> configs) {
        for (AudioPlaybackConfiguration c : configs) {
            if (c.getAudioAttributes().getUsage() == AudioAttributes.USAGE_GAME) return true;
        }
        return false;
    }

    private void releaseAudio() {
        if (audioRecord != null) {
            try {
                audioRecord.release();
            } catch (Exception e) {
                Log.w(TAG, "AudioRecord.release failed", e);
            }
            audioRecord = null;
        }
    }

    private void audioLoop() {
        final float[] interleaved = new float[AUDIO_FRAMES * CHANNELS];
        long firstFrameNs = -1;
        long framesSoFar = 0;
        long nextCheck = 0;  // framesSoFar at which to measure the capture clock again
        long speakerShiftNs = 0; // capture time -> when the phone's speaker plays it, from the probe
        long mixerShiftNs = 0;   // capture time -> when the mixer took it
        boolean shifted = false;
        long heardNs = -1;       // when the latest chirp was captured, until paired with its speaker time
        long lastHeardNs = Long.MIN_VALUE / 2;  // half, so atNs - lastHeardNs cannot overflow
        int pairedChirp = 0;
        while (audioRunning) {
            final AudioRecord record = audioRecord;
            if (record == null) return;
            final int read;
            try {
                read = record.read(interleaved, 0, interleaved.length, AudioRecord.READ_BLOCKING);
            } catch (IllegalStateException e) {
                Log.w(TAG, "AudioRecord.read after stop", e);
                return;
            }
            if (read < 0) {
                // ERROR_DEAD_OBJECT / ERROR_INVALID_OPERATION: continuing would spin this thread at
                // full speed for the rest of the session.
                Log.e(TAG, "AudioRecord.read failed: " + read);
                return;
            }
            if (read == 0) continue;

            final int framesRead = read / CHANNELS;
            if (framesSoFar >= nextCheck) {
                final long measured = measuredFrameZeroNs(record, framesSoFar + framesRead);
                firstFrameNs = firstFrameNs < 0 ? measured
                        : AudioPack.anchor(firstFrameNs, measured, ANCHOR_TOLERANCE_NS);
                nextCheck = framesSoFar + SAMPLE_RATE;  // once a second
            }
            final float[] planar = AudioPack.toPlanar(interleaved, framesRead, CHANNELS);
            final long capturedNs = AudioPack.ptsNs(firstFrameNs, framesSoFar, SAMPLE_RATE);
            final SpeakerProbe probe = speakerProbe;
            if (probe != null) {
                final int at = AudioPack.probeOnset(planar, framesRead);  // the first channel
                final long atNs = AudioPack.ptsNs(capturedNs, Math.max(0, at), SAMPLE_RATE);
                if (at >= 0 && atNs - lastHeardNs > 200_000_000L) {      // the chirp spans two blocks
                    heardNs = atNs;
                    lastHeardNs = atNs;
                }
                if (heardNs >= 0 && probe.chirpId() != pairedChirp) {
                    final long measured = probe.chirpSpeakerNs() - heardNs;
                    if (Math.abs(measured) < 1_000_000_000L) {  // else not this chirp: wait for the next
                        final long mixer = probe.chirpMixerNs() - heardNs;
                        speakerShiftNs = shifted
                                ? AudioPack.anchor(speakerShiftNs, measured, PROBE_TOLERANCE_NS) : measured;
                        mixerShiftNs = shifted ? AudioPack.anchor(mixerShiftNs, mixer, PROBE_TOLERANCE_NS) : mixer;
                        shifted = true;
                    }
                    pairedChirp = probe.chirpId();
                    heardNs = -1;
                }
            }
            // When the phone's speaker plays this block: what a video player lines its picture up with.
            final long ptsNs = capturedNs + (gameSound ? mixerShiftNs : speakerShiftNs);
            final long endNs = AudioPack.ptsNs(ptsNs, framesRead, SAMPLE_RATE);
            final OMTSender s = sender;
            final TimedQueue q = audioQueue;
            if (s != null && q != null) {
                final int frames = framesRead;
                final Runnable send = () -> {
                    s.sendAudio(planar, CHANNELS, frames, SAMPLE_RATE, ptsNs);
                    avSync.audioSent(System.nanoTime(), endNs);
                };
                if (!q.sendNowIfFree(endNs, System.nanoTime(), send)) q.push(endNs, send);
            }
            framesSoFar += framesRead;
            level = AudioPack.level(interleaved, read);
        }
    }

    /** When sample 0 was captured; `framesRead` samples have been read so far, this block included. */
    private static long measuredFrameZeroNs(AudioRecord record, long framesRead) {
        AudioTimestamp timestamp = new AudioTimestamp();
        if (record.getTimestamp(timestamp, AudioTimestamp.TIMEBASE_MONOTONIC) == AudioRecord.SUCCESS) {
            return AudioPack.frameZeroNs(timestamp.nanoTime, timestamp.framePosition, SAMPLE_RATE);
        }
        // No timestamp yet: the last sample read was captured about now.
        return AudioPack.frameZeroNs(System.nanoTime(), framesRead, SAMPLE_RATE);
    }

    // ===== Status, live stats and notification =====

    /** Frames and bytes per second, sampled over a window of at least a second. */
    private void updateRates(long nowMs) {
        final long frames = codedFrames.get();
        final long bytes = codedBytes.get();
        if (windowStartMs == 0) {
            windowStartMs = nowMs;
            windowFrames = frames;
            windowBytes = bytes;
            return;
        }
        final long elapsed = nowMs - windowStartMs;
        if (elapsed < 1000) return;   // keep the previous value between windows
        shownFps = (frames - windowFrames) * 1000d / elapsed;
        shownBytesPerSecond = Math.round((bytes - windowBytes) * 1000d / elapsed);
        windowStartMs = nowMs;
        windowFrames = frames;
        windowBytes = bytes;
    }

    /** The sticky battery broadcast, read once a second in step with the rates. */
    private void readBattery(long nowMs) {
        if (nowMs - batteryReadMs < 1000) return;
        batteryReadMs = nowMs;
        Intent battery = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (battery == null) {
            batteryPercent = -1;
            return;
        }
        final int level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        final int scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
        batteryPercent = level >= 0 && scale > 0 ? Math.round(level * 100f / scale) : -1;
        final int status = battery.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        charging = status == BatteryManager.BATTERY_STATUS_CHARGING
                || status == BatteryManager.BATTERY_STATUS_FULL;
        // Not every phone reports it; NaN hides it on the card rather than showing "0 °C".
        batteryTempC = battery.hasExtra(BatteryManager.EXTRA_TEMPERATURE)
                ? battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f
                : Float.NaN;
    }

    private LiveStats buildLiveStats(long nowMs) {
        readBattery(nowMs);
        LiveStats stats = new LiveStats();
        stats.fps = shownFps;
        stats.bytesPerSecond = shownBytesPerSecond;
        stats.dropped = sender == null ? 0 : sender.getFramesDropped();
        stats.recovered = recoveredFrames.get();
        stats.viewers = sender == null ? new String[0] : sender.getViewerAddresses();
        stats.soundOn = settings.soundOn && !soundOff;
        stats.batteryPercent = batteryPercent;
        stats.charging = charging;
        stats.batteryTempC = batteryTempC;
        PowerManager powerManager = (PowerManager) getSystemService(Context.POWER_SERVICE);
        stats.warning = powerManager == null
                ? null
                : Warnings.pick(powerManager.getCurrentThermalStatus(), batteryPercent, charging);
        return stats;
    }

    private void publishStatus(int viewers) {
        final String line;
        if (encoder != null) {
            line = statusLine(true, liveWidth, liveHeight, fps, viewers);
        } else if (captureFailed) {
            line = encoderFailedLine(liveWidth, liveHeight);
        } else {
            line = statusLine(false, 0, 0, 0, 0);
        }
        final LiveStats stats = encoder == null ? null : buildLiveStats(SystemClock.elapsedRealtime());
        final float currentLevel = audioRunning ? level : 0f;
        StatusListener listener = statusListener;
        if (listener != null) {
            listener.onStatus(line, currentLevel, soundOff, stats);
        }
        final String notificationLine = stats == null || stats.warning == null
                ? line
                : line + " · " + stats.warning;
        if (!notificationLine.equals(lastNotificationLine)) {
            lastNotificationLine = notificationLine;
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.notify(NOTIFICATION_ID, buildNotification(notificationLine));
            }
        }
    }

    // ===== Keep the screen on =====

    @SuppressWarnings("deprecation")   // SCREEN_BRIGHT_WAKE_LOCK: the game's window owns the screen
    private void acquireWakeLock() {
        if (!settings.keepScreenOn || wakeLock != null) return;
        PowerManager powerManager = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (powerManager == null) return;
        wakeLock = powerManager.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK | PowerManager.ON_AFTER_RELEASE,
                "OMTScreen:live");
        wakeLock.setReferenceCounted(false);
        wakeLock.acquire();
    }

    private void releaseWakeLock() {
        if (wakeLock == null) return;
        if (wakeLock.isHeld()) wakeLock.release();
        wakeLock = null;
    }

    private Notification buildNotification(String text) {
        Intent stop = new Intent(this, CaptureService.class).setAction(ACTION_STOP);
        PendingIntent stopIntent = PendingIntent.getService(this, 0, stop,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        return new Notification.Builder(this, CHANNEL_ID)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(text)
                .setSmallIcon(android.R.drawable.presence_video_online)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(
                        android.R.drawable.ic_delete, "Stop", stopIntent).build())
                .build();
    }
}