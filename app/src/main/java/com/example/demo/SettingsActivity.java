package com.example.demo;

import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;

public class SettingsActivity extends AppCompatActivity {
    public static final String KEY_NATURAL_DAY = "natural_day_enabled";
    public static final String KEY_TIMER_ENABLED = "timer_enabled";
    /** 离开复习页不计时（默认开）：息屏、切后台、进管理本题或详情页期间都不推进，回来不补 */
    public static final String KEY_PAUSE_OFF_PAGE = "pause_timer_off_page";
    /** 打卡总开关（默认开）；关闭自然日模式后该项不可编辑 */
    public static final String KEY_CHECKIN_ENABLED = "checkin_enabled";
    /** 图片编辑：点裁剪时是否自动把选框收紧到内容上（默认开） */
    public static final String KEY_AUTO_TRIM = "auto_trim_enabled";
    /** 去白边后在裁剪框四周保留的白边百分比（0..10，默认 4） */
    public static final String KEY_TRIM_MARGIN_CROP = "trim_margin_crop_percent";
    /** 去白边后在列表卡片缩略图四周保留的白边百分比（0..10，默认 4） */
    public static final String KEY_TRIM_MARGIN_THUMB = "trim_margin_thumb_percent";
    /** 留白百分比的默认值与上限 */
    public static final int DEFAULT_TRIM_MARGIN_PERCENT = 4;
    public static final int MAX_TRIM_MARGIN_PERCENT = 10;
    /** 主页是否显示「未来 7 天到期柱」（默认开） */
    public static final String KEY_SHOW_DUE_CHART = "show_due_chart";
    /** 主页柱图里是否叠加「今日完成去向」那一段（默认开）：关掉后未来柱只剩到期总数，提示条也不拆 */
    public static final String KEY_TODAY_DEST = "today_dest_enabled";
    /** 主页是否显示「备份提醒」一行（默认开） */
    public static final String KEY_SHOW_BACKUP_HINT = "show_backup_hint";
    /** 做题时屏幕常亮（默认开）；复习页与题目详情页读它，见 {@link ScreenOn} */
    public static final String KEY_SCREEN_ON = "screen_on_while_practicing";
    /** 复习页单图自适应放大（默认开） */
    public static final String KEY_IMAGE_FIT_REVIEW = "image_fit_review";
    /** 详情页单图自适应放大（默认关） */
    public static final String KEY_IMAGE_FIT_DETAIL = "image_fit_detail";
    /** 复习页隐藏题目等级（默认开）：胶囊先显示为「?」，点一下才揭示等级与信息行 */
    public static final String KEY_HIDE_LEVEL = "hide_level_in_review";
    /** 加题页拼接图片后是否删掉参与拼接的原图（默认开，跨会话记忆） */
    public static final String KEY_STITCH_DELETE_SOURCE = "stitch_delete_source";
    /** 允许删除打卡记录（默认关）：单天删除与日历里的清空入口都由它控制 */
    public static final String KEY_CHECKIN_DELETE = "checkin_delete_enabled";
    /** 主页柱图模式（历史遗留：0 = 未来 7 天、1 = 过去 7 天）；柱图已合并成一根轴，不再读取，只留读写口兼容旧数据 */
    public static final String KEY_DUE_CHART_MODE = "due_chart_mode";
    /** 主页柱图一屏放几格（柱宽档位）：7 宽松 / 10 标准（默认）/ 14 紧凑；天数不再限量，可一直滑 */
    public static final String KEY_CHART_CELLS = "chart_cells";
    public static final int DEFAULT_CHART_CELLS = 10;
    public static final int CHART_CELLS_LOOSE = 7;
    public static final int CHART_CELLS_DENSE = 14;
    /** 旧版「显示天数」键：只在迁移时读一次，迁移后不再写 */
    public static final String KEY_CHART_DAYS_LEGACY = "chart_days";
    /** 复习节奏：0 = 连续答对优先（默认），1 = 等级优先（旧版节奏），见 {@link ReviewSchedule} */
    public static final String KEY_SCHEDULE_MODE = "schedule_mode";
    /** 导入画质：0 标准 / 1 高清（默认）/ 2 原图，见 {@link ImageQuality} */
    public static final String KEY_IMAGE_QUALITY = "image_quality";
    /** 超长用时标红（默认开）：复习记录里超过阈值的用时换成警示色，见 {@link LongTimeMark} */
    public static final String KEY_LONG_TIME_MARK = "long_time_mark_enabled";
    /** 超长用时阈值（分钟，默认 10，范围 1..60） */
    public static final String KEY_LONG_TIME_MIN = "long_time_threshold_min";
    public static final int DEFAULT_LONG_TIME_MIN = 10;
    public static final int MIN_LONG_TIME_MIN = 1;
    public static final int MAX_LONG_TIME_MIN = 60;
    /** 复习页本题超阈值时震动提醒（默认开），阈值同上，见 {@link OvertimeAlert} */
    public static final String KEY_OVERTIME_VIBRATE = "overtime_vibrate_enabled";
    /** 复习页本题超阈值时响一声通知铃声（默认关） */
    public static final String KEY_OVERTIME_SOUND = "overtime_sound_enabled";
    /** 复习记录上限（每个题库最多保留多少条已完成会话，默认 500，范围 100..1000，每档 100） */
    public static final String KEY_HISTORY_CAP = "history_cap";
    public static final int DEFAULT_HISTORY_CAP = 500;
    public static final int MIN_HISTORY_CAP = 100;
    public static final int MAX_HISTORY_CAP = 1000;
    public static final int HISTORY_CAP_STEP = 100;

    /** 导入画质弹窗是否开着，供旋转重建后重弹 */
    private static final String KEY_IMAGE_QUALITY_DIALOG_OPEN = "image_quality_dialog_open";

    /** 设置项的存储位置，编辑页等别处读同一份 */
    private static final String SP_SETTINGS = "settings";

    /** 上次问「今日目标已完成，要继续多做吗」的日期（yyyy-MM-dd），一天只问一次，见 {@link GoalPromptGate} */
    private static final String KEY_GOAL_ASK_DAY = "goal_ask_day";

    /** 今天是否已经问过「目标已完成」那个询问 */
    public static boolean isGoalAskDoneToday(android.content.Context context) {
        String stored = context.getSharedPreferences(SP_SETTINGS, MODE_PRIVATE)
                .getString(KEY_GOAL_ASK_DAY, "");
        return !GoalPromptGate.shouldAsk(stored, todayKey());
    }

    /** 用户对那个询问做出选择后调用：当天内不再打断，之后进入直接按「继续多做」走 */
    public static void markGoalAskDoneToday(android.content.Context context) {
        context.getSharedPreferences(SP_SETTINGS, MODE_PRIVATE)
                .edit().putString(KEY_GOAL_ASK_DAY, todayKey()).apply();
    }

    private static String todayKey() {
        return new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.CHINA)
                .format(new java.util.Date());
    }

    /** 复习节奏：0 = 连续答对优先，1 = 等级优先；跨重启保留 */
    public static int getScheduleMode(android.content.Context context) {
        return context.getSharedPreferences(SP_SETTINGS, MODE_PRIVATE)
                .getInt(KEY_SCHEDULE_MODE, ReviewSchedule.MODE_STREAK);
    }

    /** 写复习节奏，同时把内存里的策略切过去（否则当前页还按旧口径算间隔） */
    public static void setScheduleMode(android.content.Context context, int mode) {
        int value = mode == ReviewSchedule.MODE_LEVEL
                ? ReviewSchedule.MODE_LEVEL : ReviewSchedule.MODE_STREAK;
        context.getSharedPreferences(SP_SETTINGS, MODE_PRIVATE)
                .edit().putInt(KEY_SCHEDULE_MODE, value).apply();
        ReviewSchedule.setMode(value);
    }

    /** 导入画质档（标准/高清/原图），非法值按默认高清处理 */
    public static int getImageQuality(android.content.Context context) {
        return ImageQuality.normalize(context.getSharedPreferences(SP_SETTINGS, MODE_PRIVATE)
                .getInt(KEY_IMAGE_QUALITY, ImageQuality.DEFAULT));
    }

    /** 写导入画质档；只影响之后新导入的图，不改已有图片 */
    public static void setImageQuality(android.content.Context context, int quality) {
        context.getSharedPreferences(SP_SETTINGS, MODE_PRIVATE)
                .edit().putInt(KEY_IMAGE_QUALITY, ImageQuality.normalize(quality)).apply();
    }

    /** 主页柱图开关 */
    public static boolean isDueChartEnabled(android.content.Context context) {
        return context.getSharedPreferences(SP_SETTINGS, MODE_PRIVATE)
                .getBoolean(KEY_SHOW_DUE_CHART, true);
    }

    /** 主页柱图里的「今日完成去向」是否叠加（默认开） */
    public static boolean isTodayDestEnabled(android.content.Context context) {
        return context.getSharedPreferences(SP_SETTINGS, MODE_PRIVATE)
                .getBoolean(KEY_TODAY_DEST, true);
    }

    /** 主页柱图模式：0 = 未来 7 天到期，1 = 过去 7 天复习量；跨重启与旋转保留 */
    public static int getDueChartMode(android.content.Context context) {
        return context.getSharedPreferences(SP_SETTINGS, MODE_PRIVATE)
                .getInt(KEY_DUE_CHART_MODE, 0);
    }

    public static void setDueChartMode(android.content.Context context, int mode) {
        context.getSharedPreferences(SP_SETTINGS, MODE_PRIVATE)
                .edit().putInt(KEY_DUE_CHART_MODE, mode).apply();
    }

    /** 主页柱图一屏几格；没设置过时按旧「显示天数」迁移，保证升级后观感不跳变 */
    public static int getChartCells(android.content.Context context) {
        android.content.SharedPreferences sp =
                context.getSharedPreferences(SP_SETTINGS, MODE_PRIVATE);
        if (sp.contains(KEY_CHART_CELLS)) {
            return normalizeChartCells(sp.getInt(KEY_CHART_CELLS, DEFAULT_CHART_CELLS));
        }
        return migrateLegacyChartDays(sp.getInt(KEY_CHART_DAYS_LEGACY, 0));
    }

    public static void setChartCells(android.content.Context context, int cells) {
        context.getSharedPreferences(SP_SETTINGS, MODE_PRIVATE)
                .edit().putInt(KEY_CHART_CELLS, normalizeChartCells(cells)).apply();
    }

    /** 只认 7 / 10 / 14，脏值回落到标准档 */
    public static int normalizeChartCells(int cells) {
        return (cells == CHART_CELLS_LOOSE || cells == CHART_CELLS_DENSE)
                ? cells : DEFAULT_CHART_CELLS;
    }

    /** 旧键是「天数」7/14/30：7 天对应宽松、14 与 30 天都收成紧凑，没设过则用默认 */
    public static int migrateLegacyChartDays(int legacyDays) {
        if (legacyDays == 7) return CHART_CELLS_LOOSE;
        if (legacyDays == 14 || legacyDays == 30) return CHART_CELLS_DENSE;
        return DEFAULT_CHART_CELLS;
    }

    /** 主页备份提示开关 */
    public static boolean isBackupHintEnabled(android.content.Context context) {
        return context.getSharedPreferences(SP_SETTINGS, MODE_PRIVATE)
                .getBoolean(KEY_SHOW_BACKUP_HINT, true);
    }

    /** 自动去白边是否开启；编辑页进裁剪前读它决定选框是收紧还是整图 */
    public static boolean isAutoTrimEnabled(android.content.Context context) {
        return context.getSharedPreferences(SP_SETTINGS, MODE_PRIVATE)
                .getBoolean(KEY_AUTO_TRIM, true);
    }

    /** 裁剪框的留白百分比（0..10），编辑页进裁剪前读它换算成留白像素 */
    public static int getTrimMarginCropPercent(android.content.Context context) {
        return clampMargin(context.getSharedPreferences(SP_SETTINGS, MODE_PRIVATE)
                .getInt(KEY_TRIM_MARGIN_CROP, DEFAULT_TRIM_MARGIN_PERCENT));
    }

    /** 列表缩略图的留白百分比（0..10），ImageLoader 裁白边时读它 */
    public static int getTrimMarginThumbPercent(android.content.Context context) {
        return clampMargin(context.getSharedPreferences(SP_SETTINGS, MODE_PRIVATE)
                .getInt(KEY_TRIM_MARGIN_THUMB, DEFAULT_TRIM_MARGIN_PERCENT));
    }

    /** 写裁剪框留白百分比；越界值夹到 0..10 */
    public static void setTrimMarginCropPercent(android.content.Context context, int percent) {
        context.getSharedPreferences(SP_SETTINGS, MODE_PRIVATE)
                .edit().putInt(KEY_TRIM_MARGIN_CROP, clampMargin(percent)).apply();
    }

    /** 写列表缩略图留白百分比；越界值夹到 0..10 */
    public static void setTrimMarginThumbPercent(android.content.Context context, int percent) {
        context.getSharedPreferences(SP_SETTINGS, MODE_PRIVATE)
                .edit().putInt(KEY_TRIM_MARGIN_THUMB, clampMargin(percent)).apply();
    }

    /** 留白百分比统一定界：0..{@link #MAX_TRIM_MARGIN_PERCENT} */
    private static int clampMargin(int percent) {
        if (percent < 0) return 0;
        return Math.min(percent, MAX_TRIM_MARGIN_PERCENT);
    }

    /** 复习页单图自适应（默认开）：单张题目图按可用宽度放大 */
    public static boolean isImageFitInReview(android.content.Context context) {
        return context.getSharedPreferences(SP_SETTINGS, MODE_PRIVATE)
                .getBoolean(KEY_IMAGE_FIT_REVIEW, true);
    }

    /** 详情页单图自适应（默认关） */
    public static boolean isImageFitInDetail(android.content.Context context) {
        return context.getSharedPreferences(SP_SETTINGS, MODE_PRIVATE)
                .getBoolean(KEY_IMAGE_FIT_DETAIL, false);
    }

    /** 复习页是否隐藏题目等级（默认隐藏） */
    public static boolean isLevelHiddenInReview(android.content.Context context) {
        return context.getSharedPreferences(SP_SETTINGS, MODE_PRIVATE)
                .getBoolean(KEY_HIDE_LEVEL, true);
    }

    /** 拼接后是否删除原图（默认删） */
    public static boolean isStitchDeleteSource(android.content.Context context) {
        return context.getSharedPreferences(SP_SETTINGS, MODE_PRIVATE)
                .getBoolean(KEY_STITCH_DELETE_SOURCE, true);
    }

    /** 是否允许删除打卡记录（默认不允许）：日历的日详情与顶栏清空入口都读它 */
    public static boolean isCheckinDeleteAllowed(android.content.Context context) {
        return context.getSharedPreferences(SP_SETTINGS, MODE_PRIVATE)
                .getBoolean(KEY_CHECKIN_DELETE, false);
    }

    /** 超长用时标红开关（默认开） */
    public static boolean isLongTimeMarkEnabled(android.content.Context context) {
        return context.getSharedPreferences(SP_SETTINGS, MODE_PRIVATE)
                .getBoolean(KEY_LONG_TIME_MARK, true);
    }

    /** 超长用时阈值（分钟）：越界值夹到 1..60，读出来永远是合法值 */
    public static int getLongTimeThresholdMin(android.content.Context context) {
        int value = context.getSharedPreferences(SP_SETTINGS, MODE_PRIVATE)
                .getInt(KEY_LONG_TIME_MIN, DEFAULT_LONG_TIME_MIN);
        return Math.max(MIN_LONG_TIME_MIN, Math.min(value, MAX_LONG_TIME_MIN));
    }

    /** 超长用时阈值（毫秒），复习记录页判醒目用 */
    public static long getLongTimeThresholdMs(android.content.Context context) {
        return getLongTimeThresholdMin(context) * 60000L;
    }

    /** 写超长用时阈值（分钟），越界值夹到 1..60 */
    public static void setLongTimeThresholdMin(android.content.Context context, int minutes) {
        int value = Math.max(MIN_LONG_TIME_MIN, Math.min(minutes, MAX_LONG_TIME_MIN));
        context.getSharedPreferences(SP_SETTINGS, MODE_PRIVATE)
                .edit().putInt(KEY_LONG_TIME_MIN, value).apply();
    }

    /** 复习页本题超阈值震动（默认开） */
    public static boolean isOvertimeVibrateEnabled(android.content.Context context) {
        return context.getSharedPreferences(SP_SETTINGS, MODE_PRIVATE)
                .getBoolean(KEY_OVERTIME_VIBRATE, true);
    }

    /** 复习页本题超阈值铃声（默认关） */
    public static boolean isOvertimeSoundEnabled(android.content.Context context) {
        return context.getSharedPreferences(SP_SETTINGS, MODE_PRIVATE)
                .getBoolean(KEY_OVERTIME_SOUND, false);
    }

    /** 复习记录上限：每个题库最多保留多少条已完成会话，非法值吸附到 100 的倍数并夹进 100..1000 */
    public static int getHistoryCap(android.content.Context context) {
        return clampHistoryCap(context.getSharedPreferences(SP_SETTINGS, MODE_PRIVATE)
                .getInt(KEY_HISTORY_CAP, DEFAULT_HISTORY_CAP));
    }

    /** 写复习记录上限；只改设置值，真正按新上限删文件由调用方显式触发 */
    public static void setHistoryCap(android.content.Context context, int cap) {
        context.getSharedPreferences(SP_SETTINGS, MODE_PRIVATE)
                .edit().putInt(KEY_HISTORY_CAP, clampHistoryCap(cap)).apply();
    }

    /** 上限夹紧：先吸附到 100 的整档，再夹进 [100, 1000] */
    static int clampHistoryCap(int cap) {
        int snapped = Math.round(cap / (float) HISTORY_CAP_STEP) * HISTORY_CAP_STEP;
        if (snapped < MIN_HISTORY_CAP) return MIN_HISTORY_CAP;
        if (snapped > MAX_HISTORY_CAP) return MAX_HISTORY_CAP;
        return snapped;
    }

    /** 记住拼接弹窗里那次勾选结果；下次打开沿用 */
    public static void setStitchDeleteSource(android.content.Context context, boolean deleteSource) {
        context.getSharedPreferences(SP_SETTINGS, MODE_PRIVATE)
                .edit().putBoolean(KEY_STITCH_DELETE_SOURCE, deleteSource).apply();
    }

    private Switch switchCheckin;
    private TextView tvCheckinHint;
    private TextView tvCheckinTitle;
    private View checkinGuide;
    private View budgetRow;
    private TextView tvBudgetValue;
    /** 复习量弹窗：档位/自定义/无限与旋转留存统一由控制器承载 */
    private final BudgetDialogController budgetController = new BudgetDialogController();
    /** 复习记录上限弹窗：滑杆 + 删除预演 + 旋转留存 */
    private final HistoryCapDialogController historyCapController = new HistoryCapDialogController();
    /** 复习节奏弹窗：两选一 + 旋转留存 */
    private final ScheduleDialogController scheduleController = new ScheduleDialogController();
    /** 程序化刷新开关时屏蔽监听回写，避免禁用态误落盘 */
    private boolean refreshingCheckin = false;
    /** 导入画质弹窗开着没关，旋转重建后据此重弹 */
    private boolean imageQualityOpen = false;
    /** 去白边留白两条滑杆：裁剪框 / 列表缩略图，各自独立存盘 */
    private SeekBar seekTrimCrop;
    private SeekBar seekTrimThumb;
    private TextView tvTrimCropTitle;
    private TextView tvTrimCropHint;
    private TextView tvTrimCropValue;
    private TextView tvTrimThumbTitle;
    private TextView tvTrimThumbHint;
    private TextView tvTrimThumbValue;
    /** 「超时」总开关的阈值滑杆与文字，随开关置灰 */
    private SeekBar seekLongTime;
    private TextView tvLongTimeTitle;
    private TextView tvLongTimeHint;
    private TextView tvLongTimeValue;
    /** 两个提醒开关及其标题，跟随总开关一起置灰（存值保留） */
    private Switch switchOvertimeVibrate;
    private Switch switchOvertimeSound;
    private TextView tvOvertimeVibrateTitle;
    private TextView tvOvertimeVibrateHint;
    private TextView tvOvertimeSoundTitle;
    private TextView tvOvertimeSoundHint;
    /** 「复习计时」及其两块子项：离开复习页不计时、超时整块，父开关关掉后一起置灰 */
    private Switch switchTimer;
    private Switch switchPauseOffPage;
    private Switch switchLongTime;
    private TextView tvPauseTitle;
    private TextView tvPauseHint;
    private View timerGuide;
    /** 「主页柱图」及其子项「今日完成去向」：柱图关掉后子项一起置灰 */
    private Switch switchTodayDest;
    private TextView tvTodayDestTitle;
    private TextView tvTodayDestHint;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);
        UiInsets.apply(this);

        findViewById(R.id.btn_back).setOnClickListener(v -> finish());

        Switch switchNaturalDay = findViewById(R.id.switch_natural_day);
        SharedPreferences sp = getSharedPreferences("settings", MODE_PRIVATE);

        boolean enabled = sp.getBoolean(KEY_NATURAL_DAY, true);
        switchNaturalDay.setChecked(enabled);
        applySwitchState(switchNaturalDay, enabled, true);

        switchNaturalDay.setOnCheckedChangeListener((buttonView, isChecked) -> {
            sp.edit().putBoolean(KEY_NATURAL_DAY, isChecked).apply();
            applySwitchState(switchNaturalDay, isChecked, true);
            refreshCheckinRow();
        });

        switchCheckin = findViewById(R.id.switch_checkin);
        tvCheckinHint = findViewById(R.id.tv_checkin_hint);
        tvCheckinTitle = findViewById(R.id.tv_checkin_title);
        checkinGuide = findViewById(R.id.view_checkin_guide);
        refreshCheckinRow();
        switchCheckin.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (refreshingCheckin || !switchCheckin.isEnabled()) return;
            QuestionStorage.setCheckinEnabled(this, isChecked);
            applySwitchState(switchCheckin, isChecked, true);
        });

        switchTimer = findViewById(R.id.switch_timer);
        boolean timerEnabled = sp.getBoolean(KEY_TIMER_ENABLED, true);
        switchTimer.setChecked(timerEnabled);
        applySwitchState(switchTimer, timerEnabled, true);
        switchTimer.setOnCheckedChangeListener((buttonView, isChecked) -> {
            sp.edit().putBoolean(KEY_TIMER_ENABLED, isChecked).apply();
            applySwitchState(switchTimer, isChecked, true);
            refreshTimerDependents(isChecked);
        });

        // 两块子项：离开复习页不计时、超时整块，可用性都挂在「复习计时」上
        switchPauseOffPage = findViewById(R.id.switch_pause_off_page);
        tvPauseTitle = findViewById(R.id.tv_pause_title);
        tvPauseHint = findViewById(R.id.tv_pause_hint);
        timerGuide = findViewById(R.id.view_timer_guide);
        boolean pauseOffPage = sp.getBoolean(KEY_PAUSE_OFF_PAGE, true);
        switchPauseOffPage.setChecked(pauseOffPage);
        applySwitchState(switchPauseOffPage, pauseOffPage, true);
        switchPauseOffPage.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (!switchPauseOffPage.isEnabled()) return;
            sp.edit().putBoolean(KEY_PAUSE_OFF_PAGE, isChecked).apply();
            applySwitchState(switchPauseOffPage, isChecked, true);
        });

        Switch switchScreenOn = findViewById(R.id.switch_screen_on);
        boolean screenOn = sp.getBoolean(KEY_SCREEN_ON, true);
        switchScreenOn.setChecked(screenOn);
        applySwitchState(switchScreenOn, screenOn, true);
        switchScreenOn.setOnCheckedChangeListener((buttonView, isChecked) -> {
            sp.edit().putBoolean(KEY_SCREEN_ON, isChecked).apply();
            applySwitchState(switchScreenOn, isChecked, true);
        });

        Switch switchReviewImage = findViewById(R.id.switch_review_image);
        boolean reviewImageFit = sp.getBoolean(KEY_IMAGE_FIT_REVIEW, true);
        switchReviewImage.setChecked(reviewImageFit);
        applySwitchState(switchReviewImage, reviewImageFit, true);
        switchReviewImage.setOnCheckedChangeListener((buttonView, isChecked) -> {
            sp.edit().putBoolean(KEY_IMAGE_FIT_REVIEW, isChecked).apply();
            applySwitchState(switchReviewImage, isChecked, true);
        });

        Switch switchDetailImage = findViewById(R.id.switch_detail_image);
        boolean detailImageFit = sp.getBoolean(KEY_IMAGE_FIT_DETAIL, false);
        switchDetailImage.setChecked(detailImageFit);
        applySwitchState(switchDetailImage, detailImageFit, true);
        switchDetailImage.setOnCheckedChangeListener((buttonView, isChecked) -> {
            sp.edit().putBoolean(KEY_IMAGE_FIT_DETAIL, isChecked).apply();
            applySwitchState(switchDetailImage, isChecked, true);
        });

        Switch switchHideLevel = findViewById(R.id.switch_hide_level);
        boolean hideLevel = sp.getBoolean(KEY_HIDE_LEVEL, true);
        switchHideLevel.setChecked(hideLevel);
        applySwitchState(switchHideLevel, hideLevel, true);
        switchHideLevel.setOnCheckedChangeListener((buttonView, isChecked) -> {
            sp.edit().putBoolean(KEY_HIDE_LEVEL, isChecked).apply();
            applySwitchState(switchHideLevel, isChecked, true);
        });

        Switch switchAutoTrim = findViewById(R.id.switch_auto_trim);
        boolean autoTrim = sp.getBoolean(KEY_AUTO_TRIM, true);
        switchAutoTrim.setChecked(autoTrim);
        applySwitchState(switchAutoTrim, autoTrim, true);

        // 两条留白滑杆：裁剪框与列表缩略图各调各的，随「自动去白边」开合置灰
        seekTrimCrop = findViewById(R.id.seek_trim_crop);
        tvTrimCropTitle = findViewById(R.id.tv_trim_crop_title);
        tvTrimCropHint = findViewById(R.id.tv_trim_crop_hint);
        tvTrimCropValue = findViewById(R.id.tv_trim_crop_value);
        seekTrimThumb = findViewById(R.id.seek_trim_thumb);
        tvTrimThumbTitle = findViewById(R.id.tv_trim_thumb_title);
        tvTrimThumbHint = findViewById(R.id.tv_trim_thumb_hint);
        tvTrimThumbValue = findViewById(R.id.tv_trim_thumb_value);
        bindTrimMarginRow(seekTrimCrop, tvTrimCropValue,
                getTrimMarginCropPercent(this), true);
        bindTrimMarginRow(seekTrimThumb, tvTrimThumbValue,
                getTrimMarginThumbPercent(this), false);
        refreshTrimMarginRows(autoTrim);

        switchAutoTrim.setOnCheckedChangeListener((buttonView, isChecked) -> {
            sp.edit().putBoolean(KEY_AUTO_TRIM, isChecked).apply();
            applySwitchState(switchAutoTrim, isChecked, true);
            refreshTrimMarginRows(isChecked);
        });

        // 「超时」总开关：阈值滑杆 + 下面两个提醒开关都归它管，关掉后一律置灰、不生效
        switchLongTime = findViewById(R.id.switch_long_time);
        seekLongTime = findViewById(R.id.seek_long_time);
        tvLongTimeTitle = findViewById(R.id.tv_long_time_title);
        tvLongTimeHint = findViewById(R.id.tv_long_time_hint);
        tvLongTimeValue = findViewById(R.id.tv_long_time_value);
        bindLongTimeRow();
        refreshLongTimeRow(isLongTimeMarkEnabled(this));
        switchLongTime.setChecked(isLongTimeMarkEnabled(this));
        applySwitchState(switchLongTime, isLongTimeMarkEnabled(this), true);
        switchLongTime.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (!switchLongTime.isEnabled()) return;
            sp.edit().putBoolean(KEY_LONG_TIME_MARK, isChecked).apply();
            applySwitchState(switchLongTime, isChecked, true);
            refreshLongTimeRow(isChecked);
        });

        // 提醒两条：阈值沿用上面的滑杆，只控制超时后怎么提醒；总开关关掉时跟着置灰但存值保留
        switchOvertimeVibrate = findViewById(R.id.switch_overtime_vibrate);
        tvOvertimeVibrateTitle = findViewById(R.id.tv_overtime_vibrate_title);
        tvOvertimeVibrateHint = findViewById(R.id.tv_overtime_vibrate_hint);
        boolean vibrate = isOvertimeVibrateEnabled(this);
        switchOvertimeVibrate.setChecked(vibrate);
        applySwitchState(switchOvertimeVibrate, vibrate, isLongTimeMarkEnabled(this));
        switchOvertimeVibrate.setOnCheckedChangeListener((buttonView, isChecked) -> {
            sp.edit().putBoolean(KEY_OVERTIME_VIBRATE, isChecked).apply();
            applySwitchState(switchOvertimeVibrate, isChecked, isLongTimeMarkEnabled(this));
        });

        switchOvertimeSound = findViewById(R.id.switch_overtime_sound);
        tvOvertimeSoundTitle = findViewById(R.id.tv_overtime_sound_title);
        tvOvertimeSoundHint = findViewById(R.id.tv_overtime_sound_hint);
        boolean sound = isOvertimeSoundEnabled(this);
        switchOvertimeSound.setChecked(sound);
        applySwitchState(switchOvertimeSound, sound, isLongTimeMarkEnabled(this));
        switchOvertimeSound.setOnCheckedChangeListener((buttonView, isChecked) -> {
            sp.edit().putBoolean(KEY_OVERTIME_SOUND, isChecked).apply();
            applySwitchState(switchOvertimeSound, isChecked, isLongTimeMarkEnabled(this));
        });
        // 两个提醒开关刚绑定好，按当前总开关状态再刷一次置灰与文案
        refreshLongTimeRow(isLongTimeMarkEnabled(this));
        // 父开关状态定下来后，统一刷一次子项的可用性
        refreshTimerDependents(timerEnabled);

        Switch switchDueChart = findViewById(R.id.switch_due_chart);
        boolean showChart = sp.getBoolean(KEY_SHOW_DUE_CHART, true);
        switchDueChart.setChecked(showChart);
        applySwitchState(switchDueChart, showChart, true);

        // 子项「今日完成去向」：只控制未来柱底部那段与提示条的拆分，柱高与数字不变
        switchTodayDest = findViewById(R.id.switch_today_dest);
        tvTodayDestTitle = findViewById(R.id.tv_today_dest_title);
        tvTodayDestHint = findViewById(R.id.tv_today_dest_hint);
        boolean todayDest = sp.getBoolean(KEY_TODAY_DEST, true);
        switchTodayDest.setChecked(todayDest);
        switchTodayDest.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (!switchTodayDest.isEnabled()) return;
            sp.edit().putBoolean(KEY_TODAY_DEST, isChecked).apply();
            applySwitchState(switchTodayDest, isChecked, true);
        });
        // 父开关状态定下来后，统一刷一次子项的可用性
        refreshChartDependents(showChart);

        switchDueChart.setOnCheckedChangeListener((buttonView, isChecked) -> {
            sp.edit().putBoolean(KEY_SHOW_DUE_CHART, isChecked).apply();
            applySwitchState(switchDueChart, isChecked, true);
            refreshChartDependents(isChecked);
        });

        Switch switchBackupHint = findViewById(R.id.switch_backup_hint);
        boolean showBackupHint = sp.getBoolean(KEY_SHOW_BACKUP_HINT, true);
        switchBackupHint.setChecked(showBackupHint);
        applySwitchState(switchBackupHint, showBackupHint, true);
        switchBackupHint.setOnCheckedChangeListener((buttonView, isChecked) -> {
            sp.edit().putBoolean(KEY_SHOW_BACKUP_HINT, isChecked).apply();
            applySwitchState(switchBackupHint, isChecked, true);
        });

        // 每日复习量：点一下弹「快捷档 + 自定义 + 无限」
        budgetRow = findViewById(R.id.row_budget);
        tvBudgetValue = findViewById(R.id.tv_budget_value);
        refreshBudgetRow();
        budgetRow.setOnClickListener(v -> budgetController.showBudgetDialog(this, this::refreshBudgetRow));

        // 复习记录上限：点一下弹滑杆，确定时才按新上限清理更早的记录
        View historyCapRow = findViewById(R.id.row_history_cap);
        refreshHistoryCapRow();
        if (historyCapRow != null) {
            historyCapRow.setOnClickListener(v ->
                    historyCapController.show(this, this::refreshHistoryCapRow));
        }

        budgetController.restore(savedInstanceState, this, this::refreshBudgetRow);
        historyCapController.restore(savedInstanceState, this, this::refreshHistoryCapRow);

        // 导入画质：点一下弹「标准 / 高清 / 原图」三选，只影响以后新导入的图
        View qualityRow = findViewById(R.id.row_image_quality);
        refreshImageQualityRow();
        qualityRow.setOnClickListener(v -> showImageQualityDialog());
        // 系统重建（旋转等）时若弹窗原来开着，按当时档位重弹
        if (savedInstanceState != null
                && savedInstanceState.getBoolean(KEY_IMAGE_QUALITY_DIALOG_OPEN, false)) {
            showImageQualityDialog();
        }

        // 复习节奏：点一下弹「越熟越少复习 / 熟练后 30 天左右抽查」两选
        View scheduleRow = findViewById(R.id.row_schedule);
        refreshScheduleRow();
        scheduleRow.setOnClickListener(v ->
                scheduleController.show(this, this::refreshScheduleRow));
        scheduleController.restore(savedInstanceState, this, this::refreshScheduleRow);

        // 允许删除打卡记录：默认关，单天删除与日历里的清空入口都由它控制
        Switch switchCheckinDelete = findViewById(R.id.switch_checkin_delete);
        boolean canDelete = sp.getBoolean(KEY_CHECKIN_DELETE, false);
        switchCheckinDelete.setChecked(canDelete);
        applySwitchState(switchCheckinDelete, canDelete, true);
        switchCheckinDelete.setOnCheckedChangeListener((buttonView, isChecked) -> {
            sp.edit().putBoolean(KEY_CHECKIN_DELETE, isChecked).apply();
            applySwitchState(switchCheckinDelete, isChecked, true);
        });

        // 分组快捷胶囊：与上面的分组标题一一对应
        bindGroupChips();
    }

    /** 绑定一条留白滑杆：拖动即时写盘并刷新右侧百分比，程序化 setProgress 不落盘 */
    private void bindTrimMarginRow(SeekBar seek, TextView value, int initial, boolean crop) {
        final int start = clampMargin(initial);
        seek.setMax(MAX_TRIM_MARGIN_PERCENT);
        seek.setProgress(start);
        value.setText(start + "%");
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                int percent = clampMargin(progress);
                value.setText(percent + "%");
                if (!fromUser) return;
                if (crop) setTrimMarginCropPercent(SettingsActivity.this, percent);
                else setTrimMarginThumbPercent(SettingsActivity.this, percent);
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
            }
        });
    }

    /** 留白行的可用性跟随「自动去白边」：关掉后两行一起置灰，已存的比例保留 */
    private void refreshTrimMarginRows(boolean autoTrimOn) {        seekTrimCrop.setEnabled(autoTrimOn);
        seekTrimThumb.setEnabled(autoTrimOn);
        int titleColor = getColor(autoTrimOn ? R.color.text_primary : R.color.text_secondary);
        int valueColor = getColor(autoTrimOn ? R.color.text_primary : R.color.text_secondary);
        int hintColor = getColor(autoTrimOn ? R.color.text_secondary : R.color.text_secondary);
        tvTrimCropTitle.setTextColor(titleColor);
        tvTrimCropValue.setTextColor(valueColor);
        tvTrimCropHint.setTextColor(hintColor);
        tvTrimThumbTitle.setTextColor(titleColor);
        tvTrimThumbValue.setTextColor(valueColor);
        tvTrimThumbHint.setTextColor(hintColor);
        tvTrimCropHint.setText(autoTrimOn
                ? "收紧后四周保留的白边，0% 紧贴内容"
                : "自动去白边已关闭，此项暂不生效");
        tvTrimThumbHint.setText(autoTrimOn
                ? "列表卡片首图裁白边后保留的边，0% 紧贴内容"
                : "自动去白边已关闭，此项暂不生效");
    }

    /** 绑定阈值滑杆：0..59 对应 1..60 分钟，拖动即时写盘，程序化 setProgress 不落盘 */
    private void bindLongTimeRow() {
        final int start = getLongTimeThresholdMin(this);
        seekLongTime.setMax(MAX_LONG_TIME_MIN - MIN_LONG_TIME_MIN);
        seekLongTime.setProgress(start - MIN_LONG_TIME_MIN);
        tvLongTimeValue.setText(start + " 分钟");
        seekLongTime.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                int minutes = progress + MIN_LONG_TIME_MIN;
                tvLongTimeValue.setText(minutes + " 分钟");
                if (!fromUser) return;
                setLongTimeThresholdMin(SettingsActivity.this, minutes);
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
            }
        });
    }

    /** 阈值行与下面两条提醒跟随总开关：关掉后滑杆不可拖、提醒开关不可点，存值都保留 */
    private void refreshLongTimeRow(boolean markOn) {
        boolean timerOn = switchTimer == null || switchTimer.isChecked();
        boolean active = markOn && timerOn;
        seekLongTime.setEnabled(active);
        int primary = getColor(active ? R.color.text_primary : R.color.text_secondary);
        tvLongTimeTitle.setTextColor(primary);
        tvLongTimeValue.setTextColor(primary);
        tvLongTimeHint.setTextColor(getColor(R.color.text_secondary));
        if (!timerOn) {
            tvLongTimeHint.setText("复习计时已关闭，超时提醒不生效");
        } else if (!markOn) {
            tvLongTimeHint.setText("已关闭，本题计时不变色，也不会震动、不会响铃");
        } else {
            tvLongTimeHint.setText("本题用时超过下面的阈值就算超时：复习页的本题计时变红，并按下面两个开关提醒");
        }
        refreshOvertimeRows(active);
    }

    /** 「复习计时」关掉后，它下面两块子项一起置灰：开关不可点、文字转次要色、超时滑杆不可拖，存值保留 */
    private void refreshTimerDependents(boolean timerOn) {
        if (switchPauseOffPage == null || switchLongTime == null) return;
        switchPauseOffPage.setEnabled(timerOn);
        applySwitchState(switchPauseOffPage, switchPauseOffPage.isChecked(), timerOn);
        tvPauseTitle.setTextColor(getColor(timerOn ? R.color.text_primary : R.color.text_secondary));
        tvPauseHint.setTextColor(getColor(R.color.text_secondary));
        tvPauseHint.setText(timerOn
                ? "息屏、切后台、进管理本题或详情页期间都不推进计时，回来接着算；关闭后按普通离开算，30 分钟内回来会把空档补进本题"
                : "复习计时已关闭，此项暂不生效");
        if (timerGuide != null) timerGuide.setBackgroundColor(getColor(R.color.divider));

        switchLongTime.setEnabled(timerOn);
        applySwitchState(switchLongTime, switchLongTime.isChecked(), timerOn);
        refreshLongTimeRow(switchLongTime.isChecked());
    }

    /** 子项随「主页柱图」启停：柱图关掉后置灰、标题转次要色，本来的值不动 */
    private void refreshChartDependents(boolean chartOn) {
        if (switchTodayDest == null) return;
        switchTodayDest.setEnabled(chartOn);
        applySwitchState(switchTodayDest, switchTodayDest.isChecked(), chartOn);
        tvTodayDestTitle.setTextColor(getColor(chartOn ? R.color.text_primary : R.color.text_secondary));
        tvTodayDestHint.setTextColor(getColor(R.color.text_secondary));
        tvTodayDestHint.setText(chartOn
                ? "未来柱底部深一段，标出今天做完的题排到了哪天；点一格可在提示条里拆出其中几道"
                : "主页柱图已关闭，此项暂不生效");
    }

    /** 两个提醒开关随总开关启停：标题转次要色、开关置灰，开关本来的值不动 */
    private void refreshOvertimeRows(boolean markOn) {
        if (switchOvertimeVibrate == null) return;
        int titleColor = getColor(markOn ? R.color.text_primary : R.color.text_secondary);
        switchOvertimeVibrate.setEnabled(markOn);
        switchOvertimeSound.setEnabled(markOn);
        applySwitchState(switchOvertimeVibrate, switchOvertimeVibrate.isChecked(), markOn);
        applySwitchState(switchOvertimeSound, switchOvertimeSound.isChecked(), markOn);
        tvOvertimeVibrateTitle.setTextColor(titleColor);
        tvOvertimeSoundTitle.setTextColor(titleColor);
        tvOvertimeVibrateHint.setTextColor(getColor(R.color.text_secondary));
        tvOvertimeSoundHint.setTextColor(getColor(R.color.text_secondary));
    }

    /** 打卡行可用性跟随自然日模式：自然日关 → 灰置禁用，不回写持久值 */    private void refreshCheckinRow() {
        SharedPreferences sp = getSharedPreferences("settings", MODE_PRIVATE);
        boolean naturalOn = sp.getBoolean(KEY_NATURAL_DAY, true);
        boolean checked = sp.getBoolean(KEY_CHECKIN_ENABLED, true);

        refreshingCheckin = true;
        switchCheckin.setEnabled(naturalOn);
        switchCheckin.setChecked(checked);
        refreshingCheckin = false;

        applySwitchState(switchCheckin, checked, naturalOn);
        if (naturalOn) {
            tvCheckinTitle.setTextColor(getColor(R.color.text_primary));
            tvCheckinHint.setText("完成今日目标或待复习清零后可在主页打卡，历史记录可在日历中查看");
            tvCheckinHint.setTextColor(getColor(R.color.text_secondary));
            checkinGuide.setBackgroundColor(getColor(R.color.divider));
        } else {
            tvCheckinTitle.setTextColor(getColor(R.color.text_secondary));
            tvCheckinHint.setText("24 小时模式无固定日界，打卡功能不可用；历史记录仍保留");
            tvCheckinHint.setTextColor(getColor(R.color.state_warn_text));
            checkinGuide.setBackgroundColor(getColor(R.color.divider));
        }
    }

    /** 每日复习量行：右侧只写当前值，标题与说明固定 */
    private void refreshBudgetRow() {
        if (tvBudgetValue == null) return;
        int budget = QuestionStorage.getDailyBudget(this);
        tvBudgetValue.setText(budget <= 0 ? "不限量" : budget + " 题/天");
    }

    /** S 级复习方式行：右侧只写当前方式 */
    private void refreshScheduleRow() {
        TextView value = findViewById(R.id.tv_schedule_value);
        if (value == null) return;
        boolean levelMode = getScheduleMode(this) == ReviewSchedule.MODE_LEVEL;
        value.setText(levelMode ? "30 天左右抽查" : "越熟越少");
    }

    /** 复习记录上限行：右侧写当前上限（条/题库） */
    private void refreshHistoryCapRow() {
        TextView value = findViewById(R.id.tv_history_cap_value);
        if (value == null) return;
        value.setText(getHistoryCap(this) + " 条");
    }

    /** 导入画质行：右侧写当前档，副标题写这档的实际代价 */
    private void refreshImageQualityRow() {
        int quality = getImageQuality(this);
        TextView value = findViewById(R.id.tv_image_quality_value);
        TextView hint = findViewById(R.id.tv_image_quality_hint);
        if (value == null || hint == null) return;
        value.setText(ImageQuality.label(quality));
        hint.setText(ImageQuality.hint(quality));
    }

    /** 三选弹窗：当前档高亮为主按钮，其余次级；选中即落盘并刷新这一行 */
    private void showImageQualityDialog() {
        int cur = getImageQuality(this);
        int[] options = {ImageQuality.STANDARD, ImageQuality.HIGH, ImageQuality.ORIGINAL};
        String[] labels = new String[options.length];
        Runnable[] runs = new Runnable[options.length];
        int[] styles = new int[options.length];
        for (int i = 0; i < options.length; i++) {
            final int quality = options[i];
            // 当前档加 ✓ 前缀，与主页柱图菜单的选中提示一致
            labels[i] = (quality == cur ? "✓ " : "") + ImageQuality.label(quality);
            runs[i] = () -> {
                setImageQuality(this, quality);
                refreshImageQualityRow();
            };
            styles[i] = quality == cur ? AppDialog.STYLE_PRIMARY : AppDialog.STYLE_SECONDARY;
        }
        AppDialog.actions(this, "导入画质",
                "只影响之后新导入的图；已经存进来的图片不会跟着变清晰。"
                        + "\n三档的实际尺寸与体积见设置页说明。",
                labels, runs, styles, null)
                .setOnDismissListener(d -> imageQualityOpen = false);
        imageQualityOpen = true;
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        budgetController.saveInstanceState(outState);
        historyCapController.saveInstanceState(outState);
        scheduleController.saveInstanceState(outState);
        outState.putBoolean(KEY_IMAGE_QUALITY_DIALOG_OPEN, imageQualityOpen);
    }

    private void applySwitchState(Switch switchView, boolean isChecked, boolean enabled) {
        if (!enabled) {
            switchView.setThumbTintList(getColorStateList(R.color.switch_thumb_disabled));
            switchView.setTrackTintList(getColorStateList(R.color.switch_track_disabled));
            return;
        }
        if (isChecked) {
            switchView.setThumbTintList(getColorStateList(R.color.switch_thumb));
            switchView.setTrackTintList(getColorStateList(R.color.switch_track));
        } else {
            switchView.setThumbTintList(getColorStateList(R.color.switch_thumb_disabled));
            switchView.setTrackTintList(getColorStateList(R.color.switch_track_disabled));
        }
    }

    /** 分组快捷胶囊：点一下滚到该组标题，滚动时高亮当前所在的组 */
    private void bindGroupChips() {
        final android.widget.ScrollView scroll = findViewById(R.id.settings_scroll);
        final int[] titleIds = {R.id.group_daily, R.id.group_review, R.id.group_display,
                R.id.group_home, R.id.group_data};
        final int[] chipIds = {R.id.chip_daily, R.id.chip_review, R.id.chip_display,
                R.id.chip_home, R.id.chip_data};
        final View[] titles = new View[titleIds.length];
        final TextView[] chips = new TextView[chipIds.length];
        for (int i = 0; i < titleIds.length; i++) {
            titles[i] = findViewById(titleIds[i]);
            chips[i] = findViewById(chipIds[i]);
        }
        final int gap = Math.round(getResources().getDisplayMetrics().density * 4);
        final int[] active = {0};
        // 点过哪枚胶囊就锁住哪枚：滚动动画期间、以及最后一组贴不到顶部时，都不会把高亮抢走；
        // 手指自己往下拖时解开，交回几何判定
        final int[] lock = {-1};
        paintGroupChips(chips, 0);
        for (int i = 0; i < chips.length; i++) {
            final int index = i;
            chips[i].setOnClickListener(v -> {
                scroll.smoothScrollTo(0, Math.max(0, titles[index].getTop() - gap));
                lock[0] = index;
                active[0] = index;
                paintGroupChips(chips, index);
            });
        }
        scroll.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) lock[0] = -1;
            return false;
        });
        final View content = findViewById(R.id.settings_content);
        // 手滚时取「已经滚过顶部的那一组」：判定线压在屏幕上方 8dp；滚到底直接算最后一组
        final int offset = Math.round(getResources().getDisplayMetrics().density * 8);
        scroll.setOnScrollChangeListener((v, scrollX, scrollY, oldX, oldY) -> {
            if (lock[0] >= 0) return;
            int current = 0;
            for (int i = 0; i < titles.length; i++) {
                if (titles[i].getTop() - offset <= scrollY) current = i;
            }
            if (content != null && scrollY >= content.getHeight() - scroll.getHeight() - 1) {
                current = titles.length - 1;
            }
            if (current != active[0]) {
                active[0] = current;
                paintGroupChips(chips, current);
            }
        });
        // 旋转重建后 ScrollView 会自己恢复滚动位置，胶囊高亮按恢复后的位置重算，不要固定回第一组
        scroll.post(() -> {
            if (lock[0] >= 0) {
                paintGroupChips(chips, lock[0]);
                return;
            }
            int y = scroll.getScrollY();
            int current = 0;
            for (int i = 0; i < titles.length; i++) {
                if (titles[i].getTop() - offset <= y) current = i;
            }
            if (content != null && y >= content.getHeight() - scroll.getHeight() - 1) {
                current = titles.length - 1;
            }
            active[0] = current;
            paintGroupChips(chips, current);
        });
    }

    private void paintGroupChips(TextView[] chips, int activeIndex) {
        for (int i = 0; i < chips.length; i++) {
            boolean on = i == activeIndex;
            chips[i].setBackgroundResource(on ? R.drawable.bg_chip_on : R.drawable.bg_chip_off);
            chips[i].setTextColor(getColor(on ? R.color.white : R.color.text_secondary));
        }
    }
}
