package com.example.demo;

import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.CountDownTimer;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.graphics.Rect;
import android.view.TouchDelegate;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 复习页：一次复习 = 一个 ReviewSession。
 * 题目顺序在创建时固定；作答先入延迟提交缓冲，下一道作答 / 收尾 / 退出 / 切后台时落盘，
 * 未提交前可经菜单「上一题」退回重答（最多一步）；退出后可原位置续做，完成或放弃后归档。
 */
public class ReviewActivity extends AppCompatActivity {

    private TextView tvQuestion, tvAnswer, tvBanner, btnBannerNew, btnAnswerText;
    private TextView tvLevelBadge, tvProgress;
    private LinearLayout encounterBlock;
    private TextView tvEncId, tvEncCount, tvEncResult, tvEncTime;
    private ImageView btnFavorite;
    private LinearLayout metaRow;
    private LinearLayout reviewImageLayout, answerImageLayout, answerLayout;
    private View reviewImageScroll, answerImageScroll;
    /** 题面/答案滚动区；旋转重建后把滚动位置回到原位 */
    private View questionArea;
    private com.google.android.material.card.MaterialCardView btnAnswer;
    private LinearLayout bannerContainer;

    private ReviewSession session;
    private Question currentQ;
    /** 待恢复的滚动位置与对应题目 id：只有还停在原题时才回滚，换题即作废 */
    private float pendingScrollRatio;
    private String pendingScrollQid;
    private final List<String> fullscreenPaths = new ArrayList<>();
    /** 全屏看图是否打开中；旋转重建后据此重弹 */
    private boolean fullscreenOpen;
    private int fullscreenIndex = -1;
    /** 内联缩略图长按菜单当前作用的图片路径；旋转重建后据此重弹，null 表示无 */
    private String inlineMenuPath;
    private String bankId;
    private String bankName;
    /** 作答流水索引：题号 → 最近一条；懒加载，仅供「上次用时」跨会话取值 */
    private java.util.Map<String, AttemptStore.Attempt> attemptIndex;
    private boolean attemptIndexLoading;
    private boolean finished;
    /** S 药丸点击后是否展开抽查次数行；旋转重建后据此恢复 */
    private boolean encounterExpanded;
    /** 当前题是否已点开揭示等级；换题即回到「?」，旋转重建后按 qid 恢复 */
    private boolean levelRevealed;
    private String levelRevealedQid;

    /** 顶部提示条自动消失的秒数（文案里不写这个数字，到点自己淡出） */
    private static final int BANNER_SECONDS = 5;
    private CountDownTimer bannerTimer;
    private String bannerBaseText = "";
    private boolean bannerShowRestart;
    private long bannerRemainingMs;
    private boolean menuOpen;
    /** 系统重建（旋转等）时由 onStop 主动收弹窗，这次的 dismiss 不代表用户关闭，不能抹掉展开态 */
    private boolean menuDismissForConfig;
    /** 当前展开的右上角菜单；null 表示未展开 */
    private PopupWindow reviewMenu;
    /** 右上角 ⋮；空态时隐藏，换成 btnEmptyBack */
    private TextView btnMenu;
    /** 空态专用的 ← ：没有题目可操作时唯一的退出入口 */
    private TextView btnEmptyBack;
    /** 右上角菜单的选项，顺序与 onReviewMenuPick 的下标一致；末项为危险动作 */
    private static final String[] REVIEW_MENU_LABELS = {"上一题", "跳过", "斩题", "管理本题", "退出复习"};
    /** 复习页菜单标签最多四字，卡片比列表页排序菜单窄一些 */
    private static final int REVIEW_MENU_WIDTH_DP = 150;

    // ==================== 计时 ====================

    /** 离开超过该时长（含隔夜续做）的空档不计入总时长 */
    private static final long IDLE_GAP_LIMIT_MS = 30L * 60 * 1000;
    private boolean timerOn;
    private long totalBaseMs;       // 总时长已累计部分（毫秒）
    private long totalStampMs = -1;  // 当前总时长段起始戳（elapsedRealtime），-1=冻结
    private long leaveWallAt;        // 离开时墙钟戳，0=在页面上
    private final Handler timerHandler = new Handler(Looper.getMainLooper());
    private Runnable timerRefresh;
    private TextView tvTimer;
    private ImageView ivTimerState;
    private LinearLayout timerRow;
    /** 超长用时标红：与复习记录共用设置（开关 + 阈值），只作用于「本题」这一段 */
    private boolean longTimeMarkEnabled;
    private long longTimeThresholdMs;
    /** 超时提醒：震动（默认开）/ 铃声（默认关），阈值同上；只在由未超跨到超的那一帧响一次 */
    private boolean overtimeVibrate;
    private boolean overtimeSound;
    private final OvertimeAlert overtimeAlert = new OvertimeAlert();
    private Ringtone overtimeRingtone;
    /**
     * 本题停留计时：按题目 id 归属，同一道题反复进入（上一题退回、旋转重建、从题目管理页返回）累计保留，
     * 只有会话整体切换才清空。总时长仍按会话单独累计，两者互不影响。
     */
    private final ReviewDwellTracker dwell = new ReviewDwellTracker();
    /** 当前各题累计绑定的会话 id；换成另一个会话才清空，重建、重做跳过都沿用 */
    private String timerSessionId;

    /**
     * 待提交的上一道作答（延迟提交缓冲）：作答先只入内存，
     * 在下一道作答 / 收尾 / 退出 / 切后台时才真正落盘；
     * 未提交前可经菜单「上一题」丢弃缓冲退回重答，最多退一步。
     */
    private PendingAnswer pending;

    /** 旋转重建后需要重显的弹窗：exit=退出确认，exclude=斩题确认，crossday=跨日提示；null=无 */
    private static final String DIALOG_EXIT = "exit";
    private static final String DIALOG_EXCLUDE = "exclude";
    private static final String DIALOG_CROSSDAY = "crossday";
    private static final String DIALOG_RESTART = "restart";
    private static final String KEY_RESTORE_DIALOG = "restore_dialog";
    private static final String KEY_CROSSDAY_RESUMED = "crossday_resumed";
    private static final String KEY_BANNER_TEXT = "banner_text";
    private static final String KEY_BANNER_RESTART = "banner_restart";
    private static final String KEY_BANNER_REMAINING = "banner_remaining_ms";
    private static final String KEY_MENU_OPEN = "menu_open";
    private static final String KEY_DWELL_MAP = "dwell_map";
    private static final String KEY_DWELL_SESSION = "dwell_session_id";
    private static final String KEY_SCROLL_Y = "question_scroll_y";
    private static final String KEY_SCROLL_QID = "question_scroll_qid";
    private static final String KEY_FS_PATHS = "fullscreen_paths";
    private static final String KEY_FS_INDEX = "fullscreen_index";
    private static final String KEY_FS_SUPP = "fullscreen_supp";
    private static final String KEY_FS_MENU = "fullscreen_menu";
    private static final String KEY_INLINE_MENU_PATH = "inline_menu_path";
    private static final String KEY_ENCOUNTER_EXPANDED = "encounter_expanded";
    private static final String KEY_LEVEL_REVEALED = "level_revealed";
    private static final String KEY_LEVEL_REVEALED_QID = "level_revealed_qid";
    private static final String KEY_FINISHED = "round_finished";
    private static final String KEY_FINISHED_SESSION_ID = "round_finished_session_id";
    private static final String KEY_FINISHED_TEXT = "round_finished_text";
    private static final String KEY_FINISH_PROMPT = "round_finish_prompt_open";
    private String restoreDialog;
    /** 跨日弹窗已选择「继续上次」；重建后静默恢复，不再重复询问 */
    private boolean crossdayResumed;
    /** 本轮已完成后的汇总文案；旋转重建后原样重绘，不从会话重算，避免文案口径漂移 */
    private String finishStatsText;
    /** 「复习完成」弹窗当前是否开着；任一按钮或点外部关掉时清空 */
    private boolean finishPromptOpen;

    private static class PendingAnswer {
        int index;                  // 对应 items 下标
        String result;             // KNOW / VAGUE / FORGET / SKIP / EXCLUDED
        String afterStatus;         // 提交时写入的等级；null 表示不动等级
        int afterStreak;            // 提交时写入的连续成功次数
        long afterUpdateTime;       // 提交时写入的更新时间
        int afterShift;             // 提交时写入的到期偏移（天），0 表示正常排
        boolean excludeApplied;      // 提交时置为已斩
        boolean redoCopy;           // 不会题：提交时追加队尾重做副本
        boolean counted;            // 提交时是否计入今日完成
        long dwellMs;               // 提交时写入本题的停留时长
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_review);
        // 复习页顶部直接是题目卡片，原本 16dp 的内边距叠在状态栏下面，手机和平板上都显得空。
        // 手机贴到 0（卡片紧接状态栏下沿），平板收到 8dp。
        // 必须在 UiInsets.apply 之前改：apply 以当时的 padding 作为基准，之后 insets 回调不会覆盖回去。
        {
            android.view.ViewGroup content = findViewById(android.R.id.content);
            View reviewRoot = content.getChildAt(0);
            int topPad = getResources().getConfiguration().screenWidthDp < 600
                    ? 0
                    : Math.round(8 * getResources().getDisplayMetrics().density);
            reviewRoot.setPadding(reviewRoot.getPaddingLeft(), topPad,
                    reviewRoot.getPaddingRight(), reviewRoot.getPaddingBottom());
        }
        UiInsets.apply(this);

        bankId = QuestionStorage.getCurrentBankId(this);
        bankName = QuestionStorage.getCurrentBankName(this);
        loadLongTimeSettings();

        bindViews();
        bindActions();
        bindBackPressed();

        ReviewSession active = SessionStorage.getActive(this, bankId);
        restoreDialog = savedInstanceState != null ? savedInstanceState.getString(KEY_RESTORE_DIALOG) : null;
        // 重建前各题的累计停留与所属会话：同会话重建原样接回，换了会话则不接
        if (savedInstanceState != null) {
            timerSessionId = savedInstanceState.getString(KEY_DWELL_SESSION);
            dwell.restore(savedInstanceState.getString(KEY_DWELL_MAP));
        }        crossdayResumed = savedInstanceState != null
                && savedInstanceState.getBoolean(KEY_CROSSDAY_RESUMED, false);
        encounterExpanded = savedInstanceState != null
                && savedInstanceState.getBoolean(KEY_ENCOUNTER_EXPANDED, false);
        levelRevealed = savedInstanceState != null
                && savedInstanceState.getBoolean(KEY_LEVEL_REVEALED, false);
        levelRevealedQid = savedInstanceState != null
                ? savedInstanceState.getString(KEY_LEVEL_REVEALED_QID) : null;
        pendingScrollRatio = ScrollMemory.read(savedInstanceState, KEY_SCROLL_Y);
        pendingScrollQid = savedInstanceState != null
                ? savedInstanceState.getString(KEY_SCROLL_QID) : null;
        // 重新进入复习时自动恢复计时：暂停态只在本次停留（含旋转重建）内保留，退出后重进不再保持暂停
        if (savedInstanceState == null && active != null) {
            active.timerPaused = false;
            // 答案展开态同样只在本次停留内保留：退出后重进一律收起，不把「已看答案」带到下一题和下一次
            active.answerShown = false;
        }
        // 完成态优先：finished 会话在磁盘上是 FINISHED，getActive 看不到它，
        // 必须先按 id 接回来，否则重建会被当成「没有会话」而重新开一轮
        boolean restoredFinished = false;
        if (savedInstanceState != null && savedInstanceState.getBoolean(KEY_FINISHED, false)) {
            String finishId = savedInstanceState.getString(KEY_FINISHED_SESSION_ID);
            if (finishId != null) {
                session = SessionStorage.getById(this, finishId);
                if (session != null) {
                    finished = true;
                    finishStatsText = savedInstanceState.getString(KEY_FINISHED_TEXT);
                    renderFinishedScreen();
                    restoredFinished = true;
                    if (savedInstanceState.getBoolean(KEY_FINISH_PROMPT, false)) promptFinish();
                }
            }
        }
        if (!restoredFinished) {
            if (active == null) {
                startNewSession(false);
            } else if (!SessionStorage.isSameDay(active.startTime, System.currentTimeMillis())) {
                // 跨自然日：交给用户决定继续还是重新开始；重建后弹窗仍打开则由 restoreSavedDialog 重显，
                // 已选「继续上次」则静默恢复，都不重复弹
                if (!DIALOG_CROSSDAY.equals(restoreDialog) && !crossdayResumed) {
                    showCrossDayPrompt(active);
                } else if (crossdayResumed) {
                    resumeSession(active, false);
                }
            } else {
                // savedInstanceState 不为空 = 这次 onCreate 是系统重建（横竖屏切换、分屏切换等），
                // 用户并没有"重新进来"，不该再弹一次「已恢复上次进度」的提示条
                resumeSession(active, savedInstanceState == null);
            }
        }
        restoreSavedDialog(savedInstanceState);
        restoreBannerAndMenu(savedInstanceState);
        restoreFullscreen(savedInstanceState);
        restoreInlineMenu(savedInstanceState);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(KEY_RESTORE_DIALOG, restoreDialog);
        if (bannerTimer != null) {
            outState.putString(KEY_BANNER_TEXT, bannerBaseText);
            outState.putBoolean(KEY_BANNER_RESTART, bannerShowRestart);
            outState.putLong(KEY_BANNER_REMAINING, bannerRemainingMs);
        }
        outState.putBoolean(KEY_MENU_OPEN, menuOpen);
        outState.putString(KEY_DWELL_MAP, dwell.serialize());
        outState.putString(KEY_DWELL_SESSION, timerSessionId);
        outState.putBoolean(KEY_CROSSDAY_RESUMED, crossdayResumed);
        outState.putBoolean(KEY_ENCOUNTER_EXPANDED, encounterExpanded);
        outState.putBoolean(KEY_LEVEL_REVEALED, levelRevealed);
        outState.putString(KEY_LEVEL_REVEALED_QID, levelRevealedQid);
        // 完成态单独记一份：磁盘上这条会话已是 FINISHED，光靠 getActive 恢复不回来
        if (finished) {
            outState.putBoolean(KEY_FINISHED, true);
            outState.putString(KEY_FINISHED_SESSION_ID, session == null ? null : session.id);
            outState.putString(KEY_FINISHED_TEXT, finishStatsText);
            outState.putBoolean(KEY_FINISH_PROMPT, finishPromptOpen);
        }
        ScrollMemory.save(outState, KEY_SCROLL_Y, questionArea);
        outState.putString(KEY_SCROLL_QID, currentQ == null ? null : currentQ.id);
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

    /** 打开全屏看图并记录留存状态；弹窗关闭时清掉打开标记 */
    private void openFullscreenFromReview(int index) {
        openFullscreenFromReview(index, null, false);
    }

    private void openFullscreenFromReview(int index, float[] supp) {
        openFullscreenFromReview(index, supp, false);
    }

    private void openFullscreenFromReview(int index, float[] supp, boolean menuOpen) {
        fullscreenOpen = true;
        fullscreenIndex = index;
        // 进了大图就不再记缩略图长按：留着这条陈旧标记，旋转时会在看图菜单之外再补一个缩略图菜单
        inlineMenuPath = null;
        ImageLoader.openFullscreen(this, fullscreenPaths, index, () -> fullscreenOpen = false, supp, menuOpen);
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
        openFullscreenFromReview(fullscreenIndex, savedInstanceState.getFloatArray(KEY_FS_SUPP), menuOpen);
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
            if (!isFinishing()) ImageLoader.showImageMenu(this, p, null);
        });
    }

    /** 重建后恢复顶部提示条（文案/重启按钮/剩余秒数）与右上角菜单展开态 */
    private void restoreBannerAndMenu(Bundle savedInstanceState) {
        if (savedInstanceState == null) return;
        String bannerText = savedInstanceState.getString(KEY_BANNER_TEXT);
        if (bannerText != null) {
            showBanner(bannerText,
                    savedInstanceState.getBoolean(KEY_BANNER_RESTART, false),
                    savedInstanceState.getLong(KEY_BANNER_REMAINING, BANNER_SECONDS * 1000L));
        }
        if (savedInstanceState.getBoolean(KEY_MENU_OPEN, false)) {
            View menuAnchor = findViewById(R.id.btn_menu);
            if (menuAnchor != null) menuAnchor.post(() -> openReviewMenu(menuAnchor));
        }
    }

    /** 重建后按留存标识重显之前打开的确认弹窗；仅系统重建（savedInstanceState 非空）时执行，避免同一次 onCreate 重复弹 */
    private void restoreSavedDialog(Bundle savedInstanceState) {
        if (savedInstanceState == null || restoreDialog == null) return;
        if (DIALOG_EXIT.equals(restoreDialog)) {
            confirmExit();
        } else if (DIALOG_EXCLUDE.equals(restoreDialog)) {
            onExclude();
        } else if (DIALOG_CROSSDAY.equals(restoreDialog)) {
            ReviewSession active = SessionStorage.getActive(this, bankId);
            if (active != null) {
                showCrossDayPrompt(active);
            } else {
                restoreDialog = null;
            }
        } else if (DIALOG_RESTART.equals(restoreDialog)) {
            confirmRestart();
        }
    }

    private void bindViews() {
        tvQuestion = findViewById(R.id.tv_question);
        tvAnswer = findViewById(R.id.tv_answer);
        reviewImageLayout = findViewById(R.id.review_image_layout);
        answerImageLayout = findViewById(R.id.answer_image_layout);
        reviewImageScroll = findViewById(R.id.review_image_scroll);
        answerImageScroll = findViewById(R.id.answer_image_scroll);
        answerLayout = findViewById(R.id.answer_layout);
        btnAnswer = findViewById(R.id.btn_answer);
        bannerContainer = findViewById(R.id.session_banner);
        tvBanner = findViewById(R.id.tv_banner);
        btnBannerNew = findViewById(R.id.btn_banner_new);
        btnAnswerText = findViewById(R.id.btn_answer_text);
        timerRow = findViewById(R.id.timer_row);
        questionArea = findViewById(R.id.question_area);
        tvTimer = findViewById(R.id.tv_timer);
        ivTimerState = findViewById(R.id.iv_timer_state);
        tvLevelBadge = findViewById(R.id.tv_level_badge);
        tvProgress = findViewById(R.id.tv_progress);
        btnFavorite = findViewById(R.id.btn_favorite);
        metaRow = findViewById(R.id.meta_row);
        encounterBlock = findViewById(R.id.encounter_block);
        tvEncId = findViewById(R.id.tv_enc_id);
        tvEncCount = findViewById(R.id.tv_enc_count);
        tvEncResult = findViewById(R.id.tv_enc_result);
        tvEncTime = findViewById(R.id.tv_enc_time);
    }

    private void bindActions() {
        findViewById(R.id.btn_know).setOnClickListener(v -> onKnow());
        findViewById(R.id.btn_unknown).setOnClickListener(v -> onUnknown());
        findViewById(R.id.btn_forget).setOnClickListener(v -> onForget());
        View menuBtn = btnMenu = findViewById(R.id.btn_menu);
        btnMenu.setOnClickListener(v -> openReviewMenu(v));
        btnMenu.post(() -> {
            Rect hit = new Rect();
            menuBtn.getHitRect(hit);
            int pad = (int) (12 * getResources().getDisplayMetrics().density);
            hit.top -= pad;
            hit.bottom += pad;
            hit.left -= pad;
            hit.right += pad;
            ((View) menuBtn.getParent()).setTouchDelegate(new TouchDelegate(hit, menuBtn));
        });
        btnEmptyBack = findViewById(R.id.btn_empty_back);
        btnEmptyBack.setOnClickListener(v -> finish());
        findViewById(R.id.btn_answer).setOnClickListener(v -> toggleAnswer());
        findViewById(R.id.btn_banner_close).setOnClickListener(v -> hideBanner());
        findViewById(R.id.btn_banner_new).setOnClickListener(v -> confirmRestart());
        timerRow.setOnClickListener(v -> onTimerRowClick());
        // 长按时间行：只把当前这道题的累计清零，总时长与已提交的作答用时都不动
        timerRow.setOnLongClickListener(v -> {
            resetCurrentDwell();
            return true;
        });
        tvLevelBadge.setOnClickListener(v -> onLevelBadgeClick());
        tvEncId.setOnClickListener(v -> copyCurrentQuestionId());
        encounterBlock.setOnClickListener(v -> collapseEncounterBlock());
        btnFavorite.setOnClickListener(v -> {
            if (currentQ == null || finished) return;
            QuestionStorage.toggleFavorite(this, currentQ);
            Toast.makeText(this, currentQ.favorite ? "已收藏" : "已取消收藏", Toast.LENGTH_SHORT).show();
            refreshFavoriteIcon();
        });
    }

    private void bindBackPressed() {
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                confirmExit();
            }
        });
    }

    // ==================== 会话的三种入口 ====================

    private void startNewSession(boolean archivePrevious) {
        commitPending();
        if (archivePrevious) {
            ReviewSession old = SessionStorage.getActive(this, bankId);
            if (old != null) SessionStorage.archive(this, old, ReviewSession.STATUS_ABANDONED);
        }
        List<Question> today = QuestionStorage.buildTodayQueue(this);
        int budget = QuestionStorage.getDailyBudget(this);
        int dueAll = QuestionStorage.getTodayReview(this).size();
        if (today == null || today.isEmpty()) {
            // 队列空：可能是真没题到期，也可能是今日目标已完成（还有题但预算额度没了）
            if (budget > 0 && dueAll > 0) {
                // 一天只问一次：今天已经问过（不管当时选继续做还是回首页），再来就直接开一轮，不再打断
                if (SettingsActivity.isGoalAskDoneToday(this)) {
                    launchExtraSession(true);
                    return;
                }
                int done = QuestionStorage.getTodayDone(this);
                String goalMsg = "今日目标 " + budget + " 道，已完成 " + done + " 道；\n还有 " + dueAll
                        + " 道待复习，要加练一轮吗？" + checkinReminderIfEligible();
                showPrompt("今日目标已完成", goalMsg,
                        "加练 " + Math.min(dueAll, budget) + " 道",
                        () -> {
                            SettingsActivity.markGoalAskDoneToday(this);
                            launchExtraSession(false);
                        },
                        "回首页", () -> {
                            SettingsActivity.markGoalAskDoneToday(this);
                            finish();
                        },
                        null, null,
                        null);
            } else {
                showEmptyState();
            }
            return;
        }
        Collections.shuffle(today);
        session = SessionStorage.create(this, bankId, bankName, today);
        finished = false;
        overtimeAlert.reset();   // 新一轮：上一轮的「已提醒」基线不带过来
        startTimerSession();
        // 提示条只说清「本轮多少道、还有多少道留到下一轮」，不重复下面进度行已有的人数
        String tip = ReviewBannerText.firstRound(session.originalTotal(),
                Math.max(0, dueAll - session.originalTotal()));
        if (tip.isEmpty()) {
            hideBanner();
        } else {
            showBanner(tip);
        }
        showCurrentQuestion();
    }

    /** 走默认口径（用户刚在弹窗里选了继续多做） */
    private void launchExtraSession() {
        launchExtraSession(false);
    }

    /**
     * 今日目标已答满后，用户选择「继续多做」：按今日目标再开一轮，剩下的题顺延到下一轮。
     * 不限量（budget<=0）时仍把到期题全给。配额规则走 buildExtraQueue，与今日队列一致。
     *
     * @param quiet 今天已经问过、这次是自动接上的：横幅里说明一句，免得用户以为程序自己加了额度
     */
    private void launchExtraSession(boolean quiet) {
        commitPending();
        int budget = QuestionStorage.getDailyBudget(this);
        int dueAll = QuestionStorage.getTodayReview(this).size();
        List<Question> picked = QuestionStorage.buildExtraQueue(this, budget);
        if (picked == null || picked.isEmpty()) {
            // 到期题都已经落在别的会话里了：不给空队列建会话，直接落到空态
            showEmptyState();
            return;
        }
        Collections.shuffle(picked);
        session = SessionStorage.create(this, bankId, bankName, picked);
        finished = false;
        startTimerSession();
        String tip = ReviewBannerText.extraRound(picked.size(),
                Math.max(0, dueAll - picked.size()), quiet);
        showBanner(tip);
        showCurrentQuestion();
    }

    private void resumeSession(ReviewSession active, boolean showHint) {
        session = active;
        finished = false;
        startTimerSession();
        if (session.currentIndex >= session.items.size()) {
            // 上次其实已经答完但没归档，直接收尾
            finishSession();
            return;
        }
        if (showHint && session.closedOriginalCount() > 0) {
            showBanner(ReviewBannerText.resume(
                    session.originalTotal() - session.closedOriginalCount()), true);
        } else {
            hideBanner();
        }
        showCurrentQuestion();
    }

    private void showCrossDayPrompt(ReviewSession active) {
        int remaining = Math.max(0, active.originalTotal() - active.closedOriginalCount());

        StringBuilder msg = new StringBuilder();
        msg.append(SessionStorage.formatDateHeader(active.startTime)).append(" ")
                .append(SessionStorage.formatTime(active.startTime))
                .append(" · 题库「").append(active.bankName).append("」\n");
        msg.append("已完成 ").append(active.closedOriginalCount()).append(" 题，还剩 ")
                .append(remaining).append(" 题\n");
        msg.append("本次会话已跨日，将按 ")
                .append(SessionStorage.formatDateHeader(active.startTime))
                .append(" 归入复习记录");

        restoreDialog = DIALOG_CROSSDAY;
        showPrompt("上次复习未完成", msg.toString(),
                "继续上次（剩 " + remaining + " 题）", () -> {
                    restoreDialog = null;
                    crossdayResumed = true;
                    resumeSession(active, false);
                },
                "开始今天的新一轮", () -> {
                    restoreDialog = null;
                    startNewSession(true);
                },
                null, null,
                this::finish);
    }

    // ==================== 显示 ====================

    private void showCurrentQuestion() {
        if (session == null) return;
        int skippedExcluded = 0;   // 连续跳过的已斩题数，跳完再提示一次，避免连弹
        boolean passedClosed = false;   // 越过已收尾条目后需要落一次断点，避免每题写一遍
        while (session.currentIndex < session.items.size()) {
            ReviewSession.Item item = session.items.get(session.currentIndex);
            // 已出结果的条目就是已收尾的：「重做跳过」会把 currentIndex 退回第一条跳过题，
            // 从那里往后扫时不能把已经做过的题再放一遍，一律越过（结果原样保留）
            if (item.result != null) {
                session.currentIndex++;
                passedClosed = true;
                continue;
            }
            Question q = QuestionStorage.findById(this, item.questionId);
            if (q != null) {
                if (!ReviewSession.skipBecauseExcluded(q.excluded, item.answeredAt > 0)) {
                    if (skippedExcluded > 0) {
                        Toast.makeText(this, skippedExcluded == 1
                                ? "本题已斩，已跳到下一题"
                                : "已跳过 " + skippedExcluded + " 道已斩的题",
                                Toast.LENGTH_SHORT).show();
                    }
                    if (passedClosed) persistSession();
                    renderQuestion(q);
                    return;
                }
                // 会话进行中被斩（多半是从「管理本题」进详情页斩的）：按斩题收尾这条，
                // 不再停留在这道已退出队列的题上；已作答过的条目只越过、不覆盖结果
                if (item.answeredAt <= 0) {
                    item.result = ReviewSession.RESULT_EXCLUDED;
                    item.answeredAt = System.currentTimeMillis();
                    item.dwellMs = dwellNow();
                }
                session.currentIndex++;
                persistSession();
                skippedExcluded++;
                continue;
            }
            // 原题已被删除：标记跳过并前进，不让复习卡住
            item.result = ReviewSession.RESULT_SKIP;
            item.answeredAt = System.currentTimeMillis();
            item.dwellMs = dwellNow();
            session.currentIndex++;
            persistSession();
        }
        if (passedClosed) persistSession();
        finishSession();
    }

    private void renderQuestion(Question q) {
        setEmptyChrome(false);
        currentQ = q;
        int done = displayClosedCount();
        int total = session.originalTotal();
        metaRow.setVisibility(View.VISIBLE);
        // 完成态会把收藏入口藏起来；从完成弹窗直接再开一轮时要恢复
        if (btnFavorite != null) btnFavorite.setVisibility(View.VISIBLE);
        String level = q.status == null ? "E" : q.status;
        // 换题即重新遮盖：揭示只在本題内保持，旋转重建时同 id 才能续上
        if (ReviewLevelMask.differsFromRendered(levelRevealedQid, q.id)) {
            levelRevealedQid = q.id;
            levelRevealed = false;
        }
        applyLevelBadge(level);
        applyEncounterVisibility(q, level);
        tvProgress.setText("已完成 " + done + " / " + total + " 题");
        refreshFavoriteIcon();
        applyQuestionText(q.content);
        applyAnswerText(q.answer);
        answerLayout.setVisibility(session.answerShown ? View.VISIBLE : View.GONE);
        syncAnswerButton();

        rebuildFullscreenPaths(q);

        int idx = 0;
        reviewImageLayout.removeAllViews();
        int contentCount = countImages(q.contentImages);
        if (q.contentImages != null) {
            for (String path : q.contentImages) if (path != null && !path.isEmpty()) addImage(reviewImageLayout, path, idx++, contentCount, false);
        }

        answerImageLayout.removeAllViews();
        int answerCount = countImages(q.answerImages);
        if (q.answerImages != null) {
            for (String path : q.answerImages) if (path != null && !path.isEmpty()) addImage(answerImageLayout, path, idx++, answerCount, true);
        }

        // 无图时整条横滚容器一起收起，避免纯文字题下方多出 16dp 外边距 + 8dp 内边距的空白
        reviewImageScroll.setVisibility(reviewImageLayout.getChildCount() > 0 ? View.VISIBLE : View.GONE);
        answerImageScroll.setVisibility(answerImageLayout.getChildCount() > 0 ? View.VISIBLE : View.GONE);

        enableButtons(true);
        beginQuestionDwell(session.currentIndex < session.items.size()
                ? session.items.get(session.currentIndex) : null);

        // 旋转重建后回滚到原来看到的位置：只有还停在同一题才恢复，换题一律从头看
        if (pendingScrollRatio > 0f && q.id != null && q.id.equals(pendingScrollQid)) {
            float ratio = pendingScrollRatio;
            pendingScrollRatio = 0f;
            pendingScrollQid = null;
            ScrollMemory.scrollTo(questionArea, ratio);
        }
    }

    /**
     * 题干为空（纯图片题）时收起文字行、把图片上外边距从 16dp 压到 8dp：
     * 空 TextView 默认仍按一行字高占位，会让图片上方多出一整行无意义空白。
     * 有文字时保持原样。
     */
    private void applyQuestionText(String text) {
        boolean blank = text == null || text.trim().isEmpty();
        tvQuestion.setText(blank ? "" : text);
        tvQuestion.setVisibility(blank ? View.GONE : View.VISIBLE);
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) reviewImageScroll.getLayoutParams();
        int top = dp(blank ? 8 : 16);
        if (lp.topMargin != top) {
            lp.topMargin = top;
            reviewImageScroll.setLayoutParams(lp);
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

    /** 药丸点击：遮着先揭示（等级 + 信息行一起出）；已揭示则收起信息行并重新遮回「?」 */
    private void onLevelBadgeClick() {
        Question q = currentQuestion();
        if (q == null) return;
        String level = q.status == null ? "E" : q.status;
        if (ReviewLevelMask.tapReveals(SettingsActivity.isLevelHiddenInReview(this), levelRevealed)) {
            levelRevealed = true;
            levelRevealedQid = q.id;
            encounterExpanded = true;
            applyLevelBadge(level);
            applyEncounterVisibility(q, level);
            return;
        }
        setEncounterExpanded(false, q, level);
    }

    /** 收起信息行时等级一并遮回「?」：遮着必然收起、揭示必然展开，不留下「收起了但等级还亮着」的中间态 */
    private void setEncounterExpanded(boolean expanded, Question q, String level) {
        encounterExpanded = expanded;
        if (!expanded) levelRevealed = false;
        applyLevelBadge(level);
        applyEncounterVisibility(q, level);
    }

    /** 点信息行正文同样能收起，收起后等级回到「?」 */
    private void collapseEncounterBlock() {
        Question q = currentQuestion();
        if (q == null || !encounterExpanded) return;
        String level = q.status == null ? "E" : q.status;
        setEncounterExpanded(false, q, level);
    }

    /** 等级是否仍被「?」遮着：设置里开了隐藏且本题还没揭示 */
    private boolean isLevelMasked() {
        return ReviewLevelMask.masked(SettingsActivity.isLevelHiddenInReview(this), levelRevealed);
    }

    /** 刷新等级胶囊：遮着时灰色「?」，揭示后回到等级本身与语义色 */
    private void applyLevelBadge(String level) {
        if (isLevelMasked()) {
            tvLevelBadge.setText("?");
            tvLevelBadge.setBackgroundTintList(
                    ColorStateList.valueOf(ContextCompat.getColor(this, R.color.text_hint)));
        } else {
            tvLevelBadge.setText(level);
            tvLevelBadge.setBackgroundTintList(ColorStateList.valueOf(levelColor(level)));
        }
    }

    /** 按展开态刷新折叠信息行：展开时可见，分四行展示 ID / 累计次数 / 上次结果 / 更新时间 */
    private void applyEncounterVisibility(Question q, String level) {
        boolean show = encounterExpanded && !isLevelMasked();
        encounterBlock.setVisibility(show ? View.VISIBLE : View.GONE);
        if (!show) return;
        tvEncId.setText(q.id == null ? "" : q.id);
        if ("S".equals(level)) {
            tvEncCount.setText("抽查 " + q.encounterCount + " 次");
        } else {
            tvEncCount.setText("复习 " + q.encounterCount + " 次");
        }
        renderLastAnswer(q);
        long days = QuestionStorage.daysSince(this, q);
        tvEncTime.setText(days <= 0 ? "今天更新" : days + " 天前更新");
    }

    /**
     * 「上次」那行：首次复习只给纯文字，有结果则把结果做成和复习记录同款的语义胶囊，
     * 用时超过设置阈值时那一段同样标红（只上色，不震动不响铃）。
     */
    private void renderLastAnswer(Question q) {
        String result = lastResultRaw(q);
        if (result == null) {
            tvEncResult.setText("上次：" + AttemptStore.label(null));
            return;
        }
        long ms = lastResultMs(q);
        SpannableStringBuilder sb = new SpannableStringBuilder("上次： ");
        int start = sb.length();
        sb.append(AttemptStore.label(result));
        int end = sb.length();
        float density = getResources().getDisplayMetrics().density;
        sb.setSpan(new PillSpan(
                        getColor(ResultPillStyle.bgRes(result)),
                        getColor(ResultPillStyle.fgRes(result)),
                        (int) (ResultPillStyle.PAD_H_DP * density),
                        (int) (ResultPillStyle.PAD_V_DP * density),
                        ResultPillStyle.RADIUS_DP * density),
                start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (ms > 0) {
            sb.append(" · 用时 ");
            int msStart = sb.length();
            sb.append(AttemptStore.formatMs(ms));
            if (LongTimeMark.isOver(ms, longTimeMarkEnabled, longTimeThresholdMs)) {
                sb.setSpan(new ForegroundColorSpan(getColor(R.color.state_danger_text)),
                        msStart, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        tvEncResult.setText(sb);
    }

    /**
     * 上次作答结果：先看本会话内同题最近一次已提交，再退到题上落盘的 lastResult；
     * 都没有则 null（渲染成「首次复习」）。
     */
    private String lastResultRaw(Question q) {
        ReviewSession.Item inSession = latestAnsweredInSession(q);
        if (inSession != null) return inSession.result;
        return q == null ? null : q.lastResult;
    }

    /**
     * 「上次」那次的用时：结果与用时必须出自同一条记录，宁可缺也不串行。
     *
     * <p>本会话内直接取那条已提交的停留时长；跨会话则查作答流水里该题最近一条，
     * 且只有当它的结果与题目上落盘的 lastResult 一致时才采用——流水是异步写的，
     * 最后一条可能还没落盘，此时宁可不显示用时，也不能把「不会」配上「上次记得」的时间。
     */
    private long lastResultMs(Question q) {
        if (q == null || q.id == null) return 0;
        ReviewSession.Item inSession = latestAnsweredInSession(q);
        if (inSession != null) return inSession.dwellMs;
        AttemptStore.Attempt last = attemptIndex().get(q.id);
        if (last == null || last.r == null) return 0;
        return last.r.equals(q.lastResult) ? last.ms : 0;
    }

    /** 本会话内该题最近一次已提交的条目；没有则 null */
    private ReviewSession.Item latestAnsweredInSession(Question q) {
        if (session == null || q == null || q.id == null) return null;
        ReviewSession.Item latest = null;
        for (ReviewSession.Item it : session.items) {
            if (q.id.equals(it.questionId) && it.result != null && it.answeredAt > 0
                    && (latest == null || it.answeredAt > latest.answeredAt)) {
                latest = it;
            }
        }
        return latest;
    }

    /**
     * 作答流水索引：题号 → 最近一条「作答」，整库读一次后常驻，切题只做内存查表。
     *
     * <p>重学这类生命周期事件也写在流水里，但不是作答，索引里跳过它们，
     * 否则「上次」的用时会被一条重学记录挡掉。
     *
     * <p>读盘放后台线程；还没读完时先返回空表（那一瞬只少了用时，结果照常显示），
     * 读完后若信息行仍展开则补刷那一行。
     */
    private java.util.Map<String, AttemptStore.Attempt> attemptIndex() {
        if (attemptIndex != null) return attemptIndex;
        if (!attemptIndexLoading) {
            attemptIndexLoading = true;
            final String bank = bankId != null ? bankId : QuestionStorage.getCurrentBankId(this);
            Thread t = new Thread(() -> {
                java.util.Map<String, AttemptStore.Attempt> map = bank != null
                        ? AttemptStore.indexAnswers(AttemptStore.listForBank(this, bank))
                        : java.util.Collections.emptyMap();
                runOnUiThread(() -> {
                    attemptIndexLoading = false;
                    attemptIndex = map;
                    Question q = currentQuestion();
                    if (q != null && tvEncResult != null && encounterExpanded && !isLevelMasked()) {
                        renderLastAnswer(q);
                    }
                });
            }, "attempt-index");
            t.setDaemon(true);
            t.start();
        }
        return Collections.emptyMap();
    }

    /** 复制本题 ID 到剪贴板并提示 */
    private void copyCurrentQuestionId() {
        Question q = currentQuestion();
        if (q == null || q.id == null) return;
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("题目ID", q.id));
        Toast.makeText(this, "本题 ID：" + q.id, Toast.LENGTH_LONG).show();
    }

    private void showEmptyState() {
        setEmptyChrome(true);
        currentQ = null;
        applyQuestionText("🎉 今天没有需要复习的题目！");
        tvAnswer.setText("");
        answerLayout.setVisibility(View.GONE);
        syncAnswerButton();
        reviewImageLayout.removeAllViews();
        answerImageLayout.removeAllViews();
        hideBanner();
        enableButtons(false);
        if (metaRow != null) metaRow.setVisibility(View.GONE);
        if (encounterBlock != null) encounterBlock.setVisibility(View.GONE);
        if (btnFavorite != null) btnFavorite.setVisibility(View.GONE);
        if (timerRow != null && tvTimer != null) {
            timerRow.setClickable(false);
            tvTimer.setVisibility(View.GONE);
            if (ivTimerState != null) ivTimerState.setVisibility(View.GONE);
        }
    }

    /** 显示顶部提示条；不写倒计时，首次作答或到点后自己淡出 */
    private void showBanner(String text) {
        showBanner(text, false);
    }

    /**
     * @param showRestart 是否在提示条里给出「重新抽题」（只在"恢复上次进度"时出现，
     *                    新开一轮的时候没必要再放这个按钮）
     */
    private void showBanner(String text, boolean showRestart) {
        showBanner(text, showRestart, BANNER_SECONDS * 1000L);
    }

    /**
     * @param remainingMs 剩余毫秒；旋转重建后按上次剩余时间续跑
     */
    private void showBanner(String text, boolean showRestart, long remainingMs) {
        if (bannerContainer == null) return;
        bannerBaseText = text;
        bannerShowRestart = showRestart;
        bannerRemainingMs = Math.max(remainingMs, 0);
        bannerContainer.animate().cancel();
        bannerContainer.setAlpha(1f);
        bannerContainer.setVisibility(View.VISIBLE);
        if (btnBannerNew != null) {
            btnBannerNew.setVisibility(showRestart ? View.VISIBLE : View.GONE);
        }
        tvBanner.setText(text);

        if (bannerTimer != null) bannerTimer.cancel();
        bannerTimer = new CountDownTimer(bannerRemainingMs, 1000L) {
            @Override
            public void onTick(long millisUntilFinished) {
                bannerRemainingMs = millisUntilFinished;
            }

            @Override
            public void onFinish() {
                hideBanner();
            }
        };
        bannerTimer.start();
    }

    private void hideBanner() {
        if (bannerTimer != null) {
            bannerTimer.cancel();
            bannerTimer = null;
        }
        bannerBaseText = "";
        bannerShowRestart = false;
        bannerRemainingMs = 0;
        if (btnBannerNew != null) btnBannerNew.setVisibility(View.GONE);
        if (bannerContainer == null) return;
        if (bannerContainer.getVisibility() != View.VISIBLE) {
            bannerContainer.setVisibility(View.GONE);
            return;
        }
        // 淡出而不是瞬间消失，避免答题时顶部"啪"地跳一下
        bannerContainer.animate().cancel();
        bannerContainer.animate().alpha(0f).setDuration(160).withEndAction(() -> {
            bannerContainer.setVisibility(View.GONE);
            bannerContainer.setAlpha(1f);
        }).start();
    }

    /** 「重新抽题」：当前这一轮先存档，再按今天到期的题重新抽一批 */
    private void confirmRestart() {
        if (session == null || finished) return;
        // 记下留存标识，旋转重建后由 restoreSavedDialog 原样重弹
        restoreDialog = DIALOG_RESTART;
        Dialog restartDialog = showPrompt("重新抽题？",
                "当前这一轮会存档到「复习记录」，然后按今天到期的题重新抽一批。",
                "重新抽题", () -> {
                    restoreDialog = null;
                    startNewSession(true);
                },
                "取消", () -> restoreDialog = null,
                null, null,
                null);
        restartDialog.setOnCancelListener(d -> restoreDialog = null);
    }

    @Override
    protected void onPause() {
        super.onPause();
        commitPending();               // 切后台先把未提交的作答落盘，避免进程回收丢答案
        QuestionStorage.flush(this);   // 离开页面时把还没落盘的题目状态写完
        // 计时：冻结两段并落盘已累计部分，记录离开时刻供回前台判断空档是否剔除
        long nowWall = System.currentTimeMillis();
        long nowElapsed = elapsedNow();
        if (totalStampMs >= 0) { totalBaseMs += nowElapsed - totalStampMs; totalStampMs = -1; }
        dwell.pause(nowElapsed);
        // 开关开着：离开这段整段不计，把离开锚点抹掉，回来就不会补（息屏/切后台/进管理页同一口径）
        leaveWallAt = pauseOffPageEnabled() ? 0 : nowWall;
        // 记录若已在历史页被外部删除，磁盘文件不存在就不再写回，避免把内存会话复活
        if (session != null && SessionStorage.exists(this, session.id)) {
            session.totalElapsedMs = totalBaseMs;
            persistSession();
        }
        SessionStorage.flush(this);    // 会话写盘已挪到后台，离开页面必须等它落地（旋转重建也走这里）
        stopTicker();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 离开这段时间：开关关闭时才按「30 分钟内补、超过丢弃」结算；开关开着时离开锚点已抹掉，gap 恒为 0
        String leaveQid = dwell.currentQuestionId();
        long leaveGap = takeLeaveGap();
        // 复习记录在历史页被删掉后，本页面可能仍持有那次会话的内存副本；
        // 磁盘上已不存在就丢弃内存会话与缓冲，按全新一轮开始，避免后续切后台/退出又写回复活
        if (session != null) {
            String diskStatus = SessionStorage.statusOf(this, session.id);
            if (diskStatus == null) {
                if (finished) {
                    // 完成态的那条记录被删了：直接离开，别在完成屏后面又开一轮
                    session = null;
                    finish();
                    return;
                }
                abandonDeletedSession();
                leaveGap = 0;          // 会话已换，旧会话的空档不再补
            } else if (!finished && !ReviewSession.STATUS_ACTIVE.equals(diskStatus)) {
                // 同一会话的另一个页面实例已经把它收尾归档：这份旧副本作废。
                // 否则它退出时会按 ACTIVE 把归档记录写回成「可继续」的幽灵记录。
                discardStaleCopy();
                return;
            }
        }
        // 从题目管理页（修改/重学/斩题/删除）返回时，按题库本体重载当前题；
        // 题目已被删除则走 showCurrentQuestion 的删除兜底，标记跳过并前进。
        if (session != null && !finished) {
            showCurrentQuestion();
        }
        resumeTimer(leaveGap, leaveQid);
        // 从设置页改了「超长用时标红」开关或阈值再回来，当场生效
        loadLongTimeSettings();
        // 上面 showCurrentQuestion() 拿的还是旧阈值，信息行展开时要按新值重刷一次「上次」那行的颜色
        Question cur = currentQuestion();
        if (cur != null && encounterExpanded && !isLevelMasked()) renderLastAnswer(cur);
        // 只在计时真的在跑时重刷：完成态/计时关闭时 timerRow 已 GONE，重刷会把暂停图标又点亮
        if (timerOn && session != null && !finished) refreshTimerText();
        ScreenOn.apply(this);   // 做题时常亮：按设置项给窗口加/清标记，旋转重建后也要重新加
    }

    private void loadLongTimeSettings() {
        longTimeMarkEnabled = SettingsActivity.isLongTimeMarkEnabled(this);
        longTimeThresholdMs = SettingsActivity.getLongTimeThresholdMs(this);
        // 总开关是「超时」的总闸：关掉后不变色、不震动、不响铃，下面两个开关的存值保留
        overtimeVibrate = longTimeMarkEnabled && SettingsActivity.isOvertimeVibrateEnabled(this);
        overtimeSound = longTimeMarkEnabled && SettingsActivity.isOvertimeSoundEnabled(this);
    }

    /** 本题刚跨过阈值：短震两下 + 需要时响一声通知铃声，各只响一次 */
    private void alertOvertime() {
        if (overtimeVibrate) {
            try {
                Vibrator v = (Vibrator) getSystemService(VIBRATOR_SERVICE);
                if (v != null && v.hasVibrator()) {
                    long[] pattern = {0, 220, 140, 220};
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        v.vibrate(VibrationEffect.createWaveform(pattern, -1));
                    } else {
                        v.vibrate(pattern, -1);
                    }
                }
            } catch (Exception ignored) {
                // 震动不可用（模拟器、被系统限制）时静默跳过，不影响做题
            }
        }
        if (overtimeSound) {
            try {
                stopOvertimeRingtone();
                Uri uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
                overtimeRingtone = RingtoneManager.getRingtone(getApplicationContext(), uri);
                if (overtimeRingtone != null) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) overtimeRingtone.setLooping(false);
                    overtimeRingtone.play();
                    // 通知音本身很短，个别机型会连播，3 秒后收掉
                    timerHandler.postDelayed(this::stopOvertimeRingtone, 3000);
                }
            } catch (Exception ignored) {
                // 没有可用的通知铃声时静默跳过
            }
        }
    }

    private void stopOvertimeRingtone() {
        if (overtimeRingtone == null) return;
        try {
            if (overtimeRingtone.isPlaying()) overtimeRingtone.stop();
        } catch (Exception ignored) {
        }
        overtimeRingtone = null;
    }

    /** 取走离开空档并清零记录；手动暂停期间离开、开关开着（锚点已抹掉）、超 30 分钟、时钟回拨都返回 0 */
    private long takeLeaveGap() {
        if (leaveWallAt <= 0) return 0;
        long nowWall = System.currentTimeMillis();
        long gap = ReviewTimerUtil.chargeableGapMs(
                session != null && session.timerPaused, leaveWallAt, nowWall, IDLE_GAP_LIMIT_MS);
        leaveWallAt = 0;
        return gap;
    }

    /** 磁盘记录已被外部删除：丢弃内存会话与未提交缓冲，重新拉起一轮复习 */
    private void abandonDeletedSession() {
        pending = null;
        session = null;
        finished = false;
        overtimeAlert.reset();   // 换了一轮：提醒基线跟着清零
        stopTicker();
        startNewSession(false);
    }

    /**
     * 这一轮已经在别处（另一个复习页实例）收尾归档：丢掉内存副本直接离开。
     * 留住它只会让退出时把归档记录按 ACTIVE 写回去，复习记录里多出一条「可继续」。
     */
    private void discardStaleCopy() {
        pending = null;
        session = null;
        finished = false;
        stopTicker();
        stopOvertimeRingtone();
        Toast.makeText(this, "这一轮已在别处完成，已返回", Toast.LENGTH_SHORT).show();
        finish();
    }

    @Override
    protected void onStop() {
        super.onStop();
        // 离开页面时收掉可能还在响的超时铃声，别让它在别的页面继续响
        stopOvertimeRingtone();
        // 旋转重建：把看图、图片菜单和右上角菜单都收掉，别让窗口挂在即将销毁的页面上；
        // 展开态已随 KEY_MENU_OPEN 落进 Bundle，新实例起来会自己重开
        if (isChangingConfigurations()) {
            ImageLoader.dismissTransientUi();
            if (reviewMenu != null) {
                menuDismissForConfig = true;
                reviewMenu.dismiss();
                reviewMenu = null;
            }
        }
    }

    @Override
    protected void onDestroy() {
        if (bannerTimer != null) bannerTimer.cancel();
        bannerTimer = null;
        stopTicker();
        super.onDestroy();
    }

    private void enableButtons(boolean enabled) {
        findViewById(R.id.btn_know).setEnabled(enabled);
        findViewById(R.id.btn_unknown).setEnabled(enabled);
        findViewById(R.id.btn_forget).setEnabled(enabled);
        findViewById(R.id.btn_answer).setEnabled(enabled);
        if (btnMenu != null) btnMenu.setEnabled(enabled);
        else findViewById(R.id.btn_menu).setEnabled(enabled);
        if (btnFavorite != null) btnFavorite.setEnabled(enabled);
    }

    /**
     * 空态与有题态切换右上角入口：空态没有题可作用，⋮ 里除「退出复习」外全是灰的，
     * 直接换成唯一的 ← ，避免落到空页时没有任何可见出口。
     */
    private void setEmptyChrome(boolean empty) {
        if (btnMenu != null) btnMenu.setVisibility(empty ? View.GONE : View.VISIBLE);
        if (btnEmptyBack != null) btnEmptyBack.setVisibility(empty ? View.VISIBLE : View.GONE);
    }

    // ==================== 计时实现 ====================

    private long elapsedNow() {
        return SystemClock.elapsedRealtime();
    }

    private long totalNow() {
        return totalBaseMs + (totalStampMs >= 0 ? elapsedNow() - totalStampMs : 0);
    }

    private long dwellNow() {
        return dwell.now(elapsedNow());
    }

    /** 会话就绪后初始化计时：读开关、恢复累计与暂停态；开关关时隐藏时间行 */
    private void startTimerSession() {
        SharedPreferences sp = getSharedPreferences("settings", MODE_PRIVATE);
        timerOn = sp.getBoolean(SettingsActivity.KEY_TIMER_ENABLED, true);
        stopTicker();
        if (!timerOn || session == null || finished) {
            timerRow.setClickable(false);
            tvTimer.setVisibility(View.GONE);
            if (ivTimerState != null) ivTimerState.setVisibility(View.GONE);
            totalBaseMs = 0;
            totalStampMs = -1;
            // 计时开关关掉时本题累计同样归零，落盘口径与总时长一致
            dwell.clear();
            timerSessionId = null;
            return;
        }
        // 只有换到另一个会话才清空各题累计；旋转重建、重做跳过、从详情返回都沿用本次会话的累计。
        // 真正换了会话（新一轮、换题库）时用会话里存过的快照初始化：
        // 退出复习重进、进程被杀重开、跨日选继续都还是同一个会话 id，这里能接回本题计时。
        if (session.id != null && !session.id.equals(timerSessionId)) {
            dwell.clear();
            timerSessionId = session.id;
            dwell.restore(session.dwellMap);
        }
        totalBaseMs = session.totalElapsedMs;
        long now = elapsedNow();
        if (session.timerPaused) {
            totalStampMs = -1;
            dwell.pause(now);
        } else {
            totalStampMs = now;
            dwell.resume(now);
        }
        timerRow.setClickable(true);
        tvTimer.setVisibility(View.VISIBLE);
        timerRow.setVisibility(View.VISIBLE);
        refreshTimerText();
        startTicker();
    }

    /**
     * 本题停留计时起点：按计时键归属——原题用题目 id，重做副本用「id#2」。
     * 只要还是同一遍（菜单「上一题」退回、旋转重建、从详情页返回、重做跳过）就接着累计；
     * 走到同一道题的重做副本是第二遍独立作答，从 0 起算，不带首遍的累计。
     * 暂停态保持冻结。
     */
    private void beginQuestionDwell(ReviewSession.Item item) {
        if (!timerOn || session == null) return;
        dwell.begin(ReviewDwellTracker.keyOf(item == null ? null : item.questionId,
                item != null && item.redo), elapsedNow(), session.timerPaused);
    }

    /** 回前台：短于 30 分钟的空档计入总时长与离开时那道题，超长空档剔除后另起一段 */
    private void resumeTimer(long leaveGapMs, String leaveQuestionId) {
        if (!timerOn || session == null || finished) return;
        if (leaveGapMs > 0) {
            totalBaseMs += leaveGapMs;
            dwell.credit(leaveQuestionId, leaveGapMs);
        }
        if (!session.timerPaused) {
            totalStampMs = elapsedNow();
            dwell.resume(elapsedNow());
        }
        refreshTimerText();
        startTicker();
    }

    /** 「离开复习页不计时」（默认开）：开关开着时，离开页面的这段时间整段不计、回来也不补 */
    private boolean pauseOffPageEnabled() {
        return getSharedPreferences("settings", MODE_PRIVATE)
                .getBoolean(SettingsActivity.KEY_PAUSE_OFF_PAGE, true);
    }

    /** 长按时间行：静默清零当前这道题的累计；总时长、其他题、已提交的作答用时都不受影响 */
    private void resetCurrentDwell() {
        if (session == null || !timerOn || finished) return;
        long now = elapsedNow();
        dwell.reset(dwell.currentQuestionId(), now);
        persistSession();
        refreshTimerText();
    }

    /** 点击时间行：暂停 / 继续，不清零；暂停态总时长与本题同时冻结 */    private void onTimerRowClick() {
        if (session == null || !timerOn || finished) return;
        long now = elapsedNow();
        if (!session.timerPaused) {
            if (totalStampMs >= 0) { totalBaseMs += now - totalStampMs; totalStampMs = -1; }
            dwell.pause(now);
            session.timerPaused = true;
            session.totalElapsedMs = totalBaseMs;
            persistSession();
        } else {
            session.timerPaused = false;
            totalStampMs = elapsedNow();
            dwell.resume(elapsedNow());
        }
        refreshTimerText();
    }

    private void refreshTimerText() {
        if (tvTimer == null) return;
        boolean paused = session != null && session.timerPaused;
        int baseColor = ContextCompat.getColor(this, paused ? R.color.level_e : R.color.timer_active);
        String head = "总 " + formatDuration(totalNow()) + " · ";
        String tail = "本题 " + formatDuration(dwellNow());
        // 「本题」超阈值只给这一段上警示色（与复习记录同一口径：LongTimeMark + 设置里的开关/阈值），
        // 「总」保持原色，避免整行变色看不出是哪一项超时
        boolean over = LongTimeMark.isOver(dwellNow(), longTimeMarkEnabled, longTimeThresholdMs);
        // 提醒：暂停期间不走时不触发，恢复后已超时的题也不再补响（OvertimeAlert 用当下状态做基线）
        if (timerOn && !paused && !finished
                && overtimeAlert.shouldFire(dwell.currentQuestionId(), over)) {
            alertOvertime();
        }
        int tailColor = over
                ? ContextCompat.getColor(this, R.color.state_danger_text)
                : baseColor;
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder(head + tail);
        sb.setSpan(new android.text.style.ForegroundColorSpan(baseColor), 0, head.length(),
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new android.text.style.ForegroundColorSpan(tailColor), head.length(), sb.length(),
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        tvTimer.setText(sb);
        if (ivTimerState != null) {
            ivTimerState.setImageResource(paused ? R.drawable.ic_timer_pause : R.drawable.ic_timer_play);
            ivTimerState.setVisibility(View.VISIBLE);
        }
        if (timerRow != null) timerRow.setAlpha(paused && !over ? 0.6f : 1f);
    }

    private void startTicker() {
        stopTicker();
        timerRefresh = new Runnable() {
            @Override
            public void run() {
                refreshTimerText();
                timerHandler.postDelayed(this, 1000);
            }
        };
        timerHandler.postDelayed(timerRefresh, 1000);
    }

    private void stopTicker() {
        if (timerRefresh != null) {
            timerHandler.removeCallbacks(timerRefresh);
            timerRefresh = null;
        }
    }

    /** 毫秒格式：超 1 小时 h:mm:ss，否则 mm:ss（口径与记录页共用 SessionStorage.formatDuration） */
    private String formatDuration(long ms) {
        return SessionStorage.formatDuration(ms);
    }

    private void addImage(LinearLayout parent, String path, int index, int total, boolean answerBlock) {
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setTag(path);
        int targetWidth = dp(280);
        int[] fit = null;
        if (total == 1 && SettingsActivity.isImageFitInReview(this)) {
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
        iv.setOnClickListener(v -> openFullscreenFromReview(index));
        iv.setOnLongClickListener(v -> {
            inlineMenuPath = path;
            ImageLoader.showImageMenu(this, path, null);
            return true;
        });
        parent.addView(iv);
    }

    private int countImages(java.util.List<String> paths) {
        if (paths == null) return 0;
        int n = 0;
        for (String p : paths) if (p != null && !p.isEmpty()) n++;
        return n;
    }

    /** 图片可用宽（px）：屏宽扣掉页面 16dp×2、卡片 20dp×2、图片容器 8dp×2；答案区再扣 16dp×2 */
    private int availImageWidth(boolean answerBlock) {
        int offsetDp = answerBlock ? 120 : 88;
        return getResources().getDisplayMetrics().widthPixels - dp(offsetDp);
    }

    /** 图片可视高（px）：屏高扣掉状态栏、页边距与底栏按钮，约 156dp */
    private int availImageHeight() {
        return getResources().getDisplayMetrics().heightPixels - dp(156);
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density);
    }

    // ==================== 作答 ====================

    private Question currentQuestion() {
        if (session == null || session.currentIndex >= session.items.size()) return null;
        return QuestionStorage.findById(this, session.items.get(session.currentIndex).questionId);
    }

    private void onKnow() { answerQuestion(ReviewSession.RESULT_KNOW); }

    private void onUnknown() { answerQuestion(ReviewSession.RESULT_VAGUE); }

    private void onForget() { answerQuestion(ReviewSession.RESULT_FORGET); }

    /** 等级徽章颜色：口径统一在 QuestionStorage.statusColorRes（E 灰 → D 绿 → C 蓝 → B 紫 → A 橙 → S 红） */
    private int levelColor(String status) {
        return getColor(QuestionStorage.statusColorRes(status));
    }

    /**
     * 统一作答入口：先提交上一道缓冲，再把当前这道的结果与题目改动暂存进 pending，
     * 界面前进；题目等级/时间/斩题标记/重做副本/今日计数都延迟到提交时落地。
     */
    private void answerQuestion(String result) {
        if (session == null || session.currentIndex >= session.items.size()) return;
        commitPending(false);   // 上一道只提交到内存，会话在下面统一写一次

        Question q = currentQuestion();
        if (q == null) return;
        ReviewSession.Item item = session.items.get(session.currentIndex);
        long now = System.currentTimeMillis();

        PendingAnswer p = new PendingAnswer();
        p.index = session.currentIndex;
        p.result = result;
        p.afterStatus = null;
        p.afterStreak = q.streak;
        p.afterUpdateTime = q.updateTime;
        p.afterShift = q.dueShiftDays;
        p.excludeApplied = false;
        p.redoCopy = false;

        switch (result) {
            case ReviewSession.RESULT_EXCLUDED:
                p.excludeApplied = true;
                break;
            case ReviewSession.RESULT_SKIP:
                break;
            default: {
                // 记得 / 模糊 / 不会：口径按设置里的复习节奏走（见 ReviewSchedule）
                ReviewSchedule.Outcome out = ReviewSchedule.current().apply(result, q, now);
                if (out != null) {
                    p.afterStreak = out.streak;
                    p.afterStatus = out.status;
                    p.afterUpdateTime = out.updateTime;
                    p.afterShift = out.dueShift;
                    p.redoCopy = out.redoCopy;
                }
                break;
            }
        }
        p.counted = shouldCount(result, item);
        p.dwellMs = dwellNow();
        // 作答后自动继续计时：解暂停，总时长开新段；本题累计已按题 id 留存，下一题另起
        if (session.timerPaused) {
            session.timerPaused = false;
            totalStampMs = elapsedNow();
            dwell.resume(elapsedNow());
        }

        pending = p;
        session.currentIndex++;
        session.answerShown = false;
        hideBanner();
        boolean finishing = session.currentIndex >= session.items.size();
        if (finishing) {
            // 末题随即收尾：这份副本本轮已无机会作答，不再追加，避免归档记录留下空结果的悬空副本
            p.redoCopy = false;
            finishSession();     // 收尾统一归档落盘，这里不再提前写一次
        } else {
            persistSession();
            showCurrentQuestion();
        }
    }

    /**
     * 今日完成计数口径（在已提交历史上判断是否重做）：
     * 记得首遍/重做都 +1；模糊仅首遍 +1；不会永不计；跳过、斩题不计。
     */
    private boolean shouldCount(String result, ReviewSession.Item self) {
        if (ReviewSession.RESULT_SKIP.equals(result)
                || ReviewSession.RESULT_EXCLUDED.equals(result)) return false;
        if (ReviewSession.RESULT_KNOW.equals(result)) return true;
        if (ReviewSession.RESULT_VAGUE.equals(result)) {
            for (ReviewSession.Item it : session.items) {
                if (it != self && self.questionId.equals(it.questionId) && it.answeredAt > 0) {
                    return false;
                }
            }
            return true;
        }
        return false;
    }

    /** 提交当前缓冲：把暂存的题目改动、副本、计数、会话结果真正落盘 */
    private void commitPending() {
        commitPending(true);
    }

    /**
     * 同 commitPending()，但可指定是否立刻落盘会话。
     * 作答流程里调用方随后自己会写一次，传 false 避免同一题写两遍。
     */
    private void commitPending(boolean persist) {
        if (pending == null || session == null) return;
        ReviewSession.Item item = session.items.get(pending.index);
        Question q = QuestionStorage.findById(this, item.questionId);
        if (q != null) {
            if (pending.afterStatus != null) q.status = pending.afterStatus;
            q.streak = pending.afterStreak;
            if (pending.afterUpdateTime != q.updateTime) q.updateTime = pending.afterUpdateTime;
            if (pending.afterShift != q.dueShiftDays) q.dueShiftDays = pending.afterShift;
            if (pending.excludeApplied) q.excluded = true;
            if (ReviewSession.countsEncounter(pending.result, item.redo)) q.encounterCount++;
            // 上次结果跨会话保留；斩题是退出动作不是作答，不改这一行
            if (!ReviewSession.RESULT_EXCLUDED.equals(pending.result)) q.lastResult = pending.result;
            QuestionStorage.update(this);
        }

        // 不会题：提交时把重做副本插到队尾；同题已出现 copies 次，≤REDO_CAP 才再追加一份，超出上限不再回炉
        if (pending.redoCopy) {
            int copies = 0;
            for (ReviewSession.Item it : session.items) {
                if (item.questionId.equals(it.questionId)) copies++;
            }
            if (copies <= ReviewSession.REDO_CAP) {
                ReviewSession.Item again = new ReviewSession.Item();
                again.questionId = item.questionId;
                again.contentSnapshot = item.contentSnapshot;
                again.hadImages = item.hadImages;
                again.redo = true;
                session.items.add(again);
            }
        }

        if (pending.counted) QuestionStorage.incTodayDone(this);
        item.result = pending.result;
        item.answeredAt = System.currentTimeMillis();
        item.dwellMs = pending.dwellMs;
        // 逐次作答流水：结果与用时各记一条，独立文件追加；斩题是退出动作，不入流水
        if (!ReviewSession.RESULT_EXCLUDED.equals(pending.result)) {
            AttemptStore.Attempt att = new AttemptStore.Attempt();
            att.qid = item.questionId;
            att.t = item.answeredAt;
            att.r = pending.result;
            att.ms = pending.dwellMs;
            att.redo = item.redo;
            AttemptStore.append(this, QuestionStorage.getCurrentBankId(this), att);
        }
        pending = null;
        if (persist) persistSession();
    }

    /** 落盘当前会话：记录若已被历史页外部删除（磁盘文件不存在），就不再写回，避免复活已删记录 */
    private void persistSession() {
        if (session != null && SessionStorage.exists(this, session.id)) {
            // 各题累计随会话落盘：退出复习重进、进程被杀重开后据此接回本题计时
            session.dwellMap = dwell.snapshot(elapsedNow());
            SessionStorage.save(this, session);
        }
    }

    /** 上一题：丢弃未提交缓冲，退回那道题重答；最多一步，已提交的不能再退 */
    private void onPrevious() {
        if (session == null || finished || pending == null) return;
        session.currentIndex = pending.index;
        pending = null;
        session.answerShown = false;
        persistSession();
        showCurrentQuestion();
    }

    /**
     * 页面展示用已完成数：在已提交口径上，再把未提交缓冲里「完成类」作答临时计入；
     * 仅影响页头显示，不落盘——缓冲被退回丢弃后计数自然回退。
     */
    private int displayClosedCount() {
        int n = session.closedOriginalCount();
        if (pending == null || session == null) return n;
        ReviewSession.Item self = session.items.get(pending.index);
        String id = self.questionId;
        if (id == null) return n;
        boolean closedPending = ReviewSession.RESULT_KNOW.equals(pending.result)
                || ReviewSession.RESULT_VAGUE.equals(pending.result)
                || ReviewSession.RESULT_SKIP.equals(pending.result)
                || ReviewSession.RESULT_EXCLUDED.equals(pending.result);
        if (!closedPending) return n;
        // 同一题在已提交部分已算过完成，避免重复 +1
        for (ReviewSession.Item it : session.items) {
            if (id.equals(it.questionId) && it.answeredAt > 0
                    && (ReviewSession.RESULT_KNOW.equals(it.result)
                    || ReviewSession.RESULT_VAGUE.equals(it.result)
                    || ReviewSession.RESULT_SKIP.equals(it.result)
                    || ReviewSession.RESULT_EXCLUDED.equals(it.result))) {
                return n;
            }
        }
        return n + 1;
    }

    /** 右上角菜单：上一题 / 跳过 / 斩题 / 管理本题 / 退出复习；与列表页排序菜单同一套观感 */
    private void openReviewMenu(View anchor) {
        menuOpen = true;
        boolean[] enabled = new boolean[]{
                pending != null && !finished,
                true,
                true,
                currentQuestion() != null && !finished,
                !finished
        };
        reviewMenu = OptionMenuPopup.show(this, anchor, REVIEW_MENU_LABELS, -1, enabled,
                REVIEW_MENU_WIDTH_DP, REVIEW_MENU_LABELS.length - 1, this::onReviewMenuPick);
        reviewMenu.setOnDismissListener(new PopupWindow.OnDismissListener() {
            @Override
            public void onDismiss() {
                // 旋转重建时弹窗被收掉（系统窗口拆除或本页 onStop 主动 dismiss），
                // 这不算用户关闭菜单：展开态要留给新实例按 KEY_MENU_OPEN 恢复
                if (!menuDismissForConfig && !isChangingConfigurations()) menuOpen = false;
                reviewMenu = null;
            }
        });
    }

    private void onReviewMenuPick(int index) {
        if (index == 0) {
            onPrevious();
        } else if (index == 1) {
            onSkip();
        } else if (index == 2) {
            onExclude();
        } else if (index == 3) {
            Question q = currentQuestion();
            if (q == null) return;
            Intent detail = new Intent(this, QuestionDetailActivity.class);
            detail.putExtra("qid", q.id);
            startActivity(detail);
        } else if (index == 4) {
            confirmExit();
        }
    }

    /** 斩题：软标记退出复习，不计完成数、不回炉；题目本体保留可恢复 */
    private void onExclude() {
        Question q = currentQuestion();
        if (q == null) return;
        restoreDialog = DIALOG_EXCLUDE;
        Dialog dialog = AppDialog.confirm(this, "斩题",
                "本题将退出复习队列和长期抽查，不再占用今日任务；题目本体保留，可在题目列表恢复。\n确定斩题吗？",
                "确认斩题", false, () -> {
                    restoreDialog = null;
                    answerQuestion(ReviewSession.RESULT_EXCLUDED);
                });
        dialog.setOnDismissListener(d -> restoreDialog = null);
    }

    /** 跳过：不动等级、不刷新 updateTime，只把这道题记成跳过 */
    private void onSkip() {
        if (currentQuestion() == null) return;
        answerQuestion(ReviewSession.RESULT_SKIP);
    }

    private void toggleAnswer() {
        if (session == null) return;
        boolean shown = answerLayout.getVisibility() == View.VISIBLE;
        if (shown) {
            answerLayout.setVisibility(View.GONE);
            session.answerShown = false;
        } else {
            answerLayout.setVisibility(View.VISIBLE);
            session.answerShown = true;
        }
        rebuildFullscreenPaths(currentQ);
        persistSession();
        syncAnswerButton();
    }

    /**
     * 组装当前题全屏翻页列表：题干图在前；答案未揭晓时不纳入答案图，避免提前露出。
     */
    private void rebuildFullscreenPaths(Question q) {
        fullscreenPaths.clear();
        if (q == null) return;
        if (q.contentImages != null) {
            for (String p : q.contentImages) if (p != null && !p.isEmpty()) fullscreenPaths.add(p);
        }
        if (session.answerShown && q.answerImages != null) {
            for (String p : q.answerImages) if (p != null && !p.isEmpty()) fullscreenPaths.add(p);
        }
    }

    private void syncAnswerButton() {
        if (btnAnswerText == null) return;
        boolean shown = answerLayout != null && answerLayout.getVisibility() == View.VISIBLE;
        btnAnswerText.setText(shown ? "收起" : "答案");
        // 已揭晓时退为次级样式：浅蓝实底只留给「去揭示」这个主动作
        btnAnswerText.setTextColor(ContextCompat.getColor(this,
                shown ? R.color.text_primary : R.color.white));
        if (btnAnswer != null) {
            btnAnswer.setCardBackgroundColor(ContextCompat.getColor(this,
                    shown ? R.color.dialog_secondary_bg : R.color.action_primary));
        }
    }

    /** 按当前题收藏位刷新星标；无当前题时隐藏 */
    private void refreshFavoriteIcon() {
        if (btnFavorite == null) return;
        boolean fav = currentQ != null && currentQ.favorite;
        btnFavorite.setImageResource(fav ? R.drawable.ic_star_filled : R.drawable.ic_star_outline);
        btnFavorite.setContentDescription(fav ? "取消收藏" : "收藏");
    }

    // ==================== 收尾 ====================

    /** 满足打卡资格时返回提醒文案（带前导换行）；否则返回空串。打卡动作仍在主页手动完成。 */
    private String checkinReminderIfEligible() {
        int budget = QuestionStorage.getDailyBudget(this);
        int done = QuestionStorage.getTodayDone(this);
        int dueAll = QuestionStorage.getTodayReview(this).size();
        boolean already = CheckinStorage.isCheckedToday(this);
        boolean eligible = CheckinStorage.isEligible(
                QuestionStorage.isNaturalDayEnabled(this),
                QuestionStorage.isCheckinEnabled(this),
                false, budget, done, dueAll, already);
        return eligible ? "\n今日复习已完成，可回主页打卡" : "";
    }

    private void finishSession() {
        if (finished) return;
        commitPending(false);   // 末尾统一 persistSession，避免同一处写两遍
        finished = true;

        if (session != null) {
            session.status = ReviewSession.STATUS_FINISHED;
            session.endTime = System.currentTimeMillis();
            session.currentIndex = session.items.size();
            session.answerShown = false;
            session.totalElapsedMs = totalNow();
            persistSession();
        }

        finishStatsText = buildFinishStats();
        renderFinishedScreen();
        promptFinish();
    }

    /** 完成汇总文案：题数 + 四档统计 + 打卡提醒，完成态重绘与重弹弹窗共用一份 */
    private String buildFinishStats() {
        int total = 0, know = 0, vague = 0, forget = 0, skip = 0, excluded = 0;
        if (session != null) {
            total = session.originalTotal();
            int[] u = session.uniqueStats();
            know = u[0];
            vague = u[1];
            forget = u[2];
            skip = u[3];
            excluded = u[4];
        }
        String stats = "共 " + total + " 题\n记得 " + know + " · 模糊 " + vague + " · 不会 " + forget
                + (skip > 0 ? " · 跳过 " + skip : "")
                + (excluded > 0 ? " · 斩题 " + excluded : "");
        return stats + checkinReminderIfEligible();
    }

    /**
     * 把界面切成终局屏。只负责画面，不弹弹窗：
     * 首次完成由 finishSession 调，旋转重建由 onCreate 按留存文案原样重绘。
     */
    private void renderFinishedScreen() {
        applyQuestionText("本次复习已完成\n\n" + (finishStatsText == null ? "" : finishStatsText));
        tvAnswer.setText("");
        answerLayout.setVisibility(View.GONE);
        syncAnswerButton();
        reviewImageLayout.removeAllViews();
        answerImageLayout.removeAllViews();
        hideBanner();
        enableButtons(false);
        stopTicker();
        currentQ = null;
        if (metaRow != null) metaRow.setVisibility(View.GONE);
        if (encounterBlock != null) encounterBlock.setVisibility(View.GONE);
        if (btnFavorite != null) btnFavorite.setVisibility(View.GONE);
        if (timerRow != null && tvTimer != null) {
            timerRow.setClickable(false);
            tvTimer.setVisibility(View.GONE);
            if (ivTimerState != null) ivTimerState.setVisibility(View.GONE);
        }
    }

    /**
     * 完成弹窗：还有到期题时给「再继续 N 道」（与今日目标同量），有跳过题时再加「重做跳过」。
     * 弹窗一关就清掉留存标记，避免旋转后复活。
     */
    private void promptFinish() {
        if (session == null || finishStatsText == null) return;
        // 只算还能重做的跳过题：被删除的题已经不在题库里，点了「重做跳过」也只会被立刻再跳过一次
        int skip = session.redoableSkipCount(id -> QuestionStorage.findById(this, id) != null);
        int budget = QuestionStorage.getDailyBudget(this);
        int dueLeft = QuestionStorage.getTodayReview(this).size();
        List<String> labels = new ArrayList<>();
        List<Runnable> runs = new ArrayList<>();
        if (dueLeft > 0) {
            int take = budget > 0 ? Math.min(dueLeft, budget) : dueLeft;
            labels.add("再继续 " + take + " 道");
            runs.add(this::launchExtraSession);
        }
        if (skip > 0) {
            labels.add("重做跳过的 " + skip + " 题");
            runs.add(this::redoSkpped);
        }
        labels.add("查看本次记录");
        runs.add(this::openHistory);
        labels.add("返回首页");
        runs.add(this::finish);
        Dialog dialog = AppDialog.actions(this, "复习完成", finishStatsText,
                labels.toArray(new String[0]), runs.toArray(new Runnable[0]), null);
        finishPromptOpen = true;
        dialog.setOnDismissListener(d -> finishPromptOpen = false);
    }

    /** 把本次跳过的题目重新拉回队列，复用同一条会话 */
    private void redoSkpped() {
        if (session == null) return;
        int firstIdx = -1;
        for (int i = 0; i < session.items.size(); i++) {
            ReviewSession.Item it = session.items.get(i);
            if (!ReviewSession.RESULT_SKIP.equals(it.result)) continue;
            // 题目已被删除：清回未答也只会被立刻再判一次跳过，留在原处不再参与重做
            if (QuestionStorage.findById(this, it.questionId) == null) continue;
            it.result = null;
            it.answeredAt = 0;
            if (firstIdx < 0) firstIdx = i;
        }
        if (firstIdx < 0) return;

        session.currentIndex = firstIdx;
        session.status = ReviewSession.STATUS_ACTIVE;
        session.endTime = 0;
        session.answerShown = false;
        // 唯一允许把已归档会话拉回进行中的入口
        session.dwellMap = dwell.snapshot(elapsedNow());
        SessionStorage.saveReopen(this, session);
        finished = false;
        startTimerSession();
        showCurrentQuestion();
    }

    private void confirmExit() {
        if (finished || session == null) {
            finish();
            return;
        }
        commitPending();
        int answered = session.answeredCount();
        if (answered == 0) {
            // 一题都没答，不留空记录
            SessionStorage.remove(this, session.id);
            finish();
            return;
        }
        restoreDialog = DIALOG_EXIT;
        Dialog exitDialog = AppDialog.actions(this, "退出复习？",
                "已完成 " + session.closedOriginalCount() + " / " + session.originalTotal() + " 题，进度已保存\n下次进入可继续",
                new String[]{"继续复习", "退出"},
                new Runnable[]{() -> restoreDialog = null, () -> {
                    restoreDialog = null;
                    finish();
                }},
                null);
        exitDialog.setOnCancelListener(d -> restoreDialog = null);
    }

    private void openHistory() {
        Intent intent = new Intent(this, ReviewHistoryActivity.class);
        // 带上本轮会话：记录页进去就把那一条展开并滚到眼前，不用再手动找、手动点开
        if (session != null && session.id != null) {
            intent.putExtra(ReviewHistoryActivity.EXTRA_FOCUS_SESSION, session.id);
        }
        startActivity(intent);
        finish();
    }

    // ==================== 通用弹窗 ====================

    /**
     * 三个竖排按钮的弹窗，任一按钮文案为 null 时隐藏。
     * onCancel 为点击外部/返回键时的行为，可为 null。
     */
    private Dialog showPrompt(String title, String message,
                              String b1Text, Runnable b1,
                              String b2Text, Runnable b2,
                              String b3Text, Runnable b3,
                              Runnable onCancel) {
        return AppDialog.actions(this, title, message,
                new String[]{b1Text, b2Text, b3Text},
                new Runnable[]{b1, b2, b3},
                onCancel);
    }
}
