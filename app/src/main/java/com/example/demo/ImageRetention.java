package com.example.demo;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 加题页与存储层的图片保留口径，纯函数，便于 JVM 单测。
 * 回答三件事：一笔操作落定后拼图产物该不该释放；当前应把哪些图登记给孤儿清理；
 * 某个路径是否仍被已知的图片引用集合占用。
 */
public final class ImageRetention {

    private ImageRetention() {
    }

    /**
     * 落定一笔操作时，拼图产物是否该释放文件。
     * 只有它已经从当前图片列表退出（通常是「撤销拼接」）才删；仍在列表说明题目要用它。
     */
    public static boolean shouldReleaseStitched(String stitched, Collection<String> currentPaths) {
        if (stitched == null || stitched.isEmpty()) return false;
        return currentPaths == null || !currentPaths.contains(stitched);
    }

    /**
     * 保留集 = 当前两组图 + 待撤销那笔里尚未落定的已删图。
     * 空串与重复项在这里一次性滤掉，避免清理逻辑拿空路径做判断。
     */
    public static List<String> retained(Collection<String> currentPaths, Collection<String> pendingRemoved) {
        Set<String> keep = new LinkedHashSet<>();
        addAll(keep, currentPaths);
        addAll(keep, pendingRemoved);
        return new ArrayList<>(keep);
    }

    /**
     * 把若干组图片路径合并成 canonical 引用集合。跨库判定按 canonical 比，
     * 避免同一文件因写法差异（斜杠/相对段）被当成两张图。
     */
    public static Set<String> canonicalRefs(Collection<? extends Collection<String>> imageGroups) {
        Set<String> refs = new LinkedHashSet<>();
        if (imageGroups == null) return refs;
        for (Collection<String> group : imageGroups) {
            if (group == null) continue;
            for (String p : group) {
                if (p == null || p.isEmpty()) continue;
                refs.add(canonicalOf(p));
            }
        }
        return refs;
    }

    /** 该路径是否落在引用集合里（两侧都按 canonical 比） */
    public static boolean isReferenced(Collection<String> refs, String path) {
        if (refs == null || refs.isEmpty() || path == null || path.isEmpty()) return false;
        return refs.contains(canonicalOf(path));
    }

    private static String canonicalOf(String path) {
        try {
            return new File(path).getCanonicalPath();
        } catch (IOException e) {
            return path;
        }
    }

    private static void addAll(Set<String> target, Collection<String> paths) {
        if (paths == null) return;
        for (String p : paths) {
            if (p == null || p.isEmpty()) continue;
            target.add(p);
        }
    }
}
