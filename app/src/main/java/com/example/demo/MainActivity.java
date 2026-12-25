package com.example.demo;

import android.app.Dialog;
import android.content.Intent;
import android.graphics.Rect;
import android.os.Bundle;
import android.util.DisplayMetrics;
import android.view.TouchDelegate;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Set;

public class MainActivity extends AppCompatActivity {

    private static final String KEY_HELP_DIALOG = "help_dialog_open";
    /** 柱图用法弹窗打开态：旋转重建后保留 */
    private static final String KEY_CHART_HELP = "chart_help_open";
    /** 柱图菜单打开态：旋转重建后保留 */
    private static final String KEY_CHART_MENU = "chart_menu_open";
    /** 柱图选中格所在日期（绝对天序号）：跨旋转、切柱宽、切题库都按日期认，别用下标 */
    private static final String KEY_CHART_SELECTED_DAY = "chart_selected_day";
    /** 柱图视口左端所在日期（绝对天序号，含小数）：同上，旋转重建后别把用户滑到的地方弹回今天 */
    private static final String KEY_CHART_VIEW_DAY = "chart_view_day";

    private boolean bankEmpty = false;
    /** 上一次点「开始复习」的时间：连点会叠出两个复习页，各自持有一份会话副本 */
    private long lastReviewStartAt = 0;
    private static final long REVIEW_START_DEBOUNCE_MS = 600;
    /** 复习量弹窗：与设置页共用同一控制器，变更后回刷今日进度行 */
    private final BudgetDialogController budgetController = new BudgetDialogController();
    /** 帮助弹窗打开态：跨旋转重建留存，关闭后清标记避免误唤醒 */
    private boolean helpOpen = false;
    /** 柱图用法弹窗打开态：同上 */
    private boolean chartHelpOpen = false;
    /** 柱图菜单打开态：同上 */
    private boolean chartMenuOpen = false;
    /** 柱图选中格（时间轴绝对下标）；-1 = 未选中。真正可信的是 chartSelectedDay，这个只是换算结果 */
    private int chartSelected = -1;
    /** 选中格对应的日期；Long.MIN_VALUE = 没选。切题库/跨日/换柱宽都靠它重新定位 */
    private long chartSelectedDay = Long.MIN_VALUE;
    /** 视口左端对应的日期（绝对天序号，含小数）：用户滑到哪就记哪，与题库和柱宽都无关 */
    private double chartViewDay = Double.NaN;
    /** 还没机会应用的视口锚点（旋转重建时从 Bundle 读回来的），应用一次就清掉 */
    private double pendingViewDay = Double.NaN;
    /** 上次渲染的时间轴起点与长度、柱宽、题库：任一变了下一次就得按日期重新定位 */
    private long chartAxisStart = Long.MIN_VALUE;
    private int chartAxisLength = -1;
    private int chartAxisCells = -1;
    private String chartAxisBank;
    /** 视口还原时布局未完成的补试次数：别为了等布局而无限重投 */
    private int viewDayRetry;
    private DueChartView chart;
    private TextView chartTip;
    /** 当前时间轴与「今天」在第几格：提示条、点击换算、「回今天」都用它 */
    private Timeline chartTimeline;
    private int chartTodayIndex = -1;
    /** 过去视图的数据缓存：同一次刷新里柱图和提示条共用一份，别重复解析会话文件 */
    private List<ReviewDailyBucketUtil.Entry> pastCache;
    private long pastCacheDay = Long.MIN_VALUE;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        UiInsets.apply(this);
        // 手机状态栏本身就有 47dp 左右（挖孔屏），状态栏下面再留 16dp 会显得上方空一大块；
        // 收一档顶部内边距，让信息卡更贴近状态栏。平板状态栏只有 24dp，保持原样。
        if (getResources().getConfiguration().screenWidthDp < 600) {
            View homeContent = findViewById(R.id.home_content);
            int pad = Math.round(6 * getResources().getDisplayMetrics().density);
            homeContent.setPadding(homeContent.getPaddingLeft(), pad,
                    homeContent.getPaddingRight(), homeContent.getPaddingBottom());
        }

        // 启动维护（会话文件名迁移、孤儿图/缩略图清理，后者一天最多一次）全放后台线程，别拖慢首屏
        new Thread(() -> {
            SessionStorage.prepare(this);
            QuestionStorage.sweepImagesIfDue(this);
        }, "startup-maintenance").start();

        chart = findViewById(R.id.due_chart);
        chartTip = findViewById(R.id.tv_chart_tip);
        if (savedInstanceState != null) {
            chartSelectedDay = savedInstanceState.getLong(KEY_CHART_SELECTED_DAY, Long.MIN_VALUE);
            chartSelected = -1;   // 下标由日期在 renderDueChart 里换算，重建后下标不可信
            pendingViewDay = savedInstanceState.getDouble(KEY_CHART_VIEW_DAY, Double.NaN);
        }
        chart.setOnBucketSelectedListener(index -> {
            chartSelected = index;
            chartSelectedDay = (chartTimeline != null && index >= 0 && index < chartTimeline.length)
                    ? chartTimeline.dayAt(index) : Long.MIN_VALUE;
            showChartTip();
        });

        refreshHome();

        // 今日完成行：点击弹出与设置页一致的复习量选择弹窗，变更后回刷进度
        View todayRow = findViewById(R.id.tv_today_main);
        View todaySub = findViewById(R.id.tv_today_sub);
        Runnable openBudget = () ->
                budgetController.showBudgetDialog(this, this::refreshHome);
        todayRow.setOnClickListener(v -> openBudget.run());
        // 待复习行：改成「查看清单」——直接进题目列表并预选「待复习」，改每日目标仍走上面那行
        todaySub.setOnClickListener(v -> {
            Intent i = new Intent(this, QuestionBankActivity.class);
            i.putExtra(QuestionBankActivity.EXTRA_PRESET_CAT, QuestionBankActivity.PRESET_CAT_DUE);
            startActivity(i);
        });

        budgetController.restore(savedInstanceState, this, this::refreshHome);

        findViewById(R.id.btn_help).setOnClickListener(v -> showHelpDialog());

        // 「柱图菜单」：柱宽与用法说明都在这一个入口里；未来 / 过去靠滑动方向区分，不再切模式
        findViewById(R.id.tv_due_title).setOnClickListener(v -> showChartMenu());

        // 时间轴可以滑很远，「回今天」只在今天那格跑出视口时出现
        findViewById(R.id.tv_chart_today).setOnClickListener(v -> scrollToToday());
        HorizontalScrollView chartScroll = findViewById(R.id.due_chart_scroll);
        chartScroll.setOnScrollChangeListener((v, sx, sy, oldSx, oldSy) -> {
            syncViewDayFromScroll();
            updateTodayChip();
        });

        // 旋转重建后恢复柱图菜单；仅系统重建（savedInstanceState 非空）时执行
        if (savedInstanceState != null && savedInstanceState.getBoolean(KEY_CHART_MENU, false)) {
            showChartMenu();
        }

        // 旋转重建后恢复柱图用法弹窗；仅系统重建（savedInstanceState 非空）时执行
        if (savedInstanceState != null && savedInstanceState.getBoolean(KEY_CHART_HELP, false)) {
            showChartHelpDialog();
        }

        // 旋转重建后恢复帮助弹窗；仅系统重建（savedInstanceState 非空）时执行
        if (savedInstanceState != null && savedInstanceState.getBoolean(KEY_HELP_DIALOG, false)) {
            showHelpDialog();
        }

        findViewById(R.id.btn_review).setOnClickListener(v -> {
            if (bankEmpty) {
                Toast.makeText(this, "当前题库还没有题目，先添加新题吧", Toast.LENGTH_SHORT).show();
                return;
            }
            // 连点会叠出两个复习页：两个实例各持一份会话副本，一个做完、另一个退出时会把归档写回「可继续」
            long now = System.currentTimeMillis();
            if (now - lastReviewStartAt < REVIEW_START_DEBOUNCE_MS) return;
            lastReviewStartAt = now;
            startActivity(new Intent(this, ReviewActivity.class));
        });
        findViewById(R.id.btn_add).setOnClickListener(v ->
                startActivity(new Intent(this, AddQuestionActivity.class))
        );
        findViewById(R.id.btn_bank).setOnClickListener(v ->
                startActivity(new Intent(this, QuestionBankActivity.class))
        );

        findViewById(R.id.ic_setting).setOnClickListener(v -> {
            startActivity(new Intent(this, SettingsActivity.class));
        });
        // 顶部当前题库 → 题库管理页
        findViewById(R.id.tv_current_bank).setOnClickListener(v -> {
            startActivity(new Intent(this, SaveManageActivity.class));
        });

        // 复习记录：随时可查看已归档的复习足迹
        findViewById(R.id.btn_history).setOnClickListener(v ->
                startActivity(new Intent(this, ReviewHistoryActivity.class))
        );

        // 备份提示：点一下去题库管理页，那里右上角是导出入口
        findViewById(R.id.tv_backup_hint).setOnClickListener(v ->
                startActivity(new Intent(this, SaveManageActivity.class))
        );

        // 打卡文本：仅在满足资格时响应点击
        findViewById(R.id.tv_checkin).setOnClickListener(v -> onCheckinClick());
        // 日历入口：历史记录随时可查看（24h 模式下只读）
        findViewById(R.id.iv_checkin_calendar).setOnClickListener(v ->
                startActivity(new Intent(this, CheckinCalendarActivity.class))
        );

        // 两枚图标视觉仍 32dp，只把可点范围放宽到 40dp，避免手机上手点不中
        expandHitArea(findViewById(R.id.ic_setting), 40);
    }

    /** 把可点区域扩到 targetDp 见方，视觉与布局尺寸都不动（仅触摸判定外扩） */
    private void expandHitArea(View target, int targetDp) {
        if (target == null || !(target.getParent() instanceof View)) return;
        View parent = (View) target.getParent();
        float density = getResources().getDisplayMetrics().density;
        int targetPx = Math.round(targetDp * density);
        parent.post(() -> {
            Rect r = new Rect();
            target.getHitRect(r);
            if (r.width() <= 0 || r.height() <= 0) return;   // 不可见/未测量时跳过
            int dx = Math.max(0, (targetPx - r.width()) / 2);
            int dy = Math.max(0, (targetPx - r.height()) / 2);
            r.inset(-dx, -dy);
            parent.setTouchDelegate(new TouchDelegate(r, target));
        });
    }

    private void refreshHome() {
        pastCache = null;   // 每次刷新重新读会话，别拿上一次的缓存当新数据
        futureSeries = null;   // 到期分布同理，题目改过之后必须重算
        todayDestSeries = null;   // 今日完成去向与今日作答集合都跟着会话走，一起作废
        todayAnsweredCache = null;
        List<Question> all = QuestionStorage.loadAll(this);
        int total = all.size();
        // 两套口径：文案「待复习 N 道」= 今天该复习的全部（含逾期与 E 级）；柱图每格 = 那一天到期的新题
        int due = QuestionStorage.countDue(this);
        int budget = QuestionStorage.getDailyBudget(this);
        int done = QuestionStorage.getTodayDone(this);
        bankEmpty = total == 0;

        ((TextView) findViewById(R.id.tv_current_bank))
                .setText("当前题库：" + QuestionStorage.getCurrentBankName(this) + " ▾");

        TextView main = findViewById(R.id.tv_today_main);
        TextView sub = findViewById(R.id.tv_today_sub);
        ProgressBar progress = findViewById(R.id.progress_today);
        TextView emptyHint = findViewById(R.id.tv_empty_hint);

        // 这里按「全部题库合计」计数（打卡是全局一天一条，与题库无关），柱图「今」那格只算当前题库，
        // 两者口径不同，所以把范围标在数字后面，别让人以为柱图算错了
        if (budget <= 0) {
            main.setText("今日已完成 " + done + " 道（全库 · 不限量）");
            sub.setText(HomeSubtitleUtil.dueLine(due));
            progress.setMax(Math.max(1, due));
            progress.setProgress(Math.min(done, due));
        } else if (done >= budget) {
            // 日目标只是建议值：队列按到期全集给，所以可能超额，文案别显示成 25 / 20 这种看着像算错的数字
            main.setText(done > budget
                    ? "今日已完成 " + done + " 道（目标 " + budget + " · 超额继续）"
                    : "今日目标已完成 " + done + " / " + budget + "（全库）");
            sub.setText(HomeSubtitleUtil.dueLine(due));
            progress.setMax(budget);
            progress.setProgress(budget);
        } else {
            main.setText("今日已完成 " + done + " / " + budget + "（全库）");
            sub.setText(HomeSubtitleUtil.dueLine(due));
            progress.setMax(budget);
            progress.setProgress(done);
        }

        emptyHint.setVisibility(bankEmpty ? View.VISIBLE : View.GONE);
        findViewById(R.id.btn_review).setAlpha(bankEmpty ? 0.5f : 1f);

        renderCheckin(budget, done, due);
        renderDueChart(total);
        renderBackupHint(total);
    }

    // ==================== 到期柱图 ====================

    /** 一屏几格（柱宽档位）；天数不设档，能滑到哪由时间轴长度决定 */
    private int chartCells() {
        return SettingsActivity.getChartCells(this);
    }

    private long chartToday() {
        return ReviewDailyBucketUtil.dayOf(System.currentTimeMillis());
    }

    /** 时间轴：起点日 + 格数；格下标 = 日 − 起点日，标签、提示、点击都靠它换算 */
    private static final class Timeline {
        final long startDay;
        final int length;

        Timeline(long startDay, int length) {
            this.startDay = startDay;
            this.length = Math.max(1, length);
        }

        long dayAt(int index) {
            return startDay + index;
        }
    }

    /** 未来视图最多看到第 60 天：S 级间隔 30 天 + 7 天空白缓冲后仍有余量，再远必然全空 */
    private static final int FUTURE_MAX_OFFSET = 60;

    private int[] futureSeries;
    private long futureSeriesDay = Long.MIN_VALUE;
    /** 与柱图 data 同轴的「其中来自今天完成」：chartData 顺手填，renderDueChart 直接交给视图 */
    private int[] lastDestData;

    /** 今日完成去向（与未来窗口同下标）：只给柱顶叠加段与提示条归因用 */
    private int[] todayDestSeries;
    private long todayDestDay = Long.MIN_VALUE;
    /** 当前题库今天作答过的题目 id（记得/模糊/不会，同题只算一次） */
    private Set<String> todayAnsweredCache;
    private long todayAnsweredDay = Long.MIN_VALUE;

    /** 未来到期分布（下标 = 距今天数）：一次算到上限，窗口终点由它推出来 */
    private int[] futureSeries() {
        long today = chartToday();
        if (futureSeries == null || futureSeriesDay != today) {
            futureSeries = QuestionStorage.dueBuckets(this, FUTURE_MAX_OFFSET + 1);
            futureSeriesDay = today;
        }
        return futureSeries;
    }

    /** 今日完成去向：与未来窗口同长度、同缓存寿命；今天一批题答完后今天之内只需算一次 */
    private int[] todayDestSeries() {
        long today = chartToday();
        if (todayDestSeries == null || todayDestDay != today) {
            todayDestSeries = QuestionStorage.todayDestBuckets(this, FUTURE_MAX_OFFSET + 1,
                    todayAnsweredIds());
            todayDestDay = today;
        }
        return todayDestSeries;
    }

    /** 当前题库今天作答过（记得/模糊/不会）的题目 id；跳过与斩题不算，同题当天只算一次（取最后一答） */
    private Set<String> todayAnsweredIds() {
        long today = chartToday();
        if (todayAnsweredCache != null && todayAnsweredDay == today) return todayAnsweredCache;
        Set<String> out = new java.util.HashSet<>();
        String bankId = QuestionStorage.getCurrentBankId(this);
        if (bankId != null) {
            for (ReviewSession s : SessionStorage.loadAll(this)) {
                if (s == null || !bankId.equals(s.bankId) || s.items == null) continue;
                for (ReviewSession.Item it : s.items) {
                    if (it == null || it.questionId == null || it.answeredAt <= 0) continue;
                    if (!ReviewDailyBucketUtil.countsAsReview(it.result)) continue;
                    if (ReviewDailyBucketUtil.dayOf(it.answeredAt) != today) continue;
                    out.add(it.questionId);
                }
            }
        }
        todayAnsweredCache = out;
        todayAnsweredDay = today;
        return out;
    }

    /**
     * 一根连续时间轴：左端到最早记录前 3 天（保底今天−7），右端到最远到期 +7 天（保底 +30、上限 +60）。
     * 今天在轴上，左边是已完成、右边是待到期，往左往右都能一直滑。
     */
    private Timeline chartTimeline() {
        long today = chartToday();
        long earliest = today;
        for (ReviewDailyBucketUtil.Entry e : pastEntries()) earliest = Math.min(earliest, e.day);
        long start = Math.min(today - 7, earliest - 3);
        if (start > today) start = today;
        int[] series = futureSeries();
        int last = 0;
        for (int i = 1; i < series.length; i++) if (series[i] > 0) last = i;
        int endOffset = Math.min(FUTURE_MAX_OFFSET, Math.max(last, 30) + 7);
        return new Timeline(start, (int) (today + endOffset - start) + 1);
    }

    /** 左半边（含今天）用「那天复习了多少」，右半边用「那天会到期多少」，今天两种都有、取复习量 */
    private int[] chartData(Timeline t) {
        long today = chartToday();
        // buckets 的下标 days-1 是今天，要和时间轴下标按「距今天数」对齐
        int[] past = ReviewDailyBucketUtil.buckets(pastEntries(), today, t.length);
        int[] series = futureSeries();
        // 设置里关掉「今日完成去向」时整段不算，也就不画那层叠色
        boolean destOn = SettingsActivity.isTodayDestEnabled(this);
        int[] dest = destOn ? todayDestSeries() : null;
        int todayIndex = (int) (today - t.startDay);
        int[] data = new int[t.length];
        // 与 data 同轴的「其中来自今天完成」：过去那半永远是 0，未来按同一 offset 取
        int[] destData = new int[t.length];
        for (int i = 0; i < t.length; i++) {
            if (i <= todayIndex) {
                int back = (int) (today - t.dayAt(i));
                data[i] = (back >= 0 && back < past.length) ? past[past.length - 1 - back] : 0;
                continue;
            }
            long offset = t.dayAt(i) - today;
            data[i] = (offset < series.length) ? series[(int) offset] : 0;
            destData[i] = (dest != null && offset < dest.length) ? dest[(int) offset] : 0;
        }
        lastDestData = destData;
        return data;
    }

    /** 标签：今 / 明 / 昨 固定；一周内用单字星期，超过一周换 M/d（否则滑远了全是重复的星期几） */
    private String[] chartLabels(Timeline t, int cells) {
        String[] labels = new String[t.length];
        Calendar cal = Calendar.getInstance();
        long today = chartToday();
        String week = "日一二三四五六";
        for (int i = 0; i < t.length; i++) {
            long day = t.dayAt(i);
            cal.setTimeInMillis(ReviewDailyBucketUtil.noonOf(day));
            boolean near = Math.abs(day - today) < 7;
            if (day == today) {
                labels[i] = "今";
            } else if (day == today + 1) {
                labels[i] = "明";
            } else if (day == today - 1) {
                labels[i] = "昨";
            } else if (near && cells <= SettingsActivity.CHART_CELLS_LOOSE) {
                labels[i] = String.valueOf(week.charAt(cal.get(Calendar.DAY_OF_WEEK) - 1));
            } else {
                labels[i] = (cal.get(Calendar.MONTH) + 1) + "/" + cal.get(Calendar.DAY_OF_MONTH);
            }
        }
        return labels;
    }

    /** 只统计当前题库的作答；只认记得 / 模糊 / 不会，按天切窗口由 buckets 负责 */
    private List<ReviewDailyBucketUtil.Entry> pastEntries() {
        long today = chartToday();
        if (pastCache != null && pastCacheDay == today) return pastCache;
        List<ReviewDailyBucketUtil.Entry> out = new ArrayList<>();
        String bankId = QuestionStorage.getCurrentBankId(this);
        if (bankId != null) {
            for (ReviewSession s : SessionStorage.loadAll(this)) {
                if (s == null || !bankId.equals(s.bankId) || s.items == null) continue;
                for (ReviewSession.Item it : s.items) {
                    if (it == null || it.questionId == null || it.answeredAt <= 0) continue;
                    out.add(new ReviewDailyBucketUtil.Entry(
                            it.answeredAt, it.questionId, it.result, it.redo));
                }
            }
        }
        out.sort((a, b) -> Long.compare(a.time, b.time));
        pastCache = out;
        pastCacheDay = today;
        return out;
    }

    private void renderDueChart(int total) {
        View section = findViewById(R.id.due_section);
        if (!SettingsActivity.isDueChartEnabled(this)) {
            // 设置里关掉：整块收起，选中态一并清掉，别留一个看不见的选中格
            section.setVisibility(View.GONE);
            chartTimeline = null;
            chartAxisStart = Long.MIN_VALUE;   // 轴收起了，下次出现按日期重新摆
            chartAxisLength = -1;
            chartSelected = -1;
            chart.setSelected(-1);
            chartTip.setVisibility(View.GONE);
            updateTodayChip();
            return;
        }
        int cells = chartCells();
        Timeline t = chartTimeline();
        int[] data = chartData(t);
        int sum = 0;
        for (int c : data) sum += c;
        // 题库空、轴上又一条记录都没有时才整块收起
        boolean show = total > 0 || sum > 0;
        section.setVisibility(show ? View.VISIBLE : View.GONE);
        if (!show) {
            chartTimeline = null;
            chartAxisStart = Long.MIN_VALUE;   // 同上：轴收起期间的位置记忆失效，下次按日期重算
            chartAxisLength = -1;
            chartSelected = -1;
            chart.setSelected(-1);
            chartTip.setVisibility(View.GONE);
            updateTodayChip();
            return;
        }
        // 位置和选中都按「日期」认：题库、轴长、柱宽任一变都要重算，下标/像素在这里不可信
        String bank = QuestionStorage.getCurrentBankId(this);
        boolean bankChanged = chartAxisBank != null && !chartAxisBank.equals(bank);
        boolean remap = bankChanged || chartAxisStart != t.startDay || chartAxisLength != t.length
                || chartAxisCells != cells || !Double.isNaN(pendingViewDay);
        // 必须趁旧轴还在，把「现在看的是哪天」按旧轴记下来：新轴一量，ScrollView 会把 scrollX 夹一下，
        // 滚动回调随后就会用夹过的像素改写位置，等布局完再取值拿到的已经是别的日子
        if (remap && Double.isNaN(pendingViewDay)) pendingViewDay = captureViewDay();
        chartAxisStart = t.startDay;
        chartAxisLength = t.length;
        chartAxisCells = cells;
        chartAxisBank = bank;
        chartTimeline = t;
        chartTodayIndex = (int) (chartToday() - t.startDay);
        if (bankChanged) {
            // 换了题库就不再沿用上一个库选中的那天：那边有记录，这边可能一条都没有
            chartSelected = -1;
            chartSelectedDay = Long.MIN_VALUE;
        }
        chartSelected = indexOfDay(t, chartSelectedDay);
        String title = "到期 / 复习量";
        TextView tvTitle = findViewById(R.id.tv_due_title);
        tvTitle.setText(title + " ▾");
        tvTitle.setContentDescription(title + " · 点此切换柱宽或看说明");
        chart.setContentPrefix("复习量与到期量：");
        chart.setCellsPerScreen(cells);
        chart.setDays(t.length);
        chart.setTodayIndex(chartTodayIndex);
        chart.setLabels(chartLabels(t, cells));
        chart.setData(data);
        // 紧跟在 setData 后面：setData 会把叠加段清零，顺序反了就没有叠色
        chart.setTodaySource(lastDestData);
        chart.setChecked(chartChecked(t));
        chart.setSelected(chartSelected);
        applyChartScroll(remap);
        showChartTip();
        updateTodayChip();
    }

    /**
     * 每格「那天是否打过卡」：打卡是全局一天一条，与题库无关，所以切题库后勾不变。
     * 每次都重读 checkins.json（文件很小）：打卡 / 删打卡之后主页要立刻反映。
     */
    private boolean[] chartChecked(Timeline t) {
        boolean[] out = new boolean[t.length];
        long today = chartToday();
        Set<String> keys = CheckinStorage.loadKeySet(this);
        if (keys == null || keys.isEmpty()) return out;
        for (int i = 0; i < t.length; i++) {
            long day = t.dayAt(i);
            // 未来不可能有打卡，后面的格子直接不看
            if (day > today) break;
            out[i] = keys.contains(CheckinStorage.dateKeyOf(ReviewDailyBucketUtil.noonOf(day)));
        }
        return out;
    }

    /**
     * 横滑位置：全程按「视口左端是哪一天」认。
     * 轴长变了（切题库、跨日、到期量变化）、柱宽切了、旋转重建回来了，都按日期重新摆；
     * 普通刷新（同一根轴、同一柱宽）不动，用户滑到哪就停在哪。
     */
    private void applyChartScroll(boolean remap) {
        if (!remap) return;
        HorizontalScrollView scroll = findViewById(R.id.due_chart_scroll);
        if (scroll == null) return;
        scroll.post(() -> {
            scrollToViewDay(scroll);
            updateTodayChip();
        });
    }

    /**
     * 把视口左端摆到锚点日期。
     * 锚点落在新轴之外：夹到那一侧的端点——宁可停在那个库能显示的最早/最晚一天，
     * 也不要把正在看过去的人扔回今天；只有压根没有锚点（首帧、轴刚出现）才用「今天在第 2 格」。
     */
    private void scrollToViewDay(HorizontalScrollView scroll) {
        if (chart == null || chartTimeline == null) return;
        int len = chartTimeline.length;
        if (len <= 0) return;
        if (chart.getWidth() <= 0) {
            // 布局还没完成（首次进入、刚从后台回来）：等一帧再来，别把锚点丢了
            if (viewDayRetry++ < 30) scroll.postDelayed(() -> scrollToViewDay(scroll), 32);
            return;
        }
        viewDayRetry = 0;
        int chartWidth = chart.getWidth();
        double cell = chartWidth / (double) len;
        if (cell <= 0) return;
        double target = Double.isNaN(pendingViewDay) ? chartViewDay : pendingViewDay;
        int idx = ChartAnchorUtil.indexFor(target, chartTimeline.startDay, len, todayAnchorIndex());
        pendingViewDay = Double.NaN;
        int max = Math.max(0, chartWidth - scroll.getWidth());
        int x = Math.max(0, Math.min(max, (int) Math.round(cell * idx)));
        scroll.scrollTo(x, 0);
        // 存夹取之后的真实位置：否则滑到最右端时记下的日期比实际能看到的那天还远
        chartViewDay = ChartAnchorUtil.dayAt(x, chartWidth, chartTimeline.startDay, len);
    }

    /** 「今天在第 2 格」对应的左端格号：左边留一格昨天当参照 */
    private int todayAnchorIndex() {
        int len = chartTimeline == null ? 0 : chartTimeline.length;
        if (len <= 0) return 0;
        int idx = chartTodayIndex <= 1 ? Math.max(0, chartTodayIndex) : chartTodayIndex - 1;
        return Math.max(0, Math.min(len - 1, idx));
    }

    /** 日期 → 轴上下标；没选中或那天不在轴上返回 -1 */
    private int indexOfDay(Timeline t, long day) {
        if (t == null || day == Long.MIN_VALUE) return -1;
        long idx = day - t.startDay;
        return (idx < 0 || idx >= t.length) ? -1 : (int) idx;
    }

    /** 记下用户滑到的那天：柱宽、题库、屏幕方向怎么变，语义都不丢 */
    private void syncViewDayFromScroll() {
        // 正在还原锚点时别被滚动回调改写：换轴瞬间 ScrollView 会先把 scrollX 夹一下，
        // 那一下的像素属于新轴，用它算出来的「日子」是假的
        if (!Double.isNaN(pendingViewDay)) return;
        double day = captureViewDay();
        if (!Double.isNaN(day)) chartViewDay = day;
    }

    /** 按当前轴与当前像素读出左端是哪一天；轴或宽度还没就绪时返回 NaN */
    private double captureViewDay() {
        HorizontalScrollView scroll = findViewById(R.id.due_chart_scroll);
        if (scroll == null || chart == null || chartTimeline == null) return Double.NaN;
        return ChartAnchorUtil.dayAt(scroll.getScrollX(), chart.getWidth(),
                chartTimeline.startDay, chartTimeline.length);
    }

    /** 让今天落在视口第 2 格所需的 scrollX（最左端就是他自己的位置） */
    private int todayScrollX(HorizontalScrollView scroll) {
        if (chartTimeline == null || chart.getWidth() <= 0 || chartTodayIndex <= 1) return 0;
        float cell = chart.getWidth() / (float) chartTimeline.length;
        int max = Math.max(0, chart.getWidth() - scroll.getWidth());
        return Math.min(max, Math.round(cell * (chartTodayIndex - 1)));
    }

    /** 「回今天」只在今天那格被滑出视口时出现，避免滑远之后失去参照 */
    private void updateTodayChip() {
        TextView chip = findViewById(R.id.tv_chart_today);
        HorizontalScrollView scroll = findViewById(R.id.due_chart_scroll);
        if (chip == null || scroll == null) return;
        if (chartTimeline == null || chart.getWidth() <= 0 || chartTodayIndex < 0) {
            chip.setVisibility(View.GONE);
            return;
        }
        float cell = chart.getWidth() / (float) chartTimeline.length;
        float left = cell * chartTodayIndex;
        float right = left + cell;
        boolean visible = left >= scroll.getScrollX() - 1
                && right <= scroll.getScrollX() + scroll.getWidth() + 1;
        chip.setVisibility(visible ? View.GONE : View.VISIBLE);
    }

    /** 把今天摆回视口（未来仍能继续往右滑，过去往左滑），顺手选中今天，回来就能看到当天的构成 */
    private void scrollToToday() {
        HorizontalScrollView scroll = findViewById(R.id.due_chart_scroll);
        if (scroll == null) return;
        if (chartTimeline != null && chartTodayIndex >= 0 && chartTodayIndex < chartTimeline.length) {
            chartSelected = chartTodayIndex;
            chartSelectedDay = chartTimeline.dayAt(chartTodayIndex);
            chart.setSelected(chartSelected);
            showChartTip();
        }
        scroll.smoothScrollTo(todayScrollX(scroll), 0);
    }

    private void showChartTip() {
        Timeline t = chartTimeline;
        if (t == null || chartSelected < 0 || chartSelected >= t.length) {
            chartTip.setVisibility(View.GONE);
            return;
        }
        long today = chartToday();
        long day = t.dayAt(chartSelected);
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(ReviewDailyBucketUtil.noonOf(day));
        String date = (cal.get(Calendar.MONTH) + 1) + "/" + cal.get(Calendar.DAY_OF_MONTH);
        if (day == today) {
            // 与柱高同口径：先说今天复习了多少，再把「今天还欠多少」挂到末尾补充
            int[] kinds = QuestionStorage.todayBreakdown(this);
            int total = QuestionStorage.countDue(this);
            int overdue = Math.max(0, total - kinds[TodayBreakdownUtil.DUE_TODAY]
                    - kinds[TodayBreakdownUtil.ADDED_TODAY]
                    - kinds[TodayBreakdownUtil.NOT_PASSED_TODAY]);
            // 待复习为 0 时并进第一行收短；不为 0 时另起一行完整列四类，免得长句折成乱糟糟的两行
            chartTip.setText(pastTipText(day, cal, date)
                    + TodayBreakdownUtil.tipTail(total,
                    kinds[TodayBreakdownUtil.DUE_TODAY],
                    kinds[TodayBreakdownUtil.ADDED_TODAY],
                    kinds[TodayBreakdownUtil.NOT_PASSED_TODAY],
                    overdue));
            chartTip.setVisibility(View.VISIBLE);
            return;
        }
        if (day < today) {
            showPastChartTip(day, cal, date);
            return;
        }
        String when = (day == today + 1)
                ? "明天"
                : "周" + "日一二三四五六".charAt(cal.get(Calendar.DAY_OF_WEEK) - 1);
        int count = chart.countAt(chartSelected);
        int fromToday = chart.sourceAt(chartSelected);
        String text = when + "（" + date + "）" + relDay(day, today) + " · " + count + " 道到期";
        if (fromToday > 0 && SettingsActivity.isTodayDestEnabled(this)) {
            text += "（其中今天完成排来 " + fromToday + " 道）";
        }
        chartTip.setText(text);
        chartTip.setVisibility(View.VISIBLE);
    }

    /** 与今天差几天：「 · 3 天前」/「 · 2 天后」；就是今天则不加 */
    private String relDay(long day, long today) {
        long diff = day - today;
        if (diff == 0) return "";
        return " · " + Math.abs(diff) + (diff > 0 ? " 天后" : " 天前");
    }

    /** 今天之前那半边的提示条：那天复习了几题、三档各多少；没有记录时明说，避免看着像加载失败 */
    private void showPastChartTip(long day, Calendar cal, String date) {
        chartTip.setText(pastTipText(day, cal, date));
        chartTip.setVisibility(View.VISIBLE);
    }

    /** 复习量口径的提示文本：今天那格也复用它，保证柱高、数字、提示三处同口径 */
    private String pastTipText(long day, Calendar cal, String date) {
        long today = chartToday();
        String when;
        if (day == today) {
            when = "今天";
        } else if (day == today - 1) {
            when = "昨天";
        } else {
            when = "周" + "日一二三四五六".charAt(cal.get(Calendar.DAY_OF_WEEK) - 1);
        }
        int[] detail = ReviewDailyBucketUtil.detail(pastEntries(), day);
        String base = when + "（" + date + "）" + relDay(day, today) + " · ";
        if (detail[0] <= 0) {
            return base + "没有复习记录";
        }
        // 记得 / 模糊 / 不会按首遍统计，三者之和 = 复习题数；回炉情况另挂一段，避免被当成重复计数
        String text = base + "复习 " + detail[0] + " 题 · 首遍 记得 " + detail[1]
                + " / 模糊 " + detail[2] + " / 不会 " + detail[3];
        if (detail[4] > 0) {
            text += " · 回炉 " + detail[4] + " 题" + (detail[5] == detail[4] ? "全答对" : "答对 " + detail[5]);
        }
        return text;
    }

    // ==================== 备份提示 ====================

    /** 只在题库非空、且超 30 天未备份（或题库建了 7 天还没备份过）时出现 */
    private void renderBackupHint(int total) {
        TextView hint = findViewById(R.id.tv_backup_hint);
        if (!SettingsActivity.isBackupHintEnabled(this)) {
            hint.setVisibility(View.GONE);
            return;
        }
        long now = System.currentTimeMillis();
        long lastExportAt = QuestionStorage.getLastExportAt(this);
        boolean hasRecord = lastExportAt > 0;
        long daysSinceExport = hasRecord
                ? Math.max(0, QuestionStorage.dayNumberLocal(now) - QuestionStorage.dayNumberLocal(lastExportAt))
                : 0;
        long bankAgeDays = Math.max(0, QuestionStorage.dayNumberLocal(now)
                - QuestionStorage.dayNumberLocal(QuestionStorage.getCurrentBankCreatedAt(this)));

        int state = BackupHintUtil.stateOf(hasRecord, daysSinceExport, bankAgeDays, total);
        if (state == BackupHintUtil.HIDE) {
            hint.setVisibility(View.GONE);
            return;
        }
        hint.setText(BackupHintUtil.textOf(hasRecord, daysSinceExport));
        hint.setTextColor(getColor(state == BackupHintUtil.EMPHASIS
                ? R.color.home_primary : R.color.text_secondary));
        hint.setVisibility(View.VISIBLE);
    }

    /** 打卡状态行：门禁关闭时以品牌名占位，仅保留日历历史入口 */
    private void renderCheckin(int budget, int done, int due) {
        View row = findViewById(R.id.checkin_row);
        TextView tv = findViewById(R.id.tv_checkin);
        boolean naturalOn = QuestionStorage.isNaturalDayEnabled(this);
        boolean checkinOn = QuestionStorage.isCheckinEnabled(this);
        row.setVisibility(View.VISIBLE);
        // 行可见后才有真实坐标，此时再把日历图标的热区放宽到 40dp
        expandHitArea(findViewById(R.id.iv_checkin_calendar), 40);

        if (!naturalOn || !checkinOn) {
            // 保留 weight 占位槽，日历图标仍靠右端；左侧以品牌名占位避免空白突兀
            tv.setVisibility(View.VISIBLE);
            tv.setText("CC错题本");
            tv.setTextColor(getColor(R.color.text_secondary));
            tv.setClickable(false);
            return;
        }
        tv.setVisibility(View.VISIBLE);
        boolean already = CheckinStorage.isCheckedToday(this);
        boolean eligible = CheckinStorage.isEligible(true, true, bankEmpty, budget, done, due, already);
        int streak = CheckinStorage.streakDays(
                CheckinStorage.loadKeySet(this), System.currentTimeMillis());

        if (already) {
            CheckinRecord rec = CheckinStorage.get(this, CheckinStorage.todayKey());
            int recorded = rec == null ? 0 : rec.done;
            if (rec != null && CheckinStorage.canUpdateDone(recorded, done)) {
                // 打卡后又做了题：这行变成「更新完成量」的入口，连续天数让位给可操作信息
                tv.setText("今日已打卡 ✓ · 又完成 " + (done - recorded) + " 道，点此更新");
                tv.setTextColor(getColor(R.color.detail_primary));
                tv.setClickable(true);
            } else {
                tv.setText("今日已打卡 ✓" + (streak > 0 ? " · 连续 " + streak + " 天" : ""));
                tv.setTextColor(getColor(R.color.state_success_text));
                tv.setClickable(false);
            }
        } else if (eligible) {
            tv.setText("今日打卡");
            tv.setTextColor(getColor(R.color.detail_primary));
            tv.setClickable(true);
        } else {
            tv.setText("完成目标或待复习清零后可打卡");
            tv.setTextColor(getColor(R.color.text_secondary));
            tv.setClickable(false);
        }
    }

    private void onCheckinClick() {
        int budget = QuestionStorage.getDailyBudget(this);
        int done = QuestionStorage.getTodayDone(this);
        int due = 0;
        for (Question q : QuestionStorage.loadAll(this)) {
            if (QuestionStorage.isDue(this, q)) due++;
        }
        boolean already = CheckinStorage.isCheckedToday(this);
        // 已打卡：只有完成量比打卡时多了才有动作，把这条记录补记为最新完成数
        if (already) {
            CheckinRecord rec = CheckinStorage.get(this, CheckinStorage.todayKey());
            if (rec != null && CheckinStorage.canUpdateDone(rec.done, done)
                    && CheckinStorage.updateDone(this, rec.dateKey, done)) {
                Toast.makeText(this, "已把今日打卡更新为 " + done + " 道", Toast.LENGTH_SHORT).show();
                refreshHome();
            }
            return;
        }
        boolean eligible = CheckinStorage.isEligible(
                QuestionStorage.isNaturalDayEnabled(this),
                QuestionStorage.isCheckinEnabled(this),
                bankEmpty, budget, done, due, already);
        if (!eligible) return;

        CheckinStorage.checkIn(this, done, budget, QuestionStorage.getCurrentBankName(this));
        Toast.makeText(this, "打卡成功，已记录今日", Toast.LENGTH_SHORT).show();
        refreshHome();
    }

    private void showHelpDialog() {
        String helpContent =
                "・E 级：新的错题，建议尽快完整重做一遍。\n" +
                "・E→S：复习间隔会延长。\n" +
                "・S 级：不会退出复习队列，如需退出可以斩题或删除。\n" +
                "・记得 / 模糊 / 不会 三个按钮请自评，决定复习间隔。\n" +
                "・建议结合具体学习情况决定复习与做新题的比例。\n" +
                "・数据全部存在本机，卸载会丢，记得导出 zip 备份。\n" +
                "联系作者：QQ2916388726";

        // 帮助文案比通用弹窗长：按屏幕高度放开可显示行数，矮屏仍回落到可滑动的 8 行
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int screenDp = (int) (dm.heightPixels / dm.density);
        int maxLines = Math.max(8, (screenDp - 220) / 28);
        Dialog dialog = AppDialog.info(this, "CC错题本 · 帮助说明", helpContent, null, maxLines);
        dialog.setOnDismissListener(d -> helpOpen = false);
        helpOpen = true;
    }

    /** 柱图菜单：只剩柱宽与用法说明；未来 / 过去合并成一根轴，靠滑动方向区分 */
    private void showChartMenu() {
        int cells = chartCells();
        String[] labels = new String[]{
                "柱宽：一屏 " + cells + " 格 ▸",
                "用法说明"
        };
        Runnable[] runs = new Runnable[]{
                this::showChartCellsDialog,
                this::showChartHelpDialog
        };
        Dialog dialog = AppDialog.actions(this, "主页柱图", "往右滑看未来到期，往左滑看过去复习", labels, runs, null);
        dialog.setOnDismissListener(d -> chartMenuOpen = false);
        chartMenuOpen = true;
    }

    /** 柱宽三档：一屏 7 / 10 / 14 格；格越少柱越粗、格越多看同一屏里的天数越多 */
    private void showChartCellsDialog() {
        int cells = chartCells();
        String[] labels = new String[]{
                (cells == SettingsActivity.CHART_CELLS_LOOSE ? "✓ " : "") + "宽松 · 一屏 7 格",
                (cells == SettingsActivity.DEFAULT_CHART_CELLS ? "✓ " : "") + "标准 · 一屏 10 格",
                (cells == SettingsActivity.CHART_CELLS_DENSE ? "✓ " : "") + "紧凑 · 一屏 14 格"
        };
        Runnable[] runs = new Runnable[]{
                () -> setChartCells(SettingsActivity.CHART_CELLS_LOOSE),
                () -> setChartCells(SettingsActivity.DEFAULT_CHART_CELLS),
                () -> setChartCells(SettingsActivity.CHART_CELLS_DENSE)
        };
        AppDialog.actions(this, "柱宽", "杆子越粗看得越清，越细则同一屏里天数越多；左右滑可以一直往前看", labels, runs, null);
    }

    private void setChartCells(int cells) {
        if (chartCells() == cells) return;
        SettingsActivity.setChartCells(this, cells);
        pastCache = null;
        // 选中格按日期保留：换柱宽只是像素变了，用户看的那天没变
        refreshHome();   // renderDueChart 里会按新柱宽把视口重新摆回同一天
    }

    /** 「柱图 · 用法」：一根轴左右两半各表示什么，并给一条安排复习计划的建议 */
    private void showChartHelpDialog() {
        String content =
                "今天在轴上：往右是未来的到期量，每格是那天预计到期的题数；点一格看当天构成。\n" +
                "往左是过去的复习量，每格是那天实际复习过的题数，同题当天只算一次、跳过不计；点一格看首遍的记得 / 模糊 / 不会，回炉另标。\n" +
                "整根轴只算当前题库，所以「今」那格是本题库今天复习的不同题数；顶上那行「今日已完成」是全部题库合计、答完一道算一道，两者不同源。\n" +
                "柱色：今天之前淡一档，今天之后正常，今天那格是主色。柱顶是打卡记号：蓝色 ✓ 是那天完成过打卡，灰色 ○ 是有复习没打卡（今天也一样），空着是没复习。\n" +
                (SettingsActivity.isTodayDestEnabled(this)
                        ? "未来柱顶部深一段，是「今天完成的题排到那一天」的部分：柱高和柱顶数字仍是那天的到期总数，点一格会在提示条里拆出「其中今天完成排来几道」。\n"
                        : "") +
                "柱宽在标题菜单里切 7 / 10 / 14 格；天数不限，滑远了点「回今天」回来。";

        Dialog dialog = AppDialog.info(this, "柱图怎么读", content);
        dialog.setOnDismissListener(d -> chartHelpOpen = false);
        chartHelpOpen = true;
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshHome();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        budgetController.saveInstanceState(outState);
        outState.putBoolean(KEY_HELP_DIALOG, helpOpen);
        outState.putBoolean(KEY_CHART_HELP, chartHelpOpen);
        outState.putBoolean(KEY_CHART_MENU, chartMenuOpen);
        outState.putLong(KEY_CHART_SELECTED_DAY, chartSelectedDay);
        // 位置按「左端是哪一天」存：柱宽或题库在重建前后不同也能落回同一天
        double viewDay = Double.isNaN(pendingViewDay) ? captureViewDay() : pendingViewDay;
        if (Double.isNaN(viewDay)) viewDay = chartViewDay;
        if (!Double.isNaN(viewDay)) chartViewDay = viewDay;
        outState.putDouble(KEY_CHART_VIEW_DAY, viewDay);
    }
}
