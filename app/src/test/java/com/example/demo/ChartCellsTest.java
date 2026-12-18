package com.example.demo;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

/**
 * 主页柱图「一屏几格」的纯逻辑单测：只认 7 / 10 / 14 三档，脏值回落默认 10，
 * 旧「显示天数」7 / 14 / 30 迁移到对应柱宽。不触碰 Context。
 */
public class ChartCellsTest {

    @Test
    public void normalize_acceptsThreeSteps() {
        assertEquals(7, SettingsActivity.normalizeChartCells(7));
        assertEquals(10, SettingsActivity.normalizeChartCells(10));
        assertEquals(14, SettingsActivity.normalizeChartCells(14));
    }

    @Test
    public void normalize_fallsBackToDefault() {
        assertEquals(SettingsActivity.DEFAULT_CHART_CELLS, SettingsActivity.normalizeChartCells(0));
        assertEquals(SettingsActivity.DEFAULT_CHART_CELLS, SettingsActivity.normalizeChartCells(-7));
        assertEquals(SettingsActivity.DEFAULT_CHART_CELLS, SettingsActivity.normalizeChartCells(8));
        assertEquals(SettingsActivity.DEFAULT_CHART_CELLS, SettingsActivity.normalizeChartCells(100));
    }

    @Test
    public void defaultIsTenCells() {
        assertEquals(10, SettingsActivity.DEFAULT_CHART_CELLS);
        assertEquals(10, SettingsActivity.normalizeChartCells(SettingsActivity.DEFAULT_CHART_CELLS));
    }

    @Test
    public void legacyDaysMigrateToClosestCells() {
        // 旧 7 天 → 宽松 7 格；旧 14 / 30 天 → 紧凑 14 格；没设过 → 默认 10 格
        assertEquals(7, SettingsActivity.migrateLegacyChartDays(7));
        assertEquals(14, SettingsActivity.migrateLegacyChartDays(14));
        assertEquals(14, SettingsActivity.migrateLegacyChartDays(30));
        assertEquals(SettingsActivity.DEFAULT_CHART_CELLS, SettingsActivity.migrateLegacyChartDays(0));
    }
}
