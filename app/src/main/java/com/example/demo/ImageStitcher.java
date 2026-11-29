package com.example.demo;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * 多图拼接：把选中的图片按网格顺序拼成一张长图。
 * 纵向是默认形态（题目/答案截图多是竖图），横向留给板书、表格；
 * 统一宽度（或横向时统一高度）后等比缩放，超出画布上限整体压缩，避免 OOM。
 *
 * 排版口径抽在 {@link #computeLayout}，纯整数运算，可直接跑 JVM 单测。
 */
public final class ImageStitcher {

    public static final int MAX_WIDTH = 1080;
    public static final int MAX_HEIGHT = 4096;
    public static final long MAX_PIXELS = 8_000_000L;

    /** OOM 时依次降档：宽度上限、高度上限、像素上限同步缩小。 */
    private static final double[] RETRY_SCALE = {1.0, 0.85, 0.7};

    private ImageStitcher() {
    }

    /** 排版结果：画布尺寸 + 每张的目标绘制尺寸与左上角偏移（px）。 */
    static final class Layout {
        final int width;
        final int height;
        final int[] widths;
        final int[] heights;
        final int[] xs;
        final int[] ys;

        Layout(int width, int height, int[] widths, int[] heights, int[] xs, int[] ys) {
            this.width = width;
            this.height = height;
            this.widths = widths;
            this.heights = heights;
            this.xs = xs;
            this.ys = ys;
        }
    }

    /**
     * 计算拼接画布与每张的位置。
     * 纵向：统一到「最宽那张（不超过 maxW）」的宽度；横向：统一到「最高那张（不超过 maxH）」的高度。
     * 总高（或总宽）与总像素超限时用一个统一系数 f 整体缩小，保证不变形。
     * 入参非法（空列表、宽高非正）返回 null。
     */
    static Layout computeLayout(int[] srcW, int[] srcH, boolean vertical, int gap,
                                int maxW, int maxH, long maxPixels) {
        if (srcW == null || srcH == null) return null;
        final int n = Math.min(srcW.length, srcH.length);
        if (n <= 0) return null;
        final int seam = Math.max(0, gap);
        for (int i = 0; i < n; i++) {
            if (srcW[i] <= 0 || srcH[i] <= 0) return null;
        }

        // 统一基准：纵向取最宽那张的宽度、横向取最高那张的高度，再被画布上限压住
        int base = 0;
        for (int i = 0; i < n; i++) {
            base = Math.max(base, vertical ? srcW[i] : srcH[i]);
        }
        base = Math.min(base, vertical ? maxW : maxH);
        if (base <= 0) return null;

        final int[] w = new int[n];
        final int[] h = new int[n];
        final int[] xs = new int[n];
        final int[] ys = new int[n];
        double f = 1.0;

        // 最多收敛几次：每次只往小调，正常两三轮即满足高度/像素上限
        for (int attempt = 0; attempt < 6; attempt++) {
            final int side = Math.max(1, (int) Math.floor(base * f));
            int total = 0;
            for (int i = 0; i < n; i++) {
                if (vertical) {
                    w[i] = side;
                    h[i] = Math.max(1, (int) Math.floor(srcH[i] * (double) side / srcW[i]));
                    total += h[i] + (i < n - 1 ? seam : 0);
                } else {
                    h[i] = side;
                    w[i] = Math.max(1, (int) Math.floor(srcW[i] * (double) side / srcH[i]));
                    total += w[i] + (i < n - 1 ? seam : 0);
                }
            }
            final int canvasW = vertical ? w[0] : total;
            final int canvasH = vertical ? total : h[0];
            final long pixels = (long) canvasW * canvasH;
            final boolean fitsLong = vertical ? total <= maxH : total <= maxW;
            final boolean fitsPixels = maxPixels <= 0 || pixels <= maxPixels;

            if (fitsLong && fitsPixels) {
                int offset = 0;
                for (int i = 0; i < n; i++) {
                    xs[i] = vertical ? 0 : offset;
                    ys[i] = vertical ? offset : 0;
                    offset += (vertical ? h[i] : w[i]) + (i < n - 1 ? seam : 0);
                }
                return new Layout(canvasW, canvasH, w, h, xs, ys);
            }
            if (!fitsLong) {
                f *= vertical ? (double) maxH / total : (double) maxW / total;
            }
            if (!fitsPixels && pixels > 0) {
                f *= Math.sqrt((double) maxPixels / pixels);
            }
            f = Math.min(f, 0.9999);
            if (f <= 0) return null;
        }
        return null;
    }

    /**
     * 后台线程执行：按已排序的路径拼成一张 JPEG 写入私有图片目录，返回新文件绝对路径。
     * 任一源图缺失或损坏即中止；OOM 时自动降一档重来。
     */
    public static String stitch(Context context, List<String> paths, boolean vertical) throws Exception {
        if (context == null || paths == null || paths.size() < 2) {
            throw new Exception("至少需要 2 张图片");
        }
        final int n = paths.size();
        final List<File> files = new ArrayList<>(n);
        final int[] srcW = new int[n];
        final int[] srcH = new int[n];
        for (int i = 0; i < n; i++) {
            String p = paths.get(i);
            File file = p == null ? null : new File(p);
            if (file == null || !file.isFile()) throw new Exception("有图片已不存在，拼接已取消");
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(p, bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                throw new Exception("有图片已损坏，拼接已取消");
            }
            files.add(file);
            srcW[i] = bounds.outWidth;
            srcH[i] = bounds.outHeight;
        }

        RuntimeException last = null;
        for (double scale : RETRY_SCALE) {
            final int maxW = Math.max(1, (int) (MAX_WIDTH * scale));
            final int maxH = Math.max(1, (int) (MAX_HEIGHT * scale));
            final long maxPixels = (long) (MAX_PIXELS * scale * scale);
            Layout layout = computeLayout(srcW, srcH, vertical, 0, maxW, maxH, maxPixels);
            if (layout == null) continue;
            Bitmap out = null;
            try {
                out = Bitmap.createBitmap(layout.width, layout.height, Bitmap.Config.ARGB_8888);
                Canvas canvas = new Canvas(out);
                canvas.drawColor(Color.WHITE);
                Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
                for (int i = 0; i < n; i++) {
                    Bitmap src = decodeFor(files.get(i), layout.widths[i], layout.heights[i]);
                    if (src == null) throw new Exception("有图片已损坏，拼接已取消");
                    Bitmap scaled = Bitmap.createScaledBitmap(src, layout.widths[i], layout.heights[i], true);
                    if (scaled != src) src.recycle();
                    canvas.drawBitmap(scaled, layout.xs[i], layout.ys[i], paint);
                    scaled.recycle();
                }
                return ImageUtils.writeJpegToPrivate(context, out);
            } catch (OutOfMemoryError e) {
                last = new RuntimeException("图片过大，拼接失败");
            } finally {
                if (out != null && !out.isRecycled()) out.recycle();
            }
        }
        throw last != null ? last : new Exception("拼接失败");
    }

    /** 采样解码：保证解出的图不小于目标尺寸，再交给 Canvas 精确缩放。 */
    private static Bitmap decodeFor(File file, int targetW, int targetH) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
        int sample = 1;
        while (bounds.outWidth / (sample * 2) >= targetW
                && bounds.outHeight / (sample * 2) >= targetH) {
            sample *= 2;
        }
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        try {
            return BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
        } catch (OutOfMemoryError e) {
            return null;
        }
    }
}
