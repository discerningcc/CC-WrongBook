package com.example.demo;

import java.util.Arrays;

/**
 * 题目列表筛选的三态逻辑：每个条件可以是「未选 / 包含 / 排除」。
 * 单击进入包含或取消（在排除态单击也是取消），长按进入排除或取消；两者互斥；「全部」只负责清空。
 * 类别行可多选叠加；等级行包含槽单选，排除可多选。
 * 纯函数不带 Android 依赖，方便 JVM 单测。
 */
public final class ListFilter {

    public static final int NONE = 0;
    public static final int INCLUDE = 1;
    public static final int EXCLUDE = 2;

    /**
     * 等级态数组布局：0 号存「被包含的等级」（-1 = 未指定），1..6 存 S..E 各自是否被排除。
     * 包含槽单选，排除位可同时多选；两者互斥。
     */
    public static final int LEVEL_INCLUDE = 0;
    public static final int LEVEL_EXCLUDE_BASE = 1;
    public static final int LEVEL_COUNT = 6;
    public static final int LEVEL_STATE_SIZE = LEVEL_COUNT + 1;

    private ListFilter() {
    }

    /** 等级行的空白态：没有包含项，也没有排除项 */
    public static int[] emptyLevelState() {
        int[] out = new int[LEVEL_STATE_SIZE];
        out[LEVEL_INCLUDE] = -1;
        return out;
    }

    /** 单击第 index 个类别胶囊；index 0 表示「全部」，清空所有条件。排除态单击同样取消 */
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

    /**
     * 单击等级胶囊（level < 0 表示「全部」）：单击只负责「包含」与「撤销」。
     * 未选 → 包含；已包含 → 取消；已在排除集合 → 只移除这一枚，其余排除保留。
     * 设包含会清空全部排除，因为「仅 X」已隐含排除其他等级。
     */
    public static int[] tapLevel(int[] levelState, int level) {
        int[] out = levelState.clone();
        if (level < 0 || level >= LEVEL_COUNT) {
            out[LEVEL_INCLUDE] = -1;
            clearLevelExcludes(out);
            return out;
        }
        if (out[LEVEL_INCLUDE] == level) {
            out[LEVEL_INCLUDE] = -1;
            return out;
        }
        if (isLevelExcluded(out, level)) {
            out[LEVEL_EXCLUDE_BASE + level] = 0;
            return out;
        }
        out[LEVEL_INCLUDE] = level;
        clearLevelExcludes(out);
        return out;
    }

    /**
     * 长按等级胶囊：未选/包含 → 加入排除集合（可多选），已排除 → 移除该枚；「全部」不参与反选。
     * 加排除会清掉包含项，保持「仅 X」与「除 X…」二选一。
     */
    public static int[] longPressLevel(int[] levelState, int level) {
        int[] out = levelState.clone();
        if (level < 0 || level >= LEVEL_COUNT) return out;
        if (isLevelExcluded(out, level)) {
            out[LEVEL_EXCLUDE_BASE + level] = 0;
            return out;
        }
        out[LEVEL_INCLUDE] = -1;
        out[LEVEL_EXCLUDE_BASE + level] = 1;
        return out;
    }

    public static boolean isLevelExcluded(int[] levelState, int level) {
        return level >= 0 && level < LEVEL_COUNT && levelState[LEVEL_EXCLUDE_BASE + level] != 0;
    }

    /** 某道题的等级是否落在当前等级条件内：有包含项时只看包含，否则看排除集合 */
    public static boolean levelMatches(int[] levelState, int questionLevel) {
        int include = levelState[LEVEL_INCLUDE];
        if (include >= 0) return questionLevel == include;
        return !isLevelExcluded(levelState, questionLevel);
    }

    public static void clearLevelExcludes(int[] levelState) {
        Arrays.fill(levelState, LEVEL_EXCLUDE_BASE, LEVEL_STATE_SIZE, 0);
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

    /** 等级条件是否生效：有包含项，或排除集合里至少有一枚。用于「显示 M / 共 N」前缀与「全部」高亮 */
    public static boolean anyLevelActive(int[] levelState) {
        if (levelState[LEVEL_INCLUDE] >= 0) return true;
        for (int i = 0; i < LEVEL_COUNT; i++) {
            if (levelState[LEVEL_EXCLUDE_BASE + i] != 0) return true;
        }
        return false;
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
