package com.example.demo;

import android.app.Dialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.StatFs;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 题库管理页：
 * 点击题库 = 切换当前题库；长按 = 重命名 / 导出 / 删除；
 * 顶部按钮 = 新建 / 导入 / 导出当前。
 * 导入导出线程与进度由 {@link TaskHolderFragment} 持有，旋转重建后重新挂载，不丢进度与结果。
 */
public class SaveManageActivity extends AppCompatActivity implements TaskHolderFragment.Host {

    private static final String TAG_TASK_HOLDER = "task_holder";
    private static final String KEY_PENDING_EXPORT = "pending_export_bank_id";
    private static final String KEY_DIALOG_STAGE = "bank_dialog_stage";
    private static final String KEY_DIALOG_BANK = "bank_dialog_bank_id";
    private static final String KEY_DIALOG_TEXT = "bank_dialog_input_text";
    private static final String KEY_IMPORT_SEL = "import_selection";
    private static final String KEY_IMPORT_SEL_READY = "import_selection_ready";

    /** 页面内弹窗形态：长按动作菜单 / 重命名输入 / 删除确认 / 新建输入；旋转重建后按这几态重弹 */
    private static final int STAGE_NONE = 0;
    private static final int STAGE_MENU = 1;
    private static final int STAGE_RENAME = 2;
    private static final int STAGE_DELETE = 3;
    private static final int STAGE_NEW = 4;
    private static final int STAGE_RESTORE = 5;
    private static final int STAGE_EXPORT = 6;
    private static final int STAGE_OVERWRITE = 7;
    private static final int STAGE_UNDO = 8;

    private final ActivityResultLauncher<Intent> importLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> onImportResult(result.getResultCode(), result.getData()));
    private final ActivityResultLauncher<Intent> exportLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> onExportResult(result.getResultCode(), result.getData()));

    private RecyclerView recycler;
    private BankAdapter adapter;
    private TaskHolderFragment holder;
    private AppDialog.ProgressBox progressBox;
    private String pendingExportBankId;
    private TextView restoreBanner;

    // 弹窗留存：记录当前开着哪一种，旋转（仅配置变更）时在重建后按题库 id 重弹
    private Dialog currentDialog;
    private int dialogStage = STAGE_NONE;
    private String dialogBankId;
    private int restoreStage = STAGE_NONE;
    private String restoreBankId;
    private String restoreInputText;
    // 这次导入要哪些内容（[0] 进度 / [1] 历史 / [2] 日历）；旋转后按原样重建，不落 prefs
    private final boolean[] importSel = {true, true, true};
    private boolean importSelReady;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_save_manage);
        UiInsets.apply(this);
        UiInsets.leftAlignOnNarrow(findViewById(R.id.tv_top_title));

        recycler = findViewById(R.id.recycler_banks);
        recycler.setLayoutManager(new LinearLayoutManager(this));
        adapter = new BankAdapter();
        recycler.setAdapter(adapter);
        restoreBanner = findViewById(R.id.tv_restore_banner);
        restoreBanner.setOnClickListener(v -> confirmUndoRestore());

        findViewById(R.id.btn_back).setOnClickListener(v -> finish());
        findViewById(R.id.btn_new_bank).setOnClickListener(v -> showNewBankDialog());
        findViewById(R.id.btn_import_bank).setOnClickListener(v -> openImport());
        findViewById(R.id.btn_export_bank).setOnClickListener(v -> {
            QuestionStorage.BankInfo current = findCurrent();
            if (current == null) {
                Toast.makeText(this, "没有可导出的题库", Toast.LENGTH_SHORT).show();
            } else {
                exportBank(current);
            }
        });

        holder = (TaskHolderFragment) getSupportFragmentManager().findFragmentByTag(TAG_TASK_HOLDER);
        if (holder == null) {
            holder = new TaskHolderFragment();
            getSupportFragmentManager().beginTransaction().add(holder, TAG_TASK_HOLDER).commit();
        }

        if (savedInstanceState != null) {
            pendingExportBankId = savedInstanceState.getString(KEY_PENDING_EXPORT);
            restoreStage = savedInstanceState.getInt(KEY_DIALOG_STAGE, STAGE_NONE);
            restoreBankId = savedInstanceState.getString(KEY_DIALOG_BANK);
            restoreInputText = savedInstanceState.getString(KEY_DIALOG_TEXT);
            importSelReady = savedInstanceState.getBoolean(KEY_IMPORT_SEL_READY, false);
            boolean[] savedSel = savedInstanceState.getBooleanArray(KEY_IMPORT_SEL);
            if (savedSel != null && savedSel.length == 3) {
                System.arraycopy(savedSel, 0, importSel, 0, 3);
            }
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        QuestionStorage.flush(this);   // 改名/新建的改动在离开页面前落盘
        retainDialogOnConfigChange();
    }

    @Override
    protected void onResume() {
        super.onResume();
        loadBanks();
        refreshRestoreBanner();
        holder.bindHost(this);
        scheduleRestoreDialog();
    }

    @Override
    protected void onDestroy() {
        dismissProgress();
        super.onDestroy();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(KEY_PENDING_EXPORT, pendingExportBankId);
        // 只有旋转这类配置变更才在重建后重弹；切到别的页面不重弹
        outState.putInt(KEY_DIALOG_STAGE, restoreStage);
        outState.putString(KEY_DIALOG_BANK, restoreBankId);
        outState.putString(KEY_DIALOG_TEXT, restoreInputText);
        outState.putBooleanArray(KEY_IMPORT_SEL, new boolean[]{importSel[0], importSel[1], importSel[2]});
        outState.putBoolean(KEY_IMPORT_SEL_READY, importSelReady);
    }

    private void loadBanks() {
        adapter.updateList(QuestionStorage.listBanks(this));
    }

    private QuestionStorage.BankInfo findCurrent() {
        for (QuestionStorage.BankInfo info : QuestionStorage.listBanks(this)) {
            if (info.current) return info;
        }
        return null;
    }

    private void showNewBankDialog() {
        showNewBankDialog(null);
    }

    private void showNewBankDialog(String initial) {
        Dialog dialog = AppDialog.input(this, "新建题库", "题库名称，如：数学", initial, "创建", name -> {
            if (name.isEmpty()) {
                Toast.makeText(this, "名称不能为空", Toast.LENGTH_SHORT).show();
                return;
            }
            QuestionStorage.createBank(this, name);
            Toast.makeText(this, "已创建并切换到：" + name, Toast.LENGTH_SHORT).show();
            loadBanks();
        });
        trackDialog(STAGE_NEW, null, dialog);
    }

    private void openImport() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        importLauncher.launch(intent);
    }

    private void exportBank(QuestionStorage.BankInfo info) {
        int historyCount = 0;
        int liveCount = 0;
        for (ReviewSession s : SessionStorage.loadAll(this)) {
            if (s == null || s.bankId == null) continue;
            if (!info.id.equals(s.bankId)) continue;
            if (ReviewSession.STATUS_ACTIVE.equals(s.status)) liveCount++;
            else historyCount++;
        }
        int checkinDays = CheckinStorage.loadAll(this).size();
        String[] labels = {
                "带上复习进度（等级、斩题、收藏、抽查次数）",
                "带上复习历史（已结束 " + historyCount + " 次"
                        + (liveCount > 0 ? " + 中断 " + liveCount + " 次" : "") + "）",
                "带上打卡日历（共 " + checkinDays + " 天）"};
        boolean[] init = new boolean[3];
        QuestionStorage.ExportOptions saved = QuestionStorage.loadExportOptions(this);
        init[0] = saved.progress;
        init[1] = saved.sessions;
        init[2] = saved.checkins;

        Dialog dialog = AppDialog.checks(this, "导出「" + info.name + "」",
                "题目与图片总会带上；下面三项可选，导入时按包内记录还原：",
                labels, init,
                (index, checked) -> {
                    QuestionStorage.ExportOptions o = QuestionStorage.loadExportOptions(this);
                    if (index == 0) o.progress = checked;
                    else if (index == 1) o.sessions = checked;
                    else o.checkins = checked;
                    QuestionStorage.saveExportOptions(this, o);
                },
                "导出",
                () -> launchExport(info),
                () -> { });
        trackDialog(STAGE_EXPORT, info.id, dialog);
    }

    /** 选项已定：拉起系统保存对话框，真正写包在用户选好路径后 */
    private void launchExport(QuestionStorage.BankInfo info) {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/zip");
        intent.putExtra(Intent.EXTRA_TITLE, info.name + ".zip");
        pendingExportBankId = info.id;
        exportLauncher.launch(intent);
    }

    private void showBankActions(QuestionStorage.BankInfo info) {
        // 统一弹窗基座：标题放题库名，正文放题数与更新时间；当前题库不显示「切换到此题库」
        String message = info.count + " 题 · " + formatTime(info.updatedAt);
        Dialog dialog;
        if (info.current) {
            dialog = AppDialog.actions(this, info.name, message,
                    new String[]{"重命名", "导出", "删除"},
                    new Runnable[]{
                            () -> showRenameDialog(info),
                            () -> exportBank(info),
                            () -> showDeleteDialog(info)},
                    new int[]{AppDialog.STYLE_PRIMARY, AppDialog.STYLE_SECONDARY, AppDialog.STYLE_DANGER},
                    () -> { });
        } else {
            dialog = AppDialog.actions(this, info.name, message,
                    new String[]{"切换到此题库", "重命名", "导出", "删除"},
                    new Runnable[]{
                            () -> {
                                QuestionStorage.switchBank(this, info.id);
                                Toast.makeText(this, "已切换到：" + info.name, Toast.LENGTH_SHORT).show();
                                finish();
                            },
                            () -> showRenameDialog(info),
                            () -> exportBank(info),
                            () -> showDeleteDialog(info)},
                    new int[]{AppDialog.STYLE_PRIMARY, AppDialog.STYLE_SECONDARY,
                            AppDialog.STYLE_SECONDARY, AppDialog.STYLE_DANGER},
                    () -> { });
        }
        trackDialog(STAGE_MENU, info.id, dialog);
    }

    private void showRenameDialog(QuestionStorage.BankInfo info) {
        showRenameDialog(info, info.name);
    }

    private void showRenameDialog(QuestionStorage.BankInfo info, String initial) {
        Dialog dialog = AppDialog.input(this, "重命名题库", null,
                initial != null ? initial : info.name, "确定", name -> {
                    if (name.isEmpty()) return;
                    QuestionStorage.renameBank(this, info.id, name);
                    loadBanks();
                });
        trackDialog(STAGE_RENAME, info.id, dialog);
    }

    private void showDeleteDialog(QuestionStorage.BankInfo info) {
        Dialog dialog = AppDialog.confirm(this, "删除题库",
                "确定删除题库「" + info.name + "」吗？\n其中的 " + info.count + " 道题和关联图片将一并删除，无法恢复！",
                "删除", true, () -> {
                    QuestionStorage.deleteBank(this, info.id);
                    Toast.makeText(this, "已删除", Toast.LENGTH_SHORT).show();
                    loadBanks();
                });
        trackDialog(STAGE_DELETE, info.id, dialog);
    }

    // ==================== 弹窗按配置变更留存 ====================

    /** 记录当前开着的弹窗形态；弹窗自己关掉（点取消/外部/返回键）时状态一并清空 */
    private void trackDialog(int stage, String bankId, Dialog dialog) {
        if (dialog == null) return;
        currentDialog = dialog;
        dialogStage = stage;
        dialogBankId = bankId;
        dialog.setOnDismissListener(d -> {
            if (currentDialog == d) {
                currentDialog = null;
                dialogStage = STAGE_NONE;
                dialogBankId = null;
            }
        });
    }

    /** 离场时判断：旋转才记下形态为重弹做准备，切到别的页面只安静收起 */
    private void retainDialogOnConfigChange() {
        boolean showing = currentDialog != null && currentDialog.isShowing();
        if (showing && isChangingConfigurations()) {
            restoreStage = dialogStage;
            restoreBankId = dialogBankId;
            restoreInputText = readInputText();
        } else {
            restoreStage = STAGE_NONE;
            restoreBankId = null;
            restoreInputText = null;
        }
        if (showing) {
            // Dialog 随 Activity 窗口一起销毁，这里主动收掉，避免重弹时叠两层
            currentDialog.dismiss();
        }
        currentDialog = null;
        dialogStage = STAGE_NONE;
        dialogBankId = null;
    }

    /** 输入框里已经敲了的字，旋转后补回去，别让用户白敲一遍 */
    private String readInputText() {
        if (currentDialog == null) return null;
        View v = currentDialog.findViewById(R.id.et_card_input);
        if (!(v instanceof EditText) || v.getVisibility() != View.VISIBLE) return null;
        String text = ((EditText) v).getText().toString();
        return text.isEmpty() ? null : text;
    }

    /** 等列表装好再重弹，避免垫着一层空列表闪一下 */
    private void scheduleRestoreDialog() {
        if (restoreStage == STAGE_NONE) return;
        final int stage = restoreStage;
        final String bankId = restoreBankId;
        final String text = restoreInputText;
        restoreStage = STAGE_NONE;
        restoreBankId = null;
        restoreInputText = null;
        recycler.post(() -> restoreDialog(stage, bankId, text));
    }

    /** 重建后重弹：题库还在就补回来，被删了或形态失效就安静放弃，别弹半截 */
    private void restoreDialog(int stage, String bankId, String text) {
        if (isFinishing() || isDestroyed()) return;
        if (stage == STAGE_NEW) {
            showNewBankDialog(text);
            return;
        }
        if (stage == STAGE_RESTORE) {
            // 备份摘要留在 retained 容器里，旋转后按它重弹候选列表
            if (holder.backupInfo != null && holder.backupUri != null) {
                showImportOptions(holder.backupInfo, holder.backupUri);
            }
            return;
        }
        if (stage == STAGE_UNDO) {
            if (QuestionStorage.getPendingRestore(this) != null) confirmUndoRestore();
            return;
        }
        if (stage == STAGE_OVERWRITE) {
            // 备份摘要与目标题库都在，重弹时会重新判一次空间（空间不够就还停在提示框）
            if (holder.backupInfo != null && holder.backupUri != null) {
                QuestionStorage.BankInfo target = findBank(bankId);
                if (target != null) confirmOverwrite(holder.backupInfo, holder.backupUri, target);
            }
            return;
        }
        QuestionStorage.BankInfo info = findBank(bankId);
        if (info == null) return;
        switch (stage) {
            case STAGE_MENU:
                showBankActions(info);
                break;
            case STAGE_RENAME:
                showRenameDialog(info, text);
                break;
            case STAGE_DELETE:
                showDeleteDialog(info);
                break;
            case STAGE_EXPORT:
                exportBank(info);
                break;
            default:
                break;
        }
    }

    private QuestionStorage.BankInfo findBank(String bankId) {
        if (bankId == null) return null;
        for (QuestionStorage.BankInfo info : QuestionStorage.listBanks(this)) {
            if (bankId.equals(info.id)) return info;
        }
        return null;
    }

    private String formatTime(long t) {
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault());
        return sdf.format(new Date(t));
    }

    private void onImportResult(int resultCode, Intent data) {
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        // 每次新导入都从「按包内容全选」起步，不沿用上一次的选择
        importSel[0] = true;
        importSel[1] = true;
        importSel[2] = true;
        importSelReady = false;
        // 先只读摘要：读到包内容后再弹「选内容 + 覆盖 / 另存」
        holder.startInspect(getApplicationContext(), data.getData());
    }

    private void onExportResult(int resultCode, Intent data) {
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        if (pendingExportBankId == null) return;
        QuestionStorage.ExportOptions opts = QuestionStorage.loadExportOptions(this);
        holder.startExport(getApplicationContext(), pendingExportBankId, data.getData(), opts);
    }

    // ==================== 覆盖还原 ====================

    /** 备份包读完后：三行内容选择（包内没有的置灰）+ 覆盖 / 另存 / 导入 */
    private void showImportOptions(QuestionStorage.BackupInfo info, Uri uri) {
        // 旋转重建与「摘要回调」可能各来一次，先收掉还开着的那一层，别叠两个一模一样的弹窗
        if (currentDialog != null && currentDialog.isShowing()) currentDialog.dismiss();
        if (!importSelReady) {
            // 默认全勾，但只对包里真有的项有意义；没有的项在弹窗里本来就是禁用态
            importSel[0] = info.hasProgress;
            importSel[1] = info.hasSessions;
            importSel[2] = info.hasCheckins;
            importSelReady = true;
        }
        List<QuestionStorage.BankInfo> candidates = QuestionStorage.findRestoreCandidates(this, info);

        StringBuilder message = new StringBuilder("备份「")
                .append(info.name == null ? "未命名题库" : info.name)
                .append("」：").append(info.questionCount).append(" 题");
        if (info.imageCount > 0) message.append(" / ").append(info.imageCount).append(" 图");
        if (info.exportedAt > 0) message.append("\n导出于 ").append(formatTime(info.exportedAt));
        if (info.hasAttempts) message.append("\n包含逐次作答记录 ").append(info.attemptCount).append(" 条");
        message.append("\n只导入你勾选的内容，没勾的不会动本机数据。");

        String[] optionTexts = {
                "带上复习进度（等级、斩题、收藏、抽查次数）",
                "带上复习历史" + (info.hasSessions ? "（" + info.sessionCount + " 次）" : ""),
                "带上打卡日历" + (info.hasCheckins ? "（" + info.checkinCount + " 天）" : "")};
        boolean[] enabled = {info.hasProgress, info.hasSessions, info.hasCheckins};

        String[] labels;
        Runnable[] runs;
        int[] styles;
        if (candidates.isEmpty()) {
            labels = new String[]{"导入"};
            runs = new Runnable[]{() -> startImport(uri, null)};
            styles = new int[]{AppDialog.STYLE_PRIMARY};
        } else {
            labels = new String[candidates.size() + 1];
            runs = new Runnable[labels.length];
            styles = new int[labels.length];
            for (int i = 0; i < candidates.size(); i++) {
                final QuestionStorage.BankInfo target = candidates.get(i);
                labels[i] = "覆盖「" + target.name + "」· 本机 " + target.count + " 题";
                styles[i] = i == 0 ? AppDialog.STYLE_PRIMARY : AppDialog.STYLE_SECONDARY;
                runs[i] = () -> confirmOverwrite(info, uri, target);
            }
            labels[candidates.size()] = "另存为新题库";
            styles[candidates.size()] = AppDialog.STYLE_SECONDARY;
            runs[candidates.size()] = () -> startImport(uri, null);
        }

        Dialog dialog = AppDialog.importOptions(this,
                candidates.isEmpty() ? "导入备份" : "导入「"
                        + (info.name == null ? "未命名题库" : info.name) + "」",
                message.toString(), optionTexts, importSel, enabled,
                (index, checked) -> importSel[index] = checked,
                labels, runs, styles, () -> holder.clearInspect());
        trackDialog(STAGE_RESTORE, null, dialog);
    }

    /** 按当前勾选发起导入；targetId 非空即覆盖该题库 */
    private void startImport(Uri uri, String targetId) {
        // 逐字段赋值：importSel 顺序是「进度 / 历史 / 日历」，与 ImportSelection 的成员顺序不同，别用位置构造
        QuestionStorage.ImportSelection sel = new QuestionStorage.ImportSelection();
        sel.progress = importSel[0];
        sel.sessions = importSel[1];
        sel.checkins = importSel[2];
        holder.startImport(getApplicationContext(), uri, targetId, sel);
    }

    /** 覆盖前二次确认：写清题数差、进度会回退（或这次选择不带进度），以及 7 天撤销入口 */
    private void confirmOverwrite(QuestionStorage.BackupInfo info, Uri uri, QuestionStorage.BankInfo target) {
        if (!checkSpace(info, target.id)) return;
        StringBuilder message = new StringBuilder("本机「").append(target.name).append("」现在 ")
                .append(target.count).append(" 题；备份是 ").append(info.questionCount).append(" 题");
        if (info.exportedAt > 0) message.append("（导出于 ").append(formatTime(info.exportedAt)).append("）");
        message.append("。\n");
        boolean withProgress = info.hasProgress && importSel[0];
        if (withProgress) {
            message.append("覆盖后复习进度回到导出时点，导出之后新增或改动的题目会丢。");
            if (info.hasAttempts) {
                message.append("\n作答历史也会回到导出时点（").append(info.attemptCount).append(" 条）。");
            }
        } else if (info.hasProgress) {
            message.append("你选择了不带复习进度，覆盖后该题库的等级、斩题、收藏与作答历史会被清空，全部回到 E 级。");
        } else {
            message.append("这份备份不含复习进度，覆盖后该题库的等级、斩题、收藏与作答历史会被清空，全部回到 E 级。");
        }
        boolean replaceCheckins = importSel[2] && info.hasCheckins && info.checkinCount > 0;
        if (replaceCheckins) {
            message.append("\n").append(checkinReplaceText(info));
        }
        message.append("\n7 天内可在本页顶部撤销。");
        Dialog dialog = AppDialog.confirm(this, "覆盖「" + target.name + "」", message.toString(), "覆盖", true,
                () -> startImport(uri, target.id));
        trackDialog(STAGE_OVERWRITE, target.id, dialog);
    }

    /** 覆盖会整份替换本机日历：写清天数变化与「会丢哪几天」 */
    private String checkinReplaceText(QuestionStorage.BackupInfo info) {
        Set<String> local = CheckinStorage.loadKeySet(this);
        if (local.isEmpty()) {
            return "打卡日历会按备份恢复为 " + info.checkinCount + " 天（本机当前没有打卡记录）。";
        }
        List<String> lost = CheckinStorage.localOnlyKeys(local, info.checkinDates);
        StringBuilder sb = new StringBuilder("打卡日历会整份替换：本机 ").append(local.size())
                .append(" 天 → 备份 ").append(info.checkinCount).append(" 天");
        if (lost.isEmpty()) {
            sb.append("，本机已有的日期都包含在备份里。");
        } else {
            sb.append("，其中 ").append(lost.size()).append(" 天本机独有会丢失（").append(lost.get(0));
            if (lost.size() > 1) sb.append(" ~ ").append(lost.get(lost.size() - 1));
            sb.append("）。");
        }
        return sb.toString();
    }

    /** 解压新图前先看空间：不够就停在确认之前，别等写了一半才失败 */
    private boolean checkSpace(QuestionStorage.BackupInfo info, String targetBankId) {
        // imageBytes<=0 只出现在「包里没有图片条目」或「图片都是空文件」这两种情况，
        // 那时没有图要解压，无需预留，直接放行；不按题数估，避免误拦纯文字/小图包
        if (info.imageBytes <= 0) return true;
        long need = info.imageBytes + 50L * 1024 * 1024;
        long free = freeBytes();
        if (free <= 0 || free >= need) return true;
        Dialog dialog = AppDialog.info(this, "空间不足",
                "覆盖需要先解压约 " + formatMb(info.imageBytes) + " 图片，当前可用 " + formatMb(free)
                        + "。清理出空间后再试。");
        trackDialog(STAGE_OVERWRITE, targetBankId, dialog);
        return false;
    }

    private long freeBytes() {
        try {
            StatFs stat = new StatFs(getFilesDir().getAbsolutePath());
            return stat.getAvailableBytes();
        } catch (Exception e) {
            return -1;
        }
    }

    private String formatMb(long bytes) {
        return (bytes / (1024 * 1024)) + "MB";
    }

    private void refreshRestoreBanner() {
        QuestionStorage.RestorePoint point = QuestionStorage.getPendingRestore(this);
        if (point == null) {
            restoreBanner.setVisibility(View.GONE);
            return;
        }
        restoreBanner.setVisibility(View.VISIBLE);
        restoreBanner.setText("上次覆盖：「" + point.bankName + "」，剩 " + point.remainingDays + " 天 · 撤销");
    }

    private void confirmUndoRestore() {
        QuestionStorage.RestorePoint point = QuestionStorage.getPendingRestore(this);
        if (point == null) {
            refreshRestoreBanner();
            return;
        }
        StringBuilder message = new StringBuilder("把「").append(point.bankName).append("」恢复到覆盖前的 ")
                .append(point.questionCount).append(" 题？\n本次导入新增的图片会一并删除。");
        if (point.rollbackCheckins) {
            message.append("\n打卡记录会整份回退到覆盖前。");
        }
        if (point.importedSessions > 0) {
            message.append("\n本次并入的 ").append(point.importedSessions).append(" 次复习记录会删除。");
        }
        Dialog dialog = AppDialog.confirm(this, "撤销覆盖", message.toString(), "撤销", true,
                () -> holder.startUndo(getApplicationContext()));
        trackDialog(STAGE_UNDO, null, dialog);
    }

    // ==================== TaskHolderFragment.Host 回调（主线程） ====================

    @Override
    public void showProgress(String title, String step, String detail, int percent) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            dismissProgress();
            progressBox = AppDialog.progress(this, title);
            progressBox.setStep(step);
            progressBox.setDetail(detail);
            progressBox.setPercent(percent);
        });
    }

    @Override
    public void updateProgress(String step, String detail, int percent) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed() || progressBox == null) return;
            progressBox.setStep(step);
            progressBox.setDetail(detail);
            progressBox.setPercent(percent);
        });
    }

    @Override
    public void onExportSuccess() {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            QuestionStorage.markExportDone(this);   // 主页备份提示读这个时间戳
            dismissProgress();
            Toast.makeText(this, "导出成功", Toast.LENGTH_SHORT).show();
        });
    }

    @Override
    public void onImportSuccess(QuestionBank bank, int checkinCount, int sessionCount,
                               int trimmedSessions, boolean overwritten, boolean hasProgress,
                               boolean packHasProgress, boolean checkinsReplaced) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            dismissProgress();
            loadBanks();
            refreshRestoreBanner();
            StringBuilder message = new StringBuilder();
            if (overwritten) {
                message.append("「").append(bank.name).append("」已恢复为备份内容（")
                        .append(bank.questions.size()).append(" 题）");
            } else {
                message.append("题库「").append(bank.name).append("」已导入（")
                        .append(bank.questions.size()).append(" 题）");
            }
            if (checkinCount > 0) {
                message.append(checkinsReplaced
                        ? "\n打卡日历已整份替换为备份中的 " + checkinCount + " 天"
                        : "\n同时补回 " + checkinCount + " 条打卡记录");
            }
            if (sessionCount > 0) {
                message.append("\n同时补回 ").append(sessionCount).append(" 次复习记录");
            }
            if (trimmedSessions > 0) {
                message.append("\n包里的记录超过复习记录上限，已清理 ").append(trimmedSessions)
                        .append(" 条更早的记录");
            }
            if (!hasProgress) {
                message.append(packHasProgress
                        ? "\n已按你的选择跳过复习进度，题目全部为 E 级。"
                        : "\n备份不含复习进度，题目已按全新状态（E 级）进入复习。");
            }
            if (overwritten) {
                message.append("\n如需退回覆盖前的版本，7 天内在本页顶部点撤销。");
                AppDialog.info(this, "已覆盖", message.toString());
                return;
            }
            message.append("，是否现在切换？");
            AppDialog.confirm(this, "导入成功", message.toString(), "切换", false, () -> {
                QuestionStorage.switchBank(this, bank.id);
                Toast.makeText(this, "已切换到：" + bank.name, Toast.LENGTH_SHORT).show();
                finish();
            });
        });
    }

    @Override
    public void onInspectReady(QuestionStorage.BackupInfo info, Uri uri) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            dismissProgress();
            if (info == null || uri == null) return;
            showImportOptions(info, uri);
        });
    }

    @Override
    public void onUndoSuccess(String bankName) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            dismissProgress();
            loadBanks();
            refreshRestoreBanner();
            Toast.makeText(this, "已撤销，题库回到覆盖前", Toast.LENGTH_SHORT).show();
        });
    }

    @Override
    public void onFailure(String message) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            dismissProgress();
            Toast.makeText(this, message, Toast.LENGTH_LONG).show();
        });
    }

    private void dismissProgress() {
        if (progressBox != null) {
            try {
                progressBox.dismiss();
            } catch (Exception ignored) {
            }
            progressBox = null;
        }
    }

    // ==================== Adapter ====================

    private class BankAdapter extends RecyclerView.Adapter<BankAdapter.VH> {
        private List<QuestionStorage.BankInfo> items = new ArrayList<>();

        public void updateList(List<QuestionStorage.BankInfo> newList) {
            items = newList;
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_bank, parent, false);
            return new VH(v);
        }

        @Override
        public void onBindViewHolder(@NonNull VH holder, int position) {
            QuestionStorage.BankInfo info = items.get(position);
            holder.tvName.setText(info.name + (info.current ? "（当前）" : ""));
            holder.tvName.setTextColor(info.current ? ContextCompat.getColor(holder.itemView.getContext(), R.color.detail_primary) : ContextCompat.getColor(holder.itemView.getContext(), R.color.text_primary));
            holder.tvSub.setText(info.count + " 题 · " + formatTime(info.updatedAt));
            holder.itemView.setOnClickListener(v -> {
                QuestionStorage.switchBank(SaveManageActivity.this, info.id);
                Toast.makeText(SaveManageActivity.this, "已切换到：" + info.name, Toast.LENGTH_SHORT).show();
                finish();
            });
            holder.itemView.setOnLongClickListener(v -> {
                showBankActions(info);
                return true;
            });
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        class VH extends RecyclerView.ViewHolder {
            TextView tvName, tvSub;

            VH(View v) {
                super(v);
                tvName = v.findViewById(R.id.tv_bank_name);
                tvSub = v.findViewById(R.id.tv_bank_sub);
            }
        }
    }
}
