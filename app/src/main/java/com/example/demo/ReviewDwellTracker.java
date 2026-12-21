package com.example.demo;

import java.util.HashMap;
import java.util.Map;

/**
 * 本题停留计时：按「计时键」归属，不按下标。
 *
 * <p>同一道题反复进入（菜单「上一题」退回、旋转重建、从题目管理页返回、重做跳过）
 * 都只是开一个新段，之前累计保留；只有会话整体切换才 {@link #clear()}。
 *
 * <p>计时键默认就是题目 id；同一道题的「不会 → 重做副本」是第二遍独立作答，
 * 用 {@link #keyOf(String, boolean)} 加后缀单独记，否则副本一进来就带着首遍的累计，
 * 显示、超时标红与流水的「重做用时」全被首遍污染。纯运算类，不碰 Android，方便 JVM 单测。</p>
 */
public final class ReviewDwellTracker {

    /** 重做副本的计时键后缀 */
    public static final String REDO_SUFFIX = "#2";

    /**
     * 由题目 id 与「是否重做副本」得到计时键：原题沿用 id（兼容旧会话的 dwellMap），副本加后缀。
     * 每题最多一份副本（{@link ReviewSession#REDO_CAP}），所以两种键不会撞。
     */
    public static String keyOf(String questionId, boolean redo) {
        if (questionId == null) return null;
        return redo ? questionId + REDO_SUFFIX : questionId;
    }

    /** 各题已结算的累计毫秒 */
    private final Map<String, Long> bases = new HashMap<>();
    /** 当前段起点（调用方传 elapsedRealtime 口径）；-1 表示冻结 */
    private long segStart = -1;
    /** 当前段算在哪道题头上；null 表示还没进入任何题 */
    private String qid;

    /** 进入某道题：先结算上一段，再切归属。同题只换段起点，不同题从该题原有累计起 */
    public void begin(String questionId, long now, boolean paused) {
        settle(now);
        qid = questionId;
        segStart = paused || questionId == null ? -1 : now;
    }

    /** 当前题累计毫秒；冻结时只返回已结算部分 */
    public long now(long now) {
        long base = qid == null ? 0 : baseOf(qid);
        return base + (segStart >= 0 ? Math.max(0, now - segStart) : 0);
    }

    /**
     * 把一段不足 30 分钟的外出空档补进指定题的累计（离开管理页、切后台这类短离开）。
     * 只改累计，不动当前段起点；空档归属离开时那道题，即便回来时已换题。
     */
    public void credit(String questionId, long ms) {
        if (questionId == null || questionId.isEmpty() || ms <= 0) return;
        bases.put(questionId, baseOf(questionId) + ms);
    }

    /**
     * 长按重置：把某道题的累计清零，之后从 0 重新计。
     * 正在计时就换段起点到 {@code now}，冻结态保持冻结；别的题一概不动。
     */
    public void reset(String questionId, long now) {
        if (questionId == null || questionId.isEmpty()) return;
        bases.remove(questionId);
        if (qid != null && qid.equals(questionId) && segStart >= 0) {
            segStart = now;
        }
    }

    /** 把当前段结算进累计并冻结；重复调用幂等 */
    public void settle(long now) {
        if (segStart >= 0 && qid != null) {
            bases.put(qid, baseOf(qid) + Math.max(0, now - segStart));
        }
        segStart = -1;
    }

    /** 继续走秒；没有归属题时忽略 */
    public void resume(long now) {
        if (qid != null) segStart = now;
    }

    /** 暂停：冻结当前段，不清零 */
    public void pause(long now) {
        settle(now);
    }

    public String currentQuestionId() {
        return qid;
    }

    /** 会话整体切换（新一轮、换题库、继续多做）时清空全部累计；同一会话退出重进走 restore 接回 */
    public void clear() {
        bases.clear();
        qid = null;
        segStart = -1;
    }

    /** 旋转重建用：只存已结算部分，当前段在 onPause 时已结算过 */
    public String serialize() {
        if (bases.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Long> e : bases.entrySet()) {
            String id = e.getKey();
            if (id == null || id.isEmpty() || e.getValue() == null || e.getValue() <= 0) continue;
            if (sb.length() > 0) sb.append(';');
            sb.append(id).append('=').append(e.getValue());
        }
        return sb.toString();
    }

    /** 恢复 serialize() 的产物；格式不对的片段直接跳过，不影响其余题 */    public void restore(String raw) {
        bases.clear();
        qid = null;
        segStart = -1;
        if (raw == null || raw.isEmpty()) return;
        for (String part : raw.split(";")) {
            int eq = part.lastIndexOf('=');
            if (eq <= 0 || eq == part.length() - 1) continue;
            String id = part.substring(0, eq);
            if (id.isEmpty()) continue;
            try {
                long ms = Long.parseLong(part.substring(eq + 1));
                if (ms > 0) bases.put(id, ms);
            } catch (NumberFormatException ignored) {
                // 坏片段丢弃
            }
        }
    }

    /**
     * 会话落盘用：连当前没结算的这一段一起算进来，输出与 {@link #serialize()} 同格式。
     * 只读快照，不改内部状态——保存后界面仍继续走秒。
     */
    public String snapshot(long now) {
        Map<String, Long> all = new HashMap<>(bases);
        if (segStart >= 0 && qid != null) {
            all.put(qid, baseOf(qid) + Math.max(0, now - segStart));
        }
        if (all.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Long> e : all.entrySet()) {
            String id = e.getKey();
            if (id == null || id.isEmpty() || e.getValue() == null || e.getValue() <= 0) continue;
            if (sb.length() > 0) sb.append(';');
            sb.append(id).append('=').append(e.getValue());
        }
        return sb.toString();
    }

    private long baseOf(String id) {
        Long v = bases.get(id);
        return v == null ? 0 : v;
    }
}
