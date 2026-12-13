package com.example.demo;

import com.google.gson.Gson;

import org.junit.Test;

import java.util.Calendar;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * CheckinStorage 纯函数单测：打卡资格门禁矩阵、连续天数、月统计、日期键格式。
 * 仅使用 JDK 日历与集合，不触碰 Context 与文件系统。
 */
public class CheckinStorageTest {

    private static final long ONE_DAY = 24L * 60 * 60 * 1000;

    // ---------- 资格判定 ----------

    @Test
    public void eligible_gateClosed_naturalDayOff() {
        assertFalse(CheckinStorage.isEligible(false, true, false, 50, 50, 0, false));
    }

    @Test
    public void eligible_gateClosed_checkinOff() {
        assertFalse(CheckinStorage.isEligible(true, false, false, 50, 50, 0, false));
    }

    @Test
    public void eligible_bankEmpty_notEligible() {
        assertFalse(CheckinStorage.isEligible(true, true, true, 50, 50, 0, false));
    }

    @Test
    public void eligible_alreadyChecked_notEligible() {
        assertFalse(CheckinStorage.isEligible(true, true, false, 50, 50, 0, true));
    }

    @Test
    public void eligible_finite_budgetReached_true() {
        assertTrue(CheckinStorage.isEligible(true, true, false, 50, 50, 5, false));
        assertTrue(CheckinStorage.isEligible(true, true, false, 50, 60, 5, false));
    }

    @Test
    public void eligible_finite_budgetNotReached_false() {
        assertFalse(CheckinStorage.isEligible(true, true, false, 50, 49, 5, false));
    }

    @Test
    public void eligible_finite_budgetNotReachedButNoDue_true() {
        assertTrue(CheckinStorage.isEligible(true, true, false, 50, 49, 0, false));
        assertTrue(CheckinStorage.isEligible(true, true, false, 30, 0, 0, false));
    }

    @Test
    public void eligible_unlimited_noDue_true() {
        assertTrue(CheckinStorage.isEligible(true, true, false, 0, 3, 0, false));
        assertTrue(CheckinStorage.isEligible(true, true, false, -1, 0, 0, false));
    }

    @Test
    public void eligible_unlimited_stillDue_false() {
        assertFalse(CheckinStorage.isEligible(true, true, false, 0, 3, 2, false));
    }

    // ---------- 打卡后补记完成量 ----------

    @Test
    public void canUpdateDone_moreThanRecorded_true() {
        assertTrue(CheckinStorage.canUpdateDone(40, 41));
        assertTrue(CheckinStorage.canUpdateDone(0, 1));
        assertTrue(CheckinStorage.canUpdateDone(38, 54));
    }

    @Test
    public void canUpdateDone_sameOrLess_false() {
        assertFalse(CheckinStorage.canUpdateDone(40, 40));
        assertFalse(CheckinStorage.canUpdateDone(54, 40));
        assertFalse(CheckinStorage.canUpdateDone(0, 0));
        assertFalse(CheckinStorage.canUpdateDone(10, -3));
    }

    @Test
    public void record_updatedAtSurvivesGsonRoundTrip() {
        CheckinRecord r = record("2026-12-13", 54, 20, 1765612800000L);
        r.updatedAt = 1765616400000L;
        CheckinRecord back = new Gson().fromJson(new Gson().toJson(r), CheckinRecord.class);
        assertEquals(1765616400000L, back.updatedAt);
        assertEquals(1765612800000L, back.checkedAt);
        assertEquals(54, back.done);
    }

    @Test
    public void record_oldJsonWithoutUpdatedAt_defaultsToZero() {
        String old = "{\"dateKey\":\"2026-12-12\",\"dayStart\":1765555200000,"
                + "\"done\":38,\"budget\":20,\"checkedAt\":1765558800000,\"bankName\":\"数学\"}";
        CheckinRecord back = new Gson().fromJson(old, CheckinRecord.class);
        assertEquals(0L, back.updatedAt);
        assertEquals(38, back.done);
    }

    // ---------- 连续天数 ----------

    private static long noonToday() {
        Calendar c = Calendar.getInstance();
        c.set(Calendar.HOUR_OF_DAY, 12);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    @Test
    public void streak_emptySet_zero() {
        assertEquals(0, CheckinStorage.streakDays(new HashSet<String>(), noonToday()));
    }

    @Test
    public void streak_todayAndYesterdayChain_countedBack() {
        long today = noonToday();
        Set<String> keys = new HashSet<>();
        keys.add(CheckinStorage.dateKeyOf(today));
        keys.add(CheckinStorage.dateKeyOf(today - ONE_DAY));
        keys.add(CheckinStorage.dateKeyOf(today - 2 * ONE_DAY));
        assertEquals(3, CheckinStorage.streakDays(keys, today));
    }

    @Test
    public void streak_todayUnchecked_startsFromYesterday() {
        long today = noonToday();
        Set<String> keys = new HashSet<>();
        keys.add(CheckinStorage.dateKeyOf(today - ONE_DAY));
        keys.add(CheckinStorage.dateKeyOf(today - 2 * ONE_DAY));
        assertEquals(2, CheckinStorage.streakDays(keys, today));
    }

    @Test
    public void streak_todayCheckedButYesterdayBroken_one() {
        long today = noonToday();
        Set<String> keys = new HashSet<>();
        keys.add(CheckinStorage.dateKeyOf(today));
        keys.add(CheckinStorage.dateKeyOf(today - 3 * ONE_DAY));
        assertEquals(1, CheckinStorage.streakDays(keys, today));
    }

    @Test
    public void streak_todayAndYesterdayBothUnchecked_zero() {
        long today = noonToday();
        Set<String> keys = new HashSet<>();
        keys.add(CheckinStorage.dateKeyOf(today - 3 * ONE_DAY));
        assertEquals(0, CheckinStorage.streakDays(keys, today));
    }

    // ---------- 月统计 ----------

    @Test
    public void monthCount_countsOnlyMatchingYearMonth() {
        Set<String> keys = new HashSet<>();
        keys.add("2026-11-05");
        keys.add("2026-11-20");
        keys.add("2026-10-30");
        keys.add("2025-11-09");
        assertEquals(2, CheckinStorage.monthCount(keys, 2026, 11));
        assertEquals(1, CheckinStorage.monthCount(keys, 2026, 10));
        assertEquals(1, CheckinStorage.monthCount(keys, 2025, 11));
        assertEquals(0, CheckinStorage.monthCount(keys, 2026, 12));
    }

    @Test
    public void monthCount_nullSet_zero() {
        assertEquals(0, CheckinStorage.monthCount(null, 2026, 11));
    }

    // ---------- 日期键 ----------

    @Test
    public void dateKey_formatIsIsoLocalDay() {
        String key = CheckinStorage.dateKeyOf(System.currentTimeMillis());
        assertTrue(Pattern.matches("^\\d{4}-\\d{2}-\\d{2}$", key));
    }

    @Test
    public void dateKey_normalizesWithinSameDay() {
        Calendar c = Calendar.getInstance();
        c.set(Calendar.HOUR_OF_DAY, 23);
        c.set(Calendar.MINUTE, 30);
        long lateNight = c.getTimeInMillis();
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 30);
        long earlyMorning = c.getTimeInMillis();
        assertEquals(CheckinStorage.dateKeyOf(lateNight), CheckinStorage.dateKeyOf(earlyMorning));
    }

    // ---------- 备份合并 mergeMaps ----------

    private CheckinRecord record(String dateKey, int done, int budget, long checkedAt) {
        CheckinRecord r = new CheckinRecord();
        r.dateKey = dateKey;
        r.dayStart = checkedAt;
        r.done = done;
        r.budget = budget;
        r.checkedAt = checkedAt;
        r.bankName = "数学";
        return r;
    }

    @Test
    public void merge_nullMaps_zero() {
        assertEquals(0, CheckinStorage.mergeMaps(null, null));
        Map<String, CheckinRecord> local = new HashMap<>();
        assertEquals(0, CheckinStorage.mergeMaps(local, null));
        assertEquals(0, CheckinStorage.mergeMaps(null, new HashMap<String, CheckinRecord>()));
    }

    @Test
    public void merge_emptyIncoming_zero() {
        Map<String, CheckinRecord> local = new HashMap<>();
        assertEquals(0, CheckinStorage.mergeMaps(local, new HashMap<String, CheckinRecord>()));
        assertTrue(local.isEmpty());
    }

    @Test
    public void merge_newKeys_addedWithCount() {
        Map<String, CheckinRecord> local = new HashMap<>();
        Map<String, CheckinRecord> incoming = new HashMap<>();
        incoming.put("2026-11-05", record("2026-11-05", 50, 50, 1762300000000L));
        incoming.put("2026-11-06", record("2026-11-06", 0, 0, 1762386400000L));
        assertEquals(2, CheckinStorage.mergeMaps(local, incoming));
        assertEquals(2, local.size());
        assertEquals(50, local.get("2026-11-05").done);
    }

    @Test
    public void merge_existingKey_localNotOverwritten() {
        Map<String, CheckinRecord> local = new HashMap<>();
        local.put("2026-11-05", record("2026-11-05", 10, 50, 1762300000000L));
        Map<String, CheckinRecord> incoming = new HashMap<>();
        incoming.put("2026-11-05", record("2026-11-05", 99, 200, 1762300000000L));
        incoming.put("2026-11-06", record("2026-11-06", 30, 50, 1762386400000L));
        assertEquals(1, CheckinStorage.mergeMaps(local, incoming));
        assertEquals(10, local.get("2026-11-05").done);
        assertEquals(50, local.get("2026-11-05").budget);
    }

    @Test
    public void merge_recordDateKey_alignedToMapKey() {
        Map<String, CheckinRecord> local = new HashMap<>();
        CheckinRecord mismatched = record(null, 30, 50, 1762386400000L);
        Map<String, CheckinRecord> incoming = new HashMap<>();
        incoming.put("2026-11-06", mismatched);
        assertEquals(1, CheckinStorage.mergeMaps(local, incoming));
        assertEquals("2026-11-06", local.get("2026-11-06").dateKey);
    }

    @Test
    public void merge_nullKeyOrValue_skipped() {
        Map<String, CheckinRecord> local = new HashMap<>();
        Map<String, CheckinRecord> incoming = new HashMap<>();
        incoming.put(null, record("2026-11-05", 50, 50, 1762300000000L));
        incoming.put("2026-11-06", null);
        assertEquals(0, CheckinStorage.mergeMaps(local, incoming));
        assertTrue(local.isEmpty());
    }

    @Test
    public void merge_invalidDateKey_skipped() {
        Map<String, CheckinRecord> local = new HashMap<>();
        Map<String, CheckinRecord> incoming = new HashMap<>();
        incoming.put("2026-13-40", record("2026-13-40", 50, 50, 1762300000000L));
        incoming.put("abc", record("abc", 50, 50, 1762300000000L));
        incoming.put("2026-11-05", record("2026-11-05", 50, 50, 1762300000000L));
        assertEquals(1, CheckinStorage.mergeMaps(local, incoming));
        assertTrue(local.containsKey("2026-11-05"));
    }

    @Test
    public void merge_negativeField_skipped() {
        Map<String, CheckinRecord> local = new HashMap<>();
        Map<String, CheckinRecord> incoming = new HashMap<>();
        incoming.put("2026-11-05", record("2026-11-05", -1, 50, 1762300000000L));
        incoming.put("2026-11-06", record("2026-11-06", 30, -2, 1762386400000L));
        incoming.put("2026-11-07", record("2026-11-07", 30, 50, -1L));
        incoming.put("2026-11-08", record("2026-11-08", 30, 50, 1762472800000L));
        assertEquals(1, CheckinStorage.mergeMaps(local, incoming));
        assertTrue(local.containsKey("2026-11-08"));
    }

    @Test
    public void merge_mixed_validAndInvalid_countsOnlyValidNew() {
        Map<String, CheckinRecord> local = new HashMap<>();
        local.put("2026-11-05", record("2026-11-05", 10, 50, 1762300000000L));
        Map<String, CheckinRecord> incoming = new HashMap<>();
        incoming.put("2026-11-05", record("2026-11-05", 99, 200, 1762300000000L)); // 本地已有
        incoming.put("2026-11-06", record("2026-11-06", 30, 50, 1762386400000L)); // 合法新键
        incoming.put("bad-key", record("bad-key", 30, 50, 1762386400000L));             // 非法日期
        incoming.put("2026-11-07", record("2026-11-07", -5, 50, 1762472800000L));       // 负数题数
        assertEquals(1, CheckinStorage.mergeMaps(local, incoming));
        assertEquals(2, local.size());
    }

    // ---------- 包内日期键 / 本机独有日期 ----------

    @Test
    public void dateKeysOf_emptyOrNull_zero() {
        assertTrue(CheckinStorage.dateKeysOf(null).isEmpty());
        assertTrue(CheckinStorage.dateKeysOf("").isEmpty());
        assertTrue(CheckinStorage.dateKeysOf("   ").isEmpty());
        assertTrue(CheckinStorage.dateKeysOf("{}").isEmpty());
        assertTrue(CheckinStorage.dateKeysOf("{bad json").isEmpty());
    }

    @Test
    public void dateKeysOf_sortedAndSkipsInvalidKeys() {
        String json = "{\"2026-11-20\":{\"done\":20},\"2026-11-08\":{\"done\":13},"
                + "\"bad\":{\"done\":1},\"2026-13-40\":{\"done\":1}}";
        java.util.List<String> keys = CheckinStorage.dateKeysOf(json);
        assertEquals(2, keys.size());
        assertEquals("2026-11-08", keys.get(0));
        assertEquals("2026-11-20", keys.get(1));
        assertEquals(2, CheckinStorage.countDays(json));
    }

    @Test
    public void localOnlyKeys_returnsOnlyMissingDatesSorted() {
        Set<String> local = new HashSet<>();
        local.add("2026-11-29");
        local.add("2026-11-08");
        local.add("2026-11-25");
        java.util.List<String> pack = java.util.Arrays.asList("2026-11-08", "2026-11-20");
        java.util.List<String> lost = CheckinStorage.localOnlyKeys(local, pack);
        assertEquals(2, lost.size());
        assertEquals("2026-11-25", lost.get(0));
        assertEquals("2026-11-29", lost.get(1));
    }

    @Test
    public void localOnlyKeys_allCoveredOrEmpty_empty() {
        Set<String> local = new HashSet<>();
        local.add("2026-11-08");
        assertTrue(CheckinStorage.localOnlyKeys(local,
                java.util.Arrays.asList("2026-11-08", "2026-11-20")).isEmpty());
        assertTrue(CheckinStorage.localOnlyKeys(new HashSet<String>(), null).isEmpty());
        assertTrue(CheckinStorage.localOnlyKeys(null, java.util.Arrays.asList("2026-11-08")).isEmpty());
    }

    // ---------- 清空确认里的日期文案 ----------

    @Test
    public void dayListText_listsAllWhenWithinLimit() {
        assertEquals("2026-11-25、2026-11-08",
                CheckinStorage.dayListText(java.util.Arrays.asList("2026-11-25", "2026-11-08"), 3));
        assertEquals("", CheckinStorage.dayListText(null, 3));
        assertEquals("", CheckinStorage.dayListText(new java.util.ArrayList<String>(), 3));
    }

    @Test
    public void dayListText_marksTotalWhenTruncated() {
        assertEquals("2026-11-25、2026-11-08 等 4 天",
                CheckinStorage.dayListText(java.util.Arrays.asList(
                        "2026-11-25", "2026-11-08", "2026-10-30", "2026-10-01"), 2));
        // max=0 不列日期，只报总数
        assertEquals("1 天", CheckinStorage.dayListText(
                java.util.Arrays.asList("2026-11-25"), 0));
    }

    @Test
    public void daySpanText_usesEarliestAndLatest() {
        // 顺序打乱也能取到最早/最晚
        assertEquals("2026-10-01 至 2026-11-25",
                CheckinStorage.daySpanText(java.util.Arrays.asList(
                        "2026-11-25", "2026-10-01", "2026-10-30")));
        // 只有一天时只给这一天
        assertEquals("2026-11-25",
                CheckinStorage.daySpanText(java.util.Arrays.asList("2026-11-25")));
        // 空/null 返回空串
        assertEquals("", CheckinStorage.daySpanText(null));
        assertEquals("", CheckinStorage.daySpanText(new java.util.ArrayList<String>()));
    }
}
