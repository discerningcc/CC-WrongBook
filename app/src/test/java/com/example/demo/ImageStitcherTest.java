package com.example.demo;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * 拼接排版单测：守住画布尺寸、等比统一、接缝与上限压缩四个口径。
 * 这些数字直接决定真机上拼图的观感，改算法时这里必须先绿。
 */
public class ImageStitcherTest {

    private static final int MAX_W = ImageStitcher.MAX_WIDTH;
    private static final int MAX_H = ImageStitcher.MAX_HEIGHT;
    private static final long MAX_PX = ImageStitcher.MAX_PIXELS;

    private static ImageStitcher.Layout layout(int[] w, int[] h, boolean vertical, int gap) {
        return ImageStitcher.computeLayout(w, h, vertical, gap, MAX_W, MAX_H, MAX_PX);
    }

    @Test
    public void verticalSameWidth_keepsScaleAndStacksInOrder() {
        ImageStitcher.Layout l = layout(new int[]{800, 800}, new int[]{600, 1200}, true, 0);
        assertNotNull(l);
        assertEquals(800, l.width);
        assertEquals(1800, l.height);
        assertEquals(800, l.widths[0]);
        assertEquals(800, l.widths[1]);
        assertEquals(600, l.heights[0]);
        assertEquals(1200, l.heights[1]);
        assertEquals(0, l.ys[0]);
        assertEquals(600, l.ys[1]);
    }

    @Test
    public void verticalDifferentWidths_unifiesToWidestAndKeepsRatio() {
        ImageStitcher.Layout l = layout(new int[]{1600, 800}, new int[]{900, 600}, true, 0);
        assertNotNull(l);
        assertEquals(MAX_W, l.width);
        assertEquals(MAX_W, l.widths[1]);
        assertEquals(607, l.heights[0]);
        assertEquals(810, l.heights[1]);
        assertEquals(1417, l.height);
    }

    @Test
    public void verticalGapBecomesSeamBetweenOnly() {
        ImageStitcher.Layout l = layout(new int[]{800, 800}, new int[]{600, 1200}, true, 8);
        assertNotNull(l);
        assertEquals(1808, l.height);
        assertEquals(0, l.ys[0]);
        assertEquals(608, l.ys[1]);
    }

    @Test
    public void verticalTooTall_shrinksWholeCanvasUnderLimit() {
        ImageStitcher.Layout l = layout(new int[]{1080, 1080, 1080},
                new int[]{3000, 3000, 3000}, true, 0);
        assertNotNull(l);
        assertTrue(l.height <= MAX_H);
        // 3×3000 首轮既超高又超像素（9.7MP > 8MP），两个上限同时收敛到 445×3708
        assertEquals(445, l.width);
        assertEquals(3708, l.height);
    }

    @Test
    public void horizontalSameHeight_keepsScaleAndSitsSideBySide() {
        ImageStitcher.Layout l = layout(new int[]{300, 600}, new int[]{400, 400}, false, 0);
        assertNotNull(l);
        assertEquals(400, l.height);
        assertEquals(900, l.width);
        assertEquals(300, l.widths[0]);
        assertEquals(600, l.widths[1]);
        assertEquals(0, l.xs[0]);
        assertEquals(300, l.xs[1]);
    }

    @Test
    public void horizontalTooWide_shrinksWholeCanvasUnderLimit() {
        ImageStitcher.Layout l = layout(new int[]{1000, 1000}, new int[]{1000, 1000}, false, 0);
        assertNotNull(l);
        assertTrue(l.width <= MAX_W);
        assertEquals(MAX_W, l.width);
        assertEquals(540, l.height);
    }

    @Test
    public void pixelCapShrinksEvenWhenLongSideFits() {
        ImageStitcher.Layout l = ImageStitcher.computeLayout(
                new int[]{1080, 1080}, new int[]{2400, 2400}, true, 0, MAX_W, 8192, 3_000_000L);
        assertNotNull(l);
        assertTrue((long) l.width * l.height <= 3_000_000L);
        assertEquals(821, l.width);
        assertEquals(3648, l.height);
    }

    @Test
    public void invalidInputs_returnNull() {
        assertNull(ImageStitcher.computeLayout(null, null, true, 0, MAX_W, MAX_H, MAX_PX));
        assertNull(ImageStitcher.computeLayout(new int[0], new int[0], true, 0, MAX_W, MAX_H, MAX_PX));
        assertNull(layout(new int[]{0}, new int[]{100}, true, 0));
        assertNull(layout(new int[]{100}, new int[]{-1}, true, 0));
    }
}
