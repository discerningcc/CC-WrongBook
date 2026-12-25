package com.example.demo;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.util.Log;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * 题库存储：支持多个题库（saves/ 目录，每题库一个 JSON 文件），
 * 通过 SharedPreferences 记录「当前题库」，所有读写自动作用于当前题库。
 * 旧版单文件 questions_data.txt 首次启动自动迁移为「我的题库」。
 * 导入 / 导出使用 ZIP 格式（questions.json + images/ 图片），图片路径在导出时
 * 转为相对路径、导入时重写为本机私有目录绝对路径。
 */
public class QuestionStorage {

    private static final String TAG = "QuestionStorage";
    private static final String PREFS = "settings";
    private static final String KEY_CURRENT_BANK = "current_save_id";
    private static final String KEY_MIGRATED = "data_migrated_v2";
    private static final String KEY_MIGRATED_V3 = "data_migrated_v3";
    private static final String KEY_MIGRATED_V4 = "data_migrated_v4";
    private static final String KEY_MIGRATED_V5 = "data_migrated_v5";
    private static final String KEY_MIGRATED_V6 = "data_migrated_v6";
    private static final String KEY_MIGRATED_V7 = "data_migrated_v7";
    /** 上次扫孤儿图/缩略图的时间戳：一天最多跑一次，别每次进主页都读一遍全部题库 */
    private static final String KEY_IMAGE_SWEEP_AT = "image_sweep_at";
    /** 上次导出备份的时间戳；0 表示本机还没有记录（主页备份提示用） */
    private static final String KEY_LAST_EXPORT_AT = "last_export_at";
    private static final long IMAGE_SWEEP_INTERVAL_MS = 24L * 3600 * 1000;
    public static final String KEY_DAILY_BUDGET = "daily_review_budget";
    public static final int DEFAULT_DAILY_BUDGET = 50;
    /** 题目列表排序选项，见 {@link QuestionSort}；默认添加时间·新→旧 */
    private static final String KEY_LIST_SORT = "list_sort_option";
    private static final String KEY_FUZZY_SEARCH = "fuzzy_search_enabled";
    /** 今日已完成题数（按自然日跨天清零） */
    private static final String KEY_PROGRESS_DATE = "today_progress_day";
    private static final String KEY_PROGRESS_DONE = "today_progress_done";
    /** S 级长期抽查间隔（天） */
    public static final int S_INTERVAL_DAYS = 30;
    private static final String OLD_FILE = "questions_data.txt";
    private static final String SAVES_DIR = "saves";
    private static final String IMAGES_DIR = "images";
    private static final String EXPORT_JSON = "questions.json";
    private static final String CHECKINS_JSON = "checkins.json";
    /** 逐次作答流水在包内的条目名：一行一条，与设备上的 jsonl 同格式 */
    private static final String ATTEMPTS_JSON = "attempts.jsonl";
    /** 包内清单：声明这次导出带了哪些可选数据，老包没有它按「全带」处理 */
    private static final String MANIFEST_JSON = "backup.json";
    /** 复习会话在包内的前缀，一条会话一个文件 */
    private static final String SESSIONS_PREFIX = "sessions/";
    /** 覆盖还原的恢复点目录（在 saves/ 下），与题库 json 同级但不参与列表扫描 */
    private static final String RESTORE_DIR = ".restore";
    private static final String RESTORE_FILE = "restore.json";
    /** 恢复点有效天数：这期间旧题库的图留着不删，过期才交给孤儿清扫 */
    private static final long RESTORE_TTL_MS = 7L * 24 * 3600 * 1000;

    /** 当前题库缓存（含题目列表） */
    private static QuestionBank cacheBank = null;

    /** 加题页草稿期引用的图片路径：孤儿清理不得删除；保存/放弃后清空 */
    private static final Set<String> sDraftRetained = new HashSet<>();

    /** 其他题库图片引用索引（canonical 路径）与对应库文件签名；签名不变直接复用 */
    private static Set<String> sOtherBankRefs = null;
    private static String sOtherBankRefsSig = null;

    // ==================== 后台写盘 ====================
    // 答题时只改内存里的题目对象，真正的 JSON 序列化和文件写入交给这个单线程执行器，
    // 主线程不再为 78 KB 的整份题库买单；连续多次改动会用「最新快照」覆盖前一份，不会堆积。

    private static final Object WRITE_LOCK = new Object();
    /** 待写快照：bankId → 最新一份拷贝 */
    private static final Map<String, QuestionBank> pendingWrites = new HashMap<>();
    private static boolean writeRunning = false;

    private static final ExecutorService WRITER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "bank-writer");
        t.setPriority(Thread.MIN_PRIORITY + 1);   // 别和界面抢 CPU
        return t;
    });

    // ==================== 对外兼容的旧接口（自动走当前题库） ====================

    /**
     * 当前题库的题目列表（只读视图）。
     * 直接交出内部列表会让任何调用方一个 clear() 就静默清空全局题库且不写盘，
     * 这里包一层不可变视图；增删改仍然只能走 QuestionStorage 自己的方法。
     */
    public static List<Question> loadAll(Context context) {
        ensureBankExists(context);
        return Collections.unmodifiableList(cacheBank.questions);
    }

    /** 删除单题（同时删除该题关联的图片文件） */
    public static void delete(Context context, Question question) {
        ensureBankExists(context);
        if (question == null) return;
        cacheBank.questions.remove(question);
        write(context);
        deleteQuestionImages(context, question);
    }

    /**
     * 删除单张私有图片：仅当没有任何题库引用、也不在草稿保留集合、不在有效覆盖恢复点里时才删文件。
     * 遍历全部题库而不只是当前库：导入克隆虽会复制新文件，历史数据里仍可能有跨库共用同一路径。
     */
    public static void deletePrivateImageIfUnused(Context context, String path) {
        if (path == null || path.isEmpty()) return;
        String canonical = canonicalOf(path);
        synchronized (WRITE_LOCK) {
            if (sDraftRetained.contains(path) || sDraftRetained.contains(canonical)) return;
        }
        ensureBankExists(context);
        if (referencedByAnyBank(context, canonical)) return;
        File imagesDir = context.getDir(IMAGES_DIR, Context.MODE_PRIVATE);
        deleteImage(context, imagesDir, path);
    }

    private static String canonicalOf(String path) {
        try {
            return new File(path).getCanonicalPath();
        } catch (IOException e) {
            return path;
        }
    }

    /** 这张图是否仍被任一题库或有效恢复点引用（入参为 canonical 路径） */
    private static boolean referencedByAnyBank(Context context, String canonicalPath) {
        for (Question q : cacheBank.questions) {
            if (hasImageCanonical(q.contentImages, canonicalPath)
                    || hasImageCanonical(q.answerImages, canonicalPath)) {
                return true;
            }
        }
        if (ImageRetention.isReferenced(otherBankRefs(context), canonicalPath)) return true;
        RestoreStash stash = readRestoreStash(context);
        if (stash == null || !RestoreMatch.isRestoreAlive(stash.expireAt, System.currentTimeMillis())) {
            return false;
        }
        Set<String> stashRefs = new HashSet<>();
        addKeptPath(stashRefs, stash.retiredImages);
        if (stash.bank != null && stash.bank.questions != null) {
            for (Question q : stash.bank.questions) {
                addKeptPath(stashRefs, q.contentImages);
                addKeptPath(stashRefs, q.answerImages);
            }
        }
        return stashRefs.contains(canonicalPath);
    }

    private static boolean hasImageCanonical(List<String> images, String canonicalPath) {
        if (images == null || images.isEmpty()) return false;
        if (images.contains(canonicalPath)) return true;
        for (String p : images) {
            if (p == null || p.isEmpty()) continue;
            if (canonicalOf(p).equals(canonicalPath)) return true;
        }
        return false;
    }

    /**
     * 其他题库引用的图片集合（canonical 路径）。按库文件签名缓存，
     * 批量删图时不必每张都重新解析全部 JSON；库文件一变签名就失效重建。
     */
    private static Set<String> otherBankRefs(Context context) {
        String sig = bankFilesSignature(context);
        synchronized (WRITE_LOCK) {
            if (sOtherBankRefs != null && sig.equals(sOtherBankRefsSig)) return sOtherBankRefs;
        }
        final List<List<String>> groups = new ArrayList<>();
        final String currentName = cacheBank == null ? "" : cacheBank.id + ".json";
        File[] files = savesDir(context).listFiles((d, n) -> n.endsWith(".json"));
        if (files != null) {
            for (File f : files) {
                if (f.getName().equals(currentName)) continue;
                QuestionBank b = readBankFile(f);
                if (b == null || b.questions == null) continue;
                for (Question q : b.questions) {
                    groups.add(q.contentImages);
                    groups.add(q.answerImages);
                }
            }
        }
        final Set<String> refs = ImageRetention.canonicalRefs(groups);
        synchronized (WRITE_LOCK) {
            sOtherBankRefs = refs;
            sOtherBankRefsSig = sig;
        }
        return refs;
    }

    private static String bankFilesSignature(Context context) {
        File[] files = savesDir(context).listFiles((d, n) -> n.endsWith(".json"));
        if (files == null) return "";
        StringBuilder sb = new StringBuilder();
        for (File f : files) {
            sb.append(f.getName()).append('|').append(f.length()).append('|').append(f.lastModified()).append(';');
        }
        return sb.toString();
    }

    /** 登记加题页草稿期引用的图片，清理孤儿图时保留；入参传当前两组路径集合 */
    public static void retainDraftImages(List<String> paths) {
        synchronized (WRITE_LOCK) {
            sDraftRetained.clear();
            if (paths != null) sDraftRetained.addAll(paths);
        }
    }

    /** 保存成功或放弃退出后清空草稿保留集合 */
    public static void clearDraftRetained() {
        synchronized (WRITE_LOCK) {
            sDraftRetained.clear();
        }
    }

    private static boolean containsImage(List<String> images, String path) {
        return images != null && images.contains(path);
    }

    /**
     * 启动时扫描私有图片目录，删除未被任何题库题目引用、也不在草稿保留集合中的孤儿文件。
     * 保留集遍历 saves/ 下全部题库，避免误删其他题库正在使用的图；删除前仍做目录归属校验。
     */
    public static void sweepOrphanImages(Context context) {
        File imagesDir = context.getDir(IMAGES_DIR, Context.MODE_PRIVATE);
        Set<String> kept = new HashSet<>();
        synchronized (WRITE_LOCK) {
            addKeptPath(kept, sDraftRetained);
        }
        File[] bankFiles = savesDir(context).listFiles((d, n) -> n.endsWith(".json"));
        if (bankFiles != null) {
            for (File f : bankFiles) {
                QuestionBank b = readBankFile(f);
                if (b == null || b.questions == null) continue;
                for (Question q : b.questions) {
                    addKeptPath(kept, q.contentImages);
                    addKeptPath(kept, q.answerImages);
                }
            }
        }
        File[] imgs = imagesDir.listFiles();
        if (imgs == null) return;
        // 覆盖还原的恢复点还活着时，旧题库的图先留着不删，过期后自然进清扫
        RestoreStash stash = readRestoreStash(context);
        if (stash != null && RestoreMatch.isRestoreAlive(stash.expireAt, System.currentTimeMillis())) {
            addKeptPath(kept, stash.retiredImages);
        } else if (stash != null) {
            deleteRecursive(restoreDir(context));
        }
        for (File img : imgs) {
            if (!img.isFile()) continue;
            String canonical;
            try {
                canonical = img.getCanonicalPath();
            } catch (IOException e) {
                canonical = img.getAbsolutePath();
            }
            if (!kept.contains(canonical)) {
                deleteImage(context, imagesDir, canonical);
            }
        }
    }

    /**
     * 启动时清理入口：孤儿图 + 缩略图缓存，一天最多跑一次。
     * 主页每次重建（含旋转）都会走这里，隔一天才会真扫一次；读全部题库、列目录都在调用线程（后台线程）里做。
     * @return 本次是否真的扫了
     */
    public static boolean sweepImagesIfDue(Context context) {
        SharedPreferences sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        long last = sp.getLong(KEY_IMAGE_SWEEP_AT, 0L);
        long now = System.currentTimeMillis();
        // 时钟被往回调过（now < last）时不信任旧时间戳，照扫一遍
        if (last > 0 && now >= last && now - last < IMAGE_SWEEP_INTERVAL_MS) return false;
        try {
            sweepOrphanImages(context);
            ImageLoader.sweepThumbs(context);
        } finally {
            sp.edit().putLong(KEY_IMAGE_SWEEP_AT, now).apply();
        }
        return true;
    }

    private static void addKeptPath(Set<String> kept, Collection<String> paths) {
        if (paths == null) return;
        for (String p : paths) {
            if (p == null || p.isEmpty()) continue;
            try {
                kept.add(new File(p).getCanonicalPath());
            } catch (IOException e) {
                kept.add(p);
            }
        }
    }

    /** 保存一条新题 */
    public static void save(Context context, Question question) {
        ensureBankExists(context);
        cacheBank.questions.add(question);
        write(context);
    }

    /** 保存当前题库的改动（状态更新等）：只写内存，落盘在后台线程完成 */
    public static void update(Context context) {
        ensureBankExists(context);
        write(context);
    }

    /** 斩题：软标记退出复习队列与长期抽查，题目本体保留，可恢复 */
    public static void excludeQuestion(Context context, Question q) {
        ensureBankExists(context);
        if (q == null) return;
        q.excluded = true;
        write(context);
    }

    /** 恢复斩题：取消标记，保留熟练度档位与等级，重新进入复习计划 */
    public static void restoreQuestion(Context context, Question q) {
        ensureBankExists(context);
        if (q == null) return;
        restoreInPlace(q);
        write(context);
    }

    /**
     * 恢复的落点（只改内存，不落盘，便于单测）。
     *
     * <p>连续答对模式下等级只是 streak 的投影，按当前档位对齐；等级优先模式下等级是独立真值，
     * 原样保留。更新时间一概不动：斩题期间本来就没复习，恢复后按原等级/档位正常排；
     * 若它已经过了到期日，自然就是今天到期，不会丢掉「这道题已经放了多久」这个事实。
     */
    static void restoreInPlace(Question q) {
        if (q == null) return;
        q.excluded = false;
        if (ReviewSchedule.isLevelMode()) {
            if (q.status == null) q.status = "E";
        } else {
            q.status = StreakUtil.statusOf(q.streak);
        }
    }

    /** 重学本题：打回 E 级并刷新更新时间，重新进入复习计划；斩题标记保持不变 */
    public static void restudyQuestion(Context context, Question q) {
        ensureBankExists(context);
        if (q == null) return;
        q.streak = 0;
        q.updateStatus("E");
        write(context);
        // 重学是学习轨迹上的节点，与斩题/恢复这类纯标记不同，记进流水供详情页作答历史展示
        AttemptStore.Attempt a = new AttemptStore.Attempt();
        a.qid = q.id;
        a.t = System.currentTimeMillis();
        a.r = AttemptStore.RESULT_RESTUDY;
        a.ms = 0;
        AttemptStore.append(context, getCurrentBankId(context), a);
    }

    /** 收藏 / 取消收藏：仅翻转星标，不影响等级、斩题与复习队列 */
    public static void toggleFavorite(Context context, Question q) {
        ensureBankExists(context);
        if (q == null) return;
        q.favorite = !q.favorite;
        write(context);
    }

    /**
     * 批量设置收藏：只改 favorite，不碰等级、复习计划与斩题标记。
     * 目标状态与现状一致的题跳过，全部无变化时不写盘。
     * @return 实际发生变化的题数
     */
    public static int setFavoriteMany(Context context, List<Question> targets, boolean favorite) {
        ensureBankExists(context);
        int changed = 0;
        if (targets != null) {
            for (Question q : targets) {
                if (q != null && q.favorite != favorite) {
                    q.favorite = favorite;
                    changed++;
                }
            }
        }
        if (changed > 0) write(context);
        return changed;
    }

    /**
     * 批量删除：先把选中题一次从内存移除并落盘，再逐题清理独占图片。
     * 图片清理放在落盘之后，且沿用单题的保护规则（共享图/草稿图不会被删）。
     * @return 实际从题库移除的题数
     */
    public static int deleteMany(Context context, List<Question> targets) {
        ensureBankExists(context);
        if (targets == null || targets.isEmpty()) return 0;
        List<Question> removed = new ArrayList<>();
        for (Question q : targets) {
            if (q != null && cacheBank.questions.remove(q)) removed.add(q);
        }
        if (removed.isEmpty()) return 0;
        write(context);
        for (Question q : removed) {
            deleteQuestionImages(context, q);
        }
        return removed.size();
    }

    /** 批量斩题：一次落盘，口径与 {@link #excludeQuestion} 一致 */
    public static int excludeMany(Context context, List<Question> targets) {
        ensureBankExists(context);
        int changed = 0;
        if (targets != null) {
            for (Question q : targets) {
                if (q != null && !q.excluded) {
                    q.excluded = true;
                    changed++;
                }
            }
        }
        if (changed > 0) write(context);
        return changed;
    }

    /** 批量恢复：一次落盘，口径与 {@link #restoreQuestion} 一致（保留等级，回到今天） */
    public static int restoreMany(Context context, List<Question> targets) {
        ensureBankExists(context);
        int changed = 0;
        if (targets != null) {
            for (Question q : targets) {
                if (q != null && q.excluded) {
                    restoreInPlace(q);
                    changed++;
                }
            }
        }
        if (changed > 0) write(context);
        return changed;
    }

    /**
     * 等级徽章颜色资源：E 灰 → D 绿 → C 蓝 → B 紫 → A 橙 → S 红。
     * 全应用唯一出处，返回 res/values/colors.xml 的 level_s…level_e。
     */
    public static int statusColorRes(String status) {
        switch (status == null ? "E" : status) {
            case "S": return R.color.level_s;
            case "A": return R.color.level_a;
            case "B": return R.color.level_b;
            case "C": return R.color.level_c;
            case "D": return R.color.level_d;
            default: return R.color.level_e;
        }
    }

    /** 今日全部到期的题（不截断；用于统计、筛选）。开 session 用 buildTodayQueue */
    public static List<Question> getTodayReview(Context context) {
        List<Question> result = new ArrayList<>();
        for (Question q : loadAll(context)) {
            if (isDue(context, q)) result.add(q);
        }
        return result;
    }

    /** 每日复习预算（设置页可调，默认 50） */
    public static int getDailyBudget(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getInt(KEY_DAILY_BUDGET, DEFAULT_DAILY_BUDGET);
    }

    public static void setDailyBudget(Context context, int n) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putInt(KEY_DAILY_BUDGET, n).apply();
    }

    /** 题目列表排序选项（跨次进入保留），返回 {@link QuestionSort} 的序号 */
    public static int getListSort(Context context) {
        return QuestionSort.clamp(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getInt(KEY_LIST_SORT, QuestionSort.ADDED_DESC));
    }

    public static void setListSort(Context context, int option) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putInt(KEY_LIST_SORT, QuestionSort.clamp(option)).apply();
    }

    /** 列表页模糊搜索总开关（默认开）；关掉后只做精确匹配，不再补相近结果 */
    public static boolean isFuzzySearchEnabled(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_FUZZY_SEARCH, true);
    }

    public static void setFuzzySearchEnabled(Context context, boolean on) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_FUZZY_SEARCH, on).apply();
    }

    /** 自然日模式开关（默认开）；关闭后为 24 小时滚动间隔，打卡功能不可用 */
    public static boolean isNaturalDayEnabled(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(SettingsActivity.KEY_NATURAL_DAY, true);
    }

    /** 打卡总开关（默认开）；仅自然日模式下可在设置页切换 */
    public static boolean isCheckinEnabled(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(SettingsActivity.KEY_CHECKIN_ENABLED, true);
    }

    public static void setCheckinEnabled(Context context, boolean on) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(SettingsActivity.KEY_CHECKIN_ENABLED, on).apply();
    }

    /** 今天已经按目标完成的题数（跨自然日自动清零） */
    public static int getTodayDone(Context context) {
        SharedPreferences sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        long today = dayNumberLocal(System.currentTimeMillis());
        if (sp.getLong(KEY_PROGRESS_DATE, -1) != today) return 0;
        return sp.getInt(KEY_PROGRESS_DONE, 0);
    }

    /** 答完一道（记得/模糊/不会）后计数；跳过和答错重做的第二遍不调用这里 */
    public static void incTodayDone(Context context) {
        SharedPreferences sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        long today = dayNumberLocal(System.currentTimeMillis());
        // 先用读到的旧值判断是否同一天；跨日直接从 1 起算，不携带昨日残留。
        // 注意不能在 Editor 已 put(0) 后再 sp.getInt 累加：apply 前内存缓存不会回写，仍读到旧值。
        int next = nextTodayDone(sp.getLong(KEY_PROGRESS_DATE, -1),
                sp.getInt(KEY_PROGRESS_DONE, 0), today);
        sp.edit().putLong(KEY_PROGRESS_DATE, today).putInt(KEY_PROGRESS_DONE, next).apply();
    }

    /**
     * 今日计数推进结果：同一天在已完成数上累加；跨自然日从 1 重新起算。
     * 抽成纯函数便于宿主机单测，不依赖 Context / SharedPreferences。
     */
    static int nextTodayDone(long storedDay, int storedDone, long today) {
        return storedDay == today ? storedDone + 1 : 1;
    }

    /** 今日目标还剩多少额度；不限量（budget<=0）返回很大的数 */
    public static int getRemainingBudget(Context context) {
        int budget = getDailyBudget(context);
        if (budget <= 0) return Integer.MAX_VALUE;
        return Math.max(0, budget - getTodayDone(context));
    }

    /** E 旧债一天最多占的预算比例：挡住「加了一堆题没做完」把额度全吃光的情况 */
    private static final float E_QUOTA = 0.6f;

    /**
     * 单轮硬上限：只有当「今天到期」超过这个数时才裁，裁掉的部分顺延并会在横幅里说明。
     * 目的是绝不让「今日目标」悄悄砍题——待复习显示多少，一轮就给多少。
     */
    public static final int ROUND_CAP = 60;

    /**
     * 今日实际进 session 的队列：**今天到期多少就给多少**（上限 {@link #ROUND_CAP}）。
     *
     * <p>历史口径是「只装到 每日目标 − 今日已完成」，于是会出现「待复习 19 道，一轮只给 18 道」，
     * 用户做完一轮又冒出一道——看起来像 App 骗人。现在日目标退化成「建议值」：
     * 它只影响主页进度条与文案，不再裁剪队列。防洪机制（E 60% / S 5%）也只在
     * 「到期总数超过 {@link #ROUND_CAP}」时才起作用（见 {@link #planTake}）。
     *
     * <p>只有到期总量真的超过 {@link #ROUND_CAP} 时才会截断，多出来的不丢，下一轮还排得到。
     */
    public static List<Question> buildTodayQueue(Context context) {
        // 不限量（budget<=0）与设了日目标走同一条路：到期全集，仅受单轮硬上限约束
        return buildQueue(context, ROUND_CAP);
    }

    /**
     * 超额轮队列：今日目标答满后「继续多做」用，一轮最多 limit 道，配额规则与今日队列一致
     * （E 旧债仍只占 60%、正好今天到期的 S 仍走长期抽位）。
     * limit <= 0 视为不限量，全部到期题都给；多出来的题不丢，下次继续多做还会排到。
     */
    public static List<Question> buildExtraQueue(Context context, int limit) {
        return buildQueue(context, limit);
    }

    /** 装队列：分类、排序、按 limit 切额度；limit <= 0 不限量 */
    private static List<Question> buildQueue(Context context, int limit) {
        List<Question> eList = new ArrayList<>();
        List<Question> young = new ArrayList<>();
        List<Question> sList = new ArrayList<>();
        final Map<String, Float> ratios = new HashMap<>();
        for (Question q : loadAll(context)) {
            if (!isDue(context, q)) continue;
            int interval = effectiveIntervalOf(q);
            long since = daysSince(context, q);
            if ("S".equals(q.status) && !isOverdue(since, interval)) {
                sList.add(q);
            } else if ("E".equals(q.status)) {
                eList.add(q);
            } else {
                young.add(q);
                ratios.put(q.id, overdueRatio(since, interval));
            }
        }
        // E 组按最久没碰的先；其余按逾期倍率降序，倍率相同再比谁更久没碰
        Comparator<Question> byUpdateTime = new Comparator<Question>() {
            @Override
            public int compare(Question a, Question b) {
                return Long.compare(a.updateTime, b.updateTime);
            }
        };
        Collections.sort(eList, byUpdateTime);
        Collections.sort(sList, byUpdateTime);
        Collections.sort(young, new Comparator<Question>() {
            @Override
            public int compare(Question a, Question b) {
                Float ra = ratios.get(a.id);
                Float rb = ratios.get(b.id);
                float va = ra == null ? 0f : ra;
                float vb = rb == null ? 0f : rb;
                if (va != vb) return Float.compare(vb, va);
                return Long.compare(a.updateTime, b.updateTime);
            }
        });

        List<Question> queue = new ArrayList<>();

        // limit <= 0 = 不限量：今天到期多少做多少（仍按 E → 其他 → S 排序）
        if (limit <= 0) {
            queue.addAll(eList);
            queue.addAll(young);
            queue.addAll(sList);
            return queue;
        }

        int[] take = planTake(limit, eList.size(), young.size(), sList.size());
        queue.addAll(eList.subList(0, take[0]));
        queue.addAll(young.subList(0, take[1]));
        queue.addAll(sList.subList(0, take[2]));
        return queue;
    }

    /** 是否已经拖过到期日：正好今天到期（daysSince == interval）不算逾期 */
    static boolean isOverdue(long daysSince, int intervalDays) {
        return intervalDays > 0 && daysSince > intervalDays;
    }

    /**
     * 逾期倍率 = 已过天数 / 间隔。同为逾期时，间隔 1 天拖了 5 天的 D（倍率 5）
     * 比间隔 15 天拖了 5 天的 A（倍率 1.33）更该先补。
     */
    static float overdueRatio(long daysSince, int intervalDays) {
        if (intervalDays <= 0) return 0f;
        return daysSince / (float) intervalDays;
    }

    /**
     * 额度规划：额度够装就全装，一道不裁；装不下才交给 {@link #allocate} 按配额切。
     *
     * <p>这道短路是为了让「主页待复习 N」和「一轮实际拿到 N 道」同口径：只要到期总数没超过
     * 今日剩余额度，就不该有任何题因为 E 60% 上限或 S 5% 抽位被挡在外面。
     * 抽成纯函数便于宿主机单测。
     */
    static int[] planTake(int limit, int eSize, int youngSize, int sSize) {
        if (limit <= 0 || eSize + youngSize + sSize <= limit) {
            return new int[]{eSize, youngSize, sSize};
        }
        return allocate(limit, eSize, youngSize, sSize);
    }

    /**
     * 预算切分：返回 {E 题数, 非 E 年轻题数, S 题数}。抽成纯函数便于宿主机单测。
     *
     * <p>规则：正好今天到期的 S 最多拿 5% 且不碰最后 1 个额度；E 旧债最多拿剩余额度的 60%；
     * 非 E 不够时把余额还给 E；只剩 S 可做时全部给 S。
     */
    static int[] allocate(int remaining, int eSize, int youngSize, int sSize) {
        int[] out = new int[3];
        if (remaining <= 0) return out;

        boolean hasYoung = eSize + youngSize > 0;
        int sTake = 0;
        if (sSize > 0) {
            if (!hasYoung) {
                sTake = Math.min(sSize, remaining);
            } else if (remaining > 1) {
                int sCap = Math.max(1, (int) (remaining * 0.05f));
                sTake = Math.min(sSize, Math.min(sCap, remaining - 1));
            }
        }
        int youngBudget = remaining - sTake;

        int eCap = Math.max(1, (int) Math.ceil(youngBudget * E_QUOTA));
        int eTake = Math.min(eSize, eCap);
        int youngTake = Math.min(youngSize, youngBudget - eTake);
        if (eTake + youngTake < youngBudget) {
            eTake = Math.min(eSize, youngBudget - youngTake);
        }
        out[0] = eTake;
        out[1] = youngTake;
        out[2] = sTake;
        return out;
    }

    /** 该题今天是否该复习：已斩题永不进队列；E（streak 0）每天到期；其余按有效间隔 */
    public static boolean isDue(Context context, Question q) {
        if (q == null) return false;
        if (q.excluded) return false;
        int interval = effectiveIntervalOf(q);
        if (interval <= 0) return true;   // E：随时都该复习
        if (daysSince(context, q) < interval) return false;
        // 首档在自然日口径下可能只有几分钟：23:50 答对、过了零点就算「隔了 1 天」。
        // 这里补一个最短 8 小时间隔，避免同一道题十分钟后又被推上来。
        if (interval == 1
                && System.currentTimeMillis() - q.updateTime < 8L * 3600 * 1000) {
            return false;
        }
        return true;
    }

    /** 当前节奏下该题的复习间隔（天）：连续答对优先看 streak，等级优先看 status */
    public static int intervalDaysOf(Question q) {
        if (q == null) return 0;
        return ReviewSchedule.current().intervalDays(q);
    }

    /**
     * 有效间隔（天）= 阶梯间隔 + 手动偏移。到期判断、柱图、列表文案都用它。
     * 「模糊」就是靠 -N 的偏移落到低一档，而不是改更新时间。
     */
    public static int effectiveIntervalOf(Question q) {
        if (q == null) return 0;
        return Math.max(0, intervalDaysOf(q) + q.dueShiftDays);
    }

    /** 距上次更新过了多少天（跟随设置页的“自然日 / 满 24 小时”开关） */
    public static long daysSince(Context context, Question q) {
        if (q == null) return 0;
        long now = System.currentTimeMillis();
        SharedPreferences sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (sp.getBoolean(SettingsActivity.KEY_NATURAL_DAY, true)) {
            return dayNumberLocal(now) - dayNumberLocal(q.updateTime);
        }
        return (now - q.updateTime) / (1000L * 60 * 60 * 24);
    }

    /**
     * 未来 days 天的到期分布：[0] = 今柱（今日到期 + 今日添加 + 今日未过，见 TodayBreakdownUtil），
     * [1..days-1] = 未来第 N 天到期的新题。
     * 欠账（旧债 E、其他等级逾期）不上柱，只体现在主页「到期 N 道」，那个数用 countDue 单独取。
     */
    public static int[] dueBuckets(Context context, int days) {
        ensureBankExists(context);
        int size = Math.max(1, days);
        int[] buckets = new int[size];
        long today = dayNumberLocal(System.currentTimeMillis());
        for (Question q : cacheBank.questions) {
            if (q.excluded) continue;
            int interval = effectiveIntervalOf(q);
            long daysSince = daysSince(context, q);
            if (TodayBreakdownUtil.classify(interval, daysSince, q.encounterCount,
                    addedDayNumber(q.id), today) >= 0) {
                // 今柱只数「此刻真的该做」的题：首档 8 小时护栏拦下的今天不算，
                // 否则柱高会比「到期 N 道」多出一道，两处对不上
                if (isDue(context, q)) buckets[0]++;
                continue;
            }
            // 未来格本来就还没到期，不能拿 isDue 过滤，否则 1..6 格会被清空
            int bucket = DueBucketUtil.bucketOf(interval, daysSince, false, size);
            if (bucket > 0 && bucket < size) buckets[bucket]++;
        }
        return buckets;
    }

    /** 今天该复习的总数（与 isDue 同口径：含逾期、含 E 级），主页「到期 N 道」用这个 */
    public static int countDue(Context context) {
        ensureBankExists(context);
        int due = 0;
        for (Question q : cacheBank.questions) {
            if (isDue(context, q)) due++;
        }
        return due;
    }

    /** 今柱构成：index 见 TodayBreakdownUtil.DUE_TODAY / ADDED_TODAY / NOT_PASSED_TODAY，三者之和就是柱高 */
    public static int[] todayBreakdown(Context context) {
        ensureBankExists(context);
        long today = dayNumberLocal(System.currentTimeMillis());
        int[] kinds = new int[TodayBreakdownUtil.KIND_COUNT];
        for (Question q : cacheBank.questions) {
            if (q.excluded) continue;
            if (!isDue(context, q)) continue;   // 与「到期 N 道」同口径，柱高才和副标题对得上
            int kind = TodayBreakdownUtil.classify(effectiveIntervalOf(q),
                    daysSince(context, q), q.encounterCount, addedDayNumber(q.id), today);
            if (kind >= 0 && kind < kinds.length) kinds[kind]++;
        }
        return kinds;
    }

    /**
     * 「今天完成的题排到了哪一天」：只给柱图叠加段与提示条做归因，不改到期判定。
     * 下标口径与 {@link #dueBuckets} 一致：0 = 今天（E 级回炉），1..days-1 = 未来第 N 天，窗口外丢弃。
     * 已斩题不计；同题只算一次（调用方按 id 去重后再传进来）。
     */
    public static int[] todayDestBuckets(Context context, int days,
                                         java.util.Collection<String> answeredTodayIds) {
        ensureBankExists(context);
        int size = Math.max(1, days);
        if (answeredTodayIds == null || answeredTodayIds.isEmpty()) return new int[size];
        long[] lefts = new long[answeredTodayIds.size()];
        int n = 0;
        for (Question q : cacheBank.questions) {
            if (q == null || q.excluded || q.id == null) continue;
            if (!answeredTodayIds.contains(q.id)) continue;
            lefts[n++] = effectiveIntervalOf(q) - daysSince(context, q);
        }
        if (n == 0) return new int[size];
        long[] pruned = new long[n];
        System.arraycopy(lefts, 0, pruned, 0, n);
        return TodayDestUtil.buckets(pruned, size);
    }

    /**
     * 从题目 id 里解析添加日期（id 形如 20260507_182423_893，前 8 位就是 yyyyMMdd），
     * 返回自然日序号；格式不认识或日期非法返回 -1（按“旧题”处理）。
     */
    public static long addedDayNumber(String id) {
        if (id == null || id.length() < 9 || id.charAt(8) != '_') return -1;
        for (int i = 0; i < 8; i++) {
            char c = id.charAt(i);
            if (c < '0' || c > '9') return -1;
        }
        int year = Integer.parseInt(id.substring(0, 4));
        int month = Integer.parseInt(id.substring(4, 6));
        int day = Integer.parseInt(id.substring(6, 8));
        if (year < 1970 || month < 1 || month > 12 || day < 1 || day > 31) return -1;
        java.util.Calendar cal = java.util.Calendar.getInstance();
        cal.clear();
        cal.set(year, month - 1, day);
        if (cal.get(java.util.Calendar.MONTH) != month - 1
                || cal.get(java.util.Calendar.DAY_OF_MONTH) != day) {
            return -1;   // 2 月 30 日这类非法日期，Calendar 会顺延，这里挡掉
        }
        return dayNumberLocal(cal.getTimeInMillis());
    }

    /** 题目列表里展示的到期文案 */
    public static String dueText(Context context, Question q) {
        if (q != null && q.excluded) return "已斩";
        int interval = effectiveIntervalOf(q);
        if (interval == 0) return "待复习";
        long left = interval - daysSince(context, q);
        if (left <= 0) return "今天到期";
        return left + " 天后到期";
    }

    public static Question findById(Context context, String qid) {
        for (Question q : loadAll(context)) {
            if (qid != null && qid.equals(q.id)) return q;
        }
        return null;
    }

    /** 本地自然日序号（按本地零点切天），用于跨天比较 */
    public static long dayNumberLocal(long timestamp) {
        java.util.Calendar cal = java.util.Calendar.getInstance();
        cal.setTimeZone(java.util.TimeZone.getDefault());
        cal.setTimeInMillis(timestamp);
        cal.set(java.util.Calendar.HOUR_OF_DAY, 0);
        cal.set(java.util.Calendar.MINUTE, 0);
        cal.set(java.util.Calendar.SECOND, 0);
        cal.set(java.util.Calendar.MILLISECOND, 0);
        return cal.getTimeInMillis() / (1000L * 60 * 60 * 24);
    }

    // ==================== 题库管理接口 ====================

    /** 列表展示用的题库摘要 */
    public static class BankInfo {
        public String id;
        public String name;
        public long createdAt;
        public long updatedAt;
        public int count;
        public boolean current;
    }

    /** 列出全部题库（新的在前） */
    public static List<BankInfo> listBanks(Context context) {
        ensureBankExists(context);
        flush(context);   // 保证列表里的名称/时间是最新的
        List<BankInfo> list = new ArrayList<>();
        String currentId = readCurrentBankId(context);
        File[] files = savesDir(context).listFiles((d, n) -> n.endsWith(".json"));
        if (files != null) {
            Arrays.sort(files, new Comparator<File>() {
                @Override
                public int compare(File a, File b) {
                    return Long.compare(b.lastModified(), a.lastModified());
                }
            });
            for (File f : files) {
                QuestionBank b = readBankFile(f);
                if (b == null) continue;
                BankInfo info = new BankInfo();
                info.id = b.id;
                info.name = b.name;
                info.createdAt = b.createdAt;
                info.updatedAt = b.updatedAt;
                info.count = b.questions == null ? 0 : b.questions.size();
                info.current = b.id.equals(currentId);
                list.add(info);
            }
        }
        return list;
    }

    /** 新建题库并切换为当前 */
    public static void createBank(Context context, String name) {
        ensureBankExists(context);
        QuestionBank b = createBankInternal(context, name);
        setCurrentBankId(context, b.id);
        cacheBank = b;
    }

    /** 切换到指定题库 */
    public static void switchBank(Context context, String bankId) {
        ensureBankExists(context);
        flush(context);   // 先把当前题库没落盘的改动写完，再读新题库
        if (bankFile(context, bankId).exists()) {
            setCurrentBankId(context, bankId);
            cacheBank = readBankFile(bankFile(context, bankId));
            if (cacheBank == null) {
                cacheBank = new QuestionBank();
                cacheBank.id = bankId;
                cacheBank.name = "未命名题库";
            }
        }
    }

    /** 当前题库名称 */
    public static String getCurrentBankName(Context context) {
        ensureBankExists(context);
        return cacheBank.name;
    }

    /** 当前题库创建时间（老数据可能为 0，主页备份提示据此判断「题库龄」） */
    public static long getCurrentBankCreatedAt(Context context) {
        ensureBankExists(context);
        return cacheBank.createdAt;
    }

    /** 导出成功后记一笔时间，主页据此提示该不该再备份 */
    public static void markExportDone(Context context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putLong(KEY_LAST_EXPORT_AT, System.currentTimeMillis()).apply();
    }

    /** 上次导出的时间戳；0 表示本机没有记录 */
    public static long getLastExportAt(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getLong(KEY_LAST_EXPORT_AT, 0L);
    }

    public static void renameBank(Context context, String bankId, String newName) {
        if (newName == null || newName.trim().isEmpty()) return;
        QuestionBank b = readBankFile(bankFile(context, bankId));
        if (b == null) return;
        b.name = newName.trim();
        b.updatedAt = System.currentTimeMillis();
        if (b.id.equals(readCurrentBankId(context))) {
            cacheBank = b;
        }
        requestWrite(context, b);   // 改名不常用，但也交给后台线程写
    }

    /** 删除题库（连同其题目图片；若删的是当前题库则自动切到下一个或新建） */
    public static void deleteBank(Context context, String bankId) {
        ensureBankExists(context);
        flush(context);   // 先写完再删，避免写完最后一份又把它写回来
        QuestionBank b = readBankFile(bankFile(context, bankId));
        if (b != null && b.questions != null) {
            for (Question q : b.questions) deleteQuestionImages(context, q);
        }
        synchronized (WRITE_LOCK) {
            pendingWrites.remove(bankId);
        }
        bankFile(context, bankId).delete();
        AttemptStore.deleteBank(context, bankId);
        // 被删的题库正好是恢复点的对象：恢复点一并作废，别让「撤销」把已删题库拉回来
        RestoreStash stash = readRestoreStash(context);
        if (stash != null && bankId.equals(stash.bankId)) deleteRecursive(restoreDir(context));
        if (bankId.equals(readCurrentBankId(context))) {
            setCurrentBankId(context, null);
            cacheBank = null;
            ensureBankExists(context);
        }
    }

    /**
     * 进度回调（后台线程调用）：step 是阶段文案（如「2/4 解压内容」），
     * percent 为 0~100，小于 0 表示总量未知，交界面走不确定态；detail 是明细（已处理多少 MB / 多少个）。
     */
    public interface ProgressListener {
        void onProgress(String step, int percent, String detail);
    }

    /** 导出可选内容：复习进度（每题等级/斩题/收藏/次数）、打卡日历、复习会话历史 */
    public static class ExportOptions {
        public boolean progress = true;
        public boolean checkins = true;
        public boolean sessions = false;

        public ExportOptions() {
        }

        public ExportOptions(boolean progress, boolean checkins, boolean sessions) {
            this.progress = progress;
            this.checkins = checkins;
            this.sessions = sessions;
        }
    }

    /** 上次导出时勾的选择；没记录过就按默认「带进度、带日历、不带会话」 */
    public static ExportOptions loadExportOptions(Context context) {
        SharedPreferences sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return new ExportOptions(
                sp.getBoolean("export_with_progress", true),
                sp.getBoolean("export_with_checkins", true),
                sp.getBoolean("export_with_sessions", false));
    }

    /** 记住这次勾的选择，下次导出沿用 */
    public static void saveExportOptions(Context context, ExportOptions opts) {
        if (opts == null) return;
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean("export_with_progress", opts.progress)
                .putBoolean("export_with_checkins", opts.checkins)
                .putBoolean("export_with_sessions", opts.sessions)
                .apply();
    }

    /** 包内清单：这次导出带了哪些可选数据 */
    public static class BackupManifest {
        public int version = 3;
        public boolean hasProgress = true;
        public boolean hasCheckins;
        public boolean hasSessions;
        /** 逐次作答流水（与复习进度同口径：带进度才带流水） */
        public boolean hasAttempts;
        public long exportedAt;
    }

    /** 导入时选哪些内容；只对包里真有的项生效，包里没有的勾了也导不进来 */
    public static class ImportSelection {
        public boolean progress = true;
        public boolean checkins = true;
        public boolean sessions = true;

        public ImportSelection() {
        }

        public ImportSelection(boolean progress, boolean checkins, boolean sessions) {
            this.progress = progress;
            this.checkins = checkins;
            this.sessions = sessions;
        }
    }

    /** 包内容与用户选择的交集：这次实际会还原哪些 */
    public static class ImportPlan {
        public boolean progress;
        public boolean checkins;
        public boolean sessions;
        /** 逐次作答流水：与复习进度同口径（不带进度就不带历史） */
        public boolean attempts;
    }

    /** 纯函数：包里有的项 × 用户勾的项，得到本次实际还原范围；selection 为 null 视为全勾 */
    public static ImportPlan resolveImportPlan(boolean packProgress, boolean packCheckins,
                                               boolean packSessions, ImportSelection selection) {
        ImportPlan plan = new ImportPlan();
        plan.progress = packProgress && (selection == null || selection.progress);
        plan.checkins = packCheckins && (selection == null || selection.checkins);
        plan.sessions = packSessions && (selection == null || selection.sessions);
        // 流水没有独立勾选项，跟进度一起走；包里到底有没有由调用方按条目再收口
        plan.attempts = plan.progress;
        return plan;
    }


    /** 导出某个题库为 zip（questions.json + images/），写入用户选择的 Uri */
    public static void exportBankToUri(Context context, String bankId, Uri targetUri) throws Exception {
        exportBankToUri(context, bankId, targetUri, null, new ExportOptions());
    }

    /** 导出某个题库为 zip，带进度回调（默认带进度与日历、不带会话） */
    public static void exportBankToUri(Context context, String bankId, Uri targetUri, ProgressListener listener) throws Exception {
        exportBankToUri(context, bankId, targetUri, listener, new ExportOptions());
    }

    public static void exportBankToUri(Context context, String bankId, Uri targetUri,
                                       ProgressListener listener, ExportOptions options) throws Exception {
        QuestionBank b = readBankFile(bankFile(context, bankId));
        if (b == null) throw new Exception("题库不存在，导出失败");
        ExportOptions opts = options == null ? new ExportOptions() : options;

        QuestionBank exportBank = new QuestionBank();
        exportBank.id = b.id;
        exportBank.name = b.name;
        exportBank.createdAt = b.createdAt;
        exportBank.updatedAt = b.updatedAt;
        exportBank.exportedAt = System.currentTimeMillis();
        exportBank.questions = new ArrayList<>();

        // 绝对路径 → zip 内相对路径（images/文件名）
        Map<String, String> imageMap = new HashMap<>();
        for (Question q : b.questions) {
            exportBank.questions.add(cloneWithRelativeImages(q, imageMap));
        }
        if (!opts.progress) {
            stripProgress(exportBank);
            exportBank.updatedAt = exportBank.exportedAt;
        }

        // 统计实际存在的图片数与自己大小（进度按字节走，大图也不会一格卡住）
        int total = 0;
        long totalBytes = 0;
        for (String p : imageMap.keySet()) {
            File f = new File(p);
            if (f.exists()) {
                total++;
                totalBytes += f.length();
            }
        }
        if (listener != null) {
            listener.onProgress("正在打包内容", percentOf(0, totalBytes),
                    sizeDetail("已写入", 0, totalBytes) + " · 0 / " + total + " 张图片");
        }

        String checkinsJson = opts.checkins ? CheckinStorage.exportJson(context) : "";
        // 作答流水与复习进度同口径：不带进度就不带流水；只导题库内现存的题，已删题的历史不跟着走
        String attemptsJson = "";
        if (opts.progress) {
            Set<String> qids = new HashSet<>();
            for (Question q : b.questions) {
                if (q != null && q.id != null) qids.add(q.id);
            }
            attemptsJson = AttemptStore.exportJson(context, bankId, qids);
        }
        List<ReviewSession> sessions = new ArrayList<>();
        if (opts.sessions) {
            for (ReviewSession s : SessionStorage.loadAll(context)) {
                if (s == null || s.id == null) continue;
                if (!b.id.equals(s.bankId)) continue;
                // 进行中的那一轮按“中断”进包：半截足迹照样留档，但不把“进行中”状态搬到别处
                sessions.add(ReviewSession.STATUS_ACTIVE.equals(s.status)
                        ? SessionStorage.exportCopy(s) : s);
            }
        }

        BackupManifest manifest = new BackupManifest();
        manifest.exportedAt = exportBank.exportedAt;
        manifest.hasProgress = opts.progress;
        manifest.hasCheckins = opts.checkins && checkinsJson != null && !checkinsJson.isEmpty();
        manifest.hasSessions = !sessions.isEmpty();
        manifest.hasAttempts = attemptsJson != null && !attemptsJson.isEmpty();

        OutputStream os = context.getContentResolver().openOutputStream(targetUri);
        if (os == null) throw new Exception("无法打开目标文件");
        ZipOutputStream zos = new ZipOutputStream(os);
        try {
            zos.putNextEntry(new ZipEntry(MANIFEST_JSON));
            zos.write(new Gson().toJson(manifest).getBytes("UTF-8"));
            zos.closeEntry();

            zos.putNextEntry(new ZipEntry(EXPORT_JSON));
            zos.write(new Gson().toJson(exportBank).getBytes("UTF-8"));
            zos.closeEntry();

            // 打卡记录随包备份；无记录时不写条目
            if (manifest.hasCheckins) {
                zos.putNextEntry(new ZipEntry(CHECKINS_JSON));
                zos.write(checkinsJson.getBytes("UTF-8"));
                zos.closeEntry();
            }

            if (manifest.hasAttempts) {
                zos.putNextEntry(new ZipEntry(ATTEMPTS_JSON));
                zos.write(attemptsJson.getBytes("UTF-8"));
                zos.closeEntry();
            }

            if (manifest.hasSessions) {
                Gson gson = new Gson();
                for (ReviewSession s : sessions) {
                    zos.putNextEntry(new ZipEntry(SESSIONS_PREFIX + SessionStorage.safeFileId(s.id) + ".json"));
                    zos.write(gson.toJson(s).getBytes("UTF-8"));
                    zos.closeEntry();
                }
            }

            int done = 0;
            long writtenBytes = 0;
            for (Map.Entry<String, String> e : imageMap.entrySet()) {
                File f = new File(e.getKey());
                if (!f.exists()) continue;
                long size = f.length();
                zos.putNextEntry(new ZipEntry(e.getValue()));
                FileInputStream fis = new FileInputStream(f);
                try {
                    byte[] buf = new byte[8192];
                    int len;
                    while ((len = fis.read(buf)) != -1) zos.write(buf, 0, len);
                } finally {
                    fis.close();
                }
                zos.closeEntry();
                done++;
                writtenBytes += size;
                if (listener != null) {
                    listener.onProgress("正在打包内容", percentOf(writtenBytes, totalBytes),
                            sizeDetail("已写入", writtenBytes, totalBytes) + " · " + done + " / " + total + " 张图片");
                }
            }
        } finally {
            zos.close();
        }
    }

    /** 只带题目时不带进度：等级回到 E、斩题/收藏/抽查次数清零 */
    static void stripProgress(QuestionBank bank) {
        if (bank == null || bank.questions == null) return;
        long now = bank.exportedAt > 0 ? bank.exportedAt : System.currentTimeMillis();
        for (Question q : bank.questions) {
            if (q == null) continue;
            q.status = "E";
            q.streak = 0;
            q.excluded = false;
            q.favorite = false;
            q.encounterCount = 0;
            q.dueShiftDays = 0;
            q.lastResult = null;
            q.updateTime = now;
        }
    }

    /** 导入结果：题库本体 + 本次并入的打卡记录条数。 */
    public static class ImportResult {
        public QuestionBank bank;
        public int checkinCount;
        /** 本次是整份替换日历（覆盖还原路径）；false 表示按日期合并或没动日历 */
        public boolean checkinsReplaced;
        /** 本次并入的复习会话条数 */
        public int sessionCount;
        /** 导入后按「复习记录上限」清掉的更早记录条数（0 表示没超出上限） */
        public int trimmedSessions;
        /** 本次写入的逐次作答流水条数 */
        public int attemptCount;
        /** 是否走了覆盖还原（界面据此换成功文案） */
        public boolean overwritten;
        /** 本次实际是否带进了复习进度（false 表示题目按全新状态入库） */
        public boolean hasProgress = true;
        /** 包里原本是否带复习进度：用来区分「备份没有」和「你选了不带」 */
        public boolean packHasProgress = true;
    }

    /** 备份包摘要：不改本机任何文件，只读一遍 zip 条目与 questions.json */
    public static class BackupInfo {
        public String bankId;
        public String name;
        public long exportedAt;
        public int questionCount;
        public int imageCount;
        /** 解压后图片总字节；zip 未记录大小时为 -1（空间检查据此跳过） */
        public long imageBytes;
        public boolean overwrite;
        /** 包内是否带复习进度；老包没有清单时按「带」处理 */
        public boolean hasProgress = true;
        /** 包内是否带打卡日历 */
        public boolean hasCheckins;
        /** 包内是否带复习会话 */
        public boolean hasSessions;
        /** 包内复习会话条数（仅用于展示） */
        public int sessionCount;
        /** 包内是否带逐次作答流水 */
        public boolean hasAttempts;
        /** 包内流水条数（仅用于展示） */
        public int attemptCount;
        /** 包内打卡天数（仅用于展示） */
        public int checkinCount;
        /** 包内打卡日期键（升序），覆盖前用来算「本机独有会丢哪几天」 */
        public java.util.List<String> checkinDates = new java.util.ArrayList<>();
    }

    /**
     * 读取备份包摘要，用于「同名题库 → 覆盖 / 另存」这一层选择。
     * 不落地任何文件：解析失败、缺 questions.json 都在这里拦掉。
     */
    public static BackupInfo inspectBackup(Context context, Uri uri) throws Exception {
        return inspectBackup(context, uri, null);
    }

    /**
     * 带进度的检查：SAF 流不可回退，先整份复制到缓存文件（按字节报进度），
     * 再用 ZipFile 读中央目录——只读条目表与三个小 JSON，不再把图片解压一遍。
     */
    public static BackupInfo inspectBackup(Context context, Uri uri, ProgressListener listener)
            throws Exception {
        File tmp = new File(context.getCacheDir(), "inspect_" + System.currentTimeMillis() + ".zip");
        try {
            copyUriToFile(context, uri, tmp, listener, "1/2 读取文件");
            if (listener != null) {
                listener.onProgress("2/2 检查备份", -1, "正在读取包内容…");
            }
            BackupInfo info = inspectBackupFile(tmp);
            if (listener != null) {
                listener.onProgress("2/2 检查备份", 100,
                        "已识别 " + info.questionCount + " 题 · " + info.sessionCount + " 条记录");
            }
            return info;
        } finally {
            if (tmp.exists()) tmp.delete();
        }
    }

    /**
     * 读取备份失败的提示文案：带上选中的文件名（SAF 选错包时最容易被当成「包坏了」）。
     * displayName 拿不到就退回原名，不编造文件。
     */
    public static String describeInspectFailure(String displayName, String detail) {
        String d = (detail == null || detail.trim().isEmpty()) ? "无法读取这个文件" : detail.trim();
        if (displayName == null || displayName.trim().isEmpty()) return "读取备份失败：" + d;
        return "读取「" + displayName.trim() + "」失败：" + d;
    }

    /** 从已落地的 zip 读摘要：条目不落地、不解压图片，尺寸取中央目录记录 */
    static BackupInfo inspectBackupFile(File file) throws Exception {
        ZipFile zip;
        try {
            zip = new ZipFile(file);
        } catch (IOException e) {
            // 0 字节、截断、根本不是 zip：别把 zip file is empty 这种原文抛给用户
            throw new Exception(zipErrorText(e));
        }
        try {
            String json = null;
            String manifestText = null;
            String checkinsText = null;
            String attemptsText = null;
            int sessionEntries = 0;
            int imageEntries = 0;
            long bytes = 0;
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (entry.isDirectory()) continue;
                String name = entry.getName();
                if (EXPORT_JSON.equals(name)) {
                    json = readEntryText(zip, entry);
                } else if (MANIFEST_JSON.equals(name)) {
                    manifestText = readEntryText(zip, entry);
                } else if (CHECKINS_JSON.equals(name)) {
                    checkinsText = readEntryText(zip, entry);
                } else if (ATTEMPTS_JSON.equals(name)) {
                    attemptsText = readEntryText(zip, entry);
                } else if (name.startsWith(SESSIONS_PREFIX)) {
                    sessionEntries++;
                } else if (name.startsWith("images/")) {
                    imageEntries++;
                    long size = entry.getSize();
                    if (size > 0) bytes += size;
                }
            }
            return buildBackupInfo(json, manifestText, checkinsText, attemptsText,
                    sessionEntries, imageEntries, bytes);
        } catch (IOException e) {
            throw new Exception(zipErrorText(e));
        } finally {
            try {
                zip.close();
            } catch (IOException ignored) {
            }
        }
    }

    /** 与 inspectBackup 同口径，但只吃流，便于单测直接喂一个自造 zip */
    static BackupInfo inspectBackupStream(InputStream is) throws Exception {
        String json = null;
        String manifestText = null;
        String checkinsText = null;
        String attemptsText = null;
        int sessionEntries = 0;
        ZipInputStream zis = new ZipInputStream(is);
        try {
            ZipEntry entry;
            long bytes = 0;
            int imageEntries = 0;
            while ((entry = zis.getNextEntry()) != null) {
                String name = entry.getName();
                if (EXPORT_JSON.equals(name)) {
                    json = readEntryText(zis);
                } else if (MANIFEST_JSON.equals(name)) {
                    manifestText = readEntryText(zis);
                } else if (CHECKINS_JSON.equals(name)) {
                    checkinsText = readEntryText(zis);
                } else if (ATTEMPTS_JSON.equals(name)) {
                    attemptsText = readEntryText(zis);
                } else if (name.startsWith(SESSIONS_PREFIX) && !entry.isDirectory()) {
                    sessionEntries++;
                } else if (name.startsWith("images/") && !entry.isDirectory()) {
                    // 导出的包是 deflate + data descriptor，条目尺寸要读完这条数据才作数；
                    // 自己边读边数，空图片也能得到准确的 0，不会退化成「读不到」
                    imageEntries++;
                    bytes += drainEntry(zis);
                }
                zis.closeEntry();
            }
            return buildBackupInfo(json, manifestText, checkinsText, attemptsText,
                    sessionEntries, imageEntries, bytes);
        } catch (IOException e) {
            throw new Exception(zipErrorText(e));
        } finally {
            try {
                zis.close();
            } catch (IOException ignored) {
            }
        }
    }

    /**
     * 把 zip 底层的英文异常翻成用户能懂的口径：这是「包坏了」还是「包里没有题目」，
     * 用户看到中文才知道下一步该重新导出还是换个文件。
     */
    static String zipErrorText(Exception e) {
        String m = e == null ? null : e.getMessage();
        String lower = m == null ? "" : m.toLowerCase(java.util.Locale.ROOT);
        if (lower.contains("empty") || lower.contains("no entries")) {
            return "备份包为空（选中了 0 字节或没有内容的文件）";
        }
        if (lower.contains("central directory") || lower.contains("end header")
                || lower.contains("unexpected end") || lower.contains("truncated")) {
            return "备份包不完整（可能没有导出完）";
        }
        if (lower.contains("gzip") || lower.contains("zip") || lower.contains("crc")
                || lower.contains("inflate") || lower.contains("invalid entry")) {
            return "备份包已损坏或不是题库的 zip 文件";
        }
        return "备份包读取失败，文件可能已损坏";
    }

    /** 摘要组装：流式与 ZipFile 两条读法共用同一套口径 */
    private static BackupInfo buildBackupInfo(String json, String manifestText, String checkinsText,
                                              String attemptsText, int sessionEntries,
                                              int imageEntries, long bytes)
            throws Exception {
        BackupInfo info = new BackupInfo();
        if (json == null) throw new Exception("不是有效的题库文件（缺少 questions.json）");
        QuestionBank bank = new Gson().fromJson(json, QuestionBank.class);
        if (bank == null || bank.questions == null) throw new Exception("题库文件解析失败");
        info.bankId = bank.id;
        info.name = bank.name;
        info.exportedAt = bank.exportedAt;
        info.questionCount = bank.questions.size();
        // 老包没有清单：按旧口径「带进度、带日历（有条目才算）、不带会话」
        info.hasProgress = true;
        info.hasCheckins = checkinsText != null;
        info.hasSessions = false;
        if (manifestText != null) {
            try {
                com.google.gson.JsonObject mo =
                        com.google.gson.JsonParser.parseString(manifestText).getAsJsonObject();
                info.hasProgress = !mo.has("hasProgress") || mo.get("hasProgress").getAsBoolean();
                info.hasCheckins = checkinsText != null
                        && (!mo.has("hasCheckins") || mo.get("hasCheckins").getAsBoolean());
                info.hasSessions = sessionEntries > 0
                        && (!mo.has("hasSessions") || mo.get("hasSessions").getAsBoolean());
                info.hasAttempts = attemptsText != null
                        && (!mo.has("hasAttempts") || mo.get("hasAttempts").getAsBoolean());
            } catch (Exception ignored) {
                // 清单坏了就按老包口径，不影响导入
            }
        }
        info.sessionCount = info.hasSessions ? sessionEntries : 0;
        info.attemptCount = info.hasAttempts ? AttemptStore.countOf(attemptsText) : 0;
        info.checkinDates = info.hasCheckins
                ? CheckinStorage.dateKeysOf(checkinsText)
                : new java.util.ArrayList<String>();
        info.checkinCount = info.checkinDates.size();

        // 图片数以 questions.json 实际引用为准（zip 里可能残留没引用的条目）
        java.util.Set<String> distinct = new HashSet<>();
        for (Question q : bank.questions) {
            if (q == null) continue;
            addDistinct(distinct, q.contentImages);
            addDistinct(distinct, q.answerImages);
        }
        info.imageCount = distinct.size();
        // 有图条目就是它们的实际总长；条目缺失（json 引用了但包里没有）则没有东西可解压，记 0
        info.imageBytes = imageEntries > 0 ? bytes : 0;
        return info;
    }

    private static void addDistinct(Set<String> set, Collection<String> paths) {
        if (paths == null) return;
        for (String p : paths) {
            if (p != null && !p.isEmpty()) set.add(p);
        }
    }

    private static String readEntryText(ZipInputStream zis) throws IOException {
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int len;
        while ((len = zis.read(buf)) != -1) bos.write(buf, 0, len);
        return new String(bos.toByteArray(), "UTF-8");
    }

    /** 读完当前条目的全部数据，返回其解压后的字节数（空条目就是 0） */
    private static long drainEntry(ZipInputStream zis) throws IOException {
        byte[] buf = new byte[8192];
        long n = 0;
        int len;
        while ((len = zis.read(buf)) != -1) n += len;
        return n;
    }

    /** 从 ZipFile 条目读成文本（只用于 questions.json / backup.json / checkins.json 这类小条目） */
    private static String readEntryText(ZipFile zip, ZipEntry entry) throws IOException {
        InputStream in = zip.getInputStream(entry);
        try {
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int len;
            while ((len = in.read(buf)) != -1) bos.write(buf, 0, len);
            return new String(bos.toByteArray(), "UTF-8");
        } finally {
            try {
                in.close();
            } catch (IOException ignored) {
            }
        }
    }

    /**
     * 把 SAF 选中的文件整份复制到本机：流只能顺序读一次，后面要用 ZipFile 随机访问。
     * 有 SIZE 就按字节报确定进度，没有就只报已复制量（界面走不确定态）。
     */
    static long copyUriToFile(Context context, Uri uri, File dest, ProgressListener listener,
                              String step) throws Exception {
        long total = queryFileSize(context, uri);
        InputStream is = context.getContentResolver().openInputStream(uri);
        if (is == null) throw new Exception("无法读取所选文件");
        FileOutputStream fos = new FileOutputStream(dest);
        long copied = 0;
        long lastReport = 0;
        try {
            byte[] buf = new byte[64 * 1024];
            int len;
            if (listener != null) {
                listener.onProgress(step, percentOf(0, total), sizeDetail("已读取", 0, total));
            }
            while ((len = is.read(buf)) != -1) {
                fos.write(buf, 0, len);
                copied += len;
                // 每 1 MB 报一次，避免主线程被高频回调淹没
                if (listener != null && copied - lastReport >= 1024 * 1024) {
                    lastReport = copied;
                    listener.onProgress(step, percentOf(copied, total), sizeDetail("已读取", copied, total));
                }
            }
        } finally {
            try {
                fos.close();
            } catch (IOException ignored) {
            }
            try {
                is.close();
            } catch (IOException ignored) {
            }
        }
        if (listener != null) {
            listener.onProgress(step, percentOf(copied, total), sizeDetail("已读取", copied, total));
        }
        return copied;
    }

    /** 查询所选文件大小；拿不到返回 -1（进度条走不确定态） */
    static long queryFileSize(Context context, Uri uri) {
        Cursor cursor = null;
        try {
            cursor = context.getContentResolver().query(uri,
                    new String[]{OpenableColumns.SIZE}, null, null, null);
            if (cursor != null && cursor.moveToFirst()) {
                if (!cursor.isNull(0)) return cursor.getLong(0);
            }
        } catch (Exception ignored) {
        } finally {
            if (cursor != null) {
                try {
                    cursor.close();
                } catch (Exception ignored) {
                }
            }
        }
        return -1;
    }

    /** 百分比：total<=0 视为未知（-1） */
    static int percentOf(long done, long total) {
        if (total <= 0) return -1;
        int p = (int) (done * 100 / total);
        return Math.max(0, Math.min(100, p));
    }

    /** 字节量文案：61.4 MB */
    static String formatMb(long bytes) {
        if (bytes <= 0) return "0 MB";
        double mb = bytes / (1024.0 * 1024.0);
        return String.format(Locale.CHINA, "%.1f MB", mb);
    }

    /** 明细：有总量时「已读取 61.4 MB / 147.0 MB」，没有时只写已处理量 */
    static String sizeDetail(String prefix, long done, long total) {
        if (total > 0) return prefix + " " + formatMb(done) + " / " + formatMb(total);
        return prefix + " " + formatMb(done);
    }

    /** 备份包能覆盖的本机题库：同 id 优先，其次同名（多份时都列出来交给界面选） */
    public static List<BankInfo> findRestoreCandidates(Context context, BackupInfo info) {
        return RestoreMatch.pickCandidates(listBanks(context), info.bankId, info.name);
    }

    /** 导入 zip 题库文件（重名自动加「（2）」），返回导入后的题库 */
    public static QuestionBank importBank(Context context, Uri uri) throws Exception {
        return importBank(context, uri, null);
    }

    /** 导入 zip 题库文件，带进度回调（done/total，解压条目数与题目处理数两段上报） */
    public static QuestionBank importBank(Context context, Uri uri, ProgressListener listener) throws Exception {
        return importBankWithResult(context, uri, listener).bank;
    }

    /** 导入 zip 题库文件，返回题库本体与并入打卡条数。 */
    public static ImportResult importBankWithResult(Context context, Uri uri, ProgressListener listener) throws Exception {
        return importBankWithResult(context, uri, listener, null);
    }

    /**
     * 导入 zip；overwriteBankId 非空时按「覆盖还原」处理：沿用本机题库的 id、名称与创建时间，
     * 覆盖前归档该题库的 ACTIVE 会话并写入 7 天恢复点（旧题图片延迟删除）。
     */
    public static ImportResult importBankWithResult(Context context, Uri uri, ProgressListener listener,
                                                    String overwriteBankId) throws Exception {
        return importBankWithResult(context, uri, listener, overwriteBankId, null);
    }

    /**
     * 同上，selection 指定这次导入哪些内容（只对包里真有的项生效，null 视为全要）。
     * 未选进度 → 题目重置为 E；未选日历 → 完全不碰本机日历；未选历史 → 不并入会话。
     */
    public static ImportResult importBankWithResult(Context context, Uri uri, ProgressListener listener,
                                                    String overwriteBankId,
                                                    ImportSelection selection) throws Exception {
        if (overwriteBankId != null) flush(context);   // 旧题库的未落盘改动先写完，读到的才是最新一份
        File tmpDir = new File(context.getCacheDir(), "import_" + System.currentTimeMillis());
        tmpDir.mkdirs();
        try {
            // 这两组值在解压块里算出、出块后还要用，先声明在外面
            QuestionBank bank = null;
            ImportPlan plan = null;
            boolean packProgress = true;
            QuestionBank oldBank = null;
            // SAF 流只能顺序读一次：先整份复制到缓存文件，之后全走 ZipFile 随机访问
            File srcZip = new File(context.getCacheDir(), "import_" + System.currentTimeMillis() + ".zip");
            try {
                copyUriToFile(context, uri, srcZip, listener, "1/4 读取文件");
                ZipFile zip = new ZipFile(srcZip);
                try {
                    // 2/4 检查备份：只读中央目录与三个小 JSON，不解压图片
                    String jsonText = null;
                    String manifestText = null;
                    String checkinsText = null;
                    List<ZipEntry> payload = new ArrayList<>();
                    long payloadBytes = 0;
                    long payloadImageBytes = 0;
                    Enumeration<? extends ZipEntry> entries = zip.entries();
                    while (entries.hasMoreElements()) {
                        ZipEntry entry = entries.nextElement();
                        if (entry.isDirectory()) continue;
                        String name = entry.getName();
                        if (EXPORT_JSON.equals(name)) {
                            jsonText = readEntryText(zip, entry);
                            continue;
                        }
                        if (MANIFEST_JSON.equals(name)) {
                            manifestText = readEntryText(zip, entry);
                            continue;
                        }
                        if (CHECKINS_JSON.equals(name)) {
                            checkinsText = readEntryText(zip, entry);
                            continue;
                        }
                        payload.add(entry);
                        long size = entry.getSize();
                        if (size > 0) {
                            payloadBytes += size;
                            if (name.startsWith("images/")) payloadImageBytes += size;
                        }
                    }
                    if (listener != null) {
                        listener.onProgress("2/4 检查备份", -1, "已识别 " + payload.size() + " 个条目");
                    }
                    if (jsonText == null) throw new Exception("不是有效的题库文件（缺少 questions.json）");
                    // 三个小 JSON 先落盘，后面仍按文件读取，解析路径与原来完全一致
                    writeTextFile(new File(tmpDir, EXPORT_JSON), jsonText);
                    if (manifestText != null) writeTextFile(new File(tmpDir, MANIFEST_JSON), manifestText);
                    if (checkinsText != null) writeTextFile(new File(tmpDir, CHECKINS_JSON), checkinsText);

                    // 3/4 解压内容：按解压后的字节报进度，大图也不会一格停很久
                    long doneBytes = 0;
                    int doneEntries = 0;
                    if (listener != null) {
                        listener.onProgress("3/4 解压内容", percentOf(0, payloadBytes),
                                sizeDetail("已解压", 0, payloadBytes) + " · 0 / " + payload.size() + " 个文件");
                    }
                    for (ZipEntry entry : payload) {
                        File out = new File(tmpDir, entry.getName());
                        if (!isInsideDir(tmpDir, out)) {
                            // 压缩包条目带 ../ 或绝对路径：跳过，绝不写到临时目录外面（Zip Slip）
                            Log.w(TAG, "skip unsafe zip entry: " + entry.getName());
                        } else {
                            out.getParentFile().mkdirs();
                            InputStream in = zip.getInputStream(entry);
                            FileOutputStream fos = new FileOutputStream(out);
                            long entryBytes = 0;
                            try {
                                byte[] buf = new byte[64 * 1024];
                                int len;
                                while ((len = in.read(buf)) != -1) {
                                    fos.write(buf, 0, len);
                                    entryBytes += len;
                                }
                            } finally {
                                try {
                                    fos.close();
                                } catch (IOException ignored) {
                                }
                                try {
                                    in.close();
                                } catch (IOException ignored) {
                                }
                            }
                            doneBytes += entryBytes;
                        }
                        doneEntries++;
                        if (listener != null) {
                            listener.onProgress("3/4 解压内容", percentOf(doneBytes, payloadBytes),
                                    sizeDetail("已解压", doneBytes, payloadBytes)
                                            + " · " + doneEntries + " / " + payload.size() + " 个文件");
                        }
                    }

                    File jsonFile = new File(tmpDir, EXPORT_JSON);
                    bank = new Gson().fromJson(readFile(jsonFile), QuestionBank.class);
                    if (bank == null || bank.questions == null) throw new Exception("题库文件解析失败");
                    normalizeStreaks(bank);   // 旧包没有 streak：按等级反推后再参与调度

                    BackupManifest manifest = readManifest(new File(tmpDir, MANIFEST_JSON));
                    packProgress = manifest == null || manifest.hasProgress;
                    boolean packCheckins = manifest == null
                            ? new File(tmpDir, CHECKINS_JSON).exists()
                            : manifest.hasCheckins && new File(tmpDir, CHECKINS_JSON).exists();
                    boolean packSessions = manifest == null
                            ? false : manifest.hasSessions && new File(tmpDir, "sessions").exists();
                    // 老包既没有清单也没有 attempts.jsonl，这里自然为 false，按「只还原题目」处理
                    boolean packAttempts = manifest == null
                            ? new File(tmpDir, ATTEMPTS_JSON).exists()
                            : manifest.hasAttempts && new File(tmpDir, ATTEMPTS_JSON).exists();
                    plan = resolveImportPlan(packProgress, packCheckins, packSessions, selection);
                    plan.attempts = plan.attempts && packAttempts;
                    if (!plan.progress) stripProgress(bank);

                    bank.exportedAt = bank.exportedAt > 0 ? bank.exportedAt : System.currentTimeMillis();

                    if (overwriteBankId != null) {
                        oldBank = readBankFile(bankFile(context, overwriteBankId));
                        if (oldBank == null) throw new Exception("要覆盖的题库已不存在");
                        bank.id = oldBank.id;
                        bank.name = oldBank.name;
                        bank.createdAt = oldBank.createdAt;
                        long now = System.currentTimeMillis();
                        bank.updatedAt = now;
                        // 会话里记的是题 id + 进度，覆盖后这些题可能已不在，先把这一轮归档掉
                        ReviewSession active = SessionStorage.getActive(context, oldBank.id);
                        if (active != null) SessionStorage.archive(context, active, ReviewSession.STATUS_ABANDONED);
                    } else {
                        bank.name = uniqueBankName(context, resolveImportBaseName(context, uri, bank.name));
                        bank.id = UUID.randomUUID().toString();
                        long now = System.currentTimeMillis();
                        bank.createdAt = now;
                        bank.updatedAt = now;
                    }

                    // 图片重写：zip 内相对路径 → 本机私有目录绝对路径（加题库 id 前缀防重名）
                    File imagesDir = context.getDir(IMAGES_DIR, Context.MODE_PRIVATE);
                    Map<String, String> pathMap = new HashMap<>();
                    int totalQ = bank.questions.size();
                    long totalImageBytes = payloadImageBytes;
                    long copiedImageBytes = 0;
                    if (listener != null) {
                        listener.onProgress("4/4 写入题库", percentOf(0, totalQ),
                                "已写入 0 / " + totalQ + " 题 · "
                                        + sizeDetail("图片", 0, totalImageBytes));
                    }
                    int doneQ = 0;
                    for (Question q : bank.questions) {
                        long qBytes = imageBytesIn(tmpDir, q.contentImages)
                                + imageBytesIn(tmpDir, q.answerImages);
                        q.contentImages = rewriteImagePaths(imagesDir, bank.id, q.contentImages, tmpDir, pathMap);
                        q.answerImages = rewriteImagePaths(imagesDir, bank.id, q.answerImages, tmpDir, pathMap);
                        doneQ++;
                        copiedImageBytes += qBytes;
                        if (listener != null) {
                            listener.onProgress("4/4 写入题库", percentOf(doneQ, totalQ),
                                    "已写入 " + doneQ + " / " + totalQ + " 题 · "
                                            + sizeDetail("图片", copiedImageBytes, totalImageBytes));
                        }
                    }

                } finally {
                    try {
                        zip.close();
                    } catch (IOException ignored) {
                    }
                }
            } catch (IOException e) {
                throw new Exception(zipErrorText(e));
            } finally {
                if (srcZip.exists()) srcZip.delete();
            }

            // 打卡记录分两条口径：
            //   覆盖还原 → 日历以包为准整份替换（与题库内容同一语义，撤销回滚整份快照）；
            //   新建题库 → 仍按日期合并、本地优先，不拿新题库去改写本机设备状态。
            // 包里没有合法日期（空文件/空对象/坏 JSON）时两条口径都不动本机，也不拍快照。
            String checkinsBefore = null;
            String checkinsReplaceText = null;
            int checkinCount = 0;
            boolean checkinsReplaced = false;
            if (plan.checkins) {
                try {
                    File checkinFile = new File(tmpDir, CHECKINS_JSON);
                    if (checkinFile.exists()) {
                        String incoming = readFile(checkinFile);
                        if (CheckinStorage.countDays(incoming) > 0) {
                            checkinsBefore = CheckinStorage.exportJson(context);
                            if (oldBank != null) {
                                // 覆盖路径先留文本，等题库写成功后再整份替换，避免写库失败却已改掉日历
                                checkinsReplaceText = incoming;
                            } else {
                                checkinCount = CheckinStorage.mergeImportJson(context, incoming);
                            }
                        }
                    }
                } catch (Exception ignored) {
                    Log.w(TAG, "skip importing checkins.json", ignored);
                }
            }

            // 复习会话：只收已归档的，ACTIVE 一律跳过；题库 id/名称改成目标题库，同 id 已存在则跳过
            List<String> importedSessionIds = new ArrayList<>();
            if (plan.sessions) {
                importedSessionIds = importSessions(context, new File(tmpDir, "sessions"), bank);
            }
            // 包里的历史可能比「复习记录上限」多：导入完立即按当前上限裁一次，超出部分不再留在磁盘上
            int trimmedSessions = SessionStorage.trimBankNow(context, bank.id);

            // 逐次作答流水：覆盖路径先把旧流水留住（撤销时整份写回），再按包内条目替换
            String attemptsBefore = null;
            boolean attemptsTouched = false;
            int attemptCount = 0;
            if (oldBank != null && (plan.attempts || !plan.progress)) {
                AttemptStore.flush();   // 排队中的旧行先落盘，快照才完整
                attemptsBefore = AttemptStore.exportJson(context, oldBank.id, null);
            }

            writeBankNow(context, bank);
            if (plan.attempts) {
                File attemptFile = new File(tmpDir, ATTEMPTS_JSON);
                if (attemptFile.exists()) {
                    Set<String> qids = new HashSet<>();
                    for (Question q : bank.questions) {
                        if (q != null && q.id != null) qids.add(q.id);
                    }
                    attemptCount = AttemptStore.replaceWith(context, bank.id, readFile(attemptFile), qids);
                    attemptsTouched = true;
                }
            } else if (oldBank != null && !plan.progress) {
                // 用户选了不带进度：题库整体回到全 E，旧流水不再对应任何作答，一并清掉
                AttemptStore.replaceWith(context, bank.id, "", null);
                attemptsTouched = true;
            }
            if (oldBank != null) {
                if (checkinsReplaceText != null) {
                    int written = CheckinStorage.replaceAllJson(context, checkinsReplaceText);
                    checkinsReplaced = written > 0;
                    checkinCount = written;
                }
                // 覆盖成功后才写恢复点：万一写库失败，旧题库与旧图都还在，不需要撤销入口。
                // 日历只在真的替换成功时才记快照，否则撤销里那行「整份回退」会误导。
                writeRestoreStash(context, oldBank,
                        checkinsReplaced ? checkinsBefore : null, importedSessionIds,
                        attemptsTouched, attemptsBefore);
                synchronized (WRITE_LOCK) {
                    pendingWrites.remove(bank.id);
                }
                if (bank.id.equals(readCurrentBankId(context))) cacheBank = bank;
            }
            ImportResult result = new ImportResult();
            result.bank = bank;
            result.overwritten = oldBank != null;
            result.checkinCount = Math.max(0, checkinCount);
            result.checkinsReplaced = checkinsReplaced;
            result.sessionCount = importedSessionIds.size();
            result.trimmedSessions = trimmedSessions;
            result.attemptCount = Math.max(0, attemptCount);
            result.hasProgress = plan.progress;
            result.packHasProgress = packProgress;
            return result;
        } finally {
            deleteRecursive(tmpDir);
        }
    }

    /** 读取包内清单；没有或解析失败返回 null（调用方按老包口径处理） */
    private static BackupManifest readManifest(File file) {
        if (file == null || !file.exists()) return null;
        try {
            com.google.gson.JsonObject o =
                    com.google.gson.JsonParser.parseString(readFile(file)).getAsJsonObject();
            BackupManifest m = new BackupManifest();
            if (!o.has("version")) m.version = 1;
            m.hasProgress = !o.has("hasProgress") || o.get("hasProgress").getAsBoolean();
            m.hasCheckins = o.has("hasCheckins") && o.get("hasCheckins").getAsBoolean();
            m.hasSessions = o.has("hasSessions") && o.get("hasSessions").getAsBoolean();
            m.hasAttempts = o.has("hasAttempts") && o.get("hasAttempts").getAsBoolean();
            return m;
        } catch (Exception e) {
            Log.w(TAG, "skip corrupt backup.json", e);
            return null;
        }
    }

    /** 把包内 sessions/ 里的已归档会话并入本机，返回实际写入的会话 id 列表 */
    private static List<String> importSessions(Context context, File dir, QuestionBank bank) {
        List<String> ids = new ArrayList<>();
        File[] files = dir.listFiles((d, n) -> n.endsWith(".json"));
        if (files == null) return ids;
        Gson gson = new Gson();
        for (File f : files) {
            try {
                ReviewSession s = gson.fromJson(readFile(f), ReviewSession.class);
                if (s == null || s.id == null) continue;
                if (ReviewSession.STATUS_ACTIVE.equals(s.status)) continue;   // 半截会话不跨设备
                if (SessionStorage.exists(context, s.id)) continue;            // 同一份记录不重复导入
                s.bankId = bank.id;
                s.bankName = bank.name;
                SessionStorage.save(context, s);
                ids.add(s.id);
            } catch (Exception e) {
                Log.w(TAG, "skip corrupt session in backup: " + f.getName(), e);
            }
        }
        return ids;
    }

    // ==================== 覆盖还原的恢复点 ====================

    /** 恢复点摘要（界面显示「上次覆盖：数学，剩 6 天」） */
    public static class RestorePoint {
        public String bankId;
        public String bankName;
        public int questionCount;
        public long coveredAt;
        public long expireAt;
        public int remainingDays;
        /** 这次覆盖并入过打卡记录：撤销会整份回滚日历 */
        public boolean rollbackCheckins;
        /** 这次覆盖并入过复习会话：撤销会删掉这些记录 */
        public int importedSessions;
    }

    /** 恢复点落盘结构：旧题库整份 + 旧图清单（7 天内清扫跳过这些图） */
    static class RestoreStash {
        public long coveredAt;
        public long expireAt;
        public String bankId;
        public String bankName;
        public int questionCount;
        public List<String> retiredImages = new ArrayList<>();
        public QuestionBank bank;
        /** 导入前的日历快照；null 表示这次导入没带日历，撤销不动日历 */
        public String checkinsBefore;
        /** 本次导入的会话 id，撤销时逐条删掉 */
        public List<String> importedSessionIds = new ArrayList<>();
        /** 本次导入替换过作答流水：撤销时整份写回下面的快照 */
        public boolean attemptsTouched;
        /** 覆盖前的流水原文；null / 空串表示覆盖前没有历史，撤销后也为空 */
        public String attemptsBefore;
    }

    private static File restoreDir(Context context) {
        return new File(savesDir(context), RESTORE_DIR);
    }

    private static File restoreFile(Context context) {
        return new File(restoreDir(context), RESTORE_FILE);
    }

    private static void writeRestoreStash(Context context, QuestionBank oldBank,
                                          String checkinsBefore, List<String> sessionIds,
                                          boolean attemptsTouched, String attemptsBefore) {
        RestoreStash stash = new RestoreStash();
        stash.coveredAt = System.currentTimeMillis();
        stash.expireAt = stash.coveredAt + RESTORE_TTL_MS;
        stash.bankId = oldBank.id;
        stash.bankName = oldBank.name;
        stash.questionCount = oldBank.questions == null ? 0 : oldBank.questions.size();
        stash.retiredImages = imagePathsOf(oldBank);
        stash.bank = oldBank;
        stash.checkinsBefore = checkinsBefore;
        if (sessionIds != null) stash.importedSessionIds = new ArrayList<>(sessionIds);
        stash.attemptsTouched = attemptsTouched;
        stash.attemptsBefore = attemptsBefore;

        File dir = restoreDir(context);
        deleteRecursive(dir);
        dir.mkdirs();
        File tmp = new File(dir, RESTORE_FILE + ".tmp");
        try {
            FileOutputStream fos = new FileOutputStream(tmp);
            try {
                fos.write(new Gson().toJson(stash).getBytes("UTF-8"));
            } finally {
                fos.close();
            }
            if (!tmp.renameTo(restoreFile(context))) throw new IOException("rename failed");
        } catch (IOException e) {
            tmp.delete();
            Log.e(TAG, "write restore stash failed", e);
        }
    }

    private static RestoreStash readRestoreStash(Context context) {
        File f = restoreFile(context);
        if (!f.exists()) return null;
        try {
            RestoreStash stash = new Gson().fromJson(readFile(f), RestoreStash.class);
            if (stash != null) normalizeStreaks(stash.bank);   // 恢复点可能来自旧备份包
            return stash;
        } catch (Exception e) {
            return null;
        }
    }

    /** 当前可撤销的恢复点；过期自动清掉（图随即交给孤儿清扫） */
    public static RestorePoint getPendingRestore(Context context) {
        RestoreStash stash = readRestoreStash(context);
        if (stash == null || stash.bank == null) return null;
        long now = System.currentTimeMillis();
        if (!RestoreMatch.isRestoreAlive(stash.expireAt, now)) {
            deleteRecursive(restoreDir(context));
            return null;
        }
        RestorePoint p = new RestorePoint();
        p.bankId = stash.bankId;
        p.bankName = stash.bankName;
        p.questionCount = stash.questionCount;
        p.coveredAt = stash.coveredAt;
        p.expireAt = stash.expireAt;
        p.remainingDays = RestoreMatch.remainingDays(stash.expireAt, now);
        p.rollbackCheckins = stash.checkinsBefore != null;
        p.importedSessions = stash.importedSessionIds == null ? 0 : stash.importedSessionIds.size();
        return p;
    }

    /** 撤销上一次覆盖还原：删掉本次导入新增的图，把旧题库写回去，然后清掉恢复点 */
    public static void undoLastRestore(Context context) throws Exception {
        flush(context);
        RestoreStash stash = readRestoreStash(context);
        if (stash == null || stash.bank == null) throw new Exception("没有可撤销的还原");
        QuestionBank restored = stash.bank;
        restored.updatedAt = System.currentTimeMillis();

        QuestionBank current = readBankFile(bankFile(context, stash.bankId));
        List<String> nowPaths = current == null ? new ArrayList<>() : imagePathsOf(current);
        List<String> keepPaths = imagePathsOf(restored);
        File imagesDir = context.getDir(IMAGES_DIR, Context.MODE_PRIVATE);
        for (String p : RestoreMatch.difference(nowPaths, keepPaths)) {
            deleteImage(context, imagesDir, p);
        }

        writeBankNow(context, restored);
        synchronized (WRITE_LOCK) {
            pendingWrites.remove(restored.id);
        }
        if (restored.id.equals(readCurrentBankId(context))) cacheBank = restored;

        // 本轮导入并入的日历整份回滚；并入的复习会话逐条删掉
        if (stash.checkinsBefore != null) {
            CheckinStorage.replaceAllJson(context, stash.checkinsBefore);
        }
        // 作答流水：导入时被包内那份额外覆盖过，这里整份写回覆盖前的快照
        if (stash.attemptsTouched) {
            AttemptStore.replaceWith(context, stash.bankId,
                    stash.attemptsBefore == null ? "" : stash.attemptsBefore, null);
        }
        if (stash.importedSessionIds != null) {
            for (String id : stash.importedSessionIds) {
                try {
                    SessionStorage.remove(context, id);
                } catch (Exception e) {
                    Log.w(TAG, "undo: drop imported session failed: " + id, e);
                }
            }
        }
        deleteRecursive(restoreDir(context));
    }

    private static List<String> imagePathsOf(QuestionBank bank) {
        List<String> out = new ArrayList<>();
        if (bank == null || bank.questions == null) return out;
        Set<String> seen = new HashSet<>();
        for (Question q : bank.questions) {
            if (q == null) continue;
            collectImagePaths(out, seen, q.contentImages);
            collectImagePaths(out, seen, q.answerImages);
        }
        return out;
    }

    private static void collectImagePaths(List<String> out, Set<String> seen, Collection<String> paths) {
        if (paths == null) return;
        for (String p : paths) {
            if (p != null && !p.isEmpty() && seen.add(p)) out.add(p);
        }
    }

    // ==================== 内部实现 ====================

    /** target 的规范路径是否位于 dir 之内（解压前用于拦住 Zip Slip）；包级可见以便单测 */
    static boolean isInsideDir(File dir, File target) {
        try {
            String base = dir.getCanonicalPath() + File.separator;
            return target.getCanonicalPath().startsWith(base);
        } catch (IOException e) {
            return false;
        }
    }

    /** 确保存在一个可用的当前题库（含旧数据迁移与兜底新建） */
    private static void ensureBankExists(Context context) {
        ReviewSchedule.sync(context);   // 复习节奏跟着设置走，读题库前先对齐一次
        if (cacheBank != null) return;

        migrateV3AllBanks(context);   // 老 A（永久毕业）→ S 长期抽查，只跑一次
        migrateV4AllBanks(context);   // 把 v3 批量升 S 的题到期时间错峰打散，只跑一次
        migrateV5AllBanks(context);   // 修正 v4 错峰方向（updateTime=上次复习时间），只跑一次
        migrateV6AllBanks(context);   // 从历史会话回填「上次结果」，只跑一次
        migrateV7Attempts(context);   // 历史会话拆成逐次作答流水，只跑一次

        String currentId = readCurrentBankId(context);
        if (currentId != null && bankFile(context, currentId).exists()) {
            cacheBank = readBankFile(bankFile(context, currentId));
            if (cacheBank != null) return;
        }

        migrateIfNeeded(context);
        if (cacheBank != null) return;

        File[] files = savesDir(context).listFiles((d, n) -> n.endsWith(".json"));
        if (files != null && files.length > 0) {
            String first = files[0].getName().replace(".json", "");
            setCurrentBankId(context, first);
            cacheBank = readBankFile(bankFile(context, first));
            if (cacheBank != null) return;
        }

        cacheBank = createBankInternal(context, "我的题库");
        setCurrentBankId(context, cacheBank.id);
    }

    /** 旧版单文件数据 → 迁移为「我的题库」（只迁移一次） */
    private static void migrateIfNeeded(Context context) {
        SharedPreferences sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (sp.getBoolean(KEY_MIGRATED, false)) return;

        File old = new File(context.getFilesDir(), OLD_FILE);
        if (!old.exists()) {
            sp.edit().putBoolean(KEY_MIGRATED, true).apply();
            return;
        }
        try {
            String json = readFile(old);
            Type type = new TypeToken<List<Question>>() {}.getType();
            List<Question> questions = new Gson().fromJson(json, type);
            if (questions == null) questions = new ArrayList<>();

            QuestionBank bank = new QuestionBank();
            bank.id = UUID.randomUUID().toString();
            bank.name = "我的题库";
            long now = System.currentTimeMillis();
            bank.createdAt = now;
            bank.updatedAt = now;
            bank.questions = questions;
            normalizeStreaks(bank);        // 旧单文件没有 streak，先按等级补齐
            writeBankNow(context, bank);   // 一次性迁移，留在当前线程写完再继续
            setCurrentBankId(context, bank.id);
            cacheBank = bank;
            sp.edit().putBoolean(KEY_MIGRATED, true).apply();
        } catch (Exception e) {
            Log.w(TAG, "legacy questions migration failed", e);
        }
    }

    /**
     * v3 迁移：旧版「A = 永久毕业、不再安排」的题，升级为 S（30 天长期抽查）。
     * 时间戳统一重置为「30 天后到期」——升级当天不涌题，之后按 S=30 天节奏走。
     * 对磁盘上每一个题库文件执行一次，完成后打标记，只跑这一次。
     */
    private static void migrateV3AllBanks(Context context) {
        SharedPreferences sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (sp.getBoolean(KEY_MIGRATED_V3, false)) return;

        long future = System.currentTimeMillis() + S_INTERVAL_DAYS * 24L * 3600 * 1000;
        File[] files = savesDir(context).listFiles((d, n) -> n.endsWith(".json"));
        if (files != null) {
            for (File f : files) {
                QuestionBank b = readBankFile(f);
                if (b == null || b.questions == null) continue;
                boolean changed = false;
                for (Question q : b.questions) {
                    if ("A".equals(q.status)) {
                        q.status = "S";
                        q.updateTime = future;
                        changed = true;
                    }
                }
                if (changed) writeBankNow(context, b);
            }
        }
        sp.edit().putBoolean(KEY_MIGRATED_V3, true).apply();
    }

    /**
     * v4 迁移：v3 把 64 道 A→S 的题 updateTime 全设成了同一个「30 天后」值，
     * 导致 S 补位机制空转 30 天、到期日又集体撞车。这里把所有 S 题的到期时间
     * 在「昨天 ~ 今天+30 天」内随机打散：少量已逾期的今天就进队列，之后每天自然
     * 到期 2~3 道，由 S 补位（≥1、≤预算 5%）平滑接住。只跑一次。
     */
    private static void migrateV4AllBanks(Context context) {
        SharedPreferences sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (sp.getBoolean(KEY_MIGRATED_V4, false)) return;

        long now = System.currentTimeMillis();
        long dayMs = 24L * 3600 * 1000;
        java.util.Random rnd = new java.util.Random();
        File[] files = savesDir(context).listFiles((d, n) -> n.endsWith(".json"));
        if (files != null) {
            for (File f : files) {
                QuestionBank b = readBankFile(f);
                if (b == null || b.questions == null) continue;
                boolean changed = false;
                for (Question q : b.questions) {
                    if ("S".equals(q.status)) {
                        int offsetDays = rnd.nextInt(S_INTERVAL_DAYS + 2) - 1; // -1..30
                        long jitter = (long) (rnd.nextDouble() * dayMs);      // 当天内随机时刻
                        q.updateTime = now + offsetDays * dayMs + jitter;
                        changed = true;
                    }
                }
                if (changed) writeBankNow(context, b);
            }
        }
        sp.edit().putBoolean(KEY_MIGRATED_V4, true).apply();
    }

    /**
     * v5 迁移：修正 v4 的错峰方向。updateTime 的语义是「上次复习时间」，
     * isDue 判据是 daysSince(updateTime) >= 30，所以要让 S 题在未来 0~30 天内
     * 滚动到期，应把 updateTime 设为「30 天前 + waitDays」，而不是 v4 误设的「未来时间」。
     * waitDays=0 → 今天到期；waitDays=30 → 30 天后到期。只跑一次。
     */
    private static void migrateV5AllBanks(Context context) {
        SharedPreferences sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (sp.getBoolean(KEY_MIGRATED_V5, false)) return;

        long now = System.currentTimeMillis();
        long dayMs = 24L * 3600 * 1000;
        java.util.Random rnd = new java.util.Random();
        File[] files = savesDir(context).listFiles((d, n) -> n.endsWith(".json"));
        if (files != null) {
            for (File f : files) {
                QuestionBank b = readBankFile(f);
                if (b == null || b.questions == null) continue;
                boolean changed = false;
                for (Question q : b.questions) {
                    if ("S".equals(q.status)) {
                        int waitDays = rnd.nextInt(S_INTERVAL_DAYS + 1); // 0..30，还有几天到期
                        long jitter = (long) (rnd.nextDouble() * dayMs);
                        q.updateTime = now - S_INTERVAL_DAYS * dayMs + waitDays * dayMs + jitter;
                        changed = true;
                    }
                }
                if (changed) writeBankNow(context, b);
            }
        }
        sp.edit().putBoolean(KEY_MIGRATED_V5, true).apply();
    }

    /**
     * v6 迁移：从历史复习会话回填 {@link Question#lastResult}。
     *
     * <p>「上次：」以前只现查当前会话，跨轮次查不到就永远显示「首次复习」。
     * 新版本改为作答时落字段，但老题库的历史结果只在会话记录里，这里一次性回填：
     * 取每道题所有会话里 answeredAt 最新的那条，斩题（EXCLUDED）不算作答结果、跳过。
     * 只跑一次；之后由作答提交维护。
     */
    private static void migrateV6AllBanks(Context context) {
        SharedPreferences sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (sp.getBoolean(KEY_MIGRATED_V6, false)) return;

        Map<String, String> resultById = latestResultsByQuestion(SessionStorage.loadAll(context));
        if (!resultById.isEmpty()) {
            File[] files = savesDir(context).listFiles((d, n) -> n.endsWith(".json"));
            if (files != null) {
                for (File f : files) {
                    QuestionBank b = readBankFile(f);
                    if (b == null || b.questions == null) continue;
                    boolean changed = false;
                    for (Question q : b.questions) {
                        if (q == null || q.id == null) continue;
                        if (q.lastResult != null && !q.lastResult.isEmpty()) continue;
                        String r = resultById.get(q.id);
                        if (r != null) {
                            q.lastResult = r;
                            changed = true;
                        }
                    }
                    if (changed) writeBankNow(context, b);
                }
            }
        }
        sp.edit().putBoolean(KEY_MIGRATED_V6, true).apply();
    }

    /**
     * v7 迁移：把历史复习会话里的逐次作答拆进流水文件（{@code attempts_<bankId>.jsonl}）。
     * 会话按每库 100 条裁剪、只随「带会话」备份导出，流水则是只追加、按题可查；
     * 回填后老数据不必等下一次作答才出现。只跑一次。
     */
    private static void migrateV7Attempts(Context context) {
        SharedPreferences sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (sp.getBoolean(KEY_MIGRATED_V7, false)) return;
        int n = AttemptStore.backfill(context, SessionStorage.loadAll(context));
        sp.edit().putBoolean(KEY_MIGRATED_V7, true).apply();
        if (n > 0) Log.i(TAG, "v7 backfill attempts: " + n);
    }

    /**
     * 把历史会话压成「每题最近一次作答结果」：questionId → RESULT_*。
     * 未作答（result/answeredAt 空）与斩题（EXCLUDED，退出动作不是作答）都不计入。
     */
    static Map<String, String> latestResultsByQuestion(List<ReviewSession> sessions) {
        Map<String, String> resultById = new HashMap<>();
        if (sessions == null) return resultById;
        Map<String, Long> atById = new HashMap<>();
        for (ReviewSession s : sessions) {
            if (s == null || s.items == null) continue;
            for (ReviewSession.Item it : s.items) {
                if (it == null || it.questionId == null || it.answeredAt <= 0) continue;
                if (it.result == null || ReviewSession.RESULT_EXCLUDED.equals(it.result)) continue;
                Long prev = atById.get(it.questionId);
                if (prev == null || it.answeredAt > prev) {
                    atById.put(it.questionId, it.answeredAt);
                    resultById.put(it.questionId, it.result);
                }
            }
        }
        return resultById;
    }

    private static QuestionBank createBankInternal(Context context, String name) {
        QuestionBank b = new QuestionBank();
        b.id = UUID.randomUUID().toString();
        b.name = (name == null || name.trim().isEmpty()) ? "未命名题库" : name.trim();
        long now = System.currentTimeMillis();
        b.createdAt = now;
        b.updatedAt = now;
        b.questions = new ArrayList<>();
        writeBankNow(context, b);   // 新题库是个空文件，写完再返回，保证文件确实存在
        return b;
    }

    /** 导入命名：优先取压缩包文件名（去掉 .zip 后缀），取不到再用包内 JSON 名，最后兜底「导入题库」 */
    private static String resolveImportBaseName(Context context, Uri uri, String jsonName) {
        Cursor cursor = null;
        try {
            cursor = context.getContentResolver().query(uri,
                    new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null);
            if (cursor != null && cursor.moveToFirst()) {
                int idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) {
                    String display = cursor.getString(idx);
                    if (display != null) {
                        display = display.trim();
                        int dot = display.toLowerCase(Locale.ROOT).lastIndexOf(".zip");
                        if (dot > 0) display = display.substring(0, dot).trim();
                        if (!display.isEmpty()) return display;
                    }
                }
            }
        } catch (Exception ignored) {
            // 查询失败时回退到包内 JSON 名
        } finally {
            if (cursor != null) cursor.close();
        }
        if (jsonName != null && !jsonName.trim().isEmpty()) return jsonName.trim();
        return "导入题库";
    }

    /** 重名自动加「（2）」「（3）」… */
    private static String uniqueBankName(Context context, String name) {
        Set<String> names = new HashSet<>();
        for (BankInfo info : listBanks(context)) names.add(info.name);
        if (!names.contains(name)) return name;
        int i = 2;
        while (names.contains(name + "（" + i + "）")) i++;
        return name + "（" + i + "）";
    }

    private static Question cloneWithRelativeImages(Question q, Map<String, String> imageMap) {
        Question nq = new Question(q.content, q.answer);
        nq.id = q.id;
        nq.status = q.status;
        nq.updateTime = q.updateTime;
        nq.excluded = q.excluded;
        nq.favorite = q.favorite;
        nq.encounterCount = q.encounterCount;
        // 熟练度真档位与模糊偏移是「进度」的一部分：漏抄会让 S 的 6/7 档在导入时被压回 5 档，
        // 模糊攒下的提前量也会归零
        nq.streak = q.streak;
        nq.dueShiftDays = q.dueShiftDays;
        nq.lastResult = q.lastResult;
        nq.contentImages = new ArrayList<>();
        if (q.contentImages != null) {
            for (String p : q.contentImages) nq.contentImages.add(toRelativePath(p, imageMap));
        }
        nq.answerImages = new ArrayList<>();
        if (q.answerImages != null) {
            for (String p : q.answerImages) nq.answerImages.add(toRelativePath(p, imageMap));
        }
        return nq;
    }

    private static String toRelativePath(String absPath, Map<String, String> imageMap) {
        if (absPath == null || absPath.isEmpty()) return absPath;
        String rel = imageMap.get(absPath);
        if (rel == null) {
            rel = "images/" + new File(absPath).getName();
            imageMap.put(absPath, rel);
        }
        return rel;
    }

    /** 把 zip 内的相对图片路径重写为本地私有目录绝对路径 */
    private static List<String> rewriteImagePaths(File imagesDir, String bankId, List<String> paths,
                                                  File tmpDir, Map<String, String> pathMap) throws IOException {
        List<String> result = new ArrayList<>();
        if (paths == null) return result;
        for (String rel : paths) {
            if (rel == null || rel.isEmpty()) continue;
            String newPath = pathMap.get(rel);
            if (newPath == null) {
                File src = new File(tmpDir, rel);
                if (!src.exists()) continue; // 图片缺失则跳过，不阻断导入
                File dest = new File(imagesDir, bankId + "_" + src.getName());
                int i = 1;
                while (dest.exists()) {
                    dest = new File(imagesDir, bankId + "_" + src.getName() + "_" + (i++));
                }
                copyFile(src, dest);
                newPath = dest.getAbsolutePath();
                pathMap.put(rel, newPath);
            }
            result.add(newPath);
        }
        return result;
    }

    /** 删除题目关联的所有图片（仅限应用私有 images 目录内） */
    private static void deleteQuestionImages(Context context, Question question) {
        try {
            File imagesDir = context.getDir(IMAGES_DIR, Context.MODE_PRIVATE);
            if (question.contentImages != null) {
                for (String path : question.contentImages) deleteImage(context, imagesDir, path);
            }
            if (question.answerImages != null) {
                for (String path : question.answerImages) deleteImage(context, imagesDir, path);
            }
        } catch (Exception e) {
            Log.w(TAG, "delete question images failed", e);
        }
    }

    private static void deleteImage(Context context, File imagesDir, String path) {
        if (path == null || path.isEmpty()) return;
        File f = new File(path);
        if (!f.exists()) return;
        try {
            if (f.getCanonicalPath().startsWith(imagesDir.getCanonicalPath())) {
                f.delete();
                ImageLoader.dropThumbsFor(context, path);   // 原图没了，列表缩略图缓存也别留着
            }
        } catch (IOException e) {
            Log.w(TAG, "delete private image failed: " + path, e);
        }
    }

    // ==================== 文件 IO ====================

    private static File savesDir(Context context) {
        return context.getDir(SAVES_DIR, Context.MODE_PRIVATE);
    }

    private static File bankFile(Context context, String bankId) {
        return new File(savesDir(context), bankId + ".json");
    }

    private static void writeBankNow(Context context, QuestionBank bank) {
        File target = bankFile(context, bank.id);
        File tmp = new File(target.getParentFile(), target.getName() + ".tmp");
        try {
            FileOutputStream fos = new FileOutputStream(tmp);
            try {
                fos.write(new Gson().toJson(bank).getBytes("UTF-8"));
            } finally {
                fos.close();
            }
            // 先写临时文件再改名：中途崩溃时原题库文件仍然完好
            if (!tmp.renameTo(target)) {
                if (target.exists()) target.delete();
                if (!tmp.renameTo(target)) throw new IOException("rename failed: " + target);
            }
        } catch (IOException e) {
            tmp.delete();
            Log.e(TAG, "write bank file failed: " + target, e);
        }
    }

    private static QuestionBank readBankFile(File f) {
        try {
            QuestionBank bank = new Gson().fromJson(readFile(f), QuestionBank.class);
            normalizeStreaks(bank);
            return bank;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 读盘 / 导入 / 恢复点之后的一次性对齐，具体做法随复习节奏而定：
     * 连续答对优先把等级对齐到 streak；等级优先只补 streak，不动等级。
     * 详见 {@link ReviewSchedule}。
     */
    static void normalizeStreaks(QuestionBank bank) {
        ReviewSchedule.current().normalize(bank);
    }

    /**
     * 从「等级优先」切回「连续答对优先」时调用：把全库等级按 streak 重投影一次。
     *
     * <p>streak 一直记录真实档位（记得 +1、模糊保号、不会归零），所以这一步是单向、幂等的；返回等级发生变化的题数，
     * 供切换确认文案使用。
     */
    public static int reprojectStatuses(Context context) {
        ensureBankExists(context);
        if (cacheBank == null || cacheBank.questions == null) return 0;
        int changed = 0;
        for (Question q : cacheBank.questions) {
            if (q == null) continue;
            String next = StreakUtil.statusOf(q.streak);
            if (!next.equals(q.status)) {
                q.status = next;
                changed++;
            }
        }
        if (changed > 0) write(context);
        return changed;
    }

    private static void writeTextFile(File f, String text) throws IOException {
        f.getParentFile().mkdirs();
        FileOutputStream fos = new FileOutputStream(f);
        try {
            fos.write(text.getBytes("UTF-8"));
        } finally {
            fos.close();
        }
    }

    /** 包内相对路径对应的临时文件大小（缺失记 0），用于导入阶段的字节明细 */
    private static long imageBytesIn(File dir, List<String> paths) {
        if (paths == null || paths.isEmpty()) return 0;
        long sum = 0;
        for (String p : paths) {
            if (p == null || p.isEmpty()) continue;
            File f = new File(dir, p);
            if (f.exists()) sum += f.length();
        }
        return sum;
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

    private static void copyFile(File src, File dest) throws IOException {        FileInputStream fis = new FileInputStream(src);
        try {
            FileOutputStream fos = new FileOutputStream(dest);
            try {
                byte[] buf = new byte[8192];
                int len;
                while ((len = fis.read(buf)) != -1) fos.write(buf, 0, len);
            } finally {
                fos.close();
            }
        } finally {
            fis.close();
        }
    }

    private static void deleteRecursive(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) {
                for (File c : children) deleteRecursive(c);
            }
        }
        f.delete();
    }

    /** 读当前题库 id（不触发初始化，供内部调用，避免递归） */
    private static String readCurrentBankId(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_CURRENT_BANK, null);
    }

    /** 当前题库 id（对外接口，会确保题库已完成初始化） */
    public static String getCurrentBankId(Context context) {
        ensureBankExists(context);
        return readCurrentBankId(context);
    }

    private static void setCurrentBankId(Context context, String bankId) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_CURRENT_BANK, bankId).apply();
    }

    /** 写当前题库：主线程只刷新修改时间，序列化与落盘交给后台线程 */
    private static void write(Context context) {
        ensureBankExists(context);
        cacheBank.updatedAt = System.currentTimeMillis();
        requestWrite(context, cacheBank);
    }

    /**
     * 请求把某个题库写盘（异步）。
     * 调用方立刻返回，主线程只花"复制一份快照"的微秒级开销；
     * 写线程取最新快照落盘，之前的旧快照被覆盖，所以连点也不会堆积成很多次整份写。
     */
    private static void requestWrite(Context context, QuestionBank bank) {
        if (context == null || bank == null || bank.id == null) return;
        final Context app = context.getApplicationContext() != null
                ? context.getApplicationContext() : context;
        synchronized (WRITE_LOCK) {
            pendingWrites.put(bank.id, snapshotOf(bank));
            if (writeRunning) return;
            writeRunning = true;
        }
        WRITER.execute(new Runnable() {
            @Override
            public void run() {
                drainWrites(app);
            }
        });
    }

    /** 写线程主循环：把待写快照一个接一个写掉，直到没有新改动 */
    private static void drainWrites(Context app) {
        while (true) {
            QuestionBank snap;
            synchronized (WRITE_LOCK) {
                if (pendingWrites.isEmpty()) {
                    writeRunning = false;
                    return;
                }
                snap = pendingWrites.values().iterator().next();
                pendingWrites.remove(snap.id);
            }
            writeBankNow(app, snap);
        }
    }

    /**
     * 立即把还没落盘的改动写完（切题库、暂停、退出前调用）。
     * 靠单线程写队列的先后顺序：这里排一个空任务，它执行完就说明前面排队的写都已完成。
     */
    public static void flush(Context context) {
        if (context == null) return;
        synchronized (WRITE_LOCK) {
            boolean idle = !writeRunning && pendingWrites.isEmpty();
            if (idle) return;
        }
        final CountDownLatch done = new CountDownLatch(1);
        WRITER.execute(new Runnable() {
            @Override
            public void run() {
                done.countDown();
            }
        });
        try {
            done.await(3, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** 复制当前题库，供后台线程安全地序列化（界面线程还在继续改原对象） */
    private static QuestionBank snapshotOf(QuestionBank src) {
        QuestionBank copy = new QuestionBank();
        copy.id = src.id;
        copy.name = src.name;
        copy.createdAt = src.createdAt;
        copy.updatedAt = src.updatedAt;
        copy.exportedAt = src.exportedAt;
        copy.questions = new ArrayList<>();
        if (src.questions != null) {
            for (Question q : src.questions) {
                if (q != null) copy.questions.add(q.copy());
            }
        }
        return copy;
    }
}
