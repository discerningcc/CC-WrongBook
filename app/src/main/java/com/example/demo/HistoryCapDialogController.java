package com.example.demo;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;

/**
 * 复习记录上限弹窗：一根 100..1000（每档 100）的滑杆。
 * 与每日复习量弹窗不同，拖动只改草稿，点「确定」才落盘并按新上限清理更早的记录，
 * 所以滑杆下方的提示会实时预演「这一档会删掉多少条」，避免盲删。
 * 打开态与草稿档位随 savedInstanceState 留存，旋转回来还是原位。
 */
final class HistoryCapDialogController {

    private static final String KEY_DIALOG_OPEN = "history_cap_dialog_open";
    private static final String KEY_DRAFT = "history_cap_dialog_draft";

    private static final int STEPS =
            (SettingsActivity.MAX_HISTORY_CAP - SettingsActivity.MIN_HISTORY_CAP)
                    / SettingsActivity.HISTORY_CAP_STEP;

    private boolean open = false;
    private int draft = SettingsActivity.DEFAULT_HISTORY_CAP;

    void show(AppCompatActivity activity, Runnable onChanged) {
        show(activity, -1, onChanged);
    }

    private void show(final AppCompatActivity activity, int preset, final Runnable onChanged) {
        final int current = SettingsActivity.getHistoryCap(activity);
        final int start = preset > 0 ? SettingsActivity.clampHistoryCap(preset) : current;

        BottomSheetDialog dialog = new BottomSheetDialog(activity);
        View root = LayoutInflater.from(activity).inflate(R.layout.dialog_history_cap, null);
        dialog.setContentView(root);

        View sheet = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
        if (sheet != null) {
            BottomSheetBehavior<View> behavior = BottomSheetBehavior.from(sheet);
            behavior.setPeekHeight(BottomSheetBehavior.PEEK_HEIGHT_AUTO);
            behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
        }

        final TextView value = root.findViewById(R.id.tv_history_cap_current);
        final TextView hint = root.findViewById(R.id.tv_history_cap_hint);
        final SeekBar seek = root.findViewById(R.id.seek_history_cap);
        // 目录只扫这一次，之后每帧预演都在这份计数上算，拖动不卡
        final java.util.Map<String, Integer> counts = SessionStorage.archivedCountByBank(activity);

        seek.setMax(STEPS);
        seek.setProgress((start - SettingsActivity.MIN_HISTORY_CAP) / SettingsActivity.HISTORY_CAP_STEP);
        draft = start;
        renderDraft(activity, value, hint, counts, start);

        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                int cap = SettingsActivity.MIN_HISTORY_CAP + progress * SettingsActivity.HISTORY_CAP_STEP;
                draft = cap;
                renderDraft(activity, value, hint, counts, cap);
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
            }
        });

        root.findViewById(R.id.btn_history_cap_cancel).setOnClickListener(v -> dialog.dismiss());
        root.findViewById(R.id.btn_history_cap_confirm).setOnClickListener(v -> {
            int cap = draft;
            if (cap != current) {
                SettingsActivity.setHistoryCap(activity, cap);
                int removed = SessionStorage.trimAll(activity);
                if (removed > 0) {
                    Toast.makeText(activity, "已按上限清理 " + removed + " 条更早的记录",
                            Toast.LENGTH_SHORT).show();
                }
                if (onChanged != null) onChanged.run();
            }
            dialog.dismiss();
        });

        dialog.setOnDismissListener(d -> open = false);
        open = true;
        dialog.show();
    }

    /** 大字当前档 + 下方预演：这一档会不会删、删多少 */
    private void renderDraft(AppCompatActivity activity, TextView value, TextView hint,
                             java.util.Map<String, Integer> counts, int cap) {
        value.setText(String.valueOf(cap));
        int over = SessionStorage.overCap(counts, cap);
        if (over <= 0) {
            hint.setTextColor(activity.getColor(R.color.text_secondary));
            hint.setText("现有记录都在上限内，确定后不会删除任何记录");
        } else {
            hint.setTextColor(activity.getColor(R.color.state_danger_text));
            hint.setText("确定后将删除 " + over + " 条更早的记录，删除后无法恢复");
        }
    }

    void saveInstanceState(Bundle outState) {
        outState.putBoolean(KEY_DIALOG_OPEN, open);
        if (open) outState.putInt(KEY_DRAFT, draft);
    }

    /** 仅系统重建（savedInstanceState 非空）时恢复弹窗；新建流程不重弹 */
    void restore(Bundle savedInstanceState, AppCompatActivity activity, Runnable onChanged) {
        if (savedInstanceState == null) return;
        if (savedInstanceState.getBoolean(KEY_DIALOG_OPEN, false)) {
            show(activity, savedInstanceState.getInt(KEY_DRAFT, draft), onChanged);
        }
    }
}
