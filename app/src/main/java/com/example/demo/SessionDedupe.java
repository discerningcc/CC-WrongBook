package com.example.demo;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 会话状态与去重的纯逻辑（不碰磁盘、不碰 Android），便于单测。
 *
 * 两条口径：
 * · 归档是单向的：ACTIVE → ABANDONED → FINISHED 只能往前走，终态不能被一份旧的内存快照写回进行中。
 * · 同一会话 id 只该有一条记录：目录里万一留下同 id 的两个文件，取状态最靠后的那条渲染。
 */
public class SessionDedupe {

    static int rank(String status) {
        if (ReviewSession.STATUS_FINISHED.equals(status)) return 2;
        if (ReviewSession.STATUS_ABANDONED.equals(status)) return 1;
        return 0;   // ACTIVE / null / 认不出来
    }

    /** 磁盘（或写队列）里已是 diskStatus，这次要写 incoming：允许则是前进或原地，不允许是往回退 */
    public static boolean allowsWrite(String diskStatus, String incomingStatus) {
        if (diskStatus == null) return true;
        return rank(incomingStatus) >= rank(diskStatus);
    }

    /** 按 id 去重，保序；同 id 保留状态更靠后的那条 */
    public static List<ReviewSession> onePerId(List<ReviewSession> in) {
        List<ReviewSession> out = new ArrayList<>();
        if (in == null) return out;
        Map<String, Integer> at = new LinkedHashMap<>();
        for (ReviewSession s : in) {
            if (s == null || s.id == null) continue;
            Integer i = at.get(s.id);
            if (i == null) {
                at.put(s.id, out.size());
                out.add(s);
            } else if (rank(s.status) > rank(out.get(i).status)) {
                out.set(i, s);
            }
        }
        return out;
    }
}
