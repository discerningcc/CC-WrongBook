package com.example.demo;

import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;

import java.util.ArrayList;
import java.util.List;

public class SettingsActivity extends AppCompatActivity {
    public static final String KEY_NATURAL_DAY = "natural_day_enabled";
    public static final String KEY_TIMER_ENABLED = "timer_enabled";
    /** 打卡总开关（默认开）；关闭自然日模式后该项不可编辑 */
    public static final String KEY_CHECKIN_ENABLED = "checkin_enabled";
    /** 图片编辑：点裁剪时是否自动把选框收紧到内容上（默认开） */
    public static final String KEY_AUTO_TRIM = "auto_trim_enabled";
    /** 主页是否显示「未来 7 天到期柱」（默认开） */
    public static final String KEY_SHOW_DUE_CHART = "show_due_chart";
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

    /** 设置项的存储位置，编辑页等别处读同一份 */
    private static final String SP_SETTINGS = "settings";

    /** 主页柱图开关 */
    public static boolean isDueChartEnabled(android.content.Context context) {
        return context.getSharedPreferences(SP_SETTINGS, MODE_PRIVATE)
                .getBoolean(KEY_SHOW_DUE_CHART, true);
    }

    /** 主页备份提示开关 */
    public static boolean isBackupHintEnabled(android.content.Context context) {
        return context.getSharedPreferences(SP_SETTINGS, MODE_PRIVATE)
                .getBoolean(KEY_SHOW_BACKUP_HINT, true);
    }

    /** 自动去白边是否开启；编辑页进裁剪前读它决定选框是收紧还是四边内缩 */
    public static boolean isAutoTrimEnabled(android.content.Context context) {
        return context.getSharedPreferences(SP_SETTINGS, MODE_PRIVATE)
                .getBoolean(KEY_AUTO_TRIM, true);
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

    /** 记住拼接弹窗里那次勾选结果；下次打开沿用 */
    public static void setStitchDeleteSource(android.content.Context context, boolean deleteSource) {
        context.getSharedPreferences(SP_SETTINGS, MODE_PRIVATE)
                .edit().putBoolean(KEY_STITCH_DELETE_SOURCE, deleteSource).apply();
    }

    private Switch switchCheckin;
    private TextView tvCheckinHint;
    private TextView tvCheckinTitle;
    private View checkinGuide;
    private TextView budgetRow;
    private TextView tvClearCheckinHint;
    private View rowClearCheckin;
    /** 复习量弹窗：档位/自定义/无限与旋转留存统一由控制器承载 */
    private final BudgetDialogController budgetController = new BudgetDialogController();
    /** 程序化刷新开关时屏蔽监听回写，避免禁用态误落盘 */
    private boolean refreshingCheckin = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);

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

        Switch switchTimer = findViewById(R.id.switch_timer);
        boolean timerEnabled = sp.getBoolean(KEY_TIMER_ENABLED, true);
        switchTimer.setChecked(timerEnabled);
        applySwitchState(switchTimer, timerEnabled, true);
        switchTimer.setOnCheckedChangeListener((buttonView, isChecked) -> {
            sp.edit().putBoolean(KEY_TIMER_ENABLED, isChecked).apply();
            applySwitchState(switchTimer, isChecked, true);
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

        Switch switchAutoTrim = findViewById(R.id.switch_auto_trim);        boolean autoTrim = sp.getBoolean(KEY_AUTO_TRIM, true);
        switchAutoTrim.setChecked(autoTrim);
        applySwitchState(switchAutoTrim, autoTrim, true);
        switchAutoTrim.setOnCheckedChangeListener((buttonView, isChecked) -> {
            sp.edit().putBoolean(KEY_AUTO_TRIM, isChecked).apply();
            applySwitchState(switchAutoTrim, isChecked, true);
        });

        Switch switchDueChart = findViewById(R.id.switch_due_chart);
        boolean showChart = sp.getBoolean(KEY_SHOW_DUE_CHART, true);
        switchDueChart.setChecked(showChart);
        applySwitchState(switchDueChart, showChart, true);
        switchDueChart.setOnCheckedChangeListener((buttonView, isChecked) -> {
            sp.edit().putBoolean(KEY_SHOW_DUE_CHART, isChecked).apply();
            applySwitchState(switchDueChart, isChecked, true);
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
        budgetRow = findViewById(R.id.tv_budget_row);
        refreshBudgetRow(budgetRow);
        budgetRow.setOnClickListener(v ->
                budgetController.showBudgetDialog(this, () -> refreshBudgetRow(budgetRow)));

        budgetController.restore(savedInstanceState, this, () -> refreshBudgetRow(budgetRow));

        // 清空打卡记录：只删日历这一份数据，题库与复习进度不受影响
        rowClearCheckin = findViewById(R.id.ll_clear_checkin);
        tvClearCheckinHint = findViewById(R.id.tv_clear_checkin_hint);
        refreshClearCheckinRow();
        rowClearCheckin.setOnClickListener(v -> showClearCheckinConfirm());
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 回到设置页时重算天数：刚打卡 / 刚导入过日历都会变
        if (rowClearCheckin != null) refreshClearCheckinRow();
    }

    /** 打卡行：有几天就写几天，0 天置灰不可点 */
    private void refreshClearCheckinRow() {
        TextView title = findViewById(R.id.tv_clear_checkin_title);
        List<CheckinRecord> list = CheckinStorage.loadAll(this);   // 已按打卡时间倒序
        List<String> keys = new ArrayList<>();
        for (CheckinRecord r : list) {
            if (r != null && r.dateKey != null) keys.add(r.dateKey);
        }
        if (keys.isEmpty()) {
            title.setTextColor(getColor(R.color.text_secondary));
            tvClearCheckinHint.setText("本机还没有打卡记录");
            tvClearCheckinHint.setTextColor(getColor(R.color.text_hint));
            rowClearCheckin.setClickable(false);
            return;
        }
        title.setTextColor(getColor(R.color.state_danger_text));
        tvClearCheckinHint.setText("共 " + keys.size() + " 天 · 最近一次 " + keys.get(0)
                + " · 只删日历，题库与复习进度不受影响");
        tvClearCheckinHint.setTextColor(getColor(R.color.text_hint));
        rowClearCheckin.setClickable(true);
    }

    /** 清空确认：写明天数与日期，今天也包含时单独提醒可重新打卡 */
    private void showClearCheckinConfirm() {
        List<CheckinRecord> list = CheckinStorage.loadAll(this);
        List<String> keys = new ArrayList<>();
        for (CheckinRecord r : list) {
            if (r != null && r.dateKey != null) keys.add(r.dateKey);
        }
        if (keys.isEmpty()) return;
        StringBuilder msg = new StringBuilder("将删除本机全部 " + keys.size() + " 天打卡：")
                .append(CheckinStorage.dayListText(keys, 3)).append("。")
                .append("\n题库、复习进度、复习记录都不受影响；日历与连续打卡天数会归零。");
        if (keys.contains(CheckinStorage.todayKey())) {
            msg.append("\n今天这条也会删掉，之后仍可重新打卡。");
        }
        AppDialog.confirm(this, "清空打卡记录？", msg.toString(), "清空", true, () -> {
            int removed = CheckinStorage.clearAll(this);
            Toast.makeText(this, "已清空 " + removed + " 天打卡记录", Toast.LENGTH_SHORT).show();
            refreshClearCheckinRow();
        });
    }

    /** 打卡行可用性跟随自然日模式：自然日关 → 灰置禁用，不回写持久值 */
    private void refreshCheckinRow() {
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

    private void refreshBudgetRow(TextView row) {
        int budget = QuestionStorage.getDailyBudget(this);
        if (budget <= 0) {
            row.setText("每日复习量：不限量（到期多少做多少）（点此修改）");
        } else {
            row.setText("每日复习量：" + budget + " 题/天（点此修改）");
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        budgetController.saveInstanceState(outState);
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
}
