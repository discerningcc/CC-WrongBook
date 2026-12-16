package com.example.demo;
import android.widget.Toast;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import java.util.ArrayList;
import java.util.List;

public class QuestionDetailActivity extends AppCompatActivity {

    private TextView tvQuestion, tvAnswer, tvLevelBadge, tvExcludedBadge;
    private TextView tvEncId, tvEncCount, tvEncTime, tvEncHistory;
    private LinearLayout encounterBlock, attemptBlock, reviewImageLayout, answerImageLayout, answerLayout, actionGroup;
    private View answerImageScroll;
    /** 题干图横滚容器：题干为空时要压缩它的上外边距 */
    private View detailImageScroll;
    private View btnExclude, btnRestudy, btnDelete;
    private TextView btnExcludeText;
    private ImageView btnExcludeIcon;
    private ImageView btnFavorite;
    private Question currentQuestion;
    private View detailScroll;
    private final List<String> fullscreenPaths = new ArrayList<>();
    /** 全屏看图是否打开中；旋转重建后据此重弹 */
    private boolean fullscreenOpen;
    private int fullscreenIndex = -1;
    /** 内联缩略图长按菜单当前作用的图片路径；旋转重建后据此重弹，null 表示无 */
    private String inlineMenuPath;
    private String currentQid; // 保存ID，用于刷新
    /** 操作弹窗打开期间防重复点击 */
    private boolean actionBusy;
    /** 药丸信息行是否展开；详情页进入默认展开，旋转重建后据此恢复 */
    private boolean encounterExpanded = true;
    /** 作答历史是否展开（信息行里的「作答历史 N 条」，默认收起） */
    private boolean attemptExpanded;
    /** 本题流水缓存，进页面读一次；折叠态只算条数 */
    private final List<AttemptStore.Attempt> attemptCache = new ArrayList<>();
    /** 展开时最多列这么多行，再多折叠成一行「共 N 条」 */
    private static final int MAX_ATTEMPT_ROWS = 20;
    /** 超时标红：与复习记录共用设置页「超时」总闸与阈值，进页面读一次 */
    private boolean longTimeMarkEnabled = true;
    private long longTimeThresholdMs = 10 * 60 * 1000L;
    /** 打开中的操作弹窗类型；旋转重建后据此重显，null 表示无弹窗 */
    private String pendingDialog;
    private static final String KEY_FS_PATHS = "fullscreen_paths";
    private static final String KEY_FS_INDEX = "fullscreen_index";
    private static final String KEY_FS_SUPP = "fullscreen_supp";
    private static final String KEY_FS_MENU = "fullscreen_menu";
    private static final String KEY_DIALOG = "action_dialog";
    private static final String KEY_INLINE_MENU_PATH = "inline_menu_path";
    private static final String KEY_ENCOUNTER_EXPANDED = "encounter_expanded";
    private static final String KEY_ATTEMPT_EXPANDED = "attempt_expanded";
    private static final String KEY_SCROLL_Y = "detail_scroll_y";
    private static final String DIALOG_RESTUDY = "restudy";
    private static final String DIALOG_EXCLUDE = "exclude";
    private static final String DIALOG_RESTORE = "restore";
    private static final String DIALOG_DELETE = "delete";

    // 四个操作确认弹窗的统一文案：统一放 QuestionActions，与列表长按菜单共用一份，避免两处口径漂移
    private static final String T_RESTUDY = QuestionActions.T_RESTUDY;
    private static final String M_RESTUDY = QuestionActions.M_RESTUDY;
    private static final String B_RESTUDY = QuestionActions.B_RESTUDY;
    private static final String T_RESTORE = QuestionActions.T_RESTORE;
    private static final String M_RESTORE = QuestionActions.M_RESTORE;
    private static final String B_RESTORE = QuestionActions.B_RESTORE;
    private static final String T_EXCLUDE = QuestionActions.T_EXCLUDE;
    private static final String M_EXCLUDE = QuestionActions.M_EXCLUDE;
    private static final String B_EXCLUDE = QuestionActions.B_EXCLUDE;
    private static final String T_DELETE = QuestionActions.T_DELETE;
    private static final String M_DELETE = QuestionActions.M_DELETE;
    private static final String B_DELETE = QuestionActions.B_DELETE;

    /** 编辑图片：详情页没有草稿态，编辑结果回来即落库 */
    private final ActivityResultLauncher<Intent> editLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> onEditFinished(result.getResultCode(), result.getData()));

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_question_detail);
        UiInsets.apply(this);

        tvQuestion = findViewById(R.id.tv_question);
        tvAnswer = findViewById(R.id.tv_answer);
        detailScroll = findViewById(R.id.detail_scroll);
        tvLevelBadge = findViewById(R.id.tv_level_badge);
        tvExcludedBadge = findViewById(R.id.tv_excluded_badge);
        encounterBlock = findViewById(R.id.encounter_block);
        tvEncId = findViewById(R.id.tv_enc_id);
        tvEncCount = findViewById(R.id.tv_enc_count);
        tvEncTime = findViewById(R.id.tv_enc_time);
        tvEncHistory = findViewById(R.id.tv_enc_history);
        attemptBlock = findViewById(R.id.attempt_block);
        reviewImageLayout = findViewById(R.id.review_image_layout);
        detailImageScroll = findViewById(R.id.detail_image_scroll);
        answerLayout = findViewById(R.id.answer_layout);
        answerImageLayout = findViewById(R.id.answer_image_layout);
        answerImageScroll = findViewById(R.id.answer_image_scroll);
        actionGroup = findViewById(R.id.action_group);
        btnExclude = findViewById(R.id.btn_exclude);
        btnExcludeText = findViewById(R.id.btn_exclude_text);
        btnExcludeIcon = findViewById(R.id.btn_exclude_icon);
        btnRestudy = findViewById(R.id.btn_restudy);
        btnDelete = findViewById(R.id.btn_delete);
        btnFavorite = findViewById(R.id.btn_favorite);

        // 拿到ID并保存
        currentQid = getIntent().getStringExtra("qid");
        encounterExpanded = savedInstanceState == null
                || savedInstanceState.getBoolean(KEY_ENCOUNTER_EXPANDED, true);
        attemptExpanded = savedInstanceState != null
                && savedInstanceState.getBoolean(KEY_ATTEMPT_EXPANDED, false);
        loadQuestionData(); // 加载题目
        // 旋转重建后把页面滚回原处；等这次布局量完再滚，否则会被夹回顶部
        ScrollMemory.scrollTo(detailScroll, ScrollMemory.read(savedInstanceState, KEY_SCROLL_Y));
        restoreFullscreen(savedInstanceState);
        restoreActionDialog(savedInstanceState);
        restoreInlineMenu(savedInstanceState);

        // 顶栏返回
        findViewById(R.id.btn_back).setOnClickListener(v -> finish());

        // 修改本题
        findViewById(R.id.btn_edit).setOnClickListener(v -> {
            if (currentQuestion == null || actionBusy) return;
            Intent intent = new Intent(QuestionDetailActivity.this, AddQuestionActivity.class);
            intent.putExtra("edit_qid", currentQid);
            startActivity(intent);
        });

        // 重学本题
        btnRestudy.setOnClickListener(v -> {
            if (currentQuestion == null || actionBusy) return;
            showActionDialog(DIALOG_RESTUDY, T_RESTUDY, M_RESTUDY, B_RESTUDY, false, this::confirmRestudy);
        });

        // 斩题 / 恢复本题
        btnExclude.setOnClickListener(v -> {
            if (currentQuestion == null || actionBusy) return;
            if (currentQuestion.excluded) {
                showActionDialog(DIALOG_RESTORE, T_RESTORE, M_RESTORE, B_RESTORE, false, this::confirmRestore);
            } else {
                showActionDialog(DIALOG_EXCLUDE, T_EXCLUDE, M_EXCLUDE, B_EXCLUDE, false, this::confirmExclude);
            }
        });

        // 删除本题
        btnDelete.setOnClickListener(v -> {
            if (currentQuestion == null || actionBusy) return;
            showActionDialog(DIALOG_DELETE, T_DELETE, M_DELETE, B_DELETE, true, this::confirmDelete);
        });

        // 收藏 / 取消收藏：即时翻转并落盘，不弹确认
        btnFavorite.setOnClickListener(v -> {
            if (currentQuestion == null || actionBusy) return;
            QuestionStorage.toggleFavorite(this, currentQuestion);
            Toast.makeText(this, currentQuestion.favorite ? "已收藏" : "已取消收藏", Toast.LENGTH_SHORT).show();
            loadQuestionData();
        });

        // 等级药丸：点击展开 / 收起题目信息行
        tvLevelBadge.setOnClickListener(v -> onLevelBadgeClick());
        tvEncId.setOnClickListener(v -> copyCurrentQuestionId());
        tvEncHistory.setOnClickListener(v -> onAttemptHistoryClick());
    }

    private void confirmRestudy() {
        QuestionActions.execRestudy(this, currentQuestion);
        loadQuestionData(); // 刷新页面等级显示
    }

    private void confirmRestore() {
        QuestionActions.execRestore(this, currentQuestion);
        loadQuestionData();
    }

    private void confirmExclude() {
        QuestionActions.execExclude(this, currentQuestion);
        loadQuestionData();
    }

    private void confirmDelete() {
        QuestionActions.execDelete(this, currentQuestion);
        finish();
    }

    /** 确认弹窗：打开期间置忙并记录类型，关闭后复位，避免重复点击叠弹；类型供旋转重建后重显 */
    private void showActionDialog(String kind, String title, String message, String positive,
                                  boolean danger, Runnable onConfirm) {
        pendingDialog = kind;
        actionBusy = true;
        AppDialog.confirm(this, title, message, positive, danger, () -> {
            pendingDialog = null;
            onConfirm.run();
        }).setOnDismissListener(dialog -> {
            pendingDialog = null;
            actionBusy = false;
        });
    }

    /** 旋转重建后按留存类型重显之前打开的确认弹窗；仅系统重建（savedInstanceState 非空）时执行，避免同一次 onCreate 重复弹 */
    private void restoreActionDialog(Bundle savedInstanceState) {
        if (savedInstanceState == null) return;
        pendingDialog = savedInstanceState.getString(KEY_DIALOG);
        if (pendingDialog == null || currentQuestion == null) return;
        switch (pendingDialog) {
            case DIALOG_RESTUDY:
                showActionDialog(DIALOG_RESTUDY, T_RESTUDY, M_RESTUDY, B_RESTUDY, false, this::confirmRestudy);
                break;
            case DIALOG_RESTORE:
                if (!currentQuestion.excluded) { pendingDialog = null; break; }
                showActionDialog(DIALOG_RESTORE, T_RESTORE, M_RESTORE, B_RESTORE, false, this::confirmRestore);
                break;
            case DIALOG_EXCLUDE:
                if (currentQuestion.excluded) { pendingDialog = null; break; }
                showActionDialog(DIALOG_EXCLUDE, T_EXCLUDE, M_EXCLUDE, B_EXCLUDE, false, this::confirmExclude);
                break;
            case DIALOG_DELETE:
                showActionDialog(DIALOG_DELETE, T_DELETE, M_DELETE, B_DELETE, true, this::confirmDelete);
                break;
            default:
                pendingDialog = null;
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        QuestionStorage.flush(this);   // 「重学/删除」之后的改动在离开页面前落盘
    }

    @Override
    protected void onStop() {
        super.onStop();
        // 旋转重建：先把看图与菜单收干净，别让 ImageLoader 的静态字段攥着这个即将销毁的页面
        if (isChangingConfigurations()) ImageLoader.dismissTransientUi();
    }

    // 页面重新显示时 → 自动刷新
    @Override
    protected void onResume() {
        super.onResume();
        loadQuestionData(); // 关键：每次回来都重新加载
        ScreenOn.apply(this); // 看题目详情时不自动息屏，跟随设置项
    }

    // 抽取成方法，方便刷新
    private void loadQuestionData() {
        currentQuestion = QuestionStorage.findById(this, currentQid);

        if (currentQuestion == null) {
            applyQuestionText("题目不存在");
            tvAnswer.setText("");
            tvLevelBadge.setVisibility(View.GONE);
            tvExcludedBadge.setVisibility(View.GONE);
            encounterBlock.setVisibility(View.GONE);
            btnFavorite.setVisibility(View.GONE);
            answerLayout.setVisibility(View.GONE);
            answerImageScroll.setVisibility(View.GONE);
            actionGroup.setVisibility(View.GONE);
            reviewImageLayout.removeAllViews();
            answerImageLayout.removeAllViews();
            fullscreenPaths.clear();
            return;
        }

        actionGroup.setVisibility(View.VISIBLE);

        // 头部徽章：等级 + 已斩
        String status = currentQuestion.status == null ? "E" : currentQuestion.status;
        tvLevelBadge.setText(status);
        tvLevelBadge.setBackgroundTintList(ColorStateList.valueOf(
                getColor(QuestionStorage.statusColorRes(status))));
        tvExcludedBadge.setVisibility(currentQuestion.excluded ? View.VISIBLE : View.GONE);
        tvExcludedBadge.setBackgroundTintList(ColorStateList.valueOf(getColor(R.color.text_secondary)));

        loadAttempts();
        applyEncounterVisibility(currentQuestion, status);

        btnFavorite.setVisibility(View.VISIBLE);
        btnFavorite.setImageResource(currentQuestion.favorite
                ? R.drawable.ic_star_filled : R.drawable.ic_star_outline);
        btnFavorite.setContentDescription(currentQuestion.favorite ? "取消收藏" : "收藏");

        applyQuestionText(currentQuestion.content);
        applyAnswerText(currentQuestion.answer);

        // 答案文本与答案图都为空时隐藏答案块
        boolean hasAnswerText = currentQuestion.answer != null && !currentQuestion.answer.trim().isEmpty();
        boolean hasAnswerImages = currentQuestion.answerImages != null && !currentQuestion.answerImages.isEmpty();
        answerLayout.setVisibility(hasAnswerText || hasAnswerImages ? View.VISIBLE : View.GONE);
        // 无答案图时整条横滚收起，避免卡片底部多出一条空白
        answerImageScroll.setVisibility(hasAnswerImages ? View.VISIBLE : View.GONE);

        // 斩题 / 恢复按钮状态：已斩题只留「恢复」，隐藏「重学」；普通题保留「重学 + 斩题」
        int secondaryText = getColor(R.color.text_secondary);
        int success = getColor(R.color.state_success_text);
        if (currentQuestion.excluded) {
            btnRestudy.setVisibility(View.GONE);
            btnExcludeText.setText("恢复");
            btnExcludeText.setTextColor(success);
            btnExclude.setBackgroundResource(R.drawable.bg_detail_outline_success);
            btnExcludeIcon.setImageResource(R.drawable.ic_detail_restore);
            btnExcludeIcon.setContentDescription("恢复");
        } else {
            btnRestudy.setVisibility(View.VISIBLE);
            btnExcludeText.setText("斩题");
            btnExcludeText.setTextColor(secondaryText);
            btnExclude.setBackgroundResource(R.drawable.bg_detail_outline_gray);
            btnExcludeIcon.setImageResource(R.drawable.ic_detail_exclude);
            btnExcludeIcon.setContentDescription("斩题");
        }

        // 刷新图片
        fullscreenPaths.clear();
        if (currentQuestion.contentImages != null) {
            for (String p : currentQuestion.contentImages) if (p != null && !p.isEmpty()) fullscreenPaths.add(p);
        }
        if (currentQuestion.answerImages != null) {
            for (String p : currentQuestion.answerImages) if (p != null && !p.isEmpty()) fullscreenPaths.add(p);
        }

        int idx = 0;
        reviewImageLayout.removeAllViews();
        int contentCount = countImages(currentQuestion.contentImages);
        if (currentQuestion.contentImages != null) {
            for (String path : currentQuestion.contentImages) if (path != null && !path.isEmpty()) addImage(reviewImageLayout, path, idx++, contentCount, false);
        }

        answerImageLayout.removeAllViews();
        int answerCount = countImages(currentQuestion.answerImages);
        if (currentQuestion.answerImages != null) {
            for (String path : currentQuestion.answerImages) if (path != null && !path.isEmpty()) addImage(answerImageLayout, path, idx++, answerCount, true);
        }
    }

    private int countImages(java.util.List<String> paths) {
        if (paths == null) return 0;
        int n = 0;
        for (String p : paths) if (p != null && !p.isEmpty()) n++;
        return n;
    }

    /**
     * 题干为空（纯图片题）时收起文字行、把图片上外边距从 16dp 压到 8dp：
     * 空 TextView 默认仍按一行字高占位，会让图片上方多出一整行无意义空白。
     * 有文字时保持原样，图片上下间距与答案块基本对称。
     */
    private void applyQuestionText(String text) {
        boolean blank = text == null || text.trim().isEmpty();
        tvQuestion.setText(blank ? "" : text);
        tvQuestion.setVisibility(blank ? View.GONE : View.VISIBLE);
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) detailImageScroll.getLayoutParams();
        int top = dp(blank ? 8 : 16);
        if (lp.topMargin != top) {
            lp.topMargin = top;
            detailImageScroll.setLayoutParams(lp);
        }
    }

    /**
     * 答案区与题干同口径：无答案文字时整行收起，答案图上外边距 16dp 压到 0，
     * 标题到图片之间只剩图容器自身 8dp 内边距。有文字时保持原样。
     */
    private void applyAnswerText(String answer) {
        boolean hasText = AnswerSpacing.hasAnswerText(answer);
        tvAnswer.setText(hasText ? answer : "");
        tvAnswer.setVisibility(hasText ? View.VISIBLE : View.GONE);
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) answerImageScroll.getLayoutParams();
        int top = dp(AnswerSpacing.imageTopMarginDp(hasText));
        if (lp.topMargin != top) {
            lp.topMargin = top;
            answerImageScroll.setLayoutParams(lp);
        }
    }

    /** 药丸点击：切换信息行展开 / 收起 */
    private void onLevelBadgeClick() {
        if (currentQuestion == null) return;
        encounterExpanded = !encounterExpanded;
        applyEncounterVisibility(currentQuestion, currentQuestion.status);
    }

    /** 信息行里的「作答历史 N 条」：就地展开 / 收起流水 */
    private void onAttemptHistoryClick() {
        attemptExpanded = !attemptExpanded;
        if (currentQuestion != null) applyEncounterVisibility(currentQuestion, currentQuestion.status);
    }

    /** 进页面读一次流水，折叠态只用来算条数，展开再渲染 */
    private void loadAttempts() {
        attemptCache.clear();
        // 标红口径跟复习记录一致：设置页「超时」总闸 + 同一个阈值
        longTimeMarkEnabled = SettingsActivity.isLongTimeMarkEnabled(this);
        longTimeThresholdMs = SettingsActivity.getLongTimeThresholdMs(this);
        if (currentQuestion == null || currentQuestion.id == null) return;
        try {
            attemptCache.addAll(AttemptStore.listFor(
                    this, QuestionStorage.getCurrentBankId(this), currentQuestion.id));
        } catch (Exception ignored) {
        }
    }

    /** 作答历史逐行渲染：同一题最近的在前，最多 MAX_ATTEMPT_ROWS 行 */
    private void renderAttempts() {
        attemptBlock.removeAllViews();
        if (attemptCache.isEmpty()) {
            attemptBlock.setVisibility(View.GONE);
            return;
        }
        attemptBlock.setVisibility(View.VISIBLE);
        int show = Math.min(attemptCache.size(), MAX_ATTEMPT_ROWS);
        for (int i = 0; i < show; i++) {
            attemptBlock.addView(attemptRow(attemptCache.get(i)));
        }
        if (attemptCache.size() > show) {
            attemptBlock.addView(attemptHintRow("仅显示最近 " + show + " 条，共 " + attemptCache.size() + " 条"));
        }
    }

    /** 一条作答流水：时间 · 结果胶囊 · 用时 · 重做，单行不折 */
    private LinearLayout attemptRow(AttemptStore.Attempt a) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        int pad = dp(2);
        row.setPadding(0, pad, 0, pad);

        row.addView(attemptText(AttemptStore.formatTime(a.t)));
        row.addView(attemptDot());
        row.addView(attemptPill(AttemptStore.label(a.r), a.r));

        // 重学这类事件没有用时，别拼出一个假的「—」
        if (AttemptStore.isAnswer(a.r)) {
            row.addView(attemptDot());
            TextView tvMs = attemptText(AttemptStore.formatMs(a.ms));
            // 单题用时超阈值标红；总闸关闭时保持灰色
            if (LongTimeMark.isOver(a.ms, longTimeMarkEnabled, longTimeThresholdMs)) {
                tvMs.setTextColor(getColor(R.color.state_danger_text));
            }
            row.addView(tvMs);
        }
        if (a.redo) {
            row.addView(attemptDot());
            row.addView(attemptText("重做"));
        }
        return row;
    }

    /** 结果小胶囊：样式与复习记录那行的小标一致（同尺寸、同圆角、同语义色） */
    private TextView attemptPill(String label, String result) {
        TextView tv = attemptText(label);
        tv.setIncludeFontPadding(false);
        int h = dp(6);
        int v = dp(1);
        tv.setPadding(h, v, h, v);
        int bg;
        int fg;
        if (ReviewSession.RESULT_KNOW.equals(result)) {
            bg = R.color.state_success_bg;
            fg = R.color.state_success_text;
        } else if (ReviewSession.RESULT_VAGUE.equals(result)) {
            bg = R.color.state_warn_bg;
            fg = R.color.state_warn_text;
        } else if (ReviewSession.RESULT_FORGET.equals(result)) {
            bg = R.color.state_danger_bg;
            fg = R.color.state_danger_text;
        } else if (ReviewSession.RESULT_SKIP.equals(result)
                || ReviewSession.RESULT_EXCLUDED.equals(result)) {
            bg = R.color.pill_neutral_bg;
            fg = R.color.text_secondary;
        } else {
            bg = R.color.pill_neutral_bg;
            fg = R.color.text_hint;
        }
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(getColor(bg));
        shape.setCornerRadius(dp(4));
        tv.setBackground(shape);
        tv.setTextColor(getColor(fg));
        return tv;
    }

    /** 行内各段共用的灰字 */
    private TextView attemptText(CharSequence text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                getResources().getDimension(R.dimen.text_size_caption));
        tv.setTextColor(getColor(R.color.text_secondary));
        tv.setSingleLine(true);
        return tv;
    }

    /** 段分隔点，比原来「 · 」两侧的排版更紧一点 */
    private TextView attemptDot() {
        TextView tv = attemptText(" · ");
        tv.setTextColor(getColor(R.color.text_hint));
        return tv;
    }

    /** 行尾的略去提示：整行一句话，不再分段 */
    private TextView attemptHintRow(CharSequence text) {
        TextView tv = attemptText(text);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        int pad = dp(3);
        tv.setPadding(0, pad, 0, pad);
        return tv;
    }

    /** 按展开态刷新折叠信息行：展开时可见，分三行展示 ID / 累计次数 / 更新时间 */
    private void applyEncounterVisibility(Question q, String level) {
        boolean show = encounterExpanded;
        encounterBlock.setVisibility(show ? View.VISIBLE : View.GONE);
        if (!show) {
            attemptBlock.setVisibility(View.GONE);
            return;
        }
        tvEncId.setText(q.id == null ? "" : q.id);
        if ("S".equals(level)) {
            tvEncCount.setText("抽查 " + q.encounterCount + " 次");
        } else {
            tvEncCount.setText("复习 " + q.encounterCount + " 次");
        }
        long days = QuestionStorage.daysSince(this, q);
        tvEncTime.setText(days <= 0 ? "今天更新" : days + " 天前更新");
        tvEncHistory.setVisibility(attemptCache.isEmpty() ? View.GONE : View.VISIBLE);
        if (!attemptCache.isEmpty()) {
            tvEncHistory.setText((attemptExpanded ? "收起作答历史（" : "查看作答历史（")
                    + attemptCache.size() + " 条）");
        }
        if (attemptExpanded) {
            renderAttempts();
        } else {
            attemptBlock.setVisibility(View.GONE);
        }
    }

    /** 复制本题 ID 到剪贴板并提示 */
    private void copyCurrentQuestionId() {
        if (currentQuestion == null || currentQuestion.id == null) return;
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("题目ID", currentQuestion.id));
        Toast.makeText(this, "本题 ID：" + currentQuestion.id, Toast.LENGTH_LONG).show();
    }

    /** 打开图片编辑页：旋转与裁剪都在编辑页里完成，回来再统一落库 */
    private void openEditor(String path) {
        if (path == null || path.isEmpty() || currentQuestion == null) return;
        try {
            editLauncher.launch(ImageEditActivity.newIntent(this, path));
        } catch (Exception ignored) {
            Toast.makeText(this, "无法打开编辑页", Toast.LENGTH_SHORT).show();
        }
    }

    /**
     * 编辑页返回：替换旧路径并立即落库。详情页没有草稿态，改完即生效。
     * 旧文件不在这里删——写盘在后台线程，交给孤儿图清扫按真实文件内容回收更安全。
     */
    private void onEditFinished(int resultCode, Intent data) {
        if (resultCode != RESULT_OK || data == null) return;
        if (!ImageEditActivity.resultChanged(data)) return;
        if (isFinishing() || currentQuestion == null) return;
        String oldPath = data.getStringExtra(ImageEditActivity.EXTRA_RESULT_SOURCE);
        String newPath = ImageEditActivity.resultPath(data);
        if (oldPath == null || newPath == null) return;
        boolean replaced = replacePath(currentQuestion.contentImages, oldPath, newPath)
                || replacePath(currentQuestion.answerImages, oldPath, newPath);
        if (!replaced) return;
        QuestionStorage.update(this);
        loadQuestionData();
        if (inlineMenuPath != null && inlineMenuPath.equals(oldPath)) inlineMenuPath = newPath;
        // 若大图正开着，让看图里那一页也跟着换成新图
        ImageLoader.replaceViewerPath(oldPath, newPath);
        Toast.makeText(this, "已编辑", Toast.LENGTH_SHORT).show();
    }

    /** 把列表里的旧路径换成新路径；没找到返回 false */
    private static boolean replacePath(List<String> paths, String oldPath, String newPath) {
        if (paths == null) return false;
        int idx = paths.indexOf(oldPath);
        if (idx < 0) return false;
        paths.set(idx, newPath);
        return true;
    }

    private void addImage(LinearLayout parent, String path, int index, int total, boolean answerBlock) {
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setTag(path);
        int targetWidth = dp(280);
        int[] fit = null;
        if (total == 1 && SettingsActivity.isImageFitInDetail(this)) {
            int[] raw = ImageLoader.readImageSize(path);
            fit = ImageFitRule.fitSingle(availImageWidth(answerBlock), availImageHeight(),
                    raw == null ? 0 : raw[0], raw == null ? 0 : raw[1]);
        }
        if (fit != null) {
            iv.setAdjustViewBounds(false);
            iv.setLayoutParams(new LinearLayout.LayoutParams(fit[0], fit[1]));
            targetWidth = fit[0];
        } else {
            iv.setAdjustViewBounds(true);
            iv.setLayoutParams(new LinearLayout.LayoutParams(targetWidth, LinearLayout.LayoutParams.WRAP_CONTENT));
        }
        ImageLoader.bindThumb(this, iv, path, targetWidth);
        iv.setOnClickListener(v -> openFullscreenFromDetail(index));
        iv.setOnLongClickListener(v -> {
            inlineMenuPath = path;
            ImageLoader.showImageMenu(this, path, null, this::openEditor);
            return true;
        });
        parent.addView(iv);
    }

    /** 详情页图片可用宽（px）：屏宽扣掉页面 16dp×2、卡片 20dp×2、图片容器 8dp×2；答案区无左右内边距，同宽 */
    private int availImageWidth(boolean answerBlock) {
        return getResources().getDisplayMetrics().widthPixels - dp(88);
    }

    /** 详情页图片可视高（px）：屏高扣掉 56dp 顶栏、页边距与底部操作区，约 168dp */
    private int availImageHeight() {
        return getResources().getDisplayMetrics().heightPixels - dp(168);
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density);
    }

    /** 打开全屏看图并记录留存状态；弹窗关闭时清掉打开标记 */
    private void openFullscreenFromDetail(int index) {
        openFullscreenFromDetail(index, null, false);
    }

    private void openFullscreenFromDetail(int index, float[] supp) {
        openFullscreenFromDetail(index, supp, false);
    }

    private void openFullscreenFromDetail(int index, float[] supp, boolean menuOpen) {
        fullscreenOpen = true;
        fullscreenIndex = index;
        // 进了大图就不再记缩略图长按：留着这条陈旧标记，旋转时会在看图菜单之外再补一个缩略图菜单
        inlineMenuPath = null;
        ImageLoader.openFullscreen(this, fullscreenPaths, index, () -> fullscreenOpen = false,
                supp, menuOpen, null, this::openEditor);
    }

    /** 旋转重建后重弹之前打开的全屏看图；仅系统重建（savedInstanceState 非空）时执行 */
    private void restoreFullscreen(Bundle savedInstanceState) {
        if (savedInstanceState == null) return;
        ArrayList<String> paths = savedInstanceState.getStringArrayList(KEY_FS_PATHS);
        if (paths == null || paths.isEmpty()) return;
        fullscreenPaths.clear();
        fullscreenPaths.addAll(paths);
        fullscreenIndex = savedInstanceState.getInt(KEY_FS_INDEX, 0);
        boolean menuOpen = savedInstanceState.getBoolean(KEY_FS_MENU, false);
        openFullscreenFromDetail(fullscreenIndex, savedInstanceState.getFloatArray(KEY_FS_SUPP), menuOpen);
    }

    /** 旋转重建后重显内联缩略图长按菜单；仅系统重建（savedInstanceState 非空）时执行，避免同一次 onCreate 叠弹 */
    private void restoreInlineMenu(Bundle savedInstanceState) {
        if (savedInstanceState == null) return;
        String p = savedInstanceState.getString(KEY_INLINE_MENU_PATH);
        if (p == null) return;
        // 看图恢复时菜单由看图自己按留存标识重显，这里再补一个就会两层叠在一起
        if (fullscreenOpen) return;
        inlineMenuPath = p;
        findViewById(android.R.id.content).post(() -> {
            if (!isFinishing()) ImageLoader.showImageMenu(this, p, null, this::openEditor);
        });
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(KEY_DIALOG, pendingDialog);
        outState.putBoolean(KEY_ENCOUNTER_EXPANDED, encounterExpanded);
        outState.putBoolean(KEY_ATTEMPT_EXPANDED, attemptExpanded);
        ScrollMemory.save(outState, KEY_SCROLL_Y, detailScroll);
        if (fullscreenOpen) {
            // 用户可能翻过页：以看图当前页为准，打开的入参只代表刚进来时停在哪张
            int liveIndex = ImageLoader.capturePagerIndex();
            if (liveIndex >= 0) fullscreenIndex = liveIndex;
            outState.putStringArrayList(KEY_FS_PATHS, new ArrayList<>(fullscreenPaths));
            outState.putInt(KEY_FS_INDEX, fullscreenIndex);
            outState.putFloatArray(KEY_FS_SUPP, ImageLoader.captureSuppMatrix());
            outState.putBoolean(KEY_FS_MENU, ImageLoader.captureSaveMenuOpen());
        }
        if (!fullscreenOpen && inlineMenuPath != null && ImageLoader.captureSaveMenuOpen()) {
            outState.putString(KEY_INLINE_MENU_PATH, inlineMenuPath);
        }
    }
}
