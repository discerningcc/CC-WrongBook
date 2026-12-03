package com.example.demo;

/**
 * 熟练度档位（字段名 {@code streak}）驱动的间隔阶梯。
 *
 * <p>每道题有一个 0~7 的档位：记得 +1、模糊保号、不会归零；模糊不打断档位，
 * 所以它不是严格的「连续答对次数」，只是沿用旧字段名以免动 JSON。
 * 间隔和显示等级都由档位推出来，{@code Question.status} 只是它的前六档投影，
 * 不再参与到期计算。
 *
 * <p>前六档与旧版固定阶梯逐档一致（0/1/3/7/15/30），保证改版当天全库节奏不变；
 * 从 S（streak 5）之后继续拉长到 60、120，并在 120 天封顶。
 * 旧版 S 题永远每 30 天来一次，长年累积等于过量复习，这里是主要差异所在。
 *
 * <p>S 及以后按题号做确定性抖动（0~15%），避免同一批升到 S 的题挤在同一天到期。
 * 抖动只依赖 id，所以同一道题每次都算得一样，单测可复现。
 *
 * <p>只做纯计算，方便 JVM 单测；不碰存储与界面。
 */
public final class StreakUtil {

    /** 下标 = streak；最后一项是封顶值，streak 超过 7 一直用它 */
    private static final int[] LADDER = {0, 1, 3, 7, 15, 30, 60, 120, 120};
    /** 从这一档起显示 S，之后只拉间隔、不再换等级 */
    private static final int S_FROM = 5;
    /** 下标 = min(streak, S_FROM) */
    private static final char[] LEVELS = {'E', 'D', 'C', 'B', 'A', 'S'};
    /** 抖动幅度：从 7 天档起生效，间隔越长摊得越开 */
    private static final float FUZZ = 0.15f;
    /** 从这一档起启用抖动；3 天档的 15% 不足半天，据此取整后恒为 0，只会有噪声 */
    private static final int FUZZ_FROM = 7;

    private StreakUtil() {
    }

    /** 该 streak 的理论间隔（天），不含抖动；streak 0 = E 级当天/次日，返回 0 */
    public static int baseInterval(int streak) {
        int i = Math.max(0, Math.min(streak, LADDER.length - 1));
        return LADDER[i];
    }

    /**
     * 实际间隔（天）：3 天及以下原样返回，7 天及以上按题号确定性加 0~15%。
     * 极短间隔不做抖动——3 天的 15% 不足半天，取整后恒为 0，只会让前几档不可预期。
     */
    public static int intervalOf(int streak, String questionId) {
        return fuzz(baseInterval(streak), questionId);
    }

    /**
     * 抖动：7 天及以上的间隔按题号确定性加 0~15%；更短的间隔原样返回。
     * 两种复习节奏共用（等级优先模式也走这里，只是 base 由等级查表得到）。
     * 实际效果：7 → 7..8、15 → 15..17、30 → 30..34、60 → 60..69、120 → 120..138。
     */
    static int fuzz(int base, String questionId) {
        if (base < FUZZ_FROM) return base;
        int extra = (int) (base * FUZZ);
        if (extra <= 0) return base;
        return base + Math.floorMod(hash(questionId), extra + 1);
    }

    /** streak 对应的显示等级：0 E、1 D、2 C、3 B、4 A、5 及以上 S */
    public static String statusOf(int streak) {
        int i = Math.max(0, Math.min(streak, S_FROM));
        return String.valueOf(LEVELS[i]);
    }

    /** 旧数据没有 streak 时按等级反推；空值或未知等级按 E（0） */
    public static int streakOfStatus(String status) {
        if (status == null) return 0;
        switch (status) {
            case "D": return 1;
            case "C": return 2;
            case "B": return 3;
            case "A": return 4;
            case "S": return 5;
            default: return 0;
        }
    }

    /** 「模糊」用：退回低一档的间隔（streak 0 仍是 0） */
    public static int lowerInterval(int streak) {
        return baseInterval(Math.max(0, streak - 1));
    }

    /** 题号哈希：只用于抖动，同一道题恒定；不认识的 id 按 0 处理 */
    static int hash(String id) {
        if (id == null) return 0;
        int h = 0;
        for (int i = 0; i < id.length(); i++) {
            h = h * 31 + id.charAt(i);
        }
        return h;
    }
}
