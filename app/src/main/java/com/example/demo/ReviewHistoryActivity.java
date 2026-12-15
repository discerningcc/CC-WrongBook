package com.example.demo;

import android.app.Dialog;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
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
    private static final String KEY_EXPANDED_SESSIONS = "expanded_sessions";
    private static final String KEY_PENDING_DELETE = "pending_delete_session_id";
    private static final String KEY_SCROLL_Y = "history_scroll_y";

    private LinearLayout container;
    private View scroll;
    /** 吸顶日期条：日期分组滚出屏幕后浮在列表顶部 */
    private TextView stickyHeader;
    /** 每个日期头的锚点（按从上到下顺序）与其显示文案 */
    private final List<View> stickyAnchors = new ArrayList<>();
    private final List<String> stickyTexts = new ArrayList<>();
    /** 已展开的日期分组（dayStart 字符串）；旋转重建后据此恢复 */
    private final Set<String> expandedDays = new HashSet<>();
    /** 已展开的会话卡片（会话 id）；旋转重建后据此恢复 */
    private final Set<String> expandedSessions = new HashSet<>();

    // 长按删除确认弹窗：记下所属会话，旋转（仅配置变更）后在重建时重弹
    private Dialog deleteDialog;
    private String deleteSessionId;
    private String restoreDeleteId;
    /** 重建后待恢复的滚动位置比例；只恢复一次 */
    private float pendingScrollRatio;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_review_history);
        UiInsets.apply(this);
        container = findViewById(R.id.history_container);
        scroll = findViewById(R.id.history_scroll);
        stickyHeader = findViewById(R.id.history_sticky_header);
        ((ScrollView) scroll).setOnScrollChangeListener((v, sx, sy, osx, osy) -> updateStickyHeader());
        findViewById(R.id.btn_history_back).setOnClickListener(v -> finish());
        if (savedInstanceState != null) {
            List<String> days = savedInstanceState.getStringArrayList(KEY_EXPANDED_DAYS);
            List<String> sessions = savedInstanceState.getStringArrayList(KEY_EXPANDED_SESSIONS);
            if (days != null) expandedDays.addAll(days);
            if (sessions != null) expandedSessions.addAll(sessions);
            restoreDeleteId = savedInstanceState.getString(KEY_PENDING_DELETE);
            pendingScrollRatio = ScrollMemory.read(savedInstanceState, KEY_SCROLL_Y);
        }
        loadData();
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
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putStringArrayList(KEY_EXPANDED_DAYS, new ArrayList<>(expandedDays));
        outState.putStringArrayList(KEY_EXPANDED_SESSIONS, new ArrayList<>(expandedSessions));
        outState.putString(KEY_PENDING_DELETE, restoreDeleteId);
        ScrollMemory.save(outState, KEY_SCROLL_Y, scroll);
    }

    @Override
    protected void onResume() {
        super.onResume();
        loadData();
        restoreScroll();
        scheduleRestoreDeleteDialog();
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
        if (stickyHeader != null) stickyHeader.setVisibility(View.GONE);

        List<ReviewSession> list = SessionStorage.loadAll(this);
        Collections.sort(list, (a, b) -> Long.compare(b.startTime, a.startTime));

        if (list.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("暂无复习记录\n\n完成一次复习，或中途退出复习后，这里会留下足迹");
            empty.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                    getResources().getDimension(R.dimen.text_size_body));
            empty.setTextColor(getColor(R.color.text_hint));
            empty.setGravity(android.view.Gravity.CENTER);
            // 空态文案的上边距：手机上顶栏已经很高，64dp 会显得中间空一大片，收到 32dp
            int emptyTop = getResources().getConfiguration().screenWidthDp < 600 ? 32 : 64;
            empty.setPadding(dp(24), dp(emptyTop), dp(24), dp(24));
            container.addView(empty);
            return;
        }

        LayoutInflater inflater = LayoutInflater.from(this);

        // 每个自然日有多少条，折叠标题要显示
        Map<Long, Integer> countPerDay = new HashMap<>();
        for (ReviewSession s : list) {
            long day = SessionStorage.dayStart(s.startTime);
            Integer c = countPerDay.get(day);
            countPerDay.put(day, c == null ? 1 : c + 1);
        }

        long today = SessionStorage.dayStart(System.currentTimeMillis());
        long oneDay = 24L * 60 * 60 * 1000;
        long expandFrom = today - (EXPAND_DAYS - 1) * oneDay;

        String lastHeader = null;
        LinearLayout target = container;
        for (ReviewSession s : list) {
            String header = SessionStorage.formatDateHeader(s.startTime);
            if (!header.equals(lastHeader)) {
                long day = SessionStorage.dayStart(s.startTime);
                int count = countPerDay.containsKey(day) ? countPerDay.get(day) : 1;
                if (day >= expandFrom) {
                    createHeader(header);
                    target = container;
                } else {
                    target = addCollapsedGroup(header, count, day, expandedDays.contains(String.valueOf(day)));
                }
                lastHeader = header;
            }
            createSessionCard(inflater, s, target);
        }

        TextView footer = new TextView(this);
        footer.setText("每个题库最多保留最近 100 条记录，更早的会自动清理");
        footer.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                getResources().getDimension(R.dimen.text_size_caption));
        footer.setTextColor(getColor(R.color.text_hint));
        footer.setGravity(android.view.Gravity.CENTER);
        footer.setPadding(dp(16), dp(24), dp(16), dp(24));
        container.addView(footer);

        // 铺完后算一次吸顶条：刚进来时第一条日期头还完整可见，吸顶条应是隐藏的
        container.post(this::updateStickyHeader);
    }

    /**
     * 吸顶日期条：取「已经完全滚出屏幕的最靠下那个日期头」的文案。
     * 没有这样的头（例如停在最顶上、或空态）就隐藏，避免和列表里真实的日期头重复。
     */
    private void updateStickyHeader() {
        if (stickyHeader == null || stickyAnchors.isEmpty()) {
            if (stickyHeader != null) stickyHeader.setVisibility(View.GONE);
            return;
        }
        int scrollY = scroll.getScrollY();
        String text = null;
        for (int i = 0; i < stickyAnchors.size(); i++) {
            View anchor = stickyAnchors.get(i);
            int top = topInContainer(anchor);
            if (top + anchor.getHeight() <= scrollY) {
                text = stickyTexts.get(i);
            } else {
                break;
            }
        }
        if (text == null) {
            stickyHeader.setVisibility(View.GONE);
        } else {
            stickyHeader.setText(text);
            stickyHeader.setVisibility(View.VISIBLE);
        }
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

    /** 更早的日期折叠成紧凑一行「11月3日 · 3 条」+ 右侧箭头，点开才显示当天卡片 */
    private LinearLayout addCollapsedGroup(String header, int count, long day, boolean open) {
        String dayKey = String.valueOf(day);
        LinearLayout holder = new LinearLayout(this);
        holder.setOrientation(LinearLayout.VERTICAL);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(android.view.Gravity.CENTER_VERTICAL);
        head.setPadding(0, 0, 0, 0);
        head.setBackgroundResource(rippleBackground());

        TextView label = new TextView(this);
        label.setText(header + " · " + count + " 条");
        label.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                getResources().getDimension(R.dimen.text_size_body));
        label.setTextColor(getColor(R.color.text_hint));
        head.addView(label, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ImageView chevron = new ImageView(this);
        chevron.setImageResource(R.drawable.ic_chevron_right);
        chevron.setRotation(open ? 90f : 0f);
        head.addView(chevron, new LinearLayout.LayoutParams(dp(16), dp(16)));

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setVisibility(open ? View.VISIBLE : View.GONE);

        head.setOnClickListener(v -> {
            boolean expand = body.getVisibility() != View.VISIBLE;
            body.setVisibility(expand ? View.VISIBLE : View.GONE);
            chevron.setRotation(expand ? 90f : 0f);
            if (expand) expandedDays.add(dayKey); else expandedDays.remove(dayKey);
            container.post(this::updateStickyHeader);
        });

        holder.addView(head, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(44)));
        holder.addView(body);
        container.addView(holder);
        // 折叠组的日期头也参与吸顶
        stickyAnchors.add(head);
        stickyTexts.add(header);
        return body;
    }

    /** 最近 7 天的日期头：浅灰小字，自己就是 container 的直接子 View */
    private void createHeader(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                getResources().getDimension(R.dimen.text_size_body));
        tv.setTextColor(getColor(R.color.text_hint));
        tv.setPadding(0, dp(18), 0, dp(6));
        container.addView(tv);
        stickyAnchors.add(tv);
        stickyTexts.add(text);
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
        stats.setText(statsText(s));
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

        parent.addView(card);
        return card;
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
    private String thirdLineText(ReviewSession s, boolean crossDay) {
        StringBuilder sb = new StringBuilder();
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

    /** 小标的底色与文字色：沿用复习页那套语义色 */
    private void stylePill(TextView tv, String result) {
        int bg;
        int fg;
        if (ReviewSession.RESULT_KNOW.equals(result)) {
            bg = getColor(R.color.state_success_bg);
            fg = getColor(R.color.state_success_text);
        } else if (ReviewSession.RESULT_VAGUE.equals(result)) {
            bg = getColor(R.color.state_warn_bg);
            fg = getColor(R.color.state_warn_text);
        } else if (ReviewSession.RESULT_FORGET.equals(result)) {
            bg = getColor(R.color.state_danger_bg);
            fg = getColor(R.color.state_danger_text);
        } else if (ReviewSession.RESULT_SKIP.equals(result)
                || ReviewSession.RESULT_EXCLUDED.equals(result)) {
            bg = getColor(R.color.pill_neutral_bg);
            fg = getColor(R.color.text_secondary);
        } else {
            bg = getColor(R.color.pill_neutral_bg);
            fg = getColor(R.color.text_hint);
        }
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(bg);
        shape.setCornerRadius(dp(4));
        tv.setBackground(shape);
        tv.setTextColor(fg);
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}
