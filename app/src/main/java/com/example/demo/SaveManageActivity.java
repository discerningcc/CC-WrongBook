package com.example.demo;

import android.app.Dialog;
import android.app.ProgressDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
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

    /** 页面内弹窗形态：长按动作菜单 / 重命名输入 / 删除确认 / 新建输入；旋转重建后按这几态重弹 */
    private static final int STAGE_NONE = 0;
    private static final int STAGE_MENU = 1;
    private static final int STAGE_RENAME = 2;
    private static final int STAGE_DELETE = 3;
    private static final int STAGE_NEW = 4;

    private final ActivityResultLauncher<Intent> importLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> onImportResult(result.getResultCode(), result.getData()));
    private final ActivityResultLauncher<Intent> exportLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> onExportResult(result.getResultCode(), result.getData()));

    private RecyclerView recycler;
    private BankAdapter adapter;
    private TaskHolderFragment holder;
    private ProgressDialog pd;
    private String pendingExportBankId;

    // 弹窗留存：记录当前开着哪一种，旋转（仅配置变更）时在重建后按题库 id 重弹
    private Dialog currentDialog;
    private int dialogStage = STAGE_NONE;
    private String dialogBankId;
    private int restoreStage = STAGE_NONE;
    private String restoreBankId;
    private String restoreInputText;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_save_manage);

        recycler = findViewById(R.id.recycler_banks);
        recycler.setLayoutManager(new LinearLayoutManager(this));
        adapter = new BankAdapter();
        recycler.setAdapter(adapter);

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
        holder.startImport(getApplicationContext(), data.getData());
    }

    private void onExportResult(int resultCode, Intent data) {
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        if (pendingExportBankId == null) return;
        holder.startExport(getApplicationContext(), pendingExportBankId, data.getData());
    }

    // ==================== TaskHolderFragment.Host 回调（主线程） ====================

    @Override
    public void showProgress(String title, String message) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            dismissProgress();
            pd = new ProgressDialog(this);
            pd.setTitle(title);
            pd.setMessage(message);
            pd.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
            pd.setCancelable(false);
            pd.show();
        });
    }

    @Override
    public void updateProgress(int done, int total, String message) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed() || pd == null) return;
            if (total > 0) {
                pd.setMax(total);
                pd.setProgress(done);
            }
            pd.setMessage(message);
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
    public void onImportSuccess(QuestionBank bank, int checkinCount) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            dismissProgress();
            loadBanks();
            StringBuilder message = new StringBuilder("题库「")
                    .append(bank.name).append("」已导入（")
                    .append(bank.questions.size()).append(" 题）");
            if (checkinCount > 0) {
                message.append("\n同时补回 ").append(checkinCount).append(" 条打卡记录");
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
    public void onFailure(String message) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            dismissProgress();
            Toast.makeText(this, message, Toast.LENGTH_LONG).show();
        });
    }

    private void dismissProgress() {
        if (pd != null) {
            try {
                pd.dismiss();
            } catch (Exception ignored) {
            }
            pd = null;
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
