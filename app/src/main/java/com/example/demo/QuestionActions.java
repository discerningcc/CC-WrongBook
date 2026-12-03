package com.example.demo;

import android.app.Activity;
import android.app.Dialog;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * 题目四个动作（重学 / 斩题 / 恢复 / 删除）的统一文案与执行体。
 * 详情页底部按钮与题目列表长按菜单共用同一份口径，避免两处文案漂移。
 * 「修改」不在这里，由调用方直接跳编辑页。
 */
public final class QuestionActions {

    /** 菜单动作类型；EDIT 只用于列表长按菜单派发，没有确认弹窗；MULTI 进入多选态 */
    public static final int EDIT = 0;
    public static final int RESTUDY = 1;
    public static final int EXCLUDE = 2;
    public static final int RESTORE = 3;
    public static final int DELETE = 4;
    public static final int MULTI = 5;

    public static final String T_RESTUDY = "重学本题";
    public static final String M_RESTUDY = "确定要重学本题吗？\n将重置为 E 级，重新进入复习计划。";
    public static final String B_RESTUDY = "确认重学";
    public static final String T_RESTORE = "恢复本题";
    public static final String M_RESTORE = "确定恢复本题吗？\n将保留当前等级与连对次数，重新进入复习计划。";
    public static final String B_RESTORE = "确认恢复";
    public static final String T_EXCLUDE = "斩题";
    public static final String M_EXCLUDE = "本题将退出复习队列和长期抽查，题目本体保留，可在题目列表恢复。\n确定斩题吗？";
    public static final String B_EXCLUDE = "确认斩题";
    public static final String T_DELETE = "删除本题";
    public static final String M_DELETE = "确定要删除本题吗？\n本题引用的图片将一并清理，删除后无法恢复！";
    public static final String B_DELETE = "删除";

    public static final String TOAST_RESTUDY = "已重置，将重新复习";
    public static final String TOAST_RESTORE = "已恢复，重新进入复习计划";
    public static final String TOAST_EXCLUDE = "已斩题，不再进入复习";
    public static final String TOAST_DELETE = "题目已删除";

    private QuestionActions() {
    }

    /**
     * 长按菜单项文案：普通题「修改 / 重学 / 斩题 / 多选 / 删除」；
     * 已斩题与详情页一致，隐藏没意义的「重学」，只留「修改 / 恢复 / 多选 / 删除」。
     * 「删除」永远是最后一项，红字判定 {@link #dangerIndexOf(Question)} 依赖这一条。
     */
    public static String[] menuLabels(Question q) {
        if (q != null && q.excluded) {
            return new String[]{"修改", "恢复", "多选", "删除"};
        }
        return new String[]{"修改", "重学", "斩题", "多选", "删除"};
    }

    /** 菜单里需要红字（危险）的那一项，永远是最后一项「删除」 */
    public static int dangerIndexOf(Question q) {
        return menuLabels(q).length - 1;
    }

    /** 长按菜单下标 → 动作类型，与 {@link #menuLabels(Question)} 一一对应 */
    public static int kindAt(Question q, int index) {
        boolean excluded = q != null && q.excluded;
        if (index == 0) return EDIT;
        if (excluded) {
            if (index == 1) return RESTORE;
            if (index == 2) return MULTI;
            return DELETE;
        }
        switch (index) {
            case 1: return RESTUDY;
            case 2: return EXCLUDE;
            case 3: return MULTI;
            default: return DELETE;
        }
    }

    /** 弹对应确认框，确认后执行并回调 onDone；无需弹窗的动作返回 null */
    public static Dialog confirm(Activity activity, int kind, Question q, Runnable onDone) {
        if (activity == null || q == null) return null;
        switch (kind) {
            case RESTUDY:
                return AppDialog.confirm(activity, T_RESTUDY, M_RESTUDY, B_RESTUDY, false,
                        () -> run(onDone, () -> execRestudy(activity, q)));
            case RESTORE:
                return AppDialog.confirm(activity, T_RESTORE, M_RESTORE, B_RESTORE, false,
                        () -> run(onDone, () -> execRestore(activity, q)));
            case EXCLUDE:
                return AppDialog.confirm(activity, T_EXCLUDE, M_EXCLUDE, B_EXCLUDE, false,
                        () -> run(onDone, () -> execExclude(activity, q)));
            case DELETE:
                return AppDialog.confirm(activity, T_DELETE, M_DELETE, B_DELETE, true,
                        () -> run(onDone, () -> execDelete(activity, q)));
            default:
                return null;
        }
    }

    private static void run(Runnable onDone, Runnable action) {
        action.run();
        if (onDone != null) onDone.run();
    }

    // ==================== 批量（多选态底部条） ====================

    public static final int BATCH_EXCLUDE = 10;
    public static final int BATCH_RESTORE = 11;
    public static final int BATCH_DELETE = 12;
    public static final int BATCH_FAVORITE = 13;
    public static final int BATCH_UNFAVORITE = 14;

    /** 批量动作的弹窗标题：数量写进标题，确认前不用再数一遍 */
    public static String batchTitle(int kind, int count) {
        switch (kind) {
            case BATCH_EXCLUDE:
                return "斩 " + count + " 题";
            case BATCH_RESTORE:
                return "恢复 " + count + " 题";
            case BATCH_DELETE:
                return "删除 " + count + " 道题";
            default:
                return "";
        }
    }

    /** 批量动作正文：后果与单题口径一致，只把「本题」换成数量 */
    public static String batchMessage(int kind, int count) {
        switch (kind) {
            case BATCH_EXCLUDE:
                return "选中的 " + count + " 道题将退出复习队列和长期抽查，题目本体保留，可在题目列表恢复。";
            case BATCH_RESTORE:
                return "选中的 " + count + " 道题将保留当前等级，重新进入复习计划。";
            case BATCH_DELETE:
                return "选中的 " + count + " 道题将被删除，引用的图片一并清理，删除后无法恢复！";
            default:
                return "";
        }
    }

    /** 批量动作的确认按钮文案 */
    public static String batchButton(int kind, int count) {
        switch (kind) {
            case BATCH_EXCLUDE:
                return "确认斩题";
            case BATCH_RESTORE:
                return "确认恢复";
            case BATCH_DELETE:
                return "删除 " + count + " 道";
            default:
                return "";
        }
    }

    /**
     * 批量动作实际生效的目标：斩只打未斩题，恢复只打已斩题，收藏只打未收藏题，
     * 取消收藏只打已收藏题，删除全收。
     * 抽成纯函数，页面只负责取快照，单测可直接验口径。
     */
    public static List<Question> batchTargets(List<Question> selected, int kind) {
        List<Question> targets = new ArrayList<>();
        if (selected == null) return targets;
        for (Question q : selected) {
            if (q == null) continue;
            if (kind == BATCH_EXCLUDE && q.excluded) continue;
            if (kind == BATCH_RESTORE && !q.excluded) continue;
            if (kind == BATCH_FAVORITE && q.favorite) continue;
            if (kind == BATCH_UNFAVORITE && !q.favorite) continue;
            targets.add(q);
        }
        return targets;
    }

    /**
     * 收藏按钮的方向：选中集合里只要还有未收藏的题，就提供「收藏」；
     * 全部已收藏时改提供「取消收藏」；没有选中时按「收藏 0」展示。
     */
    public static int favoriteKindFor(List<Question> selected) {
        boolean hasFavorite = false;
        boolean hasPlain = false;
        if (selected != null) {
            for (Question q : selected) {
                if (q == null) continue;
                if (q.favorite) hasFavorite = true;
                else hasPlain = true;
            }
        }
        if (hasPlain) return BATCH_FAVORITE;
        return hasFavorite ? BATCH_UNFAVORITE : BATCH_FAVORITE;
    }

    /** 底部条收藏按钮文案：不带单位，与「斩 3」「恢复 2」「删除 5」同格式 */
    public static String favoriteBarLabel(int kind, int count) {
        return (kind == BATCH_UNFAVORITE ? "取消收藏 " : "收藏 ") + count;
    }

    /** 收藏类批量动作的执行结果提示 */
    public static String favoriteToast(int kind, int count) {
        return (kind == BATCH_UNFAVORITE ? "已取消收藏 " : "已收藏 ") + count + " 道题";
    }

    /** 批量确认弹窗：count 为 0 或类型非法时返回 null，调用方不必再判 */
    public static Dialog confirmBatch(Activity activity, int kind, int count, Runnable onDone) {
        if (activity == null || count <= 0) return null;
        if (kind != BATCH_EXCLUDE && kind != BATCH_RESTORE && kind != BATCH_DELETE) return null;
        return AppDialog.confirm(activity, batchTitle(kind, count), batchMessage(kind, count),
                batchButton(kind, count), kind == BATCH_DELETE, onDone);
    }

    /** 重学：打回 E 级、刷新更新时间，斩题标记不动 */
    public static void execRestudy(Activity activity, Question q) {
        QuestionStorage.restudyQuestion(activity, q);
        Toast.makeText(activity, TOAST_RESTUDY, Toast.LENGTH_SHORT).show();
    }

    /** 恢复：取消斩题标记，保留等级并回到今天 */
    public static void execRestore(Activity activity, Question q) {
        QuestionStorage.restoreQuestion(activity, q);
        Toast.makeText(activity, TOAST_RESTORE, Toast.LENGTH_SHORT).show();
    }

    /** 斩题：软标记退出复习队列，题目本体保留 */
    public static void execExclude(Activity activity, Question q) {
        QuestionStorage.excludeQuestion(activity, q);
        Toast.makeText(activity, TOAST_EXCLUDE, Toast.LENGTH_SHORT).show();
    }

    /** 删除：连同题目引用的图片一并清理 */
    public static void execDelete(Activity activity, Question q) {
        QuestionStorage.delete(activity, q);
        Toast.makeText(activity, TOAST_DELETE, Toast.LENGTH_SHORT).show();
    }
}
