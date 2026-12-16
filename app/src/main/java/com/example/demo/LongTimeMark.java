package com.example.demo;

/**
 * 超长用时判定：复习记录里「一轮的用时」和「单题用时」共用这一条规则。
 * 严格大于阈值才算超长（正好等于阈值时维持普通灰色），开关关掉时一律不算。
 */
public final class LongTimeMark {

    private LongTimeMark() {
    }

    public static boolean isOver(long ms, boolean enabled, long thresholdMs) {
        return enabled && thresholdMs > 0 && ms > thresholdMs;
    }
}
