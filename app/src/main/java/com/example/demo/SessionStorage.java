package com.example.demo;

import android.content.Context;
import android.util.Log;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.lang.reflect.Type;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * 复习会话存储：review_history/ 目录下一条会话一个 JSON 文件，
 * 文件名是「<开始时间>_<状态>_<题库id>_<会话id>.json」。
 * 一条一文件的好处：答题时只重写当前这一条（约 20 KB），历史记录一个字节都不碰；
 * 时间/状态/题库写在文件名里，找「没做完的那一条」或「某题库最近几条」只看目录项，
 * 只解析真正需要的那一份正文。写入先写 .tmp 再改名，崩在中间旧文件仍完好。
 * 每个题库最多保留「复习记录上限」条已归档记录（设置里可调，默认 500），未完成（ACTIVE）的会话不会被裁掉。
 * 旧版文件名只有会话 id，首次启动会自动改名成新格式；更早的单文件 sessions.json 会拆成一条一文件并留 .bak。
 */
public class SessionStorage {

    private static final String TAG = "SessionStorage";
    private static final String DIR_NAME = "review_history";
    private static final String LEGACY_FILE = "sessions.json";
    private static final String LEGACY_BACKUP = "sessions.json.bak";
    private static final int SNAPSHOT_LEN = 60;

    /** 写队列：会话 id → 该会话最新一份 JSON；同一会话多次保存只留最后一份，不堆叠 */
    private static final Map<String, PendingWrite> pendingWrites = new LinkedHashMap<>();
    private static final Object WRITE_LOCK = new Object();
    private static boolean writeRunning = false;
    private static int flushSeq = 0;

    /** 写队列里的 flush 标记项 key：真实会话 id 都是 yyyyMMdd_HHmmss_xxx，不会撞上 */
    private static final String FLUSH_KEY = "__flush";

    /**
     * 数据版本号：只要有会话落盘或被删除就 +1。
     * 列表页记住自己读到的是哪一版，onResume 时版本没变就不必重建视图。
     */
    private static final java.util.concurrent.atomic.AtomicLong VERSION =
            new java.util.concurrent.atomic.AtomicLong(1);

    public static long version() {
        return VERSION.get();
    }

    private static final ExecutorService WRITER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "session-writer");
        t.setPriority(Thread.MIN_PRIORITY + 1);   // 别和界面抢 CPU
        return t;
    });

    /** 一次待落盘的会话快照：json 已在调用线程序列化好，write 线程只管写盘 */
    private static final class PendingWrite {
        final String id;
        final long startTime;
        final String status;
        final String json;
        final boolean trim;       // 会话已结束，写完顺手裁剪该题库的超量记录
        final String bankId;
        final CountDownLatch latch;   // 仅 flush 标记项使用：写到这里代表前面的都落盘了

        PendingWrite(String id, long startTime, String status, String json, boolean trim,
                     String bankId, CountDownLatch latch) {
            this.id = id;
            this.startTime = startTime;
            this.status = status;
            this.json = json;
            this.trim = trim;
            this.bankId = bankId;
            this.latch = latch;
        }
    }

    // ==================== 读写 ====================

    /**
     * 已解析会话的进程内缓存：目录里一条会话一个 JSON，进一次记录页要读上百个文件并反射解析，
     * 每次重来一遍太浪费。缓存跟着版本号走——任何保存/删除都会让 VERSION 自增，下一次读取自动失效。
     */
    private static List<ReviewSession> cacheAll;
    private static long cacheVersion = -1;
    private static final Object CACHE_LOCK = new Object();

    public static List<ReviewSession> loadAll(Context context) {
        synchronized (CACHE_LOCK) {
            if (cacheAll != null && cacheVersion == VERSION.get()) {
                // 返回副本：调用方可能要自己排序/增删，别动到缓存本身
                return new ArrayList<>(cacheAll);
            }
        }
        // 先记版本再扫目录：扫描期间若有写入落地，VERSION 会变，这份结果就不能进缓存
        long versionBefore = VERSION.get();
        migrateLegacy(context);
        migrateNames(context);
        List<ReviewSession> raw = new ArrayList<>();
        File[] files = dir(context).listFiles();
        if (files == null) return raw;
        Gson gson = new Gson();
        for (File f : files) {
            if (!f.getName().endsWith(".json")) continue;
            if (LEGACY_FILE.equals(f.getName())) continue;   // 旧版单文件不当成一条会话
            try {
                ReviewSession s = gson.fromJson(readFile(f), ReviewSession.class);
                if (s == null || s.id == null) continue;
                if (s.items == null) s.items = new ArrayList<>();
                raw.add(s);
            } catch (Exception e) {
                // 单个文件坏了只丢这一条，不影响其他记录
                Log.w(TAG, "skip corrupt session file: " + f.getName(), e);
            }
        }
        // 同 id 只留一条（取状态最靠后的）：万一目录里残留了同 id 的两个文件，页面上也不会出现两条
        List<ReviewSession> list = SessionDedupe.onePerId(raw);
        synchronized (CACHE_LOCK) {
            if (VERSION.get() == versionBefore) {
                cacheAll = list;
                cacheVersion = versionBefore;
            }
        }
        return new ArrayList<>(list);
    }

    /**
     * 会话当前状态：写队列里还没落盘的那份优先，其次是磁盘文件名里的状态；都没有返回 null。
     * 与 exists() 同口径地认「还在队列里」的会话，免得同一轮被判成两条。
     */
    public static String statusOf(Context context, String sessionId) {
        if (sessionId == null) return null;
        synchronized (WRITE_LOCK) {
            PendingWrite w = pendingWrites.get(safeId(sessionId));
            if (w != null) return w.status;
        }
        File f = findFile(context, sessionId);
        NameMeta m = f == null ? null : parseName(f.getName());
        return m == null ? null : m.status;
    }

    /** 保存单个会话：只写它自己的那个文件（序列化在当前线程，写盘交给后台队列） */
    public static void save(Context context, ReviewSession session) {
        save(context, session, false);
    }

    /**
     * 完成屏上「重做跳过的题」会把同一条会话从已归档拉回进行中。
     * 这是全局唯一允许往回写的入口，必须由调用方明确声明，别处一律按单向归档处理。
     */
    public static void saveReopen(Context context, ReviewSession session) {
        save(context, session, true);
    }

    private static void save(Context context, ReviewSession session, boolean reopen) {
        if (session == null || session.id == null) return;
        migrateLegacy(context);
        migrateNames(context);   // 老文件名先改掉，否则同一会话会以新旧两个名字各存一份
        Context app = appOf(context);
        String incoming = session.status == null ? ReviewSession.STATUS_ACTIVE : session.status;
        // 归档是单向的：磁盘或写队列里这条已经是终态，一份进行中的旧内存副本不得把它写回去，
        // 否则复习记录里会冒出一条「未完成 · 可继续」的幽灵记录
        if (!reopen && !allowsWrite(app, session.id, incoming)) {
            Log.w(TAG, "drop stale write: id=" + session.id + " status=" + incoming);
            return;
        }
        // 结束（归档/完成）时才可能超出上限，标记写完顺手裁剪一次
        boolean trim = !ReviewSession.STATUS_ACTIVE.equals(session.status);
        requestWrite(app, session, new Gson().toJson(session), trim);
    }

    /** 这次写入会不会把已经归档的会话倒回进行中（队列里更晚的那份也算） */
    private static boolean allowsWrite(Context context, String sessionId, String incomingStatus) {
        synchronized (WRITE_LOCK) {
            PendingWrite w = pendingWrites.get(safeId(sessionId));
            if (w != null && !SessionDedupe.allowsWrite(w.status, incomingStatus)) return false;
        }
        File f = findFile(context, sessionId);
        NameMeta m = f == null ? null : parseName(f.getName());
        return m == null || SessionDedupe.allowsWrite(m.status, incomingStatus);
    }

    public static void remove(Context context, String sessionId) {
        if (sessionId == null) return;
        flush(context);                       // 先把队列排空，否则删完又会被旧快照写回
        synchronized (WRITE_LOCK) {
            pendingWrites.remove(safeId(sessionId));
        }
        File f = findFile(context, sessionId);
        if (f != null && f.exists() && !f.delete()) {
            f.deleteOnExit();
        }
        VERSION.incrementAndGet();
    }

    /** 记录文件是否仍在磁盘上：用于发现外部删除后，避免把内存里的会话副本又写回复活 */
    public static boolean exists(Context context, String sessionId) {
        if (sessionId == null) return false;
        synchronized (WRITE_LOCK) {
            if (pendingWrites.containsKey(safeId(sessionId))) return true;   // 还在队列里也算存在
        }
        return findFile(context, sessionId) != null;
    }

    // ==================== 查询 ====================

    /**
     * 启动时在后台线程跑一次：老单文件拆成一条一文件 + 老文件名改成带元信息的新名字。
     * 两个迁移都只读目录项，没有老数据时立刻返回，放在后台不会拖慢启动。
     */
    public static void prepare(Context context) {
        migrateLegacy(context);
        migrateNames(context);
    }

    /** 指定题库下未完成的会话（最近一次） */
    public static ReviewSession getActive(Context context, String bankId) {
        return findLatest(context, bankId, ReviewSession.STATUS_ACTIVE);
    }

    /** 按会话 id 精确取一条（不限状态）：复习完成页旋转重建后靠它把终局会话接回来 */
    public static ReviewSession getById(Context context, String sessionId) {
        if (sessionId == null) return null;
        for (ReviewSession s : loadAll(context)) {
            if (sessionId.equals(s.id)) return s;
        }
        return null;
    }

    /** 指定题库下最近一次会话（不限状态），bankId 传 null 表示全部题库 */
    public static ReviewSession getLatest(Context context, String bankId) {
        return findLatest(context, bankId, null);
    }

    /**
     * 先按文件名筛状态/题库、挑出 startTime 最大的一条，只解析这一条。
     * 目录里若还留着解析不出名字的老文件，退回全量解析，宁可慢一点也不能漏掉记录。
     */
    private static ReviewSession findLatest(Context context, String bankId, String status) {
        migrateLegacy(context);
        migrateNames(context);
        File[] files = dir(context).listFiles();
        if (files == null) return null;
        String wantBank = bankId == null ? null : safeId(bankId);
        File newest = null;
        long newestTime = Long.MIN_VALUE;
        boolean sawLegacyName = false;
        for (File f : files) {
            String name = f.getName();
            if (!name.endsWith(".json") || LEGACY_FILE.equals(name)) continue;
            NameMeta m = parseName(name);
            if (m == null) {
                sawLegacyName = true;
                continue;
            }
            if (status != null && !safeId(status).equals(m.status)) continue;
            if (wantBank != null && !wantBank.equals(m.bankId)) continue;
            if (m.startTime > newestTime) {
                newestTime = m.startTime;
                newest = f;
            }
        }
        if (sawLegacyName) return findLatestSlow(context, bankId, status);
        if (newest == null) return null;
        try {
            ReviewSession s = new Gson().fromJson(readFile(newest), ReviewSession.class);
            if (s != null && s.items == null) s.items = new ArrayList<>();
            return s;
        } catch (Exception e) {
            Log.w(TAG, "read session failed: " + newest.getName(), e);
            return null;
        }
    }

    /** 兜底：目录里混着读不出名字的文件时，把全部正文解析一遍再挑 */
    private static ReviewSession findLatestSlow(Context context, String bankId, String status) {
        ReviewSession latest = null;
        for (ReviewSession s : loadAll(context)) {
            if (status != null && !status.equals(s.status)) continue;
            if (bankId != null && !bankId.equals(s.bankId)) continue;
            if (latest == null || s.startTime > latest.startTime) latest = s;
        }
        return latest;
    }

    // ==================== 创建与归档 ====================

    /** 用当前待复习题目生成一个新会话，并把题目顺序固定下来 */
    public static ReviewSession create(Context context, String bankId, String bankName,
                                       List<Question> questions) {
        ReviewSession s = new ReviewSession();
        s.id = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.CHINA).format(new Date())
                + "_" + (int) (Math.random() * 900 + 100);
        s.bankId = bankId;
        s.bankName = bankName;
        s.startTime = System.currentTimeMillis();
        s.endTime = 0;
        s.currentIndex = 0;
        s.answerShown = false;
        s.status = ReviewSession.STATUS_ACTIVE;
        s.items = new ArrayList<>();
        if (questions != null) {
            for (Question q : questions) {
                ReviewSession.Item it = new ReviewSession.Item();
                it.questionId = q.id;
                it.contentSnapshot = snapshot(q.content);
                it.hadImages = q.contentImages != null && !q.contentImages.isEmpty();
                s.items.add(it);
            }
        }
        s.originalCount = s.items.size();
        // 新会话当场同步落盘：进复习时靠目录判断「有没有没做完的一轮」，
        // 若这里交给后台写，落盘前那几十毫秒里再进一次复习就会判成「没有」，
        // 用同一批到期题再建一个会话——一个做完了，另一个永远停在未作答的「可继续」。
        // 一条会话 JSON 只有几 KB，同步写一次代价可忽略。
        Context app = appOf(context);
        File target = fileOf(context, s);
        deleteSameId(app, s.id, target);
        writeAtomic(target, new Gson().toJson(s));
        VERSION.incrementAndGet();
        return s;
    }

    /**
     * 导出用的副本：进行中的会话按“中断”进包，不影响本机那条仍在进行的记录。
     * 副本独立（Gson 深拷贝），endTime 缺失时补最后一次作答时间，壳子没有再退回开始时间。
     */
    public static ReviewSession exportCopy(ReviewSession s) {
        if (s == null) return null;
        Gson gson = new Gson();
        ReviewSession copy = gson.fromJson(gson.toJson(s), ReviewSession.class);
        if (copy == null) return null;
        copy.status = ReviewSession.STATUS_ABANDONED;
        if (copy.items == null) copy.items = new ArrayList<>();
        if (copy.endTime <= 0) {
            long last = copy.lastAnsweredAt();
            copy.endTime = last > 0 ? last : s.startTime;
        }
        return copy;
    }

    /** 归档会话：补结束时间后落盘 */
    public static void archive(Context context, ReviewSession s, String status) {
        if (s == null) return;
        s.status = status;
        if (s.endTime <= 0) {
            long last = s.lastAnsweredAt();
            s.endTime = last > 0 ? last : System.currentTimeMillis();
        }
        save(context, s);
    }

    // ==================== 工具方法 ====================

    /** 两个时间是否在同一个自然日 */
    public static boolean isSameDay(long a, long b) {
        return dayStart(a) == dayStart(b);
    }

    /** 某个时间戳所在自然日的 0 点 */
    public static long dayStart(long ts) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ts);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    /** 时分，如 14:20 */
    public static String formatTime(long ts) {
        return new SimpleDateFormat("HH:mm", Locale.CHINA).format(new Date(ts));
    }

    /** 时长格式化：不足 1 小时 mm:ss，超 1 小时 h:mm:ss；负数按 0 处理 */
    public static String formatDuration(long ms) {
        long sec = Math.max(0, ms / 1000);
        long h = sec / 3600;
        long m = (sec % 3600) / 60;
        long s = sec % 60;
        if (h > 0) return h + ":" + String.format("%02d:%02d", m, s);
        return String.format("%02d:%02d", m, s);
    }

    /** 日期分组标题：今天 / 昨天 / 11月3日 / 2025年11月3日 */
    public static String formatDateHeader(long ts) {
        long today = dayStart(System.currentTimeMillis());
        long day = dayStart(ts);
        long oneDay = 24L * 60 * 60 * 1000;
        if (day == today) return "今天";
        if (day == today - oneDay) return "昨天";
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ts);
        String md = (c.get(Calendar.MONTH) + 1) + "月" + c.get(Calendar.DAY_OF_MONTH) + "日";
        if (c.get(Calendar.YEAR) == Calendar.getInstance().get(Calendar.YEAR)) return md;
        return c.get(Calendar.YEAR) + "年" + md;
    }

    /** 题目内容快照：压成单行并截断 */
    public static String snapshot(String content) {
        if (content == null) return "";
        String oneLine = content.replace("\n", " ").replace("\r", " ").trim();
        if (oneLine.length() <= SNAPSHOT_LEN) return oneLine;
        return oneLine.substring(0, SNAPSHOT_LEN) + "…";
    }

    // ==================== 内部实现 ====================

    /**
     * 裁剪：只针对某一个题库，保留最近「复习记录上限」条已结束会话，多余的删文件。
     * ACTIVE（正在做的那一轮）永远不参与裁剪，也不会被删。
     * 只在会话结束时、导入完成后、或设置里调低上限时调用。
     */
    private static void trimBank(Context context, String bankId) {
        migrateNames(context);
        File[] files = dir(context).listFiles();
        if (files == null) return;
        String wantBank = bankId == null ? null : safeId(bankId);
        final List<File> archived = new ArrayList<>();
        for (File f : files) {
            NameMeta m = parseName(f.getName());
            if (m == null) continue;
            if (ReviewSession.STATUS_ACTIVE.equals(m.status)) continue;   // 正在做的那一轮永不参与
            boolean sameBank = wantBank == null ? m.bankId == null : wantBank.equals(m.bankId);
            if (sameBank) archived.add(f);
        }
        List<File> victims = pickOverflow(archived, capFor(context));
        int removed = deleteFiles(victims);
        // 内存缓存里还留着刚删的这几条，必须让版本号往前走，下一次读取才会重建
        if (removed > 0) VERSION.incrementAndGet();
    }

    /**
     * 立即按当前上限裁剪某个题库，返回删掉的条数（导入完成、切换/覆盖题库后用）。
     * 与写线程里的 {@link #trimBank} 同一套判定，只是把结果交回给调用方做提示。
     */
    public static int trimBankNow(Context context, String bankId) {
        migrateNames(context);
        File[] files = dir(context).listFiles();
        if (files == null) return 0;
        String wantBank = bankId == null ? null : safeId(bankId);
        List<File> archived = new ArrayList<>();
        for (File f : files) {
            NameMeta m = parseName(f.getName());
            if (m == null || ReviewSession.STATUS_ACTIVE.equals(m.status)) continue;
            boolean sameBank = wantBank == null ? m.bankId == null : wantBank.equals(m.bankId);
            if (sameBank) archived.add(f);
        }
        int removed = trimArchived(context, archived);
        if (removed > 0) VERSION.incrementAndGet();
        return removed;
    }

    /**
     * 按当前上限裁剪所有题库，返回总共删掉的条数。
     * 设置里把上限调低后调用一次即可，不必挨个题库点进去。
     */
    public static int trimAll(Context context) {
        migrateNames(context);
        File[] files = dir(context).listFiles();
        if (files == null) return 0;
        Map<String, List<File>> byBank = new LinkedHashMap<>();
        for (File f : files) {
            NameMeta m = parseName(f.getName());
            if (m == null || ReviewSession.STATUS_ACTIVE.equals(m.status)) continue;
            String key = m.bankId == null ? "" : m.bankId;
            List<File> group = byBank.get(key);
            if (group == null) {
                group = new ArrayList<>();
                byBank.put(key, group);
            }
            group.add(f);
        }
        int removed = 0;
        for (List<File> group : byBank.values()) removed += trimArchived(context, group);
        if (removed > 0) VERSION.incrementAndGet();
        return removed;
    }

    /**
     * 预演：按给定上限裁一遍会删掉多少条，只数不删（设置弹窗里的红字提示用）。
     */
    public static int countOverCap(Context context, int cap) {
        return overCap(archivedCountByBank(context), cap);
    }

    /** 各题库当前已归档会话条数（键为空串表示没有归属题库）；拖滑杆时反复预演用，避免每帧扫目录 */
    public static Map<String, Integer> archivedCountByBank(Context context) {
        Map<String, Integer> out = new LinkedHashMap<>();
        File[] files = dir(context).listFiles();
        if (files == null) return out;
        for (File f : files) {
            NameMeta m = parseName(f.getName());
            if (m == null || ReviewSession.STATUS_ACTIVE.equals(m.status)) continue;
            String key = m.bankId == null ? "" : m.bankId;
            Integer old = out.get(key);
            out.put(key, old == null ? 1 : old + 1);
        }
        return out;
    }

    /** 纯计数：按 cap 裁这批题库一共会删几条 */
    static int overCap(Map<String, Integer> countByBank, int cap) {
        int over = 0;
        for (Integer total : countByBank.values()) over += overflowCount(total, cap);
        return over;
    }

    /** 纯计数：某个题库已有 total 条归档会话时，按 cap 该删几条 */
    static int overflowCount(int total, int cap) {
        int safeCap = cap < 1 ? 1 : cap;
        return Math.max(0, total - safeCap);
    }

    /** 按当前上限裁一个题库的归档文件，返回删掉的条数 */
    private static int trimArchived(Context context, List<File> archived) {
        return deleteFiles(pickOverflow(archived, capFor(context)));
    }

    /** 从该题库的归档文件里挑出超出上限的那些（按开始时间倒排后，排在 cap 之后的） */
    private static List<File> pickOverflow(List<File> archived, int cap) {
        List<File> victims = new ArrayList<>();
        if (archived.size() <= cap) return victims;
        Collections.sort(archived, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return Long.compare(parseName(b.getName()).startTime, parseName(a.getName()).startTime);
            }
        });
        for (int i = cap; i < archived.size(); i++) victims.add(archived.get(i));
        return victims;
    }

    private static int deleteFiles(List<File> victims) {
        int removed = 0;
        for (File f : victims) {
            if (f.exists() && f.delete()) removed++;
            else if (f.exists()) f.deleteOnExit();
        }
        return removed;
    }

    /** 当前生效的上限：用户可在设置里调，默认 500 */
    private static int capFor(Context context) {
        return SettingsActivity.getHistoryCap(appOf(context));
    }

    /** 旧版单文件 sessions.json → 拆成一条一个文件，原文件改名成 sessions.json.bak 留底 */
    private static void migrateLegacy(Context context) {
        File legacy = new File(dir(context), LEGACY_FILE);
        if (!legacy.exists()) return;
        try {
            Type type = new TypeToken<List<ReviewSession>>() {}.getType();
            List<ReviewSession> list = new Gson().fromJson(readFile(legacy), type);
            if (list != null) {
                Gson gson = new Gson();
                for (ReviewSession s : list) {
                    if (s == null || s.id == null) continue;
                    File target = fileOf(context, s);
                    if (target.exists()) continue;   // 已经拆出来了就跳过
                    writeAtomic(target, gson.toJson(s));
                }
            }
        } catch (Exception e) {
            // 迁移中途出错：保留 sessions.json 不动，下次启动再试，避免两头都丢
            Log.w(TAG, "legacy session migration failed, retry next launch", e);
            return;
        }
        File bak = new File(dir(context), LEGACY_BACKUP);
        if (bak.exists() && !bak.delete()) {
            // 旧的备份删不掉也不影响，改名时会被覆盖
        }
        if (!legacy.renameTo(bak)) {
            // 改名失败（极少见）：原文件保留，loadAll 会跳过它，不影响已拆出的记录
        }
    }

    /** 会话 id 里的非法字符统一替换成下划线，保证文件名安全 */
    private static String safeId(String id) {
        return id.replaceAll("[^A-Za-z0-9_\\-]", "_");
    }

    /** 导出到备份包时用的文件名片段（与磁盘文件名同口径） */
    public static String safeFileId(String id) {
        return id == null ? "" : safeId(id);
    }

    private static Context appOf(Context context) {
        Context app = context.getApplicationContext();
        return app != null ? app : context;
    }

    // ==================== 后台写队列 ====================

    /** 只把最新一份快照塞进队列并唤醒写线程：写线程忙时不会叠加多个任务 */
    private static void requestWrite(Context app, ReviewSession session, String json, boolean trim) {
        String id = safeId(session.id);
        String status = session.status == null ? ReviewSession.STATUS_ACTIVE : session.status;
        VERSION.incrementAndGet();
        synchronized (WRITE_LOCK) {
            pendingWrites.put(id, new PendingWrite(id, session.startTime, safeId(status),
                    json, trim, session.bankId, null));
            if (writeRunning) return;
            writeRunning = true;
        }
        WRITER.execute(() -> drainWrites(app));
    }

    /** 写线程主体：一直取队列里最早的一条写盘，直到排空才退出 */
    private static void drainWrites(Context app) {
        while (true) {
            PendingWrite w;
            synchronized (WRITE_LOCK) {
                if (pendingWrites.isEmpty()) {
                    writeRunning = false;
                    return;
                }
                String key = pendingWrites.keySet().iterator().next();
                w = pendingWrites.remove(key);
            }
            if (w.latch != null) {   // flush 标记：它前面排的都已经写完了
                w.latch.countDown();
                continue;
            }
            File target = new File(dir(app), nameOf(w.startTime, w.status, w.bankId, w.id));
            deleteSameId(app, w.id, target);   // 状态/题库变了文件名也变，先清掉旧名字那份
            writeAtomic(target, w.json);
            if (w.trim) trimBank(app, w.bankId);
        }
    }

    /** 把队列里已排好的写入全部等到落盘（离开复习页时调用，最多等 3 秒） */
    public static void flush(Context context) {
        CountDownLatch latch = new CountDownLatch(1);
        boolean startWriter;
        synchronized (WRITE_LOCK) {
            String key = FLUSH_KEY + "_" + (flushSeq++);   // 每次一个独立标记，多个 flush 互不覆盖
            pendingWrites.put(key, new PendingWrite(key, 0L, null, null, false, null, latch));
            startWriter = !writeRunning;
            if (startWriter) writeRunning = true;
        }
        if (startWriter) WRITER.execute(() -> drainWrites(appOf(context)));
        awaitQuietly(latch, 3);
    }

    private static void awaitQuietly(CountDownLatch latch, long seconds) {
        try {
            latch.await(seconds, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static File dir(Context context) {
        return context.getDir(DIR_NAME, Context.MODE_PRIVATE);
    }

    // ==================== 文件命名 ====================
    // 文件名：<startTime>_<status>_<bankKey>_<id>.json
    // 一条会话语义上 20 KB 上下，「找出某题库没做完的那一条」「按时间排最近几条」只看目录项就够，
    // 不必把每个正文都解析一遍；状态变了文件名跟着变，写新文件时删掉旧的那份。

    private static final String BANK_NONE = "none";

    static String nameOf(long startTime, String status, String bankId, String id) {
        return startTime + "_" + safeId(status) + "_"
                + (bankId == null ? BANK_NONE : safeId(bankId)) + "_" + safeId(id) + ".json";
    }

    private static File fileOf(Context context, ReviewSession s) {
        return new File(dir(context), nameOf(s.startTime, s.status, s.bankId, s.id));
    }

    /** 从文件名直接读出的元信息；老格式（<id>.json）、.tmp、.bak 解析不出来就是 null */
    static final class NameMeta {
        final long startTime;
        final String status;
        final String bankId;   // 会话不属于任何题库时为 null
        final String id;

        NameMeta(long startTime, String status, String bankId, String id) {
            this.startTime = startTime;
            this.status = status;
            this.bankId = bankId;
            this.id = id;
        }
    }

    static NameMeta parseName(String fileName) {
        if (fileName == null || !fileName.endsWith(".json")) return null;
        String base = fileName.substring(0, fileName.length() - ".json".length());
        String[] parts = base.split("_", 4);   // id 自己带下划线，必须限制成 4 段
        if (parts.length != 4) return null;
        long startTime;
        try {
            startTime = Long.parseLong(parts[0]);
        } catch (NumberFormatException e) {
            return null;
        }
        String bank = parts[2];
        return new NameMeta(startTime, parts[1], BANK_NONE.equals(bank) ? null : bank, parts[3]);
    }

    /** 按会话 id 找它当前的文件：文件名带前缀，只能按最后一段匹配 */
    private static File findFile(Context context, String sessionId) {
        File[] files = dir(context).listFiles();
        if (files == null) return null;
        String want = safeId(sessionId);
        for (File f : files) {
            NameMeta m = parseName(f.getName());
            if (m != null && want.equals(m.id)) return f;
        }
        return null;
    }

    /** 写新文件前删掉同一会话的旧文件（状态变了文件名就跟着变，不删会留成两条记录） */
    private static void deleteSameId(Context context, String sessionId, File keep) {
        File[] files = dir(context).listFiles();
        if (files == null) return;
        String want = safeId(sessionId);
        String keepPath = keep.getAbsolutePath();
        for (File f : files) {
            NameMeta m = parseName(f.getName());
            if (m == null || !want.equals(m.id)) continue;
            if (keepPath.equals(f.getAbsolutePath())) continue;
            if (f.exists() && !f.delete()) f.deleteOnExit();
        }
    }

    /**
     * 老文件名（<id>.json）一次性改成带元信息的新名字。正常只在第一次启动跑，
     * 之后目录里全命中新格式，一个正文字节都不用多读。
     * 解析不出来的文件保持原名，读取时有兜底路径，不会丢已经存下的记录。
     */
    private static void migrateNames(Context context) {
        File[] files = dir(context).listFiles();
        if (files == null) return;
        Gson gson = new Gson();
        for (File f : files) {
            String name = f.getName();
            if (!name.endsWith(".json") || LEGACY_FILE.equals(name)) continue;
            if (parseName(name) != null) continue;
            try {
                ReviewSession s = gson.fromJson(readFile(f), ReviewSession.class);
                if (s == null || s.id == null || s.startTime <= 0) continue;
                File target = fileOf(context, s);
                if (target.equals(f) || target.exists()) continue;
                if (!f.renameTo(target)) Log.w(TAG, "rename session file failed: " + name);
            } catch (Exception e) {
                Log.w(TAG, "skip session file with unknown name: " + name, e);
            }
        }
    }

    /** 先写 .tmp 再改名：写到一半被打断，原文件仍然完整可用 */
    private static void writeAtomic(File target, String content) {
        File tmp = new File(target.getParentFile(), target.getName() + ".tmp");
        try {
            FileOutputStream fos = new FileOutputStream(tmp);
            try {
                fos.write(content.getBytes("UTF-8"));
            } finally {
                fos.close();
            }
            if (!tmp.renameTo(target)) {
                // 某些文件系统不允许直接覆盖改名，退一步：删掉旧的再改名
                if (target.exists()) target.delete();
                if (!tmp.renameTo(target)) throw new IOException("rename failed: " + target);
            }
        } catch (IOException e) {
            tmp.delete();
            Log.e(TAG, "write session file failed: " + target, e);
        }
    }

    private static String readFile(File f) throws IOException {
        FileInputStream fis = new FileInputStream(f);
        try {
            byte[] buffer = new byte[(int) f.length()];
            int off = 0;
            while (off < buffer.length) {
                int n = fis.read(buffer, off, buffer.length - off);
                if (n < 0) break;
                off += n;
            }
            return new String(buffer, 0, off, "UTF-8");
        } finally {
            fis.close();
        }
    }
}
