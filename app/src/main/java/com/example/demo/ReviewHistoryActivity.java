package com.example.demo;

import android.app.Dialog;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 复习记录页：按自然日分组展示历史会话。
 * 最近 7 天照常展开，更早的日期默认折叠成一行，点开才显示。
 * 点一条会话展开题目清单，点某道题跳原题详情（仅限当前题库的题）。
 */
public class ReviewHistoryActivity extends AppCompatActivity {

    /** 这个天数以内（含今天）的日期默认展开，更早的折叠 */
    private static final int EXPAND_DAYS = 7;
    private static final String KEY_EXPANDED_DAYS = "expanded_days";
    /** 最近 7 天里被手动收起的日期（dayStart 字符串）；旋转重建后据此恢复 */
    private static final String KEY_COLLAPSED_DAYS = "collapsed_days";
    private static final String KEY_EXPANDED_SESSIONS = "expanded_sessions";
    private static final String KEY_PENDING_DELETE = "pending_delete_session_id";
    private static final String KEY_PENDING_MENU = "pending_menu_session_id";
    private static final String KEY_SCROLL_Y = "history_scroll_y";
    private static final String KEY_FILTER_INDEX = "history_filter_index";
    private static final String KEY_SHOW_ALL_BANKS = "history_show_all_banks";
    private static final String KEY_STATUS_FILTER = "history_status_filter";
    private static final String KEY_OVERTIME_FILTER = "history_overtime_filter";
    private static final String KEY_UNDO_SESSION = "history_undo_session";

    /** 从「复习完成 → 查看本次记录」进来时带上的会话 id：这一条要展开并滚到眼前 */
    public static final String EXTRA_FOCUS_SESSION = "focus_session";

    /** 结果维度胶囊：0 号「不限」（不按结果过滤），其余按会话里是否出现过该结果命中 */
    private static final String[] FILTER_LABELS = {"不限", "不会", "模糊", "跳过", "未答"};
    private static final int FILTER_ALL = 0;
    /** 状态维度两枚胶囊的文案，与卡片上的「已完成 / 未完成」逐字一致 */
    private static final String[] STATUS_LABELS = {"已完成", "未完成"};
    /** 删除后撤销条的可撤销时间 */
    private static final long UNDO_WINDOW_MS = 8000L;

    private LinearLayout container;
    private View scroll;
    /** 吸顶日期条：日期分组滚出屏幕后浮在列表顶部；整条可点，转发给当前代表的那天日期头 */
    private View stickyBar;
    private TextView stickyHeader;
    private ImageView stickyChevron;
    private View stickyAnchor;
    /** 点了吸顶条后临时钉住的日期头；真正滚动之后解除 */
    private View stickyPin;
    private int stickyPinY = -1;
    /** 每个日期头的锚点（按从上到下顺序）与其显示文案 */
    private final List<View> stickyAnchors = new ArrayList<>();
    private final List<String> stickyTexts = new ArrayList<>();
    /** 只吸顶、不带收展箭头的分节标题（「进行中」） */
    private final List<View> stickyPlainAnchors = new ArrayList<>();
    /** 已展开的日期分组（dayStart 字符串）；旋转重建后据此恢复 */
    private final Set<String> expandedDays = new HashSet<>();
    /** 最近 7 天里被手动收起的日期（dayStart 字符串）：这些天默认展开，点一下可以收起 */
    private final Set<String> collapsedDays = new HashSet<>();
    /** 已展开的会话卡片（会话 id）；旋转重建后据此恢复 */
    private final Set<String> expandedSessions = new HashSet<>();
    /**
     * 首帧之后再补建卡片的日期组：最近 7 天默认展开，全在 onCreate 里建完会拖慢首帧，
     * 所以今天那组立即建，其余按帧排队，一天一帧地补上。
     */
    private final java.util.List<Runnable> deferredDayBuilds = new ArrayList<>();

    // 长按删除确认弹窗：记下所属会话，旋转（仅配置变更）后在重建时重弹
    private Dialog deleteDialog;
    private String deleteSessionId;
    private String restoreDeleteId;
    // 卡片右上角 ⋯ 菜单：PopupWindow 不跟 Activity 一起重建，记下它挂在哪个会话上，旋转后按新锚点重弹
    private PopupWindow sessionMenu;
    private String sessionMenuId;
    private String restoreMenuId;
    /** 会话 id → 卡片 / ⋯ 按钮 / 会话对象：重建后靠它找回锚点重弹菜单 */
    private final Map<String, View> cardById = new HashMap<>();
    private final Map<String, View> moreById = new HashMap<>();
    private final Map<String, ReviewSession> sessionById = new HashMap<>();
    /** 重建后待恢复的滚动位置比例；只恢复一次 */
    private float pendingScrollRatio;

    // 筛选：内容维度单选胶囊 + 状态维度两枚胶囊 + 「全部题库」开关，都随旋转留存
    private int filterIndex = FILTER_ALL;
    /** 状态维度：不限 / 只看已完成 / 只看未完成，与内容维度取交集 */
    private int statusFilter = ReviewSession.STATUS_FILTER_ANY;
    /** 超长用时标红：开关与阈值（毫秒），进页面时读一次，设置里改过再回来会重铺 */
    private boolean longTimeMarkEnabled;
    private long longTimeThresholdMs;
    /** 「超时」胶囊：独立开关，只在标红开关打开时存在；与内容/状态维度取交集 */
    private boolean overtimeFilter;
    private TextView overtimeChip;
    /** 默认只看当前题库；按钮文案固定为「全部题库」，点亮的语义 = 正在显示全部题库 */
    private boolean showAllBanks;
    private final TextView[] filterChips = new TextView[FILTER_LABELS.length];
    private final TextView[] statusChips = new TextView[STATUS_LABELS.length];
    private TextView bankChip;
    /** 筛选条右缘渐隐：横滑区还有没露出来的胶囊时才显示 */
    private View filterFade;
    /** 筛选态才出现的一行：命中条数 / 当前范围总条数 + 「清除」入口 */
    private View filterCountBar;
    private TextView filterCountText;
    /** 刚换过筛选：这次铺列表要把第一个命中的日期组展开，否则命中记录可能全在折叠组里 */
    private boolean pendingAutoExpandFirst;

    /**
     * 「查看本次记录」带进来的会话：只在这次进入时用一次——展开它所在的日期组与它本身、滚到眼前，
     * 用户随后手动收起或滑动不再被拉回。null 表示不是从这个入口进来的。
     */
    private String focusSessionId;
    /** 已经解析过 focusSessionId（含「记录已不存在」的结果），别在每次重铺时再来一遍 */
    private boolean focusResolved;
    /** 聚焦会话所在日期（天序号）；Long.MIN_VALUE = 没有 */
    private long focusDay = Long.MIN_VALUE;
    /** 聚焦那天的日期头：滚动锚点用它，让日期和卡片一起出现 */
    private View focusDayHeader;
    private int focusLastTop = -1;
    /** 已经滚过一次，别再抢用户的滚动 */
    private boolean focusScrolled;

    // 删除后的撤销条：8 秒内点「撤销」把整条会话原样写回
    private LinearLayout undoBar;
    private TextView undoText;
    private ReviewSession undoSession;
    private ReviewSession restoreUndoSession;
    private final Runnable hideUndoRunnable = this::clearUndo;

    /** 列表是按 SessionStorage 的哪一版数据铺的；onResume 时版本对得上就不重铺 */
    private long dataVersion = -1;

    /** 底部那行「复习记录上限」点开的弹窗：与设置页同一套滑杆与删除预演，旋转留存 */
    private final HistoryCapDialogController historyCapController = new HistoryCapDialogController();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_review_history);
        UiInsets.apply(this);
        container = findViewById(R.id.history_container);
        scroll = findViewById(R.id.history_scroll);
        stickyBar = findViewById(R.id.history_sticky_bar);
        stickyHeader = findViewById(R.id.history_sticky_header);
        stickyChevron = findViewById(R.id.history_sticky_chevron);
        // 点吸顶条 = 点它当前代表的那一天的日期头：收起/展开当天。
        // 点完把这一天停成“日期头刚好压在吸顶条底下”的位置：吸顶条上还是这一天、箭头随状态翻转，
        // 吸顶条下面紧接的是下一天的日期头，不会跳到别的日期上去
        stickyBar.setOnClickListener(v -> {
            final View target = stickyAnchor;
            if (target == null) return;
            // 「进行中」没有收展态，点了只回到它自己的位置，不折叠
            if (!stickyPlainAnchors.contains(target)) target.performClick();
            scroll.post(() -> {
                int barHeight = stickyBar.getHeight();
                int targetY = Math.max(0, topInContainer(target) + target.getHeight() - barHeight);
                stickyPin = target;
                stickyPinY = targetY;
                scroll.scrollTo(0, targetY);
                updateStickyHeader();
            });
        });
        ((ScrollView) scroll).setOnScrollChangeListener((v, sx, sy, osx, osy) -> {
            if (stickyPin != null && Math.abs(sy - stickyPinY) > dp(4)) stickyPin = null;
            updateStickyHeader();
        });
        findViewById(R.id.btn_history_back).setOnClickListener(v -> finish());
        if (savedInstanceState != null) {
            List<String> days = savedInstanceState.getStringArrayList(KEY_EXPANDED_DAYS);
            List<String> sessions = savedInstanceState.getStringArrayList(KEY_EXPANDED_SESSIONS);
            List<String> foldedDays = savedInstanceState.getStringArrayList(KEY_COLLAPSED_DAYS);
            if (days != null) expandedDays.addAll(days);
            if (sessions != null) expandedSessions.addAll(sessions);
            if (foldedDays != null) collapsedDays.addAll(foldedDays);
            restoreDeleteId = savedInstanceState.getString(KEY_PENDING_DELETE);
            restoreMenuId = savedInstanceState.getString(KEY_PENDING_MENU);
            pendingScrollRatio = ScrollMemory.read(savedInstanceState, KEY_SCROLL_Y);
            filterIndex = savedInstanceState.getInt(KEY_FILTER_INDEX, FILTER_ALL);
            statusFilter = savedInstanceState.getInt(KEY_STATUS_FILTER, ReviewSession.STATUS_FILTER_ANY);
            showAllBanks = savedInstanceState.getBoolean(KEY_SHOW_ALL_BANKS, false);
            overtimeFilter = savedInstanceState.getBoolean(KEY_OVERTIME_FILTER, false);
            Object undone = savedInstanceState.getSerializable(KEY_UNDO_SESSION);
            if (undone instanceof ReviewSession) restoreUndoSession = (ReviewSession) undone;
        } else {
            // 从「复习完成 → 查看本次记录」进来（不是旋转重建）：记下那条会话，
            // 铺列表时展开它所在的日期组与它本身，并滚到眼前
            String focus = getIntent() == null ? null
                    : getIntent().getStringExtra(EXTRA_FOCUS_SESSION);
            if (focus != null && !focus.isEmpty()) focusSessionId = focus;
        }
        if (filterIndex < 0 || filterIndex >= FILTER_LABELS.length) filterIndex = FILTER_ALL;
        if (statusFilter != ReviewSession.STATUS_FILTER_DONE
                && statusFilter != ReviewSession.STATUS_FILTER_UNDONE) {
            statusFilter = ReviewSession.STATUS_FILTER_ANY;
        }
        loadLongTimeSettings();
        // 标红关着就无从判断「超时」，胶囊不出现，脚下这条筛选也不该留着
        if (!longTimeMarkEnabled) overtimeFilter = false;
        filterFade = findViewById(R.id.history_filter_fade);
        filterCountBar = findViewById(R.id.history_filter_count_bar);
        filterCountText = findViewById(R.id.history_filter_count);
        findViewById(R.id.history_filter_clear).setOnClickListener(v -> clearAllFilters());
        HorizontalScrollView filterScroll = findViewById(R.id.history_filter_scroll);
        if (filterScroll != null) {
            filterScroll.setOnScrollChangeListener((v, sx, sy, osx, osy) -> updateFilterFade());
        }
        buildFilterChips();
        styleFilterChips();
        // 旋转重建时还带着筛选：同样把第一个命中组展开，回来不至于是一片折叠头
        pendingAutoExpandFirst = hasAnyFilter();
        undoBar = findViewById(R.id.history_undo_bar);
        undoText = findViewById(R.id.history_undo_text);
        findViewById(R.id.history_undo_action).setOnClickListener(v -> undoDelete());
        loadData();
        historyCapController.restore(savedInstanceState, this, this::loadData);
        // 旋转重建时撤销条跟着回来，剩下多少秒继续倒数（简单起见按整段重新计时）
        if (restoreUndoSession != null) {
            showUndoBar(restoreUndoSession);
            restoreUndoSession = null;
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        // 只有旋转这类配置变更才记下重弹目标；切到别的页面就安静收起
        boolean showing = deleteDialog != null && deleteDialog.isShowing();
        restoreDeleteId = (showing && isChangingConfigurations()) ? deleteSessionId : null;
        if (showing) {
            // Dialog 随 Activity 窗口一起销毁，这里主动收掉，避免重弹时叠两层
            deleteDialog.dismiss();
        }
        deleteDialog = null;
        deleteSessionId = null;
        // ⋯ 菜单同理：只有旋转这类配置变更才记下重弹目标，切到别的页面就安静收起
        boolean menuShowing = sessionMenu != null && sessionMenu.isShowing();
        restoreMenuId = (menuShowing && isChangingConfigurations()) ? sessionMenuId : null;
        if (menuShowing) sessionMenu.dismiss();
        sessionMenu = null;
        sessionMenuId = null;
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putStringArrayList(KEY_EXPANDED_DAYS, new ArrayList<>(expandedDays));
        outState.putStringArrayList(KEY_COLLAPSED_DAYS, new ArrayList<>(collapsedDays));
        outState.putStringArrayList(KEY_EXPANDED_SESSIONS, new ArrayList<>(expandedSessions));
        outState.putString(KEY_PENDING_DELETE, restoreDeleteId);
        outState.putString(KEY_PENDING_MENU, restoreMenuId);
        outState.putInt(KEY_FILTER_INDEX, filterIndex);
        outState.putInt(KEY_STATUS_FILTER, statusFilter);
        outState.putBoolean(KEY_SHOW_ALL_BANKS, showAllBanks);
        outState.putBoolean(KEY_OVERTIME_FILTER, overtimeFilter);
        if (undoSession != null) outState.putSerializable(KEY_UNDO_SESSION, undoSession);
        ScrollMemory.save(outState, KEY_SCROLL_Y, scroll);
        historyCapController.saveInstanceState(outState);
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 设置页可能改了标红开关或阈值：变了就重铺，否则回到本页还是旧颜色
        boolean markBefore = longTimeMarkEnabled;
        long thresholdBefore = longTimeThresholdMs;
        loadLongTimeSettings();
        boolean markChanged = markBefore != longTimeMarkEnabled || thresholdBefore != longTimeThresholdMs;
        if (markChanged) {
            // 开关管着「超时」胶囊的生死：关掉就顺手清掉这条筛选，再整排重建
            if (!longTimeMarkEnabled) overtimeFilter = false;
            rebuildFilterChips();
        }
        // 数据版本没变就别重建：onCreate 刚铺过一次，onResume 再铺一遍等于白做 300ms 的活
        if (markChanged || dataVersion != SessionStorage.version()) loadData();
        restoreScroll();
        scheduleRestoreDeleteDialog();
        scheduleRestoreMenu();
    }

    /** 读一次标红设置：开关与阈值都是设置页那套 SharedPreferences */
    private void loadLongTimeSettings() {
        longTimeMarkEnabled = SettingsActivity.isLongTimeMarkEnabled(this);
        longTimeThresholdMs = SettingsActivity.getLongTimeThresholdMs(this);
    }

    /** 记录铺好后把列表滚回原处；只滚一次，之后回到本页不再拉回老位置 */
    private void restoreScroll() {
        if (pendingScrollRatio <= 0f) return;
        float ratio = pendingScrollRatio;
        pendingScrollRatio = 0f;
        ScrollMemory.scrollTo(scroll, ratio);
    }

    /** 等列表铺好再重弹，避免垫着一层空列表闪一下 */
    private void scheduleRestoreDeleteDialog() {
        if (restoreDeleteId == null) return;
        final String sessionId = restoreDeleteId;
        restoreDeleteId = null;
        container.post(() -> restoreDeleteDialog(sessionId));
    }

    /** 等列表铺好、滚动位置也归位后再重弹，否则菜单会贴在旧的坐标上 */
    private void scheduleRestoreMenu() {
        if (restoreMenuId == null) return;
        final String sessionId = restoreMenuId;
        restoreMenuId = null;
        container.post(() -> container.post(() -> restoreSessionMenu(sessionId)));
    }

    /** 卡片还在（所在日期没被折叠）就补回来，找不到就安静放弃 */
    private void restoreSessionMenu(String sessionId) {
        if (isFinishing() || isDestroyed() || sessionId == null) return;
        View more = moreById.get(sessionId);
        ReviewSession s = sessionById.get(sessionId);
        if (more == null || s == null) return;
        showSessionMenu(more, s);
    }

    /** 会话还在就补回来，已被删就安静放弃，别弹半截 */
    private void restoreDeleteDialog(String sessionId) {
        if (isFinishing() || isDestroyed() || sessionId == null) return;
        for (ReviewSession s : SessionStorage.loadAll(this)) {
            if (sessionId.equals(s.id)) {
                showDeleteConfirm(s);
                return;
            }
        }
    }

    private void loadData() {
        container.removeAllViews();
        stickyAnchors.clear();
        stickyTexts.clear();
        stickyPlainAnchors.clear();
        cardById.clear();
        moreById.clear();
        sessionById.clear();
        if (stickyBar != null) stickyBar.setVisibility(View.GONE);
        stickyPin = null;   // 列表重建，旧的日期头已经作废
        stickyAnchor = null;
        focusDayHeader = null;

        // 上一次留下的延迟建卡任务全部作废，免得往已经清空的容器里插卡
        deferredDayBuilds.clear();

        String currentBankId = QuestionStorage.getCurrentBankId(this);
        List<ReviewSession> list = new ArrayList<>();
        List<ReviewSession> active = new ArrayList<>();
        int rawCount = 0;
        int bankCount = 0;
        List<ReviewSession> all = SessionStorage.loadAll(this);
        dataVersion = SessionStorage.version();   // 记住这一版数据，onResume 时对得上就不重铺
        // 先按「查看本次记录」的目标把范围、展开态摆好，再走下面的过滤与分桶
        applyFocusSession(all);
        for (ReviewSession s : all) {
            rawCount++;
            boolean sameBank = s.bankId != null && s.bankId.equals(currentBankId);
            if (sameBank) bankCount++;
            if (!showAllBanks && !sameBank) continue;
            if (!matchesFilter(s)) continue;
            if (ReviewSession.STATUS_ACTIVE.equals(s.status)) active.add(s);
            else list.add(s);
        }
        java.util.Comparator<ReviewSession> byStartDesc = (a, b) -> Long.compare(b.startTime, a.startTime);
        Collections.sort(list, byStartDesc);
        Collections.sort(active, byStartDesc);

        // 筛选态才露出来的那一行：命中多少条、当前范围一共多少条
        updateFilterCount(list.size() + active.size(), showAllBanks ? rawCount : bankCount);

        if (list.isEmpty() && active.isEmpty()) {
            String emptyText;
            if (rawCount == 0) {
                emptyText = "暂无复习记录\n\n完成一次复习，或中途退出复习后，这里会留下足迹";
            } else if (!showAllBanks && bankCount == 0) {
                emptyText = "当前题库还没有复习记录\n\n点上面「全部题库」看其他题库的记录";
            } else {
                // 内容、状态、超时三个维度都可能是没结果的原因，别点名某一枚，说清怎么退出筛选
                emptyText = "没有符合条件的记录\n\n点一下亮着的胶囊，就能取消那一项筛选，或点上面的「清除」";
            }
            addEmptyState(emptyText);
            return;
        }

        LayoutInflater inflater = LayoutInflater.from(this);

        // 进行中的会话永远置顶，别让今天的记录把它压到看不见
        if (!active.isEmpty()) {
            View activeHeader = addTextHeader("进行中");
            stickyAnchors.add(activeHeader);
            stickyTexts.add("进行中");
            stickyPlainAnchors.add(activeHeader);
            for (ReviewSession s : active) createSessionCard(inflater, s, container);
        }

        // 按自然日分桶：折叠的那一组只建一行标题，卡片等点开再建，首屏不用把上百张卡都 inflate 出来
        Map<Long, List<ReviewSession>> byDay = new LinkedHashMap<>();
        for (ReviewSession s : list) {
            long day = SessionStorage.dayStart(s.startTime);
            List<ReviewSession> bucket = byDay.get(day);
            if (bucket == null) {
                bucket = new ArrayList<>();
                byDay.put(day, bucket);
            }
            bucket.add(s);
        }

        long today = SessionStorage.dayStart(System.currentTimeMillis());
        long oneDay = 24L * 60 * 60 * 1000;
        long expandFrom = today - (EXPAND_DAYS - 1) * oneDay;

        // 刚换筛选时，第一条命中的日期组有可能是默认折叠的老日期：临时展开它，
        // 不然页面看着像「筛了但没结果」。只强制这一次，用户随后手动收起不再覆盖
        String autoOpenDay = null;
        if (pendingAutoExpandFirst && hasAnyFilter() && !byDay.isEmpty()) {
            autoOpenDay = String.valueOf(byDay.keySet().iterator().next());
        }
        pendingAutoExpandFirst = false;

        for (Map.Entry<Long, List<ReviewSession>> entry : byDay.entrySet()) {
            long day = entry.getKey();
            List<ReviewSession> bucket = entry.getValue();
            if (bucket.isEmpty()) continue;
            String header = SessionStorage.formatDateHeader(bucket.get(0).startTime);
            String dayKey = String.valueOf(day);
            boolean recent = day >= expandFrom;
            // 最近 7 天默认展开（可手动收起），更早的默认折叠（可展开）
            boolean open = recent
                    ? !collapsedDays.contains(dayKey)
                    : expandedDays.contains(dayKey);
            if (dayKey.equals(autoOpenDay)) open = true;
            // 「查看本次记录」那条所在的日期一律展开、且当场建好，等它滚过去时已经是展开态
            boolean focusHere = day == focusDay;
            if (focusHere) open = true;
            // 今天这一组立即建（进来第一眼就看它），其余展开的日期排到首帧之后逐帧补
            boolean deferCards = open && day != today && !focusHere;
            // 更早的、默认折叠的日期组连标题行也一起延后：上百个标题行同样会挤在首帧里
            // （最近 7 天里被手动收起的那几天不延后，它们位置靠上、用户刚动过）
            boolean deferHeader = !open && !recent && !focusHere;
            addDayGroup(header, day, recent, bucket.size(), open, bucket, deferCards, deferHeader);
        }
        pumpDeferredDayBuilds();

        TextView footer = new TextView(this);
        // 窄屏单行收口：原来那句「更早的会自动清理」会把行折成两行，末行只剩「调整」两个字
        footer.setText("最多保留最近 " + SettingsActivity.getHistoryCap(this) + " 条记录 · 点此调整");
        // 强制单行 + 超宽省略：万一以后文案变长也只截尾，不再折出孤字
        footer.setSingleLine(true);
        footer.setEllipsize(android.text.TextUtils.TruncateAt.END);
        footer.setMaxWidth(Math.max(dp(160),
                getResources().getDisplayMetrics().widthPixels - dp(64)));
        footer.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                getResources().getDimension(R.dimen.text_size_caption));
        footer.setTextColor(getColor(R.color.text_hint));
        footer.setGravity(android.view.Gravity.CENTER);
        // 只给文字本身留一点内边距：整行原来是通栏大热区，占位高、点哪儿都算，
        // 现在按文字宽度收窄，纵向内边距也从 24dp 压到 8dp
        footer.setPadding(dp(12), dp(8), dp(12), dp(8));
        // 这行字就是上限的说明，顺手让它成为入口：点一下弹与设置页同一个滑杆，
        // 确定并清理后整页按新条数重铺（被删的那几条不该还挂在列表里）
        footer.setClickable(true);
        footer.setFocusable(true);
        TypedValue ripple = new TypedValue();
        if (getTheme().resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)) {
            footer.setBackgroundResource(ripple.resourceId);
        }
        footer.setOnClickListener(v -> historyCapController.show(this, this::loadData));
        LinearLayout.LayoutParams footerLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        footerLp.gravity = android.view.Gravity.CENTER_HORIZONTAL;
        footerLp.topMargin = dp(4);
        footerLp.bottomMargin = dp(8);
        container.addView(footer, footerLp);

        // 铺完后算一次吸顶条：刚进来时第一条日期头还完整可见，吸顶条应是隐藏的
        container.post(this::updateStickyHeader);
        // 「查看本次记录」进来：展开态已就位，滚到那一条（只滚一次，别抢用户之后的滚动）
        scrollToFocus();
    }

    /**
     * 「查看本次记录」的目标会话：把它的范围、日期组与卡片提前摆成展开态。
     * 只做一次；记录已被删除或清理时什么都不做，页面按常规逻辑铺。
     */
    private void applyFocusSession(List<ReviewSession> all) {
        if (focusSessionId == null || focusResolved) return;
        focusResolved = true;
        ReviewSession target = null;
        for (ReviewSession s : all) {
            if (focusSessionId.equals(s.id)) {
                target = s;
                break;
            }
        }
        if (target == null) {
            focusSessionId = null;
            return;
        }
        // 默认只看当前题库；这条属于别的题库时先把范围放开，否则它根本不会出现在列表里
        String currentBankId = QuestionStorage.getCurrentBankId(this);
        if (!showAllBanks && target.bankId != null && !target.bankId.equals(currentBankId)) {
            showAllBanks = true;
            styleFilterChips();
        }
        long day = SessionStorage.dayStart(target.startTime);
        long today = SessionStorage.dayStart(System.currentTimeMillis());
        long oneDay = 24L * 60 * 60 * 1000;
        boolean recent = day >= today - (EXPAND_DAYS - 1) * oneDay;
        String dayKey = String.valueOf(day);
        if (recent) collapsedDays.remove(dayKey); else expandedDays.add(dayKey);
        expandedSessions.add(focusSessionId);
        focusDay = day;
    }

    /** 把聚焦的那条会话滚到吸顶条下方，卡片整张露出来；放得下就把它所在的日期头也带上 */
    private void scrollToFocus() {
        if (focusSessionId == null || focusScrolled) return;
        focusScrolled = true;
        focusLastTop = -1;
        waitAndScrollToFocus(0);
    }

    /**
     * 等列表真的排完再滚：更早的日期组是逐帧补建的，补建之前量到的位置偏小，
     * 滚过去会停在上一组里。这里要求「没有待建组」且目标位置连续两帧不变，才落滚动。
     */
    private void waitAndScrollToFocus(final int attempt) {
        if (attempt > 240) return;   // 兜底：4 秒还没稳定就不滚了，别把用户卡在这儿
        final ScrollView sv = (ScrollView) scroll;
        sv.post(() -> {
            if (isFinishing() || isDestroyed()) return;
            View card = cardById.get(focusSessionId);
            if (card == null) card = focusDayHeader;   // 卡片还没建出来就先用日期头占位判断
            if (card == null) {
                sv.postOnAnimation(() -> waitAndScrollToFocus(attempt + 1));
                return;
            }
            int top = topInContainer(card);
            boolean settled = deferredDayBuilds.isEmpty() && top > 0 && top == focusLastTop;
            focusLastTop = top;
            if (!settled) {
                sv.postOnAnimation(() -> waitAndScrollToFocus(attempt + 1));
                return;
            }
            applyFocusScroll(card);
        });
    }

    private void applyFocusScroll(View target) {
        ScrollView sv = (ScrollView) scroll;
        View header = focusDayHeader;
        int bar = stickyBarHeight();
        int cardTop = topInContainer(target);
        int headTop = header == null ? cardTop : topInContainer(header);
        int viewH = sv.getHeight();
        // 日期头到卡片底这一段能不能整个塞进可视区：能就从头显示，不能就只保证卡片完整
        int need = cardTop + target.getHeight() - headTop;
        int y;
        if (viewH > 0 && need + bar + dp(8) <= viewH) {
            y = Math.max(0, headTop - bar);
        } else {
            y = Math.max(0, cardTop - bar);
        }
        stickyPin = null;    // 交给常规吸顶逻辑按真实位置判断，别钉错一天
        stickyPinY = -1;
        sv.scrollTo(0, y);
        updateStickyHeader();
    }

    /** 吸顶条高度：还没露出来时高度是 0，先按屏幕宽度量一次，别拿 0 当偏移 */
    private int stickyBarHeight() {
        if (stickyBar == null) return 0;
        if (stickyBar.getHeight() > 0) return stickyBar.getHeight();
        int w = scroll.getWidth() > 0 ? scroll.getWidth() : getResources().getDisplayMetrics().widthPixels;
        stickyBar.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int h = stickyBar.getMeasuredHeight();
        return h > 0 ? h : dp(28);
    }

    /** 空态文案：筛选没命中时也给一条出路，别只说「暂无」 */
    private void addEmptyState(String text) {
        TextView empty = new TextView(this);
        empty.setText(text);
        empty.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                getResources().getDimension(R.dimen.text_size_body));
        empty.setTextColor(getColor(R.color.text_hint));
        empty.setGravity(android.view.Gravity.CENTER);
        // 空态文案的上边距：手机上顶栏已经很高，64dp 会显得中间空一大片，收到 32dp
        int emptyTop = getResources().getConfiguration().screenWidthDp < 600 ? 32 : 64;
        empty.setPadding(dp(24), dp(emptyTop), dp(24), dp(24));
        container.addView(empty);
    }

    /** 当前筛选项是否命中这条会话：状态是整轮维度，结果与超时落到同一道题上取交集 */
    private boolean matchesFilter(ReviewSession s) {
        if (!ReviewSession.matchesStatusFilter(s.status, statusFilter)) return false;
        // 行级维度要求「同一道题」同时满足：这样卡片出现在筛选结果里，展开就一定有一行可指，
        // 不会出现「卡片在、却没有一行高亮」的别扭情况
        if (hasRowFilter()) return countRowMatches(s) > 0;
        return true;
    }

    /** 筛选条：结果维度五枚 + 状态维度两枚 + 「超时」（标红开关打开才出现）放横滑区；
     *  「全部题库」是范围开关，固定在行尾不参与横滑 */
    private void buildFilterChips() {
        LinearLayout row = findViewById(R.id.history_filter_row);
        LinearLayout fixed = findViewById(R.id.history_filter_fixed);
        if (row == null || fixed == null) return;
        for (int i = 0; i < FILTER_LABELS.length; i++) {
            final int index = i;
            TextView chip = new TextView(this);
            chip.setText(FILTER_LABELS[i]);
            chip.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                    getResources().getDimension(R.dimen.text_size_caption));
            chip.setGravity(android.view.Gravity.CENTER);
            chip.setPadding(dp(14), dp(9), dp(14), dp(9));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMarginEnd(dp(8));
            chip.setLayoutParams(lp);
            chip.setOnClickListener(v -> {
                // 再点一次当前这枚就回到「不限」，与状态胶囊的 toggle 手感一致
                filterIndex = filterIndex == index ? FILTER_ALL : index;
                styleFilterChips();
                reloadFromTop();
            });
            filterChips[i] = chip;
            row.addView(chip);
        }

        // 状态维度：两枚互斥，都灭 = 不限；点当前这枚即取消回「不限」
        for (int i = 0; i < STATUS_LABELS.length; i++) {
            final int value = i == 0 ? ReviewSession.STATUS_FILTER_DONE : ReviewSession.STATUS_FILTER_UNDONE;
            TextView chip = new TextView(this);
            chip.setText(STATUS_LABELS[i]);
            chip.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                    getResources().getDimension(R.dimen.text_size_caption));
            chip.setGravity(android.view.Gravity.CENTER);
            chip.setPadding(dp(14), dp(9), dp(14), dp(9));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            // 第一枚状态胶囊前面留出比普通间距稍宽一点的缝，和结果维度分出组
            lp.setMarginStart(i == 0 ? dp(6) : 0);
            lp.setMarginEnd(dp(8));
            chip.setLayoutParams(lp);
            chip.setOnClickListener(v -> {
                statusFilter = statusFilter == value ? ReviewSession.STATUS_FILTER_ANY : value;
                styleFilterChips();
                reloadFromTop();
            });
            statusChips[i] = chip;
            row.addView(chip);
        }

        // 超时维度：只在设置里「超长用时标红」打开时存在，单独一枚 toggle，可与结果/状态叠加
        if (longTimeMarkEnabled) {
            overtimeChip = new TextView(this);
            overtimeChip.setText("超时");
            overtimeChip.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                    getResources().getDimension(R.dimen.text_size_caption));
            overtimeChip.setGravity(android.view.Gravity.CENTER);
            overtimeChip.setPadding(dp(14), dp(9), dp(14), dp(9));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMarginEnd(dp(8));
            overtimeChip.setLayoutParams(lp);
            overtimeChip.setOnClickListener(v -> {
                overtimeFilter = !overtimeFilter;
                styleFilterChips();
                reloadFromTop();
            });
            row.addView(overtimeChip);
        }

        // 范围开关固定在行尾：横滑怎么滑都不动它，窄屏也一定看得见。
        // 前面立一条短竖线，和左边那片可滑的筛选分开，别看成同一组胶囊
        View bankDivider = new View(this);
        bankDivider.setBackgroundColor(getColor(R.color.divider));
        LinearLayout.LayoutParams dividerLp = new LinearLayout.LayoutParams(dp(1), dp(20));
        dividerLp.setMarginStart(dp(2));
        dividerLp.setMarginEnd(dp(10));
        fixed.addView(bankDivider, dividerLp);

        bankChip = new TextView(this);
        bankChip.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                getResources().getDimension(R.dimen.text_size_caption));
        bankChip.setGravity(android.view.Gravity.CENTER);
        bankChip.setPadding(dp(14), dp(9), dp(14), dp(9));
        LinearLayout.LayoutParams bankLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bankChip.setLayoutParams(bankLp);
        bankChip.setOnClickListener(v -> {
            showAllBanks = !showAllBanks;
            styleFilterChips();
            reloadFromTop();
        });
        fixed.addView(bankChip);
        row.post(this::updateFilterFade);
    }

    private void styleFilterChips() {
        for (int i = 0; i < filterChips.length; i++) {
            TextView chip = filterChips[i];
            if (chip == null) continue;
            boolean on = i == filterIndex;
            chip.setBackgroundResource(on ? R.drawable.bg_chip_on : R.drawable.bg_chip_off);
            chip.setTextColor(on ? getColor(R.color.white) : getColor(R.color.text_secondary));
        }
        for (int i = 0; i < statusChips.length; i++) {
            TextView chip = statusChips[i];
            if (chip == null) continue;
            int value = i == 0 ? ReviewSession.STATUS_FILTER_DONE : ReviewSession.STATUS_FILTER_UNDONE;
            boolean on = statusFilter == value;
            chip.setBackgroundResource(on ? R.drawable.bg_chip_on : R.drawable.bg_chip_off);
            chip.setTextColor(on ? getColor(R.color.white) : getColor(R.color.text_secondary));
        }
        if (overtimeChip != null) {
            overtimeChip.setBackgroundResource(overtimeFilter ? R.drawable.bg_chip_on : R.drawable.bg_chip_off);
            overtimeChip.setTextColor(overtimeFilter ? getColor(R.color.white) : getColor(R.color.text_secondary));
        }
        if (bankChip != null) {
            // 文案固定「全部题库」：点亮 = 正在显示全部题库，熄灭 = 只看当前题库
            bankChip.setText("全部题库");
            bankChip.setBackgroundResource(showAllBanks ? R.drawable.bg_chip_on : R.drawable.bg_chip_off);
            bankChip.setTextColor(showAllBanks ? getColor(R.color.white) : getColor(R.color.text_secondary));
        }
    }

    /** 整排胶囊重建：「超时」这枚的存亡跟着设置走，回来时可能要加或减一枚 */
    private void rebuildFilterChips() {
        LinearLayout row = findViewById(R.id.history_filter_row);
        LinearLayout fixed = findViewById(R.id.history_filter_fixed);
        if (row == null || fixed == null) return;
        row.removeAllViews();
        fixed.removeAllViews();
        java.util.Arrays.fill(filterChips, null);
        java.util.Arrays.fill(statusChips, null);
        overtimeChip = null;
        bankChip = null;
        buildFilterChips();
        styleFilterChips();
    }

    /** 横滑区两侧渐隐：右边还有胶囊没露出来就显示右缘，滑过之后左边那枚被切开的用左缘收掉 */
    private void updateFilterFade() {
        HorizontalScrollView sv = findViewById(R.id.history_filter_scroll);
        View fadeLeft = findViewById(R.id.history_filter_fade_left);
        if (sv == null || sv.getChildCount() == 0) {
            if (filterFade != null) filterFade.setVisibility(View.GONE);
            if (fadeLeft != null) fadeLeft.setVisibility(View.GONE);
            return;
        }
        int max = Math.max(0, sv.getChildAt(0).getWidth() - sv.getWidth());
        int x = sv.getScrollX();
        boolean more = max > dp(4) && x < max - dp(4);
        if (filterFade != null) filterFade.setVisibility(more ? View.VISIBLE : View.GONE);
        if (fadeLeft != null) fadeLeft.setVisibility(x > dp(4) ? View.VISIBLE : View.GONE);
    }

    /** 是否压着筛选：结果、状态、超时任一不是默认值 */
    private boolean hasAnyFilter() {
        return filterIndex != FILTER_ALL
                || statusFilter != ReviewSession.STATUS_FILTER_ANY
                || (overtimeFilter && longTimeMarkEnabled);
    }

    /** 有没有能落到单题上的维度：状态是整轮维度的，不参与行标记 */
    private boolean hasRowFilter() {
        return filterIndex != FILTER_ALL || (overtimeFilter && longTimeMarkEnabled);
    }

    /** 这一行是不是当前筛选想看的那类题：行级维度全部满足才算命中 */
    private boolean rowMatches(ReviewSession.Item it) {
        if (it == null) return false;
        switch (filterIndex) {
            case 1:
                if (!ReviewSession.RESULT_FORGET.equals(it.result)) return false;
                break;
            case 2:
                if (!ReviewSession.RESULT_VAGUE.equals(it.result)) return false;
                break;
            case 3:
                if (!ReviewSession.RESULT_SKIP.equals(it.result)) return false;
                break;
            case 4:
                if (it.redo || it.result != null) return false;
                break;
            default:
                break;
        }
        if (overtimeFilter && longTimeMarkEnabled
                && !LongTimeMark.isOver(it.dwellMs, longTimeMarkEnabled, longTimeThresholdMs)) {
            return false;
        }
        return true;
    }

    /** 这一轮里有多少道题命中当前的行级筛选（给卡片标题用） */
    private int countRowMatches(ReviewSession s) {
        if (s == null || s.items == null || !hasRowFilter()) return 0;
        int n = 0;
        for (ReviewSession.Item it : s.items) if (rowMatches(it)) n++;
        return n;
    }

    /** 命中行的浅底：只在筛选态用，未筛选时行保持布局里原来的可点背景 */
    private android.graphics.drawable.Drawable hitRowBackground() {
        GradientDrawable solid = new GradientDrawable();
        solid.setColor(getColor(R.color.history_hit_bg));
        // 不描圆角：相邻命中行连成一条连续的浅色带，比一行一个圆角块干净
        solid.setCornerRadius(0);
        return new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x1F000000), solid, null);
    }

    /** 计数行：没压筛选就整行收起，不白占高度 */
    private void updateFilterCount(int hits, int scopeTotal) {
        if (filterCountBar == null) return;
        boolean filtering = hasAnyFilter();
        filterCountBar.setVisibility(filtering ? View.VISIBLE : View.GONE);
        if (!filtering || filterCountText == null) return;
        filterCountText.setText("命中 " + hits + " 条 · "
                + (showAllBanks ? "全部题库" : "本题库") + "共 " + scopeTotal + " 条");
    }

    /** 「清除」：三枚一起回到默认，回顶部重铺 */
    private void clearAllFilters() {
        filterIndex = FILTER_ALL;
        statusFilter = ReviewSession.STATUS_FILTER_ANY;
        overtimeFilter = false;
        styleFilterChips();
        reloadFromTop();
    }

    /** 换筛选后回到顶部，否则还停在原来的滚动位置会看着像是没生效 */
    private void reloadFromTop() {
        // 换完筛选第一件事是让命中记录露出来：第一个命中组可能是折叠着的老日期
        pendingAutoExpandFirst = true;
        loadData();
        scroll.scrollTo(0, 0);
        container.post(this::updateStickyHeader);
        container.post(this::updateFilterFade);
    }

    /** 删除后的撤销条：显示 8 秒，过期自动收起 */
    private void showUndoBar(ReviewSession s) {
        if (undoBar == null || s == null) return;
        undoSession = s;
        undoText.setText("已删除 " + SessionStorage.formatTime(s.startTime) + " 的记录");
        undoBar.setVisibility(View.VISIBLE);
        undoBar.removeCallbacks(hideUndoRunnable);
        undoBar.postDelayed(hideUndoRunnable, UNDO_WINDOW_MS);
    }

    private void clearUndo() {
        undoSession = null;
        if (undoBar != null) {
            undoBar.removeCallbacks(hideUndoRunnable);
            undoBar.setVisibility(View.GONE);
        }
    }

    /** 撤销删除：把整条会话原样写回（文件名按字段重算，还是原来那个名字） */
    private void undoDelete() {
        ReviewSession s = undoSession;
        if (s == null) return;
        clearUndo();
        SessionStorage.save(this, s);
        SessionStorage.flush(this);   // 恢复要立刻看得见，等写盘落地再铺列表
        loadData();
        Toast.makeText(this, "记录已恢复", Toast.LENGTH_SHORT).show();
    }

    /**
     * 吸顶日期条：取「已经完全滚出屏幕的最靠下那个日期头」的文案。
     * 没有这样的头（例如停在最顶上、或空态）就隐藏，避免和列表里真实的日期头重复。
     * 箭头跟着这一天是展开还是收起，也提示这一条是可以点的。
     */
    private void updateStickyHeader() {
        if (stickyBar == null || stickyAnchors.isEmpty()) {
            if (stickyBar != null) stickyBar.setVisibility(View.GONE);
            stickyAnchor = null;
            return;
        }
        // 刚点过吸顶条：先钉在那一天，别因为内容收起来就换成别的日期
        if (stickyPin != null) {
            int i = stickyAnchors.indexOf(stickyPin);
            if (i >= 0) {
                showSticky(stickyPin, stickyTexts.get(i));
                return;
            }
            stickyPin = null;
        }
        int scrollY = scroll.getScrollY();
        // 吸顶条比日期头矮：日期头顶进吸顶条盖住的那一段，这一行其实已经看不见了。
        // 若等它整个滚出去再切，这期间屏幕顶上会少一个日期（那天像凭空消失）。
        int stickyH = stickyBar.getHeight() > 0 ? stickyBar.getHeight() : dp(28);
        String text = null;
        View anchor = null;
        for (int i = 0; i < stickyAnchors.size(); i++) {
            View a = stickyAnchors.get(i);
            int top = topInContainer(a);
            if (scrollY > 0 && top < scrollY + stickyH) {
                text = stickyTexts.get(i);
                anchor = a;
            } else {
                break;
            }
        }
        if (text == null) {
            stickyAnchor = null;
            stickyBar.setVisibility(View.GONE);
            return;
        }
        showSticky(anchor, text);
    }

    /** 显示吸顶条：文案 + 这一天的收展箭头 */
    private void showSticky(View anchor, String text) {
        stickyHeader.setText(text);
        stickyAnchor = anchor;
        if (stickyPlainAnchors.contains(anchor)) {
            // 「进行中」这类分节标题没有收展态：箭头留白但不可见，文字跟日期头同一列；点一下只是滚回它自己的位置
            stickyChevron.setVisibility(View.INVISIBLE);
            stickyBar.setVisibility(View.VISIBLE);
            return;
        }
        stickyChevron.setVisibility(View.VISIBLE);
        boolean open = isAnchorOpen(anchor);
        stickyChevron.setRotation(open ? 90f : 0f);
        stickyChevron.setAlpha(open ? 1f : 0.6f);
        stickyBar.setVisibility(View.VISIBLE);
    }

    /** 日期头对应的那组卡片当前是否展开：日期头把 body 存在自己的 tag 里 */
    private boolean isAnchorOpen(View anchor) {
        Object tag = anchor == null ? null : anchor.getTag();
        return tag instanceof View && ((View) tag).getVisibility() == View.VISIBLE;
    }

    /** 某个 View 相对 container 顶端的偏移（折叠组里的日期头不是 container 的直接子 View） */
    private int topInContainer(View v) {
        int top = 0;
        View cur = v;
        while (cur != null && cur != container) {
            top += cur.getTop();
            android.view.ViewParent parent = cur.getParent();
            cur = parent instanceof View ? (View) parent : null;
        }
        return top;
    }

    /**
     * 一天的日期头 + 当天卡片。两种日期共用同一套可点行，只是默认状态不同：
     * 最近 7 天默认展开（收起后行尾补「· N 条」），更早的默认折叠、一直带条数。
     * 卡片在这一天第一次展开时才建，收起再展开直接复用。
     */
    private void addDayGroup(String header, long day, boolean recent, int count,
                             boolean open, List<ReviewSession> sessions,
                             boolean deferCards, boolean deferHeader) {
        LinearLayout holder = new LinearLayout(this);
        holder.setOrientation(LinearLayout.VERTICAL);
        // 先把位置占住：日期顺序、footer 的位置都不受影响，即使里面还没建内容
        container.addView(holder);
        if (deferHeader) {
            // 更早的折叠日期组：连标题行也排到首帧之后，首帧只负责最近 7 天和「进行中」
            deferredDayBuilds.add(() ->
                    buildDayGroupInto(holder, header, day, recent, count, open, sessions, deferCards));
            return;
        }
        buildDayGroupInto(holder, header, day, recent, count, open, sessions, deferCards);
    }

    /** 把一天的标题行（以及需要立即建的卡片）挂到已经占好位的 holder 上 */
    private void buildDayGroupInto(LinearLayout holder, String header, long day, boolean recent,
                                   int count, boolean open, List<ReviewSession> sessions,
                                   boolean deferCards) {
        String dayKey = String.valueOf(day);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(android.view.Gravity.CENTER_VERTICAL);
        head.setPadding(dp(16), 0, 0, 0);   // 日期头的箭头和卡片里的箭头对齐同一竖线
        head.setBackgroundResource(rippleBackground());

        // 箭头在日期前面，和卡片标题行的箭头位置保持一致
        ImageView chevron = new ImageView(this);
        chevron.setImageResource(R.drawable.ic_chevron_right);
        chevron.setRotation(open ? 90f : 0f);
        chevron.setAlpha(open ? 1f : 0.6f);
        LinearLayout.LayoutParams chevronLp = new LinearLayout.LayoutParams(dp(16), dp(16));
        chevronLp.rightMargin = dp(6);
        head.addView(chevron, chevronLp);

        TextView label = new TextView(this);
        label.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                getResources().getDimension(R.dimen.text_size_body));
        label.setTextColor(getColor(R.color.text_hint));
        head.addView(label, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (day == focusDay) focusDayHeader = head;   // 「查看本次记录」的滚动锚点

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setVisibility(open ? View.VISIBLE : View.GONE);
        head.setTag(body);   // 吸顶条靠它判断这一天是展开还是收起

        // 最近 7 天展开时不写条数（原来的观感），收起后才补上，方便知道里面还有多少；更早的一直带条数
        final boolean[] isOpen = {open};
        Runnable refreshLabel = () -> label.setText(
                (recent && isOpen[0]) ? header : header + " · " + count + " 条");
        refreshLabel.run();

        LayoutInflater inflater = LayoutInflater.from(this);
        final boolean[] built = {false};
        Runnable build = () -> {
            if (built[0]) return;
            built[0] = true;
            for (ReviewSession s : sessions) createSessionCard(inflater, s, body);
            // 日期头底下第一条记录别离得太远：首卡上边距压到 4dp
            if (body.getChildCount() > 0) {
                View first = body.getChildAt(0);
                ViewGroup.LayoutParams lp = first.getLayoutParams();
                if (lp instanceof LinearLayout.LayoutParams) {
                    ((LinearLayout.LayoutParams) lp).topMargin = dp(4);
                    first.setLayoutParams(lp);
                }
            }
        };
        if (open) {
            if (deferCards) {
                // 首帧先不要它：只把「展开后要建卡」这件事排进队列，等首帧画完再逐帧补
                deferredDayBuilds.add(build);
            } else {
                build.run();
            }
        }

        head.setOnClickListener(v -> {
            boolean expand = body.getVisibility() != View.VISIBLE;
            if (expand) build.run();
            body.setVisibility(expand ? View.VISIBLE : View.GONE);
            chevron.setRotation(expand ? 90f : 0f);
            chevron.setAlpha(expand ? 1f : 0.6f);
            isOpen[0] = expand;
            if (recent) {
                if (expand) collapsedDays.remove(dayKey); else collapsedDays.add(dayKey);
            } else {
                if (expand) expandedDays.add(dayKey); else expandedDays.remove(dayKey);
            }
            refreshLabel.run();
            container.post(this::updateStickyHeader);
        });

        holder.addView(head, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(40)));
        holder.addView(body);
        // 日期头参与吸顶
        stickyAnchors.add(head);
        stickyTexts.add(header);
    }

    /**
     * 分帧补建：首帧只负责今天那一组，其余排在队列里逐帧补上，不一口气占满主线程。
     * 每帧给一个时间预算：折叠组的标题行很轻，一帧能连建好几个；展开组的卡片重，
     * 建完一天就已超预算，自然回到「一天一帧」。
     */
    private void pumpDeferredDayBuilds() {
        if (deferredDayBuilds.isEmpty()) {
            container.post(this::updateStickyHeader);
            return;
        }
        container.postOnAnimation(() -> {
            if (isFinishing() || isDestroyed()) return;
            long deadline = System.nanoTime() + 4_000_000L;   // 每帧最多花 4ms 建组
            while (!deferredDayBuilds.isEmpty()) {
                deferredDayBuilds.remove(0).run();
                if (System.nanoTime() >= deadline) break;
            }
            container.post(this::updateStickyHeader);
            pumpDeferredDayBuilds();
        });
    }

    /** 分节标题（例如「进行中」）：跟日期头一样参与吸顶，但没有收展箭头 */
    private TextView addTextHeader(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                getResources().getDimension(R.dimen.text_size_body));
        tv.setTextColor(getColor(R.color.text_hint));
        tv.setPadding(0, dp(18), 0, dp(6));
        container.addView(tv);
        return tv;
    }

    /** 可点击行的按下反馈底（跟列表页一致） */
    private int rippleBackground() {
        TypedValue out = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, out, true);
        return out.resourceId;
    }

    private View createSessionCard(LayoutInflater inflater, ReviewSession s, LinearLayout parent) {
        View card = inflater.inflate(R.layout.item_session, parent, false);

        TextView title = card.findViewById(R.id.tv_session_title);
        TextView stats = card.findViewById(R.id.tv_session_stats);
        TextView bank = card.findViewById(R.id.tv_session_bank);
        ImageView chevron = card.findViewById(R.id.iv_session_chevron);
        ImageView more = card.findViewById(R.id.iv_session_more);
        TextView continueBtn = card.findViewById(R.id.tv_session_continue);
        LinearLayout questions = card.findViewById(R.id.session_questions);

        int total = s.originalTotal();
        String statusText;
        if (ReviewSession.STATUS_FINISHED.equals(s.status)) {
            statusText = "已完成";
        } else if (ReviewSession.STATUS_ACTIVE.equals(s.status)) {
            statusText = "未完成 · 可继续";
        } else {
            statusText = "未完成";
        }

        String baseTitle = timeRangeText(s) + " · " + total + " 题 · " + statusText;
        title.setText(baseTitle);
        // 筛选压着行级维度时，标题第二行尾巴补一句「命中 N 题」，免得展开后还要自己数
        String statsLine = statsText(s);
        int rowHits = countRowMatches(s);
        if (rowHits > 0) statsLine += " · 命中 " + rowHits + " 题";
        stats.setText(statsLine);
        boolean crossDay = s.endTime > 0 && !SessionStorage.isSameDay(s.startTime, s.endTime);
        bank.setText(thirdLineText(s, crossDay));

        boolean open = expandedSessions.contains(s.id);
        if (open) {
            fillQuestionRows(questions, s);
            questions.setVisibility(View.VISIBLE);
            chevron.setRotation(90f);
        } else {
            questions.setVisibility(View.GONE);
            chevron.setRotation(0f);
        }
        card.setOnClickListener(v -> {
            boolean expand = questions.getVisibility() != View.VISIBLE;
            if (expand && questions.getChildCount() == 0) fillQuestionRows(questions, s);
            questions.setVisibility(expand ? View.VISIBLE : View.GONE);
            chevron.setRotation(expand ? 90f : 0f);
            if (expand) expandedSessions.add(s.id); else expandedSessions.remove(s.id);
        });

        card.setOnLongClickListener(v -> {
            showDeleteConfirm(s);
            return true;
        });

        // 进行中的会话给一个显眼的「继续复习」，不用先去主页找入口
        boolean isActive = ReviewSession.STATUS_ACTIVE.equals(s.status);
        if (isActive) {
            boolean sameBank = s.bankId != null && s.bankId.equals(QuestionStorage.getCurrentBankId(this));
            continueBtn.setVisibility(View.VISIBLE);
            continueBtn.setOnClickListener(v -> {
                if (!sameBank) {
                    Toast.makeText(this,
                            "这条记录属于题库「" + s.bankName + "」，请先切换题库再继续",
                            Toast.LENGTH_SHORT).show();
                    return;
                }
                startActivity(new Intent(this, ReviewActivity.class));
            });
        } else {
            continueBtn.setVisibility(View.GONE);
        }

        // 右上角 ⋯：可见的删除入口，顺带把「展开/收起」也放进来
        if (more != null) {
            more.setOnClickListener(v -> showSessionMenu(more, s));
        }

        cardById.put(s.id, card);
        if (more != null) moreById.put(s.id, more);
        sessionById.put(s.id, s);
        parent.addView(card);
        return card;
    }

    /** 卡片右上角 ⋯ 菜单：查看/收起题目 + 删除这条记录 */
    private void showSessionMenu(View more, ReviewSession s) {
        if (isFinishing() || isDestroyed()) return;
        final View card = cardById.get(s.id);
        boolean expanded = expandedSessions.contains(s.id);
        String[] labels = {expanded ? "收起题目" : "查看题目", "删除这条记录"};
        final PopupWindow popup = OptionMenuPopup.show(this, more, labels, -1, null, 140, 1, index -> {
            if (index == 0) {
                if (card != null) card.performClick();
            } else {
                showDeleteConfirm(s);
            }
        });
        sessionMenu = popup;
        sessionMenuId = s.id;
        popup.setOnDismissListener(() -> {
            if (sessionMenu == popup) sessionMenu = null;
            if (s.id.equals(sessionMenuId)) sessionMenuId = null;
        });
    }

    /** 起止落在同一分钟时只显示一次，避免写成「22:33 - 22:33」 */
    private String timeRangeText(ReviewSession s) {
        String start = SessionStorage.formatTime(s.startTime);
        if (s.endTime <= 0) return start;
        String end = SessionStorage.formatTime(s.endTime);
        return end.equals(start) ? start : start + " - " + end;
    }

    /** 结果分布：把没答的也算进总数，别让几个数字加起来对不上题量 */
    private String statsText(ReviewSession s) {
        int know = s.countOfResult(ReviewSession.RESULT_KNOW);
        int vague = s.countOfResult(ReviewSession.RESULT_VAGUE);
        int forget = s.countOfResult(ReviewSession.RESULT_FORGET);
        int skip = s.skippedCount();
        int excluded = s.countOfResult(ReviewSession.RESULT_EXCLUDED);
        int unanswered = countUnanswered(s);
        StringBuilder sb = new StringBuilder();
        sb.append("记得 ").append(know)
                .append(" · 模糊 ").append(vague)
                .append(" · 不会 ").append(forget);
        if (skip > 0) sb.append(" · 跳过 ").append(skip);
        if (excluded > 0) sb.append(" · 斩题 ").append(excluded);
        if (unanswered > 0) sb.append(" · 未答 ").append(unanswered);
        return sb.toString();
    }

    /** 未答 = 原题里还没落结果的（重做副本不计入题量） */
    private int countUnanswered(ReviewSession s) {
        int n = 0;
        for (ReviewSession.Item it : s.items) {
            if (it.redo) continue;
            if (it.result == null) n++;
        }
        return n;
    }

    /** 第三行：用时 / 平均 / 题库；没计时就说「未计时」，别用「—」和 00:00 混 */
    private String thirdLineText(ReviewSession s, boolean crossDay) {        StringBuilder sb = new StringBuilder();
        if (s.totalElapsedMs > 0) {
            sb.append("用时 ").append(SessionStorage.formatDuration(s.totalElapsedMs));
            int answered = s.answeredCount();
            if (answered > 0) {
                sb.append(" · 平均 ")
                        .append(SessionStorage.formatDuration(s.totalElapsedMs / answered))
                        .append("/题");
            }
        } else {
            sb.append("未计时");
        }
        sb.append(" · 题库：").append(s.bankName);
        if (crossDay) sb.append(" · 跨日复习");
        return sb.toString();
    }

    /** 删除确认：记下所属会话，弹窗自己关掉时状态一并清空 */
    private void showDeleteConfirm(ReviewSession s) {
        Dialog dialog = AppDialog.confirm(this, "删除这条记录", "只删除复习足迹，不会删除题目。", "删除", true, () -> {
            SessionStorage.remove(this, s.id);
            loadData();
            showUndoBar(s);
        });
        deleteDialog = dialog;
        deleteSessionId = s.id;
        dialog.setOnDismissListener(d -> {
            if (deleteDialog == d) {
                deleteDialog = null;
                deleteSessionId = null;
            }
        });
    }

    private void fillQuestionRows(LinearLayout parent, ReviewSession s) {
        String currentBankId = QuestionStorage.getCurrentBankId(this);
        boolean sameBank = s.bankId != null && s.bankId.equals(currentBankId);
        LayoutInflater inflater = LayoutInflater.from(this);

        for (int i = 0; i < s.items.size(); i++) {
            ReviewSession.Item it = s.items.get(i);
            if (i > 0) addRowDivider(parent);

            View row = inflater.inflate(R.layout.item_history_row, parent, false);
            TextView seq = row.findViewById(R.id.tv_row_seq);
            TextView pill = row.findViewById(R.id.tv_row_pill);
            TextView content = row.findViewById(R.id.tv_row_content);
            TextView time = row.findViewById(R.id.tv_row_time);

            seq.setText((i + 1) + ".");
            pill.setText(pillLabel(it));
            stylePill(pill, it.result);

            String text = SessionStorage.snapshot(it.contentSnapshot);
            if (it.hadImages) text += "（含图片）";
            content.setText(text);
            time.setText(it.dwellMs > 0 ? SessionStorage.formatDuration(it.dwellMs) : "");
            // 没计时就整块收起来：GONE 连 8dp 外边距一起消失，题干左缘回到原来的位置
            time.setVisibility(it.dwellMs > 0 ? View.VISIBLE : View.GONE);
            // 单题用时超过阈值同样标红（危险红）；正常与关闭时都用原来的灰色，避免行与行颜色不统一
            time.setTextColor(getColor(
                    LongTimeMark.isOver(it.dwellMs, longTimeMarkEnabled, longTimeThresholdMs)
                            ? R.color.state_danger_text : R.color.text_hint));
            // 命中当前行级筛选的题给一层浅底，展开后一眼看到是哪几道；没筛选就保持原样
            if (hasRowFilter() && rowMatches(it)) row.setBackground(hitRowBackground());

            final String qid = it.questionId;
            row.setOnClickListener(v -> {
                if (!sameBank) {
                    Toast.makeText(this,
                            "该题属于其他题库「" + s.bankName + "」，请先切换题库再查看",
                            Toast.LENGTH_SHORT).show();
                    return;
                }
                Question q = QuestionStorage.findById(this, qid);
                if (q == null) {
                    Toast.makeText(this, "该题已被删除，仅保留记录", Toast.LENGTH_SHORT).show();
                    return;
                }
                Intent intent = new Intent(this, QuestionDetailActivity.class);
                intent.putExtra("qid", qid);
                startActivity(intent);
            });

            parent.addView(row);
        }
    }

    /** 题目行之间的细分隔线，最后一行不带 */
    private void addRowDivider(LinearLayout parent) {
        View line = new View(this);
        line.setBackgroundColor(getColor(R.color.divider));
        parent.addView(line, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1) / 2)));
    }

    /** 结果小标的文字（不带方括号，颜色由底和字共同承担语义） */
    private String pillLabel(ReviewSession.Item it) {
        if (it.result == null) return "未答";
        switch (it.result) {
            case ReviewSession.RESULT_KNOW: return "记得";
            case ReviewSession.RESULT_VAGUE: return "模糊";
            case ReviewSession.RESULT_FORGET: return "不会";
            case ReviewSession.RESULT_SKIP: return "跳过";
            case ReviewSession.RESULT_EXCLUDED: return "斩题";
            default: return "未答";
        }
    }

    /** 小标的底色与文字色：统一走 ResultPillStyle（与作答历史、复习页「上次」同源） */
    private void stylePill(TextView tv, String result) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(getColor(ResultPillStyle.bgRes(result)));
        shape.setCornerRadius(dp(ResultPillStyle.RADIUS_DP));
        tv.setBackground(shape);
        tv.setTextColor(getColor(ResultPillStyle.fgRes(result)));
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}
