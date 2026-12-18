package com.example.demo;

import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;

/**
 * 复习记录上限的纯逻辑单测：档位吸附夹紧、以及按上限预演会删多少条。
 * 不触碰 Context 与文件系统。
 */
public class HistoryCapTest {

    @Test
    public void clamp_snapsToHundredStep() {
        assertEquals(700, SettingsActivity.clampHistoryCap(730));
        assertEquals(700, SettingsActivity.clampHistoryCap(700));
        assertEquals(800, SettingsActivity.clampHistoryCap(751));
        assertEquals(500, SettingsActivity.clampHistoryCap(SettingsActivity.DEFAULT_HISTORY_CAP));
    }

    @Test
    public void clamp_keepsInsideHundredToThousand() {
        assertEquals(100, SettingsActivity.clampHistoryCap(50));
        assertEquals(100, SettingsActivity.clampHistoryCap(0));
        assertEquals(100, SettingsActivity.clampHistoryCap(-300));
        assertEquals(1000, SettingsActivity.clampHistoryCap(5000));
        assertEquals(1000, SettingsActivity.clampHistoryCap(SettingsActivity.MAX_HISTORY_CAP));
    }

    @Test
    public void overflowCount_countsOnlyWhatExceedsCap() {
        assertEquals(0, SessionStorage.overflowCount(100, 500));
        assertEquals(0, SessionStorage.overflowCount(500, 500));
        assertEquals(12, SessionStorage.overflowCount(112, 100));
        assertEquals(400, SessionStorage.overflowCount(900, 500));
    }

    @Test
    public void overCap_sumsEveryBank() {
        Map<String, Integer> counts = new LinkedHashMap<>();
        counts.put("bank-a", 112);
        counts.put("bank-b", 104);
        counts.put("bank-c", 3);
        // 上限 100：a 删 12、b 删 4、c 不动
        assertEquals(16, SessionStorage.overCap(counts, 100));
        // 上限 500：一个都不删
        assertEquals(0, SessionStorage.overCap(counts, 500));
        // 上限 110：只有 a 超出 2 条
        assertEquals(2, SessionStorage.overCap(counts, 110));
    }
}
