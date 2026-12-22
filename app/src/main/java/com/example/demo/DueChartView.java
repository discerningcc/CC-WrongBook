package com.example.demo;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

/**
 * 主页到期柱图：时间轴可长可短，格宽由「一屏几格」决定，超出视口后由外层 HorizontalScrollView 横滑。
 * 只画柱子、柱顶计数、底部日期标签，不画坐标轴和网格；
 * 高度归一用平方根（今天 157 道、明天 2 道这种悬殊分布才看得见后几格），
 * 精确信息由柱顶数字承担。点击某格高亮并回调，再点一次取消。
 */
public class DueChartView extends View {

    public interface OnBucketSelectedListener {
        /** @param index 选中的格子，-1 表示取消选中 */
        void onBucketSelected(int index);
    }

    private static final int COUNT = DueBucketUtil.BUCKET_COUNT;
    /** 一屏格数的默认值 / 边界：柱宽档位（7 宽松、10 标准、14 紧凑） */
    private static final int DEFAULT_CELLS_PER_SCREEN = 10;
    private static final int MIN_CELLS_PER_SCREEN = 5;
    /** 手指移动超过这个距离就不算「点格」，交给外面的 HorizontalScrollView 滚 */
    private final int touchSlop;

    private final float density;
    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** 柱顶「今天完成排到这里」的叠加段：同色深一档，不另起一种色系 */
    private final Paint srcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** 叠加段按柱子的圆角外形裁一下，顶端才不会露出直角 */
    private final android.graphics.Path barClip = new android.graphics.Path();
    private final Paint zeroPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint countPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** 柱顶上方的「已打卡 ✓ / 有复习未打卡 ○」标记用描边画，不依赖字体里有没有勾这个字符 */
    private final Paint markPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF barRect = new RectF();
    /** 顶部标记行高度：标在这一条固定基线上，柱子高矮都不影响它 */
    private static final float MARK_STRIP_DP = 10f;

    private final int colorPrimary;
    private final int colorBar;
    private final int colorPast;
    private final int colorZero;
    private final int colorText;
    private final int colorMark;

    /** 时间轴总格数（含今天两侧的上下文格），可一直滑到哪算哪 */
    private int days = COUNT;
    /** 一屏放几格（柱宽档位）：格宽 = 视口宽 ÷ 它 */
    private int cellsPerScreen = DEFAULT_CELLS_PER_SCREEN;
    private int[] counts = new int[COUNT];
    /** 每格里「来自今天完成的题」有多少道：只做柱顶叠加与读屏补充，不参与柱高归一 */
    private int[] source = new int[COUNT];
    /** 每格「那天是否打过卡」：打过画 ✓，有复习但没打卡画 ○（今天同样适用），其余不画 */
    private boolean[] checked = new boolean[COUNT];
    private String[] labels = new String[COUNT];
    private int selected = -1;
    private float downX;
    private float downY;
    private boolean moved;
    /** 「今天」所在的格子：未来视图是第 1 格（第 0 格是昨天），过去视图是最右格；这一格默认用主色高亮 */
    private int todayIndex = 0;
    private OnBucketSelectedListener listener;
    /** 读屏前缀：柱图会切换含义，描述要跟着模式走 */
    private String contentPrefix = "未来到期分布：";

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
        colorPast = context.getColor(R.color.home_chart_past);
        colorZero = context.getColor(R.color.divider);
        colorText = context.getColor(R.color.text_secondary);
        colorMark = context.getColor(R.color.home_chart_mark);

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

    /** 换时间轴长度：格数变了要重新测量（比一屏宽就交给外层横向滚动） */
    public void setDays(int d) {
        int next = d < 1 ? 1 : d;
        if (next == days) return;
        days = next;
        if (counts.length < days) counts = new int[days];
        if (source.length < days) source = new int[days];
        if (checked.length < days) checked = new boolean[days];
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

    /** 一屏几格：只影响格宽与标签密度，不影响能滑到多远（那由时间轴长度决定） */
    public void setCellsPerScreen(int cells) {
        int next = Math.max(MIN_CELLS_PER_SCREEN, cells);
        if (next == cellsPerScreen) return;
        cellsPerScreen = next;
        requestLayout();
        invalidate();
    }

    public int getCellsPerScreen() {
        return cellsPerScreen;
    }

    public void setData(int[] data) {
        for (int i = 0; i < days; i++) {
            counts[i] = (data != null && i < data.length) ? Math.max(0, data[i]) : 0;
            // 叠加段跟着总数据一起重来：漏调 setTodaySource 时宁可没有叠加，也不能留着上一次的残影
            source[i] = 0;
        }
        updateContentDescription();
        invalidate();
    }

    /**
     * 每格里来自「今天完成」的题数（0 表示这一格没有今天做的题排过来）。
     * 只画在柱顶当叠加段，柱高与柱顶数字仍按总数，避免把两种口径混成一个数。
     */
    public void setTodaySource(int[] data) {
        for (int i = 0; i < days; i++) {
            int v = (data != null && i < data.length) ? Math.max(0, data[i]) : 0;
            source[i] = Math.min(v, counts[i]);
        }
        updateContentDescription();
        invalidate();
    }

    /** 每格那天是否打过卡：打过画 ✓；有复习但没打卡画 ○（今天也算）；未来与空白天不画 */
    public void setChecked(boolean[] data) {
        for (int i = 0; i < days; i++) {
            checked[i] = data != null && i < data.length && data[i];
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
     * 指定「今天」在第几格：一根轴里今天在中间某格，左侧淡一档表示已完成、右侧正常表示待到期。
     * 这一格默认用主色高亮，与是否被点击无关。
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

    /** 该格里来自今天完成的题数；提示条要靠它把「9 道到期」拆成「其中 4 道今天排来」 */
    public int sourceAt(int index) {
        return (index >= 0 && index < days) ? source[index] : 0;
    }

    public void setOnBucketSelectedListener(OnBucketSelectedListener l) {
        listener = l;
    }

    /** 设置读屏前缀（例如「过去 7 天复习量：」），切换模式时调用 */
    public void setContentPrefix(String prefix) {
        contentPrefix = prefix == null ? "" : prefix;
        updateContentDescription();
    }

    /** 整块给一句描述，否则读屏只念到一个空 View；一屏放不下时只报概要，逐格念会读不完 */
    private void updateContentDescription() {
        StringBuilder sb = new StringBuilder(contentPrefix);
        if (days <= cellsPerScreen) {
            for (int i = 0; i < days; i++) {
                if (i > 0) sb.append('，');
                sb.append(labels[i] == null ? "" : labels[i])
                        .append(' ').append(counts[i]).append(" 道");
                if (source[i] > 0) sb.append("，其中今天完成 ").append(source[i]).append(" 道");
                if (checked[i]) sb.append("已打卡");
            }
        } else {
            int total = 0;
            int checkedDays = 0;
            int fromToday = 0;
            for (int i = 0; i < days; i++) {
                total += counts[i];
                fromToday += source[i];
                if (checked[i]) checkedDays++;
            }
            sb.append("共 ").append(days).append(" 天，合计 ").append(total).append(" 道");
            if (fromToday > 0) sb.append("，其中 ").append(fromToday).append(" 道是今天完成排来的");
            if (checkedDays > 0) sb.append("，其中 ").append(checkedDays).append(" 天已打卡");
        }
        setContentDescription(sb.toString());
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int height = resolveSize(getSuggestedMinimumHeight(), heightMeasureSpec);
        int viewport = MeasureSpec.getSize(widthMeasureSpec);
        if (viewport <= 0) viewport = getResources().getDisplayMetrics().widthPixels;
        // 格宽 = 视口宽 ÷ 一屏格数，所以「一屏 N 格」在平板和手机上都能成立。
        // 时间轴总格数超过一屏就自然变宽，交给外层 HorizontalScrollView 横向滑动。
        float cell = viewport / (float) cellsPerScreen;
        int width = Math.max(viewport, Math.round(days * cell));
        setMeasuredDimension(width, height);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int width = getWidth();
        int height = getHeight();
        if (width <= 0 || height <= 0) return;

        float cell = width / (float) days;
        float markStrip = MARK_STRIP_DP * density;            // 顶部标记行：✓ / ○ 固定挂在这条上
        float markCenterY = markStrip / 2f;
        float labelBaseline = height - 3f * density;          // 底部标签基线
        float chartBottom = height - 19f * density;           // 柱子底线
        float countLift = 18f * density + markStrip;          // 顶部数字预留高度（含标记行）
        float maxBar = chartBottom - countLift;                // 最高柱高度
        float countBaseline = chartBottom - maxBar - 4f * density;   // 计数统一一行，不会压到柱顶
        float minBar = 4f * density;
        float barWidth = cell * 0.56f;
        float zeroWidth = cell * 0.22f;

        markPaint.setStyle(Paint.Style.STROKE);
        markPaint.setStrokeCap(Paint.Cap.ROUND);
        markPaint.setStrokeJoin(Paint.Join.ROUND);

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

            // 标记行：打过卡的那天打勾；有复习没打卡的那天（含今天）画空心圈；还没到的日子与空白日不画
            if (i <= todayIndex) {
                if (checked[i]) {
                    drawCheckMark(canvas, cx, markCenterY, dim);
                } else if (count > 0) {
                    drawOpenMark(canvas, cx, markCenterY, dim);
                }
            }

            if (count <= 0) {
                // 0 值不画柱，只留一小截基座短桩（别画满格，否则像一条分割线）
                barRect.set(cx - zeroWidth / 2f, chartBottom - 3f * density,
                        cx + zeroWidth / 2f, chartBottom);
                // 今天即使还是 0 道，也要留个主色记号，否则一根轴上看不出今天在哪
                zeroPaint.setColor((isToday || isSel) ? colorPrimary : colorZero);
                zeroPaint.setAlpha(dim ? 110 : 255);
                canvas.drawRoundRect(barRect, 1.5f * density, 1.5f * density, zeroPaint);
            } else {
                float frac = DueBucketUtil.heightFraction(count, max);
                float h = minBar + (maxBar - minBar) * frac;
                barRect.set(left, chartBottom - h, right, chartBottom);
                // 颜色区分左右两半：今天之前是「已完成」用更淡的一档，今天之后是「待到期」用正常淡主色
                int base = (i < todayIndex) ? colorPast : colorBar;
                barPaint.setColor((isToday || isSel) ? colorPrimary : base);
                barPaint.setAlpha(dim ? 110 : 255);
                canvas.drawRoundRect(barRect, 2f * density, 2f * density, barPaint);
                // 柱顶叠加段：这一段是「今天完成的题」排到这一天的部分。
                // 用深一档的蓝半透明压在柱顶，柱高和柱顶数字仍是总数——叠加只回答「从哪来」。
                int fromToday = source[i];
                if (fromToday > 0) {
                    // 段高按「这一格里今天完成占的比例」线性取，不按柱高那套平方根压缩：
                    // 压缩是给不同柱之间比高矮用的，段是同一根柱内部的占比，用线性才不会把 4/12 画得像 7/12
                    float hSrc = h * (fromToday / (float) count);
                    // 按柱子外形裁一刀再画矩形：段顶跟着柱顶的圆角，段底又是齐平的一条直线
                    barClip.reset();
                    barClip.addRoundRect(barRect, 2f * density, 2f * density,
                            android.graphics.Path.Direction.CW);
                    int save = canvas.save();
                    canvas.clipPath(barClip);
                    srcPaint.setColor(colorMark);
                    // 选中那根柱的底色已经是主色，叠加段要压得更实才分得出来；别的柱按正常透明度
                    srcPaint.setAlpha(dim ? 90 : (isSel ? 255 : 150));
                    canvas.drawRect(left, chartBottom - h, right, chartBottom - h + hSrc, srcPaint);
                    canvas.restoreToCount(save);
                }
                // 数字贴在各自柱顶上方，矮柱的数字不会飘到天花板上去
                float countY = Math.max(countBaseline, chartBottom - h - 4f * density);
                countPaint.setColor((isToday || isSel) ? colorPrimary : colorText);
                countPaint.setAlpha(dim ? 120 : 255);
                canvas.drawText(String.valueOf(count), cx, countY, countPaint);
            }

            // 一屏超过 7 格时格子窄、日期又是「12/19」这种长标签，隔一格标一次，
            // 但今天和当前选中的那格必须标出来
            boolean dense = cellsPerScreen > COUNT;
            boolean showLabel = !dense || (i % 2 == 0) || isToday || isSel;
            if (showLabel) {
                String label = labels[i] == null ? "" : labels[i];
                labelPaint.setColor((isToday || isSel) ? colorPrimary : colorText);
                labelPaint.setAlpha(dim ? 130 : 255);
                canvas.drawText(label, cx, labelBaseline, labelPaint);
            }
        }
    }

    /** 打过卡的记号：深一档的蓝勾，笔画干净，不依赖字体里的 ✓ 字形 */
    private void drawCheckMark(Canvas canvas, float cx, float cy, boolean dim) {
        float r = 3.6f * density;
        android.graphics.Path p = new android.graphics.Path();
        p.moveTo(cx - r, cy + 0.1f * density);
        p.lineTo(cx - 0.9f * density, cy + r - 0.7f * density);
        p.lineTo(cx + r, cy - r + 0.4f * density);
        markPaint.setColor(colorMark);
        markPaint.setAlpha(dim ? 110 : 255);
        markPaint.setStrokeWidth(1.9f * density);
        canvas.drawPath(p, markPaint);
    }

    /** 有复习但那天没打卡：空心小圈，灰但看得清，跟勾同轴，扫一眼就能和勾区分开 */
    private void drawOpenMark(Canvas canvas, float cx, float cy, boolean dim) {
        markPaint.setColor(colorText);
        markPaint.setAlpha(dim ? 90 : 215);
        markPaint.setStrokeWidth(1.5f * density);
        canvas.drawCircle(cx, cy, 3f * density, markPaint);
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
