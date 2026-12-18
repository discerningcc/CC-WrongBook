package com.example.demo;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

/**
 * 主页柱图「显示天数」的纯逻辑单测：只认 7 / 14 / 30 三档，脏值回落默认 7。
 * 不触碰 Context。
 */
public class ChartDaysTest {

    @Test
    public void normalize_acceptsThreeSteps() {
        assertEquals(7, SettingsActivity.normalizeChartDays(7));
        assertEquals(14, SettingsActivity.normalizeChartDays(14));
        assertEquals(30, SettingsActivity.normalizeChartDays(30));
    }

    @Test
    public void normalize_fallsBackToDefault() {
        assertEquals(SettingsActivity.DEFAULT_CHART_DAYS, SettingsActivity.normalizeChartDays(0));
        assertEquals(SettingsActivity.DEFAULT_CHART_DAYS, SettingsActivity.normalizeChartDays(-7));
        assertEquals(SettingsActivity.DEFAULT_CHART_DAYS, SettingsActivity.normalizeChartDays(8));
        assertEquals(SettingsActivity.DEFAULT_CHART_DAYS, SettingsActivity.normalizeChartDays(100));
    }

    @Test
    public void defaultIsSevenSoTabletLayoutStaysUnchanged() {
        assertEquals(7, SettingsActivity.DEFAULT_CHART_DAYS);
    }
}
