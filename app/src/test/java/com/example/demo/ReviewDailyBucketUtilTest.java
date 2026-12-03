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
        return new ReviewDailyBucketUtil.Entry(noonOf(day), id, result);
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
                yesterdayLate, "q1", ReviewSession.RESULT_KNOW);
        ReviewDailyBucketUtil.Entry b = new ReviewDailyBucketUtil.Entry(
                todayEarly, "q2", ReviewSession.RESULT_KNOW);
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
        assertArrayEquals(new int[]{3, 1, 1, 1}, d);
        // 明细总数与该格柱高必须一致
        assertEquals(3, ReviewDailyBucketUtil.buckets(list, TODAY)[6]);
    }

    @Test
    public void detailOfEmptyDayIsAllZero() {
        assertArrayEquals(new int[4], ReviewDailyBucketUtil.detail(new ArrayList<>(), TODAY - 3));
        assertArrayEquals(new int[4], ReviewDailyBucketUtil.detail(null, TODAY));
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
}
