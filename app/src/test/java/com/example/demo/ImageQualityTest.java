package com.example.demo;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 导入画质三档的纯函数单测：归一化、长边上限、编码质量、色深与裸拷贝开关。
 */
public class ImageQualityTest {

    @Test
    public void normalize_illegalFallsBackToDefault() {
        assertEquals(ImageQuality.HIGH, ImageQuality.normalize(7));
        assertEquals(ImageQuality.HIGH, ImageQuality.normalize(-3));
        assertEquals(ImageQuality.STANDARD, ImageQuality.normalize(ImageQuality.STANDARD));
        assertEquals(ImageQuality.HIGH, ImageQuality.normalize(ImageQuality.HIGH));
        assertEquals(ImageQuality.ORIGINAL, ImageQuality.normalize(ImageQuality.ORIGINAL));
    }

    @Test
    public void maxLongEdge_threeTiers() {
        assertEquals(1600, ImageQuality.maxLongEdge(ImageQuality.STANDARD));
        assertEquals(2560, ImageQuality.maxLongEdge(ImageQuality.HIGH));
        assertEquals(4096, ImageQuality.maxLongEdge(ImageQuality.ORIGINAL));
        assertEquals(2560, ImageQuality.maxLongEdge(99));
    }

    @Test
    public void jpegQuality_threeTiers() {
        assertEquals(88, ImageQuality.jpegQuality(ImageQuality.STANDARD));
        assertEquals(92, ImageQuality.jpegQuality(ImageQuality.HIGH));
        assertEquals(95, ImageQuality.jpegQuality(ImageQuality.ORIGINAL));
        assertEquals(92, ImageQuality.jpegQuality(99));
    }

    @Test
    public void deepColor_onlyStandardUses16bit() {
        assertFalse(ImageQuality.deepColor(ImageQuality.STANDARD));
        assertTrue(ImageQuality.deepColor(ImageQuality.HIGH));
        assertTrue(ImageQuality.deepColor(ImageQuality.ORIGINAL));
    }

    @Test
    public void preferRawCopy_onlyOriginal() {
        assertFalse(ImageQuality.preferRawCopy(ImageQuality.STANDARD));
        assertFalse(ImageQuality.preferRawCopy(ImageQuality.HIGH));
        assertTrue(ImageQuality.preferRawCopy(ImageQuality.ORIGINAL));
    }

    @Test
    public void labels_areDistinctAndHintsNotEmpty() {
        assertTrue(ImageQuality.label(ImageQuality.STANDARD).length() > 0);
        assertTrue(ImageQuality.label(ImageQuality.HIGH).length() > 0);
        assertTrue(ImageQuality.label(ImageQuality.ORIGINAL).length() > 0);
        assertFalse(ImageQuality.label(ImageQuality.HIGH)
                .equals(ImageQuality.label(ImageQuality.ORIGINAL)));
        assertTrue(ImageQuality.hint(ImageQuality.STANDARD).contains("1600"));
        assertTrue(ImageQuality.hint(ImageQuality.HIGH).contains("2560"));
    }
}
