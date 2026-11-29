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
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import java.text.SimpleDateFormat;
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
    private static final String KEY_SCROLL_Y = "checkin_scroll_y";
    private static final String[] WEEKDAYS = {"日", "一", "二", "三", "四", "五", "六"};

    private ScrollView scroll;
    private TextView monthTitle;
    private TextView summaryView;
    private TextView bannerView;
    private LinearLayout weekdayHeader;
    private LinearLayout grid;
    private TextView btnToday;

    // 横向滑动翻月：在事件分发处观察，判定成立后接管手势，避免同时触发格子点击
    private float touchDownX;
    private float touchDownY;
    private boolean horizontalGesture;
    private boolean swipeAnimating;

    private int year;
    private int month; // 0-based
    private final Map<String, CheckinRecord> records = new HashMap<>();

    // 某天详情弹窗：记下日期，旋转（仅配置变更）后在重建时重弹
    private Dialog detailDialog;
    private String detailDateKey;
    private String restoreDetailDate;
    private float pendingScrollRatio;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_checkin_calendar);

        monthTitle = findViewById(R.id.tv_month_title);
        summaryView = findViewById(R.id.tv_checkin_summary);
        bannerView = findViewById(R.id.tv_checkin_banner);
        weekdayHeader = findViewById(R.id.weekday_header);
        grid = findViewById(R.id.calendar_grid);
        scroll = findViewById(R.id.checkin_scroll);
        btnToday = findViewById(R.id.btn_checkin_today);

        findViewById(R.id.btn_checkin_back).setOnClickListener(v -> finish());
        findViewById(R.id.btn_prev_month).setOnClickListener(v -> shiftMonth(-1));
        findViewById(R.id.btn_next_month).setOnClickListener(v -> shiftMonth(1));
        btnToday.setOnClickListener(v -> jumpToToday());

        Calendar now = Calendar.getInstance();
        year = now.get(Calendar.YEAR);
        month = now.get(Calendar.MONTH);
        if (savedInstanceState != null) {
            year = savedInstanceState.getInt(KEY_YEAR, year);
            month = savedInstanceState.getInt(KEY_MONTH, month);
            restoreDetailDate = savedInstanceState.getString(KEY_DETAIL_DATE);
            pendingScrollRatio = ScrollMemory.read(savedInstanceState, KEY_SCROLL_Y);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        reloadRecords();
        render();
        restoreScroll();
        scheduleRestoreDetail();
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
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(KEY_YEAR, year);
        outState.putInt(KEY_MONTH, month);
        outState.putString(KEY_DETAIL_DATE, restoreDetailDate);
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

        int slop = ViewConfiguration.get(this).getScaledTouchSlop();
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
                    if (dx > slop && dx > dy * 2) {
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

    /** 滑动换月：标题/星期行/网格按方向横移淡出，换月后再从反方向淡入 */
    private void swipeMonth(int delta) {
        final View[] targets = {monthTitle, weekdayHeader, grid};
        final float out = -delta * dp(20);
        for (View v : targets) {
            v.animate().cancel();
            v.setTranslationX(0f);
            v.setAlpha(1f);
        }
        swipeAnimating = true;
        monthTitle.animate().translationX(out).alpha(0.4f).setDuration(90)
                .withEndAction(() -> {
                    shiftMonth(delta);
                    for (View v : targets) {
                        v.animate().cancel();
                        v.setTranslationX(-out);
                        v.setAlpha(0.4f);
                    }
                    monthTitle.animate().translationX(0f).alpha(1f).setDuration(130)
                            .withEndAction(() -> {
                                for (View v : targets) {
                                    v.setTranslationX(0f);
                                    v.setAlpha(1f);
                                }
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

        CheckinGate gate = todayGate();
        boolean gateOpen = gate != CheckinGate.CLOSED;
        bannerView.setVisibility(gateOpen ? View.GONE : View.VISIBLE);
        if (!gateOpen) {
            bannerView.setText("当前为 24 小时模式或打卡已关闭，仅可查看历史记录");
        }

        monthTitle.setText(year + "年" + (month + 1) + "月");
        // 已在本月就没有「回今天」的意义；用 INVISIBLE 保住 56dp 占位，标题不偏
        boolean atCurrentMonth = year == now.get(Calendar.YEAR) && month == now.get(Calendar.MONTH);
        btnToday.setVisibility(atCurrentMonth ? View.INVISIBLE : View.VISIBLE);
        buildWeekdayHeader();
        buildGrid(now, gate == CheckinGate.READY);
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

    private void buildGrid(Calendar today, boolean readyToday) {
        grid.removeAllViews();
        Calendar first = Calendar.getInstance();
        first.clear();
        first.set(year, month, 1);
        int firstWeekday = first.get(Calendar.DAY_OF_WEEK); // 周日=1
        int daysInMonth = first.getActualMaximum(Calendar.DAY_OF_MONTH);

        LinearLayout row = newRow();
        int inRow = 0;
        for (int i = 1; i < firstWeekday; i++) {
            addBlank(row);
            inRow++;
        }
        for (int day = 1; day <= daysInMonth; day++) {
            if (inRow == 7) {
                grid.addView(row);
                row = newRow();
                inRow = 0;
            }
            String key = dateKeyOf(year, month, day);
            CheckinRecord rec = records.get(key);
            boolean isToday = sameDay(today, year, month, day);
            boolean future = isAfter(today, year, month, day);
            addCell(row, day, key, rec, isToday, future, readyToday);
            inRow++;
        }
        while (inRow < 7) {
            addBlank(row);
            inRow++;
        }
        grid.addView(row);
    }

    private LinearLayout newRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        return row;
    }

    private void addBlank(LinearLayout row) {
        TextView tv = new TextView(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(44), 1f);
        lp.setMargins(dp(3), dp(3), dp(3), dp(3));
        tv.setLayoutParams(lp);
        row.addView(tv);
    }

    private void addCell(LinearLayout row, int day, String key, CheckinRecord rec,
                         boolean isToday, boolean future, boolean readyToday) {
        TextView tv = new TextView(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(44), 1f);
        lp.setMargins(dp(3), dp(3), dp(3), dp(3));
        tv.setLayoutParams(lp);
        tv.setGravity(Gravity.CENTER);
        tv.setText(String.valueOf(day));
        tv.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                getResources().getDimension(R.dimen.text_size_body));

        if (rec != null) {
            tv.setBackgroundResource(R.drawable.bg_checkin_checked);
            tv.setTextColor(getColor(R.color.white));
            tv.setOnClickListener(v -> showDetail(rec));
        } else if (isToday) {
            // 可打卡时描边加粗并加粗数字，点了直接打卡；未达标仍是浅描边
            tv.setBackgroundResource(readyToday
                    ? R.drawable.bg_checkin_today_ready
                    : R.drawable.bg_checkin_today);
            tv.setTextColor(getColor(R.color.detail_primary));
            if (readyToday) tv.setTypeface(null, Typeface.BOLD);
            tv.setOnClickListener(v -> onTodayClick());
        } else if (future) {
            tv.setTextColor(getColor(R.color.text_hint));
        } else {
            tv.setTextColor(getColor(R.color.text_secondary));
        }
        row.addView(tv);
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
        SimpleDateFormat dateFmt = new SimpleDateFormat("yyyy年M月d日", Locale.CHINA);
        String dateText = dateFmt.format(new java.util.Date(rec.dayStart));
        String goalText = rec.budget > 0
                ? "完成 " + rec.done + " / 目标 " + rec.budget + " 道"
                : "不限量 · 完成 " + rec.done + " 道";
        String timeText = SessionStorage.formatTime(rec.checkedAt);
        String bankText = rec.bankName == null || rec.bankName.isEmpty() ? "—" : rec.bankName;

        detailDateKey = rec.dateKey;
        detailDialog = AppDialog.info(this, dateText,
                goalText + "\n打卡时间：" + timeText + "\n题库：" + bankText);
        detailDialog.setOnDismissListener(d -> {
            detailDialog = null;
            detailDateKey = null;
        });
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
