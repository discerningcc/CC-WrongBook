package com.example.demo;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.method.ScrollingMovementMethod;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * 全应用统一弹窗：浅色圆角卡片（corner_card 14dp）、18sp 粗体标题、14sp 次级正文、
 * 46dp 按钮。危险操作的主按钮改用白底 + 危险色描边 + 危险色文字，避免和普通确认长一样。
 *
 * 四种形态：info（单按钮「知道了」）、confirm（取消 + 主操作）、input（带输入框）、
 * actions（竖排多动作，最后固定「取消」）。
 */
public final class AppDialog {

    /** 正文默认最多显示的行数，超出部分在正文内滑动 */
    private static final int DEFAULT_MESSAGE_LINES = 8;

    private AppDialog() {
    }

    /** 单按钮信息提示，按钮固定「知道了」 */
    public static Dialog info(Activity activity, String title, String message) {
        return info(activity, title, message, null);
    }

    /**
     * 进度弹窗：同一张卡片壳，标题下是阶段行 + 圆角进度条 + 明细行，没有按钮。
     * 不可点外部/返回关闭；拿到的句柄用来更新阶段、百分比与明细。
     */
    public static ProgressBox progress(Activity activity, String title) {
        Dialog dialog = build(activity, title, null, null);
        dialog.findViewById(R.id.ll_card_actions).setVisibility(View.GONE);
        dialog.findViewById(R.id.ll_card_progress).setVisibility(View.VISIBLE);
        dialog.setCancelable(false);
        dialog.setCanceledOnTouchOutside(false);
        ProgressBox box = new ProgressBox(dialog);
        dialog.show();
        box.setBusy();   // 首帧先按“还不知道总量”画，避免停在 0%
        return box;
    }

    /** 单按钮信息提示，关闭后回调可为 null */
    public static Dialog info(Activity activity, String title, String message, Runnable onClose) {
        return info(activity, title, message, onClose, DEFAULT_MESSAGE_LINES);
    }

    /**
     * 单按钮信息提示；messageMaxLines 用于长文案（如帮助说明），
     * 默认 8 行、超出部分在正文里滑动。
     */
    public static Dialog info(Activity activity, String title, String message, Runnable onClose,
                              int messageMaxLines) {
        Dialog dialog = build(activity, title, message, null, messageMaxLines);
        View root = dialog.findViewById(R.id.ll_card_actions);
        LinearLayout actions = (LinearLayout) root;
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.addView(button(activity, STYLE_PRIMARY, "知道了"));
        wire(actions, 0, dialog, onClose);
        dialog.show();
        return dialog;
    }

    /** 双按钮确认：左「取消」右主操作，danger 为 true 时主按钮走危险描边样式 */
    public static Dialog confirm(Activity activity, String title, String message,
                                 String confirmText, boolean danger, Runnable onConfirm) {
        return confirm(activity, title, message, confirmText, danger, onConfirm, null);
    }

    /** 双按钮确认，onCancel 在点「取消」或点外部/返回时触发，可为 null */
    public static Dialog confirm(Activity activity, String title, String message,
                                 String confirmText, boolean danger, Runnable onConfirm, Runnable onCancel) {
        return confirm(activity, title, message, "取消", confirmText, danger, onConfirm, onCancel);
    }

    /**
     * 双按钮确认，左侧按钮文案可自定义（如把信息弹窗的关闭键写「关闭」）。
     * onCancel 在点左键或点外部/返回时触发，可为 null。
     */
    public static Dialog confirm(Activity activity, String title, String message, String cancelText,
                                 String confirmText, boolean danger, Runnable onConfirm, Runnable onCancel) {
        Dialog dialog = build(activity, title, message, null);
        LinearLayout actions = dialog.findViewById(R.id.ll_card_actions);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.addView(button(activity, STYLE_SECONDARY, cancelText));
        actions.addView(button(activity, danger ? STYLE_DANGER : STYLE_PRIMARY, confirmText));
        wireConfirm(actions, dialog, onConfirm, onCancel);
        dialog.show();
        return dialog;
    }

    /** 输入弹窗：confirmText 为确认按钮文案，回调拿到 trim 后的文本 */
    public static Dialog input(Activity activity, String title, String hint, String initial,
                               String confirmText, Consumer<String> onConfirm) {
        Dialog dialog = build(activity, title, null, hint);
        EditText input = dialog.findViewById(R.id.et_card_input);
        input.setVisibility(View.VISIBLE);
        if (initial != null) {
            input.setText(initial);
            input.setSelection(initial.length());
        }
        LinearLayout actions = dialog.findViewById(R.id.ll_card_actions);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.addView(button(activity, STYLE_SECONDARY, "取消"));
        actions.addView(button(activity, STYLE_PRIMARY, confirmText));
        TextView cancel = (TextView) actions.getChildAt(0);
        TextView ok = (TextView) actions.getChildAt(1);
        cancel.setLayoutParams(rowParams(activity));
        LinearLayout.LayoutParams okParams = rowParams(activity);
        okParams.leftMargin = dp(activity, 10);
        ok.setLayoutParams(okParams);
        cancel.setOnClickListener(v -> dialog.dismiss());
        ok.setOnClickListener(v -> {
            String text = input.getText().toString().trim();
            dialog.dismiss();
            if (onConfirm != null) onConfirm.accept(text);
        });
        dialog.show();
        if (initial == null) input.requestFocus();
        return dialog;
    }

    /**
     * 竖排多动作弹窗：每个按钮占一行；onCancel 非空时补一个「取消」行，
     * 为空则不补（与原来的两/三按钮弹窗一致）。labels 与 runs 一一对应，文案为 null 的项跳过。
     */
    public static Dialog actions(Activity activity, String title, String message,
                                 String[] labels, Runnable[] runs, Runnable onCancel) {
        return actions(activity, title, message, labels, runs, null, onCancel);
    }

    /**
     * 同上，styles 可逐行指定按钮样式（AppDialog.STYLE_*）；为 null 或长度不足时按默认：
     * 第一行主按钮、其余次级按钮。
     */
    public static Dialog actions(Activity activity, String title, String message,
                                 String[] labels, Runnable[] runs, int[] styles, Runnable onCancel) {
        Dialog dialog = build(activity, title, message, null);
        fillActions(activity, dialog, labels, runs, styles, onCancel);
        dialog.show();
        return dialog;
    }

    /**
     * 竖排多动作弹窗 + 正文下方一个可勾选行（默认状态由调用方给，勾选变化即时回调，
     * 用于把选择记进 SharedPreferences）。动作区与 {@link #actions} 完全一致。
     */
    public static Dialog actionsWithCheck(Activity activity, String title, String message,
                                          String optionText, boolean optionChecked,
                                          Consumer<Boolean> onOptionChange,
                                          String[] labels, Runnable[] runs, Runnable onCancel) {
        Dialog dialog = build(activity, title, message, null);
        addCheckRow(activity, dialog, optionText, optionChecked, onOptionChange);
        fillActions(activity, dialog, labels, runs, null, onCancel);
        dialog.show();
        return dialog;
    }

    /**
     * 多勾选行弹窗：正文下方纵排若干可勾选行（文案与初始状态由调用方给），
     * 勾选变化按「行下标 + 新状态」回调；底部并排「取消 + confirmText」。
     */
    public static Dialog checks(Activity activity, String title, String message,
                                String[] optionTexts, boolean[] initial,
                                BiConsumer<Integer, Boolean> onToggle,
                                String confirmText, Runnable onConfirm, Runnable onCancel) {
        Dialog dialog = build(activity, title, message, null);
        for (int i = 0; i < optionTexts.length; i++) {
            final int index = i;
            addCheckRow(activity, dialog, optionTexts[i],
                    initial != null && i < initial.length && initial[i],
                    checked -> {
                        if (onToggle != null) onToggle.accept(index, checked);
                    });
        }
        LinearLayout actions = dialog.findViewById(R.id.ll_card_actions);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.addView(button(activity, STYLE_SECONDARY, "取消"));
        actions.addView(button(activity, STYLE_PRIMARY, confirmText));
        View cancel = actions.getChildAt(0);
        View ok = actions.getChildAt(1);
        cancel.setLayoutParams(rowParams(activity));
        LinearLayout.LayoutParams okParams = rowParams(activity);
        okParams.leftMargin = dp(activity, 10);
        ok.setLayoutParams(okParams);
        cancel.setOnClickListener(v -> {
            dialog.dismiss();
            if (onCancel != null) onCancel.run();
        });
        ok.setOnClickListener(v -> {
            dialog.dismiss();
            if (onConfirm != null) onConfirm.run();
        });
        dialog.setOnCancelListener(d -> {
            if (onCancel != null) onCancel.run();
        });
        dialog.show();
        return dialog;
    }

    /**
     * 导入内容选择弹窗：正文下方若干勾选行（enabled=false 的行置灰、不可点，右侧标「备份未包含」），
     * 底部是本次导入的动作（覆盖 / 另存 / 导入，由调用方给）+ 取消。
     * 勾选变化按「行下标 + 新状态」即时回调；点击动作时弹窗先关，再执行对应 Runnable。
     */
    public static Dialog importOptions(Activity activity, String title, String message,
                                       String[] optionTexts, boolean[] checked, boolean[] enabled,
                                       BiConsumer<Integer, Boolean> onToggle,
                                       String[] actionLabels, Runnable[] actionRuns,
                                       int[] actionStyles, Runnable onCancel) {
        Dialog dialog = build(activity, title, message, null);
        for (int i = 0; i < optionTexts.length; i++) {
            final int index = i;
            boolean usable = enabled == null || i >= enabled.length || enabled[i];
            boolean on = usable && checked != null && i < checked.length && checked[i];
            addCheckRow(activity, dialog, optionTexts[i], on, usable,
                    usable ? null : "备份未包含",
                    newOn -> {
                        if (onToggle != null) onToggle.accept(index, newOn);
                    });
        }
        fillActions(activity, dialog, actionLabels, actionRuns, actionStyles, onCancel);
        dialog.show();
        return dialog;
    }

    /** 竖排动作区：每行一个按钮，styles 为空时首行主按钮其余次级，onCancel 非空才补「取消」 */
    private static void fillActions(Activity activity, Dialog dialog,
                                    String[] labels, Runnable[] runs, int[] styles, Runnable onCancel) {
        LinearLayout actions = dialog.findViewById(R.id.ll_card_actions);
        // 只改宽高，保留布局里定义的正文与按钮区间距；直接 new LayoutParams 会把 margin 一起抹掉
        LinearLayout.LayoutParams actionParams =
                (LinearLayout.LayoutParams) actions.getLayoutParams();
        actionParams.width = ViewGroup.LayoutParams.MATCH_PARENT;
        actionParams.height = ViewGroup.LayoutParams.WRAP_CONTENT;
        actions.setLayoutParams(actionParams);
        actions.setOrientation(LinearLayout.VERTICAL);
        int index = 0;
        for (int i = 0; i < labels.length; i++) {
            if (labels[i] == null) continue;
            TextView btn = button(activity,
                    styles != null && i < styles.length && styles[i] >= 0
                            ? styles[i]
                            : (index == 0 ? STYLE_PRIMARY : STYLE_SECONDARY),
                    labels[i]);
            actions.addView(btn, verticalParams(activity, index));
            index++;
        }
        if (onCancel != null) {
            dialog.setOnCancelListener(d -> onCancel.run());
            TextView cancel = button(activity, STYLE_TERTIARY, "取消");
            actions.addView(cancel, verticalParams(activity, index));
            cancel.setOnClickListener(v -> {
                dialog.dismiss();
                onCancel.run();
            });
        }
        for (int i = 0, slot = 0; i < labels.length; i++) {
            if (labels[i] == null) continue;
            final Runnable run = runs[i];
            wire(actions, slot, dialog, run);
            slot++;
        }
    }

    /** 勾选行：22dp 勾选圈（选中为蓝底白勾）+ 14sp 正文色文案，整行可点，点一次翻转并回调 */
    private static void addCheckRow(Activity activity, Dialog dialog, String text,
                                    boolean checked, Consumer<Boolean> onChange) {
        addCheckRow(activity, dialog, text, checked, true, null, onChange);
    }

    /**
     * 同上，带可用态：enabled=false 的行走禁用样式（灰圈、次要色文案，右侧附 note），不可点击。
     */
    private static void addCheckRow(Activity activity, Dialog dialog, String text,
                                    boolean checked, boolean enabled, String note,
                                    Consumer<Boolean> onChange) {
        LinearLayout host = dialog.findViewById(R.id.ll_card_items);
        host.setVisibility(View.VISIBLE);
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(activity, 44));
        row.setPadding(0, dp(activity, 8), 0, 0);

        // 与多选缩略图左上角同一个圈：22dp、蓝底白勾，未选中为空心圈
        TextView dot = new TextView(activity);
        dot.setGravity(android.view.Gravity.CENTER);
        dot.setIncludeFontPadding(false);
        dot.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        dot.setTextColor(ContextCompat.getColor(activity, R.color.white));
        dot.setBackgroundResource(checked && enabled
                ? R.drawable.bg_select_circle_on : R.drawable.bg_dialog_check_off);
        dot.setText(checked && enabled ? "✓" : "");
        if (!enabled) dot.setAlpha(0.35f);
        LinearLayout.LayoutParams dotParams =
                new LinearLayout.LayoutParams(dp(activity, 22), dp(activity, 22));
        row.addView(dot, dotParams);

        TextView label = new TextView(activity);
        label.setText(text);
        label.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                activity.getResources().getDimension(R.dimen.text_size_body));
        label.setTextColor(ContextCompat.getColor(activity,
                enabled ? R.color.text_primary : R.color.text_secondary));
        LinearLayout.LayoutParams labelParams =
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        labelParams.leftMargin = dp(activity, 10);
        row.addView(label, labelParams);

        if (note != null) {
            TextView tag = new TextView(activity);
            tag.setText(note);
            tag.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            tag.setTextColor(ContextCompat.getColor(activity, R.color.text_hint));
            LinearLayout.LayoutParams tagParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tagParams.leftMargin = dp(activity, 8);
            row.addView(tag, tagParams);
        }

        final boolean[] state = {checked && enabled};
        if (enabled) {
            row.setOnClickListener(v -> {
                state[0] = !state[0];
                dot.setBackgroundResource(state[0]
                        ? R.drawable.bg_select_circle_on : R.drawable.bg_dialog_check_off);
                dot.setText(state[0] ? "✓" : "");
                if (onChange != null) onChange.accept(state[0]);
            });
        }
        host.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    // ==================== 进度弹窗句柄 ====================

    /**
     * 进度弹窗的更新句柄：阶段行、百分比、明细行各自独立更新。
     * 总量未知时走 setBusy()：百分比自己一点点往前爬（封顶 92%），保证任何一刻都有东西在动。
     */
    public static final class ProgressBox {

        private final Dialog dialog;
        private final ProgressBar bar;
        private final TextView stepView;
        private final TextView percentView;
        private final TextView detailView;
        private final Handler handler = new Handler(Looper.getMainLooper());

        private int shown;
        private boolean busy;

        private final Runnable tick = new Runnable() {
            @Override
            public void run() {
                if (!busy) return;
                if (!dialog.isShowing()) return;
                shown = shown < 60 ? shown + 2 : shown + 1;
                if (shown > 92) shown = 92;
                bar.setProgress(shown);
                percentView.setText(shown + "%");
                handler.postDelayed(this, 500);
            }
        };

        private ProgressBox(Dialog dialog) {
            this.dialog = dialog;
            bar = dialog.findViewById(R.id.pb_progress);
            stepView = dialog.findViewById(R.id.tv_progress_step);
            percentView = dialog.findViewById(R.id.tv_progress_percent);
            detailView = dialog.findViewById(R.id.tv_progress_detail);
        }

        /** 阶段文案，如「2/4 解压内容」 */
        public void setStep(String step) {
            stepView.setText(step == null ? "" : step);
        }

        /** 明细文案，如「已解压 61.4 MB / 147 MB · 236 / 591 个文件」 */
        public void setDetail(String detail) {
            detailView.setText(detail == null ? "" : detail);
        }

        /** 确定进度：0~100；会停掉忙碌动画 */
        public void setPercent(int percent) {
            busy = false;
            handler.removeCallbacks(tick);
            shown = Math.max(0, Math.min(100, percent));
            bar.setProgress(shown);
            percentView.setText(shown + "%");
        }

        /** 总量未知：百分比缓慢自增，直到下一次 setPercent 或关闭 */
        public void setBusy() {
            if (busy) return;
            busy = true;
            handler.postDelayed(tick, 300);
        }

        public void dismiss() {
            busy = false;
            handler.removeCallbacks(tick);
            try {
                if (dialog.isShowing()) dialog.dismiss();
            } catch (Exception ignored) {
            }
        }
    }

    // ==================== 内部实现 ====================

    /** 竖排动作行样式：0 主按钮、1 次级、2 危险、3 弱化（取消行用） */
    public static final int STYLE_PRIMARY = 0;
    public static final int STYLE_SECONDARY = 1;
    public static final int STYLE_DANGER = 2;
    public static final int STYLE_TERTIARY = 3;

    /** 建卡片：标题必填，正文/输入提示按需 */
    private static Dialog build(Activity activity, String title, String message, String hint) {
        return build(activity, title, message, hint, DEFAULT_MESSAGE_LINES);
    }

    /** 正文最多 messageMaxLines 行，超出在正文内滑动，弹窗本体不会被挤出屏幕 */
    private static Dialog build(Activity activity, String title, String message, String hint,
                                int messageMaxLines) {
        Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        View view = LayoutInflater.from(activity).inflate(R.layout.dialog_card, null);
        ((TextView) view.findViewById(R.id.tv_card_title)).setText(title);
        TextView tvMessage = view.findViewById(R.id.tv_card_message);
        if (message == null || message.isEmpty()) {
            tvMessage.setVisibility(View.GONE);
        } else {
            tvMessage.setText(message);
            // 文案超长时（例如一长串日期）正文默认最多 8 行、可上下滑动，弹窗不会被挤出屏幕
            tvMessage.setMaxLines(messageMaxLines);
            tvMessage.setMovementMethod(ScrollingMovementMethod.getInstance());
        }
        EditText input = view.findViewById(R.id.et_card_input);
        if (hint != null) input.setHint(hint);
        dialog.setContentView(view);

        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int screenWidth = activity.getResources().getDisplayMetrics().widthPixels;
            int width = Math.min(screenWidth - dp(activity, 32), dp(activity, 460));
            window.setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT);
        }
        return dialog;
    }

    private static TextView button(Activity activity, int style, String text) {
        TextView btn = new TextView(activity);
        btn.setText(text);
        btn.setGravity(android.view.Gravity.CENTER);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                activity.getResources().getDimension(R.dimen.text_size_emphasis));
        btn.setTextColor(ContextCompat.getColor(activity, textColor(activity, style)));
        if (style == STYLE_DANGER) {
            btn.setBackgroundResource(R.drawable.bg_dialog_danger);
        } else {
            btn.setBackgroundResource(R.drawable.bg_prompt_button);
            btn.setBackgroundTintList(ContextCompat.getColorStateList(activity, bgColor(style)));
        }
        btn.setClickable(true);
        btn.setFocusable(true);
        return btn;
    }

    private static int bgColor(int style) {
        switch (style) {
            case STYLE_PRIMARY:
                return R.color.action_primary;
            case STYLE_TERTIARY:
                return R.color.page_bg;
            default:
                return R.color.dialog_secondary_bg;
        }
    }

    private static int textColor(Activity activity, int style) {
        switch (style) {
            case STYLE_PRIMARY:
                return R.color.white;
            case STYLE_DANGER:
                return R.color.state_danger_text;
            case STYLE_TERTIARY:
                return R.color.text_secondary;
            default:
                return R.color.action_primary;
        }
    }

    /** 并排按钮：等宽 46dp，中间 10dp 间距 */
    private static LinearLayout.LayoutParams rowParams(Activity activity) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(activity, 46), 1f);
        return lp;
    }

    /** 竖排按钮：整宽 46dp，非首个按钮上方 10dp（与并排按钮一致） */
    private static LinearLayout.LayoutParams verticalParams(Activity activity, int index) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 46));
        if (index > 0) lp.topMargin = dp(activity, 10);
        return lp;
    }

    private static void wire(LinearLayout actions, int slot, Dialog dialog, Runnable run) {
        View child = actions.getChildAt(slot);
        if (child == null) return;
        if (actions.getOrientation() == LinearLayout.HORIZONTAL) {
            LinearLayout.LayoutParams lp = rowParams((Activity) actions.getContext());
            if (slot > 0) lp.leftMargin = dp((Activity) actions.getContext(), 10);
            child.setLayoutParams(lp);
        }
        child.setOnClickListener(v -> {
            dialog.dismiss();
            if (run != null) run.run();
        });
    }

    /** 双按钮：取消走 onCancel，主操作走 onConfirm */
    private static void wireConfirm(LinearLayout actions, Dialog dialog,
                                    Runnable onConfirm, Runnable onCancel) {
        Activity activity = (Activity) actions.getContext();
        View cancel = actions.getChildAt(0);
        View ok = actions.getChildAt(1);
        LinearLayout.LayoutParams lp1 = rowParams(activity);
        cancel.setLayoutParams(lp1);
        LinearLayout.LayoutParams lp2 = rowParams(activity);
        lp2.leftMargin = dp(activity, 10);
        ok.setLayoutParams(lp2);
        cancel.setOnClickListener(v -> {
            dialog.dismiss();
            if (onCancel != null) onCancel.run();
        });
        ok.setOnClickListener(v -> {
            dialog.dismiss();
            if (onConfirm != null) onConfirm.run();
        });
        dialog.setOnCancelListener(d -> {
            if (onCancel != null) onCancel.run();
        });
    }

    private static int dp(Activity activity, int value) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                activity.getResources().getDisplayMetrics());
    }
}
