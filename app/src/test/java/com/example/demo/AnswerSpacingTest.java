package com.example.demo;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 答案区间距口径单测：空白与 null 按没有文字处理，图容器外边距随之在 16dp / 0 之间切换。
 */
public class AnswerSpacingTest {

    @Test
    public void hasAnswerText_nullAndBlankAreEmpty() {
        assertFalse(AnswerSpacing.hasAnswerText(null));
        assertFalse(AnswerSpacing.hasAnswerText(""));
        assertFalse(AnswerSpacing.hasAnswerText("   "));
        assertFalse(AnswerSpacing.hasAnswerText("\n\t"));
    }

    @Test
    public void hasAnswerText_realTextCounts() {
        assertTrue(AnswerSpacing.hasAnswerText("x=1"));
        assertTrue(AnswerSpacing.hasAnswerText("  两边有空格  "));
    }

    @Test
    public void imageTopMargin_followsText() {
        assertEquals(16, AnswerSpacing.imageTopMarginDp(true));
        assertEquals(0, AnswerSpacing.imageTopMarginDp(false));
    }
}
