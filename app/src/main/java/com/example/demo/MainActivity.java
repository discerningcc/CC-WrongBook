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

public class MainActivity extends AppCompatActivity {

    private static final String KEY_HELP_DIALOG = "help_dialog_open";
    /** 柱图用法弹窗打开态：旋转重建后保留 */
    private static final String KEY_CHART_HELP = "chart_help_open";
    /** 柱图菜单打开态：旋转重建后保留 */
    private static final String KEY_CHART_MENU = "chart_menu_open";
    /** 柱图选中格：旋转重建后保留 */
    private static final String KEY_CHART_SELECTED = "chart_selected";
    /** 柱图模式：未来到期 / 过去复习量，存在设置里跨重启保留；柱宽另存设置项 */
    private static final int CHART_MODE_FUTURE = 0;
    private static final int CHART_MODE_PAST = 1;

    private boolean bankEmpty = false;
    /** 复习量弹窗：与设置页共用同一控制器，变更后回刷今日进度行 */
    private final BudgetDialogController budgetController = new BudgetDialogController();
    /** 帮助弹窗打开态：跨旋转重建留存，关闭后清标记避免误唤醒 */
    private boolean helpOpen = false;
    /** 柱图用法弹窗打开态：同上 */
    private boolean chartHelpOpen = false;
    /** 柱图菜单打开态：同上 */
    private boolean chartMenuOpen = false;
    /** 柱图选中格（时间轴绝对下标）；-1 = 未选中 */
    private int chartSelected = -1;
    private DueChartView chart;
    private TextView chartTip;
    /** 当前时间轴与「今天」在第几格：提示条、点击换算、「回今天」都用它 */
    private Timeline chartTimeline;
    private int chartTodayIndex = -1;
    /** 过去视图的数据缓存：同一次刷新里柱图和提示条共用一份，别重复解析会话文件 */
    private List<ReviewDailyBucketUtil.Entry> pastCache;
    private long pastCacheDay = Long.MIN_VALUE;
    /** 上次摆放视口时的模式与柱宽：只有它们变了才重置横滑位置 */
    private boolean chartScrollPast = false;
    private int chartScrollCells = -1;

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
            chartSelected = savedInstanceState.getInt(KEY_CHART_SELECTED, -1);
        }
        chart.setOnBucketSelectedListener(index -> {
            chartSelected = index;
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

        // 「柱图菜单」：切换未来 / 过去，用法说明保留在同一入口里
        findViewById(R.id.tv_due_title).setOnClickListener(v -> showChartMenu());

        // 时间轴可以滑很远，「回今天」只在今天那格跑出视口时出现
        findViewById(R.id.tv_chart_today).setOnClickListener(v -> scrollToToday());
        HorizontalScrollView chartScroll = findViewById(R.id.due_chart_scroll);
        chartScroll.setOnScrollChangeListener((v, sx, sy, oldSx, oldSy) -> updateTodayChip());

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

        if (budget <= 0) {
            main.setText("今日已完成 " + done + "（不限量）");
            sub.setText(HomeSubtitleUtil.dueLine(due));
            progress.setMax(Math.max(1, due));
            progress.setProgress(Math.min(done, due));
        } else if (done >= budget) {
            main.setText("今日目标已完成 " + done + " / " + budget);
            sub.setText(HomeSubtitleUtil.dueLine(due));
            progress.setMax(budget);
            progress.setProgress(budget);
        } else {
            main.setText("今日已完成 " + done + " / " + budget);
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

    /** 未来到期分布（下标 = 距今天数）：一次算到上限，窗口终点由它推出来 */
    private int[] futureSeries() {
        long today = chartToday();
        if (futureSeries == null || futureSeriesDay != today) {
            futureSeries = QuestionStorage.dueBuckets(this, FUTURE_MAX_OFFSET + 1);
            futureSeriesDay = today;
        }
        return futureSeries;
    }

    /** 未来时间轴：第 0 格是昨天（留一格上下文），第 1 格是今天；末端按「最远到期 +7、至少 30、上限 60」 */
    private Timeline futureTimeline() {
        int[] series = futureSeries();
        int last = 0;
        for (int i = 1; i < series.length; i++) if (series[i] > 0) last = i;
        int end = Math.min(FUTURE_MAX_OFFSET, Math.max(last, 30) + 7);
        return new Timeline(chartToday() - 1, end + 2);
    }

    /** 过去时间轴：最右是今天，往左至少 7 天；有更早的记录就回溯到最早记录前 3 天 */
    private Timeline pastTimeline() {
        long today = chartToday();
        long earliest = today;
        for (ReviewDailyBucketUtil.Entry e : pastEntries()) earliest = Math.min(earliest, e.day);
        long start = Math.min(today - 7, earliest - 3);
        if (start > today) start = today;
        return new Timeline(start, (int) (today - start) + 1);
    }

    /** 把「距今天数」的分布铺到时间轴上，昨天的格恒 0，超上限的部分不取 */
    private int[] futureData(Timeline t) {
        int[] series = futureSeries();
        long today = chartToday();
        int[] data = new int[t.length];
        for (int i = 0; i < t.length; i++) {
            long offset = t.dayAt(i) - today;
            data[i] = (offset >= 0 && offset < series.length) ? series[(int) offset] : 0;
        }
        return data;
    }

    private int[] pastData(Timeline t) {
        return ReviewDailyBucketUtil.buckets(pastEntries(), chartToday(), t.length);
    }

    /** 标签：今 / 明 / 昨 固定；宽松档用单字星期，标准与紧凑档换 M/d，长标签才排得开 */
    private String[] chartLabels(Timeline t, int cells) {
        String[] labels = new String[t.length];
        Calendar cal = Calendar.getInstance();
        long today = chartToday();
        String week = "日一二三四五六";
        for (int i = 0; i < t.length; i++) {
            long day = t.dayAt(i);
            cal.setTimeInMillis(ReviewDailyBucketUtil.noonOf(day));
            if (day == today) {
                labels[i] = "今";
            } else if (day == today + 1) {
                labels[i] = "明";
            } else if (day == today - 1) {
                labels[i] = "昨";
            } else if (cells <= SettingsActivity.CHART_CELLS_LOOSE) {
                labels[i] = String.valueOf(week.charAt(cal.get(Calendar.DAY_OF_WEEK) - 1));
            } else {
                labels[i] = (cal.get(Calendar.MONTH) + 1) + "/" + cal.get(Calendar.DAY_OF_MONTH);
            }
        }
        return labels;
    }

    /** 过去视图只统计当前题库的作答；只认记得 / 模糊 / 不会，按天切窗口由 buckets 负责 */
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
            chartSelected = -1;
            chart.setSelected(-1);
            chartTip.setVisibility(View.GONE);
            updateTodayChip();
            return;
        }
        boolean past = SettingsActivity.getDueChartMode(this) == CHART_MODE_PAST;
        int cells = chartCells();
        Timeline t = past ? pastTimeline() : futureTimeline();
        int[] data = past ? pastData(t) : futureData(t);
        int sum = 0;
        for (int c : data) sum += c;
        // 未来视图沿用「窗口全空就整块收起」；过去视图即使全 0 也要在，否则切过去会整块消失
        boolean show = past || (total > 0 && sum > 0);
        section.setVisibility(show ? View.VISIBLE : View.GONE);
        if (!show) {
            chartTimeline = null;
            chartSelected = -1;
            chart.setSelected(-1);
            chartTip.setVisibility(View.GONE);
            updateTodayChip();
            return;
        }
        chartTimeline = t;
        chartTodayIndex = (int) (chartToday() - t.startDay);
        // 未来那格「昨天」只是上下文，标题里的天数从今天算起
        int span = past ? t.length : t.length - 1;
        String title = (past ? "过去 " : "未来 ") + span + " 天";
        TextView tvTitle = findViewById(R.id.tv_due_title);
        tvTitle.setText(title + " ▾");
        tvTitle.setContentDescription(title + " · 点此切换或看说明");
        chart.setContentPrefix(past ? "过去 " + span + " 天复习量：" : "未来 " + span + " 天到期分布：");
        chart.setCellsPerScreen(cells);
        chart.setDays(t.length);
        chart.setTodayIndex(chartTodayIndex);
        chart.setLabels(chartLabels(t, cells));
        chart.setData(data);
        chart.setSelected(chartSelected);
        applyChartScroll(past);
        showChartTip();
        updateTodayChip();
    }

    /**
     * 横滑位置：切模式 / 改柱宽时把视口摆到该看的一头（未来看今天，过去看今天=最右）；
     * 普通刷新不动，保留用户自己滑到的位置。
     */
    private void applyChartScroll(boolean past) {
        HorizontalScrollView scroll = findViewById(R.id.due_chart_scroll);
        if (scroll == null) return;
        int cells = chartCells();
        boolean changed = chartScrollPast != past || chartScrollCells != cells;
        chartScrollPast = past;
        chartScrollCells = cells;
        if (!changed) return;
        scroll.post(() -> {
            int max = Math.max(0, chart.getWidth() - scroll.getWidth());
            scroll.scrollTo(past ? max : 0, 0);
            updateTodayChip();
        });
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

    /** 未来视图回到最左（今天在第 2 格），过去视图回到最右（今天在最右格） */
    private void scrollToToday() {
        HorizontalScrollView scroll = findViewById(R.id.due_chart_scroll);
        if (scroll == null) return;
        int max = Math.max(0, chart.getWidth() - scroll.getWidth());
        scroll.smoothScrollTo(SettingsActivity.getDueChartMode(this) == CHART_MODE_PAST ? max : 0, 0);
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
        if (SettingsActivity.getDueChartMode(this) == CHART_MODE_PAST) {
            showPastChartTip(day, cal, date);
            return;
        }
        if (day == today) {
            // 今柱只数今天新产生的功课：到期 / 添加 / 未过；剩下全是逾期。
            // 四类相加 = 待复习总数，和主页副标题对得上。
            int[] kinds = QuestionStorage.todayBreakdown(this);
            int total = QuestionStorage.countDue(this);
            int overdue = Math.max(0, total - kinds[TodayBreakdownUtil.DUE_TODAY]
                    - kinds[TodayBreakdownUtil.ADDED_TODAY]
                    - kinds[TodayBreakdownUtil.NOT_PASSED_TODAY]);
            chartTip.setText("今天（" + date + "）：到期 "
                    + kinds[TodayBreakdownUtil.DUE_TODAY]
                    + " · 添加 " + kinds[TodayBreakdownUtil.ADDED_TODAY]
                    + " · 未过 " + kinds[TodayBreakdownUtil.NOT_PASSED_TODAY]
                    + " · 逾期 " + overdue);
            chartTip.setVisibility(View.VISIBLE);
            return;
        }
        if (day < today) {
            // 未来视图最左侧留了一格「昨天」当上下文，它不属于到期窗口
            chartTip.setText("昨天（" + date + "）· 已过去，不计入未来到期");
            chartTip.setVisibility(View.VISIBLE);
            return;
        }
        String when = (day == today + 1)
                ? "明天"
                : "周" + "日一二三四五六".charAt(cal.get(Calendar.DAY_OF_WEEK) - 1);
        chartTip.setText(when + "（" + date + "）· " + chart.countAt(chartSelected) + " 道到期");
        chartTip.setVisibility(View.VISIBLE);
    }

    /** 过去视图的提示条：那天复习了几题、三档各多少；没有记录时明说，避免看着像加载失败 */
    private void showPastChartTip(long day, Calendar cal, String date) {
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
        String base = when + "（" + date + "）· ";
        if (detail[0] <= 0) {
            chartTip.setText(base + "没有复习记录");
        } else {
            // 记得 / 模糊 / 不会按首遍统计，三者之和 = 复习题数；回炉情况另挂一段，避免被当成重复计数
            String text = base + "复习 " + detail[0] + " 题 · 首遍 记得 " + detail[1]
                    + " / 模糊 " + detail[2] + " / 不会 " + detail[3];
            if (detail[4] > 0) {
                text += " · 回炉 " + detail[4] + " 题" + (detail[5] == detail[4] ? "全答对" : "答对 " + detail[5]);
            }
            chartTip.setText(text);
        }
        chartTip.setVisibility(View.VISIBLE);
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

    /** 柱图菜单：未来 / 过去两种视图 + 柱宽 + 用法说明，点标题一个入口里完成 */
    private void showChartMenu() {
        int mode = SettingsActivity.getDueChartMode(this);
        int cells = chartCells();
        String[] labels = new String[]{
                (mode == CHART_MODE_FUTURE ? "✓ " : "") + "未来到期量",
                (mode == CHART_MODE_PAST ? "✓ " : "") + "过去复习量",
                "柱宽：一屏 " + cells + " 格 ▸",
                "用法说明"
        };
        Runnable[] runs = new Runnable[]{
                () -> switchChartMode(CHART_MODE_FUTURE),
                () -> switchChartMode(CHART_MODE_PAST),
                this::showChartCellsDialog,
                this::showChartHelpDialog
        };
        Dialog dialog = AppDialog.actions(this, "主页柱图", "选择柱子显示的内容与粗细", labels, runs, null);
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
        chartSelected = -1;
        pastCache = null;
        refreshHome();   // renderDueChart 里会按新柱宽重排并复位视口
    }

    private void switchChartMode(int mode) {
        if (SettingsActivity.getDueChartMode(this) == mode) return;
        SettingsActivity.setDueChartMode(this, mode);
        chartSelected = -1;
        pastCache = null;
        refreshHome();
    }

    /** 「柱图 · 用法」：两种视图各表示什么，并给一条安排复习计划的建议 */
    private void showChartHelpDialog() {
        String content =
                "未来：每格是那天预计到期的题目数量；点某一格看当天构成（今天会拆成到期 / 添加 / 未过 / 逾期）。\n" +
                "过去：每格是那天实际复习过的题目数量，同一题当天只算一次、跳过不计；点某一格看首遍的记得 / 模糊 / 不会，回炉情况另标。\n" +
                "柱宽在标题菜单里切宽松 7 格 / 标准 10 格 / 紧凑 14 格；天数不限，左右滑动可以一直往前往后看，滑远了点右上角「回今天」回来。";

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
        outState.putInt(KEY_CHART_SELECTED, chartSelected);
    }
}
