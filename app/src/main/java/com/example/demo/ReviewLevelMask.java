package com.example.demo;

/**
 * 复习页等级遮盖的纯状态判断：设置里开了隐藏、且本题还没点开揭示，胶囊就显示「?」。
 * 揭示只在本題内有效，换题（qid 变了）必须回到遮盖，所以单独把「同题」也抽出来测。
 */
public final class ReviewLevelMask {

    private ReviewLevelMask() {
    }

    /** 是否仍要盖「?」 */
    public static boolean masked(boolean hideInSettings, boolean revealedForQuestion) {
        return hideInSettings && !revealedForQuestion;
    }

    /** 点一下是否应「揭示等级并展开信息行」；已揭示时点击只切信息行 */
    public static boolean tapReveals(boolean hideInSettings, boolean revealedForQuestion) {
        return masked(hideInSettings, revealedForQuestion);
    }

    /** 换题后是否要重新遮盖：渲染过的题 id 与新题 id 不同即重置 */
    public static boolean differsFromRendered(String renderedQid, String questionId) {
        if (renderedQid == null) return true;
        return !renderedQid.equals(questionId);
    }
}
