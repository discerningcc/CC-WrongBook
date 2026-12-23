package com.example.demo;

/**
 * 复习页顶部提示条的文案。只负责拼字，方便单测。
 * 返回空串表示这种场景不必提示（进度行已经写清本轮多少道），直接不显示。
 */
public final class ReviewBannerText {

    private ReviewBannerText() {
    }

    /**
     * 今天的第一轮。
     *
     * @param count 本轮抽了多少道
     * @param extra 今天还有多少道没进本轮（留到下一轮）
     */
    public static String firstRound(int count, int extra) {
        if (extra <= 0) return "";
        return "本轮 " + count + " 道 · 另有 " + extra + " 道留到下一轮";
    }

    /**
     * 今日目标答满后再开的一轮。
     *
     * @param quiet 今天已经问过、这次是自动接上的
     */
    public static String extraRound(int count, int extra, boolean quiet) {
        StringBuilder sb = new StringBuilder("加练 ").append(count).append(" 道");
        if (extra > 0) sb.append(" · 另有 ").append(extra).append(" 道留到下一轮");
        if (quiet) sb.append(" · 今日目标已完成");
        return sb.toString();
    }

    /** 接着上次没做完的会话继续 */
    public static String resume(int remaining) {
        return "接着上次做：还剩 " + Math.max(remaining, 0) + " 道";
    }

    /**
     * 上次一轮还没收起任何一道就退出：也要提示，别让用户以为重做副本丢了。
     *
     * @param remaining 还剩多少道（原题口径）
     * @param redo      其中还没作答的重做副本数，0 时不提
     */
    public static String resumeFresh(int remaining, int redo) {
        StringBuilder sb = new StringBuilder("上次这一轮还没做起，接着做 ")
                .append(Math.max(remaining, 0)).append(" 道");
        if (redo > 0) sb.append("（含 ").append(redo).append(" 道重做）");
        return sb.toString();
    }
}
