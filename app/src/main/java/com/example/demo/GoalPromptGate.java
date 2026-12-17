package com.example.demo;

/**
 * 「今日目标已完成，是否继续多做」这个询问的节流规则：一天只问一次。
 *
 * <p>存的是上次询问当天的本地日期（yyyy-MM-dd）。存值不是今天（含从未问过、跨天、被清空）
 * 就该问；就是今天则不再打断，直接按用户上次的选择继续。纯函数，方便单测。
 */
public final class GoalPromptGate {

    private GoalPromptGate() {
    }

    /** 今天该不该弹这个询问 */
    public static boolean shouldAsk(String storedDay, String today) {
        if (today == null || today.isEmpty()) return true;
        return !today.equals(storedDay);
    }
}
