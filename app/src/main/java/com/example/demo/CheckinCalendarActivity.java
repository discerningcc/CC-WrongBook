package com.example.demo;

import android.app.Dialog;
import android.graphics.Typeface;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.LinearLayout;
import android.widget.ImageView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 打卡日历：月视图展示已打卡日期，顶部连续/累计/本月汇总。
 * 24 小时模式或打卡总开关关闭时为只读态，不可新打卡，历史记录仍可查看。
 */
public class CheckinCalendarActivity extends AppCompatActivity {

    private static final String KEY_YEAR = "checkin_year";
    private static final String KEY_MONTH = "checkin_month";
    /** 打开中的某天详情弹窗（存 dateKey）；旋转重建后据此重弹 */
    private static final String KEY_DETAIL_DATE = "checkin_detail_date";
    /** 打开中的「清空打卡记录」确认框；旋转重建后重弹一次 */
    private static final String KEY_CLEAR_DIALOG = "checkin_clear_dialog";
    /** 打开中的「删除这天的打卡」确认框（存 dateKey）；旋转重建后重弹一次 */
    private static final String KEY_DELETE_DATE = "checkin_delete_date";
    private static final String KEY_SCROLL_Y = "checkin_scroll_y";
    private static final String[] WEEKDAYS = {"日", "一", "二", "三", "四", "五", "六"};

    private ScrollView scroll;
    private TextView monthTitle;
    private TextView summaryView;
    private TextView bannerView;
    private LinearLayout weekdayHeader;
    private LinearLayout grid;
    private TextView btnToday;
    private ImageView btnClear;

    // 横向滑动翻月：在事件分发处观察，判定成立后接管手势，避免同时触发格子点击
    private float touchDownX;
    private float touchDownY;
    private boolean horizontalGesture;
    private boolean swipeAnimating;
    private int touchSlop;

    // 月视图格子：一次性建好 6×7，换月只改文字/底色，不再反复创建 View
    private static final int GRID_ROWS = 6;
    private static final int GRID_COLS = 7;
    private final LinearLayout[] gridRows = new LinearLayout[GRID_ROWS];
    private final TextView[][] gridCells = new TextView[GRID_ROWS][GRID_COLS];
    /** 今日格状态随页面进入算一次，换月不重算（口径见 todayGate） */
    private CheckinGate gateCache;

    // 每格的内容缓存：换月时只改真正变了的文字/底色/点击，减少重排
    private final int[][] cellDay = new int[GRID_ROWS][GRID_COLS];
    private final int[][] cellBgRes = new int[GRID_ROWS][GRID_COLS];
    private final boolean[][] cellClickable = new boolean[GRID_ROWS][GRID_COLS];
    private TextView boldCell;
    private int colorCheckedText;
    private int colorTodayText;
    private int colorHintText;
    private int colorSecondaryText;

    private int year;
    private int month; // 0-based
    private final Map<String, CheckinRecord> records = new HashMap<>();

    // 某天详情弹窗：记下日期，旋转（仅配置变更）后在重建时重弹
    private Dialog detailDialog;
    private String detailDateKey;
    private String restoreDetailDate;
    // 清空全部 / 删除这天的二次确认：同样只在旋转时记录，重建后按原样重弹
    private Dialog clearDialog;
    private boolean restoreClearDialog;
    private Dialog deleteDialog;
    private String deleteDateKey;
    private String restoreDeleteDate;
    private float pendingScrollRatio;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_checkin_calendar);
        UiInsets.apply(this);

        monthTitle = findViewById(R.id.tv_month_title);
        summaryView = findViewById(R.id.tv_checkin_summary);
        bannerView = findViewById(R.id.tv_checkin_banner);
        weekdayHeader = findViewById(R.id.weekday_header);
        grid = findViewById(R.id.calendar_grid);
        scroll = findViewById(R.id.checkin_scroll);
        btnToday = findViewById(R.id.btn_checkin_today);
        btnClear = findViewById(R.id.btn_checkin_clear);

        findViewById(R.id.btn_checkin_back).setOnClickListener(v -> finish());
        findViewById(R.id.btn_prev_month).setOnClickListener(v -> shiftMonth(-1));
        findViewById(R.id.btn_next_month).setOnClickListener(v -> shiftMonth(1));
        btnToday.setOnClickListener(v -> jumpToToday());
        btnClear.setOnClickListener(v -> showClearAllConfirm());

        touchSlop = ViewConfiguration.get(this).getScaledTouchSlop();
        colorCheckedText = getColor(R.color.white);
        colorTodayText = getColor(R.color.detail_primary);
        colorHintText = getColor(R.color.text_hint);
        colorSecondaryText = getColor(R.color.text_secondary);
        buildWeekdayHeader();
        ensureGridSkeleton();

        Calendar now = Calendar.getInstance();
        year = now.get(Calendar.YEAR);
        month = now.get(Calendar.MONTH);
        if (savedInstanceState != null) {
            year = savedInstanceState.getInt(KEY_YEAR, year);
            month = savedInstanceState.getInt(KEY_MONTH, month);
            restoreDetailDate = savedInstanceState.getString(KEY_DETAIL_DATE);
            restoreClearDialog = savedInstanceState.getBoolean(KEY_CLEAR_DIALOG, false);
            restoreDeleteDate = savedInstanceState.getString(KEY_DELETE_DATE);
            pendingScrollRatio = ScrollMemory.read(savedInstanceState, KEY_SCROLL_Y);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        reloadRecords();
        gateCache = todayGate();
        render();
        restoreScroll();
        scheduleRestoreDetail();
        scheduleRestoreConfirm();
    }

    @Override
    protected void onPause() {
        super.onPause();
        // 只有旋转这类配置变更才记下重弹目标；切到别的页面就安静收起
        boolean showing = detailDialog != null && detailDialog.isShowing();
        restoreDetailDate = (showing && isChangingConfigurations()) ? detailDateKey : null;
        if (showing) {
            // Dialog 随 Activity 窗口一起销毁，这里主动收掉，避免重弹时叠两层
            detailDialog.dismiss();
        }
        detailDialog = null;
        detailDateKey = null;

        // 清空全部确认框
        boolean clearing = clearDialog != null && clearDialog.isShowing();
        restoreClearDialog = clearing && isChangingConfigurations();
        if (clearing) clearDialog.dismiss();
        clearDialog = null;

        // 删除这天的二次确认
        boolean deleting = deleteDialog != null && deleteDialog.isShowing();
        restoreDeleteDate = (deleting && isChangingConfigurations()) ? deleteDateKey : null;
        if (deleting) deleteDialog.dismiss();
        deleteDialog = null;
        deleteDateKey = null;
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(KEY_YEAR, year);
        outState.putInt(KEY_MONTH, month);
        outState.putString(KEY_DETAIL_DATE, restoreDetailDate);
        outState.putBoolean(KEY_CLEAR_DIALOG, restoreClearDialog);
        outState.putString(KEY_DELETE_DATE, restoreDeleteDate);
        ScrollMemory.save(outState, KEY_SCROLL_Y, scroll);
    }

    /** 重建后把月视图滚回原处；只滚一次，避免之后每次 onResume 都拉回去 */
    private void restoreScroll() {
        if (pendingScrollRatio <= 0f) return;
        float ratio = pendingScrollRatio;
        pendingScrollRatio = 0f;
        ScrollMemory.scrollTo(scroll, ratio);
    }

    /** 等月视图铺好再重弹日详情，避免垫着一层空日历闪一下 */
    private void scheduleRestoreDetail() {
        if (restoreDetailDate == null) return;
        final String dateKey = restoreDetailDate;
        restoreDetailDate = null;
        grid.post(() -> restoreDetail(dateKey));
    }

    /** 等月视图铺好再重弹二次确认框：清空全部 / 删除这天 */
    private void scheduleRestoreConfirm() {
        final boolean clear = restoreClearDialog;
        final String deleteKey = restoreDeleteDate;
        restoreClearDialog = false;
        restoreDeleteDate = null;
        if (clear) grid.post(this::restoreClearConfirm);
        if (deleteKey != null) grid.post(() -> restoreDeleteConfirm(deleteKey));
    }

    /** 开关仍开着、日历里也还有记录才重弹；否则安静放弃，别弹一个已经失效的框 */
    private void restoreClearConfirm() {
        if (isFinishing() || isDestroyed()) return;
        if (!deleteAllowed() || records.isEmpty()) return;
        showClearAllConfirm();
    }

    /** 这天还在、开关也开着就重弹删除确认；已被删掉则放弃 */
    private void restoreDeleteConfirm(String dateKey) {
        if (isFinishing() || isDestroyed() || dateKey == null) return;
        if (!deleteAllowed()) return;
        CheckinRecord rec = records.get(dateKey);
        if (rec != null) confirmDelete(rec);
    }

    /** 这一天还有记录就补回来，已被删就安静放弃，别弹半截 */
    private void restoreDetail(String dateKey) {
        if (isFinishing() || isDestroyed() || dateKey == null) return;
        CheckinRecord rec = records.get(dateKey);
        if (rec != null) showDetail(rec);
    }

    private void reloadRecords() {
        records.clear();
        List<CheckinRecord> list = CheckinStorage.loadAll(this);
        for (CheckinRecord r : list) {
            if (r != null && r.dateKey != null) records.put(r.dateKey, r);
        }
    }

    private void shiftMonth(int delta) {
        month += delta;
        if (month < 0) {
            month = 11;
            year--;
        } else if (month > 11) {
            month = 0;
            year++;
        }
        render();
    }

    /**
     * 左右滑动翻月：只在事件分发层观察，纵向滚动完全不受影响。
     * 一旦确认为横向手势就把子 View 的点击序列收掉，避免滑月的同时弹出某天详情。
     */
    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (swipeAnimating) return super.dispatchTouchEvent(ev);

        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                touchDownX = ev.getX();
                touchDownY = ev.getY();
                horizontalGesture = false;
                break;
            case MotionEvent.ACTION_MOVE:
                if (!horizontalGesture) {
                    float dx = Math.abs(ev.getX() - touchDownX);
                    float dy = Math.abs(ev.getY() - touchDownY);
                    if (dx > touchSlop && dx > dy * 2) {
                        horizontalGesture = true;
                        MotionEvent cancel = MotionEvent.obtain(ev);
                        cancel.setAction(MotionEvent.ACTION_CANCEL);
                        super.dispatchTouchEvent(cancel);
                        cancel.recycle();
                    }
                }
                if (horizontalGesture) return true;
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (horizontalGesture) {
                    boolean reached = ev.getActionMasked() == MotionEvent.ACTION_UP
                            && Math.abs(ev.getX() - touchDownX) >= dp(60);
                    horizontalGesture = false;
                    if (reached) {
                        // 手指向左 = 下一个月，和内容跟随手指方向一致
                        swipeMonth(ev.getX() < touchDownX ? 1 : -1);
                    }
                    return true;
                }
                break;
            default:
                break;
        }
        return super.dispatchTouchEvent(ev);
    }

    /**
     * 滑动换月：只做横向位移，不做透明度动画。
     * 大容器设 alpha 会走 saveLayer，是掉帧的主要来源之一；位移是纯 GPU 变换。
     */
    private void swipeMonth(int delta) {
        final View[] targets = {monthTitle, weekdayHeader, grid};
        final float out = -delta * dp(20);
        for (View v : targets) {
            v.animate().cancel();
            v.setTranslationX(0f);
            v.setAlpha(1f);
        }
        swipeAnimating = true;
        for (View v : targets) {
            v.animate().translationX(out).setDuration(100);
        }
        monthTitle.animate().withEndAction(() -> {
            shiftMonth(delta);
            for (View v : targets) v.setTranslationX(-out);
            for (View v : targets) {
                v.animate().translationX(0f).setDuration(140);
            }
            monthTitle.animate().withEndAction(() -> {
                for (View v : targets) v.setTranslationX(0f);
                swipeAnimating = false;
            });
        });
    }

    /** 翻到其它月份后点「今天」：一键回到今天所在月份，并回到月视图顶部 */
    private void jumpToToday() {
        Calendar now = Calendar.getInstance();
        year = now.get(Calendar.YEAR);
        month = now.get(Calendar.MONTH);
        render();
        scroll.post(() -> scroll.scrollTo(0, 0));
    }

    private void render() {
        Calendar now = Calendar.getInstance();
        int streak = CheckinStorage.streakDays(records.keySet(), now.getTimeInMillis());
        int total = CheckinStorage.totalCount(records.keySet());
        int monthCount = CheckinStorage.monthCount(records.keySet(),
                now.get(Calendar.YEAR), now.get(Calendar.MONTH) + 1);
        summaryView.setText("连续 " + streak + " 天 · 累计 " + total + " 天 · 本月 " + monthCount + " 天");

        if (gateCache == null) gateCache = todayGate();
        boolean gateOpen = gateCache != CheckinGate.CLOSED;
        bannerView.setVisibility(gateOpen ? View.GONE : View.VISIBLE);
        if (!gateOpen) {
            bannerView.setText("当前为 24 小时模式或打卡已关闭，仅可查看历史记录");
        }

        monthTitle.setText(year + "年" + (month + 1) + "月");
        // 已在本月就不用「回今天」；浮动圆钮是盖在内容上的，直接收起即可
        boolean atCurrentMonth = year == now.get(Calendar.YEAR) && month == now.get(Calendar.MONTH);
        btnToday.setVisibility(atCurrentMonth ? View.GONE : View.VISIBLE);
        // 垃圾桶只在「允许删除」打开且有记录时出现，避免给出无法执行的入口
        btnClear.setVisibility(deleteAllowed() && !records.isEmpty() ? View.VISIBLE : View.GONE);
        buildGrid(now, gateCache == CheckinGate.READY);
    }

    private void buildWeekdayHeader() {
        weekdayHeader.removeAllViews();
        for (String label : WEEKDAYS) {
            TextView tv = new TextView(this);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(32), 1f);
            tv.setLayoutParams(lp);
            tv.setGravity(Gravity.CENTER);
            tv.setText(label);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                    getResources().getDimension(R.dimen.text_size_caption));
            tv.setTextColor(getColor(R.color.text_secondary));
            weekdayHeader.addView(tv);
        }
    }

    /** 6×7 格子只建一次，换月按位置改内容 */
    private void ensureGridSkeleton() {        if (grid.getChildCount() > 0) return;
        int cellHeight = dp(44);
        int margin = dp(3);
        for (int r = 0; r < GRID_ROWS; r++) {
            LinearLayout row = newRow();
            for (int c = 0; c < GRID_COLS; c++) {
                TextView tv = new TextView(this);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, cellHeight, 1f);
                lp.setMargins(margin, margin, margin, margin);
                tv.setLayoutParams(lp);
                tv.setGravity(Gravity.CENTER);
                tv.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                        getResources().getDimension(R.dimen.text_size_body));
                row.addView(tv);
                gridCells[r][c] = tv;
            }
            gridRows[r] = row;
            grid.addView(row);
        }
    }

    private void buildGrid(Calendar today, boolean readyToday) {
        Calendar first = Calendar.getInstance();
        first.clear();
        first.set(year, month, 1);
        int firstWeekday = first.get(Calendar.DAY_OF_WEEK); // 周日=1
        int daysInMonth = first.getActualMaximum(Calendar.DAY_OF_MONTH);
        int rowsNeeded = (firstWeekday - 1 + daysInMonth + GRID_COLS - 1) / GRID_COLS;

        // 上一屏里加粗的今日格先恢复正常字重，其余格子不再逐个重设
        if (boldCell != null) {
            boldCell.setTypeface(null, Typeface.NORMAL);
            boldCell = null;
        }

        for (int r = 0; r < GRID_ROWS; r++) {
            boolean show = r < rowsNeeded;
            gridRows[r].setVisibility(show ? View.VISIBLE : View.GONE);
            if (!show) continue;
            for (int c = 0; c < GRID_COLS; c++) {
                TextView tv = gridCells[r][c];
                int day = r * GRID_COLS + c - (firstWeekday - 1) + 1;
                if (day < 1 || day > daysInMonth) {
                    clearCell(r, c, tv);
                } else {
                    String key = dateKeyOf(year, month, day);
                    bindCell(r, c, tv, day, key, records.get(key),
                            sameDay(today, year, month, day), isAfter(today, year, month, day), readyToday);
                }
            }
        }
    }

    private LinearLayout newRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        return row;
    }

    /** 复位成空白格：只动真正变了的属性，避免每格都触发一次重排 */
    private void clearCell(int r, int c, TextView tv) {
        if (cellDay[r][c] != 0) {
            tv.setText("");
            cellDay[r][c] = 0;
        }
        if (cellBgRes[r][c] != 0) {
            tv.setBackground(null);
            cellBgRes[r][c] = 0;
        }
        if (cellClickable[r][c]) {
            tv.setOnClickListener(null);
            tv.setClickable(false);
            tv.setFocusable(false);
            cellClickable[r][c] = false;
        }
        tv.setTextColor(colorSecondaryText);
    }

    private void bindCell(int r, int c, TextView tv, int day, String key, CheckinRecord rec,
                          boolean isToday, boolean future, boolean readyToday) {
        if (cellDay[r][c] != day) {
            tv.setText(String.valueOf(day));
            cellDay[r][c] = day;
        }

        int bgRes;
        int color;
        boolean clickable = true;
        if (rec != null) {
            bgRes = R.drawable.bg_checkin_checked;
            color = colorCheckedText;
            tv.setOnClickListener(v -> showDetail(rec));
        } else if (isToday) {
            // 可打卡时描边加粗并加粗数字，点了直接打卡；未达标仍是浅描边
            bgRes = readyToday ? R.drawable.bg_checkin_today_ready : R.drawable.bg_checkin_today;
            color = colorTodayText;
            tv.setOnClickListener(v -> onTodayClick());
            if (readyToday) {
                tv.setTypeface(null, Typeface.BOLD);
                boldCell = tv;
            }
        } else {
            bgRes = 0;
            color = future ? colorHintText : colorSecondaryText;
            clickable = false;
        }

        if (cellBgRes[r][c] != bgRes) {
            if (bgRes == 0) {
                tv.setBackground(null);
            } else {
                tv.setBackgroundResource(bgRes);
            }
            cellBgRes[r][c] = bgRes;
        }
        tv.setTextColor(color);

        if (cellClickable[r][c] != clickable) {
            tv.setClickable(clickable);
            tv.setFocusable(clickable);
            if (!clickable) tv.setOnClickListener(null);
            cellClickable[r][c] = clickable;
        }
    }

    /** 今日格点击：可打卡就直接落盘，其余按具体原因提示 */
    private void onTodayClick() {
        switch (todayGate()) {
            case CLOSED:
                Toast.makeText(this, "当前为 24 小时模式或打卡已关闭，仅可查看历史记录",
                        Toast.LENGTH_SHORT).show();
                return;
            case EMPTY_BANK:
                Toast.makeText(this, "题库为空，暂无可打卡记录", Toast.LENGTH_SHORT).show();
                return;
            case NOT_YET:
                Toast.makeText(this, "完成今日目标或待复习清零后可打卡", Toast.LENGTH_SHORT).show();
                return;
            case READY:
            default:
                break;
        }
        CheckinStorage.checkIn(this, QuestionStorage.getTodayDone(this),
                QuestionStorage.getDailyBudget(this), QuestionStorage.getCurrentBankName(this));
        Toast.makeText(this, "打卡成功，已记录今日", Toast.LENGTH_SHORT).show();
        reloadRecords();
        gateCache = todayGate();
        render();
    }

    /** 今日格状态：判定口径与主页一致（门禁 + 完成今日目标或无到期题） */
    private CheckinGate todayGate() {
        if (!QuestionStorage.isNaturalDayEnabled(this) || !QuestionStorage.isCheckinEnabled(this)) {
            return CheckinGate.CLOSED;
        }
        List<Question> all = QuestionStorage.loadAll(this);
        if (all.isEmpty()) return CheckinGate.EMPTY_BANK;

        int due = 0;
        for (Question q : all) {
            if (QuestionStorage.isDue(this, q)) due++;
        }
        boolean eligible = CheckinStorage.isEligible(true, true, false,
                QuestionStorage.getDailyBudget(this), QuestionStorage.getTodayDone(this),
                due, CheckinStorage.isCheckedToday(this));
        return eligible ? CheckinGate.READY : CheckinGate.NOT_YET;
    }

    private void showDetail(CheckinRecord rec) {
        String dateText = dateTextOf(rec);
        detailDateKey = rec.dateKey;
        // 今天是补记入口：打卡后又做了题，这里给一个「更新为 N 道」的动作
        int done = QuestionStorage.getTodayDone(this);
        boolean canUpdate = CheckinStorage.todayKey().equals(rec.dateKey)
                && CheckinStorage.canUpdateDone(rec.done, done);

        List<String> labels = new ArrayList<>();
        List<Runnable> runs = new ArrayList<>();
        List<Integer> styles = new ArrayList<>();
        labels.add("关闭");
        runs.add(null);
        styles.add(AppDialog.STYLE_TERTIARY);
        if (canUpdate) {
            labels.add("更新为 " + done + " 道");
            runs.add(() -> doUpdateDone(rec, done));
            styles.add(AppDialog.STYLE_PRIMARY);
        }
        if (deleteAllowed()) {
            labels.add("删除这条打卡");
            runs.add(() -> confirmDelete(rec));
            styles.add(AppDialog.STYLE_DANGER);
        }
        int[] styleArr = new int[styles.size()];
        for (int i = 0; i < styleArr.length; i++) styleArr[i] = styles.get(i);
        detailDialog = AppDialog.actions(this, dateText, detailMessage(rec),
                labels.toArray(new String[0]), runs.toArray(new Runnable[0]), styleArr, null);
        detailDialog.setOnDismissListener(d -> {
            detailDialog = null;
            detailDateKey = null;
        });
    }

    /** 把今日这条记录的完成量补记到最新；只动 done 与 updatedAt */
    private void doUpdateDone(CheckinRecord rec, int done) {
        if (CheckinStorage.updateDone(this, rec.dateKey, done)) {
            Toast.makeText(this, "已把今日打卡更新为 " + done + " 道", Toast.LENGTH_SHORT).show();
            reloadRecords();
            gateCache = todayGate();
            render();
        }
    }

    /** 删除开关：设置页「允许删除打卡记录」，默认关；单天删除与清空全部都归它管 */
    private boolean deleteAllowed() {
        return SettingsActivity.isCheckinDeleteAllowed(this);
    }

    /** 删除这天的二次确认：写清日期与完成量，说明只动日历这一行 */
    private void confirmDelete(CheckinRecord rec) {
        String dateText = dateTextOf(rec);
        deleteDateKey = rec.dateKey;
        deleteDialog = AppDialog.confirm(this, "删除这天的打卡？",
                "将删除 " + dateText + " 这条打卡：" + goalTextOf(rec) + "。"
                        + "\n题库、复习进度、复习记录都不受影响，日历与连续打卡天数会重新计算。",
                "删除", true, () -> {
                    boolean removed = CheckinStorage.removeDate(this, rec.dateKey);
                    if (removed) {
                        Toast.makeText(this, "已删除 " + dateText + " 这条打卡", Toast.LENGTH_SHORT).show();
                    }
                    reloadRecords();
                    gateCache = todayGate();
                    render();
                });
        deleteDialog.setOnDismissListener(d -> {
            deleteDialog = null;
            deleteDateKey = null;
        });
    }

    /** 顶栏垃圾桶：清空本机全部打卡，二次确认写明天数与日期 */
    private void showClearAllConfirm() {
        List<CheckinRecord> all = CheckinStorage.loadAll(this);
        List<String> keys = new ArrayList<>();
        for (CheckinRecord r : all) {
            if (r != null && r.dateKey != null) keys.add(r.dateKey);
        }
        if (keys.isEmpty()) return;
        StringBuilder msg = new StringBuilder("将删除本机全部 " + keys.size() + " 天打卡：")
                .append(CheckinStorage.daySpanText(keys)).append("。")
                .append("\n题库、复习进度、复习记录都不受影响；日历与连续打卡天数会归零。");
        if (keys.contains(CheckinStorage.todayKey())) {
            msg.append("\n今天这条也会删掉，之后仍可重新打卡。");
        }
        clearDialog = AppDialog.confirm(this, "清空打卡记录？", msg.toString(), "清空", true, () -> {
            int removed = CheckinStorage.clearAll(this);
            Toast.makeText(this, "已清空 " + removed + " 天打卡记录", Toast.LENGTH_SHORT).show();
            reloadRecords();
            gateCache = todayGate();
            render();
        });
        clearDialog.setOnDismissListener(d -> clearDialog = null);
    }

    private static String dateTextOf(CheckinRecord rec) {
        SimpleDateFormat dateFmt = new SimpleDateFormat("yyyy年M月d日", Locale.CHINA);
        return dateFmt.format(new java.util.Date(rec.dayStart));
    }

    private static String goalTextOf(CheckinRecord rec) {
        return rec.budget > 0
                ? "完成 " + rec.done + " / 目标 " + rec.budget + " 道"
                : "不限量 · 完成 " + rec.done + " 道";
    }

    private static String detailMessage(CheckinRecord rec) {
        String bankText = rec.bankName == null || rec.bankName.isEmpty() ? "—" : rec.bankName;
        String text = goalTextOf(rec) + "\n打卡时间：" + SessionStorage.formatTime(rec.checkedAt);
        // 打卡后又补记过完成量：补一句更新时刻，打卡时间仍保留首次那次
        if (rec.updatedAt > 0) {
            text += "\n更新于：" + SessionStorage.formatTime(rec.updatedAt);
        }
        return text + "\n题库：" + bankText;
    }

    private static String dateKeyOf(int y, int m, int d) {
        return String.format(Locale.CHINA, "%04d-%02d-%02d", y, m + 1, d);
    }

    private static boolean sameDay(Calendar today, int y, int m, int d) {
        return today.get(Calendar.YEAR) == y
                && today.get(Calendar.MONTH) == m
                && today.get(Calendar.DAY_OF_MONTH) == d;
    }

    private static boolean isAfter(Calendar today, int y, int m, int d) {
        if (today.get(Calendar.YEAR) != y) return today.get(Calendar.YEAR) < y;
        if (today.get(Calendar.MONTH) != m) return today.get(Calendar.MONTH) < m;
        return today.get(Calendar.DAY_OF_MONTH) < d;
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    /** 今日格状态：CLOSED=门禁关闭；EMPTY_BANK=题库为空；READY=可打卡；NOT_YET=未达标 */
    private enum CheckinGate { CLOSED, EMPTY_BANK, READY, NOT_YET }
}
