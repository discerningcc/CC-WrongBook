package com.example.demo;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.style.ReplacementSpan;

/**
 * 行内圆角胶囊：给「只能塞一段文本」的 TextView 用（复习页那行「上次：…」）。
 *
 * <p>不参与行高计算（不改 FontMetrics），胶囊上下各溢出 {@code padV} 一点点，
 * 所以整行高度和一整句纯文字时完全一致，不会把信息行推高。
 */
public class PillSpan extends ReplacementSpan {

    private final int bgColor;
    private final int fgColor;
    private final int padH;
    private final int padV;
    private final float radius;
    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Paint.FontMetrics fm = new Paint.FontMetrics();

    public PillSpan(int bgColor, int fgColor, int padH, int padV, float radius) {
        this.bgColor = bgColor;
        this.fgColor = fgColor;
        this.padH = padH;
        this.padV = padV;
        this.radius = radius;
    }

    @Override
    public int getSize(Paint paint, CharSequence text, int start, int end, Paint.FontMetricsInt fmInt) {
        return (int) Math.ceil(paint.measureText(text, start, end)) + padH * 2;
    }

    @Override
    public void draw(Canvas canvas, CharSequence text, int start, int end,
                     float x, int top, int y, int bottom, Paint paint) {
        float w = paint.measureText(text, start, end);
        paint.getFontMetrics(fm);
        rect.set(x + padH, y + fm.ascent - padV, x + padH + w, y + fm.descent + padV);
        bgPaint.setColor(bgColor);
        canvas.drawRoundRect(rect, radius, radius, bgPaint);
        int old = paint.getColor();
        paint.setColor(fgColor);
        canvas.drawText(text, start, end, x + padH, y, paint);
        paint.setColor(old);
    }
}
