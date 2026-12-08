package com.example.demo;

/**
 * 答案块里「文字 / 图片」之间的间距口径。
 *
 * <p>结构是「【答案】标题 → 答案文字 → 答案图横滚容器」，三者各带一层外边距：
 * 文字 8dp、图容器 16dp，图容器内部还有 8dp 内边距。文字为空时文字控件高度是 0，
 * 但那 8dp 外边距照样生效，于是标题到图片之间叠出 32dp 空白。
 *
 * <p>所以间距跟着「有没有文字」走：没文字就把文字控件整块收起（8dp 一并失效），
 * 图容器外边距同时归 0，只留图容器自身的 8dp。
 */
final class AnswerSpacing {

    private static final int IMAGE_MARGIN_WITH_TEXT_DP = 16;
    private static final int IMAGE_MARGIN_WITHOUT_TEXT_DP = 0;

    private AnswerSpacing() {
    }

    /** 答案文字是否算「有内容」：null 与纯空白都按没有 */
    static boolean hasAnswerText(String answer) {
        return answer != null && !answer.trim().isEmpty();
    }

    /** 答案图横滚容器的上外边距（dp）：有文字 16，没文字 0 */
    static int imageTopMarginDp(boolean hasAnswerText) {
        return hasAnswerText ? IMAGE_MARGIN_WITH_TEXT_DP : IMAGE_MARGIN_WITHOUT_TEXT_DP;
    }
}
