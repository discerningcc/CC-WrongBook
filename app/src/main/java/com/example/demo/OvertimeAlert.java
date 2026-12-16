package com.example.demo;

/**
 * 复习页「本题超时」提醒的一次性判定：只在同一道题由未超跨到超的那一帧返回 true。
 * <p>
 * 换题、旋转重建、重新进入时都以当下的状态作为基线——一进来就已经超时的那道题不再补响一次，
 * 手动重置本题计时让用时回落后，再升到超阈值会重新提醒。
 */
public final class OvertimeAlert {

    private String lastQid;
    private boolean lastOver;

    /** 每帧调用一次；返回 true 表示这一帧需要震动/响铃 */
    public boolean shouldFire(String qid, boolean over) {
        if (qid == null) {
            lastQid = null;
            lastOver = over;
            return false;
        }
        if (!qid.equals(lastQid)) {
            // 换了题：把当前状态当基线，不倒查、不补响
            lastQid = qid;
            lastOver = over;
            return false;
        }
        if (over && !lastOver) {
            lastOver = true;
            return true;
        }
        if (!over) lastOver = false;
        return false;
    }

    /** 会话换掉或退出复习时清空，避免把上一轮的基线带到下一轮 */
    public void reset() {
        lastQid = null;
        lastOver = false;
    }
}
