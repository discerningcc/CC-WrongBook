package com.example.demo;

/**
 * 「今天完成的题排到了哪一天」：只做柱图归因，不参与到期判定，口径与 dueBuckets 对齐。
 *
 * <p>输入的是一批题各自的剩余天数（有效间隔 − 距上次作答天数）。今天刚答过的题距上次为 0，
 * 所以剩余天数就是新档位的间隔本身；E 级（答「不会」）间隔 0，落回今天回炉。
 *
 * <p>输出下标与柱图未来窗口一致：0 = 今天（回炉），1..window-1 = 未来第 N 天，窗口外丢弃。
 * 抽成纯计算方便 JVM 单测；叠加段画在 DueChartView，文案在 MainActivity。
 */
public final class TodayDestUtil {

    private TodayDestUtil() {
    }

    /** 单题落格：0 = 今天，1..window-1 = 未来第 N 天，-1 = 窗口外 */
    public static int bucketOf(long left, int window) {
        int size = window < 2 ? 2 : window;
        if (left <= 0) return 0;
        if (left >= size) return -1;
        return (int) left;
    }

    /** 整批：left 为每道题剩余天数，顺序无关；返回长度 window 的分桶 */
    public static int[] buckets(long[] left, int window) {
        int size = window < 2 ? 2 : window;
        int[] out = new int[size];
        if (left == null) return out;
        for (long v : left) {
            int bucket = bucketOf(v, size);
            if (bucket >= 0) out[bucket]++;
        }
        return out;
    }
}
