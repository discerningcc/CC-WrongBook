package com.example.demo;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import androidx.fragment.app.Fragment;

import java.lang.ref.WeakReference;
import java.util.ArrayList;

/**
 * 拼接后台任务托管：横竖屏重建时任务不中断，完成后把结果交回当前宿主页面。
 *
 * 之所以单独托管，是因为拼图要读多张大图、耗时可能超过一次重建：
 * 原先任务直接挂在 Activity 上，重建后回调打到已销毁实例，结果被吞掉、
 * 产物变成没人引用的孤儿图，勾了「删除原图」也不会生效。
 *
 * 页面真的退出（非配置变更）时没有宿主接手，产物按未被引用的私有图直接清掉。
 */
public class StitchTaskFragment extends Fragment {

    public interface Host {
        /** 任务在跑：宿主把底部条切回「正在拼接…」并锁定，避免重复点 */
        void onStitchStarted();

        /** 任务结束：path 为 null 时 error 给出失败原因；结果只交付一次 */
        void onStitchFinished(int group, String path, ArrayList<String> sources,
                              boolean deleteSource, String error);
    }

    private final Handler MAIN = new Handler(Looper.getMainLooper());
    private WeakReference<Host> hostRef = new WeakReference<>(null);
    private Context appContext;

    private boolean running;
    private int group = -1;
    private boolean deleteSource;
    private ArrayList<String> sources = new ArrayList<>();
    private String resultPath;
    private String errorMessage;
    /** 宿主真的退出（非重建），产物不再有人认领 */
    private boolean abandoned;
    /** 每次发起自增，回调只认最后一次，旧任务的结果直接清掉 */
    private long token;

    public StitchTaskFragment() {
        setRetainInstance(true);
    }

    @Override
    public void onDetach() {
        super.onDetach();
        // 只断引用不丢结果：配置变更时紧接着就会有新宿主 bind 回来
        hostRef = new WeakReference<>(null);
    }

    /** 由宿主在视图与列表状态就绪后调用：接上进度，或一次性交付已完成的结果 */
    void bind(Host host, Context context) {
        hostRef = new WeakReference<>(host);
        appContext = context.getApplicationContext();
        if (abandoned) {
            discardResult();
            return;
        }
        if (running) {
            host.onStitchStarted();
        } else {
            deliver();
        }
    }

    /** 宿主页面关闭（isFinishing）：结果与产物都作废 */
    void abandon() {
        abandoned = true;
        hostRef = new WeakReference<>(null);
        discardResult();
    }

    void start(Context context, int group, boolean vertical, boolean deleteSource,
               ArrayList<String> sources) {
        appContext = context.getApplicationContext();
        this.group = group;
        this.deleteSource = deleteSource;
        this.sources = new ArrayList<>(sources);
        running = true;
        resultPath = null;
        errorMessage = null;
        abandoned = false;
        final long my = ++token;
        final ArrayList<String> ordered = new ArrayList<>(sources);
        final Context app = appContext;
        new Thread(() -> {
            String path = null;
            String err = null;
            try {
                path = ImageStitcher.stitch(app, ordered, vertical);
            } catch (Exception e) {
                err = e.getMessage() != null ? e.getMessage() : "拼接失败";
            }
            final String p = path;
            final String m = err;
            MAIN.post(() -> onTaskDone(my, p, m));
        }, "stitch-bg").start();
        Host h = hostRef.get();
        if (h != null) h.onStitchStarted();
    }

    private void onTaskDone(long my, String path, String error) {
        if (my != token) {
            // 已被新任务取代，这一份产物没人要
            if (path != null) QuestionStorage.deletePrivateImageIfUnused(appContext, path);
            return;
        }
        running = false;
        resultPath = path;
        errorMessage = error;
        if (abandoned) {
            discardResult();
            return;
        }
        deliver();
    }

    private void deliver() {
        Host h = hostRef.get();
        if (h == null) {
            // 宿主正在重建：结果先压在这里，等新宿主 bind 时再交
            return;
        }
        if (running) return;
        String path = resultPath;
        String error = errorMessage;
        if (path == null && error == null) return;
        resultPath = null;
        errorMessage = null;
        h.onStitchFinished(group, path, new ArrayList<>(sources), deleteSource, error);
    }

    private void discardResult() {
        if (running) return;   // 还在算：等 onTaskDone 时再按 abandoned 清
        if (resultPath != null) QuestionStorage.deletePrivateImageIfUnused(appContext, resultPath);
        resultPath = null;
        errorMessage = null;
    }
}
