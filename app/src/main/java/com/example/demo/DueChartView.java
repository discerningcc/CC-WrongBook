package com.example.demo;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

/**
 * 主页「未来 7 天到期」柱状图：7 格等宽，第 0 格是今天。
 * 只画柱子、柱顶计数、底部单字星期标签，不画坐标轴和网格；
 * 高度归一用平方根（今天 157 道、明天 2 道这种悬殊分布才看得见后几格），
 * 精确信息由柱顶数字承担。点击某格高亮并回调，再点一次取消。
 */
public class DueChartView extends View {

    public interface OnBucketSelectedListener {
        /** @param index 选中的格子，-1 表示取消选中 */
        void onBucketSelected(int index);
    }

    private static final int COUNT = DueBucketUtil.BUCKET_COUNT;
    /** 一格的最小宽度：内容比这更宽就横向滑动，够宽就均分整行（平板 7 天仍是均分） */
    private static final float MIN_CELL_DP = 56f;
    /** 手指移动超过这个距离就不算「点格」，交给外面的 HorizontalScrollView 滚 */
    private final int touchSlop;

    private final float density;
    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint zeroPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint countPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF barRect = new RectF();

    private final int colorPrimary;
    private final int colorBar;
    private final int colorZero;
    private final int colorText;

    /** 显示天数：7 / 14 / 30，柱子个数跟着变，宽度不够就滚动 */
    private int days = COUNT;
    private int[] counts = new int[COUNT];
    private String[] labels = new String[COUNT];
    private int selected = -1;
    private float downX;
    private float downY;
    private boolean moved;
    /** 「今天」所在的格子：未来视图是第 0 格，过去视图是最右格；这一格默认用主色高亮 */
    private int todayIndex = 0;
    private OnBucketSelectedListener listener;
    /** 读屏前缀：柱图会切换含义，描述要跟着模式走 */
    private String contentPrefix = "未来 7 天到期分布：";

    public DueChartView(Context context) {
        this(context, null);
    }

    public DueChartView(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public DueChartView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        density = getResources().getDisplayMetrics().density;
        touchSlop = android.view.ViewConfiguration.get(context).getScaledTouchSlop();
        colorPrimary = context.getColor(R.color.home_primary);
        colorBar = context.getColor(R.color.home_chart_bar);
        colorZero = context.getColor(R.color.divider);
        colorText = context.getColor(R.color.text_secondary);

        // 字号用 dp，不跟系统字体放大走：柱图高度固定，字被放大就会把柱子挤没
        countPaint.setTextSize(11f * density);
        countPaint.setTextAlign(Paint.Align.CENTER);
        countPaint.setColor(colorText);

        labelPaint.setTextSize(11f * density);
        labelPaint.setTextAlign(Paint.Align.CENTER);
        labelPaint.setColor(colorText);

        setClickable(true);
        setFocusable(true);
    }

    /** 换天数档位：柱数变了要重新测量（宽度不够就比屏幕宽，交给外层横向滚动） */
    public void setDays(int d) {
        int next = d < 1 ? 1 : d;
        if (next == days) return;
        days = next;
        if (counts.length < days) counts = new int[days];
        if (labels.length < days) labels = new String[days];
        if (selected >= days) selected = -1;
        if (todayIndex >= days) todayIndex = 0;
        requestLayout();
        updateContentDescription();
        invalidate();
    }

    public int getDays() {
        return days;
    }

    public void setData(int[] data) {
        for (int i = 0; i < days; i++) {
            counts[i] = (data != null && i < data.length) ? Math.max(0, data[i]) : 0;
        }
        updateContentDescription();
        invalidate();
    }

    public void setLabels(String[] source) {
        if (source != null) {
            for (int i = 0; i < days && i < source.length; i++) {
                labels[i] = source[i];
            }
        }
        updateContentDescription();
        invalidate();
    }

    public void setSelected(int index) {
        selected = (index >= 0 && index < days) ? index : -1;
        invalidate();
    }

    /**
     * 指定「今天」在第几格：未来视图传 0，过去视图传最右格。
     * 这一格默认用主色高亮，与是否被点击无关，等价于原来写死的第 0 格。
     */
    public void setTodayIndex(int index) {
        todayIndex = (index >= 0 && index < days) ? index : 0;
        invalidate();
    }

    public int getSelectedIndex() {
        return selected;
    }

    public int countAt(int index) {
        return (index >= 0 && index < days) ? counts[index] : 0;
    }

    public void setOnBucketSelectedListener(OnBucketSelectedListener l) {
        listener = l;
    }

    /** 设置读屏前缀（例如「过去 7 天复习量：」），切换模式时调用 */
    public void setContentPrefix(String prefix) {
        contentPrefix = prefix == null ? "" : prefix;
        updateContentDescription();
    }

    /** 整块给一句描述，否则读屏只念到一个空 View；天数多时只报概要，逐格念会读不完 */
    private void updateContentDescription() {
        StringBuilder sb = new StringBuilder(contentPrefix);
        if (days <= COUNT) {
            for (int i = 0; i < days; i++) {
                if (i > 0) sb.append('，');
                sb.append(labels[i] == null ? "" : labels[i])
                        .append(' ').append(counts[i]).append(" 道");
            }
        } else {
            int total = 0;
            for (int i = 0; i < days; i++) total += counts[i];
            sb.append("共 ").append(days).append(" 天，合计 ").append(total).append(" 道");
        }
        setContentDescription(sb.toString());
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int height = resolveSize(getSuggestedMinimumHeight(), heightMeasureSpec);
        int width;
        if (days <= COUNT) {
            // 7 天以内：永远铺满一屏、格子均分。手机屏幕只有 360dp 左右，
            // 若也套用最小格宽，7 天会被挤出一格要滑一下才能看全，属于退化。
            width = Math.max(1, MeasureSpec.getSize(widthMeasureSpec));
        } else {
            // 超过 7 天：每格至少 MIN_CELL_DP，算出来比一屏宽就交给外层横向滚动；
            // 比一屏窄（平板上 14 天）时 fillViewport 会拉到整屏宽，仍是均分。
            width = Math.max(1, Math.round(days * MIN_CELL_DP * density));
        }
        setMeasuredDimension(width, height);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int width = getWidth();
        int height = getHeight();
        if (width <= 0 || height <= 0) return;

        float cell = width / (float) days;
        float labelBaseline = height - 3f * density;          // 底部标签基线
        float chartBottom = height - 19f * density;           // 柱子底线
        float countLift = 18f * density;                      // 顶部数字预留高度
        float maxBar = chartBottom - countLift;                // 最高柱高度
        float countBaseline = chartBottom - maxBar - 4f * density;   // 计数统一一行，不会压到柱顶
        float minBar = 4f * density;
        float barWidth = cell * 0.56f;
        float zeroWidth = cell * 0.22f;

        int max = 0;
        for (int i = 0; i < days; i++) max = Math.max(max, counts[i]);

        for (int i = 0; i < days; i++) {
            float cx = cell * (i + 0.5f);
            float left = cx - barWidth / 2f;
            float right = cx + barWidth / 2f;

            boolean isSel = (selected == i);
            boolean dim = selected >= 0 && !isSel;
            boolean isToday = (todayIndex == i);
            int count = counts[i];

            if (count <= 0) {
                // 0 值不画柱，只留一小截基座短桩（别画满格，否则像一条分割线）
                barRect.set(cx - zeroWidth / 2f, chartBottom - 3f * density,
                        cx + zeroWidth / 2f, chartBottom);
                zeroPaint.setColor(colorZero);
                zeroPaint.setAlpha(dim ? 110 : 255);
                canvas.drawRoundRect(barRect, 1.5f * density, 1.5f * density, zeroPaint);
            } else {
                float frac = DueBucketUtil.heightFraction(count, max);
                float h = minBar + (maxBar - minBar) * frac;
                barRect.set(left, chartBottom - h, right, chartBottom);
                barPaint.setColor((isToday || isSel) ? colorPrimary : colorBar);
                barPaint.setAlpha(dim ? 110 : 255);
                canvas.drawRoundRect(barRect, 2f * density, 2f * density, barPaint);
                // 数字贴在各自柱顶上方，矮柱的数字不会飘到天花板上去
                float countY = Math.max(countBaseline, chartBottom - h - 4f * density);
                countPaint.setColor((isToday || isSel) ? colorPrimary : colorText);
                countPaint.setAlpha(dim ? 120 : 255);
                canvas.drawText(String.valueOf(count), cx, countY, countPaint);
            }

            String label = labels[i] == null ? "" : labels[i];
            labelPaint.setColor((isToday || isSel) ? colorPrimary : colorText);
            labelPaint.setAlpha(dim ? 130 : 255);
            canvas.drawText(label, cx, labelBaseline, labelPaint);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!isEnabled()) return false;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = event.getX();
                downY = event.getY();
                moved = false;
                return true;
            case MotionEvent.ACTION_MOVE:
                // 手指挪动超过 slop 就认定是滑动：等会儿抬手不要再顺手选中一格弹提示
                if (Math.abs(event.getX() - downX) > touchSlop
                        || Math.abs(event.getY() - downY) > touchSlop) {
                    moved = true;
                }
                return true;
            case MotionEvent.ACTION_CANCEL:
                moved = false;
                return super.onTouchEvent(event);
            case MotionEvent.ACTION_UP: {
                boolean dragged = moved;
                moved = false;
                int width = getWidth();
                if (!dragged && width > 0) {
                    int idx = (int) (event.getX() / (width / (float) days));
                    if (idx >= 0 && idx < days && event.getX() >= 0) {
                        selected = (selected == idx) ? -1 : idx;
                        invalidate();
                        performClick();
                        if (listener != null) listener.onBucketSelected(selected);
                        return true;
                    }
                }
                if (!dragged) performClick();
                return true;
            }
            default:
                return super.onTouchEvent(event);
        }
    }

    @Override
    public boolean performClick() {
        super.performClick();
        return true;
    }
}
