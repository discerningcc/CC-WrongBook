package com.example.demo;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 覆盖还原的纯逻辑：从备份元信息挑出可以覆盖的本机题库、算差集、判断恢复点是否还有效。
 * 不碰 Context 与文件，全部可单测。
 */
final class RestoreMatch {

    private RestoreMatch() {
    }

    /**
     * 备份同 id 视为同一题库，直接认它；否则按名称完全一致匹配（可多份，交给用户选）。
     * 列表按最近更新在前，最多 4 份——再多说明同名副本已经乱套，宁可让用户另存新题库。
     */
    static List<QuestionStorage.BankInfo> pickCandidates(List<QuestionStorage.BankInfo> banks,
                                                        String backupId, String backupName) {
        List<QuestionStorage.BankInfo> result = new ArrayList<>();
        if (banks == null) return result;
        if (backupId != null && !backupId.isEmpty()) {
            for (QuestionStorage.BankInfo b : banks) {
                if (b != null && backupId.equals(b.id)) {
                    result.add(b);
                    return result;
                }
            }
        }
        String name = backupName == null ? "" : backupName.trim();
        if (name.isEmpty()) return result;
        for (QuestionStorage.BankInfo b : banks) {
            if (b != null && b.name != null && name.equals(b.name.trim())) result.add(b);
        }
        // 新的在前：同名多份时，刚动过的那份排第一
        result.sort((a, b) -> Long.compare(b.updatedAt, a.updatedAt));
        if (result.size() > 4) return new ArrayList<>(result.subList(0, 4));
        return result;
    }

    /** 恢复点是否还有效（0 或已过期都算无效） */
    static boolean isRestoreAlive(long expireAt, long now) {
        return expireAt > now;
    }

    /** 剩余整天数：不足一天按 1 天算，避免显示“剩 0 天” */
    static int remainingDays(long expireAt, long now) {
        long ms = expireAt - now;
        if (ms <= 0) return 0;
        long days = ms / (24L * 3600 * 1000);
        if (ms % (24L * 3600 * 1000) != 0) days++;
        return (int) days;
    }

    /** a 里有、b 里没有的元素（撤销时用来找“本次导入新增的图”） */
    static List<String> difference(Collection<String> a, Collection<String> b) {
        List<String> out = new ArrayList<>();
        if (a == null || a.isEmpty()) return out;
        Set<String> other = new HashSet<>();
        if (b != null) other.addAll(b);
        for (String s : a) {
            if (s == null || s.isEmpty() || other.contains(s)) continue;
            out.add(s);
        }
        return out;
    }
}
