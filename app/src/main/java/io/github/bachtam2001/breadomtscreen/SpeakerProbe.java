package io.github.bachtam2001.breadomtscreen;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTimestamp;
import android.media.AudioTrack;
import android.util.Log;

/**
 * Plays a quiet 18 kHz chirp as media sound every 20 s and works out when it leaves the speaker.
 * The capture finds the same chirp, so (speaker time - captured time) maps every captured sample to
 * when the phone's speaker plays it: the moment a video player shows the matching picture. Android's
 * own reports of capture and output delay are not reliable enough for this (on a Xiaomi 14T they
 * were off by ~300 ms together).
 */
final class SpeakerProbe {

    private static final String TAG = "SpeakerProbe";
    private static final int RATE = 48000;
    private static final int BLOCK = 960;                       // 20 ms
    private static final long FIRST_NS = 1_000_000_000L;        // let the output settle first
    private static final long EVERY_NS = 20_000_000_000L;       // follows headphones coming and going

    private final AudioTrack track;
    private final Thread thread;
    private volatile boolean running = true;
    /** Speaker time of the latest chirp's first sample, System.nanoTime(); 0 until one is timed. */
    private volatile long chirpSpeakerNs;
    /** When the mixer took the same chirp, before the speaker's delay. */
    private volatile long chirpMixerNs;
    /** Bumped for each chirp timed, so the capture pairs one detection with one chirp. */
    private volatile int chirpId;

    SpeakerProbe() {
        track = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                        .build())
                .setAudioFormat(new AudioFormat.Builder()
                        // What video players send (ExoPlayer, YouTube), so the probe takes their path.
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                        .build())
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build();
        track.play();
        thread = new Thread(this::loop, "OMTSpeakerProbe");
        thread.setDaemon(true);
        thread.start();
    }

    int chirpId() {
        return chirpId;
    }

    long chirpSpeakerNs() {
        return chirpSpeakerNs;
    }

    long chirpMixerNs() {
        return chirpMixerNs;
    }

    void stop() {
        running = false;
        try {
            thread.join(500);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        try {
            track.stop();
        } catch (IllegalStateException ignored) {
            // never started
        }
        track.release();
    }

    private void loop() {
        final short[] block = new short[BLOCK * 2];  // stereo, interleaved
        final AudioTimestamp ts = new AudioTimestamp();
        long written = 0;
        long chirpFrame = -1;  // the chirp's first frame while its speaker time is still unknown
        long nextChirp = System.nanoTime() + FIRST_NS;
        while (running) {
            final boolean chirpNow = chirpFrame < 0 && System.nanoTime() >= nextChirp;
            final int blocks = chirpNow ? 2 : 1;  // the 40 ms chirp is two blocks
            for (int b = 0; b < blocks; b++) {
                for (int i = 0; i < BLOCK; i++) {
                    final short s = chirpNow ? (short) Math.round(AudioPack.probeSample(b * BLOCK + i) * 32767) : 0;
                    block[2 * i] = s;
                    block[2 * i + 1] = s;
                }
                if (track.write(block, 0, block.length, AudioTrack.WRITE_BLOCKING) < 0) {
                    Log.w(TAG, "probe track failed");
                    return;
                }
            }
            if (chirpNow) {
                chirpFrame = written;
                nextChirp = System.nanoTime() + EVERY_NS;
            }
            written += (long) blocks * BLOCK;
            if (chirpNow || chirpFrame < 0) continue;
            final long head = track.getPlaybackHeadPosition() & 0xFFFFFFFFL;
            if (head < chirpFrame) continue;
            // When the mixer took the chirp: sound lined up with the screen as captured.
            chirpMixerNs = System.nanoTime() - (head - chirpFrame) * 1_000_000_000L / RATE;
            // No playback timestamps (the emulator gives none): fall back to the mixer's time.
            chirpSpeakerNs = track.getTimestamp(ts) && ts.framePosition > 0
                    ? ts.nanoTime + (chirpFrame - ts.framePosition) * 1_000_000_000L / RATE
                    : chirpMixerNs;
            chirpId++;
            chirpFrame = -1;
        }
    }
}
