package com.example.demo;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import java.lang.ref.WeakReference;

/**
 * 导入 / 导出 / 读取备份 / 撤销还原 任务的 retained 容器。
 * 线程、进度、结果脱离 Activity 实例持有：旋转重建后由新 Activity 重新挂载，
 * 进度框按留存状态重建，已跑完的结果补弹一次；容器不持有 Activity 强引用。
 */
public class TaskHolderFragment extends Fragment {

    public interface Host {
        void showProgress(String title, String step, String detail, int percent);
        void updateProgress(String step, String detail, int percent);
        void onExportSuccess();
        void onImportSuccess(QuestionBank bank, int checkinCount, int sessionCount, int trimmedSessions,
                             boolean overwritten, boolean hasProgress, boolean packHasProgress,
                             boolean checkinsReplaced);
        /** 备份包读完了，可以弹「覆盖 / 另存」选择了 */
        void onInspectReady(QuestionStorage.BackupInfo info, Uri uri);
        /** 撤销还原完成 */
        void onUndoSuccess(String bankName);
        void onFailure(String message);
    }

    static final int NONE = 0;
    static final int EXPORT = 1;
    static final int IMPORT = 2;
    static final int INSPECT = 3;
    static final int UNDO = 4;

    static final int IDLE = 0;
    static final int RUNNING = 1;
    static final int DONE = 2;
    static final int FAILED = 3;

    int taskType = NONE;
    int state = IDLE;
    /** 界面上那根进度条：阶段文案 + 明细 + 百分比（-1 表示总量未知，走不确定态） */
    String progressStep = "";
    String progressDetail = "";
    int progressPercent = -1;
    QuestionBank importedBank;
    int importedCheckinCount = 0;
    int importedSessionCount = 0;
    /** 导入后按上限清掉的更早记录条数 */
    int importedTrimmedSessions = 0;
    boolean importedOverwritten = false;
    boolean importedHasProgress = true;
    boolean importedPackHasProgress = true;
    /** 本次是否把本机日历整份替换成了包里那份（仅覆盖还原路径） */
    boolean importedCheckinsReplaced = false;
    QuestionStorage.BackupInfo backupInfo;
    Uri backupUri;
    String undoBankName;
    String errorMessage;
    /** 本次读取的备份包显示名：只用于失败提示，选错文件时能一眼看出来 */
    String inspectFileName;

    private WeakReference<Host> hostRef = new WeakReference<>(null);

    public TaskHolderFragment() {
        setRetainInstance(true);
    }

    @Override
    public void onAttach(Context context) {
        super.onAttach(context);
        if (context instanceof Host) {
            hostRef = new WeakReference<>((Host) context);
        }
    }

    @Override
    public void onDetach() {
        super.onDetach();
        hostRef = new WeakReference<>(null);
    }

    @Nullable
    private Host host() {
        return hostRef.get();
    }

    void startExport(Context appContext, String bankId, Uri uri, QuestionStorage.ExportOptions opts) {
        taskType = EXPORT;
        state = RUNNING;
        progressStep = "正在打包内容";
        progressDetail = "正在准备…";
        progressPercent = -1;
        errorMessage = null;
        importedBank = null;
        backupInfo = null;
        backupUri = null;
        new Thread(() -> {
            try {
                QuestionStorage.exportBankToUri(appContext, bankId, uri,
                        (step, percent, detail) -> {
                            progressStep = step;
                            progressPercent = percent;
                            progressDetail = detail;
                            notifyProgress();
                        }, opts);
                state = DONE;
                notifyExportSuccess();
            } catch (Exception e) {
                state = FAILED;
                errorMessage = "导出失败：" + e.getMessage();
                notifyFailure();
            }
        }).start();
    }

    /** 先只看一眼备份包：拿到题库名、题量、图量，供「覆盖 / 另存」选择 */
    void startInspect(Context appContext, Uri uri) {
        taskType = INSPECT;
        state = RUNNING;
        // 文件名先取好：失败提示要带上它，用户才能判断是不是选错了包
        inspectFileName = queryDisplayName(appContext, uri);
        progressStep = "1/2 读取文件";
        progressDetail = "正在准备…";
        progressPercent = -1;
        errorMessage = null;
        backupInfo = null;
        backupUri = null;
        Host h = host();
        if (h != null) h.showProgress("正在读取备份…", progressStep, progressDetail, progressPercent);
        new Thread(() -> {
            try {
                QuestionStorage.BackupInfo info = QuestionStorage.inspectBackup(appContext, uri,
                        (step, percent, detail) -> {
                            progressStep = step;
                            progressPercent = percent;
                            progressDetail = detail;
                            notifyProgress();
                        });
                backupInfo = info;
                backupUri = uri;
                state = DONE;
                notifyInspectReady();
            } catch (Exception e) {
                state = FAILED;
                errorMessage = QuestionStorage.describeInspectFailure(inspectFileName, e.getMessage());
                notifyFailure();
            }
        }).start();
    }

    /** SAF 选中文件的显示名：查不到就退回 uri 末段，都没有则返回 null（提示里不冒充文件名） */
    private static String queryDisplayName(Context context, Uri uri) {
        if (uri == null) return null;
        try (Cursor c = context.getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                String name = c.getString(0);
                if (name != null && !name.trim().isEmpty()) return name.trim();
            }
        } catch (Exception ignored) {
            // 查询失败就走末段名，提示不至于因此没有名字
        }
        String seg = uri.getLastPathSegment();
        return (seg == null || seg.trim().isEmpty()) ? null : seg.trim();
    }

    void startImport(Context appContext, Uri uri) {
        startImport(appContext, uri, null, null);
    }

    void startImport(Context appContext, Uri uri, String overwriteBankId) {
        startImport(appContext, uri, overwriteBankId, null);
    }

    /** overwriteBankId 非空即为覆盖还原；selection 为空即「包里有什么就导什么」 */
    void startImport(Context appContext, Uri uri, String overwriteBankId,
                     QuestionStorage.ImportSelection selection) {
        taskType = IMPORT;
        state = RUNNING;
        progressStep = "1/4 读取文件";
        progressDetail = "正在准备…";
        progressPercent = -1;
        errorMessage = null;
        importedBank = null;
        importedCheckinCount = 0;
        importedCheckinsReplaced = false;
        importedOverwritten = overwriteBankId != null;
        backupInfo = null;   // 选择已经做出，摘要不再需要
        backupUri = null;
        Host h = host();
        if (h != null) h.showProgress(titleForTask(), progressStep, progressDetail, progressPercent);
        new Thread(() -> {
            try {
                QuestionStorage.ImportResult result = QuestionStorage.importBankWithResult(
                        appContext, uri, (step, percent, detail) -> {
                            progressStep = step;
                            progressPercent = percent;
                            progressDetail = detail;
                            notifyProgress();
                        }, overwriteBankId, selection);
                importedBank = result.bank;
                importedCheckinCount = result.checkinCount;
                importedSessionCount = result.sessionCount;
                importedTrimmedSessions = result.trimmedSessions;
                importedOverwritten = result.overwritten;
                importedHasProgress = result.hasProgress;
                importedPackHasProgress = result.packHasProgress;
                importedCheckinsReplaced = result.checkinsReplaced;
                state = DONE;
                notifyImportSuccess();
            } catch (Exception e) {
                state = FAILED;
                errorMessage = (overwriteBankId != null ? "覆盖失败：" : "导入失败：") + e.getMessage();
                notifyFailure();
            }
        }).start();
    }

    void startUndo(Context appContext) {
        taskType = UNDO;
        state = RUNNING;
        progressStep = "正在恢复题库";
        progressDetail = "";
        progressPercent = -1;
        errorMessage = null;
        undoBankName = null;
        Host h = host();
        if (h != null) h.showProgress("正在撤销还原…", progressStep, progressDetail, progressPercent);
        new Thread(() -> {
            try {
                QuestionStorage.RestorePoint point = QuestionStorage.getPendingRestore(appContext);
                String name = point == null ? "" : point.bankName;
                QuestionStorage.undoLastRestore(appContext);
                undoBankName = name;
                state = DONE;
                notifyUndoSuccess();
            } catch (Exception e) {
                state = FAILED;
                errorMessage = "撤销失败：" + e.getMessage();
                notifyFailure();
            }
        }).start();
    }

    /** 用户放弃「覆盖 / 另存」选择时调用：把留存的备份摘要清掉，旋转后不再重弹 */
    void clearInspect() {
        backupInfo = null;
        backupUri = null;
        if (state == DONE && taskType == INSPECT) clearResult();
    }

    /** Activity 挂载后调用：按留存状态重建进度框，或补弹已完成的结果。 */
    void bindHost(Host host) {
        hostRef = new WeakReference<>(host);
        if (state == RUNNING) {
            Host h = host();
            if (h != null) {
                // 旋转重建：按留存的阶段/明细/百分比把进度框原样接上
                h.showProgress(titleForTask(), progressStep, progressDetail, progressPercent);
            }
        } else if (state == DONE) {
            Host h = host();
            if (h != null) {
                if (taskType == EXPORT) {
                    h.onExportSuccess();
                } else if (taskType == INSPECT) {
                    h.onInspectReady(backupInfo, backupUri);
                } else if (taskType == UNDO) {
                    h.onUndoSuccess(undoBankName);
                } else {
                    h.onImportSuccess(importedBank, importedCheckinCount, importedSessionCount,
                            importedTrimmedSessions, importedOverwritten, importedHasProgress,
                            importedPackHasProgress, importedCheckinsReplaced);
                }
            }
            if (taskType != INSPECT) clearResult();   // 备份摘要要留到用户做出选择
            else state = IDLE;
        } else if (state == FAILED) {
            Host h = host();
            if (h != null) {
                h.onFailure(errorMessage);
            }
            clearResult();
        }
    }

    private String titleForTask() {
        switch (taskType) {
            case IMPORT:
                return "正在导入题库…";
            case INSPECT:
                return "正在读取备份…";
            case UNDO:
                return "正在撤销还原…";
            default:
                return "正在导出题库…";
        }
    }

    private void clearResult() {
        state = IDLE;
        taskType = NONE;
        errorMessage = null;
        importedBank = null;
        importedCheckinCount = 0;
        importedSessionCount = 0;
        importedOverwritten = false;
        importedHasProgress = true;
        importedPackHasProgress = true;
        importedCheckinsReplaced = false;
        undoBankName = null;
    }

    private void notifyProgress() {
        Host h = host();
        if (h != null) h.updateProgress(progressStep, progressDetail, progressPercent);
    }

    private void notifyExportSuccess() {
        Host h = host();
        if (h != null) h.onExportSuccess();
    }

    private void notifyImportSuccess() {
        Host h = host();
        if (h != null) h.onImportSuccess(importedBank, importedCheckinCount, importedSessionCount,
                importedTrimmedSessions, importedOverwritten, importedHasProgress,
                importedPackHasProgress, importedCheckinsReplaced);
    }

    private void notifyInspectReady() {
        Host h = host();
        if (h != null) h.onInspectReady(backupInfo, backupUri);
    }

    private void notifyUndoSuccess() {
        Host h = host();
        if (h != null) h.onUndoSuccess(undoBankName);
    }

    private void notifyFailure() {
        Host h = host();
        if (h != null) h.onFailure(errorMessage);
    }
}
