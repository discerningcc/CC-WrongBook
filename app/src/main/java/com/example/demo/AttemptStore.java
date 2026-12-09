package com.example.demo;

import android.content.Context;
import android.util.Log;

import com.google.gson.Gson;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 逐次作答流水：每次提交追加一行 JSON（题号 / 时间 / 结果 / 用时 / 是否重做）。
 *
 * <p>为什么不塞进题库 JSON：题库是整份快照重写，挂上每题一条条历史会把每次答题的写盘量
 * 放大一个量级；这里按题库一个 jsonl 文件、只追加一行，O(1) 且崩溃最多丢最后一行。
 *
 * <p>文件：{@code app_attempts/attempts_<bankId>.jsonl}，一行一条。
 * 读取按题过滤、按时间倒序；坏行跳过，不影响其它记录。
 * 复习会话（review_history）仍按原样保留，两者互不依赖。
 */
public final class AttemptStore {

    private static final String TAG = "AttemptStore";
    private static final String DIR = "app_attempts";
    private static final String PREFIX = "attempts_";
    private static final String SUFFIX = ".jsonl";

    /** 待写队列：按题库攒行，后台线程整批追加，避免每个字都开一次文件 */
    private static final Object LOCK = new Object();
    private static final Map<String, List<String>> pending = new LinkedHashMap<>();
    private static boolean running = false;

    private static final ExecutorService WRITER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "attempt-writer");
        t.setDaemon(true);
        return t;
    });

    /**
     * 非作答类事件：重学。写进流水只为了让作答历史反映完整的学习轨迹，
     * 不参与「上次」用时，也不计入任何作答统计。
     */
    public static final String RESULT_RESTUDY = "RESTUDY";

    /** 一条流水记录：作答一次，或一次生命周期事件（目前只有重学） */
    public static final class Attempt {
        public String qid;
        /** 事件时刻（毫秒） */
        public long t;
        /** {@link ReviewSession} 的 RESULT_* 常量，或 {@link #RESULT_RESTUDY} */
        public String r;
        /** 本题停留时长；计时关闭时为 0 */
        public long ms;
        /** 是否为答错后追加的重做副本 */
        public boolean redo = false;
    }

    private AttemptStore() {
    }

    // ==================== 写 ====================

    /** 追加一条（异步落盘，调用方不阻塞） */
    public static void append(Context context, String bankId, Attempt a) {
        if (context == null || bankId == null || a == null || a.qid == null) return;
        final Context app = context.getApplicationContext() != null
                ? context.getApplicationContext() : context;
        String line = new Gson().toJson(a);
        synchronized (LOCK) {
            List<String> list = pending.get(bankId);
            if (list == null) {
                list = new ArrayList<>();
                pending.put(bankId, list);
            }
            list.add(line);
            if (running) return;
            running = true;
        }
        WRITER.execute(() -> drain(app));
    }

    private static void drain(Context app) {
        while (true) {
            Map<String, List<String>> batch = new LinkedHashMap<>();
            synchronized (LOCK) {
                if (pending.isEmpty()) {
                    running = false;
                    return;
                }
                for (Map.Entry<String, List<String>> e : pending.entrySet()) {
                    batch.put(e.getKey(), new ArrayList<>(e.getValue()));
                }
                pending.clear();
            }
            for (Map.Entry<String, List<String>> e : batch.entrySet()) {
                writeLines(app, e.getKey(), e.getValue());
            }
        }
    }

    private static void writeLines(Context app, String bankId, List<String> lines) {
        File f = fileOf(app, bankId);
        try {
            File dir = f.getParentFile();
            if (dir != null && !dir.isDirectory() && !dir.mkdirs()) {
                Log.w(TAG, "create attempt dir failed: " + dir);
                return;
            }
            StringBuilder sb = new StringBuilder();
            for (String line : lines) sb.append(line).append('\n');
            FileOutputStream fos = new FileOutputStream(f, true);
            try {
                fos.write(sb.toString().getBytes(StandardCharsets.UTF_8));
            } finally {
                fos.close();
            }
        } catch (IOException e) {
            Log.w(TAG, "append attempts failed: " + f, e);
        }
    }

    // ==================== 读 ====================

    /** 某题的全部作答，按时间倒序（最新在前） */
    public static List<Attempt> listFor(Context context, String bankId, String qid) {
        return read(context, bankId, qid);
    }

    /** 某题库的全部作答，按时间倒序 */
    public static List<Attempt> listForBank(Context context, String bankId) {
        return read(context, bankId, null);
    }

    private static List<Attempt> read(Context context, String bankId, String qid) {
        List<Attempt> out = new ArrayList<>();
        if (context == null || bankId == null) return out;
        File f = fileOf(context, bankId);
        if (!f.exists()) return out;
        Gson gson = new Gson();
        for (String line : readLines(f)) {
            if (line.isEmpty()) continue;
            try {
                Attempt a = gson.fromJson(line, Attempt.class);
                if (a == null || a.qid == null) continue;
                if (qid != null && !qid.equals(a.qid)) continue;
                out.add(a);
            } catch (Exception ignored) {
                // 坏行（半行写入）跳过，不影响其它记录
            }
        }
        out.sort((x, y) -> Long.compare(y.t, x.t));
        return out;
    }

    private static List<String> readLines(File f) {
        List<String> lines = new ArrayList<>();
        try {
            byte[] bytes = new byte[(int) f.length()];
            java.io.FileInputStream fis = new java.io.FileInputStream(f);
            try {
                int off = 0;
                while (off < bytes.length) {
                    int n = fis.read(bytes, off, bytes.length - off);
                    if (n < 0) break;
                    off += n;
                }
            } finally {
                fis.close();
            }
            for (String line : new String(bytes, StandardCharsets.UTF_8).split("\n")) {
                String s = line.trim();
                if (!s.isEmpty()) lines.add(s);
            }
        } catch (Exception e) {
            Log.w(TAG, "read attempts failed: " + f, e);
        }
        return lines;
    }

    // ==================== 生命周期 ====================

    /** 删除题库：流水与题库一起删，避免删库后还留一份孤立的作答历史 */
    public static void deleteBank(Context context, String bankId) {
        if (context == null || bankId == null) return;
        synchronized (LOCK) {
            pending.remove(bankId);
        }
        File f = fileOf(context, bankId);
        if (f.exists() && !f.delete()) f.deleteOnExit();
    }

    /**
     * 从历史复习会话回填流水（一次性迁移用）：只补回答过的条目，
     * 斩题不写（那是退出动作，不是作答结果），与现行口径一致。
     *
     * @return 实际写入的条数
     */
    public static int backfill(Context context, List<ReviewSession> sessions) {
        if (context == null || sessions == null) return 0;
        int n = 0;
        for (ReviewSession s : sessions) {
            if (s == null || s.bankId == null || s.items == null) continue;
            for (ReviewSession.Item it : s.items) {
                if (it == null || it.questionId == null || it.answeredAt <= 0) continue;
                if (it.result == null || ReviewSession.RESULT_EXCLUDED.equals(it.result)) continue;
                Attempt a = new Attempt();
                a.qid = it.questionId;
                a.t = it.answeredAt;
                a.r = it.result;
                a.ms = it.dwellMs;
                a.redo = it.redo;
                append(context, s.bankId, a);
                n++;
            }
        }
        flush();
        return n;
    }

    /** 等待排队中的流水写完（测试与退出前用） */
    public static void flush() {
        synchronized (LOCK) {
            if (!running && pending.isEmpty()) return;
        }
        final java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        WRITER.execute(done::countDown);
        try {
            done.await(3, java.util.concurrent.TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // ==================== 备份包 ====================

    /**
     * 导出成 jsonl 文本：只保留 qid 在 allowed 里的行（null = 全留），按时间正序。
     *
     * <p>导出与导入共用同一套序列化口径，字段不会多也不会少；已删题的历史不跟着走。
     */
    public static String exportJson(Context context, String bankId, java.util.Set<String> allowedQids) {
        if (context == null || bankId == null) return "";
        List<Attempt> kept = parseText(
                String.join("\n", readLines(fileOf(context, bankId))), allowedQids);
        if (kept.isEmpty()) return "";
        Gson gson = new Gson();
        StringBuilder sb = new StringBuilder();
        for (Attempt a : kept) sb.append(gson.toJson(a)).append('\n');
        return sb.toString();
    }

    /** 包内合法的流水条数（不做题号过滤），用于导入摘要展示 */
    public static int countOf(String text) {
        return parseText(text, null).size();
    }

    /**
     * 用给定文本整份替换该库流水：只留 allowed 里的题，按「题号+时刻+结果+用时」去重。
     * 导入还原与撤销回滚都走这里。
     *
     * @return 实际写入条数；写盘失败返回 0
     */
    public static int replaceWith(Context context, String bankId, String text,
                                  java.util.Set<String> allowedQids) {
        if (context == null || bankId == null) return 0;
        flush();   // 排队中的旧行先落盘，否则替换完又会被追加进来
        synchronized (LOCK) {
            pending.remove(bankId);
        }
        List<Attempt> list = parseText(text, allowedQids);
        LinkedHashMap<String, Attempt> uniq = new LinkedHashMap<>();
        for (Attempt a : list) uniq.putIfAbsent(keyOf(a), a);
        List<Attempt> out = new ArrayList<>(uniq.values());
        out.sort((x, y) -> Long.compare(x.t, y.t));
        Gson gson = new Gson();
        StringBuilder sb = new StringBuilder();
        for (Attempt a : out) sb.append(gson.toJson(a)).append('\n');

        File f = fileOf(context, bankId);
        File dir = f.getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs()) {
            Log.w(TAG, "create attempt dir failed: " + dir);
            return 0;
        }
        File tmp = new File(dir, f.getName() + ".tmp");
        try {
            FileOutputStream fos = new FileOutputStream(tmp, false);
            try {
                fos.write(sb.toString().getBytes(StandardCharsets.UTF_8));
            } finally {
                fos.close();
            }
            if (!tmp.renameTo(f)) throw new IOException("rename failed");
        } catch (IOException e) {
            tmp.delete();
            Log.w(TAG, "replace attempts failed: " + f, e);
            return 0;
        }
        return out.size();
    }

    /** 解析 jsonl 文本：坏行跳过，只留题号/时刻/结果齐的；allowed 非空时按题过滤 */
    static List<Attempt> parseText(String text, java.util.Set<String> allowedQids) {
        List<Attempt> out = new ArrayList<>();
        if (text == null || text.isEmpty()) return out;
        Gson gson = new Gson();
        for (String line : text.split("\n")) {
            String s = line.trim();
            if (s.isEmpty()) continue;
            try {
                Attempt a = gson.fromJson(s, Attempt.class);
                if (a == null || a.qid == null || a.qid.isEmpty()) continue;
                if (a.t <= 0 || a.r == null || a.r.isEmpty()) continue;
                if (allowedQids != null && !allowedQids.contains(a.qid)) continue;
                out.add(a);
            } catch (Exception ignored) {
                // 坏行跳过，不影响其它记录
            }
        }
        out.sort((x, y) -> Long.compare(x.t, y.t));
        return out;
    }

    private static String keyOf(Attempt a) {
        return a.qid + "|" + a.t + "|" + a.r + "|" + a.ms;
    }

    // ==================== 展示口径 ====================

    /** 结果常量 → 界面文案；null / 未知值按「首次复习」 */
    public static String label(String result) {
        if (result == null) return "首次复习";
        switch (result) {
            case ReviewSession.RESULT_KNOW: return "记得";
            case ReviewSession.RESULT_VAGUE: return "模糊";
            case ReviewSession.RESULT_FORGET: return "不会";
            case ReviewSession.RESULT_SKIP: return "跳过";
            case ReviewSession.RESULT_EXCLUDED: return "斩题";
            case RESULT_RESTUDY: return "重学";
            default: return "首次复习";
        }
    }

    /** 是否为一次作答；重学这类生命周期事件返回 false（旧记录缺 r 时按作答处理） */
    public static boolean isAnswer(String result) {
        return !RESULT_RESTUDY.equals(result);
    }

    /**
     * 题号 → 最近一条「作答」。输入须为时间倒序（{@link #listForBank} 的返回），
     * 重学记录跳过，否则「上次」的用时会被一条重学挡掉。
     */
    public static Map<String, Attempt> indexAnswers(List<Attempt> attempts) {
        Map<String, Attempt> map = new LinkedHashMap<>();
        if (attempts == null) return map;
        for (Attempt a : attempts) {
            if (a == null || a.qid == null || !isAnswer(a.r)) continue;
            if (!map.containsKey(a.qid)) map.put(a.qid, a);
        }
        return map;
    }

    /** 作答时刻：MM-dd HH:mm */
    public static String formatTime(long ts) {
        return new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(new Date(ts));
    }

    /**
     * 「上次」整行文案：结果必出，用时仅在 &gt; 0 时追加。
     *
     * <p>计时关闭时 dwellMs 按 0 落盘，这里就不写「用时」——不然整行变成「上次：记得 · 用时 —」，
     * 既没信息量又占地方。
     */
    public static String lastAnswerLine(String result, long ms) {
        String text = "上次：" + label(result);
        if (ms > 0) text += " · 用时 " + formatMs(ms);
        return text;
    }

    /** 用时文案：0（计时关闭 / 旧记录）显示「—」；不足 1 分钟只到秒；超过 1 小时显示时分 */
    public static String formatMs(long ms) {
        if (ms <= 0) return "—";
        long sec = Math.max(1, ms / 1000);
        if (sec < 60) return sec + "秒";
        long min = sec / 60;
        if (min < 60) {
            long rest = sec % 60;
            return rest == 0 ? min + "分" : min + "分" + rest + "秒";
        }
        long hour = min / 60;
        long restMin = min % 60;
        return restMin == 0 ? hour + "小时" : hour + "小时" + restMin + "分";
    }

    // ==================== 内部 ====================

    private static File fileOf(Context context, String bankId) {
        return new File(new File(context.getFilesDir(), DIR), PREFIX + safe(bankId) + SUFFIX);
    }

    private static String safe(String bankId) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < bankId.length(); i++) {
            char c = bankId.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '-' || c == '_';
            sb.append(ok ? c : '_');
        }
        return sb.toString();
    }
}
