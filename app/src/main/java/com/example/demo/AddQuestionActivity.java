package com.example.demo;

import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Log;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;
import androidx.fragment.app.FragmentManager;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.RecyclerView;

import com.google.gson.Gson;

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class AddQuestionActivity extends AppCompatActivity implements StitchTaskFragment.Host {
    private static final String TAG = "AddQuestionActivity";
    private static final String KEY_CONTENT_IMGS = "content_images";
    private static final String KEY_ANSWER_IMGS = "answer_images";
    private static final String KEY_DISCARD_OPEN = "discard_open";
    private static final String KEY_DELETE_GROUP = "delete_group";
    private static final String KEY_DELETE_PATH = "delete_path";
    private static final String KEY_FS_OPEN = "fs_open";
    private static final String KEY_FS_GROUP = "fs_group";
    private static final String KEY_FS_INDEX = "fs_index";
    private static final String KEY_FS_SUPP = "fs_supp";
    private static final String KEY_FS_MENU = "fs_menu";
    private static final String KEY_INLINE_MENU_PATH = "inline_menu_path";
    private static final String KEY_INLINE_MENU_GROUP = "inline_menu_group";
    private static final String KEY_PENDING_CAMERA = "pending_camera_path";
    private static final String KEY_SCROLL_Y = "add_scroll_ratio";
    private static final String KEY_SELECT_GROUP = "select_group";
    private static final String KEY_SELECT_PATHS = "select_paths";
    private static final String KEY_UNDO = "undo_present";
    private static final String KEY_UNDO_GROUP = "undo_group";
    private static final String KEY_UNDO_BEFORE = "undo_before";
    private static final String KEY_UNDO_SELECTION = "undo_selection";
    private static final String KEY_UNDO_REMOVED = "undo_removed";
    private static final String KEY_UNDO_STITCHED = "undo_stitched";
    private static final String KEY_UNDO_STITCH = "undo_stitch";
    private static final String KEY_STITCH_DIALOG = "stitch_dialog_open";
    private static final String KEY_DELETE_SELECTED_DIALOG = "delete_selected_dialog_open";
    private static final String TAG_STITCH_TASK = "stitch_task";
    /** 每组图片上限 */
    private static final int MAX_IMAGES = 9;
    /** 图片分组：0 题干图，1 答案图 */
    private static final int GROUP_CONTENT = 0;
    private static final int GROUP_ANSWER = 1;
    /** 草稿文件名（仅新增态使用） */
    private static final String DRAFT_FILE = "draft_add_question.json";

    private EditText etContent, etAnswer;
    private RecyclerView rvContent, rvAnswer;
    private TextView tvContentCount, tvAnswerCount;
    private View addScroll;
    private View btnSaveContinue;
    // 多选态：底部操作条与其按钮；两个添加图片条在多选态下让位
    private View selectBar, addContentBar, addAnswerBar;
    private TextView tvSelectCount, btnSelectCancel, btnSelectSave, btnSelectDelete, btnSelectConcat;
    // 拼接进行中标记；highlightPath 是刚拼出来、需要短暂描边的那张
    private boolean stitching;
    /** 多选态里两个临时弹窗是否开着，供旋转重建后重弹 */
    private boolean stitchDialogOpen;
    private boolean deleteSelectedDialogOpen;
    /** 拼接任务托管容器：跨重建续跑，结果回来后交还本页 */
    private StitchTaskFragment stitchHolder;
    private String highlightPath;
    private Drawable highlightFg;
    private ArrayList<String> contentPaths = new ArrayList<>();
    private ArrayList<String> answerPaths = new ArrayList<>();
    private Question editQuestion = null;

    private ThumbAdapter adapterContent, adapterAnswer;
    private ItemTouchHelper helperContent, helperAnswer;
    /** 图片网格列数：横屏 4 列、竖屏 3 列（网格高度按它算行数） */
    private int spanCount;

    private TextView titleBar;

    // 进入页面时的基线内容，用于判断是否有未保存改动
    private String initContent, initAnswer;
    private ArrayList<String> initContentImgs, initAnswerImgs;

    // 跨旋转留存的临时弹窗/看图状态
    private boolean discardConfirmOpen;
    private int deleteGroup = -1;
    private String deletePath;
    private boolean fullscreenOpen;
    private int fsGroup = -1;
    private int fsIndex = -1;
    /** 网格内联长按菜单当前作用的图片路径与所属组；旋转重建后据此重弹 */
    private String inlineMenuPath;
    private int inlineMenuGroup = -1;
    /** 用户确认放弃后置位，抑制 onPause 兜底再次落草稿 */
    private boolean discarding = false;
    /** 新题保存并退出后置位，抑制 onPause 兜底把已落库表单回写成草稿 */
    private boolean savedFinishing = false;
    /** 是否由上次草稿回填进入（回填内容按未保存改动处理，返回需确认放弃） */
    private boolean draftRestored = false;
    /** 拍照临时文件路径：相机写完后回来读它；跨重建留存，避免结果回来时找不到文件 */
    private String pendingCameraPath;
    /** 多选删图当前作用的组（-1 表示未进入多选态） */
    private int selectGroup = -1;
    /** 多选态下已勾选的图片路径 */
    private final ArrayList<String> selectedPaths = new ArrayList<>();
    /** 返回回调：正常离开前先禁用自己，把收尾交还系统默认 */
    private OnBackPressedCallback backCallback;

    /** 表头里图片计数左侧的撤销按钮（两组各一个，只挂操作影响的那一组） */
    private TextView btnUndoContent, btnUndoAnswer;
    /** 延迟提交的上一笔破坏性图片操作，直到下一个写操作才落定 */
    private PendingUndo pendingUndo;

    /**
     * 一笔可撤销的图片操作。参照复习页「上一题」的延迟提交：
     * 破坏性操作只改内存与草稿，文件押到 {@link #commitPending()} 才删；
     * before 是操作前的整组快照，撤销时整组回滚，最多退一步。
     */
    private static class PendingUndo {
        int group;
        ArrayList<String> before = new ArrayList<>();
        /** 撤销后要在多选态里重放的勾选顺序 */
        ArrayList<String> selection = new ArrayList<>();
        /** 落定时才释放的私有文件（基线图/题库引用由删除方法自己跳过） */
        ArrayList<String> removed = new ArrayList<>();
        /** 拼接产物：撤销时从列表退掉并立即删文件；落定时列表里仍引用它，删除方法会跳过 */
        String stitched;
        boolean stitch;
    }

    private final ExecutorService BG = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "add-question-bg");
        t.setDaemon(true);
        return t;
    });
    private final Handler MAIN = new Handler(Looper.getMainLooper());

    /** 相册取图：题干图（支持一次多选） */
    private final ActivityResultLauncher<Intent> pickContent = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> onPickedResult(GROUP_CONTENT, result.getResultCode(), result.getData()));
    /** 相册取图：答案图（支持一次多选） */
    private final ActivityResultLauncher<Intent> pickAnswer = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> onPickedResult(GROUP_ANSWER, result.getResultCode(), result.getData()));

    /** 拍照取图：题干图 */
    private final ActivityResultLauncher<Intent> takeContent = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> onCameraResult(GROUP_CONTENT, result.getResultCode()));
    /** 拍照取图：答案图 */
    private final ActivityResultLauncher<Intent> takeAnswer = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> onCameraResult(GROUP_ANSWER, result.getResultCode()));

    /** 编辑图片：题干图 */
    private final ActivityResultLauncher<Intent> editContent = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> onEditFinished(GROUP_CONTENT, result.getResultCode(), result.getData()));
    /** 编辑图片：答案图 */
    private final ActivityResultLauncher<Intent> editAnswer = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> onEditFinished(GROUP_ANSWER, result.getResultCode(), result.getData()));

    /**
     * 构造相册选图 Intent（支持多选）。
     * API 33+ 走系统照片选择器，直接进相册、可多选；旧机型退化为 ACTION_GET_CONTENT 多选。
     * 单次可选张数按本组剩余额度传上限，避免用户选完才被截断。
     */
    private Intent galleryIntent(int group) {
        ArrayList<String> target = group == GROUP_CONTENT ? contentPaths : answerPaths;
        int remaining = Math.max(1, MAX_IMAGES - target.size());
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            Intent i = new Intent(MediaStore.ACTION_PICK_IMAGES);
            i.putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX, remaining);
            i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            return i;
        }
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("image/*");
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        return i;
    }

    private void launchGallery(int group) {
        ArrayList<String> target = group == GROUP_CONTENT ? contentPaths : answerPaths;
        if (target.size() >= MAX_IMAGES) {
            Toast.makeText(this, "每组最多 " + MAX_IMAGES + " 张图片", Toast.LENGTH_SHORT).show();
            return;
        }
        ActivityResultLauncher<Intent> launcher = group == GROUP_CONTENT ? pickContent : pickAnswer;
        try {
            launcher.launch(galleryIntent(group));
        } catch (ActivityNotFoundException e) {
            // 没有照片选择器/文档界面时，退回旧的单张相册入口
            try {
                launcher.launch(new Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI));
            } catch (Exception e2) {
                Toast.makeText(this, "无法打开相册", Toast.LENGTH_SHORT).show();
            }
        } catch (Exception e) {
            Toast.makeText(this, "无法打开相册", Toast.LENGTH_SHORT).show();
        }
    }

    // ==================== 拍照取图（系统相机 + FileProvider） ====================

    /** FileProvider authority，须与 AndroidManifest 中的 ${applicationId}.fileprovider 一致。 */
    private String fileProviderAuthority() {
        return getPackageName() + ".fileprovider";
    }

    /** 清掉上一次没走完回调的拍照残留（例如拍照途中 App 被杀），别让缓存堆半成品。 */
    private void pruneCameraCache(File dir) {
        File[] olds = dir.listFiles();
        if (olds == null) return;
        for (File f : olds) {
            if (pendingCameraPath != null && pendingCameraPath.equals(f.getAbsolutePath())) continue;
            //noinspection ResultOfMethodCallIgnored
            f.delete();
        }
    }

    /**
     * 点「添加图片」条最右侧的相机图标：直接进系统相机。
     * 输出文件写在 cache/camera 下，经 FileProvider 授权给相机写入；拍完再读回落进私有图片目录。
     */
    private void launchCamera(int group) {
        ArrayList<String> target = group == GROUP_CONTENT ? contentPaths : answerPaths;
        if (target.size() >= MAX_IMAGES) {
            Toast.makeText(this, "每组最多 " + MAX_IMAGES + " 张图片", Toast.LENGTH_SHORT).show();
            return;
        }
        File dir = new File(getCacheDir(), "camera");
        if (!dir.isDirectory() && !dir.mkdirs()) {
            Toast.makeText(this, "拍照失败：临时目录不可用", Toast.LENGTH_SHORT).show();
            return;
        }
        pruneCameraCache(dir);
        File shot = new File(dir, UUID.randomUUID().toString() + ".jpg");
        Uri output;
        try {
            output = FileProvider.getUriForFile(this, fileProviderAuthority(), shot);
        } catch (Exception e) {
            Log.w(TAG, "拍照输出 Uri 构造失败", e);
            Toast.makeText(this, "没有可用相机", Toast.LENGTH_SHORT).show();
            return;
        }
        Intent intent = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
        intent.putExtra(MediaStore.EXTRA_OUTPUT, output);
        // 少数机型的相机只看 ClipData 不看 flag，两处都给
        intent.setClipData(ClipData.newRawUri("", output));
        intent.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        pendingCameraPath = shot.getAbsolutePath();
        try {
            (group == GROUP_CONTENT ? takeContent : takeAnswer).launch(intent);
        } catch (ActivityNotFoundException e) {
            pendingCameraPath = null;
            shot.delete();
            Toast.makeText(this, "没有可用相机", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            pendingCameraPath = null;
            shot.delete();
            Log.w(TAG, "启动相机失败", e);
            Toast.makeText(this, "无法打开相机", Toast.LENGTH_SHORT).show();
        }
    }

    /**
     * 相机返回：先校验文件确实写进来了再落库。
     * 部分厂商相机「取消」也会回 RESULT_OK，只看 resultCode 会插入一张空图。
     */    private void onCameraResult(int group, int resultCode) {
        String shotPath = pendingCameraPath;
        pendingCameraPath = null;
        if (shotPath == null) return;
        File shot = new File(shotPath);
        boolean written = resultCode == RESULT_OK && shot.isFile() && shot.length() > 0;
        if (!written) {
            shot.delete();
            return;
        }
        Uri uri;
        try {
            uri = FileProvider.getUriForFile(this, fileProviderAuthority(), shot);
        } catch (Exception e) {
            Log.w(TAG, "拍照结果 Uri 构造失败", e);
            shot.delete();
            Toast.makeText(this, "拍照保存失败", Toast.LENGTH_SHORT).show();
            return;
        }
        // 临时文件要等后台读完才删，交给 onPicked 收尾
        onPicked(group, uri, shot.getAbsolutePath());
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_add_question);
        UiInsets.apply(this);

        titleBar = findViewById(R.id.title_bar);
        addScroll = findViewById(R.id.add_scroll);
        etContent = findViewById(R.id.et_content);
        etAnswer = findViewById(R.id.et_answer);
        rvContent = findViewById(R.id.rv_content_images);
        rvAnswer = findViewById(R.id.rv_answer_images);
        tvContentCount = findViewById(R.id.tv_content_count);
        tvAnswerCount = findViewById(R.id.tv_answer_count);
        btnUndoContent = findViewById(R.id.btn_undo_content);
        btnUndoAnswer = findViewById(R.id.btn_undo_answer);
        btnUndoContent.setOnClickListener(v -> undoPending());
        btnUndoAnswer.setOnClickListener(v -> undoPending());
        btnSaveContinue = findViewById(R.id.btn_save_continue);

        spanCount = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE ? 4 : 3;
        rvContent.setLayoutManager(new GridLayoutManager(this, spanCount));
        rvAnswer.setLayoutManager(new GridLayoutManager(this, spanCount));

        findViewById(R.id.btn_back).setOnClickListener(v -> getOnBackPressedDispatcher().onBackPressed());
        bindBackPressed();
        findViewById(R.id.btn_add_content_img).setOnClickListener(v -> launchGallery(GROUP_CONTENT));
        findViewById(R.id.btn_add_answer_img).setOnClickListener(v -> launchGallery(GROUP_ANSWER));
        findViewById(R.id.btn_camera_content).setOnClickListener(v -> launchCamera(GROUP_CONTENT));
        findViewById(R.id.btn_camera_answer).setOnClickListener(v -> launchCamera(GROUP_ANSWER));
        findViewById(R.id.btn_save).setOnClickListener(v -> save(false));
        btnSaveContinue.setOnClickListener(v -> save(true));

        // 多选操作条：长按图片菜单点「多选」进入，底部统一 保存 / 删除 / 拼接
        selectBar = findViewById(R.id.select_bar);
        tvSelectCount = findViewById(R.id.tv_select_count);
        btnSelectCancel = findViewById(R.id.btn_select_cancel);
        btnSelectSave = findViewById(R.id.btn_select_save);
        btnSelectDelete = findViewById(R.id.btn_select_delete);
        btnSelectConcat = findViewById(R.id.btn_select_concat);
        addContentBar = findViewById(R.id.btn_add_content_img);
        addAnswerBar = findViewById(R.id.btn_add_answer_img);
        btnSelectCancel.setOnClickListener(v -> exitSelectMode());
        btnSelectSave.setOnClickListener(v -> saveSelected());
        btnSelectDelete.setOnClickListener(v -> confirmDeleteSelected());
        btnSelectConcat.setOnClickListener(v -> confirmStitch());

        etContent.addTextChangedListener(draftWatcher);
        etAnswer.addTextChangedListener(draftWatcher);

        String editQid = getIntent().getStringExtra("edit_qid");
        if (savedInstanceState != null) {
            // 旋转重建：恢复已选图片路径与编辑对象；输入框文本由系统按 View id 自动恢复
            contentPaths = savedInstanceState.getStringArrayList(KEY_CONTENT_IMGS);
            answerPaths = savedInstanceState.getStringArrayList(KEY_ANSWER_IMGS);
            if (contentPaths == null) contentPaths = new ArrayList<>();
            if (answerPaths == null) answerPaths = new ArrayList<>();
            if (editQid != null) editQuestion = QuestionStorage.findById(this, editQid);

            discardConfirmOpen = savedInstanceState.getBoolean(KEY_DISCARD_OPEN, false);
            deleteGroup = savedInstanceState.getInt(KEY_DELETE_GROUP, -1);
            deletePath = savedInstanceState.getString(KEY_DELETE_PATH);
            fullscreenOpen = savedInstanceState.getBoolean(KEY_FS_OPEN, false);
            fsGroup = savedInstanceState.getInt(KEY_FS_GROUP, -1);
            fsIndex = savedInstanceState.getInt(KEY_FS_INDEX, -1);
            inlineMenuPath = savedInstanceState.getString(KEY_INLINE_MENU_PATH);
            inlineMenuGroup = savedInstanceState.getInt(KEY_INLINE_MENU_GROUP, -1);
            pendingCameraPath = savedInstanceState.getString(KEY_PENDING_CAMERA);
        } else if (editQid != null) {
            editQuestion = QuestionStorage.findById(this, editQid);
            if (editQuestion != null) {
                etContent.setText(editQuestion.content);
                etAnswer.setText(editQuestion.answer);

                contentPaths.clear();
                contentPaths.addAll(editQuestion.contentImages);
                answerPaths.clear();
                answerPaths.addAll(editQuestion.answerImages);
            }
        } else {
            // 新增态：回填上次未保存的草稿
            draftRestored = loadDraft();
        }

        adapterContent = new ThumbAdapter(GROUP_CONTENT, contentPaths);
        adapterAnswer = new ThumbAdapter(GROUP_ANSWER, answerPaths);
        helperContent = makeHelper(adapterContent);
        helperAnswer = makeHelper(adapterAnswer);
        helperContent.attachToRecyclerView(rvContent);
        helperAnswer.attachToRecyclerView(rvAnswer);
        rvContent.setAdapter(adapterContent);
        rvAnswer.setAdapter(adapterAnswer);

        // 旋转重建：恢复多选态与勾选项（不存在的图直接丢弃）
        if (savedInstanceState != null) {
            selectGroup = savedInstanceState.getInt(KEY_SELECT_GROUP, -1);
            ArrayList<String> sel = savedInstanceState.getStringArrayList(KEY_SELECT_PATHS);
            if (sel != null) selectedPaths.addAll(sel);
            sanitizeSelection();
        }

        // 旋转重建不落定撤销：待撤销的一笔随实例一起恢复，此时文件也还没删
        if (savedInstanceState != null) {
            restorePending(savedInstanceState);
            retainCurrent();
        }

        snapshotBaseline();
        if (draftRestored) resetBaselineToEmpty();
        refreshCounts();
        // 编辑态不提供「保存并继续」
        btnSaveContinue.setVisibility(editQuestion != null ? View.GONE : View.VISIBLE);

        // 标题：显示当前所属题库
        String bankName = QuestionStorage.getCurrentBankName(this);
        titleBar.setText(editQuestion != null
                ? "修改题目 · " + bankName
                : "添加题目 · 加入「" + bankName + "」");

        restoreTransientState(savedInstanceState);
        bindStitchTask();
        // 旋转重建后把表单滚回原处；等这次布局量完再滚，否则会被夹回顶部
        ScrollMemory.scrollTo(addScroll, ScrollMemory.read(savedInstanceState, KEY_SCROLL_Y));
    }

    /**
     * 接上拼接任务容器：重建时任务还在跑就恢复「正在拼接…」锁定态，
     * 已经算完就把结果直接落进组里（含撤销登记），不再出现「结果被吞掉」。
     */
    private void bindStitchTask() {
        FragmentManager fm = getSupportFragmentManager();
        stitchHolder = (StitchTaskFragment) fm.findFragmentByTag(TAG_STITCH_TASK);
        if (stitchHolder == null) {
            stitchHolder = new StitchTaskFragment();
            fm.beginTransaction().add(stitchHolder, TAG_STITCH_TASK).commitNowAllowingStateLoss();
        }
        stitchHolder.bind(this, this);
    }

    /** 旋转重建后恢复临时弹窗与大图预览；仅系统重建（savedInstanceState 非空）时执行 */
    private void restoreTransientState(Bundle savedInstanceState) {
        if (savedInstanceState == null) return;
        if (discardConfirmOpen) showDiscardConfirm();
        if (deletePath != null) confirmDelete(deleteGroup, deletePath);
        // 先取一份缩略图菜单的留存：看图恢复时会把 inlineMenuPath 清掉
        final String inlinePath = inlineMenuPath;
        final int inlineGroup = inlineMenuGroup;
        boolean viewerMenuRestored = fullscreenOpen && savedInstanceState.getBoolean(KEY_FS_MENU, false);
        if (fullscreenOpen && fsGroup >= 0 && fsIndex >= 0) {
            List<String> list = fsGroup == GROUP_CONTENT ? contentPaths : answerPaths;
            float[] supp = savedInstanceState.getFloatArray(KEY_FS_SUPP);
            openPreview(fsGroup, fsIndex, list, supp, viewerMenuRestored);
        }
        // 看图菜单已由看图自己按留存标识重显，这里就不要再按缩略图路径补一个，否则两菜单会叠在一起
        if (inlinePath != null && !viewerMenuRestored) {
            final String p = inlinePath;
            final int g = inlineGroup;
            findViewById(android.R.id.content).post(() -> {
                if (!isFinishing()) ImageLoader.showImageMenu(AddQuestionActivity.this, p,
                        x -> confirmDelete(g, x), x -> openEditor(g, x), x -> enterSelectMode(g, x));
            });
        }
        // 多选态里的两个临时弹窗：多选与勾选都已恢复，直接把弹窗补回来
        if (savedInstanceState.getBoolean(KEY_STITCH_DIALOG, false)) {
            findViewById(android.R.id.content).post(() -> {
                if (!isFinishing()) confirmStitch();
            });
        }
        if (savedInstanceState.getBoolean(KEY_DELETE_SELECTED_DIALOG, false)) {
            findViewById(android.R.id.content).post(() -> {
                if (!isFinishing()) confirmDeleteSelected();
            });
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        // 旋转重建不落定撤销：待撤销的一笔随实例带走，重建后按钮与撤销能力照旧
        savePending(outState);
        outState.putStringArrayList(KEY_CONTENT_IMGS, contentPaths);
        outState.putStringArrayList(KEY_ANSWER_IMGS, answerPaths);
        outState.putBoolean(KEY_DISCARD_OPEN, discardConfirmOpen);
        outState.putInt(KEY_DELETE_GROUP, deleteGroup);
        outState.putString(KEY_DELETE_PATH, deletePath);
        outState.putBoolean(KEY_FS_OPEN, fullscreenOpen);
        outState.putInt(KEY_FS_GROUP, fsGroup);
        outState.putInt(KEY_FS_INDEX, fsIndex);
        outState.putString(KEY_PENDING_CAMERA, pendingCameraPath);
        outState.putInt(KEY_SELECT_GROUP, selectGroup);
        outState.putStringArrayList(KEY_SELECT_PATHS, selectedPaths);
        outState.putBoolean(KEY_STITCH_DIALOG, stitchDialogOpen);
        outState.putBoolean(KEY_DELETE_SELECTED_DIALOG, deleteSelectedDialogOpen);
        ScrollMemory.save(outState, KEY_SCROLL_Y, addScroll);
        if (fullscreenOpen) {
            // 用户可能翻过页：以看图当前页为准，打开的入参只代表刚进来时停在哪张
            int liveIndex = ImageLoader.capturePagerIndex();
            if (liveIndex >= 0) fsIndex = liveIndex;
            outState.putInt(KEY_FS_INDEX, fsIndex);
            outState.putFloatArray(KEY_FS_SUPP, ImageLoader.captureSuppMatrix());
            outState.putBoolean(KEY_FS_MENU, ImageLoader.captureSaveMenuOpen());
        }
        if (inlineMenuPath != null && ImageLoader.captureSaveMenuOpen()) {
            outState.putString(KEY_INLINE_MENU_PATH, inlineMenuPath);
            outState.putInt(KEY_INLINE_MENU_GROUP, inlineMenuGroup);
        }
    }

    /** 记录进入/上一次保存后的基线，供脏状态判定 */
    private void snapshotBaseline() {
        initContent = etContent.getText().toString();
        initAnswer = etAnswer.getText().toString();
        initContentImgs = new ArrayList<>(contentPaths);
        initAnswerImgs = new ArrayList<>(answerPaths);
    }

    /** 草稿回填时把基线置空：回填内容视为未保存改动，返回需确认放弃 */
    private void resetBaselineToEmpty() {
        initContent = "";
        initAnswer = "";
        initContentImgs = new ArrayList<>();
        initAnswerImgs = new ArrayList<>();
    }

    private boolean isDirty() {
        String content = etContent.getText().toString();
        String answer = etAnswer.getText().toString();
        return !content.equals(initContent) || !answer.equals(initAnswer)
                || !contentPaths.equals(initContentImgs) || !answerPaths.equals(initAnswerImgs);
    }

    private void refreshCounts() {
        tvContentCount.setText(contentPaths.size() + "/" + MAX_IMAGES);
        tvAnswerCount.setText(answerPaths.size() + "/" + MAX_IMAGES);
        syncGridHeight(rvContent, contentPaths.size());
        syncGridHeight(rvAnswer, answerPaths.size());
        refreshSelectUi();
        refreshUndoUi();
    }

    // ==================== 撤销（延迟提交，参照复习页「上一题」） ====================

    /** 记一笔待撤销操作；旧的那笔先落定，保证最多只退一步 */
    private void pushPending(int group, ArrayList<String> before, ArrayList<String> selection,
                             ArrayList<String> removed, String stitched, boolean stitch) {
        commitPending();
        PendingUndo p = new PendingUndo();
        p.group = group;
        p.before.addAll(before);
        p.selection.addAll(selection);
        p.removed.addAll(removed);
        p.stitched = stitched;
        p.stitch = stitch;
        pendingUndo = p;
        retainCurrent();   // 这笔待删图要留到落定，否则旋转/重建前的孤儿清理会把它扫掉
        refreshUndoUi();
    }

    /**
     * 落定上一笔：此后不可撤销，此时才真正释放私有文件。
     * 基线图、仍被草稿/题库引用的图由 deletePrivateImageIfUnused 自己跳过。
     */
    private void commitPending() {
        PendingUndo p = pendingUndo;
        if (p == null) return;
        pendingUndo = null;
        refreshUndoUi();
        // 先按「当前列表 + 剩余待删」重算保留集：待删图此刻已不在列表，能删；仍在用的图会挡住删除
        retainCurrent();
        ArrayList<String> baseline = p.group == GROUP_CONTENT ? initContentImgs : initAnswerImgs;
        for (String path : p.removed) {
            if (baseline == null || !baseline.contains(path)) {
                QuestionStorage.deletePrivateImageIfUnused(this, path);
            }
        }
        // 拼图产物只在「已撤销、列表里不再引用」时才释放；仍在列表说明题目要用它
        if (ImageRetention.shouldReleaseStitched(p.stitched, combinedPaths())) {
            QuestionStorage.deletePrivateImageIfUnused(this, p.stitched);
        }
    }

    /** 撤销：整组回滚到操作前快照，回多选态并重放原来的勾选顺序 */
    private void undoPending() {
        PendingUndo p = pendingUndo;
        if (p == null) return;
        pendingUndo = null;
        ArrayList<String> list = p.group == GROUP_CONTENT ? contentPaths : answerPaths;
        list.clear();
        list.addAll(p.before);
        highlightPath = null;
        selectGroup = -1;
        selectedPaths.clear();
        // 先把回滚后的列表落进草稿，再按新列表重算保留集：拼图产物此时已无引用，随后即可删文件
        saveDraft();
        retainCurrent();
        if (p.stitched != null) QuestionStorage.deletePrivateImageIfUnused(this, p.stitched);
        if (!p.selection.isEmpty()) {
            ArrayList<String> restored = new ArrayList<>();
            for (String path : p.selection) {
                if (list.contains(path)) restored.add(path);
            }
            if (!restored.isEmpty()) {
                selectGroup = p.group;
                selectedPaths.addAll(restored);
            }
        }
        adapterContent.notifyDataSetChanged();
        adapterAnswer.notifyDataSetChanged();
        refreshCounts();
    }

    /** 撤销按钮只挂在操作影响的那一组，文案随操作类型切换 */
    private void refreshUndoUi() {
        if (btnUndoContent == null || btnUndoAnswer == null) return;
        int group = pendingUndo == null ? -1 : pendingUndo.group;
        String label = pendingUndo != null && pendingUndo.stitch ? "撤销拼接" : "撤销删除";
        btnUndoContent.setText(label);
        btnUndoAnswer.setText(label);
        btnUndoContent.setVisibility(group == GROUP_CONTENT ? View.VISIBLE : View.GONE);
        btnUndoAnswer.setVisibility(group == GROUP_ANSWER ? View.VISIBLE : View.GONE);
    }

    /** 待撤销的一笔随实例保存，旋转重建后原样恢复 */
    private void savePending(Bundle out) {
        PendingUndo p = pendingUndo;
        if (p == null) return;
        out.putBoolean(KEY_UNDO, true);
        out.putInt(KEY_UNDO_GROUP, p.group);
        out.putStringArrayList(KEY_UNDO_BEFORE, p.before);
        out.putStringArrayList(KEY_UNDO_SELECTION, p.selection);
        out.putStringArrayList(KEY_UNDO_REMOVED, p.removed);
        out.putString(KEY_UNDO_STITCHED, p.stitched);
        out.putBoolean(KEY_UNDO_STITCH, p.stitch);
    }

    private void restorePending(Bundle in) {
        if (!in.getBoolean(KEY_UNDO, false)) return;
        PendingUndo p = new PendingUndo();
        p.group = in.getInt(KEY_UNDO_GROUP, GROUP_CONTENT);
        ArrayList<String> before = in.getStringArrayList(KEY_UNDO_BEFORE);
        ArrayList<String> selection = in.getStringArrayList(KEY_UNDO_SELECTION);
        ArrayList<String> removed = in.getStringArrayList(KEY_UNDO_REMOVED);
        if (before != null) p.before.addAll(before);
        if (selection != null) p.selection.addAll(selection);
        if (removed != null) p.removed.addAll(removed);
        p.stitched = in.getString(KEY_UNDO_STITCHED);
        p.stitch = in.getBoolean(KEY_UNDO_STITCH, false);
        pendingUndo = p;
    }

    /**
     * 保留集 = 当前两组图 + 待撤销那笔里尚未落定的已删图。
     * 这些文件此刻还要能被撤销找回，所以不能交给孤儿清理处理。
     * 编辑既有题同样要登记：拼图产物还没写进题目引用之前，这里是它唯一的保护。
     */
    private void retainCurrent() {
        List<String> keep = ImageRetention.retained(combinedPaths(),
                pendingUndo == null ? null : pendingUndo.removed);
        QuestionStorage.retainDraftImages(keep);
    }

    // ==================== 多选（长按菜单进入） ====================

    private boolean isSelecting(int group) {
        return selectGroup == group;
    }

    /** 图片长按菜单点「多选」进入多选态，顺带把长按的这张勾上 */
    private void enterSelectMode(int group, String seedPath) {
        if (group != GROUP_CONTENT && group != GROUP_ANSWER) return;
        ArrayList<String> target = group == GROUP_CONTENT ? contentPaths : answerPaths;
        selectedPaths.clear();
        if (seedPath != null && target.contains(seedPath)) selectedPaths.add(seedPath);
        selectGroup = group;
        if (adapterContent != null) adapterContent.notifyDataSetChanged();
        if (adapterAnswer != null) adapterAnswer.notifyDataSetChanged();
        refreshCounts();
    }

    private void exitSelectMode() {
        if (selectGroup == -1) return;
        selectGroup = -1;
        selectedPaths.clear();
        if (adapterContent != null) adapterContent.notifyDataSetChanged();
        if (adapterAnswer != null) adapterAnswer.notifyDataSetChanged();
        refreshCounts();
    }

    /** 多选态下点缩略图：切换勾选，不打开大图 */
    private void toggleSelected(String path) {
        if (selectGroup < 0 || path == null || stitching) return;
        if (!selectedPaths.remove(path)) selectedPaths.add(path);
        adapterOf(selectGroup).notifyDataSetChanged();
        refreshCounts();
    }

    /** 旋转重建后丢弃已不存在的勾选项，组号非法时回到普通态 */
    private void sanitizeSelection() {
        if (selectGroup != GROUP_CONTENT && selectGroup != GROUP_ANSWER) {
            selectGroup = -1;
            selectedPaths.clear();
            return;
        }
        ArrayList<String> target = selectGroup == GROUP_CONTENT ? contentPaths : answerPaths;
        selectedPaths.retainAll(target);
    }

    private void refreshSelectUi() {
        if (selectBar == null) return;
        final boolean on = selectGroup >= 0;
        selectBar.setVisibility(on ? View.VISIBLE : View.GONE);
        addContentBar.setVisibility(on && selectGroup == GROUP_CONTENT ? View.GONE : View.VISIBLE);
        addAnswerBar.setVisibility(on && selectGroup == GROUP_ANSWER ? View.GONE : View.VISIBLE);
        final int selected = selectedPaths.size();
        tvSelectCount.setText("已选 " + selected + " 张");
        setBarActionEnabled(btnSelectSave, selected > 0 && !stitching);
        setBarActionEnabled(btnSelectDelete, selected > 0 && !stitching);
        btnSelectCancel.setEnabled(!stitching);
        btnSelectCancel.setAlpha(stitching ? 0.4f : 1f);
        btnSelectConcat.setText(stitching ? "正在拼接…" : "拼接");
        final boolean canStitch = selected >= 2 && !stitching;
        setBarActionEnabled(btnSelectConcat, canStitch);
        // 可拼接时与「保存」同色，不可点时回到备注灰
        btnSelectConcat.setTextColor(getColor(canStitch ? R.color.action_primary : R.color.text_hint));
    }

    private void setBarActionEnabled(TextView view, boolean enabled) {
        view.setEnabled(enabled);
        view.setAlpha(enabled ? 1f : 0.4f);
    }

    /** 底部条「保存」：把勾选的图片批量写进相册 */
    private void saveSelected() {
        if (selectGroup < 0 || selectedPaths.isEmpty()) return;
        ImageLoader.saveImagesToGallery(getApplicationContext(), new ArrayList<>(selectedPaths));
    }

    /** 底部条「拼接」：先问方向，纵向为默认；勾选「拼接后删除原图」默认开且跨会话记忆 */
    private void confirmStitch() {
        if (selectGroup < 0 || selectedPaths.size() < 2 || stitching) return;
        final int count = selectedPaths.size();
        final boolean[] deleteSource = {SettingsActivity.isStitchDeleteSource(this)};
        Dialog dialog = AppDialog.actionsWithCheck(this, "拼接图片",
                "把选中的 " + count + " 张按 1→" + count + " 的顺序拼成 1 张。",
                "拼接后删除原图", deleteSource[0],
                checked -> {
                    deleteSource[0] = checked;
                    SettingsActivity.setStitchDeleteSource(this, checked);
                },
                new String[]{"纵向拼接", "横向拼接"},
                new Runnable[]{() -> startStitch(true, deleteSource[0]),
                        () -> startStitch(false, deleteSource[0])},
                () -> {
                });
        stitchDialogOpen = true;
        dialog.setOnDismissListener(d -> stitchDialogOpen = false);
    }

    /**
     * 后台拼图：按勾选序号取图（缩略图左上角的 1、2、3…），完成后追加到组尾并短暂描边高亮。
     * deleteSource 为 true 时顺带摘掉参与拼接的原图，因此满 9 张也不必先删一张。
     * 期间锁定底部条，避免并发删除/保存把选中集改掉。
     * 任务本身交给 {@link StitchTaskFragment} 托管：横竖屏重建不中断，结果回来后交给本页落地。
     */
    private void startStitch(final boolean vertical, final boolean deleteSource) {
        if (selectGroup < 0 || stitching || stitchHolder == null) return;
        final int group = selectGroup;
        final ArrayList<String> target = group == GROUP_CONTENT ? contentPaths : answerPaths;
        if (selectedPaths.size() < 2) return;
        final ArrayList<String> ordered = new ArrayList<>();
        for (String p : selectedPaths) {
            if (target.contains(p)) ordered.add(p);
        }
        if (ordered.size() < 2) return;
        final int finalCount = target.size() - (deleteSource ? ordered.size() : 0) + 1;
        if (finalCount > MAX_IMAGES) {
            Toast.makeText(this, "图片已满 " + MAX_IMAGES + " 张，请先删除再拼接", Toast.LENGTH_SHORT).show();
            return;
        }

        stitching = true;
        refreshSelectUi();
        stitchHolder.start(this, group, vertical, deleteSource, ordered);
    }

    // ==================== StitchTaskFragment.Host ====================

    /** 任务在跑（含旋转重建后接回）：把底部条锁回「正在拼接…」 */
    @Override
    public void onStitchStarted() {
        stitching = true;
        refreshCounts();
    }

    /** 任务结束：成功则落进组里并登记撤销，失败给一次提示 */
    @Override
    public void onStitchFinished(int group, String path, ArrayList<String> sources,
                                 boolean deleteSource, String error) {
        stitching = false;
        if (path == null) {
            refreshCounts();
            Toast.makeText(this, error != null ? error : "拼接失败", Toast.LENGTH_SHORT).show();
            return;
        }
        finishStitch(group, path, sources, deleteSource);
    }

    /**
     * 拼图落进当前组：退出多选态、滚到新图、描边 1.2 秒后清除。
     * deleteSource 为 true 时把参与拼接的原图从组内摘掉，但文件不立刻删——
     * 连同拼图产物一起记进撤销，直到下一个写操作落定才按删除口径释放私有文件。
     */
    private void finishStitch(int group, String path, ArrayList<String> sources, boolean deleteSource) {
        final ArrayList<String> list = group == GROUP_CONTENT ? contentPaths : answerPaths;
        final ArrayList<String> before = new ArrayList<>(list);
        list.add(path);
        if (deleteSource && sources != null) list.removeAll(sources);
        // 撤销拼接 = 退掉拼图 + 还原参与的原图（无论是否勾了删除原图）
        pushPending(group, before, new ArrayList<>(),
                deleteSource && sources != null ? sources : new ArrayList<>(), path, true);
        selectGroup = -1;
        selectedPaths.clear();
        highlightPath = path;
        refreshCounts();
        adapterOf(group).notifyDataSetChanged();
        final RecyclerView rv = group == GROUP_CONTENT ? rvContent : rvAnswer;
        rv.post(() -> rv.scrollToPosition(Math.max(0, list.size() - 1)));
        // 成功提示交给表头的「撤销拼接」按钮，避免两个反馈打架
        saveDraft();
        MAIN.postDelayed(() -> {
            if (isFinishing() || !path.equals(highlightPath)) return;
            highlightPath = null;
            adapterOf(group).notifyDataSetChanged();
        }, 1200);
    }

    private void confirmDeleteSelected() {
        if (selectGroup < 0 || selectedPaths.isEmpty()) {
            deleteSelectedDialogOpen = false;
            return;
        }
        final int group = selectGroup;
        final int count = selectedPaths.size();
        Dialog dialog = AppDialog.confirm(this, "删除图片", "确定删除选中的 " + count + " 张图片吗？", "删除", true,
                () -> deleteSelected(group));
        deleteSelectedDialogOpen = true;
        dialog.setOnDismissListener(d -> deleteSelectedDialogOpen = false);
    }

    /**
     * 批量删除：一次性从组内摘掉并退出多选态。
     * 文件不在这里释放，整组快照连同被删顺序一起记进撤销，落定后统一按删除口径清理。
     */
    private void deleteSelected(int group) {
        if (selectGroup != group) return;
        ArrayList<String> target = group == GROUP_CONTENT ? contentPaths : answerPaths;
        ArrayList<String> removed = new ArrayList<>(selectedPaths);
        ArrayList<String> before = new ArrayList<>(target);

        for (String p : removed) target.remove(p);
        // 撤销后回多选态并重放这次的勾选顺序（序号仍是原来的 1、2、3）
        pushPending(group, before, removed, removed, null, false);
        selectedPaths.clear();
        selectGroup = -1;
        adapterOf(group).notifyDataSetChanged();
        refreshCounts();
        saveDraft();
        if (fullscreenOpen) ImageLoader.removeCurrentViewerImage();
    }

    /**
     * 按「行数 × 单格高度」显式设定图片网格高度。
     * 背景：网格在 ScrollView 内用 wrap_content，一旦视口剩余高度放不下全部行，
     * RecyclerView 的自动测量只会按能塞下的那一行完成布局并回报一行高度，
     * 多出来的图既不显示也不产生滚动（横屏 4 列 8 张时只剩第一行 1~4）。
     * 显式给高度后，网格不再受剩余空间约束，第二行起正常显示并参与整页滚动。
     */
    private void syncGridHeight(RecyclerView rv, int count) {
        if (rv == null || spanCount <= 0) return;
        int rows = count == 0 ? 0 : (count + spanCount - 1) / spanCount;
        int heightPx = rows * getResources().getDimensionPixelSize(R.dimen.thumb_item_height);
        ViewGroup.LayoutParams lp = rv.getLayoutParams();
        if (lp == null || lp.height == heightPx) return;
        lp.height = heightPx;
        rv.setLayoutParams(lp);
    }

    private ThumbAdapter adapterOf(int group) {
        return group == GROUP_CONTENT ? adapterContent : adapterAnswer;
    }

    // ==================== 相册取图（Activity Result API） ====================

    /**
     * 相册多选结果：ClipData 里可能挂着多张，只有一个 Uri 时退化为单选。
     * 拿到的张数超过本组剩余额度时，只保留前 N 张并提示，避免整批丢弃。
     */
    private void onPickedResult(int group, int resultCode, Intent data) {
        if (resultCode != RESULT_OK || data == null) return;
        ArrayList<Uri> uris = new ArrayList<>();
        ClipData clip = data.getClipData();
        if (clip != null) {
            for (int i = 0; i < clip.getItemCount(); i++) {
                Uri u = clip.getItemAt(i).getUri();
                if (u != null) uris.add(u);
            }
        }
        if (uris.isEmpty() && data.getData() != null) uris.add(data.getData());
        if (uris.isEmpty()) return;

        ArrayList<String> target = group == GROUP_CONTENT ? contentPaths : answerPaths;
        int remaining = MAX_IMAGES - target.size();
        if (remaining <= 0) {
            Toast.makeText(this, "每组最多 " + MAX_IMAGES + " 张图片", Toast.LENGTH_SHORT).show();
            return;
        }
        if (uris.size() > remaining) {
            uris = new ArrayList<>(uris.subList(0, remaining));
            Toast.makeText(this, "每组最多 " + MAX_IMAGES + " 张，已保留前 " + remaining + " 张",
                    Toast.LENGTH_SHORT).show();
        }
        for (Uri u : uris) importOne(group, u, null);
    }

    private void onPicked(int group, Uri uri) {
        onPicked(group, uri, null);
    }

    /**
     * 相册与拍照合流的落盘点。
     * cleanupPath 不为空时表示这是拍照的临时文件，必须在后台读完源流之后再删，不能提前删。
     */
    private void onPicked(int group, Uri uri, String cleanupPath) {
        importOne(group, uri, cleanupPath);
    }

    /**
     * 单张图片落盘：后台解码重编码进私有目录，回主线程追加到组内并刷新。
     * 多选导入逐张走同一条路径，保证与单张导入的口径（1600 长边 / JPEG 88）一致。
     */
    private void importOne(int group, Uri uri, String cleanupPath) {
        if (uri == null) {
            deleteQuietly(cleanupPath);
            return;
        }
        ArrayList<String> target = group == GROUP_CONTENT ? contentPaths : answerPaths;
        if (target.size() >= MAX_IMAGES) {
            Toast.makeText(this, "每组最多 " + MAX_IMAGES + " 张图片", Toast.LENGTH_SHORT).show();
            deleteQuietly(cleanupPath);
            return;
        }
        BG.execute(() -> {
            String path;
            try {
                path = ImageUtils.saveImageToPrivate(this, uri);
            } catch (Exception e) {
                deleteQuietly(cleanupPath);
                MAIN.post(() -> Toast.makeText(this, "图片保存失败", Toast.LENGTH_SHORT).show());
                return;
            }
            deleteQuietly(cleanupPath);
            MAIN.post(() -> {
                // 真正导入进组才算写操作：只是打开了相册又什么都没选，撤销仍保留
                commitPending();
                target.add(path);
                adapterOf(group).notifyItemInserted(target.size() - 1);
                refreshCounts();
                saveDraft();
            });
        });
    }

    /** 删除拍照临时文件；仅用于 cache/camera 下的中间产物，失败不影响主流程。 */
    private void deleteQuietly(String path) {
        if (path == null) return;
        try {
            new File(path).delete();
        } catch (Exception ignored) {
            // 临时文件删不掉只是留个垃圾，缓存目录系统会回收
        }
    }

    // ==================== 删除 ====================

    private void confirmDelete(int group, String path) {
        deleteGroup = group;
        deletePath = path;
        Dialog dialog = AppDialog.confirm(this, "删除图片", "确定删除这张图吗？", "删除", true,
                () -> doDelete(group, path));
        dialog.setOnDismissListener(d -> {
            deleteGroup = -1;
            deletePath = null;
        });
    }

    private void doDelete(int group, String path) {
        ArrayList<String> target = group == GROUP_CONTENT ? contentPaths : answerPaths;
        int idx = target.indexOf(path);
        if (idx < 0) return;
        ArrayList<String> before = new ArrayList<>(target);
        final ArrayList<String> removed = new ArrayList<>();
        removed.add(path);
        target.remove(idx);
        adapterOf(group).notifyItemRemoved(idx);
        // 文件押后到落定才删，撤销时整组回滚即可；单张删除不重进多选态，仅回位
        pushPending(group, before, new ArrayList<>(), removed, null, false);
        refreshCounts();
        saveDraft();
        // 若从大图内触发删除，同步把看图当前页移除；组内清空由组件关闭看图
        if (fullscreenOpen) ImageLoader.removeCurrentViewerImage();
    }

    /**
     * 打开图片编辑页：旋转与裁剪都在那边完成，改题页只负责拿到新路径后替换草稿引用。
     * 沿用原先旋转那套语义——新路径进草稿，旧图仍留在基线（initContentImgs/initAnswerImgs）里，
     * 保存时旧路径被比对出来清理，放弃时新图按未保存内容删除、旧图原样保留。
     */
    private void openEditor(int group, String path) {
        if (path == null || path.isEmpty()) return;
        ArrayList<String> target = group == GROUP_CONTENT ? contentPaths : answerPaths;
        if (!target.contains(path)) return;
        try {
            (group == GROUP_CONTENT ? editContent : editAnswer)
                    .launch(ImageEditActivity.newIntent(this, path));
        } catch (Exception e) {
            Log.w(TAG, "打开编辑页失败", e);
            Toast.makeText(this, "无法打开编辑页", Toast.LENGTH_SHORT).show();
        }
    }

    /** 编辑页返回：把组内旧路径换成新路径并立即落草稿；取消或未改动时什么都不动 */
    private void onEditFinished(int group, int resultCode, Intent data) {
        if (resultCode != RESULT_OK || data == null) return;
        if (!ImageEditActivity.resultChanged(data)) return;
        // 编辑是写操作：上一笔撤销在这里落定
        commitPending();
        String oldPath = data.getStringExtra(ImageEditActivity.EXTRA_RESULT_SOURCE);
        String newPath = ImageEditActivity.resultPath(data);
        if (oldPath == null || newPath == null) return;
        ArrayList<String> target = group == GROUP_CONTENT ? contentPaths : answerPaths;
        // 编辑期间列表可能被拖动改序、图也可能已被删，统一按路径重新定位
        int idx = target.indexOf(oldPath);
        if (idx < 0) return;
        target.set(idx, newPath);
        adapterOf(group).notifyItemChanged(idx);
        refreshCounts();
        saveDraft();
        if (inlineMenuPath != null && inlineMenuPath.equals(oldPath)) inlineMenuPath = newPath;
        // 若大图正开着，让看图里那一页也跟着换成新图
        ImageLoader.replaceViewerPath(oldPath, newPath);
        Toast.makeText(this, "已编辑", Toast.LENGTH_SHORT).show();
    }

    /** 大图内「删除当前图」回调：复用本组删图确认口径 */
    private void onViewerDeleteRequested(String path) {
        if (fsGroup < 0) return;
        confirmDelete(fsGroup, path);
    }

    /** 大图内「编辑图片」回调：按大图当前所属组打开编辑页 */
    private void onViewerEditRequested(String path) {
        if (fsGroup < 0) return;
        openEditor(fsGroup, path);
    }

    /** 打开大图预览并记录留存状态；弹窗关闭时清掉打开标记 */
    private void openPreview(int group, int index, List<String> list, float[] restoreSupp, boolean restoreMenu) {
        fullscreenOpen = true;
        fsGroup = group;
        fsIndex = index;
        // 打开大图说明缩略图那张菜单已经不在了：顺手清掉留存路径，
        // 否则旋转恢复时会按它再弹一个缩略图菜单，盖在看图菜单上面（还带着多选）
        inlineMenuPath = null;
        inlineMenuGroup = -1;
        ImageLoader.openFullscreen(this, list, index, () -> fullscreenOpen = false,
                restoreSupp, restoreMenu, this::onViewerDeleteRequested, this::onViewerEditRequested,
                this::onViewerMultiRequested);
    }

    /** 全屏看图里点「多选」：先收起大图，再按图片实际所属的组进多选态，并把它作为首个勾选项 */
    private void onViewerMultiRequested(String path) {
        ImageLoader.closeFullscreen();
        if (path == null) return;
        int group = contentPaths.contains(path) ? GROUP_CONTENT
                : (answerPaths.contains(path) ? GROUP_ANSWER : -1);
        if (group < 0) return;
        enterSelectMode(group, path);
    }

    // ==================== 草稿持久化（仅新增态） ====================

    private final TextWatcher draftWatcher = new TextWatcher() {
        @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
        @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
        @Override public void afterTextChanged(Editable s) { saveDraft(); }
    };

    private File draftFile() {
        return new File(getFilesDir(), DRAFT_FILE);
    }

    private List<String> combinedPaths() {
        List<String> all = new ArrayList<>();
        all.addAll(contentPaths);
        all.addAll(answerPaths);
        return all;
    }

    /** 新增态把当前文本与图片路径写入私有草稿；全空则清除草稿。编辑既有题不写草稿。 */
    private void saveDraft() {
        if (editQuestion != null || discarding || savedFinishing) return;
        String content = etContent.getText().toString();
        String answer = etAnswer.getText().toString();
        boolean empty = content.trim().isEmpty() && answer.trim().isEmpty()
                && contentPaths.isEmpty() && answerPaths.isEmpty();
        if (empty) {
            File f = draftFile();
            if (f.exists()) f.delete();
            // 列表虽然空了，但待撤销那笔的已删图还要留着，交给 retainCurrent 统一决定
            retainCurrent();
            return;
        }
        final Draft draft = new Draft();
        draft.content = content;
        draft.answer = answer;
        draft.contentImages = new ArrayList<>(contentPaths);
        draft.answerImages = new ArrayList<>(answerPaths);
        BG.execute(() -> {
            try (FileWriter fw = new FileWriter(draftFile())) {
                new Gson().toJson(draft, fw);
            } catch (Exception e) {
                Log.w(TAG, "save draft failed", e);
            }
        });
        retainCurrent();
    }

    /** 进入新增态时回填草稿；草稿图登记到保留集合，避免被孤儿清理误删。返回是否回填了非空草稿。 */
    private boolean loadDraft() {
        File f = draftFile();
        if (!f.exists()) return false;
        try (FileReader fr = new FileReader(f)) {
            Draft draft = new Gson().fromJson(fr, Draft.class);
            if (draft == null) return false;
            etContent.setText(draft.content == null ? "" : draft.content);
            etAnswer.setText(draft.answer == null ? "" : draft.answer);
            contentPaths.clear();
            answerPaths.clear();
            if (draft.contentImages != null) contentPaths.addAll(draft.contentImages);
            if (draft.answerImages != null) answerPaths.addAll(draft.answerImages);
        } catch (Exception e) {
            Log.w(TAG, "parse draft failed", e);
            return false;
        }
        retainCurrent();
        return !etContent.getText().toString().trim().isEmpty()
                || !etAnswer.getText().toString().trim().isEmpty()
                || !contentPaths.isEmpty() || !answerPaths.isEmpty();
    }

    /** 清除草稿文件并解除草稿图保留登记。 */
    private void clearDraft() {
        File f = draftFile();
        if (f.exists()) f.delete();
        QuestionStorage.clearDraftRetained();
    }

    private static class Draft {
        String content;
        String answer;
        List<String> contentImages;
        List<String> answerImages;
    }

    @Override
    protected void onPause() {
        super.onPause();
        QuestionStorage.flush(this);   // 退出页面前把新增/修改的题目写完
        saveDraft();                   // 兜底落一次草稿
    }

    @Override
    protected void onStop() {
        super.onStop();
        // 旋转重建：先把看图与菜单收干净，别让 ImageLoader 的静态字段攥着这个即将销毁的页面
        if (isChangingConfigurations()) ImageLoader.dismissTransientUi();
    }

    @Override
    protected void onDestroy() {
        // 真的退出页面（不是旋转重建）：拼接任务没人接手，产物作废，别留孤儿图
        if (isFinishing()) {
            if (stitchHolder != null) stitchHolder.abandon();
            // 编辑态也会登记保留集，页面结束后要解除，否则会一直挡住删图与孤儿清理
            QuestionStorage.clearDraftRetained();
        }
        super.onDestroy();
    }

    private void save(boolean andContinue) {
        String content = etContent.getText().toString().trim();
        String answer = etAnswer.getText().toString().trim();

        // 校验：题干/答案文本与两组图片中，任意一项非空即可；全空拦截
        if (content.isEmpty() && answer.isEmpty()
                && contentPaths.isEmpty() && answerPaths.isEmpty()) {
            Toast.makeText(this, "请至少填写题目或答案，或添加一张图片", Toast.LENGTH_SHORT).show();
            return;
        }

        // 本次被移除的图片：保存成功后清理未被其他题目引用的私有文件
        List<String> removed = new ArrayList<>();
        for (String p : initContentImgs) {
            if (!contentPaths.contains(p)) removed.add(p);
        }
        for (String p : initAnswerImgs) {
            if (!answerPaths.contains(p)) removed.add(p);
        }

        if (editQuestion != null) {
            editQuestion.content = content;
            editQuestion.answer = answer;
            editQuestion.contentImages.clear();
            editQuestion.contentImages.addAll(contentPaths);
            editQuestion.answerImages.clear();
            editQuestion.answerImages.addAll(answerPaths);

            QuestionStorage.update(this);
            // 题目引用已刷新，再落定上一笔：拼图此时在引用里，删不掉；被摘掉的原图才释放
            commitPending();
            for (String p : removed) QuestionStorage.deletePrivateImageIfUnused(this, p);
            clearDraft();
            Toast.makeText(this, "修改已保存", Toast.LENGTH_SHORT).show();
            if (andContinue) {
                resetForm();
            } else {
                finish();
            }
            return;
        }

        Question q = new Question(content, answer);
        q.contentImages.addAll(contentPaths);
        q.answerImages.addAll(answerPaths);
        QuestionStorage.save(this, q);
        // 新题已入库，落定上一笔时拼图受题目引用保护；随后清掉草稿与保留登记
        commitPending();
        for (String p : removed) QuestionStorage.deletePrivateImageIfUnused(this, p);
        clearDraft();
        Toast.makeText(this, "题目已保存", Toast.LENGTH_SHORT).show();
        if (andContinue) {
            resetForm();
        } else {
            savedFinishing = true;
            finish();
        }
    }

    /** 保存并继续：清空表单留在本页，准备录入下一题 */
    private void resetForm() {
        etContent.setText("");
        etAnswer.setText("");
        contentPaths.clear();
        answerPaths.clear();
        selectGroup = -1;
        selectedPaths.clear();
        adapterContent.notifyDataSetChanged();
        adapterAnswer.notifyDataSetChanged();
        snapshotBaseline();
        refreshCounts();
        clearDraft();
    }

    /** 返回统一从 OnBackPressedDispatcher 进来，手势与按钮走同一条链 */
    private void bindBackPressed() {
        backCallback = new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                handleBack();
            }
        };
        getOnBackPressedDispatcher().addCallback(this, backCallback);
    }

    private void handleBack() {
        // 拼接没完先挡住返回，避免半路退出留下没人认领的拼图
        if (stitching) {
            Toast.makeText(this, "正在拼接，请稍候", Toast.LENGTH_SHORT).show();
            return;
        }
        // 多选态优先退出多选，避免误触返回时把整页草稿当成未保存改动
        if (selectGroup >= 0) {
            exitSelectMode();
            return;
        }
        if (isDirty()) {
            showDiscardConfirm();
            return;
        }
        // 真正离开页面，这一笔写操作落定；关掉自己再派发一次，交还系统默认的收尾
        commitPending();
        if (backCallback != null) backCallback.setEnabled(false);
        getOnBackPressedDispatcher().onBackPressed();
    }

    private void showDiscardConfirm() {
        discardConfirmOpen = true;
        Dialog dialog = AppDialog.confirm(this, "放弃当前编辑", "内容尚未保存，确定放弃吗？", "放弃", true, () -> {
            discarding = true;
            commitPending();
            // 本次新选、未保存进题库的图片随草稿一并删除，避免残留孤儿文件；基线既有图不在此列
            List<String> unsaved = new ArrayList<>();
            for (String p : combinedPaths()) {
                if (!initContentImgs.contains(p) && !initAnswerImgs.contains(p)) unsaved.add(p);
            }
            clearDraft();
            for (String p : unsaved) {
                QuestionStorage.deletePrivateImageIfUnused(this, p);
            }
            finish();
        });
        dialog.setOnDismissListener(d -> discardConfirmOpen = false);
    }

    // ==================== 网格适配器 + 直接拖拽 ====================

    private ItemTouchHelper makeHelper(ThumbAdapter adapter) {
        ItemTouchHelper.Callback callback = new ItemTouchHelper.SimpleCallback(
                ItemTouchHelper.UP | ItemTouchHelper.DOWN
                        | ItemTouchHelper.LEFT | ItemTouchHelper.RIGHT, 0) {

            @Override
            public boolean onMove(RecyclerView recyclerView, RecyclerView.ViewHolder from, RecyclerView.ViewHolder to) {
                // 只有真的改了数据才回报成功：位置无效或原地不动一律 false。
                // 恒返回 true 时，框架会认为移动成功、照常播动画，并继续用已错位的位置回调，
                // 导致画面与数据进一步分叉。
                // 项目用 recyclerview 1.1.0，没有 getAbsoluteAdapterPosition；
                // 位置失效（-1）由 move 的越界检查兜住，不会改坏数据。
                return adapter.move(from.getAdapterPosition(), to.getAdapterPosition());
            }

            @Override
            public void onSelectedChanged(RecyclerView.ViewHolder holder, int actionState) {
                super.onSelectedChanged(holder, actionState);
                if (actionState == ItemTouchHelper.ACTION_STATE_DRAG && holder != null) {
                    // 拖拽中轻微放大 + 半透明，明确标出正在拖的是哪一张
                    holder.itemView.animate().scaleX(1.03f).scaleY(1.03f)
                            .alpha(0.9f).setDuration(120).start();
                }
            }

            @Override
            public void clearView(RecyclerView recyclerView, RecyclerView.ViewHolder holder) {
                super.clearView(recyclerView, holder);
                holder.itemView.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(120).start();
                // 一次拖动结束才落草稿：编辑既有题时 saveDraft 内部直接返回，新增态只写一次
                saveDraft();
            }

            @Override
            public void onSwiped(RecyclerView.ViewHolder viewHolder, int direction) {
                // 不支持滑动删除
            }

            @Override
            public boolean isLongPressDragEnabled() {
                // 直接拖拽：关闭默认长按起拖，由触摸滑距判定后手动 startDrag
                return false;
            }
        };
        return new ItemTouchHelper(callback);
    }

    private final class ThumbAdapter extends RecyclerView.Adapter<ThumbAdapter.VH> {
        private final int group;
        private final List<String> paths;

        ThumbAdapter(int group, List<String> paths) {
            this.group = group;
            this.paths = paths;
        }

        @Override
        public VH onCreateViewHolder(android.view.ViewGroup parent, int viewType) {
            View root = getLayoutInflater().inflate(R.layout.item_add_thumb, parent, false);
            return new VH(root);
        }

        @Override
        public void onBindViewHolder(VH holder, int position) {
            String path = paths.get(position);
            holder.iv.setTag(path);
            ImageLoader.bindEditThumb(AddQuestionActivity.this, holder.iv, path, 300);

            boolean selecting = isSelecting(group);
            boolean checked = selecting && selectedPaths.contains(path);
            holder.check.setVisibility(selecting ? View.VISIBLE : View.GONE);
            if (selecting) {
                holder.check.setBackgroundResource(checked
                        ? R.drawable.bg_select_circle_on
                        : R.drawable.bg_select_circle_off);
                // 圈里显示勾选序号（1~9），与拼接顺序同源；未选中留空
                holder.check.setText(checked
                        ? String.valueOf(selectedPaths.indexOf(path) + 1)
                        : "");
            } else {
                holder.check.setText("");
            }
            // 刚拼出来的那张短暂描边，1.2 秒后恢复
            if (path.equals(highlightPath)) {
                if (highlightFg == null) {
                    highlightFg = getDrawable(R.drawable.bg_thumb_highlight);
                }
                holder.iv.setForeground(highlightFg);
            } else {
                holder.iv.setForeground(null);
            }

            holder.itemView.setOnClickListener(v -> {
                int idx = holder.getAdapterPosition();
                if (idx < 0) return;
                if (isSelecting(group)) {
                    toggleSelected(paths.get(idx));
                    return;
                }
                openPreview(group, idx, paths, null, false);
            });
            holder.itemView.setOnLongClickListener(v -> {
                // 多选态不弹单图菜单，长按不打断勾选
                if (isSelecting(group)) return true;
                int idx = holder.getAdapterPosition();
                if (idx < 0) return true;
                String target = paths.get(idx);
                inlineMenuPath = target;
                inlineMenuGroup = group;
                ImageLoader.showImageMenu(AddQuestionActivity.this, target,
                        p -> confirmDelete(group, p), p -> openEditor(group, p),
                        p -> enterSelectMode(group, p));
                return true;
            });
            attachDirectDrag(holder);
        }

        @Override
        public int getItemCount() {
            return paths.size();
        }

        /**
         * 把 from 处的图片取出、插入到 to 位置，其余图片顺移一位。
         * 顺序口径抽在 ImageOrderUtil，与 notifyItemMoved 的“插入式移动”语义保持一致：
         * 跨格拖动时画面里看到的顺移，数据里也会同样顺移。
         * 草稿不在这里写——一次拖动会连续回调多次，挪到松手（clearView）时落一次。
         *
         * @return 数据是否真的发生变化（供 onMove 如实回报）
         */
        boolean move(int from, int to) {
            if (!ImageOrderUtil.move(paths, from, to)) return false;
            notifyItemMoved(from, to);
            return true;
        }

        private void attachDirectDrag(VH holder) {
            final float slop = ViewConfiguration.get(AddQuestionActivity.this).getScaledTouchSlop();
            final float[] down = new float[2];
            final boolean[] started = {false};
            holder.itemView.setOnTouchListener((v, ev) -> {
                switch (ev.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        down[0] = ev.getX();
                        down[1] = ev.getY();
                        started[0] = false;
                        break;
                    case MotionEvent.ACTION_MOVE:
                        if (!isSelecting(group) && !started[0]
                                && Math.hypot(ev.getX() - down[0], ev.getY() - down[1]) > slop) {
                            started[0] = true;
                            ItemTouchHelper helper = group == GROUP_CONTENT ? helperContent : helperAnswer;
                            if (helper != null) helper.startDrag(holder);
                        }
                        break;
                    default:
                        break;
                }
                return false;
            });
        }

        final class VH extends RecyclerView.ViewHolder {
            final ImageView iv;
            final TextView check;

            VH(View root) {
                super(root);
                iv = root.findViewById(R.id.thumb);
                check = root.findViewById(R.id.thumb_check);
            }
        }
    }
}
