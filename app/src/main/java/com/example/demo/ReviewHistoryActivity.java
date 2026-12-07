package com.example.demo;

import android.app.Dialog;
import android.content.Intent;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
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
                    container.addView(createHeader(header));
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
    }

    /** 更早的日期折叠成一行「11月3日 · 3 条 ▸」，点开才显示当天卡片 */
    private LinearLayout addCollapsedGroup(String header, int count, long day, boolean open) {
        String dayKey = String.valueOf(day);
        LinearLayout holder = new LinearLayout(this);
        holder.setOrientation(LinearLayout.VERTICAL);

        TextView head = new TextView(this);
        head.setText(header + " · " + count + " 条 " + (open ? "▾" : "▸"));
        head.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                getResources().getDimension(R.dimen.text_size_body));
        head.setTextColor(getColor(R.color.text_hint));
        head.setPadding(dp(16), dp(16), dp(16), dp(6));

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setVisibility(open ? View.VISIBLE : View.GONE);

        head.setOnClickListener(v -> {
            boolean expand = body.getVisibility() != View.VISIBLE;
            body.setVisibility(expand ? View.VISIBLE : View.GONE);
            head.setText(header + " · " + count + " 条 " + (expand ? "▾" : "▸"));
            if (expand) expandedDays.add(dayKey); else expandedDays.remove(dayKey);
        });

        holder.addView(head);
        holder.addView(body);
        container.addView(holder);
        return body;
    }

    private TextView createHeader(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                getResources().getDimension(R.dimen.text_size_body));
        tv.setTextColor(getColor(R.color.text_hint));
        tv.setPadding(dp(16), dp(16), dp(16), dp(6));
        return tv;
    }

    private View createSessionCard(LayoutInflater inflater, ReviewSession s, LinearLayout parent) {
        View card = inflater.inflate(R.layout.item_session, parent, false);

        TextView title = card.findViewById(R.id.tv_session_title);
        TextView stats = card.findViewById(R.id.tv_session_stats);
        TextView bank = card.findViewById(R.id.tv_session_bank);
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

        String timeRange = SessionStorage.formatTime(s.startTime)
                + (s.endTime > 0 ? " - " + SessionStorage.formatTime(s.endTime) : "");
        String baseTitle = timeRange + " · " + total + " 题 · " + statusText;

        int know = s.countOfResult(ReviewSession.RESULT_KNOW);
        int vague = s.countOfResult(ReviewSession.RESULT_VAGUE);
        int forget = s.countOfResult(ReviewSession.RESULT_FORGET);
        int skip = s.skippedCount();
        StringBuilder sb = new StringBuilder();
        sb.append("记得 ").append(know)
                .append(" · 模糊 ").append(vague)
                .append(" · 不会 ").append(forget);
        if (skip > 0) sb.append(" · 跳过 ").append(skip);
        if (s.totalElapsedMs > 0) {
            sb.append(" · 用时 ").append(SessionStorage.formatDuration(s.totalElapsedMs));
            int answered = s.answeredCount();
            if (answered > 0) {
                sb.append(" · 平均 ").append(SessionStorage.formatDuration(s.totalElapsedMs / answered)).append("/题");
            }
        } else {
            sb.append(" · 用时 —");
        }
        stats.setText(sb.toString());

        boolean crossDay = s.endTime > 0 && !SessionStorage.isSameDay(s.startTime, s.endTime);
        bank.setText("题库：" + s.bankName + (crossDay ? " · 跨日复习" : ""));

        boolean open = expandedSessions.contains(s.id);
        if (open) {
            fillQuestionRows(questions, s);
            questions.setVisibility(View.VISIBLE);
            title.setText(baseTitle + " ▴");
        } else {
            questions.setVisibility(View.GONE);
            title.setText(baseTitle + " ▾");
        }
        card.setOnClickListener(v -> {
            boolean expand = questions.getVisibility() != View.VISIBLE;
            if (expand && questions.getChildCount() == 0) fillQuestionRows(questions, s);
            questions.setVisibility(expand ? View.VISIBLE : View.GONE);
            title.setText(baseTitle + (expand ? " ▴" : " ▾"));
            if (expand) expandedSessions.add(s.id); else expandedSessions.remove(s.id);
        });

        card.setOnLongClickListener(v -> {
            showDeleteConfirm(s);
            return true;
        });

        parent.addView(card);
        return card;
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

        for (int i = 0; i < s.items.size(); i++) {
            ReviewSession.Item it = s.items.get(i);
            TextView row = new TextView(this);
            String label = labelOf(it);
            String text = (i + 1) + ". " + label + " " + it.contentSnapshot;
            if (it.hadImages) text += "（含图片）";
            if (it.dwellMs > 0) text += " · " + SessionStorage.formatDuration(it.dwellMs);
            row.setText(text);
            row.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                    getResources().getDimension(R.dimen.text_size_caption));
            row.setTextColor(getColor(R.color.text_secondary));
            row.setLineSpacing(dp(2), 1.1f);
            row.setPadding(0, dp(6), 0, dp(6));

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

    private String labelOf(ReviewSession.Item it) {
        if (it.result == null) return "【未答】";
        switch (it.result) {
            case ReviewSession.RESULT_KNOW: return "【记得】";
            case ReviewSession.RESULT_VAGUE: return "【模糊】";
            case ReviewSession.RESULT_FORGET: return "【不会】";
            case ReviewSession.RESULT_SKIP: return "【跳过】";
            default: return "【未答】";
        }
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}
