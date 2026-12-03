package cc.huoyan.sample.ui;

import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.TextView;

import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import cc.huoyan.sample.R;
import cc.huoyan.sample.SampleApplication;
import cc.huoyan.sample.data.SampleStore;
import cc.huoyan.sample.device.camera.CameraController;
import cc.huoyan.sample.device.camera.CameraFrame;
import cc.huoyan.sample.device.camera.MaterialSampleCrop;
import cc.huoyan.sample.device.camera.RecognizeAreaCrop;
import cc.huoyan.sample.sdk.SampleSdk;
import cc.huoyan.sdk.client.HuoyanSdkClient;
import cc.huoyan.sdk.client.model.BaseResult;
import cc.huoyan.sdk.client.model.ItemClazzImage;
import cc.huoyan.sdk.client.model.ItemClazzImagePage;

import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 菜品学习与样本管理；交互与收菜 App 的学习管理一致：预览检测框、按页加载样本、删除单张、遗忘整类。
 */
public final class LearningActivity extends ScreenActivity {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService reader = Executors.newSingleThreadExecutor();
    private PreviewSession session;
    private LearningBoundsView bounds;
    private LearningPictureAdapter adapter;
    private final List<ItemClazzImage> images = new ArrayList<>();
    private long queryEpoch, nextDetectAt;
    private volatile long cameraEpoch;
    private volatile boolean resumed;
    private boolean loading, failed, detecting, dishReady, needsImages;
    private int page, pages, failedPage;
    private String name = "", clazz = "";
    private String imagesConnection;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!resumed) return;
            refreshImagesConnection();
            if (needsImages) loadImages(true);
            detectPreview();
            main.postDelayed(this, 800);
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.sample_learn_page);
        if (state != null) {
            name = state.getString("name", "");
            clazz = state.getString("clazz", "");
        } else {
            name = getIntent().getStringExtra("dish") == null ? "" : getIntent().getStringExtra("dish");
            clazz = getIntent().getStringExtra("clazz") == null ? "" : getIntent().getStringExtra("clazz");
        }

        android.view.View preview = findViewById(R.id.imageView);
        session = new PreviewSession((cc.huoyan.sample.device.camera.AutoFitTextureView) preview);
        bounds = findViewById(R.id.drawView);
        RecyclerView list = findViewById(R.id.picRecycler);
        GridLayoutManager grid = new GridLayoutManager(this, 3);
        list.setLayoutManager(grid);
        list.setItemAnimator(null);
        adapter = new LearningPictureAdapter(this::removeImage);
        imagesConnection = SampleApplication.getInstance().sdk.connectionKey();
        if (state != null && imagesConnection.equals(state.getString("imagesConnection")))
            adapter.restoreCaptured(state.getLongArray("captured"));
        list.setAdapter(adapter);
        list.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(RecyclerView view, int dx, int dy) {
                if (dy > 0 && grid.findLastVisibleItemPosition() >= adapter.getItemCount() - grid.getSpanCount())
                    loadImages(false);
            }
        });

        findViewById(R.id.quit).setOnClickListener(v -> onBackPressed());
        findViewById(R.id.learningSwitchGoods).setOnClickListener(v -> switchDish());
        findViewById(R.id.capture).setOnClickListener(v -> capture());
        findViewById(R.id.clearStudy).setOnClickListener(v -> forget());
        findViewById(R.id.learningMoreImages).setOnClickListener(v -> loadImages(false));
        findViewById(R.id.learningEmptyRetry).setOnClickListener(v -> {
            if (!loading) loadImages(true);
        });
        getSupportFragmentManager().setFragmentResultListener("learningDish", this, (key, result) -> {
            String picked = result.getString("id");
            if (picked == null) return;
            name = picked;
            // 手动切菜按选中的名称查档案，不能让上一道菜的分类先匹配成功。
            clazz = "";
            dishReady = false;
            invalidateQuery();
            applyByName();
        });

        if (clazz.isEmpty() && name.isEmpty()) {
            // 未指定菜品时自动选择第一个已建档菜品
            task(getString(R.string.sample_ui_learning_read_dish), () -> {
                List<SampleStore.Entry> rows = SampleApplication.getInstance().store.catalog("dish", "");
                return rows.isEmpty() ? null : rows.get(0);
            }, row -> {
                if (row == null) {
                    error(getString(R.string.sample_ui_learning_add_dish));
                    return;
                }
                apply(row);
            });
        } else {
            applyByName();
        }
    }

    private void applyByName() {
        String selectedName = name, selectedClazz = clazz;
        task(getString(R.string.sample_ui_learning_read_dish), () -> {
            for (SampleStore.Entry row : SampleApplication.getInstance().store.catalog("dish", ""))
                if (selectedClazz.isEmpty() ? selectedName.equals(row.name) : selectedClazz.equals(row.clazz))
                    return row;
            return null;
        }, row -> {
            if (row != null) apply(row);
            else error(getString(R.string.sample_ui_learning_dish_missing));
        });
    }

    private void apply(SampleStore.Entry row) {
        name = row.name;
        clazz = row.clazz;
        dishReady = true;
        ((TextView) findViewById(R.id.selectedGoodsName)).setText(getString(R.string.sample_ui_learning_current_dish, name));
        resetImages();
        if (resumed) startCamera();
        // 资料查询回调已解除 busy，此时才能读取该菜品的已有样本。
        loadImages(true);
    }

    private void resetImages() {
        images.clear();
        page = 0;
        pages = 0;
        failedPage = 1;
        failed = false;
        loading = false;
        needsImages = true;
        queryEpoch++;
        adapter.replace(images);
        updateImages();
    }

    private void refreshImagesConnection() {
        String connection = SampleApplication.getInstance().sdk.connectionKey();
        if (connection.equals(imagesConnection)) return;
        imagesConnection = connection;
        // 相同 UID/图片地址在另一底库可能代表不同图片，连同旧下载和缓存一起更换。
        LearningPictureAdapter previous = adapter;
        adapter = new LearningPictureAdapter(this::removeImage);
        ((RecyclerView) findViewById(R.id.picRecycler)).setAdapter(adapter);
        previous.close();
        resetImages();
    }

    private void switchDish() {
        if (busy) return;
        task(getString(R.string.sample_ui_learning_read_list), () -> {
            List<SampleStore.Entry> rows = SampleApplication.getInstance().store.catalog("dish", "");
            String[] labels = new String[rows.size()];
            for (int i = 0; i < rows.size(); i++) labels[i] = rows.get(i).name;
            return labels;
        }, labels -> {
            if (labels.length == 0) {
                error(getString(R.string.sample_ui_learning_add_dish));
                return;
            }
            ChoiceDialog.create(getString(R.string.sample_ui_learning_switch_dish), "learningDish", labels, labels)
                    .show(getSupportFragmentManager(), "learnDish");
        });
    }

    private void loadImages(boolean reset) {
        refreshImagesConnection();
        if (loading || busy || !dishReady || clazz == null || clazz.isEmpty()) return;
        if (!reset && page >= pages && !failed) return;
        // 刷新第一页失败后仍重试第一页；下一页失败时保留已显示的样本和页码。
        int requested = reset ? 1 : failed ? failedPage : page + 1;
        String selected = clazz;
        String connection = imagesConnection;
        long token = ++queryEpoch;
        loading = true;
        needsImages = false;
        failed = false;
        updateImages();
        reader.execute(() -> {
            ItemClazzImagePage result = null;
            Exception failure = null;
            try {
                if (!connection.equals(SampleApplication.getInstance().sdk.connectionKey()))
                    throw new IllegalStateException(getString(R.string.sample_ui_learning_connection_changed));
                result = SampleApplication.getInstance().sdk.listImages(selected, requested, 24);
            } catch (Exception e) {
                failure = e;
            }
            ItemClazzImagePage value = result;
            Exception error = failure;
            main.post(() -> {
                if (token != queryEpoch || isDestroyed() || isFinishing()) return;
                if (!connection.equals(SampleApplication.getInstance().sdk.connectionKey())) {
                    refreshImagesConnection();
                    return;
                }
                loading = false;
                failed = error != null || value == null;
                if (failed) failedPage = requested;
                if (value != null) {
                    if (requested == 1) images.clear();
                    Set<Long> ids = new HashSet<>();
                    for (ItemClazzImage image : images) ids.add(image.getUid());
                    if (value.getItems() != null)
                        for (ItemClazzImage image : value.getItems())
                            if (ids.add(image.getUid())) images.add(image);
                    page = value.getCurrent();
                    pages = value.getPages();
                    adapter.replace(images);
                }
                updateImages();
            });
        });
    }

    private void updateImages() {
        findViewById(R.id.learningEmpty).setVisibility(images.isEmpty() ? View.VISIBLE : View.GONE);
        findViewById(R.id.learningEmptyIcon).setVisibility(loading ? View.GONE : View.VISIBLE);
        ((TextView) findViewById(R.id.learningEmptyText)).setText(loading ? R.string.sample_ui_learning_loading
                : failed ? R.string.sample_ui_learning_failed : R.string.sample_ui_learning_empty);
        TextView description = findViewById(R.id.learningEmptyDescription);
        description.setVisibility(loading ? View.GONE : View.VISIBLE);
        description.setText(failed ? R.string.sample_ui_learning_retry_hint : R.string.sample_ui_learning_capture_hint);
        findViewById(R.id.learningEmptyRetry).setVisibility(failed && !loading ? View.VISIBLE : View.GONE);
        TextView more = findViewById(R.id.learningMoreImages);
        more.setVisibility(!images.isEmpty() && (page < pages || failed) ? View.VISIBLE : View.GONE);
        more.setText(loading ? R.string.learning_loading_more : failed ? R.string.learning_more_retry : R.string.learning_load_more);
        more.setEnabled(!loading && !busy);
    }

    private void invalidateQuery() {
        queryEpoch++;
        loading = false;
        if (bounds != null) bounds.show(Collections.emptyList(), findViewById(R.id.imageView));
    }

    private void capture() {
        if (busy || clazz.isEmpty()) return;
        final CameraFrame frame;
        try {
            frame = session.snapshot();
        } catch (Exception e) {
            error(getString(R.string.sample_learning_crop_frame_missing));
            return;
        }
        invalidateQuery();
        String selected = clazz;
        String connection = SampleApplication.getInstance().sdk.connectionKey();
        long epoch = cameraEpoch;
        // 点击时只冻结帧，检测、裁图和 JPEG 编码都在后台完成；预览不需要重新打开。
        task(getString(R.string.sample_learning_crop_capture), () -> learnSamples(frame, selected, connection, epoch), result -> {
            for (long uid : result.uids) adapter.markCaptured(uid);
            if (result.failure == null)
                success(getString(R.string.sample_learning_crop_success, result.uids.size()));
            else
                error(getString(R.string.sample_learning_crop_stopped, result.uids.size(), result.total));
            loadImages(true);
        });
    }

    private LearningBatch learnSamples(CameraFrame frame, String selected, String connection, long epoch) throws Exception {
        requireCaptureSession(frame, connection, epoch);
        android.graphics.Bitmap full = PreviewSession.decode(frame);
        android.graphics.Bitmap source = null;
        try {
            // 与物料预览及收菜学习一致：先取识别区域，再按同帧检测回执逐框裁小图。
            source = RecognizeAreaCrop.crop(full);
            List<float[]> detected = SampleApplication.getInstance().sdk.detect(source);
            if (detected.isEmpty())
                throw new IllegalStateException(getString(R.string.sample_learning_crop_no_material));
            LearningBatch result = new LearningBatch(detected.size());
            for (float[] box : detected) {
                try {
                    requireCaptureSession(frame, connection, epoch);
                    byte[] sample = MaterialSampleCrop.jpeg(source, box);
                    requireCaptureSession(frame, connection, epoch);
                    result.uids.add(SampleApplication.getInstance().sdk.learn(sample, selected, connection));
                } catch (Exception failure) {
                    // 保留已确认的 UID；失败或结果未知后停止，禁止自动重放本张及后续写入。
                    result.failure = failure;
                    break;
                }
            }
            return result;
        } finally {
            if (source != null && source != full) source.recycle();
            full.recycle();
        }
    }

    private void requireCaptureSession(CameraFrame frame, String connection, long epoch) {
        if (!resumed || cameraEpoch != epoch || isDestroyed() || isFinishing()
                || !CameraController.getInstance().isCurrent(frame)
                || !connection.equals(SampleApplication.getInstance().sdk.connectionKey()))
            throw new IllegalStateException(getString(R.string.sample_learning_crop_session_changed));
    }

    private static final class LearningBatch {
        final List<Long> uids = new ArrayList<>();
        final int total;
        Exception failure;

        LearningBatch(int total) {
            this.total = total;
        }
    }

    private void removeImage(long uid) {
        if (busy) return;
        String connection = imagesConnection, selected = clazz;
        SampleSdk sdk = SampleApplication.getInstance().sdk;
        confirm(getString(R.string.sample_ui_learning_delete), getString(R.string.sample_ui_learning_delete_confirm), () -> {
            if (!confirmWriteConnection(sdk, connection, selected)) return;
            invalidateQuery();
            long token = queryEpoch;
            task(getString(R.string.sample_ui_learning_delete), () -> writeSamples(sdk, connection, client -> client.forgetSample(uid)), failure -> {
                if (!acceptWriteResult(sdk, connection, selected, token)) return;
                if (failure != null) {
                    onTaskFailure(failure);
                    return;
                }
                images.removeIf(image -> image.getUid() == uid);
                adapter.replace(images);
                updateImages();
                success(getString(R.string.sample_ui_learning_deleted));
                loadImages(true);
            });
        });
    }

    private void forget() {
        if (busy || clazz.isEmpty()) return;
        String selected = clazz, connection = imagesConnection;
        SampleSdk sdk = SampleApplication.getInstance().sdk;
        confirm(getString(R.string.sample_ui_learning_forget), getString(R.string.sample_ui_learning_forget_confirm, name), () -> {
            if (!confirmWriteConnection(sdk, connection, selected)) return;
            invalidateQuery();
            long token = queryEpoch;
            task(getString(R.string.sample_ui_learning_forgetting), () -> writeSamples(sdk, connection, client -> client.forgetClass(selected)), failure -> {
                if (!acceptWriteResult(sdk, connection, selected, token)) return;
                if (failure != null) {
                    onTaskFailure(failure);
                    return;
                }
                images.clear();
                page = pages = 0;
                adapter.clearCaptured();
                adapter.replace(images);
                updateImages();
                success(getString(R.string.sample_ui_learning_forgotten));
                loadImages(true);
            });
        });
    }

    private Exception writeSamples(SampleSdk sdk, String connection,
                                   java.util.function.Function<HuoyanSdkClient, BaseResult> operation) {
        try {
            requireWriteSuccess(operation.apply(sampleWriteClient(sdk, connection)));
            return null;
        } catch (Exception failure) {
            // 错误也由原连接的回执门禁处理，不能把旧底库异常提示到新的学习会话。
            return failure;
        }
    }

    private boolean confirmWriteConnection(SampleSdk sdk, String connection, String selected) {
        if (resumed && selected.equals(clazz) && sdk == SampleApplication.getInstance().sdk
                && connection.equals(imagesConnection) && connection.equals(sdk.connectionKey()))
            return true;
        refreshImagesConnection();
        loadImages(true);
        error(getString(R.string.sample_ui_learning_context_changed));
        return false;
    }

    /**
     * 后台固定客户端后再检查连接，后续写入不能经动态入口转发给另一个底库。
     */
    private HuoyanSdkClient sampleWriteClient(SampleSdk sdk, String connection) throws Exception {
        requireWriteConnection(sdk, connection);
        HuoyanSdkClient client = sdk.model();
        requireWriteConnection(sdk, connection);
        return client;
    }

    private void requireWriteConnection(SampleSdk sdk, String connection) {
        if (!resumed || isDestroyed() || isFinishing() || sdk != SampleApplication.getInstance().sdk
                || !connection.equals(sdk.connectionKey()))
            throw new IllegalStateException(getString(R.string.sample_ui_learning_delete_connection_changed));
    }

    private void requireWriteSuccess(BaseResult result) throws java.io.IOException {
        if (result == null || result.getCode() != 0)
            throw new java.io.IOException(result == null ? getString(R.string.sample_ui_learning_delete_no_reply) : result.getReason());
    }

    private boolean acceptWriteResult(SampleSdk sdk, String connection, String selected, long token) {
        if (token == queryEpoch && selected.equals(clazz) && sdk == SampleApplication.getInstance().sdk
                && connection.equals(imagesConnection) && connection.equals(sdk.connectionKey()))
            return true;
        // 旧底库的写回执只触发当前底库的只读刷新，不能删除新列表中的同 UID 或清空它。
        refreshImagesConnection();
        loadImages(true);
        return false;
    }

    private void detectPreview() {
        if (busy || loading || detecting || !session.fresh()) return;
        if (android.os.SystemClock.elapsedRealtime() < nextDetectAt) return;
        final CameraFrame frame;
        try {
            frame = session.snapshot();
        } catch (Exception e) {
            return;
        }
        detecting = true;
        long token = queryEpoch, epoch = cameraEpoch, requestedAt = android.os.SystemClock.elapsedRealtime();
        String connection = SampleApplication.getInstance().sdk.connectionKey();
        final int frameWidth = frame.getWidth(), frameHeight = frame.getHeight();
        reader.execute(() -> {
            android.graphics.Bitmap full = null, area = null;
            List<float[]> mapped = new ArrayList<>();
            boolean failure = false;
            try {
                full = PreviewSession.decode(frame);
                area = RecognizeAreaCrop.crop(full);
                android.graphics.Rect crop = area == full
                        ? new android.graphics.Rect(0, 0, frameWidth, frameHeight)
                        : RecognizeAreaCrop.areaFor(frameWidth, frameHeight);
                // 预览沿用物料识别区域，回执坐标再映射到完整画面。
                float width = Math.max(1, crop.width()), height = Math.max(1, crop.height());
                for (float[] box : SampleApplication.getInstance().sdk.detect(area)) {
                    if (!validBox(box)) continue;
                    mapped.add(new float[]{
                            (crop.left + box[0] * width) / frameWidth,
                            (crop.top + box[1] * height) / frameHeight,
                            box[2] * width / frameWidth,
                            box[3] * height / frameHeight});
                }
            } catch (Exception e) {
                failure = true;
                android.util.Log.w("SampleDetect", "预览检测失败", e);
            } finally {
                if (area != null && area != full) area.recycle();
                if (full != null) full.recycle();
            }
            boolean failedOnce = failure;
            main.post(() -> {
                detecting = false;
                if (!resumed || busy || token != queryEpoch || epoch != cameraEpoch
                        || !CameraController.getInstance().isCurrent(frame)
                        || !connection.equals(SampleApplication.getInstance().sdk.connectionKey()))
                    return;
                nextDetectAt = android.os.SystemClock.elapsedRealtime() + (failedOnce ? 5000 : 0);
                android.view.View preview = findViewById(R.id.imageView);
                if (failedOnce || android.os.SystemClock.elapsedRealtime() - requestedAt > 1500) {
                    bounds.show(Collections.emptyList(), preview, contentRect(preview, frameWidth, frameHeight));
                } else {
                    bounds.show(mapped, preview, contentRect(preview, frameWidth, frameHeight));
                }
            });
        });
    }

    private static boolean validBox(float[] box) {
        if (box == null || box.length != 4 || box[2] <= 0 || box[3] <= 0) return false;
        for (float value : box) if (!Float.isFinite(value)) return false;
        return true;
    }

    /**
     * 画面在预览控件内的实际矩形：等比居中（fitInside），用于消除黑边偏移。
     */
    private android.graphics.RectF contentRect(android.view.View preview, int frameWidth, int frameHeight) {
        float viewWidth = preview.getWidth();
        float viewHeight = preview.getHeight();
        if (viewWidth <= 0 || viewHeight <= 0 || frameWidth <= 0 || frameHeight <= 0)
            return new android.graphics.RectF(0, 0, viewWidth, viewHeight);
        float frameAspect = frameWidth / (float) frameHeight;
        float viewAspect = viewWidth / viewHeight;
        float width, height;
        if (frameAspect > viewAspect) {
            width = viewWidth;
            height = viewWidth / frameAspect;
        } else {
            height = viewHeight;
            width = viewHeight * frameAspect;
        }
        return new android.graphics.RectF((viewWidth - width) / 2f, (viewHeight - height) / 2f,
                (viewWidth + width) / 2f, (viewHeight + height) / 2f);
    }

    private void startCamera() {
        if (!resumed) return;
        cameraEpoch++;
        try {
            session.start();
        } catch (Exception e) {
            error(e.getMessage());
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, 71);
        } else {
            startCamera();
        }
        main.post(tick);
    }

    @Override
    public void onRequestPermissionsResult(int request, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(request, permissions, grants);
        if (request == 71 && grants.length > 0 && grants[0] == PackageManager.PERMISSION_GRANTED)
            startCamera();
    }

    @Override
    protected void onPause() {
        resumed = false;
        cameraEpoch++;
        main.removeCallbacks(tick);
        if (bounds != null) bounds.show(Collections.emptyList(), findViewById(R.id.imageView));
        session.stop();
        super.onPause();
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        state.putString("name", name);
        state.putString("clazz", clazz);
        state.putLongArray("captured", adapter.capturedIds());
        state.putString("imagesConnection", imagesConnection);
        super.onSaveInstanceState(state);
    }

    @Override
    protected void onTaskFailure(Exception failure) {
        super.onTaskFailure(failure);
        if (dishReady) loadImages(true);
    }

    @Override
    protected void onDestroy() {
        queryEpoch++;
        main.removeCallbacksAndMessages(null);
        reader.shutdownNow();
        adapter.close();
        super.onDestroy();
    }
}
