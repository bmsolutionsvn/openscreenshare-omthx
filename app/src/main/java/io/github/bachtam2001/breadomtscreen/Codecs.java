package io.github.bachtam2001.breadomtscreen;

import android.content.Context;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.view.Display;
import android.view.WindowManager;

import io.github.bachtam2001.breadomtscreen.omt.OMTHXFormat;
import io.github.bachtam2001.breadomtscreen.settings.RateChoice;

/** The phone's encoder table and its display, in the two answers the screen and the service ask. */
final class Codecs {

    private Codecs() {
    }

    static MediaCodecInfo.CodecCapabilities encoderCapabilities(String mime) {
        if (mime == null) return null;
        MediaCodecList list = new MediaCodecList(MediaCodecList.REGULAR_CODECS);
        for (MediaCodecInfo info : list.getCodecInfos()) {
            if (!info.isEncoder()) continue;
            for (String type : info.getSupportedTypes()) {
                if (type.equalsIgnoreCase(mime)) {
                    try {
                        return info.getCapabilitiesForType(type);
                    } catch (IllegalArgumentException e) {
                        return null;
                    }
                }
            }
        }
        return null;
    }

    static OMTHXFormat.Limits limits(final MediaCodecInfo.CodecCapabilities capabilities) {
        final MediaCodecInfo.VideoCapabilities video = capabilities.getVideoCapabilities();
        return (width, height) -> {
            try {
                if (!video.isSizeSupported(width, height)) return 0;
                return (int) Math.floor(video.getSupportedFrameRatesFor(width, height).getUpper());
            } catch (RuntimeException e) {
                return 0;
            }
        };
    }

    static boolean hasHevc() {
        return encoderCapabilities("video/hevc") != null;
    }

    /** The highest refresh rate the panel reports; 60 when the display cannot answer. */
    static float displayMaxHz(Context context) {
        WindowManager windowManager =
                (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
        Display display = windowManager == null ? null : windowManager.getDefaultDisplay();
        if (display == null) return 60f;
        float max = 0f;
        for (Display.Mode mode : display.getSupportedModes()) {
            max = Math.max(max, mode.getRefreshRate());
        }
        return max > 0f ? max : 60f;
    }

    /** The rates this phone can really do at this size with this codec. */
    static int[] availableRates(Context context, String mime, int width, int height) {
        MediaCodecInfo.CodecCapabilities capabilities = encoderCapabilities(mime);
        if (capabilities == null) return RateChoice.available(displayMaxHz(context), r -> false);
        final OMTHXFormat.Limits limit = limits(capabilities);
        return RateChoice.available(displayMaxHz(context), rate -> limit.maxFpsAt(width, height) >= rate);
    }
}