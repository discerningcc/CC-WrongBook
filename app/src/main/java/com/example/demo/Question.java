package com.example.demo;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

public class Question implements Serializable {
    public String id;
    public String content;
    public List<String> contentImages;  // 存APP内部路径
    public String answer;
    public List<String> answerImages;
    public String status;
    public long updateTime;
    /** 已斩：软标记，退出复习队列与长期抽查，可在列表/详情恢复；不删除题目本体 */
    public boolean excluded = false;
    /** 收藏：星标标记，仅作高亮与筛选，不影响复习队列、到期判断与打卡资格 */
    public boolean favorite = false;
    /** 生命周期内累计被作答/抽查次数；旧题库缺字段默认 0，降级、重学都不清零 */
    public int encounterCount = 0;
    /**
     * 熟练度档位（0~7），唯一决定复习间隔（见 {@link StreakUtil}）：记得 +1、模糊保号、
     * 不会/恢复斩题/重学归零。等级 {@link #status} 是它的前六档投影，旧数据缺字段时按等级补。
     *
     * <p>字段名沿用 streak（Gson 按字段名落 JSON，改名会让旧题库读不出），
     * 语义上它是「档位」，不是「连续答对次数」——模糊并不打断它。
     */
    public int streak = 0;
    /**
     * 相对到期偏移（天），0 = 按间隔正常排。
     *
     * <p>存在的意义：让「提前/延后到期」有一个正式入口，不必再伪造 {@link #updateTime}。
     * 以前「模糊」要把更新时间往回拨十几天，详情页就会出现假的「34 天前更新」；
     * 现在更新时间照实写，只把这个偏移设成负数，有效间隔 = 阶梯间隔 + 偏移。
     * 偏移是相对量，所以切换复习节奏、开关自然日都会自动跟随，不需要批量重算。
     */
    public int dueShiftDays = 0;
    /**
     * 上一次作答结果（{@link ReviewSession} 里的 RESULT_* 常量），null = 从未作答。
     *
     * <p>只用于详情/复习页展示「上次：记得 / 模糊 / 不会 / 跳过」。
     * 以前这一行是现查当前会话的 items，跨轮次就查不到，永远显示「首次复习」；
     * 现在作答提交时顺手落一个字段，跨会话、跨重启都能读到。
     * 斩题（EXCLUDED）不写：那是退出队列的动作，不是作答结果。
     */
    public String lastResult;

    public Question(String content, String answer) {
        // 原来的代码
// this.id = System.currentTimeMillis() + "" + (int) (Math.random() * 9000 + 1000);

// 换成我这个 → 新题目用这个ID
        this.id = new java.text.SimpleDateFormat("yyyyMMdd_HHmmss").format(new java.util.Date())
                + "_"
                + (int) (Math.random() * 900 + 100); // 3位随机数，防重复
        this.content = content;
        this.answer = answer;
        this.contentImages = new ArrayList<>();
        this.answerImages = new ArrayList<>();
        this.status = "E";
        this.updateTime = System.currentTimeMillis();
    }

    public void updateStatus(String newStatus) {
        this.status = newStatus;
        this.updateTime = System.currentTimeMillis();
        // 重学/重置：旧的「提前到期」偏移不再适用，从今天按新等级正常排
        this.dueShiftDays = 0;
    }

    /** 给后台写盘用的空壳构造：绕过上面构造方法里生成 id 的格式化开销 */
    private Question() {
    }

    /** 复制一份内容一致的副本，供后台线程写盘时使用，避免和界面上的改动抢同一个对象 */
    public Question copy() {
        Question c = new Question();
        c.id = id;
        c.content = content;
        c.answer = answer;
        c.status = status;
        c.updateTime = updateTime;
        c.excluded = excluded;
        c.favorite = favorite;
        c.encounterCount = encounterCount;
        c.streak = streak;
        c.dueShiftDays = dueShiftDays;
        c.lastResult = lastResult;
        c.contentImages = contentImages == null ? null : new ArrayList<>(contentImages);
        c.answerImages = answerImages == null ? null : new ArrayList<>(answerImages);
        return c;
    }
}