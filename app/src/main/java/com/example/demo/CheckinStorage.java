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
import java.text.ParseException;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 打卡存储：checkins/ 目录下一份 checkins.json，Map&lt;dateKey, 记录&gt;，一天一条。
 * 写入先 .tmp 再改名；文件损坏按空集合处理，不影响题库与会话记录。
 * 资格判定、连续天数等均为纯静态函数，可在宿主机单测，不触碰 Context 与文件系统。
 */
public class CheckinStorage {

    private static final String TAG = "CheckinStorage";
    private static final String DIR_NAME = "checkins";
    private static final String FILE_NAME = "checkins.json";
    private static final long ONE_DAY = 24L * 60 * 60 * 1000;

    /** 日期键格式：SimpleDateFormat 非线程安全，按线程各持一份，后台线程算日期也不会串日 */
    private static final ThreadLocal<SimpleDateFormat> KEY_FORMAT =
            new ThreadLocal<SimpleDateFormat>() {
                @Override
                protected SimpleDateFormat initialValue() {
                    return new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA);
                }
            };

    // ==================== 纯函数：资格判定 ====================

    /**
     * 今日是否可打卡。
     * 门禁：自然日模式开启、打卡总开关开启、题库非空、今日尚未打卡；
     * 达成条件（二选一）：完成今日目标（done >= budget），或题库已无到期题目（dueCount <= 0）。
     * 不限量（budget<=0）无目标口径，仅以无到期题目视为达成。
     */
    public static boolean isEligible(boolean naturalDayOn, boolean checkinEnabled, boolean bankEmpty,
                                     int budget, int done, int dueCount, boolean alreadyChecked) {
        if (!naturalDayOn || !checkinEnabled || bankEmpty || alreadyChecked) return false;
        if (budget > 0) return done >= budget || dueCount <= 0;
        return dueCount <= 0;
    }

    /**
     * 今日已打卡、但之后继续做题让完成数变多时，是否能把完成量补记进这条记录。
     * 只增不减：完成数没涨（删题、清进度导致变少）就不动，保留打卡时的快照。
     */
    public static boolean canUpdateDone(int recordedDone, int done) {
        return done > recordedDone;
    }

    // ==================== 纯函数：统计 ====================
    /** 连续打卡天数：今天已打则从今天往前数，否则从昨天往前数；断档即止。 */
    public static int streakDays(Set<String> checkedKeys, long todayDayStart) {
        if (checkedKeys == null || checkedKeys.isEmpty()) return 0;
        long day = SessionStorage.dayStart(todayDayStart);
        String todayKey = dateKeyOf(day);
        if (!checkedKeys.contains(todayKey)) {
            day -= ONE_DAY;
        }
        int n = 0;
        while (checkedKeys.contains(dateKeyOf(day))) {
            n++;
            day -= ONE_DAY;
        }
        return n;
    }

    /** 累计打卡天数。 */
    public static int totalCount(Set<String> checkedKeys) {
        return checkedKeys == null ? 0 : checkedKeys.size();
    }

    /** 指定自然月内的打卡天数（year 四位、month 1~12）。 */
    public static int monthCount(Set<String> checkedKeys, int year, int month) {
        if (checkedKeys == null) return 0;
        int n = 0;
        String prefix = String.format(Locale.CHINA, "%04d-%02d", year, month);
        for (String key : checkedKeys) {
            if (key != null && key.startsWith(prefix)) n++;
        }
        return n;
    }

    // ==================== 日期工具 ====================

    /** 时间戳 → yyyy-MM-dd（本地时区，0 点对齐）。 */
    public static String dateKeyOf(long ts) {
        return KEY_FORMAT.get().format(new Date(SessionStorage.dayStart(ts)));
    }

    /** 今天的 dateKey。 */
    public static String todayKey() {
        return dateKeyOf(System.currentTimeMillis());
    }

    // ==================== 读写 ====================

    /** 全部打卡记录，按打卡时间倒序。 */
    public static List<CheckinRecord> loadAll(Context context) {
        Map<String, CheckinRecord> map = loadMap(context);
        List<CheckinRecord> list = new ArrayList<>(map.values());
        Collections.sort(list, new Comparator<CheckinRecord>() {
            @Override
            public int compare(CheckinRecord a, CheckinRecord b) {
                return Long.compare(b.dayStart, a.dayStart);
            }
        });
        return list;
    }

    /** 全部打卡日期键集合（供统计纯函数使用）。 */
    public static Set<String> loadKeySet(Context context) {
        return loadMap(context).keySet();
    }

    public static CheckinRecord get(Context context, String dateKey) {
        if (dateKey == null) return null;
        return loadMap(context).get(dateKey);
    }

    public static boolean isCheckedToday(Context context) {
        return get(context, todayKey()) != null;
    }

    /** 记录今日打卡；重复调用同一天覆盖为最新一次快照。 */
    public static void checkIn(Context context, int done, int budget, String bankName) {
        Map<String, CheckinRecord> map = loadMap(context);
        long now = System.currentTimeMillis();
        CheckinRecord rec = new CheckinRecord();
        rec.dateKey = dateKeyOf(now);
        rec.dayStart = SessionStorage.dayStart(now);
        rec.done = done;
        rec.budget = budget;
        rec.checkedAt = now;
        rec.bankName = bankName;
        map.put(rec.dateKey, rec);
        writeAtomic(context, new Gson().toJson(map));
    }

    /**
     * 把某天记录里的完成量补记成更大的值（打卡后继续做题的场景）。
     * 只改 done 与 updatedAt，checkedAt / budget / bankName 全部保留首次打卡时的值；
     * 该天没有记录、或完成数没有变多，都返回 false 且不写盘。
     */
    public static boolean updateDone(Context context, String dateKey, int done) {
        if (dateKey == null || dateKey.isEmpty()) return false;
        Map<String, CheckinRecord> map = loadMap(context);
        CheckinRecord rec = map.get(dateKey);
        if (rec == null || !canUpdateDone(rec.done, done)) return false;
        rec.done = done;
        rec.updatedAt = System.currentTimeMillis();
        writeAtomic(context, new Gson().toJson(map));
        return true;
    }

    // ==================== 清空 ====================

    /**
     * 清空全部打卡记录：直接删掉 checkins.json（不留空文件）。
     * 只动日历这一份数据，题库、复习进度、会话记录都不碰；返回被清掉的天数。
     */
    public static int clearAll(Context context) {
        int days = loadMap(context).size();
        File f = fileOf(context);
        if (f.exists() && !f.delete()) f.deleteOnExit();
        return days;
    }

    /**
     * 删除某一天的打卡；只动这一天，题库、复习进度、会话记录都不碰。
     * 删掉最后一天时连文件一起去，不留空文件。返回是否真的删掉了。
     */
    public static boolean removeDate(Context context, String dateKey) {
        if (dateKey == null || dateKey.isEmpty()) return false;
        Map<String, CheckinRecord> map = loadMap(context);
        if (map.remove(dateKey) == null) return false;
        if (map.isEmpty()) {
            File f = fileOf(context);
            if (f.exists() && !f.delete()) f.deleteOnExit();
        } else {
            writeAtomic(context, new Gson().toJson(map));
        }
        return true;
    }

    /**
     * 日期键拼成一行说明：全列出「2026-11-25、2026-11-08」；
     * 超过 max 条时只列前几条再补「等 N 天」。纯函数，便于单测。
     */
    public static String dayListText(List<String> keysDesc, int max) {
        if (keysDesc == null || keysDesc.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        int n = Math.min(Math.max(0, max), keysDesc.size());
        for (int i = 0; i < n; i++) {
            if (i > 0) sb.append("、");
            sb.append(keysDesc.get(i));
        }
        if (keysDesc.size() > n) {
            sb.append(sb.length() > 0 ? " 等 " : "").append(keysDesc.size()).append(" 天");
        }
        return sb.toString();
    }

    /**
     * 日期跨度：取最早与最晚，写成「2026-09-27 至 2026-11-25」；
     * 只有一天时只给这一天。与天数一起用，避免把几十个日期全铺进弹窗。纯函数。
     */
    public static String daySpanText(List<String> keys) {
        if (keys == null || keys.isEmpty()) return "";
        String min = null;
        String max = null;
        for (String k : keys) {
            if (k == null) continue;
            if (min == null || k.compareTo(min) < 0) min = k;
            if (max == null || k.compareTo(max) > 0) max = k;
        }
        if (min == null) return "";
        return min.equals(max) ? min : min + " 至 " + max;
    }

    // ==================== 备份导出 / 导入 ====================

    /** 导出包内 checkins.json 的原始文本；无记录返回空串。 */
    public static String exportJson(Context context) {
        Map<String, CheckinRecord> map = loadMap(context);
        if (map.isEmpty()) return "";
        return new Gson().toJson(map);
    }

    /**
     * 合并导入备份里的打卡记录：日期键已存在时本地优先，不覆盖；其余并入。
     * 入参为空或解析失败时静默跳过，返回本次并入条数（0 表示未并入）。
     */
    public static int mergeImportJson(Context context, String json) {
        if (json == null || json.trim().isEmpty()) return 0;
        Map<String, CheckinRecord> local = loadMap(context);
        Map<String, CheckinRecord> incoming;
        try {
            Type type = new TypeToken<Map<String, CheckinRecord>>() {}.getType();
            incoming = new Gson().fromJson(json, type);
        } catch (Exception e) {
            Log.w(TAG, "skip corrupt checkins json", e);
            return 0;
        }
        if (incoming == null || incoming.isEmpty()) return 0;
        int added = mergeMaps(local, incoming);
        if (added > 0) writeAtomic(context, new Gson().toJson(local));
        return added;
    }

    /**
     * 整份替换打卡记录：覆盖还原时把本机日历换成包里那份；撤销覆盖时回滚到导入前的快照。
     * 文本本身合法就按原文本写回，字节与来源一致；空串表示来源没有记录，直接删掉文件。
     * 返回实际写入的合法天数（0 表示没写），供界面文案区分「替换了几天」。
     */
    public static int replaceAllJson(Context context, String json) {
        String snapshot = json == null ? "" : json.trim();
        if (snapshot.isEmpty()) {
            File f = fileOf(context);
            if (f.exists() && !f.delete()) f.deleteOnExit();
            return 0;
        }
        Map<String, CheckinRecord> parsed;
        try {
            Type type = new TypeToken<Map<String, CheckinRecord>>() {}.getType();
            parsed = new Gson().fromJson(snapshot, type);
        } catch (Exception e) {
            Log.w(TAG, "skip corrupt checkin snapshot", e);
            return 0;
        }
        if (parsed == null || parsed.isEmpty()) {
            File f = fileOf(context);
            if (f.exists() && !f.delete()) f.deleteOnExit();
            return 0;
        }
        writeAtomic(context, snapshot);
        int n = 0;
        for (Map.Entry<String, CheckinRecord> e : parsed.entrySet()) {
            if (isValidRecord(e.getKey(), e.getValue())) n++;
        }
        return n;
    }

    /**
     * 纯函数：把 incoming 中合法且本地缺失的记录按日期键并入 local，返回并入条数。
     * 本地已有日期不覆盖；非法键/记录跳过。不触碰 Context 与文件系统，可宿主机单测。
     */
    public static int mergeMaps(Map<String, CheckinRecord> local, Map<String, CheckinRecord> incoming) {
        if (local == null || incoming == null) return 0;
        int added = 0;
        for (Map.Entry<String, CheckinRecord> e : incoming.entrySet()) {
            String key = e.getKey();
            CheckinRecord rec = e.getValue();
            if (!isValidRecord(key, rec)) continue;
            if (!local.containsKey(key)) {
                rec.dateKey = key;   // 记录字段与权威日期键对齐，避免日历按记录字段重键时错位
                local.put(key, rec);
                added++;
            }
        }
        return added;
    }

    /** 记录合法性：日期键为合法 yyyy-MM-dd，时间/题数/预算非负。 */
    static boolean isValidRecord(String key, CheckinRecord rec) {
        if (key == null || rec == null) return false;
        if (!isValidDateKey(key)) return false;
        return rec.dayStart >= 0 && rec.checkedAt >= 0 && rec.done >= 0 && rec.budget >= 0;
    }

    /** 包里 checkins.json 的日期键（升序）；空串、坏 JSON、非法键都不计入，纯函数便于单测。 */
    public static List<String> dateKeysOf(String json) {
        List<String> keys = new ArrayList<>();
        if (json == null || json.trim().isEmpty()) return keys;
        try {
            com.google.gson.JsonObject o =
                    com.google.gson.JsonParser.parseString(json).getAsJsonObject();
            for (Map.Entry<String, com.google.gson.JsonElement> e : o.entrySet()) {
                if (isValidDateKey(e.getKey())) keys.add(e.getKey());
            }
        } catch (Exception ignored) {
            return keys;
        }
        Collections.sort(keys);
        return keys;
    }

    /** 包内打卡天数（只数合法日期键）。 */
    public static int countDays(String json) {
        return dateKeysOf(json).size();
    }

    /**
     * 本机独有、包里没有的日期（升序）。覆盖替换日历前用它算出「会丢哪几天」。
     * 纯函数，不碰 Context，便于单测。
     */
    public static List<String> localOnlyKeys(Set<String> local, List<String> packKeys) {
        List<String> out = new ArrayList<>();
        if (local == null || local.isEmpty()) return out;
        Set<String> incoming = packKeys == null ? new HashSet<String>()
                : new HashSet<>(packKeys);
        for (String key : local) {
            if (key != null && !incoming.contains(key)) out.add(key);
        }
        Collections.sort(out);
        return out;
    }

    private static boolean isValidDateKey(String key) {
        if (!key.matches("\\d{4}-\\d{2}-\\d{2}")) return false;
        SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA);
        fmt.setLenient(false);
        try {
            fmt.parse(key);
            return true;
        } catch (ParseException e) {
            return false;
        }
    }

    // ==================== 内部实现 ====================

    private static Map<String, CheckinRecord> loadMap(Context context) {
        File f = fileOf(context);
        if (!f.exists()) return new LinkedHashMap<>();
        try {
            Type type = new TypeToken<Map<String, CheckinRecord>>() {}.getType();
            Map<String, CheckinRecord> map = new Gson().fromJson(readFile(f), type);
            return map == null ? new LinkedHashMap<>() : new LinkedHashMap<>(map);
        } catch (Exception e) {
            Log.w(TAG, "skip corrupt checkin file: " + f.getName(), e);
            return new LinkedHashMap<>();
        }
    }

    private static File dir(Context context) {
        return context.getDir(DIR_NAME, Context.MODE_PRIVATE);
    }

    private static File fileOf(Context context) {
        return new File(dir(context), FILE_NAME);
    }

    private static void writeAtomic(Context context, String content) {
        File target = fileOf(context);
        File tmp = new File(target.getParentFile(), target.getName() + ".tmp");
        try {
            FileOutputStream fos = new FileOutputStream(tmp);
            try {
                fos.write(content.getBytes("UTF-8"));
            } finally {
                fos.close();
            }
            if (!tmp.renameTo(target)) {
                if (target.exists()) target.delete();
                if (!tmp.renameTo(target)) throw new IOException("rename failed: " + target);
            }
        } catch (IOException e) {
            tmp.delete();
            Log.e(TAG, "write checkin file failed: " + target, e);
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
