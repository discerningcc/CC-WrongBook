package com.example.demo;

/**
 * 复习计时的空档结算：判断离开页面这段时间该不该补进总时长。
 *
 * <p>本题停留不走这里——它只统计在本页面待着的时间，离开即冻结。
 * 抽成纯计算，方便 JVM 单测覆盖暂停、超时、时钟回拨几种边界。
 */
final class ReviewTimerUtil {

    private ReviewTimerUtil() {
    }

    /**
     * 回前台时应补进总时长的毫秒数。
     *
     * <p>规则：
     * <ul>
     *   <li>手动暂停期间离开：不补。暂停就是暂停，回来不该凭空多出几分钟。</li>
     *   <li>没离开过（{@code leaveWallAt <= 0}）：不补。</li>
     *   <li>空档超过上限：整段丢弃，当作人已经走了；回来从此刻重新起算。</li>
     *   <li>系统时钟被回拨导致空档为负：不补。</li>
     * </ul>
     */
    static long chargeableGapMs(boolean paused, long leaveWallAt, long nowWall, long limitMs) {
        if (paused) return 0;
        if (leaveWallAt <= 0) return 0;
        long gap = nowWall - leaveWallAt;
        if (gap <= 0) return 0;
        return gap <= limitMs ? gap : 0;
    }
}
