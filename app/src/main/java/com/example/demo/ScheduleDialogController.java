package com.example.demo;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;

/**
 * 复习节奏选择弹窗：「越熟越少复习」（原连续答对优先）/「熟练后 30 天左右抽查」（原等级优先）两选一。
 *
 * <p>切回「越熟越少复习」时顺手把全库等级按 streak 重投影一次
 * （见 {@link QuestionStorage#reprojectStatuses}），并把变化的题数告诉用户，
 * 因为 30 天左右抽查期间降下来的等级会跳回去。
 */
final class ScheduleDialogController {

    private static final String KEY_OPEN = "schedule_dialog_open";

    private boolean open = false;

    void show(AppCompatActivity activity, Runnable onChanged) {
        int current = SettingsActivity.getScheduleMode(activity);

        BottomSheetDialog dialog = new BottomSheetDialog(activity);
        View root = LayoutInflater.from(activity).inflate(R.layout.dialog_schedule, null);
        dialog.setContentView(root);

        View sheet = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
        if (sheet != null) {
            BottomSheetBehavior<View> behavior = BottomSheetBehavior.from(sheet);
            behavior.setPeekHeight(BottomSheetBehavior.PEEK_HEIGHT_AUTO);
            behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
        }

        TextView currentView = root.findViewById(R.id.tv_schedule_current);
        currentView.setText(current == ReviewSchedule.MODE_LEVEL
                ? "当前：熟练后 30 天左右抽查" : "当前：越熟越少复习");

        View rowStreak = root.findViewById(R.id.row_schedule_streak);
        View rowLevel = root.findViewById(R.id.row_schedule_level);
        applyRowState(rowStreak, R.id.row_schedule_streak_title, R.id.row_schedule_streak_sub,
                current == ReviewSchedule.MODE_STREAK);
        applyRowState(rowLevel, R.id.row_schedule_level_title, R.id.row_schedule_level_sub,
                current == ReviewSchedule.MODE_LEVEL);

        rowStreak.setOnClickListener(v -> {
            applyMode(activity, ReviewSchedule.MODE_STREAK);
            dialog.dismiss();
            if (onChanged != null) onChanged.run();
        });
        rowLevel.setOnClickListener(v -> {
            applyMode(activity, ReviewSchedule.MODE_LEVEL);
            dialog.dismiss();
            if (onChanged != null) onChanged.run();
        });

        root.findViewById(R.id.btn_schedule_cancel).setOnClickListener(v -> dialog.dismiss());

        dialog.setOnDismissListener(d -> open = false);
        open = true;
        dialog.show();
    }

    /** 写设置并切换内存策略；切回「越熟越少复习」时补一次等级重投影 */
    private void applyMode(AppCompatActivity activity, int mode) {
        int current = SettingsActivity.getScheduleMode(activity);
        if (current == mode) return;

        SettingsActivity.setScheduleMode(activity, mode);
        if (mode == ReviewSchedule.MODE_STREAK) {
            int changed = QuestionStorage.reprojectStatuses(activity);
            String text = changed > 0
                    ? "已切回越熟越少复习，" + changed + " 道题的等级已按答对累积重新对齐"
                    : "已切回越熟越少复习";
            Toast.makeText(activity, text, Toast.LENGTH_LONG).show();
        } else {
            Toast.makeText(activity, "已切换到熟练后 30 天左右抽查，等级从现在起独立升降",
                    Toast.LENGTH_LONG).show();
        }
    }

    private void applyRowState(View row, int titleId, int subId, boolean selected) {
        row.setBackgroundResource(selected
                ? R.drawable.bg_budget_option_selected
                : R.drawable.bg_budget_option_normal);
        TextView title = row.findViewById(titleId);
        TextView sub = row.findViewById(subId);
        title.setTextColor(row.getContext().getColor(selected
                ? R.color.home_primary : R.color.text_primary));
        sub.setTextColor(row.getContext().getColor(selected
                ? R.color.home_primary : R.color.text_secondary));
    }

    void saveInstanceState(Bundle outState) {
        outState.putBoolean(KEY_OPEN, open);
    }

    /** 仅系统重建（savedInstanceState 非空）时恢复弹窗；新建流程不重弹 */
    void restore(Bundle savedInstanceState, AppCompatActivity activity, Runnable onChanged) {
        if (savedInstanceState == null) return;
        if (savedInstanceState.getBoolean(KEY_OPEN, false)) {
            show(activity, onChanged);
        }
    }
}
