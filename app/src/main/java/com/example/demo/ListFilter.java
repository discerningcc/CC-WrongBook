package com.example.demo;

import java.util.Arrays;

/**
 * 题目列表筛选的三态逻辑：每个条件可以是「未选 / 包含 / 排除」。
 * 单击进入包含，长按进入排除，两者互斥；「全部」只负责清空。
 * 纯函数不带 Android 依赖，方便 JVM 单测。
 */
public final class ListFilter {

    public static final int NONE = 0;
    public static final int INCLUDE = 1;
    public static final int EXCLUDE = 2;

    /** 等级态数组的下标：0 为等级（-1 = 全部），1 为「是否排除」 */
    public static final int LEVEL_VALUE = 0;
    public static final int LEVEL_EXCLUDED = 1;

    private ListFilter() {
    }

    /** 单击第 index 个类别胶囊；index 0 表示「全部」，清空所有条件 */
    public static int[] tapCategory(int[] states, int index) {
        int[] out = states.clone();
        if (index < 0 || index >= out.length) return out;
        if (index == 0) {
            clearAll(out);
            return out;
        }
        out[index] = (out[index] == NONE) ? INCLUDE : NONE;
        return out;
    }

    /** 长按第 index 个类别胶囊：未选→排除，排除→未选，包含→排除；「全部」不参与反选 */
    public static int[] longPressCategory(int[] states, int index) {
        int[] out = states.clone();
        if (index < 1 || index >= out.length) return out;
        out[index] = (out[index] == EXCLUDE) ? NONE : EXCLUDE;
        return out;
    }

    /** 单击等级胶囊（level < 0 表示「全部」）：再点同一包含态取消，排除态切回包含 */
    public static int[] tapLevel(int[] levelState, int level) {
        int[] out = {levelState[LEVEL_VALUE], levelState[LEVEL_EXCLUDED]};
        if (level < 0) {
            out[LEVEL_VALUE] = -1;
            out[LEVEL_EXCLUDED] = 0;
            return out;
        }
        if (out[LEVEL_VALUE] == level) {
            if (out[LEVEL_EXCLUDED] != 0) {
                out[LEVEL_EXCLUDED] = 0;
            } else {
                out[LEVEL_VALUE] = -1;
            }
            return out;
        }
        out[LEVEL_VALUE] = level;
        out[LEVEL_EXCLUDED] = 0;
        return out;
    }

    /** 长按等级胶囊：未选/包含 → 排除，已排除 → 取消；「全部」不参与反选 */
    public static int[] longPressLevel(int[] levelState, int level) {
        int[] out = {levelState[LEVEL_VALUE], levelState[LEVEL_EXCLUDED]};
        if (level < 0) return out;
        if (out[LEVEL_VALUE] == level && out[LEVEL_EXCLUDED] != 0) {
            out[LEVEL_VALUE] = -1;
            out[LEVEL_EXCLUDED] = 0;
        } else {
            out[LEVEL_VALUE] = level;
            out[LEVEL_EXCLUDED] = 1;
        }
        return out;
    }

    /** 某道题的等级是否落在当前等级条件内 */
    public static boolean levelMatches(int[] levelState, int questionLevel) {
        int want = levelState[LEVEL_VALUE];
        if (want < 0) return true;
        boolean hit = questionLevel == want;
        return levelState[LEVEL_EXCLUDED] == 0 ? hit : !hit;
    }

    public static boolean isInclude(int[] states, int index) {
        return index >= 0 && index < states.length && states[index] == INCLUDE;
    }

    public static boolean isExclude(int[] states, int index) {
        return index >= 0 && index < states.length && states[index] == EXCLUDE;
    }

    /** 是否还有任何一个条件生效（用于统计条上的「显示 M / 共 N」前缀） */
    public static boolean anyCategoryActive(int[] states) {
        for (int s : states) {
            if (s != NONE) return true;
        }
        return false;
    }

    public static boolean anyLevelActive(int[] levelState) {
        return levelState[LEVEL_VALUE] >= 0;
    }

    /** 胶囊文案：排除态统一加「除」前缀，避免只靠底色区分 */
    public static String label(String base, int state) {
        return state == EXCLUDE ? "除" + base : base;
    }

    /** 等级胶囊文案：排除态是「除 S」并省掉计数，包含态与未选态后面由页面补数量 */
    public static String levelLabel(String base, int state) {
        return state == EXCLUDE ? "除 " + base : base;
    }

    public static void clearAll(int[] states) {
        Arrays.fill(states, NONE);
    }
}
