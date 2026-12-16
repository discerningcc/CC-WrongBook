package com.example.demo;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 超时提醒只在「同一道题由未超跨到超」时触发一次：
 * 首次观察不响、持续超时只响一次、回落再升会再响、换题不补响。
 */
public class OvertimeAlertTest {

    @Test
    public void firstObservationNeverFires() {
        OvertimeAlert alert = new OvertimeAlert();
        assertFalse(alert.shouldFire("q1", false));
        OvertimeAlert alreadyOver = new OvertimeAlert();
        assertFalse(alreadyOver.shouldFire("q1", true));
    }

    @Test
    public void crossingFiresExactlyOnce() {
        OvertimeAlert alert = new OvertimeAlert();
        assertFalse(alert.shouldFire("q1", false));
        assertFalse(alert.shouldFire("q1", false));
        assertTrue(alert.shouldFire("q1", true));
        assertFalse(alert.shouldFire("q1", true));
        assertFalse(alert.shouldFire("q1", true));
    }

    @Test
    public void dropThenRiseFiresAgain() {
        OvertimeAlert alert = new OvertimeAlert();
        alert.shouldFire("q1", false);
        assertTrue(alert.shouldFire("q1", true));
        // 长按重置本题计时：用时回落，下一次再超会再提醒
        assertFalse(alert.shouldFire("q1", false));
        assertTrue(alert.shouldFire("q1", true));
    }

    @Test
    public void questionSwitchResetsBaselineWithoutFiring() {
        OvertimeAlert alert = new OvertimeAlert();
        alert.shouldFire("q1", false);
        assertTrue(alert.shouldFire("q1", true));
        // 换到一道累计已超时的题（重学回来那种）：不补响
        assertFalse(alert.shouldFire("q2", true));
        assertFalse(alert.shouldFire("q2", true));
        // 新题自己从 0 涨到超时：正常响
        assertFalse(alert.shouldFire("q2", false));
        assertTrue(alert.shouldFire("q2", true));
    }

    @Test
    public void backToPreviousQuestionKeepsItsOwnBaseline() {
        OvertimeAlert alert = new OvertimeAlert();
        alert.shouldFire("q1", false);
        assertTrue(alert.shouldFire("q1", true));
        assertFalse(alert.shouldFire("q2", false));
        // 上一题退回：这题已经提醒过，不重复
        assertFalse(alert.shouldFire("q1", true));
    }

    @Test
    public void nullQuestionIdIsSafe() {
        OvertimeAlert alert = new OvertimeAlert();
        assertFalse(alert.shouldFire(null, true));
        assertFalse(alert.shouldFire(null, false));
    }

    @Test
    public void resetClearsBaseline() {
        OvertimeAlert alert = new OvertimeAlert();
        alert.shouldFire("q1", false);
        alert.reset();
        // 重置后第一次观察仍不响
        assertFalse(alert.shouldFire("q1", true));
    }
}
