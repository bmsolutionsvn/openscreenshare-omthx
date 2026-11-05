package io.github.bachtam2001.breadomtscreen.settings;

import static org.junit.Assert.assertArrayEquals;

import org.junit.Test;

/** The short-side cap: keep the phone's shape, even sides, never upscale. */
public class SizeCapTest {

    @Test
    public void capsTheShortSideAndKeepsTheShape() {
        assertArrayEquals(new int[]{1600, 720}, SizeCap.cap(2712, 1220, 720));
        assertArrayEquals(new int[]{720, 1600}, SizeCap.cap(1220, 2712, 720));
    }

    @Test
    public void aCapAtOrAboveTheShortSideIsANoOp() {
        assertArrayEquals(new int[]{1080, 2400}, SizeCap.cap(1080, 2400, 1440));
        assertArrayEquals(new int[]{2400, 1080}, SizeCap.cap(2400, 1080, 0));
        assertArrayEquals(new int[]{2400, 1080}, SizeCap.cap(2401, 1081, 0));
    }

    @Test
    public void capsTheLongSideToAnEvenNumber() {
        assertArrayEquals(new int[]{2400, 1080}, SizeCap.cap(3200, 1440, 1080));
    }
}