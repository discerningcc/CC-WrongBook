package com.example.demo;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.BeforeClass;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.TimeZone;

/** 主页柱图「过去 7 天」分桶：去重、窗口、三档口径 */
public class ReviewDailyBucketUtilTest {

    private static final long MINUTE = 60_000L;
    private static final long HOUR = 60 * MINUTE;

    /** 固定时区，避免跑单测的机器时区不同导致「本地零点切天」换算出偏差 */
    @BeforeClass
    public static void fixTimeZone() {
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"));
        // 时区定下来之后再算「今天」，否则静态初始化会拿到别的时区的日序号
        TODAY = ReviewDailyBucketUtil.dayOf(System.currentTimeMillis());
    }

    /** 某个日序号当天的 12:00，避开零点边界 */
    private static long noonOf(long day) {
        return ReviewDailyBucketUtil.noonOf(day);
    }

    private static ReviewDailyBucketUtil.Entry entry(long day, String id, String result) {
        return entry(day, id, result, false);
    }

    private static ReviewDailyBucketUtil.Entry entry(long day, String id, String result, boolean redo) {
        return new ReviewDailyBucketUtil.Entry(noonOf(day), id, result, redo);
    }

    /** 同一天里按分钟错开，保证 entries 的时间顺序可控 */
    private static ReviewDailyBucketUtil.Entry at(long day, int minute, String id,
                                                  String result, boolean redo) {
        return new ReviewDailyBucketUtil.Entry(noonOf(day) + minute * MINUTE, id, result, redo);
    }

    private static long TODAY;

    @Test
    public void countsOncePerQuestionPerDay() {
        List<ReviewDailyBucketUtil.Entry> list = new ArrayList<>();
        list.add(entry(TODAY, "q1", ReviewSession.RESULT_KNOW));
        list.add(entry(TODAY, "q1", ReviewSession.RESULT_FORGET));   // 同题同天重复作答
        list.add(entry(TODAY, "q2", ReviewSession.RESULT_VAGUE));
        int[] b = ReviewDailyBucketUtil.buckets(list, TODAY);
        assertEquals(2, b[6]);   // 最右是今天：q1 + q2
        assertEquals(0, b[5]);
    }

    @Test
    public void skipAndExcludeDoNotCount() {
        List<ReviewDailyBucketUtil.Entry> list = new ArrayList<>();
        list.add(entry(TODAY, "q1", ReviewSession.RESULT_SKIP));
        list.add(entry(TODAY, "q2", ReviewSession.RESULT_EXCLUDED));
        list.add(entry(TODAY, "q3", ""));
        int[] b = ReviewDailyBucketUtil.buckets(list, TODAY);
        assertArrayEquals(new int[7], b);
    }

    @Test
    public void leftmostIsSixDaysAgoAndOlderIsIgnored() {
        List<ReviewDailyBucketUtil.Entry> list = new ArrayList<>();
        list.add(entry(TODAY - 6, "q1", ReviewSession.RESULT_KNOW));
        list.add(entry(TODAY - 7, "q2", ReviewSession.RESULT_KNOW));   // 刚好出窗
        list.add(entry(TODAY + 1, "q3", ReviewSession.RESULT_KNOW));   // 未来时间不进来
        int[] b = ReviewDailyBucketUtil.buckets(list, TODAY);
        assertEquals(1, b[0]);
        assertEquals(0, b[6]);
    }

    @Test
    public void daysLandInTheirOwnSlot() {
        List<ReviewDailyBucketUtil.Entry> list = new ArrayList<>();
        for (int back = 0; back < 7; back++) {
            list.add(entry(TODAY - back, "q" + back, ReviewSession.RESULT_KNOW));
        }
        int[] b = ReviewDailyBucketUtil.buckets(list, TODAY);
        assertArrayEquals(new int[]{1, 1, 1, 1, 1, 1, 1}, b);
    }

    /** 昨晚 23:59 与今晨 00:01 必须落在相邻两格，别被取整算到同一天 */
    @Test
    public void midnightSplitsDays() {
        long yesterdayLate = ReviewDailyBucketUtil.noonOf(TODAY - 1) + 11 * HOUR + 59 * MINUTE;
        long todayEarly = yesterdayLate + 2 * MINUTE;
        assertEquals(1, ReviewDailyBucketUtil.dayOf(todayEarly)
                - ReviewDailyBucketUtil.dayOf(yesterdayLate));

        ReviewDailyBucketUtil.Entry a = new ReviewDailyBucketUtil.Entry(
                yesterdayLate, "q1", ReviewSession.RESULT_KNOW, false);
        ReviewDailyBucketUtil.Entry b = new ReviewDailyBucketUtil.Entry(
                todayEarly, "q2", ReviewSession.RESULT_KNOW, false);
        int[] out = ReviewDailyBucketUtil.buckets(java.util.Arrays.asList(a, b), TODAY);
        assertEquals(1, out[5]);   // 昨天 23:59
        assertEquals(1, out[6]);   // 今天 00:01
    }

    @Test
    public void detailSplitsThreeLevelsAndTakesFirstAnswer() {
        List<ReviewDailyBucketUtil.Entry> list = new ArrayList<>();
        list.add(entry(TODAY, "q1", ReviewSession.RESULT_KNOW));
        list.add(entry(TODAY, "q1", ReviewSession.RESULT_FORGET));   // 首答记得，后答不会，仍算记得
        list.add(entry(TODAY, "q2", ReviewSession.RESULT_VAGUE));
        list.add(entry(TODAY, "q3", ReviewSession.RESULT_FORGET));
        list.add(entry(TODAY, "q4", ReviewSession.RESULT_SKIP));     // 不计
        list.add(entry(TODAY - 1, "q9", ReviewSession.RESULT_KNOW)); // 别的天
        int[] d = ReviewDailyBucketUtil.detail(list, TODAY);
        // 首遍 3 题（记得 1 / 模糊 1 / 不会 1），无回炉
        assertArrayEquals(new int[]{3, 1, 1, 1, 0, 0}, d);
        // 明细总数与该格柱高必须一致
        assertEquals(3, ReviewDailyBucketUtil.buckets(list, TODAY)[6]);
    }

    @Test
    public void detailCountsRedoAndItsLastAnswer() {
        List<ReviewDailyBucketUtil.Entry> list = new ArrayList<>();
        list.add(at(TODAY, 0, "q1", ReviewSession.RESULT_KNOW, false));
        list.add(at(TODAY, 1, "q2", ReviewSession.RESULT_VAGUE, false));
        list.add(at(TODAY, 2, "q3", ReviewSession.RESULT_FORGET, false));   // 首遍不会
        list.add(at(TODAY, 3, "q4", ReviewSession.RESULT_FORGET, false));   // 首遍不会
        list.add(at(TODAY, 20, "q3", ReviewSession.RESULT_FORGET, true));   // 回炉仍不会
        list.add(at(TODAY, 21, "q3", ReviewSession.RESULT_KNOW, true));     // 再回炉答对
        list.add(at(TODAY, 30, "q4", ReviewSession.RESULT_VAGUE, true));    // 回炉答模糊
        int[] d = ReviewDailyBucketUtil.detail(list, TODAY);
        // 首遍 4 题（1 / 1 / 2）；回炉 2 题，其中 1 题最后一答记得
        assertArrayEquals(new int[]{4, 1, 1, 2, 2, 1}, d);
        // 回炉不改变柱高
        assertEquals(4, ReviewDailyBucketUtil.buckets(list, TODAY)[6]);
    }

    /** 回炉时跳过不该算「回炉过」：这题当轮还没真作答 */
    @Test
    public void skippedRedoDoesNotCountAsRedo() {
        List<ReviewDailyBucketUtil.Entry> list = new ArrayList<>();
        list.add(at(TODAY, 0, "q1", ReviewSession.RESULT_FORGET, false));
        list.add(at(TODAY, 5, "q1", ReviewSession.RESULT_SKIP, true));
        int[] d = ReviewDailyBucketUtil.detail(list, TODAY);
        assertArrayEquals(new int[]{1, 0, 0, 1, 0, 0}, d);
    }

    /** 跨零点续做：昨天首遍不会、今天才作答的那条带 redo，但在今天这一格里是首遍，不算今天回炉 */
    @Test
    public void redoFirstOfDayCountsAsFirstPass() {
        List<ReviewDailyBucketUtil.Entry> list = new ArrayList<>();
        list.add(at(TODAY, 0, "q1", ReviewSession.RESULT_FORGET, true));
        int[] d = ReviewDailyBucketUtil.detail(list, TODAY);
        assertArrayEquals(new int[]{1, 0, 0, 1, 0, 0}, d);
    }

    /** 首遍三档之和必须等于复习题数，否则提示条会出现「20 题但三档加起来 25」 */
    @Test
    public void firstPassAlwaysSumsToTotal() {
        List<ReviewDailyBucketUtil.Entry> list = new ArrayList<>();
        list.add(at(TODAY, 0, "q1", ReviewSession.RESULT_KNOW, false));
        list.add(at(TODAY, 1, "q1", ReviewSession.RESULT_KNOW, true));
        list.add(at(TODAY, 2, "q2", ReviewSession.RESULT_FORGET, false));
        list.add(at(TODAY, 3, "q2", ReviewSession.RESULT_KNOW, true));
        int[] d = ReviewDailyBucketUtil.detail(list, TODAY);
        assertEquals(d[0], d[1] + d[2] + d[3]);
        assertEquals(2, d[0]);
        assertEquals(2, d[4]);
        assertEquals(2, d[5]);
    }

    @Test
    public void detailOfEmptyDayIsAllZero() {
        assertArrayEquals(new int[6], ReviewDailyBucketUtil.detail(new ArrayList<>(), TODAY - 3));
        assertArrayEquals(new int[6], ReviewDailyBucketUtil.detail(null, TODAY));
    }

    @Test
    public void countsAsReviewOnlyThreeResults() {
        assertTrue(ReviewDailyBucketUtil.countsAsReview(ReviewSession.RESULT_KNOW));
        assertTrue(ReviewDailyBucketUtil.countsAsReview(ReviewSession.RESULT_VAGUE));
        assertTrue(ReviewDailyBucketUtil.countsAsReview(ReviewSession.RESULT_FORGET));
        assertFalse(ReviewDailyBucketUtil.countsAsReview(ReviewSession.RESULT_SKIP));
        assertFalse(ReviewDailyBucketUtil.countsAsReview(ReviewSession.RESULT_EXCLUDED));
        assertFalse(ReviewDailyBucketUtil.countsAsReview(null));
    }

    @Test
    public void nullEntriesGiveEmptyBuckets() {
        assertArrayEquals(new int[7], ReviewDailyBucketUtil.buckets(null, TODAY));
    }

    /** 窗口拉长到 14 / 30 天：更早的记录要出现在对应格，最右仍是今天 */
    @Test
    public void longerWindowKeepsOlderDays() {
        List<ReviewDailyBucketUtil.Entry> list = new ArrayList<>();
        list.add(entry(TODAY, "q0", ReviewSession.RESULT_KNOW));
        list.add(entry(TODAY - 6, "q6", ReviewSession.RESULT_KNOW));
        list.add(entry(TODAY - 7, "q7", ReviewSession.RESULT_KNOW));
        list.add(entry(TODAY - 13, "q13", ReviewSession.RESULT_KNOW));
        list.add(entry(TODAY - 14, "q14", ReviewSession.RESULT_KNOW));

        int[] wide = ReviewDailyBucketUtil.buckets(list, TODAY, 14);
        assertEquals(14, wide.length);
        assertEquals(1, wide[13]);   // 今天
        assertEquals(1, wide[7]);    // 7 天前
        assertEquals(1, wide[0]);    // 13 天前，正好在最左
        int sum = 0;
        for (int c : wide) sum += c;
        assertEquals(4, sum);        // 14 天前那条已在窗口外

        int[] full = ReviewDailyBucketUtil.buckets(list, TODAY, 30);
        assertEquals(30, full.length);
        assertEquals(1, full[16]);   // 13 天前
        assertEquals(1, full[29]);   // 今天
        assertEquals(1, full[23]);   // 6 天前
    }

    /** 窗口天数传 0 / 负数也不炸，至少留一格给今天 */
    @Test
    public void windowDaysIsClampedToOne() {
        List<ReviewDailyBucketUtil.Entry> list = new ArrayList<>();
        list.add(entry(TODAY, "q1", ReviewSession.RESULT_KNOW));
        assertArrayEquals(new int[]{1}, ReviewDailyBucketUtil.buckets(list, TODAY, 0));
        assertArrayEquals(new int[]{1}, ReviewDailyBucketUtil.buckets(list, TODAY, -5));
    }
}
