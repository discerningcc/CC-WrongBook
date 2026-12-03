package com.example.demo;

/**
 * 「连续成功次数」（streak）驱动的间隔阶梯。
 *
 * <p>streak 是每道题自己的连续答对次数：记得 +1、模糊不变、不会归零。
 * 间隔和显示等级都由 streak 推出来，{@code Question.status} 只是它的投影，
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
    /** 抖动幅度：只在 30 天及以上的间隔上生效 */
    private static final float FUZZ = 0.15f;
    private static final int FUZZ_FROM = 30;

    private StreakUtil() {
    }

    /** 该 streak 的理论间隔（天），不含抖动；streak 0 = E 级当天/次日，返回 0 */
    public static int baseInterval(int streak) {
        int i = Math.max(0, Math.min(streak, LADDER.length - 1));
        return LADDER[i];
    }

    /**
     * 实际间隔（天）：30 天以下原样返回，30 天及以上按题号确定性加 0~15%。
     * 短间隔不做抖动——3 天的 15% 不足半天，取整后恒为 0，只会让前几档不可预期。
     */
    public static int intervalOf(int streak, String questionId) {
        return fuzz(baseInterval(streak), questionId);
    }

    /**
     * 抖动：30 天及以上的间隔按题号确定性加 0~15%；更短的间隔原样返回。
     * 两种复习节奏共用（等级优先模式也走这里，只是 base 由等级查表得到）。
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
