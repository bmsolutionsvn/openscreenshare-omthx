package io.github.bachtam2001.breadomtscreen;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTimestamp;
import android.media.AudioTrack;
import android.util.Log;

/**
 * Measures how long media sound takes from the mixer to the speaker (or headphones), the delay a
 * video player waits before showing each picture. It plays silence as a media stream, as a video
 * player's sound would go, and reads that track's playback position once a second. 0 until known.
 */
final class OutputLatency {

    private static final String TAG = "OutputLatency";
    private static final int RATE = 48000;
    private static final int BLOCK = 960;  // 20 ms
    private static final long MAX_NS = 400_000_000L;

    private final AudioTrack track;
    private final Thread thread;
    private volatile boolean running = true;
    private volatile long latencyNs = 0;

    OutputLatency() {
        track = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                        .build())
                .setAudioFormat(new AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build())
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build();
        track.play();
        thread = new Thread(this::loop, "OMTOutputLatency");
        thread.setDaemon(true);
        thread.start();
    }

    long latencyNs() {
        return latencyNs;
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
        final short[] silence = new short[BLOCK];
        final AudioTimestamp ts = new AudioTimestamp();
        long nextMeasure = System.nanoTime() + 500_000_000L;  // let the output settle first
        while (running) {
            if (track.write(silence, 0, BLOCK, AudioTrack.WRITE_BLOCKING) < 0) {
                Log.w(TAG, "silent track failed; output latency left at " + latencyNs / 1_000_000 + " ms");
                return;
            }
            final long now = System.nanoTime();
            if (now < nextMeasure || !track.getTimestamp(ts)) continue;
            nextMeasure = now + 1_000_000_000L;
            final long mixed = track.getPlaybackHeadPosition() & 0xFFFFFFFFL;
            final long sample = AudioPack.outputLatencyNs(mixed, ts.framePosition, ts.nanoTime, now, RATE);
            if (sample < 0 || sample > MAX_NS) continue;
            // The head moves a mixer period at a time; a few seconds' average evens that out.
            latencyNs = latencyNs == 0 ? sample : latencyNs + (sample - latencyNs) / 4;
        }
    }
}
