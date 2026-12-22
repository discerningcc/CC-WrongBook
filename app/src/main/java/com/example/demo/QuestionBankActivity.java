package com.example.demo;

import android.app.Dialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.HapticFeedbackConstants;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.SearchView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.activity.OnBackPressedCallback;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.StaggeredGridLayoutManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public class QuestionBankActivity extends AppCompatActivity {

    // 类别胶囊：全部 / 待复习 / 已斩 / 收藏。每项三态：未选 / 包含 / 排除，单击包含、长按排除
    private static final int CAT_ALL = 0;
    private static final int CAT_DUE = 1;
    private static final int CAT_EXCLUDED = 2;
    private static final int CAT_FAVORITE = 3;

    private static final String[] CAT_LABELS = {"全部", "待复习", "已斩", "收藏"};

    /**
     * 外部入口用：进入页面时替用户按下某一枚类别胶囊（目前只有主页「待复习 N 道」用）。
     * 只在首次创建时生效，旋转重建沿用已存的筛选状态。
     */
    public static final String EXTRA_PRESET_CAT = "preset_cat";
    /** 预选「待复习」 */
    public static final int PRESET_CAT_DUE = CAT_DUE;

    private static final String[] LEVEL_LABELS = {"S", "A", "B", "C", "D", "E"};
    private static final long SEARCH_DEBOUNCE_MS = 250;
    private static final String STATE_CAT = "list_cat_states";
    private static final String STATE_LEVEL_STATE = "list_level_state";
    private static final String STATE_KEYWORD = "list_keyword";
    private static final String STATE_SORT = "list_sort";
    private static final String STATE_SORT_MENU = "list_sort_menu_open";
    private static final String STATE_ITEM_MENU = "list_item_menu_qid";
    private static final String STATE_ACTION_QID = "list_action_qid";
    private static final String STATE_ACTION_KIND = "list_action_kind";
    private static final String STATE_MULTI = "list_multi_mode";
    private static final String STATE_MULTI_IDS = "list_multi_ids";
    private static final String STATE_BATCH_KIND = "list_batch_kind";
    private static final String STATE_EXACT_ONLY = "list_exact_only";
    /** 精确命中少于这个数才补相近结果：精确已经够多时别把列表搅浑 */
    private static final int FUZZY_TRIGGER = 20;

    private RecyclerView recyclerView;
    private SearchView searchView;
    /** 搜索框左侧放大镜：兼作模糊搜索开关，状态写进 settings，默认开 */
    private android.widget.ImageButton btnFuzzyToggle;
    private boolean fuzzyEnabled = true;
    private TextView tvStats;
    private TextView tvEmpty;
    private TextView tvSortLabel;
    private LinearLayout searchTipRow;
    private TextView tvSearchTip;
    private TextView btnExactOnly;
    /** 只看精确：相近匹配补位后用户可切掉，只在本次页面里有效 */
    private boolean exactOnly;
    private int exactHits;
    private int fuzzyHits;
    /** 拼音首字母缓存：key 是「题干+答案+ID」原文，reload 时整体清掉 */
    private final java.util.Map<String, String> pinyinCache = new java.util.HashMap<>();
    private android.icu.text.Transliterator hanLatin;
    /** 当前展开的排序菜单；null 表示未展开 */
    private PopupWindow sortMenu;
    /** 当前展开的卡片长按菜单；null 表示未展开 */
    private PopupWindow itemMenu;
    /** 卡片菜单对应的题目 id；菜单展开期间有效 */
    private String itemMenuQid;
    /** 卡片动作确认弹窗打开期间置忙，避免连点叠弹 */
    private boolean actionBusy;
    /** 打开中的确认弹窗对应题目与动作类型；无弹窗时 actionQid 为 null */
    private String actionQid;
    private int actionKind = -1;
    /** 当前确认弹窗实例：旋转/离开页面前主动收掉，避免窗口泄漏与重弹叠层 */
    private Dialog currentActionDialog;
    /** 旋转重建后要重弹的卡片菜单 / 确认弹窗（仅配置变更时置位） */
    private String restoreItemMenuQid;
    private String restoreActionQid;
    private int restoreActionKind = -1;
    /** 旋转重建后是否要重弹排序菜单（仅配置变更时置位） */
    private boolean sortMenuOpenForRestore;
    private Adapter adapter;

    // ==================== 多选态 ====================

    private LinearLayout multiBar;
    private TextView btnMultiCancel;
    private TextView btnMultiSelectAll;
    private TextView tvMultiCount;
    private TextView btnMultiExclude;
    private TextView btnMultiRestore;
    private TextView btnMultiFavorite;
    private TextView btnMultiDelete;
    /** 底部条收藏按钮当前代表的方向（收藏 / 取消收藏），随选中集合实时重算 */
    private int favoriteKindShown = QuestionActions.BATCH_FAVORITE;
    /** 是否处于多选态；长按菜单「多选」进入，返回键或「取消」退出 */
    private boolean multiMode;
    /** 上一次刷新时多选态开关值：用于识别「刚退出」并重绑卡片，把勾选圈收回去 */
    private boolean multiUiApplied;
    /** 已勾选的题目 id；用 id 而不用对象，重载/旋转后仍能对上 */
    private final java.util.Set<String> selectedIds = new java.util.LinkedHashSet<>();
    /** 打开中的批量确认弹窗动作类型；无弹窗时 -1 */
    private int batchKindOpen = -1;
    private Dialog currentBatchDialog;
    /** 旋转重建后要重弹的批量确认弹窗类型（仅配置变更时置位） */
    private int restoreBatchKind = -1;

    /** 题库全量（最新添加在前） */
    private final List<Question> allQuestions = new ArrayList<>();
    /** 当前实际展示的集合（筛选 + 搜索之后） */
    private final List<Question> shown = new ArrayList<>();

    private final TextView[] chips = new TextView[CAT_LABELS.length];
    /** 各类别胶囊的三态：0 未选、1 包含、2 排除；全 0 表示「全部」 */
    private int[] catStates = new int[CAT_LABELS.length];

    /** 等级筛选三态：{-1..5 的等级或 -1, 是否排除} */
    private final TextView[] levelChips = new TextView[LEVEL_LABELS.length + 1];
    private int[] levelState = ListFilter.emptyLevelState();

    /** 当前排序选项，见 {@link QuestionSort} */
    private int sortOption = QuestionSort.ADDED_DESC;

    /** 搜索关键词的拆分结果（小写），空表示没有搜索 */
    private final List<String> tokens = new ArrayList<>();
    /** 搜索框里的原始文本（用于旋转重建后回填） */
    private String keywordText = "";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private Runnable pendingSearch;

    /** 网格列数：宽屏（横屏平板）3 列，窄屏 2 列 */
    private int spanCount = 2;
    /** 网格内图片应加载的目标宽度（px），传给 ImageLoader 网格缩略图 */
    private int colImgPx = 600;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_question_bank);
        UiInsets.apply(this);
        UiInsets.leftAlignOnNarrow(findViewById(R.id.tv_bank_title));

        recyclerView = findViewById(R.id.recyclerView);
        searchView = findViewById(R.id.search_view);
        btnFuzzyToggle = findViewById(R.id.btn_fuzzy_toggle);
        fuzzyEnabled = QuestionStorage.isFuzzySearchEnabled(this);
        applyFuzzyUi();
        btnFuzzyToggle.setOnClickListener(v -> {
            fuzzyEnabled = !fuzzyEnabled;
            QuestionStorage.setFuzzySearchEnabled(this, fuzzyEnabled);
            if (!fuzzyEnabled) exactOnly = false; // 总开关关掉，「只看精确」这个细化没意义了
            applyFuzzyUi();
            setTokens(keywordText);
            if (!tokens.isEmpty()) applyFilter();
            Toast.makeText(this, fuzzyEnabled ? "模糊搜索已开启" : "模糊搜索已关闭",
                    Toast.LENGTH_SHORT).show();
        });
        tvStats = findViewById(R.id.tv_stats);
        tvEmpty = findViewById(R.id.tv_empty);
        tvSortLabel = findViewById(R.id.tv_sort_label);
        searchTipRow = findViewById(R.id.search_tip_row);
        tvSearchTip = findViewById(R.id.tv_search_tip);
        btnExactOnly = findViewById(R.id.btn_exact_only);
        btnExactOnly.setOnClickListener(v -> {
            exactOnly = !exactOnly;
            applyFilter();
        });

        multiBar = findViewById(R.id.multi_bar);
        btnMultiCancel = findViewById(R.id.btn_multi_cancel);
        btnMultiSelectAll = findViewById(R.id.btn_multi_select_all);
        tvMultiCount = findViewById(R.id.tv_multi_count);
        btnMultiExclude = findViewById(R.id.btn_multi_exclude);
        btnMultiRestore = findViewById(R.id.btn_multi_restore);
        btnMultiFavorite = findViewById(R.id.btn_multi_favorite);
        btnMultiDelete = findViewById(R.id.btn_multi_delete);
        btnMultiCancel.setOnClickListener(v -> exitMultiMode());
        btnMultiSelectAll.setOnClickListener(v -> toggleSelectAll());
        btnMultiExclude.setOnClickListener(v -> runBatch(QuestionActions.BATCH_EXCLUDE));
        btnMultiRestore.setOnClickListener(v -> runBatch(QuestionActions.BATCH_RESTORE));
        btnMultiFavorite.setOnClickListener(v -> runBatch(favoriteKindShown));
        btnMultiDelete.setOnClickListener(v -> runBatch(QuestionActions.BATCH_DELETE));
        bindMultiBackCallback();

        // 网格：宽屏 3 列、窄屏 2 列；卡片高度随图（瀑布流），不再留白条
        float density = getResources().getDisplayMetrics().density;
        int screenW = getResources().getDisplayMetrics().widthPixels;
        int screenDp = (int) (screenW / density);
        spanCount = screenDp >= 1000 ? 3 : 2;
        colImgPx = Math.max(300, screenW / spanCount - dp(16)); // item 左右各 8dp margin
        recyclerView.setLayoutManager(new StaggeredGridLayoutManager(spanCount,
                StaggeredGridLayoutManager.VERTICAL));
        adapter = new Adapter(shown);
        recyclerView.setAdapter(adapter);

        // 进页面时不要自动弹出软键盘（旋转重建时尤其明显）
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);

        // 旋转重建：恢复筛选胶囊与关键词；savedInstanceState 为空才是首次进入
        // 排序跨次进入保留（写 settings），旋转时以实例状态为准
        sortOption = QuestionStorage.getListSort(this);
        boolean restoreSortMenu = false;
        if (savedInstanceState != null) {
            int[] savedCat = savedInstanceState.getIntArray(STATE_CAT);
            if (savedCat != null && savedCat.length == CAT_LABELS.length) catStates = savedCat;
            int[] savedLevel = savedInstanceState.getIntArray(STATE_LEVEL_STATE);
            if (savedLevel != null && savedLevel.length == ListFilter.LEVEL_STATE_SIZE) levelState = savedLevel;
            keywordText = savedInstanceState.getString(STATE_KEYWORD, "");
            sortOption = QuestionSort.clamp(savedInstanceState.getInt(STATE_SORT, sortOption));
            restoreSortMenu = savedInstanceState.getBoolean(STATE_SORT_MENU, false);
            restoreItemMenuQid = savedInstanceState.getString(STATE_ITEM_MENU);
            restoreActionQid = savedInstanceState.getString(STATE_ACTION_QID);
            restoreActionKind = savedInstanceState.getInt(STATE_ACTION_KIND, -1);
            multiMode = savedInstanceState.getBoolean(STATE_MULTI, false);
            selectedIds.clear();
            ArrayList<String> restoredIds = savedInstanceState.getStringArrayList(STATE_MULTI_IDS);
            if (restoredIds != null) {
                for (String id : restoredIds) {
                    if (id != null) selectedIds.add(id);
                }
            }
            restoreBatchKind = savedInstanceState.getInt(STATE_BATCH_KIND, -1);
            exactOnly = savedInstanceState.getBoolean(STATE_EXACT_ONLY, false);
        } else if (getIntent().getIntExtra(EXTRA_PRESET_CAT, -1) == PRESET_CAT_DUE) {
            // 从主页「待复习 N 道」进来：等于替用户点一下「待复习」胶囊，其余条件保持空白
            catStates[CAT_DUE] = ListFilter.INCLUDE;
        }
        updateSortLabel();

        buildChips(findViewById(R.id.chip_row));
        buildLevelChips(findViewById(R.id.chip_row_level));
        wireLevelChipFade();

        // 标题栏：点击进入题库管理
        findViewById(R.id.tv_bank_title).setOnClickListener(v ->
                startActivity(new Intent(this, SaveManageActivity.class))
        );

        // 顶栏左侧返回
        findViewById(R.id.btn_back).setOnClickListener(v -> finish());

        // 标题栏右侧：切换排序
        tvSortLabel.setOnClickListener(v -> showSortMenu());

        // 旋转前菜单是展开的，重建后等标签排好版再重弹
        if (restoreSortMenu) {
            tvSortLabel.post(() -> {
                if (!isFinishing() && !isDestroyed()) showSortMenu();
            });
        }

        searchView.setOnQueryTextListener(new SearchView.OnQueryTextListener() {
            @Override
            public boolean onQueryTextSubmit(String query) {
                scheduleSearch(query, 0);
                return true;
            }

            @Override
            public boolean onQueryTextChange(String newText) {
                scheduleSearch(newText, SEARCH_DEBOUNCE_MS);
                return false;
            }
        });

        if (!keywordText.isEmpty()) {
            // 回填搜索框；onQueryTextChange 会照正常流程防抖重新过滤
            searchView.setQuery(keywordText, false);
            searchView.clearFocus();
        }

        reload();

        // 旋转重建后重弹长按菜单 / 确认弹窗：等网格排好版、卡片视图就位再弹
        if (restoreItemMenuQid != null || restoreActionQid != null) {
            final String menuQid = restoreItemMenuQid;
            final String actionForRestore = restoreActionQid;
            final int kindForRestore = restoreActionKind;
            recyclerView.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (actionForRestore != null) restoreActionDialog(actionForRestore, kindForRestore);
                if (menuQid != null) restoreItemMenu(menuQid);
            });
        }

        // 旋转重建后重弹批量确认：选中集合已恢复，重新按当前可见范围统计数量
        if (restoreBatchKind > 0) {
            final int batchKind = restoreBatchKind;
            recyclerView.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                showBatchConfirm(batchKind);
            });
        }
    }

    // ==================== 顶部筛选胶囊 ====================

    private void buildChips(LinearLayout row) {
        for (int i = 0; i < CAT_LABELS.length; i++) {
            final int index = i;
            TextView chip = new TextView(this);
            chip.setText(CAT_LABELS[i]);
            chip.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                    getResources().getDimension(R.dimen.text_size_caption));
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(dp(14), dp(7), dp(14), dp(7));

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMarginEnd(dp(8));
            chip.setLayoutParams(lp);

            chip.setOnClickListener(v -> {
                // 0 号「全部」= 清空所有类别条件；其余胶囊单击在「未选 / 包含」之间切换，从排除态单击直接回到包含
                catStates = ListFilter.tapCategory(catStates, index);
                styleChips();
                applyFilter();
            });
            chip.setOnLongClickListener(v -> {
                // 长按 = 反选（排除该条件）；「全部」不参与
                int[] next = ListFilter.longPressCategory(catStates, index);
                boolean changed = !java.util.Arrays.equals(next, catStates);
                catStates = next;
                if (changed) v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
                styleChips();
                applyFilter();
                return true;
            });

            chips[i] = chip;
            row.addView(chip);
        }
        styleChips();
    }

    private void styleChips() {
        for (int i = 0; i < chips.length; i++) {
            TextView chip = chips[i];
            if (chip == null) continue;
            int state = catStates[i];
            boolean on = i == CAT_ALL ? !ListFilter.anyCategoryActive(catStates) : state == ListFilter.INCLUDE;
            boolean excluded = i != CAT_ALL && state == ListFilter.EXCLUDE;
            chip.setText(i == CAT_ALL ? CAT_LABELS[i] : ListFilter.label(CAT_LABELS[i], state));
            chip.setBackgroundResource(on ? R.drawable.bg_chip_on
                    : excluded ? R.drawable.bg_chip_exclude : R.drawable.bg_chip_off);
            chip.setTextColor(on ? getColor(R.color.white)
                    : excluded ? getColor(R.color.action_primary) : getColor(R.color.text_secondary));
        }
    }

    private void buildLevelChips(LinearLayout row) {
        // 第 0 个胶囊为「全部」，其后依次对应 S A B C D E
        TextView allChip = new TextView(this);
        allChip.setText("全部");
        allChip.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                getResources().getDimension(R.dimen.text_size_caption));
        allChip.setGravity(Gravity.CENTER);
        allChip.setPadding(dp(14), dp(7), dp(14), dp(7));
        LinearLayout.LayoutParams allLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        allLp.setMarginEnd(dp(8));
        allChip.setLayoutParams(allLp);
        allChip.setOnClickListener(v -> selectLevel(-1));
        levelChips[0] = allChip;
        row.addView(allChip);

        for (int i = 0; i < LEVEL_LABELS.length; i++) {
            final int level = i;
            TextView chip = new TextView(this);
            chip.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                    getResources().getDimension(R.dimen.text_size_caption));
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(dp(14), dp(7), dp(14), dp(7));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMarginEnd(dp(8));
            chip.setLayoutParams(lp);
            chip.setOnClickListener(v -> selectLevel(level));
            chip.setOnLongClickListener(v -> {
                // 长按等级 = 把该等级加入排除集合（可多选）；已排除再长按一次即移除
                int[] next = ListFilter.longPressLevel(levelState, level);
                boolean changed = !java.util.Arrays.equals(next, levelState);
                levelState = next;
                if (changed) v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
                styleLevelChips();
                refreshLevelCounts();
                applyFilter();
                return true;
            });
            levelChips[i + 1] = chip;
            row.addView(chip);
        }
        styleLevelChips();
    }

    private void selectLevel(int level) {
        // 单击只在「包含 / 未选」之间切换：已包含则取消，未选或已排除则进入包含（并清空排除）
        int[] next = ListFilter.tapLevel(levelState, level);
        if (java.util.Arrays.equals(next, levelState)) return;
        levelState = next;
        styleLevelChips();
        refreshLevelCounts();
        applyFilter();
    }

    private void styleLevelChips() {
        for (int i = 0; i < levelChips.length; i++) {
            TextView chip = levelChips[i];
            if (chip == null) continue;
            int chipLevel = i - 1; // 0 号胶囊对应全部等级
            if (chipLevel < 0) {
                boolean on = !ListFilter.anyLevelActive(levelState);
                chip.setBackgroundResource(on ? R.drawable.bg_chip_on : R.drawable.bg_chip_off);
                chip.setTextColor(on ? getColor(R.color.white) : getColor(R.color.text_secondary));
                continue;
            }
            boolean included = levelState[ListFilter.LEVEL_INCLUDE] == chipLevel;
            boolean excluded = ListFilter.isLevelExcluded(levelState, chipLevel);
            chip.setBackgroundResource(included ? R.drawable.bg_chip_on
                    : excluded ? R.drawable.bg_chip_exclude : R.drawable.bg_chip_off);
            chip.setTextColor(included ? getColor(R.color.white)
                    : excluded ? getColor(R.color.action_primary) : getColor(R.color.text_secondary));
        }
    }

    /** 按全量题库刷新各等级胶囊上的数量（与统计条等级分布口径一致）；排除态只显示「除 X」不带数量 */
    private void refreshLevelCounts() {
        int[] level = new int[LEVEL_LABELS.length];
        for (Question q : allQuestions) {
            int idx = levelIndex(q.status);
            if (idx >= 0) level[idx]++;
        }
        for (int i = 0; i < LEVEL_LABELS.length; i++) {
            TextView chip = levelChips[i + 1];
            if (chip == null) continue;
            boolean excluded = ListFilter.isLevelExcluded(levelState, i);
            chip.setText(excluded ? ListFilter.levelLabel(LEVEL_LABELS[i], ListFilter.EXCLUDE)
                    : LEVEL_LABELS[i] + " " + level[i]);
        }
        // 数量从一位数变成两三位后整排会变长，渐隐要不要亮要跟着重算
        HorizontalScrollView sv = findViewById(R.id.chip_level_scroll);
        if (sv != null) sv.post(this::updateLevelChipFade);
    }

    /** 等级胶囊右缘渐隐：右侧还有胶囊没露出来才显示，滑到最右收掉（与复习记录筛选条同一套口径） */
    private void wireLevelChipFade() {
        HorizontalScrollView sv = findViewById(R.id.chip_level_scroll);
        if (sv == null) return;
        sv.setOnScrollChangeListener((v, sx, sy, osx, osy) -> updateLevelChipFade());
        sv.post(this::updateLevelChipFade);
    }

    private void updateLevelChipFade() {
        View fade = findViewById(R.id.chip_level_fade);
        View fadeLeft = findViewById(R.id.chip_level_fade_left);
        HorizontalScrollView sv = findViewById(R.id.chip_level_scroll);
        if (sv == null || sv.getChildCount() == 0) return;
        int max = Math.max(0, sv.getChildAt(0).getWidth() - sv.getWidth());
        int x = sv.getScrollX();
        if (fade != null) {
            fade.setVisibility(max > dp(4) && x < max - dp(4) ? View.VISIBLE : View.GONE);
        }
        if (fadeLeft != null) {
            fadeLeft.setVisibility(x > dp(4) ? View.VISIBLE : View.GONE);
        }
    }

    // ==================== 数据加载与筛选 ====================

    private void reload() {
        allQuestions.clear();
        allQuestions.addAll(QuestionStorage.loadAll(this));
        // 先倒序（最新添加的在最上面），再按当前排序选项重排
        Collections.reverse(allQuestions);
        sortQuestions();
        // 题目文本变了，拼音缓存必须整体作废
        pinyinCache.clear();

        refreshLevelCounts();
        refreshTitle();
        applyFilter();
    }

    /** 按当前 sortOption 重排全量；默认「添加时间·新→旧」时保持上面的倒序结果 */
    private void sortQuestions() {
        if (sortOption == QuestionSort.ADDED_DESC) return;

        final boolean byDue = QuestionSort.keyOf(sortOption) == QuestionSort.KEY_DUE;
        final boolean asc = QuestionSort.ascending(sortOption);
        // 预计算：id 时间戳（兜底键）与剩余天数（到期排序主键），避免比较器里反复算
        final java.util.Map<String, Long> added = new java.util.HashMap<>();
        final java.util.Map<String, Long> left = new java.util.HashMap<>();
        for (Question q : allQuestions) {
            added.put(q.id, QuestionSort.addedMillis(q.id));
            if (byDue) {
                left.put(q.id, QuestionSort.leftDays(QuestionStorage.effectiveIntervalOf(q),
                        QuestionStorage.daysSince(this, q)));
            }
        }

        Collections.sort(allQuestions, (a, b) -> {
            int ba = QuestionSort.bucket(sortOption, a.excluded);
            int bb = QuestionSort.bucket(sortOption, b.excluded);
            if (ba != bb) return ba - bb;

            long va = sortValue(a, added, left);
            long vb = sortValue(b, added, left);
            int c = Long.compare(va, vb);
            if (!asc) c = -c;
            if (c != 0) return c;

            // 并列时统一按添加时间新→旧兜底
            return Long.compare(added.get(b.id), added.get(a.id));
        });
    }

    private long sortValue(Question q,
                           java.util.Map<String, Long> added, java.util.Map<String, Long> left) {
        switch (QuestionSort.keyOf(sortOption)) {
            case QuestionSort.KEY_DUE:
                Long l = left.get(q.id);
                return l == null ? 0 : l;
            case QuestionSort.KEY_UPDATED:
                return q.updateTime;
            default:
                Long a = added.get(q.id);
                return a == null ? -1 : a;
        }
    }

    private void updateSortLabel() {
        if (tvSortLabel != null) tvSortLabel.setText(QuestionSort.shortLabelOf(sortOption));
    }

    /** 右上角排序菜单：贴着排序标签弹出，选项间用细灰线分隔，当前项高亮 */
    private void showSortMenu() {
        final PopupWindow popup = OptionMenuPopup.show(this, tvSortLabel, QuestionSort.LABELS,
                sortOption, null, OptionMenuPopup.DEFAULT_WIDTH_DP, this::applySortOption);
        popup.setOnDismissListener(new PopupWindow.OnDismissListener() {
            @Override
            public void onDismiss() {
                if (sortMenu == popup) sortMenu = null;
            }
        });
        sortMenu = popup;
    }

    private void applySortOption(int option) {
        int next = QuestionSort.clamp(option);
        if (next == sortOption) return;
        sortOption = next;
        QuestionStorage.setListSort(this, next);
        updateSortLabel();
        reload();
    }

    // ==================== 卡片长按菜单 ====================

    /** 长按卡片就地弹动作菜单：普通题 修改/重学/斩题/删除；已斩题 修改/恢复/删除 */
    private void showItemMenu(View card, Question q) {
        if (actionBusy || q == null || multiMode) return;
        String[] labels = QuestionActions.menuLabels(q);
        // 菜单与卡片等宽：视觉上像卡片自己展开的一层，也不会只盖住半边卡
        int cardDp = (int) (card.getWidth() / getResources().getDisplayMetrics().density);
        int widthDp = Math.max(OptionMenuPopup.DEFAULT_WIDTH_DP, cardDp);
        final PopupWindow popup = OptionMenuPopup.showForCard(this, card, labels, widthDp,
                QuestionActions.dangerIndexOf(q), index -> onItemAction(q, index));
        popup.setOnDismissListener(() -> {
            if (itemMenu == popup) {
                itemMenu = null;
                itemMenuQid = null;
            }
        });
        itemMenu = popup;
        itemMenuQid = q.id;
    }

    /** 菜单项派发：修改跳编辑页；其余走统一确认弹窗，确认后执行并回刷列表 */
    private void onItemAction(Question q, int index) {
        int kind = QuestionActions.kindAt(q, index);
        if (kind == QuestionActions.EDIT) {
            Intent intent = new Intent(this, AddQuestionActivity.class);
            intent.putExtra("edit_qid", q.id);
            startActivity(intent);
            return;
        }
        if (kind == QuestionActions.MULTI) {
            enterMultiMode(q);
            return;
        }
        actionBusy = true;
        actionQid = q.id;
        actionKind = kind;
        Dialog dialog = QuestionActions.confirm(this, kind, q, this::reload);
        if (dialog == null) {
            actionBusy = false;
            actionQid = null;
            actionKind = -1;
            return;
        }
        currentActionDialog = dialog;
        dialog.setOnDismissListener(d -> {
            currentActionDialog = null;
            actionBusy = false;
            actionQid = null;
            actionKind = -1;
        });
    }

    /** 按 id 找题：旋转重建后重弹菜单/弹窗都用它定位 */
    private Question questionById(String qid) {
        if (qid == null) return null;
        for (Question q : allQuestions) {
            if (qid.equals(q.id)) return q;
        }
        return null;
    }

    private int positionOf(String qid) {
        for (int i = 0; i < shown.size(); i++) {
            Question q = shown.get(i);
            if (qid != null && qid.equals(q.id)) return i;
        }
        return -1;
    }

    /** 旋转重建后重弹卡片长按菜单：卡片还在原位就直接贴回去，被滚出屏幕则先滚到再弹 */
    private void restoreItemMenu(String qid) {
        Question q = questionById(qid);
        int pos = positionOf(qid);
        if (q == null || pos < 0) return;   // 题目被删/被筛掉，菜单没有归属，不再重弹
        recyclerView.post(() -> {
            if (isFinishing() || isDestroyed()) return;
            RecyclerView.ViewHolder holder = recyclerView.findViewHolderForAdapterPosition(pos);
            if (holder != null) {
                showItemMenu(holder.itemView, q);
                return;
            }
            recyclerView.scrollToPosition(pos);
            recyclerView.postDelayed(() -> {
                if (isFinishing() || isDestroyed()) return;
                RecyclerView.ViewHolder again = recyclerView.findViewHolderForAdapterPosition(pos);
                if (again != null) showItemMenu(again.itemView, q);
            }, 250);
        });
    }

    /** 旋转重建后重弹确认弹窗：题目没了或类型失效就安静放弃，别弹半截 */
    private void restoreActionDialog(String qid, int kind) {
        Question q = questionById(qid);
        if (q == null || kind <= QuestionActions.EDIT) return;
        if (kind == QuestionActions.RESTORE && !q.excluded) return;
        if (kind == QuestionActions.EXCLUDE && q.excluded) return;
        actionBusy = true;
        actionQid = qid;
        actionKind = kind;
        Dialog dialog = QuestionActions.confirm(this, kind, q, this::reload);
        if (dialog == null) {
            actionBusy = false;
            actionQid = null;
            actionKind = -1;
            return;
        }
        currentActionDialog = dialog;
        dialog.setOnDismissListener(d -> {
            currentActionDialog = null;
            actionBusy = false;
            actionQid = null;
            actionKind = -1;
        });
    }

    // ==================== 多选态 ====================

    /** 长按菜单「多选」进入：以当前卡片为第一道已选题，底部浮出批量操作条 */
    private void enterMultiMode(Question seed) {
        if (itemMenu != null && itemMenu.isShowing()) itemMenu.dismiss();
        multiMode = true;
        selectedIds.clear();
        if (seed != null && seed.id != null) selectedIds.add(seed.id);
        updateMultiUi();
    }

    private void exitMultiMode() {
        if (!multiMode) return;
        multiMode = false;
        selectedIds.clear();
        updateMultiUi();
    }

    private void toggleSelection(Question q) {
        if (q == null || q.id == null) return;
        if (!selectedIds.remove(q.id)) selectedIds.add(q.id);
        updateMultiUi();
    }

    /** 全选 / 全不选：范围只含当前筛选+搜索后可见的题 */
    private void toggleSelectAll() {
        boolean allSelected = !shown.isEmpty();
        for (Question q : shown) {
            if (!selectedIds.contains(q.id)) {
                allSelected = false;
                break;
            }
        }
        if (allSelected) {
            selectedIds.clear();
        } else {
            for (Question q : shown) {
                if (q.id != null) selectedIds.add(q.id);
            }
        }
        updateMultiUi();
    }

    /** 已选集合 → 题目对象：只回收当前可见的，隐藏的题不参与批量动作 */
    private List<Question> selectedQuestions() {
        List<Question> result = new ArrayList<>();
        for (Question q : shown) {
            if (selectedIds.contains(q.id)) result.add(q);
        }
        return result;
    }

    /** 某类批量动作实际能生效的目标：斩只打未斩题，恢复只打已斩题，删除全收 */
    private List<Question> batchTargets(int kind) {
        return QuestionActions.batchTargets(selectedQuestions(), kind);
    }

    /** 底部条与卡片勾选圈的唯一刷新点：多选态开关、选中数、按钮可用性、列表底部留白 */
    private void updateMultiUi() {
        if (multiBar == null) return;
        boolean modeChanged = multiUiApplied != multiMode;
        multiUiApplied = multiMode;
        if (multiBackCallback != null) multiBackCallback.setEnabled(multiMode);
        multiBar.setVisibility(multiMode ? View.VISIBLE : View.GONE);
        // 底部条会盖住最后一行卡片，多选态多留一条的高度
        int bottomPad = dp(multiMode ? 72 : 20);
        if (recyclerView.getPaddingBottom() != bottomPad) {
            recyclerView.setPadding(recyclerView.getPaddingLeft(), recyclerView.getPaddingTop(),
                    recyclerView.getPaddingRight(), bottomPad);
        }
        // 多选态里选中变化要立刻换勾选圈；退出时也要重绑一次把圈收回去
        if (multiMode || modeChanged) adapter.notifyDataSetChanged();

        if (!multiMode) return;
        List<Question> selected = selectedQuestions();
        int total = shown.size();
        int toExclude = 0;
        int toRestore = 0;
        int favorited = 0;
        for (Question q : selected) {
            if (q.excluded) toRestore++;
            else toExclude++;
            if (q.favorite) favorited++;
        }
        favoriteKindShown = QuestionActions.favoriteKindFor(selected);
        int toFavorite = selected.size() - favorited;
        int favoriteCount = favoriteKindShown == QuestionActions.BATCH_UNFAVORITE ? favorited : toFavorite;

        tvMultiCount.setText("已选 " + selected.size() + " / " + total);
        boolean allSelected = total > 0 && selected.size() == total;
        btnMultiSelectAll.setText(allSelected ? "全不选" : "全选");
        btnMultiSelectAll.setVisibility(total > 0 ? View.VISIBLE : View.INVISIBLE);
        btnMultiExclude.setText("斩 " + toExclude);
        btnMultiRestore.setText("恢复 " + toRestore);
        btnMultiFavorite.setText(QuestionActions.favoriteBarLabel(favoriteKindShown, favoriteCount));
        btnMultiDelete.setText("删除 " + selected.size());
        setBarEnabled(btnMultiExclude, toExclude > 0);
        setBarEnabled(btnMultiRestore, toRestore > 0);
        setBarEnabled(btnMultiFavorite, favoriteCount > 0);
        setBarEnabled(btnMultiDelete, selected.size() > 0);
    }

    private void setBarEnabled(TextView view, boolean enabled) {
        view.setEnabled(enabled);
        view.setAlpha(enabled ? 1f : 0.4f);
    }

    private void runBatch(int kind) {
        // 收藏 / 取消收藏可逆、与单题点星一致，不弹二次确认，直接执行
        if (kind == QuestionActions.BATCH_FAVORITE || kind == QuestionActions.BATCH_UNFAVORITE) {
            List<Question> targets = batchTargets(kind);
            if (targets.isEmpty()) return;
            executeBatch(kind, targets);
            return;
        }
        showBatchConfirm(kind);
    }

    /** 批量确认弹窗：数量按当前选中集合现算；没有可执行目标就什么都不弹 */
    private void showBatchConfirm(int kind) {
        List<Question> targets = batchTargets(kind);
        if (targets.isEmpty()) {
            batchKindOpen = -1;
            return;
        }
        final List<Question> snapshot = new ArrayList<>(targets);
        batchKindOpen = kind;
        Dialog dialog = QuestionActions.confirmBatch(this, kind, snapshot.size(),
                () -> executeBatch(kind, snapshot));
        if (dialog == null) {
            batchKindOpen = -1;
            return;
        }
        currentBatchDialog = dialog;
        dialog.setOnDismissListener(d -> {
            currentBatchDialog = null;
            batchKindOpen = -1;
        });
    }

    /** 批量落盘：存储层一次写入，再统一退出多选态刷新列表 */
    private void executeBatch(int kind, List<Question> targets) {
        int done;
        String message;
        if (kind == QuestionActions.BATCH_DELETE) {
            done = QuestionStorage.deleteMany(this, targets);
            message = "已删除 " + done + " 道题";
        } else if (kind == QuestionActions.BATCH_RESTORE) {
            done = QuestionStorage.restoreMany(this, targets);
            message = "已恢复 " + done + " 题";
        } else if (kind == QuestionActions.BATCH_FAVORITE) {
            done = QuestionStorage.setFavoriteMany(this, targets, true);
            message = QuestionActions.favoriteToast(kind, done);
        } else if (kind == QuestionActions.BATCH_UNFAVORITE) {
            done = QuestionStorage.setFavoriteMany(this, targets, false);
            message = QuestionActions.favoriteToast(kind, done);
        } else {
            done = QuestionStorage.excludeMany(this, targets);
            message = "已斩 " + done + " 题";
        }
        exitMultiMode();
        reload();
        Toast.makeText(this, done > 0 ? message : "没有可处理的题目", Toast.LENGTH_SHORT).show();
    }

    @Override
    @Deprecated
    public void onBackPressed() {
        // 多选态下返回键先退多选，不直接离开页面
        if (multiMode) {
            exitMultiMode();
            return;
        }
        super.onBackPressed();
    }

    /** 预测式返回（manifest 开了 enableOnBackInvokedCallback）：只在多选态接管返回键 */
    private OnBackPressedCallback multiBackCallback;

    private void bindMultiBackCallback() {
        multiBackCallback = new OnBackPressedCallback(multiMode) {
            @Override
            public void handleOnBackPressed() {
                exitMultiMode();
            }
        };
        getOnBackPressedDispatcher().addCallback(this, multiBackCallback);
    }

    private void refreshTitle() {
        ((TextView) findViewById(R.id.tv_bank_title))
                .setText("题库：" + QuestionStorage.getCurrentBankName(this) + " ▾");
    }

    private void scheduleSearch(String text, long delay) {
        if (pendingSearch != null) handler.removeCallbacks(pendingSearch);
        final String query = text == null ? "" : text;
        keywordText = query;
        pendingSearch = () -> {
            setTokens(query);
            applyFilter();
        };
        handler.postDelayed(pendingSearch, delay);
    }

    /** 关键词按空白拆成多个词，全部命中才算匹配（AND） */
    private void setTokens(String keyword) {
        tokens.clear();
        if (keyword == null) return;
        String cleaned = keyword.replace('\u3000', ' ').trim();
        if (cleaned.isEmpty()) return;
        for (String part : cleaned.split("\\s+")) {
            String low = part.toLowerCase(Locale.getDefault());
            if (!low.isEmpty()) tokens.add(low);
        }
    }

    /** 放大镜按钮状态：开 = 主色，关 = 浅灰；读屏描述跟着换 */
    private void applyFuzzyUi() {
        if (btnFuzzyToggle == null) return;
        int color = getResources().getColor(fuzzyEnabled ? R.color.action_primary : R.color.text_hint);
        btnFuzzyToggle.setImageTintList(ColorStateList.valueOf(color));
        btnFuzzyToggle.setContentDescription(fuzzyEnabled
                ? "模糊搜索已开启，点按关闭" : "模糊搜索已关闭，点按开启");
    }

    private void applyFilter() {
        shown.clear();
        exactHits = 0;
        fuzzyHits = 0;
        List<Question> base = new ArrayList<>();
        for (Question q : allQuestions) {
            if (passesFilter(q)) base.add(q);
        }

        if (tokens.isEmpty()) {
            shown.addAll(base);
        } else {
            // 精确命中：维持现有顺序在前；相近命中补在后面、越像越靠前。
            // 精确结果已经够多时不补相近，免得把本来准的结果搅浑
            List<Question> exact = new ArrayList<>();
            List<Question> rest = new ArrayList<>();
            for (Question q : base) {
                if (passesKeyword(q)) exact.add(q); else rest.add(q);
            }
            exactHits = exact.size();
            shown.addAll(exact);
            if (fuzzyEnabled && !rest.isEmpty() && exact.size() < FUZZY_TRIGGER) {
                List<Hit> hits = new ArrayList<>();
                for (int i = 0; i < rest.size(); i++) {
                    Question q = rest.get(i);
                    int cost = FuzzySearch.score(haystackOf(q), tokens, this::initialsOf);
                    if (cost > 0) hits.add(new Hit(q, cost, i));
                }
                hits.sort((a, b) -> a.cost != b.cost ? a.cost - b.cost : a.order - b.order);
                fuzzyHits = hits.size();
                if (!exactOnly) {
                    for (Hit h : hits) shown.add(h.q);
                }
            }
        }

        // 多选态下筛选/搜索把题藏起来时同步取消勾选，避免「看不见却被删」
        if (multiMode) {
            java.util.Set<String> visibleIds = new java.util.HashSet<>();
            for (Question q : shown) visibleIds.add(q.id);
            selectedIds.retainAll(visibleIds);
        }
        adapter.updateList(shown);
        updateSearchTip();
        updateEmptyState();
        updateStats();
        updateMultiUi();
    }

    /** 相近命中条目：cost 越小越像，order 用于同分时保持原顺序 */
    private static final class Hit {
        final Question q;
        final int cost;
        final int order;

        Hit(Question q, int cost, int order) {
            this.q = q;
            this.cost = cost;
            this.order = order;
        }
    }

    /** 搜索提示行：只在有相近匹配补位时露出，右侧按钮在「只看精确 / 显示相近」间切换 */
    private void updateSearchTip() {
        boolean show = fuzzyEnabled && !tokens.isEmpty() && fuzzyHits > 0;
        searchTipRow.setVisibility(show ? View.VISIBLE : View.GONE);
        if (!show) return;
        if (exactOnly) {
            tvSearchTip.setText("只看精确 · 已隐藏 " + fuzzyHits + " 条相近匹配");
            btnExactOnly.setText("显示相近");
            btnExactOnly.setVisibility(View.VISIBLE);
        } else if (exactHits > 0) {
            tvSearchTip.setText("精确 " + exactHits + " 条，另 " + fuzzyHits + " 条为相近匹配");
            btnExactOnly.setText("只看精确");
            btnExactOnly.setVisibility(View.VISIBLE);
        } else {
            tvSearchTip.setText("没有精确匹配，以下是相近的 " + fuzzyHits + " 条");
            btnExactOnly.setVisibility(View.GONE);
        }
    }

    /** 搜索用的一整段文本：题干 + 答案 + ID */
    private static String haystackOf(Question q) {
        return safe(q.content) + "\n" + safe(q.answer) + "\n" + safe(q.id);
    }

    /**
     * 拼音首字母（「三角形」→「sjx」）：ICU 逐字转 Han-Latin，去掉声调后取每字首字母。
     * 结果按整段文本缓存，逐个关键词重算时才不会卡。
     */
    private String initialsOf(String text) {
        String cached = pinyinCache.get(text);
        if (cached != null) return cached;
        String out = buildInitials(text);
        pinyinCache.put(text, out);
        return out;
    }

    private String buildInitials(String text) {
        StringBuilder sb = new StringBuilder();
        try {
            if (hanLatin == null) {
                hanLatin = android.icu.text.Transliterator.getInstance("Han-Latin");
            }
            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                if (c < 0x2E80) {
                    // ASCII 部分（字母保留、数字与标点跳过）：ID 不进拼音串，免得 sjx 撞上题号
                    if (c >= 'a' && c <= 'z') sb.append(c);
                    else if (c >= 'A' && c <= 'Z') sb.append((char) (c + 32));
                    continue;
                }
                String latin = hanLatin.transliterate(String.valueOf(c));
                String norm = java.text.Normalizer.normalize(latin, java.text.Normalizer.Form.NFD);
                for (int k = 0; k < norm.length(); k++) {
                    char letter = Character.toLowerCase(norm.charAt(k));
                    if (letter >= 'a' && letter <= 'z') {
                        sb.append(letter);
                        break;
                    }
                }
            }
        } catch (Throwable t) {
            // ICU 缺失或被裁掉时降级：没有拼音串，就当这条路不存在
            return "";
        }
        return sb.toString();
    }

    /** 类别逐项三态叠加：包含项须命中、排除项须不命中；等级同样按三态再叠一层 */
    private boolean passesFilter(Question q) {
        if (ListFilter.isInclude(catStates, CAT_DUE) && !QuestionStorage.isDue(this, q)) return false;
        if (ListFilter.isExclude(catStates, CAT_DUE) && QuestionStorage.isDue(this, q)) return false;
        if (ListFilter.isInclude(catStates, CAT_EXCLUDED) && !q.excluded) return false;
        if (ListFilter.isExclude(catStates, CAT_EXCLUDED) && q.excluded) return false;
        if (ListFilter.isInclude(catStates, CAT_FAVORITE) && !q.favorite) return false;
        if (ListFilter.isExclude(catStates, CAT_FAVORITE) && q.favorite) return false;
        return ListFilter.levelMatches(levelState, levelIndex(q.status));
    }

    private boolean passesKeyword(Question q) {
        if (tokens.isEmpty()) return true;
        String haystack = haystackOf(q).toLowerCase(Locale.getDefault());
        for (String t : tokens) {
            if (!haystack.contains(t)) return false;
        }
        return true;
    }

    private static String safe(String s) {
        return s == null ? "" : s;
    }

    private void updateEmptyState() {
        if (shown.isEmpty()) {
            tvEmpty.setText(tokens.isEmpty()
                    ? "这个筛选下没有题目"
                    : "没有匹配的题目\n换个更短的关键词，或试试拼音首字母（如 sjx）");
            tvEmpty.setVisibility(View.VISIBLE);
        } else {
            tvEmpty.setVisibility(View.GONE);
        }
    }

    /** 统计条：题库规模、待复习、已斩/收藏、等级分布；有筛选时带「显示 M / 共 N」 */
    private void updateStats() {
        int due = 0, excluded = 0, favorite = 0;
        int[] level = new int[6]; // S A B C D E
        for (Question q : allQuestions) {
            if (q.excluded) excluded++;
            if (q.favorite) favorite++;
            if (QuestionStorage.isDue(this, q)) due++;
            int idx = levelIndex(q.status);
            if (idx >= 0) level[idx]++;
        }

        String head = "共 " + allQuestions.size() + " 题 · 待复习 " + due
                + " · 已斩 " + excluded + " · 收藏 " + favorite;
        String levels = "S" + level[0] + " A" + level[1] + " B" + level[2]
                + " C" + level[3] + " D" + level[4] + " E" + level[5];
        String prefix = (ListFilter.anyCategoryActive(catStates)
                || ListFilter.anyLevelActive(levelState) || !tokens.isEmpty())
                ? "显示 " + shown.size() + " / " + allQuestions.size() + " · "
                : "";

        // 固定两行：第一行规模与状态、第二行等级分布。靠自动折行时窄屏会把「E3」这类末项
        // 单独甩到第二行，看着像漏字，所以直接按语义断行
        tvStats.setText(prefix + head + "\n" + levels);
    }

    private static int levelIndex(String status) {
        if (status == null) return -1;
        switch (status) {
            case "S": return 0;
            case "A": return 1;
            case "B": return 2;
            case "C": return 3;
            case "D": return 4;
            case "E": return 5;
            default: return -1;
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putIntArray(STATE_CAT, catStates);
        outState.putString(STATE_KEYWORD, keywordText);
        outState.putIntArray(STATE_LEVEL_STATE, levelState);
        outState.putInt(STATE_SORT, sortOption);
        // 旋转时保住菜单展开态（只认配置变更，切到别的页面不该重弹）
        outState.putBoolean(STATE_SORT_MENU, sortMenuOpenForRestore);
        // 卡片长按菜单与确认弹窗同样按配置变更留存，重弹时靠题目 id 找位置
        outState.putString(STATE_ITEM_MENU, restoreItemMenuQid);
        outState.putString(STATE_ACTION_QID, restoreActionQid);
        outState.putInt(STATE_ACTION_KIND, restoreActionKind);
        // 多选态：模式开关 + 已选 id + 打开中的批量确认类型
        outState.putBoolean(STATE_MULTI, multiMode);
        outState.putBoolean(STATE_EXACT_ONLY, exactOnly);
        ArrayList<String> ids = new ArrayList<>(selectedIds);
        outState.putStringArrayList(STATE_MULTI_IDS, ids);
        outState.putInt(STATE_BATCH_KIND, restoreBatchKind);
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 可能刚从详情页改了题，或从题库管理页切了题库
        reload();
    }

    @Override
    protected void onPause() {
        super.onPause();
        // 菜单是独立窗口，页面切走/旋转时先收起来，避免残留在别的界面上
        boolean showing = sortMenu != null && sortMenu.isShowing();
        // 只有旋转这类配置变更才在重建后重弹；切到别的页面不重弹
        sortMenuOpenForRestore = showing && isChangingConfigurations();
        if (showing) sortMenu.dismiss();

        // 卡片长按菜单：旋转时记下所属题目，重建后贴回原卡；切页面则安静收起
        boolean itemShowing = itemMenu != null && itemMenu.isShowing();
        restoreItemMenuQid = (itemShowing && isChangingConfigurations()) ? itemMenuQid : null;
        if (itemShowing) itemMenu.dismiss();

        // 确认弹窗同理：旋转时记下题目与动作类型，重建后重弹；切页面则丢弃
        boolean dialogOpen = actionQid != null;
        if (dialogOpen && isChangingConfigurations()) {
            restoreActionQid = actionQid;
            restoreActionKind = actionKind;
        } else {
            restoreActionQid = null;
            restoreActionKind = -1;
        }
        if (dialogOpen) {
            // Dialog 随 Activity 窗口一起销毁，这里主动收掉，避免重弹时叠两层
            dismissOpenActionDialog();
        }

        // 批量确认弹窗：旋转时记下动作类型，重建后按恢复的选中集合重弹
        boolean batchOpen = batchKindOpen > 0;
        restoreBatchKind = (batchOpen && isChangingConfigurations()) ? batchKindOpen : -1;
        if (batchOpen) {
            if (currentBatchDialog != null && currentBatchDialog.isShowing()) {
                currentBatchDialog.dismiss();
            }
            currentBatchDialog = null;
        }
    }

    /** 收掉当前确认弹窗并复位忙标记（保留 restore* 快照，供旋转重建后重弹） */
    private void dismissOpenActionDialog() {
        if (currentActionDialog != null && currentActionDialog.isShowing()) {
            currentActionDialog.dismiss();
        }
        currentActionDialog = null;
        actionBusy = false;
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density);
    }

    // ==================== 列表 ====================

    public class Adapter extends RecyclerView.Adapter<Adapter.ViewHolder> {

        private List<Question> mList;

        public Adapter(List<Question> list) {
            mList = list;
        }

        public void updateList(List<Question> newList) {
            mList = newList;
            notifyDataSetChanged();
        }

        @Override
        public ViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_grid, parent, false);
            return new ViewHolder(view);
        }

        @Override
        public void onBindViewHolder(ViewHolder holder, int position) {
            Question q = mList.get(position);
            int imgCount = q.contentImages == null ? 0 : q.contentImages.size();
            boolean hasText = q.content != null && !q.content.trim().isEmpty();

            holder.bind(q, imgCount, hasText);

            holder.itemView.setOnClickListener(v -> {
                // 多选态点卡片＝勾选 / 取消勾选，不再进详情
                if (multiMode) {
                    toggleSelection(q);
                    return;
                }
                Intent intent = new Intent(v.getContext(), QuestionDetailActivity.class);
                intent.putExtra("qid", q.id);
                v.getContext().startActivity(intent);
            });

            // 长按卡片：就地弹动作菜单，免去先进详情页再操作；多选态下长按无效
            holder.itemView.setOnLongClickListener(v -> {
                if (multiMode) return true;
                v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                showItemMenu(v, q);
                return true;
            });

            holder.star.setOnClickListener(v -> {
                if (multiMode) return;
                QuestionStorage.toggleFavorite(v.getContext(), q);
                applyFilter();
            });
        }

        @Override
        public void onViewRecycled(ViewHolder holder) {
            super.onViewRecycled(holder);
            // 清掉 tag，避免还在后台解图的旧任务贴到被复用的行上
            ImageLoader.releaseThumb(holder.thumb);
        }

        @Override
        public int getItemCount() {
            return mList == null ? 0 : mList.size();
        }

        public class ViewHolder extends RecyclerView.ViewHolder {
            final ImageView thumb;
            final TextView text;
            final TextView badge;
            final TextView meta;
            final ImageView star;
            final ImageView select;

            public ViewHolder(View itemView) {
                super(itemView);
                thumb = itemView.findViewById(R.id.thumb);
                text = itemView.findViewById(R.id.text);
                badge = itemView.findViewById(R.id.tv_badge);
                meta = itemView.findViewById(R.id.tv_meta);
                star = itemView.findViewById(R.id.iv_star);
                select = itemView.findViewById(R.id.iv_select);
            }

            void bind(Question q, int imgCount, boolean hasText) {
                // 标题：有文本用文本，纯图片题用「图片题 · N 张」
                String title;
                SpannableString titleSpan;
                if (hasText) {
                    title = q.content.trim().replace('\n', ' ');
                    titleSpan = highlight(title);
                } else if (imgCount > 0) {
                    title = "图片题 · " + imgCount + " 张";
                    titleSpan = new SpannableString(title);
                } else {
                    title = "（空题目）";
                    titleSpan = new SpannableString(title);
                }
                text.setText(titleSpan);

                // 首图：宽度撑满卡片、高度随图比例；没有图则整块 GONE
                String firstImage = imgCount > 0 ? q.contentImages.get(0) : null;
                if (firstImage != null) {
                    thumb.setVisibility(View.VISIBLE);
                    ImageLoader.bindGridThumb(itemView.getContext(), thumb, firstImage, colImgPx);
                } else {
                    thumb.setVisibility(View.GONE);
                    ImageLoader.releaseThumb(thumb);
                }

                // 等级徽章：已斩题显示「斩」
                String status = q.status == null ? "E" : q.status;
                if (q.excluded) {
                    badge.setText("斩");
                    badge.setBackgroundTintList(ColorStateList.valueOf(ContextCompat.getColor(itemView.getContext(), R.color.text_secondary)));
                } else {
                    badge.setText(status);
                    badge.setBackgroundTintList(ColorStateList.valueOf(
                            ContextCompat.getColor(itemView.getContext(),
                                    QuestionStorage.statusColorRes(status))));
                }

                // 副信息：N 张图 · 到期情况 · 上次更新
                StringBuilder sb = new StringBuilder();
                if (imgCount > 0) sb.append(imgCount).append(" 张图");
                if (sb.length() > 0) sb.append(" · ");
                sb.append(QuestionStorage.dueText(itemView.getContext(), q));
                if (!q.excluded) {
                    long days = QuestionStorage.daysSince(itemView.getContext(), q);
                    sb.append(" · ").append(days <= 0 ? "今天更新" : days + " 天前更新");
                }

                meta.setText(sb.toString());

                // 星标：已收藏金色实心，未收藏灰色描边；多选态下让位给勾选圈，不显示也不可点
                star.setImageResource(q.favorite ? R.drawable.ic_star_filled : R.drawable.ic_star_outline);
                star.setContentDescription(q.favorite ? "取消收藏" : "收藏");
                star.setVisibility(multiMode ? View.INVISIBLE : View.VISIBLE);
                star.setClickable(!multiMode);

                // 勾选圈：多选态浮在卡片右上角，选中/未选中两态
                if (multiMode) {
                    select.setVisibility(View.VISIBLE);
                    boolean picked = selectedIds.contains(q.id);
                    select.setImageResource(picked
                            ? R.drawable.bg_select_circle_on
                            : R.drawable.bg_select_circle_off);
                    select.setContentDescription(picked ? "已选中" : "未选中");
                } else {
                    select.setVisibility(View.GONE);
                }
            }
        }

        /** 命中词标橙色加粗 */
        private SpannableString highlight(String title) {
            SpannableString span = new SpannableString(title);
            if (tokens.isEmpty()) return span;

            String lower = title.toLowerCase(Locale.getDefault());
            for (String t : tokens) {
                int idx = lower.indexOf(t);
                while (idx >= 0) {
                    span.setSpan(new ForegroundColorSpan(ContextCompat.getColor(QuestionBankActivity.this, R.color.highlight_match)), idx, idx + t.length(),
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    span.setSpan(new StyleSpan(Typeface.BOLD), idx, idx + t.length(),
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    idx = lower.indexOf(t, idx + t.length());
                }
            }
            return span;
        }
    }
}
