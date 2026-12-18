package com.example.demo;

/**
 * 主页柱图的视口锚点换算：位置用「左端是哪一天（可含小数）」表示，与题库、柱宽都无关。
 * 换题库、切柱宽、跨旋转重建后都靠它把同一天摆回视口左端。
 */
final class ChartAnchorUtil {

    private ChartAnchorUtil() {
    }

    /**
     * 锚点日期 → 轴上下标。
     * <ul>
     *   <li>锚点比轴左端更早：夹到左端（0）。宁可靠到那个库能显示的最早一天，也别把人扔回今天。</li>
     *   <li>锚点比轴右端更晚：夹到右端。</li>
     *   <li>没有锚点（NaN）：用调用方给的兜底下标（「今天在第 2 格」）。</li>
     * </ul>
     */
    static int indexFor(double anchorDay, long startDay, int length, int fallbackIndex) {
        if (length <= 0) return 0;
        int fallback = Math.max(0, Math.min(length - 1, fallbackIndex));
        if (Double.isNaN(anchorDay)) return fallback;
        double idx = anchorDay - startDay;
        if (idx < 0) return 0;
        if (idx > length - 1) return length - 1;
        return (int) Math.round(idx);
    }

    /** 像素位置 → 左端所在日期；轴还没量好时返回 NaN，别把无效位置当成今天 */
    static double dayAt(int scrollX, int chartWidth, long startDay, int length) {
        if (length <= 0 || chartWidth <= 0) return Double.NaN;
        return startDay + scrollX / (chartWidth / (double) length);
    }
}
