package com.example.demo;

import android.app.Activity;
import android.app.Dialog;
import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.content.ContentResolver;
import android.util.Log;
import android.util.LruCache;
import android.util.SparseArray;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.widget.ViewPager2;

import com.github.chrisbanes.photoview.PhotoView;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

/**
 * 复习页 / 题目详情页 / 编辑页共用的图片加载与全屏看图组件。
 *
 * 内联缩略图按目标宽度采样解码，全屏图按屏幕最长边采样解码；解码在后台线程执行，
 * 主线程回贴，ImageView tag 防止视图复用串图。全屏位图尺寸较大，不进内存缓存。
 */
public final class ImageLoader {

    private static final String TAG = "ImageLoader";

    /** 内存缓存上限 24MB，只缓存内联缩略图 */
    private static final int MEM_BYTES = 24 * 1024 * 1024;

    private static final LruCache<String, Bitmap> MEM = new LruCache<String, Bitmap>(MEM_BYTES) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value == null ? 0 : value.getByteCount();
        }
    };

    private static final ExecutorService POOL = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "image-loader");
        t.setPriority(Thread.MIN_PRIORITY + 1);
        t.setDaemon(true);
        return t;
    });

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** 列表网格缩略图的磁盘缓存目录（带白边裁剪后的小图） */
    private static File thumbDir;

    /** 当前打开中的看图翻页器与适配器，供采集缩放/平移状态；关闭后清空 */
    private static ViewPager2 sActivePager;
    private static PhotoPagerAdapter sActiveAdapter;

    /** 当前打开中的保存菜单及其展开态；看图关闭时一并收起 */
    private static Dialog sSaveMenu;
    private static boolean sSaveMenuOpen;

    /** 当前打开中的看图弹窗；菜单里「多选」这类动作要先收起看图再交给页面 */
    private static Dialog sFullscreenDialog;

    /** 大图内删除回调：仅加题页挂载；复习/详情页不传，菜单不出现删除项 */
    public interface OnImageDeleteListener {
        void onDeleteRequested(String path);
    }

    /**
     * 编辑回调：非空时菜单出现「编辑图片」，点击后由调用方打开编辑页。
     * 菜单本身不碰任何题库数据；编辑结果如何替换路径、如何落库，全由调用方决定。
     */
    public interface OnImageEditListener {
        void onEditRequested(String path);
    }

    /**
     * 多选回调：非空时菜单出现「多选」，点击后由调用方进入多选态并把这幅图作为首个勾选项。
     * 只有加题页会挂这个回调，复习/详情页的菜单保持原样。
     */
    public interface OnImageMultiSelectListener {
        void onMultiSelectRequested(String path);
    }

    private ImageLoader() {
    }

    /**
     * 只读图片原始像素尺寸（不解码整图），用于单图自适应排版；失败返回 null。
     */
    public static int[] readImageSize(String path) {
        if (path == null || path.isEmpty()) return null;
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
        return new int[]{bounds.outWidth, bounds.outHeight};
    }

    /**
     * 内联缩略图（原图口径，不裁白边）：按 targetWidthPx 等比采样后贴到 iv；文件缺失或解码失败时清空。
     */
    public static void bindThumb(Context activity, ImageView iv, String path, int targetWidthPx) {
        if (activity == null || iv == null) return;
        String key = (path == null ? "" : path) + "@w" + targetWidthPx;
        iv.setTag(R.id.thumb, key);

        if (path == null || path.isEmpty()) {
            iv.setImageDrawable(null);
            return;
        }

        Bitmap cached = MEM.get(key);
        if (cached != null) {
            iv.setImageBitmap(cached);
            return;
        }

        iv.setImageDrawable(null);
        final Context app = activity.getApplicationContext();
        POOL.execute(() -> {
            // 解码宽度留 2 倍余量，贴到 ImageView 时由其等比缩小
            Bitmap bmp = decodeSampled(new File(path), Math.max(300, targetWidthPx * 2));
            if (bmp != null) MEM.put(key, bmp);
            final Bitmap out = bmp;
            MAIN.post(() -> {
                if (key.equals(iv.getTag(R.id.thumb))) {
                    iv.setImageBitmap(out);
                }
            });
        });
    }

    /**
     * 列表网格首图缩略图：裁掉四周近白边后按列宽等比缩放贴到 iv；带磁盘缓存。
     * 与 {@link #bindThumb} 的区别：网格图需要白边裁剪放大内容，且列宽随横竖屏变化。
     */
    public static void bindGridThumb(Context context, ImageView iv, String path, int targetWidthPx) {
        bindTrimThumb(context, iv, path, targetWidthPx);
    }

    /**
     * 修改题目页图片行的缩略图：口径与列表首图完全一致（自动去白边 + 「列表缩略图」留白比例），
     * 同一套内存/磁盘缓存，设置一改就换新图。
     */
    public static void bindEditThumb(Context context, ImageView iv, String path, int targetWidthPx) {
        bindTrimThumb(context, iv, path, targetWidthPx);
    }

    /** 裁白边缩略图的公共实现：开关关闭时退回原图口径，与设置页「此项暂不生效」对齐 */
    private static void bindTrimThumb(Context context, ImageView iv, String path, int targetWidthPx) {
        if (!SettingsActivity.isAutoTrimEnabled(context)) {
            bindThumb(context, iv, path, targetWidthPx);
            return;
        }
        if (iv == null) return;
        // 留白比例进 key 与缓存名：设置一改就能拿到新图，不必等清理
        final int marginPercent = SettingsActivity.getTrimMarginThumbPercent(context);
        String key = (path == null ? "" : path) + "@g" + targetWidthPx + "@m" + marginPercent;
        iv.setTag(R.id.thumb, key);

        if (path == null || path.isEmpty()) {
            iv.setImageDrawable(null);
            return;
        }

        Bitmap cached = MEM.get(key);
        if (cached != null) {
            iv.setImageBitmap(cached);
            return;
        }

        iv.setImageDrawable(null);
        final Context app = context.getApplicationContext();
        POOL.execute(() -> {
            final Bitmap bmp = getOrCreateGridThumb(app, path, targetWidthPx, marginPercent);
            if (bmp == null) return;
            MAIN.post(() -> {
                if (key.equals(iv.getTag(R.id.thumb))) {
                    iv.setImageBitmap(bmp);
                }
            });
        });
    }

    /** 行被回收时调用：清 tag，让还在路上的任务失效。 */
    public static void releaseThumb(ImageView iv) {
        iv.setTag(R.id.thumb, null);
        iv.setImageDrawable(null);
    }

    private static Bitmap getOrCreateGridThumb(Context context, String path, int targetW, int marginPercent) {
        String key = path + "@g" + targetW + "@m" + marginPercent;
        Bitmap mem = MEM.get(key);
        if (mem != null) return mem;

        File src = new File(path);
        if (!src.isFile()) return null;

        File cache = new File(gridDir(context), gridCacheName(src, targetW, marginPercent));
        if (cache.isFile()) {
            Bitmap fromDisk = BitmapFactory.decodeFile(cache.getAbsolutePath());
            if (fromDisk != null) {
                MEM.put(key, fromDisk);
                return fromDisk;
            }
            cache.delete();   // 缩略文件坏了，重建
        }

        Bitmap thumb = makeGridThumb(src, targetW, marginPercent);
        if (thumb == null) return null;
        MEM.put(key, thumb);
        writeGridThumb(cache, thumb);
        return thumb;
    }

    /** 采样解码 -> 裁白边 -> 按宽度等比缩放，避免 OOM */
    private static Bitmap makeGridThumb(File src, int targetW, int marginPercent) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(src.getAbsolutePath(), bounds);
        int w = bounds.outWidth;
        int h = bounds.outHeight;
        if (w <= 0 || h <= 0) return null;

        int want = Math.max(300, targetW * 2);
        int sample = 1;
        while (w / (sample * 2) >= want) sample *= 2;

        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        opts.inPreferredConfig = Bitmap.Config.RGB_565;

        Bitmap bmp;
        try {
            bmp = BitmapFactory.decodeFile(src.getAbsolutePath(), opts);
        } catch (OutOfMemoryError e) {
            return null;
        }
        if (bmp == null) return null;

        Bitmap trimmed = trimWhite(bmp, marginPercent);
        int tw = trimmed.getWidth();
        int th = trimmed.getHeight();
        int newH = Math.max(1, Math.round(th * (float) targetW / tw));

        Bitmap scaled = Bitmap.createScaledBitmap(trimmed, targetW, newH, true);
        if (scaled != trimmed) trimmed.recycle();
        if (bmp != scaled) bmp.recycle();
        return scaled;
    }

    /**
     * 裁掉四周接近纯白的边。口径与编辑页的自动去白边完全一致，都在 {@link AutoTrim} 里，
     * 这里只负责把分析框换算回原图坐标裁出位图。四周保留的白边按 marginPercent（0..10）算，
     * 内容已经占满（白边很少）时原样返回。
     */
    private static Bitmap trimWhite(Bitmap src, int marginPercent) {
        int aw = Math.min(AutoTrim.ANALYSIS_WIDTH, src.getWidth());
        int ah = Math.max(1, src.getHeight() * aw / src.getWidth());
        Bitmap small = Bitmap.createScaledBitmap(src, aw, ah, false);
        int[] px = new int[aw * ah];
        small.getPixels(px, 0, aw, 0, 0, aw, ah);

        AutoTrim.Result res = AutoTrim.find(px, aw, ah, marginPercent / 100f);
        if (!res.changed) {
            if (small != src) small.recycle();
            return src;
        }

        float sx = (float) src.getWidth() / aw;
        float sy = (float) src.getHeight() / ah;
        int ox = Math.round(res.left * sx);
        int oy = Math.round(res.top * sy);
        int ow = Math.round((res.right - res.left + 1) * sx);
        int oh = Math.round((res.bottom - res.top + 1) * sy);
        ow = Math.min(ow, src.getWidth() - ox);
        oh = Math.min(oh, src.getHeight() - oy);

        Bitmap out = Bitmap.createBitmap(src, ox, oy, ow, oh);
        if (small != src) small.recycle();
        return out;
    }

    private static void writeGridThumb(File cache, Bitmap bmp) {
        File parent = cache.getParentFile();
        if (parent == null || (!parent.isDirectory() && !parent.mkdirs())) return;

        File tmp = new File(cache.getAbsolutePath() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            bmp.compress(Bitmap.CompressFormat.JPEG, 90, out);
            out.flush();
        } catch (Exception e) {
            tmp.delete();
            return;
        }
        if (!tmp.renameTo(cache)) tmp.delete();
    }

    /** 缩略文件名：<原图名去扩展>_<原图修改时间>_w<列宽>_m<留白百分比>.jpg —— 原图或比例一变名字就变，也能反查原图 */
    private static String gridCacheName(File src, int targetW, int marginPercent) {
        return ThumbNameUtil.nameOf(src.getName(), src.lastModified(), targetW, marginPercent);
    }

    /** 某张原图被删掉后，把它各个列宽的缩略图缓存一起删掉（按文件名里的原图名匹配） */
    public static void dropThumbsFor(Context context, String srcPath) {
        if (srcPath == null || srcPath.isEmpty()) return;
        String stem = ThumbNameUtil.stemOf(srcPath);
        File[] thumbs = gridDir(context).listFiles();
        if (thumbs == null) return;
        for (File t : thumbs) {
            String[] p = ThumbNameUtil.parse(t.getName());
            if (p != null && stem.equals(p[0])) t.delete();
        }
    }

    /**
     * 清缩略图缓存：原图已不在的条目删掉，同一原图同一列宽只留最新那份（改过图之后旧缩略会留着），
     * 老的 md5 命名缓存也一并清掉（列表滚过去自然重建，不会丢任何数据）。
     */
    public static void sweepThumbs(Context context) {
        File dir = gridDir(context);
        File[] thumbs = dir.listFiles();
        if (thumbs == null || thumbs.length == 0) return;

        Set<String> alive = new HashSet<>();
        File[] srcs = context.getDir("images", Context.MODE_PRIVATE).listFiles();
        if (srcs != null) {
            for (File f : srcs) alive.add(ThumbNameUtil.stemOf(f.getName()));
        }

        Map<String, String> keepMtime = new HashMap<>();
        int removed = 0;
        for (File t : thumbs) {
            if (!t.isFile()) continue;
            String[] p = ThumbNameUtil.parse(t.getName());
            if (p == null || !alive.contains(p[0])) {
                if (t.delete()) removed++;
                continue;
            }
            // 老格式（没有 _m 比例段）的新 key 永远不会命中，直接回收，免得白占缓存
            if (p[3].isEmpty()) {
                if (t.delete()) removed++;
                continue;
            }
            // 同一原图、同一列宽、同一留白比例只留最新那份；比例不同是不同档，各自保留
            String key = p[0] + "@" + p[2] + "@" + p[3];
            String prev = keepMtime.get(key);
            if (prev == null || Long.parseLong(p[1]) > Long.parseLong(prev)) {
                keepMtime.put(key, p[1]);
            }
        }
        for (File t : thumbs) {
            if (!t.isFile()) continue;
            String[] p = ThumbNameUtil.parse(t.getName());
            if (p == null || !alive.contains(p[0])) continue;
            String best = keepMtime.get(p[0] + "@" + p[2] + "@" + p[3]);
            if (best != null && !best.equals(p[1])) {
                if (t.delete()) removed++;
            }
        }
        if (removed > 0) Log.d("ImageLoader", "sweepThumbs removed " + removed);
    }

    private static File gridDir(Context context) {
        if (thumbDir == null) {
            thumbDir = new File(context.getCacheDir(), "thumbs_grid");
            if (!thumbDir.isDirectory()) thumbDir.mkdirs();
        }
        return thumbDir;
    }

    /** 单图全屏看图兼容入口。 */
    public static void openFullscreen(final Activity activity, String path) {
        List<String> paths = new ArrayList<>(1);
        paths.add(path);
        openFullscreen(activity, paths, 0, null, null, false, null);
    }

    /** 多图翻页入口（无关闭回调）。 */
    public static void openFullscreen(final Activity activity, final List<String> paths, int startIndex) {
        openFullscreen(activity, paths, startIndex, null, null, false, null);
    }

    /** 多图翻页入口（无缩放状态恢复）。 */
    public static void openFullscreen(final Activity activity, final List<String> paths, int startIndex,
                                      final Runnable onDismiss) {
        openFullscreen(activity, paths, startIndex, onDismiss, null, false, null);
    }

    /**
     * 采集当前打开看图当前页的缩放/平移矩阵（supp matrix，9 个值）；无打开中的看图时返回 null。
     * 供调用方在 onSaveInstanceState 中留存，旋转重建后回贴。
     */
    public static float[] captureSuppMatrix() {
        if (sActivePager == null || sActiveAdapter == null) return null;
        int pos = sActivePager.getCurrentItem();
        PhotoView pv = sActiveAdapter.viewAt(pos);
        if (pv == null) return null;
        Matrix m = new Matrix();
        pv.getSuppMatrix(m);
        float[] values = new float[9];
        m.getValues(values);
        return values;
    }

    /**
     * 采集当前打开看图停在第几页；无打开中的看图时返回 -1。
     * 旋转留存必须用它而不是「打开看图时传进来的下标」：用户翻过页之后，只有这里才是真实位置。
     */
    public static int capturePagerIndex() {
        if (sActivePager == null) return -1;
        return sActivePager.getCurrentItem();
    }

    /** 采集保存菜单是否展开；供调用方在 onSaveInstanceState 中留存，旋转重建后重显。 */
    public static boolean captureSaveMenuOpen() {
        return sSaveMenuOpen;
    }

    /** 从当前打开的看图中移除当前页；组内清空则关闭看图。无打开中的看图时忽略。 */
    public static void removeCurrentViewerImage() {
        if (sActiveAdapter != null) sActiveAdapter.removeCurrent();
    }

    /**
     * 把正在显示的大图从 oldPath 换成 newPath（编辑完成后用）；没打开看图或不在列表里时忽略。
     * 缩略图那边由调用方自己刷新，这里只管看图里那一页。
     */
    public static void replaceViewerPath(String oldPath, String newPath) {
        if (sActiveAdapter == null || oldPath == null || newPath == null) return;
        sActiveAdapter.replacePath(oldPath, newPath);
    }

    /**
     * 图片操作菜单：固定「保存到本地」；deleteListener 非空时追加「删除当前图」。
     * 大图长按与内联缩略图长按共用同一套文案、动作与 Toast 口径。
     */
    public static void showImageMenu(Context context, String path, OnImageDeleteListener deleteListener) {
        showImageMenu(context, path, deleteListener, null);
    }

    /**
     * 同上，额外支持「编辑图片」：editListener 非空时置顶多一项，交由调用方打开编辑页。
     * 菜单只负责发出「要编辑这张图」这一下信号，旋转裁剪与落盘都在编辑页和调用方那边完成。
     */
    public static void showImageMenu(Context context, String path, OnImageDeleteListener deleteListener,
                                     OnImageEditListener editListener) {
        showImageMenu(context, path, deleteListener, editListener, null);
    }

    /**
     * 在「编辑图片」之后再支持「多选」：multiListener 非空时菜单多一项，点击进入多选态。
     * 参数顺序固定为 删除 → 编辑 → 多选，调用方按需传 null。
     */
    public static void showImageMenu(Context context, String path, OnImageDeleteListener deleteListener,
                                     OnImageEditListener editListener,
                                     OnImageMultiSelectListener multiListener) {
        if (context == null) return;
        if (path == null || path.isEmpty()) {
            Toast.makeText(context, "图片已不存在", Toast.LENGTH_SHORT).show();
            return;
        }
        Activity activity = context instanceof Activity ? (Activity) context : null;
        if (activity == null || activity.isFinishing()) return;
        List<String> labels = new ArrayList<>();
        List<Runnable> runs = new ArrayList<>();
        if (editListener != null) {
            labels.add("编辑图片");
            runs.add(() -> editListener.onEditRequested(path));
        }
        if (multiListener != null) {
            labels.add("多选");
            runs.add(() -> multiListener.onMultiSelectRequested(path));
        }
        labels.add("保存到本地");
        runs.add(() -> saveImage(context.getApplicationContext(), path));
        if (deleteListener != null) {
            labels.add("删除当前图");
            runs.add(() -> deleteListener.onDeleteRequested(path));
        }
        // 首行主按钮，其余次级；删除行单独走危险描边，和删除确认弹窗同一语义色
        int[] styles = new int[labels.size()];
        for (int i = 0; i < styles.length; i++) {
            styles[i] = "删除当前图".equals(labels.get(i))
                    ? AppDialog.STYLE_DANGER
                    : (i == 0 ? AppDialog.STYLE_PRIMARY : AppDialog.STYLE_SECONDARY);
        }
        Dialog menu = AppDialog.actions(activity, "图片操作", null,
                labels.toArray(new String[0]),
                runs.toArray(new Runnable[0]),
                styles,
                () -> { });
        menu.setOnDismissListener(d -> {
            sSaveMenuOpen = false;
            sSaveMenu = null;
        });
        sSaveMenu = menu;
        sSaveMenuOpen = true;
    }

    /** 后台线程把指定图片写入系统相册，主线程回 Toast；路径/文件无效时提示「图片已不存在」。 */
    private static void saveImage(Context appContext, String path) {
        // 已删除存储权限：Android 10 以下直写公共目录必然失败，这里直接给出明确提示
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            Toast.makeText(appContext, "当前系统版本不支持直接保存到相册（需 Android 10 及以上）",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        if (path == null || path.isEmpty()) {
            MAIN.post(() -> Toast.makeText(appContext, "图片已不存在", Toast.LENGTH_SHORT).show());
            return;
        }
        final File src = new File(path);
        if (!src.isFile()) {
            MAIN.post(() -> Toast.makeText(appContext, "图片已不存在", Toast.LENGTH_SHORT).show());
            return;
        }
        POOL.execute(() -> {
            String msg;
            try {
                boolean ok = saveImageToGallery(appContext, src);
                msg = ok ? "已保存到相册" : "保存失败";
            } catch (Exception e) {
                Log.w(TAG, "save image to gallery failed: " + path, e);
                msg = "保存失败";
            }
            final String out = msg;
            MAIN.post(() -> Toast.makeText(appContext, out, Toast.LENGTH_SHORT).show());
        });
    }

    /**
     * 批量保存到系统相册：逐张写入 Pictures/错题本，全部处理完只回一次 Toast。
     * 与单张保存同口径，只走 Android 10+ 的 MediaStore；更早版本直接提示不支持。
     */
    public static void saveImagesToGallery(Context appContext, List<String> paths) {
        if (paths == null || paths.isEmpty()) return;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            Toast.makeText(appContext, "当前系统版本不支持直接保存到相册（需 Android 10 及以上）",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        final List<File> files = new ArrayList<>();
        for (String p : paths) {
            if (p == null || p.isEmpty()) continue;
            File f = new File(p);
            if (f.isFile()) files.add(f);
        }
        if (files.isEmpty()) {
            Toast.makeText(appContext, "图片已不存在", Toast.LENGTH_SHORT).show();
            return;
        }
        POOL.execute(() -> {
            int saved = 0;
            for (File f : files) {
                try {
                    if (saveImageToGallery(appContext, f)) saved++;
                } catch (Exception e) {
                    Log.w(TAG, "batch save image failed: " + f.getAbsolutePath(), e);
                }
            }
            final int ok = saved;
            final int total = files.size();
            String msg = ok == total
                    ? "已保存 " + ok + " 张到相册"
                    : "已保存 " + ok + "/" + total + " 张，部分失败";
            MAIN.post(() -> Toast.makeText(appContext, msg, Toast.LENGTH_SHORT).show());
        });
    }

    /**
     * 全屏看图：同题图片左右翻页，顶部显示 当前/总数 页码；点按图片或周围黑边关闭。
     * 每张图采样到屏幕最长边以内后交给 PhotoView 缩放查看；文件缺失或解码失败该页留空。
     * 弹窗关闭时回调 onDismiss（可为空），供调用方清理「看图打开中」的留存状态。
     * restoreSupp 为旋转重建后需要回贴的缩放/平移矩阵（9 个值，可为空），仅作用于起始页。
     * restoreSaveMenu 为旋转重建后是否需要重新展开保存菜单。
     */
    public static void openFullscreen(final Activity activity, final List<String> paths, int startIndex,
                                      final Runnable onDismiss, final float[] restoreSupp,
                                      final boolean restoreSaveMenu) {
        openFullscreen(activity, paths, startIndex, onDismiss, restoreSupp, restoreSaveMenu, null, null);
    }

    /**
     * 全屏看图：同题图片左右翻页，顶部显示 当前/总数 页码；点按图片或周围黑边关闭。
     * 每张图采样到屏幕最长边以内后交给 PhotoView 缩放查看；文件缺失或解码失败该页留空。
     * 弹窗关闭时回调 onDismiss（可为空），供调用方清理「看图打开中」的留存状态。
     * restoreSupp 为旋转重建后需要回贴的缩放/平移矩阵（9 个值，可为空），仅作用于起始页。
     * restoreSaveMenu 为旋转重建后是否需要重新展开保存菜单。
     * deleteListener 非空时，大图长按菜单额外提供「删除当前图」；为空则不显示删除项。
     */
    public static void openFullscreen(final Activity activity, final List<String> paths, int startIndex,
                                      final Runnable onDismiss, final float[] restoreSupp,
                                      final boolean restoreSaveMenu,
                                      final OnImageDeleteListener deleteListener) {
        openFullscreen(activity, paths, startIndex, onDismiss, restoreSupp, restoreSaveMenu,
                deleteListener, null);
    }

    /**
     * 同上，额外支持大图里「编辑图片」：editListener 非空时菜单置顶多一项。
     * 编辑完成后调用方负责替换路径并落库，再调 {@link #replaceViewerPath} 让正在看的大图跟着换。
     */
    public static void openFullscreen(final Activity activity, final List<String> paths, int startIndex,
                                      final Runnable onDismiss, final float[] restoreSupp,
                                      final boolean restoreSaveMenu,
                                      final OnImageDeleteListener deleteListener,
                                      final OnImageEditListener editListener) {
        openFullscreen(activity, paths, startIndex, onDismiss, restoreSupp, restoreSaveMenu,
                deleteListener, editListener, null);
    }

    /**
     * 同上一版，再支持大图里「多选」：multiListener 非空时菜单多一项，
     * 与内联缩略图长按菜单保持同一套文案与顺序（编辑 → 多选 → 保存 → 删除）。
     */
    public static void openFullscreen(final Activity activity, final List<String> paths, int startIndex,
                                      final Runnable onDismiss, final float[] restoreSupp,
                                      final boolean restoreSaveMenu,
                                      final OnImageDeleteListener deleteListener,
                                      final OnImageEditListener editListener,
                                      final OnImageMultiSelectListener multiListener) {
        if (activity == null || activity.isFinishing()) return;
        if (paths == null || paths.isEmpty()) {
            Toast.makeText(activity, "图片已不存在", Toast.LENGTH_SHORT).show();
            return;
        }
        // 拷贝一份快照，避免调用方后续重建清空列表影响已打开的看图
        final List<String> snapshot = new ArrayList<>(paths);
        final int size = snapshot.size();
        final int start = Math.max(0, Math.min(startIndex, size - 1));

        Dialog dialog = new Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        View view = activity.getLayoutInflater().inflate(R.layout.dialog_photo_view, null);
        final ViewPager2 pager = view.findViewById(R.id.photo_pager);
        final LinearLayout dots = view.findViewById(R.id.photo_dots);

        dialog.setOnDismissListener(d -> {
            if (sFullscreenDialog == dialog) sFullscreenDialog = null;
            // 看图关闭时一并收起仍展开的保存菜单
            if (sSaveMenu != null) {
                sSaveMenu.dismiss();
            }
            sActivePager = null;
            sActiveAdapter = null;
            if (onDismiss != null) onDismiss.run();
        });

        Window window = dialog.getWindow();
        if (window != null) {
            window.getDecorView().setPadding(0, 0, 0, 0);
            window.setBackgroundDrawableResource(android.R.color.black);
            WindowManager.LayoutParams params = window.getAttributes();
            params.width = WindowManager.LayoutParams.MATCH_PARENT;
            params.height = WindowManager.LayoutParams.MATCH_PARENT;
            window.setAttributes(params);
        }

        dialog.setContentView(view);

        android.util.DisplayMetrics dm = activity.getResources().getDisplayMetrics();
        final int screenMax = Math.max(dm.widthPixels, dm.heightPixels);

        if (size <= 1) {
            dots.setVisibility(View.GONE);
        } else {
            dots.setVisibility(View.VISIBLE);
            final int activeDot = Math.round(10 * dm.density);
            final int inactiveDot = Math.round(8 * dm.density);
            final int dotGap = Math.round(8 * dm.density);
            final List<View> dotViews = new ArrayList<>();
            for (int i = 0; i < dots.getChildCount(); i++) {
                dotViews.add(dots.getChildAt(i));
            }
            final int[] current = {start};
            final Runnable renderDots = () -> {
                for (int i = 0; i < dotViews.size(); i++) {
                    View dot = dotViews.get(i);
                    if (i >= size) {
                        dot.setVisibility(View.GONE);
                        continue;
                    }
                    boolean active = i == current[0];
                    dot.setVisibility(View.VISIBLE);
                    dot.setBackgroundResource(active ? R.drawable.dot_active : R.drawable.dot_inactive);
                    LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) dot.getLayoutParams();
                    int d = active ? activeDot : inactiveDot;
                    lp.width = d;
                    lp.height = d;
                    lp.leftMargin = i > 0 ? dotGap : 0;
                    dot.setLayoutParams(lp);
                }
            };
            renderDots.run();
            pager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
                @Override
                public void onPageSelected(int position) {
                    current[0] = position;
                    renderDots.run();
                }
            });
        }
        PhotoPagerAdapter adapter = new PhotoPagerAdapter(dialog, activity, snapshot, screenMax, start, restoreSupp,
                () -> snapshot.get(pager.getCurrentItem()), deleteListener, editListener, multiListener);
        pager.setAdapter(adapter);
        adapter.attachPager(pager);
        pager.setCurrentItem(start, false);
        sActivePager = pager;
        sActiveAdapter = adapter;
        sFullscreenDialog = dialog;

        dialog.show();

        // 旋转重建后按留存标识重显保存菜单；等视图布局完成后再弹，避免窗口未附着
        if (restoreSaveMenu) {
            pager.post(adapter::showSaveMenu);
        }
    }

    /** 收起正在打开的全屏看图；没开着就什么都不做，供菜单里「多选」这类要先离开看图的动作使用 */
    public static void closeFullscreen() {
        Dialog dialog = sFullscreenDialog;
        if (dialog != null && dialog.isShowing()) dialog.dismiss();
    }

    /**
     * 旋转等配置变更前把浮层收干净：图片菜单与全屏看图都关掉，静态引用和开合标记一并复位。
     * 只收界面、不动调用方已写进 Bundle 的留存键——新实例起来后会按那些键重显。
     * 不这么做的话，旧页面的菜单弹窗会一直挂在静态字段上，sSaveMenuOpen 脏留为 true，
     * 下一次旋转就会凭空弹出一个没人点过的菜单。
     */
    public static void dismissTransientUi() {
        Dialog menu = sSaveMenu;
        if (menu != null && menu.isShowing()) menu.dismiss();
        Dialog dialog = sFullscreenDialog;
        if (dialog != null && dialog.isShowing()) dialog.dismiss();
    }

    /** 按 wantPx 对最长边采样解码；文件不存在、尺寸非法或 OOM 时返回 null。 */
    private static Bitmap decodeSampled(File src, int wantPx) {
        if (src == null || !src.isFile()) return null;

        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(src.getAbsolutePath(), bounds);
        int w = bounds.outWidth;
        int h = bounds.outHeight;
        if (w <= 0 || h <= 0) return null;

        int want = Math.max(1, wantPx);
        int sample = 1;
        if (want >= 2000) {
            // 全屏看图：保证解码结果长边不超过 want，原图档 4096 的图也不会整张进内存
            while (Math.max(w, h) / sample > want) sample *= 2;
        } else {
            while (Math.max(w, h) / (sample * 2) >= want) sample *= 2;
        }

        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        // 全屏与内联大图保留 24 位色，避免落盘高清图在这里又被降到 16 位
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;

        try {
            return BitmapFactory.decodeFile(src.getAbsolutePath(), opts);
        } catch (OutOfMemoryError e) {
            return null;
        }
    }

    /**
     * 把当前图片原样写入系统相册 Pictures/错题本，时间戳命名；返回是否成功。
     * 只走 Android 10+ 的 MediaStore（免存储权限）；更早版本由调用方拦下并提示。
     */
    private static boolean saveImageToGallery(Context ctx, File src) throws Exception {
        String ext = extensionOf(src.getName());
        String mime = "png".equals(ext) ? "image/png" : "image/jpeg";
        String baseName = new SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.getDefault())
                .format(new Date());
        ContentValues values = new ContentValues();
        values.put(MediaStore.Images.Media.DISPLAY_NAME, baseName + "." + ext);
        values.put(MediaStore.Images.Media.MIME_TYPE, mime);
        ContentResolver resolver = ctx.getContentResolver();

        values.put(MediaStore.Images.Media.RELATIVE_PATH,
                Environment.DIRECTORY_PICTURES + "/错题本");
        values.put(MediaStore.Images.Media.IS_PENDING, 1);
        Uri uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
        if (uri == null) return false;
        try (OutputStream os = resolver.openOutputStream(uri);
             FileInputStream is = new FileInputStream(src)) {
            copyBytes(is, os);
        }
        ContentValues done = new ContentValues();
        done.put(MediaStore.Images.Media.IS_PENDING, 0);
        resolver.update(uri, done, null, null);
        return true;
    }

    private static String extensionOf(String name) {
        int dot = name == null ? -1 : name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) return "jpg";
        return name.substring(dot + 1).toLowerCase(Locale.US);
    }

    private static void copyBytes(FileInputStream is, OutputStream os) throws Exception {
        byte[] buf = new byte[8192];
        int len;
        while ((len = is.read(buf)) != -1) {
            os.write(buf, 0, len);
        }
    }

    /** 全屏翻页适配器：每个页面一个 PhotoView，解码在后台线程执行。 */
    private static final class PhotoPagerAdapter extends RecyclerView.Adapter<PhotoPagerAdapter.VH> {

        private final Dialog dialog;
        // 菜单必须拿真正的 Activity：dialog.getContext() 是包了一层主题的 ContextThemeWrapper，
        // 直接传过去会被 showImageMenu 的 instanceof 判断挡掉，菜单静默不出
        private final Activity host;
        private final List<String> paths;
        private final int screenMax;
        private final int restorePosition;
        private final float[] restoreSupp;
        private final Supplier<String> currentPath;
        private final OnImageDeleteListener deleteListener;
        private final OnImageEditListener editListener;
        private final OnImageMultiSelectListener multiListener;
        private final SparseArray<PhotoView> views = new SparseArray<>();
        private ViewPager2 pager;

        PhotoPagerAdapter(Dialog dialog, Activity host, List<String> paths, int screenMax,
                          int restorePosition, float[] restoreSupp,
                          Supplier<String> currentPath,
                          OnImageDeleteListener deleteListener,
                          OnImageEditListener editListener,
                          OnImageMultiSelectListener multiListener) {
            this.dialog = dialog;
            this.host = host;
            this.paths = paths;
            this.screenMax = screenMax;
            this.restorePosition = restorePosition;
            this.restoreSupp = restoreSupp;
            this.currentPath = currentPath;
            this.deleteListener = deleteListener;
            this.editListener = editListener;
            this.multiListener = multiListener;
        }

        void attachPager(ViewPager2 pager) {
            this.pager = pager;
        }

        PhotoView viewAt(int position) {
            return views.get(position);
        }

        void showSaveMenu() {
            showImageMenu(host, currentPath.get(), deleteListener, editListener, multiListener);
        }

        /** 某页的路径被编辑替换：换掉数据，并让该页重建，免得 PhotoView 还贴着旧位图和旧缩放 */
        void replacePath(String oldPath, String newPath) {
            for (int i = 0; i < paths.size(); i++) {
                if (oldPath.equals(paths.get(i))) {
                    paths.set(i, newPath);
                    views.remove(i);
                    notifyItemChanged(i);
                    return;
                }
            }
        }

        /** 移除当前页；组内清空则关闭看图。 */
        void removeCurrent() {
            int pos = pager != null ? pager.getCurrentItem() : -1;
            if (pos < 0 || pos >= paths.size()) return;
            paths.remove(pos);
            views.remove(pos);
            notifyItemRemoved(pos);
            if (paths.isEmpty()) {
                dialog.dismiss();
            } else if (pos >= paths.size()) {
                pager.setCurrentItem(paths.size() - 1, false);
            }
        }

        @Override
        public VH onCreateViewHolder(ViewGroup parent, int viewType) {
            final PhotoView photoView = new PhotoView(parent.getContext());
            photoView.setLayoutParams(new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            // 显式开启缩放并设定级别：适配 1x / 双击中等 2x / 最大 3x
            photoView.setZoomable(true);
            photoView.setScaleLevels(1f, 2f, 3f);

            final TouchGuardFrame frame = new TouchGuardFrame(parent.getContext());
            // ViewPager2 要求页面根布局填满整页
            frame.setLayoutParams(new RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            // 长按由包裹层自己计时判定：PhotoView 会吞掉 DOWN 事件，视图自带的 long click 收不到；
            // 长按后再抬手会被识别成单击，这里把那次「关闭看图」的单击吞掉，否则菜单会一闪就没。
            frame.setOnLongPressListener(this::showSaveMenu);
            // 点按视图任意位置（含图片两侧黑边）都关闭弹窗；长按抬起那一下不算点按
            photoView.setOnViewTapListener((v, x, y) -> {
                if (frame.consumeTapAfterLongPress()) return;
                dialog.dismiss();
            });
            frame.attach(photoView);
            return new VH(frame, photoView);
        }

        @Override
        public void onBindViewHolder(VH holder, int position) {
            final PhotoView photoView = holder.pv;
            views.put(position, photoView);
            photoView.setImageBitmap(null);
            final String path = paths.get(position);
            if (path == null || path.isEmpty()) return;
            POOL.execute(() -> {
                final Bitmap bmp = decodeSampled(new File(path), screenMax);
                MAIN.post(() -> {
                    if (holder.getAdapterPosition() == position) {
                        photoView.setImageBitmap(bmp);
                        // 重建恢复：在布局完成后回贴缩放/平移矩阵
                        if (restoreSupp != null && position == restorePosition) {
                            photoView.post(() -> {
                                photoView.getAttacher().update();
                                Matrix m = new Matrix();
                                m.setValues(restoreSupp);
                                photoView.setSuppMatrix(m);
                            });
                        }
                    }
                });
            });
        }

        @Override
        public int getItemCount() {
            return paths.size();
        }

        static final class VH extends RecyclerView.ViewHolder {
            final PhotoView pv;

            VH(View root, PhotoView pv) {
                super(root);
                this.pv = pv;
            }
        }
    }

    /**
     * 页面包裹层：协调 PhotoView 与翻页器的触摸归属。
     * 多指落下时阻止内部 RecyclerView 抢触摸，保证双指捏合完整到达 PhotoView；
     * 单指时先按角度死区锁定本次手势主轴：纵向手势整段不翻页；横向手势在放大后
     * 图片仍可平移时留给图片，拖到左右边界再交还翻页器左右翻页。
     */
    private static final class TouchGuardFrame extends FrameLayout {

        private static final float AXIS_K = 1.5f;
        private static final int AXIS_UNDECIDED = 0;
        private static final int AXIS_VERTICAL = 1;
        private static final int AXIS_HORIZONTAL = 2;

        private PhotoView pv;
        private ViewPager2 pager;
        private final int slop;
        private final int confirmDist;
        private float downX, downY;
        private boolean disallow;
        private boolean pagerEnabled = true;
        private int axis;

        /** 长按判定：定时器 + 「已长按」标记；抬手时把随之而来的那次点按吞掉 */
        private Runnable longPress;
        private boolean longPressFired;
        private boolean suppressTap;
        /** 吞点按的有效期：长按抬手后那一次单击马上就来，过期即失效，免得菜单被别的途径关掉后吞掉正常点按 */
        private long suppressTapUntil;
        private Runnable onLongPress;

        TouchGuardFrame(Context context) {
            super(context);
            slop = ViewConfiguration.get(context).getScaledTouchSlop();
            confirmDist = slop * 2;
        }

        void setOnLongPressListener(Runnable listener) {
            onLongPress = listener;
        }

        /** 长按后抬手会补一次单击确认，用它把「关闭看图」的单击吃掉；返回是否已吞掉 */
        boolean consumeTapAfterLongPress() {
            if (suppressTap && SystemClock.uptimeMillis() <= suppressTapUntil) {
                suppressTap = false;
                suppressTapUntil = 0;
                return true;
            }
            suppressTap = false;
            suppressTapUntil = 0;
            return false;
        }

        private void scheduleLongPress() {
            cancelPendingLongPress();
            longPress = () -> {
                longPressFired = true;
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                if (onLongPress != null) onLongPress.run();
            };
            postDelayed(longPress, ViewConfiguration.getLongPressTimeout());
        }

        private void cancelPendingLongPress() {
            if (longPress != null) {
                removeCallbacks(longPress);
                longPress = null;
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            cancelPendingLongPress();
            super.onDetachedFromWindow();
        }

        void attach(PhotoView photoView) {
            this.pv = photoView;
            addView(photoView, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent ev) {
            // 包裹层自身不拦截，事件全部下发给 PhotoView
            return false;
        }

        @Override
        public boolean dispatchTouchEvent(MotionEvent ev) {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = ev.getX();
                    downY = ev.getY();
                    disallow = false;
                    axis = AXIS_UNDECIDED;
                    longPressFired = false;
                    setPagerEnabled(true);
                    scheduleLongPress();
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (ev.getPointerCount() >= 2) {
                        // 多指捏合：阻止翻页器抢触摸，保证缩放完整到达 PhotoView
                        setDisallow(true);
                        cancelPendingLongPress();
                        break;
                    }
                    float dx = ev.getX() - downX;
                    float dy = ev.getY() - downY;
                    // 手指挪出滑动阈值就不再算长按
                    if (Math.abs(dx) >= slop || Math.abs(dy) >= slop) cancelPendingLongPress();
                    if (Math.abs(dx) < slop && Math.abs(dy) < slop) break;
                    if (axis == AXIS_UNDECIDED) {
                        if (Math.abs(dy) >= AXIS_K * Math.abs(dx)) {
                            axis = AXIS_VERTICAL;
                        } else if (Math.abs(dx) >= confirmDist
                                && Math.abs(dx) >= AXIS_K * Math.abs(dy)) {
                            axis = AXIS_HORIZONTAL;
                        }
                    }
                    boolean own;
                    if (axis == AXIS_VERTICAL) {
                        own = true;
                    } else if (axis == AXIS_HORIZONTAL) {
                        own = ownHorizontal(dx);
                    } else {
                        // 接近 45° 的灰区：保守处理，不翻页
                        own = true;
                    }
                    // 图片自身消费（纵向 / 待平移 / 灰区）时关闭翻页器输入；
                    // 明确可交翻页器时恢复。disallow 对单指横滑不生效，翻页开关走 pager。
                    setPagerEnabled(!own);
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    cancelPendingLongPress();
                    if (longPressFired) {
                        // 长按已弹菜单：这次抬手会被 PhotoView 再判成一次点按，先标记吞掉
                        suppressTap = true;
                        suppressTapUntil = SystemClock.uptimeMillis() + 500;
                        longPressFired = false;
                    }
                    disallow = false;
                    axis = AXIS_UNDECIDED;
                    setPagerEnabled(true);
                    break;
            }
            return super.dispatchTouchEvent(ev);
        }

        private void setDisallow(boolean own) {
            if (own == disallow) return;
            disallow = own;
            ViewParent parent = getParent();
            if (parent != null) parent.requestDisallowInterceptTouchEvent(own);
        }

        private void setPagerEnabled(boolean enabled) {
            if (enabled == pagerEnabled) return;
            pagerEnabled = enabled;
            if (pager == null) pager = findPager();
            if (pager != null) pager.setUserInputEnabled(enabled);
        }

        private ViewPager2 findPager() {
            ViewParent p = getParent();
            while (p instanceof View) {
                if (p instanceof ViewPager2) return (ViewPager2) p;
                p = p.getParent();
            }
            return null;
        }

        /**
         * 横向手势是否应由图片自身消费：放大后图片还能往该方向平移时横滑留给图片，
         * 拖到左右边界才允许翻页；未放大时横滑交给翻页器。
         */
        private boolean ownHorizontal(float dx) {
            if (pv == null || pv.getAttacher() == null) return false;

            float scale = pv.getAttacher().getScale();
            float minScale = pv.getAttacher().getMinimumScale();
            // 未放大：图片适配屏幕，横向滑动交给翻页器翻页
            if (scale <= minScale + 0.01f) return false;

            RectF rect = pv.getAttacher().getDisplayRect();
            if (rect == null) return false;
            final float eps = 1f;
            if (dx < 0) {
                // 手指左滑看右侧：左缘未贴边，说明还能继续平移，留给图片
                return rect.left < -eps;
            } else if (dx > 0) {
                // 手指右滑看左侧：右缘未贴边，说明还能继续平移，留给图片
                return rect.right > getWidth() + eps;
            }
            return false;
        }
    }
}
