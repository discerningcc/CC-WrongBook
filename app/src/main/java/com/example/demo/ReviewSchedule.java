package com.example.demo;

import android.content.Context;

/**
 * 复习间隔策略：把「下次隔多久」和「作答后状态怎么落」从存储层与界面里独立出来。
 *
 * <p>两种实现：
 * <ul>
 *   <li>{@link StreakSchedule}：「连续答对优先」（默认）。间隔由每道题自己的 streak 推出来，
 *       等级只是 streak 的投影。</li>
 *   <li>{@link LevelSchedule}：「等级优先」，即旧版节奏。间隔由 status 查固定阶梯，
 *       S 封顶 30 天；等级只在记得/不会时变，模糊不动它。</li>
 * </ul>
 *
 * <p>两套阶梯前六档逐档一致（0/1/3/7/15/30），只有升到 S 后再答对 1~2 次才分叉
 * （等级优先卡在 30 天，连续答对优先继续到 60、120 天），所以来回切换不会让整库到期日大跳。
 *
 * <p>「模糊」在两种模式下行为相同：不动等级/档位，只把这次间隔落到低一档。
 *
 * <p>抖动和首档 8 小时护栏不属于策略本身，放在公共层：抖动见 {@link StreakUtil#fuzz}，
 * 护栏见 {@link QuestionStorage#isDue}，两种模式都生效。
 *
 * <p>streak 永远是真实值（记得 +1、模糊不变、不会归零），不因模式而变；status 在
 * 「连续答对优先」下是 streak 的投影，在「等级优先」下是独立真值。切回连续答对优先时
 * 由 {@link QuestionStorage#reprojectStatuses} 做一次单向重投影。
 */
abstract class ReviewSchedule {

    /** 连续答对优先（默认） */
    static final int MODE_STREAK = 0;
    /** 等级优先（旧版节奏） */
    static final int MODE_LEVEL = 1;

    private static volatile int mode = MODE_STREAK;

    private static final ReviewSchedule STREAK = new StreakSchedule();
    private static final ReviewSchedule LEVEL = new LevelSchedule();

    static int mode() {
        return mode;
    }

    static void setMode(int value) {
        mode = value == MODE_LEVEL ? MODE_LEVEL : MODE_STREAK;
    }

    static boolean isLevelMode() {
        return mode == MODE_LEVEL;
    }

    static ReviewSchedule current() {
        return mode == MODE_LEVEL ? LEVEL : STREAK;
    }

    /** 把设置页里的选择同步到内存；各入口读题库前调一次即可 */
    static void sync(Context context) {
        if (context == null) return;
        setMode(SettingsActivity.getScheduleMode(context));
    }

    /** 该题下一次的间隔（天），已含抖动；E 级返回 0 */
    abstract int intervalDays(Question q);

    /** 作答后要落到的状态；跳过/排除返回 null（这两类不改题目） */
    abstract Outcome apply(String result, Question q, long now);

    /** 读盘 / 导入 / 恢复点之后的一次性对齐，模式不同处理不同 */
    abstract void normalize(QuestionBank bank);

    /** 一次作答的结果落点 */
    static final class Outcome {
        final int streak;
        final String status;
        final long updateTime;
        final boolean redoCopy;
        /** 相对到期偏移（天），见 {@link Question#dueShiftDays}；0 = 正常排 */
        final int dueShift;

        Outcome(int streak, String status, long updateTime, boolean redoCopy, int dueShift) {
            this.streak = streak;
            this.status = status;
            this.updateTime = updateTime;
            this.redoCopy = redoCopy;
            this.dueShift = dueShift;
        }
    }

    /** 连续答对优先：间隔、等级都由 streak 推出来 */
    private static final class StreakSchedule extends ReviewSchedule {

        @Override
        int intervalDays(Question q) {
            if (q == null) return 0;
            return StreakUtil.intervalOf(q.streak, q.id);
        }

        @Override
        Outcome apply(String result, Question q, long now) {
            if (ReviewSession.RESULT_KNOW.equals(result)) {
                // 记得：连续成功 +1，等级与下次间隔都由 streak 重算（S 之后继续放宽）
                int streak = q.streak + 1;
                return new Outcome(streak, StreakUtil.statusOf(streak), now, false, 0);
            }
            if (ReviewSession.RESULT_VAGUE.equals(result)) {
                // 模糊：连续成功不涨也不掉，等级不动，下次间隔退到低一档。
                // 时间戳照实写「现在」，靠负偏移把有效间隔拉回低一档——
                // 以前是把 updateTime 往回拨，详情页会显示假的「34 天前更新」。
                int own = intervalDays(q);
                int low = StreakUtil.lowerInterval(q.streak);
                return new Outcome(q.streak, StreakUtil.statusOf(q.streak), now, false, low - own);
            }
            if (ReviewSession.RESULT_FORGET.equals(result)) {
                // 不会：连续成功归零，回到 E 级当天队列；当天回炉答对也只重新进 1 天档
                return new Outcome(0, "E", now, true, 0);
            }
            return null;
        }

        @Override
        void normalize(QuestionBank bank) {
            if (bank == null || bank.questions == null) return;
            for (Question q : bank.questions) {
                if (q == null) continue;
                if (q.streak <= 0 && q.status != null && !"E".equals(q.status)) {
                    q.streak = StreakUtil.streakOfStatus(q.status);
                }
                q.status = StreakUtil.statusOf(q.streak);
            }
        }
    }

    /** 等级优先（旧版节奏）：间隔由 status 查表，S 封顶 30 天，等级独立升降 */
    private static final class LevelSchedule extends ReviewSchedule {

        /** E / D / C / B / A / S 对应的天数（旧版口径，S 封顶 30） */
        private static final int[] LEVEL_DAYS = {0, 1, 3, 7, 15, 30};
        private static final String ORDER = "EDCBAS";

        private static int indexOf(String status) {
            if (status == null || status.length() != 1) return 0;
            int i = ORDER.indexOf(status.charAt(0));
            return i < 0 ? 0 : i;
        }

        private static String levelAt(int index) {
            int i = Math.max(0, Math.min(index, ORDER.length() - 1));
            return String.valueOf(ORDER.charAt(i));
        }

        @Override
        int intervalDays(Question q) {
            if (q == null) return 0;
            return StreakUtil.fuzz(LEVEL_DAYS[indexOf(q.status)], q.id);
        }

        @Override
        Outcome apply(String result, Question q, long now) {
            if (ReviewSession.RESULT_KNOW.equals(result)) {
                // 记得：等级升一级（S 封顶），从今天起按新等级计间隔；streak 照常记档位
                return new Outcome(q.streak + 1, levelAt(indexOf(q.status) + 1), now, false, 0);
            }
            if (ReviewSession.RESULT_VAGUE.equals(result)) {
                // 模糊：等级不动，只把这次间隔落到低一档——与「连续答对优先」同一套口径。
                // 两套节奏的区别只剩 S 之后拉不拉长，模糊不再改徽章。
                int own = intervalDays(q);
                int low = StreakUtil.baseInterval(Math.max(0, indexOf(q.status) - 1));
                return new Outcome(q.streak, q.status, now, false, low - own);
            }
            if (ReviewSession.RESULT_FORGET.equals(result)) {
                return new Outcome(0, "E", now, true, 0);
            }
            return null;
        }

        @Override
        void normalize(QuestionBank bank) {
            if (bank == null || bank.questions == null) return;
            for (Question q : bank.questions) {
                if (q == null) continue;
                if (q.status == null) q.status = "E";
                // 旧数据没有 streak：按等级补一个，供以后切回连续答对优先时使用；
                // 但这里绝不回写 status——等级优先模式下等级是独立真值
                if (q.streak <= 0 && !"E".equals(q.status)) {
                    q.streak = StreakUtil.streakOfStatus(q.status);
                }
            }
        }
    }
}
