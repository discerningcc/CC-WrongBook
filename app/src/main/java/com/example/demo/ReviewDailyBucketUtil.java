package com.example.demo;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;

/**
 * 主页柱图「过去 7 天」分桶：按本地自然日统计每天复习过的题目。
 * 只认记得 / 模糊 / 不会三档；跳过、斩题、未作答不计；同一题同一天只算一次。
 * 下标 6 = 今天，下标 0 = 6 天前，时间从左到右递增。
 * 纯计算，方便 JVM 单测；绘制在 DueChartView 里。
 */
public final class ReviewDailyBucketUtil {

    public static final int BUCKET_COUNT = DueBucketUtil.BUCKET_COUNT;
    private static final long DAY_MS = 1000L * 60 * 60 * 24;

    /** 一条作答记录：只留分桶需要的字段，不把整个会话对象带进计算 */
    public static final class Entry {
        public final long time;
        public final long day;
        public final String questionId;
        public final String result;
        /** 是否为回炉副本的作答（首遍之后的第二遍及以上） */
        public final boolean redo;

        public Entry(long time, String questionId, String result, boolean redo) {
            this.time = time;
            this.day = dayOf(time);
            this.questionId = questionId;
            this.result = result;
            this.redo = redo;
        }
    }

    private ReviewDailyBucketUtil() {
    }

    /** 本地自然日序号：按本地墙钟切天，与 QuestionStorage.dayNumberLocal 的跨日边界一致 */
    public static long dayOf(long timestamp) {
        return (timestamp + TimeZone.getDefault().getOffset(timestamp)) / DAY_MS;
    }

    /** 日序号还原成该日本地中午，UI 取日期 / 星期时用（与 dayOf 互为逆运算） */
    public static long noonOf(long day) {
        long wall = day * DAY_MS + DAY_MS / 2;
        return wall - TimeZone.getDefault().getOffset(wall);
    }

    /** 该结果是否算一次复习：跳过与斩题不算 */
    public static boolean countsAsReview(String result) {
        return ReviewSession.RESULT_KNOW.equals(result)
                || ReviewSession.RESULT_VAGUE.equals(result)
                || ReviewSession.RESULT_FORGET.equals(result);
    }

    /**
     * 过去 7 天（含今天）每天复习过的不同题数。
     * 窗口外的记录、未作答、跳过、斩题都不进柱。
     */
    public static int[] buckets(List<Entry> entries, long todayDay) {
        return buckets(entries, todayDay, BUCKET_COUNT);
    }

    /**
     * 过去 days 天（含今天）每天复习过的不同题数；下标 days-1 = 今天，下标 0 = days-1 天前。
     * 窗口外的记录、未作答、跳过、斩题都不进柱。
     */
    public static int[] buckets(List<Entry> entries, long todayDay, int days) {
        int size = days < 1 ? 1 : days;
        int[] out = new int[size];
        if (entries == null) return out;
        Set<String> seen = new HashSet<>();
        for (Entry e : entries) {
            if (e == null || e.questionId == null || !countsAsReview(e.result)) continue;
            long back = todayDay - e.day;
            if (back < 0 || back >= size) continue;
            if (!seen.add(e.day + "|" + e.questionId)) continue;
            out[size - 1 - (int) back]++;
        }
        return out;
    }

    /**
     * 某一天的明细：
     * [0] 复习题数（去重，与 buckets 该格一致）
     * [1] [2] [3] 首遍的记得 / 模糊 / 不会（每题当天第一次有效作答的结果，三档之和恒等于 [0]）
     * [4] 回炉题数（当天已作答过、又被回炉的题；跨零点后当天首次作答的那条仍算首遍）
     * [5] 回炉题里最后一答为「记得」的题数
     * entries 需按作答时间升序传入。
     */
    public static int[] detail(List<Entry> entries, long day) {
        int[] out = new int[6];
        if (entries == null) return out;
        Set<String> seen = new HashSet<>();
        Map<String, String> lastRedo = new HashMap<>();
        for (Entry e : entries) {
            if (e == null || e.questionId == null || e.day != day) continue;
            if (!countsAsReview(e.result)) continue;   // 跳过 / 斩题：首遍与回炉都不算
            if (seen.add(e.questionId)) {
                out[0]++;
                if (ReviewSession.RESULT_KNOW.equals(e.result)) out[1]++;
                else if (ReviewSession.RESULT_VAGUE.equals(e.result)) out[2]++;
                else out[3]++;
            } else if (e.redo) {
                // 当天第二次及以后才算回炉：跨零点后首次作答的那条虽然带 redo，但在这一天是首遍
                lastRedo.put(e.questionId, e.result);
            }
        }
        out[4] = lastRedo.size();
        for (String r : lastRedo.values()) {
            if (ReviewSession.RESULT_KNOW.equals(r)) out[5]++;
        }
        return out;
    }
}
