package cc.huoyan.sample.ui;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.os.*;
import android.view.View;
import android.widget.TextView;
import android.widget.ImageView;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.Calendar;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import cc.huoyan.sample.R;
import cc.huoyan.sample.SampleApplication;
import cc.huoyan.sample.common.AppText;
import cc.huoyan.sample.data.SPManager;
import cc.huoyan.sample.data.RecognitionSettings;
import cc.huoyan.sample.data.SampleStore;
import cc.huoyan.sample.data.SampleFaceProofStore;
import cc.huoyan.sample.device.camera.*;
import cc.huoyan.sample.device.scale.*;
import cc.huoyan.sample.domain.SampleRecord;
import cc.huoyan.sample.domain.SampleOperatorSession;
import cc.huoyan.sample.domain.SampleStaff;
import cc.huoyan.sample.domain.MealPeriod;
import cc.huoyan.sample.domain.SampleRecognitionCycle;
import cc.huoyan.sample.sdk.SampleSdk;
import cc.huoyan.sdk.client.model.RecognitionItem;
import cc.huoyan.sdk.client.model.RecognizeResult;

/**
 * 留样登记：秤上有重量才自动识别，识别出菜品后暂停并画框；确认后保存并打印标签。
 */
public final class MainActivity extends ScreenActivity {
    private static final String[] MEALS = {"早餐", "午餐", "晚餐", "加餐"};
    private static final int IDENTIFY_OPERATOR = 74;
    private static final String PROCESS_ID = UUID.randomUUID().toString();
    private final CameraController camera = CameraController.getInstance();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final String listener = "sample-" + UUID.randomUUID();
    private final SPManager prefs = SPManager.getInstance();
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private AutoFitTextureView preview;
    private ImageView frozenImage;
    private LearningBoundsView boxes;
    private ReceiptScale scale;
    private volatile CameraFrame latest;
    private volatile long frameAt;
    private volatile boolean recognizing;
    private ScaleReading reading;
    private boolean stable, resumed;
    private int generation;
    private SampleOperatorSession operatorSession;
    private SampleOperatorSession pendingOperator;
    private String operatorProofOwner = UUID.randomUUID().toString().replace("-", "");
    private int operatorReceiptRevision;
    private int operatorAttempt;
    private boolean awaitingOperator, operatorPrompted, openingOperator, faceWasEnabled;
    private boolean manualOperatorOverride;
    private long lastSaveClickAt;
    private int faceSettingsRevision;
    private int operatorLaunchRevision;
    private long dishSelectionRevision, stallSelectionRevision, selectedDishId;
    private boolean loadingDishSelection, applyDishStall;
    private String recognizedClass = "";
    private String recognizedName = "";
    private String stallText = "", mealText = "", chefText = "", operatorText = "", dishText = "";
    private SampleRecognitionCycle cycle = new SampleRecognitionCycle(RecognitionSettings.sampleConfirmations());
    private PendingRecognition pending;
    private boolean manualDish;
    private BigDecimal completedWeight;
    private String scaleFailure = "";
    /**
     * 页面重建沿用原标记；实际重量与候选是否可用由 cycle 统一判断。
     */
    private boolean armed = true;
    private boolean waitingForRemoval;
    /**
     * 识别阶段文案，显示在视频下方，与确认区的菜品选择分开。
     */
    private String phaseText = "";
    /**
     * 固定状态提示（如检测到多个菜品）：新一轮后台识别发起时不覆盖，避免提示来回跳动。
     */
    private boolean stickyPhase;
    /**
     * 内嵌留样人脸核验步骤控制器（替代原弹窗式人脸核验）。
     */
    private InlineFaceGate inlineFaceGate;

    private final Runnable freshness = new Runnable() {
        @Override
        public void run() {
            if (!resumed) return;
            if (faceEnabled() && operatorSession != null
                    && !operatorSession.touch(SystemClock.elapsedRealtime(), SampleApplication.getInstance().sdk.connectionKey())) {
                clearOperatorSession();
                error(getString(R.string.sample_operator_expired));
                render();
            }
            autoRecognize();
            renderWeight();
            main.postDelayed(this, 600);
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.sample_main);
        ((TextView) findViewById(R.id.navTitle)).setText(R.string.sample_ui_entry_title);
        findViewById(R.id.navBack).setOnClickListener(v -> onBackPressed());
        preview = findViewById(R.id.samplePreview);
        frozenImage = findViewById(R.id.sampleFrozenImage);
        // 取景始终完整等比显示，给下方提示和重量保留独立空间。
        preview.setFitInside(true);
        findViewById(R.id.previewViewport).addOnLayoutChangeListener((view, l, t, r, b, ol, ot, or, ob) -> {
            CameraFrame frame = latest;
            if (frame != null) fitPreview(frame.getWidth(), frame.getHeight());
        });
        boxes = findViewById(R.id.recognizeBoxes);
        mealText = state == null ? MealPeriod.atHour(Calendar.getInstance().get(Calendar.HOUR_OF_DAY))
                : state.getString("mealText", MealPeriod.atHour(Calendar.getInstance().get(Calendar.HOUR_OF_DAY)));
        findViewById(R.id.previewCard).setOnClickListener(v -> ensureCamera());
        findViewById(R.id.saveSample).setOnClickListener(v -> save());
        findViewById(R.id.reRecognize).setOnClickListener(v -> retryRecognize());
        findViewById(R.id.scaleTare).setOnClickListener(v -> sendScaleCommand(true));
        findViewById(R.id.scaleZero).setOnClickListener(v -> sendScaleCommand(false));
        findViewById(R.id.dishRow).setOnClickListener(v -> pickDish());
        findViewById(R.id.stallRow).setOnClickListener(v -> pickCatalog("stall", getString(R.string.sample_entry_stall), "pickstall"));
        findViewById(R.id.mealRow).setOnClickListener(v -> pickMeal());
        findViewById(R.id.chefRow).setOnClickListener(v -> pickCatalog("staff", getString(R.string.sample_entry_chef), "pickstaffChef"));
        // 已经进入识别菜品流程后，点击留样人直接弹窗手动选择，不再退回上一步重新刷脸。
        findViewById(R.id.operatorRow).setOnClickListener(v ->
                pickCatalog("staff", getString(R.string.sample_entry_operator), "pickInlineOperator"));
        inlineFaceGate = new InlineFaceGate(this, findViewById(R.id.inlineFaceGate), new InlineFaceGate.Listener() {
            @Override
            public void onOperatorVerified(SampleStaff staff, long verifiedAt, String connectionKey,
                                           SampleFaceProofStore.Proof proof) {
                onInlineOperatorVerified(staff, verifiedAt, connectionKey, proof);
            }

            @Override
            public void onManualPickRequested() {
                pickCatalog("staff", getString(R.string.sample_entry_operator), "pickInlineOperator");
            }
        });
        getSupportFragmentManager().setFragmentResultListener("inlineFaceCamera", this, (key, result) ->
                inlineFaceGate.applyCameraChoice(result.getString("id", "")));
        getSupportFragmentManager().setFragmentResultListener("inlineFaceCameraDismiss", this, (key, result) ->
                inlineFaceGate.onCameraDialogDismissed());
        getSupportFragmentManager().setFragmentResultListener("pickInlineOperator", this, (key, result) -> {
            String picked = result.getString("id", "").trim();
            if (picked.isEmpty()) return;
            boolean fromFaceGate = inlineFaceGate.isActive();
            clearOperatorSession();
            operatorText = picked;
            manualOperatorOverride = true;
            awaitingOperator = false;
            if (fromFaceGate) {
                showWorkstation();
                render();
                if (resumed && checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
                    startCamera();
            } else {
                renderOperator();
            }
        });
        listen();
        if (state == null && getIntent().hasExtra("dish")) {
            recognizedName = getIntent().getStringExtra("dish");
            dishText = recognizedName;
            recognizedClass = getIntent().getStringExtra("clazz");
        }
        if (state != null) {
            recognizedName = state.getString("recognizedName", "");
            recognizedClass = state.getString("recognizedClass", "");
            dishText = state.getString("dishText", dishText);
            armed = state.getBoolean("armed", dishText.isEmpty());
            waitingForRemoval = state.getBoolean("waitingForRemoval");
            manualDish = state.getBoolean("manualDish");
            String savedWeight = state.getString("completedWeight", "");
            if (!savedWeight.isEmpty()) completedWeight = new BigDecimal(savedWeight);
            operatorText = state.getString("manualOperator", "");
            manualOperatorOverride = state.getBoolean("manualOperatorOverride");
            chefText = state.getString("manualChef", "");
            stallText = state.getString("manualStall", "");
            selectedDishId = state.getLong("selectedDishId");
            awaitingOperator = state.getBoolean("awaitingOperator");
            operatorPrompted = state.getBoolean("operatorPrompted");
            operatorLaunchRevision = state.getInt("operatorLaunchRevision");
            String savedOwner = state.getString("operatorProofOwner", "");
            if (savedOwner.matches("[a-f0-9]{32}")) operatorProofOwner = savedOwner;
            if (PROCESS_ID.equals(state.getString("operatorProcess"))) {
                operatorSession = restoreOperator(state, "operator");
                pendingOperator = restoreOperator(state, "operatorPending");
                operatorReceiptRevision = state.getInt("operatorReceiptRevision");
            } else {
                operatorPrompted = false;
                awaitingOperator = false;
                discardSavedOperator(state, "operator");
                discardSavedOperator(state, "operatorPending");
            }
        }
        faceWasEnabled = faceEnabled();
        faceSettingsRevision = state == null ? prefs.getInt("sample_face_revision", 0) : state.getInt("faceSettingsRevision");
        // 首帧即决定展示人脸核验步骤还是留样工作台，避免进入页面时先闪一下再切换。
        if (faceWasEnabled && !operatorReady()) {
            findViewById(R.id.sampleWorkstation).setVisibility(View.GONE);
            findViewById(R.id.inlineFaceGate).setVisibility(View.VISIBLE);
            ((TextView) findViewById(R.id.navTitle)).setText(R.string.sample_inline_face_title);
        }
        render();
        SampleApplication.getInstance().sdkState.observe(this, status -> renderOperator());
        if (state != null && state.getBoolean("loadingDishSelection"))
            selectDish(dishText, state.getBoolean("applyDishStall"), selectedDishId);
        else if (state == null && !dishText.isEmpty()) selectDish(dishText);
        if (pendingOperator != null) {
            if (faceEnabled() && operatorReceiptRevision == prefs.getInt("sample_face_revision", 0))
                claimOperator(pendingOperator, operatorReceiptRevision);
            else clearOperatorSession();
        }
    }

    /**
     * 选择类弹窗都通过 FragmentResult 回到本页，重建后仍可解析。
     */
    private void listen() {
        getSupportFragmentManager().setFragmentResultListener("pickMeal", this, (key, result) -> {
            mealText = result.getString("id", mealText);
            render();
        });
        getSupportFragmentManager().setFragmentResultListener("pickDish", this, (key, result) -> {
            selectDish(result.getString("id", ""), true, result.getLong("entryId"));
        });
        getSupportFragmentManager().setFragmentResultListener("pickstall", this, (key, result) -> {
            stallSelectionRevision++;
            applyDishStall = false;
            stallText = result.getString("id", "");
            render();
        });
        getSupportFragmentManager().setFragmentResultListener("pickstaffChef", this, (key, result) -> {
            chefText = result.getString("id", "");
            render();
        });
        getSupportFragmentManager().setFragmentResultListener("pickstaffOperator", this, (key, result) -> {
            if (faceEnabled()) return;
            operatorText = result.getString("id", "");
            render();
        });
    }

    private void selectDish(String selected) {
        selectDish(selected, true);
    }

    private void selectDish(String selected, boolean useDefaultStall) {
        selectDish(selected, useDefaultStall, 0);
    }

    private void selectDish(String selected, boolean useDefaultStall, long entryId) {
        long revision = ++dishSelectionRevision;
        long stallRevision = stallSelectionRevision;
        loadingDishSelection = true;
        applyDishStall = useDefaultStall;
        selectedDishId = entryId;
        dishText = selected;
        recognizedName = "";
        recognizedClass = "";
        phaseText = "";
        // 手选只修改本次分类，已冻结的大图、检测框及原识别分类继续保留供确认和纠错学习。
        manualDish = true;
        if (pending == null) cycle.restart(SystemClock.elapsedRealtime());
        render();
        SampleApplication app = SampleApplication.getInstance();
        app.worker.execute(() -> {
            SampleStore.Entry loaded = null;
            RuntimeException failure = null;
            try {
                loaded = entryId > 0 ? app.store.entry(entryId) : app.store.dishByName(selected);
                if (loaded != null && !"dish".equals(loaded.kind)) loaded = null;
            } catch (RuntimeException error) {
                failure = error;
            }
            SampleStore.Entry dish = loaded;
            RuntimeException error = failure;
            runOnUiThread(() -> {
                if (isDestroyed() || isFinishing() || revision != dishSelectionRevision) return;
                loadingDishSelection = false;
                if (error != null || dish == null) {
                    dishText = "";
                    error(getString(error == null ? R.string.sample_dish_missing : R.string.sample_dish_load_failed));
                } else {
                    dishText = dish.name;
                    selectedDishId = dish.id;
                    recognizedClass = dish.clazz;
                    if (applyDishStall && stallRevision == stallSelectionRevision)
                        stallText = dish.stallName;
                    if (pending != null) boxes.setLabel(dishText);
                }
                render();
            });
        });
    }

    private void render() {
        TextView dishView = findViewById(R.id.dishValue);
        dishView.setText(dishText.isEmpty() ? getString(R.string.sample_entry_choose_dish) : dishText);
        dishView.setTextColor(dishText.isEmpty() ? 0xFF8795A8 : 0xFF293A51);
        ((TextView) findViewById(R.id.stallValue)).setText(stallText.isEmpty() ? getString(R.string.sample_dish_stall_unset) : stallText);
        ((TextView) findViewById(R.id.mealValue)).setText(mealText.isEmpty() ? getString(R.string.sample_dish_stall_unset) : AppText.meal(mealText));
        ((TextView) findViewById(R.id.chefValue)).setText(chefText.isEmpty() ? getString(R.string.sample_dish_stall_unset) : chefText);
        renderOperator();
        renderWeight();
    }

    private boolean faceEnabled() {
        return prefs.getBoolean("sample_face_enabled");
    }

    private boolean identifiedOperator() {
        return operatorSession != null && operatorSession.hasProof()
                && operatorProofOwner.equals(operatorSession.proofOwner) && operatorSession.valid(SystemClock.elapsedRealtime(),
                SampleApplication.getInstance().sdk.connectionKey());
    }

    private boolean operatorReady() {
        return identifiedOperator() || (manualOperatorOverride && !operatorText.isEmpty());
    }

    private void renderOperator() {
        boolean identified = identifiedOperator();
        boolean ready = !faceEnabled() || operatorReady();
        TextView operator = findViewById(R.id.operatorValue);
        operator.setText(faceEnabled()
                ? identified ? getString(R.string.sample_operator_confirmed, operatorSession.name)
                : (manualOperatorOverride && !operatorText.isEmpty()) ? operatorText
                : getString(R.string.sample_operator_identify)
                : operatorText.isEmpty() ? getString(R.string.sample_dish_stall_unset) : operatorText);
        cc.huoyan.sample.sdk.SdkState status = SampleApplication.getInstance().sdkState.getValue();
        boolean canSave = !loadingDishSelection && status != null && status.ready() && ready
                && pending != null && completedWeight == null && !dishText.isEmpty()
                && !pending.learningUnknown
                && cycle.canConfirm(SystemClock.elapsedRealtime());
        findViewById(R.id.saveSample).setEnabled(canSave);
        findViewById(R.id.saveSample).setAlpha(canSave ? 1f : .45f);
    }

    private void identifyOperator() {
        if (busy || openingOperator || !faceEnabled()) return;
        // 留样人脸核验内嵌到登记页第一步：先释放物料相机，再切入人脸核验工作台。
        clearOperatorSession();
        manualOperatorOverride = false;
        operatorPrompted = true;
        awaitingOperator = true;
        operatorLaunchRevision = prefs.getInt("sample_face_revision", 0);
        stopMaterialCamera();
        findViewById(R.id.sampleWorkstation).setVisibility(View.GONE);
        ((TextView) findViewById(R.id.navTitle)).setText(R.string.sample_inline_face_title);
        renderOperator();
        inlineFaceGate.start();
    }

    /**
     * 内嵌人脸核验人工确认后，认领一次性凭证并无缝切回留样称重识别工作台。
     */
    private void onInlineOperatorVerified(SampleStaff staff, long verifiedAt, String connectionKey,
                                          SampleFaceProofStore.Proof proof) {
        awaitingOperator = false;
        showWorkstation();
        if (!faceEnabled()) {
            discardUnclaimedProof(proof.token);
            if (resumed && checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
                startCamera();
            return;
        }
        int currentRevision = prefs.getInt("sample_face_revision", 0);
        if (operatorLaunchRevision != currentRevision) {
            discardUnclaimedProof(proof.token);
            clearOperatorSession();
            renderOperator();
            error(getString(R.string.sample_operator_invalid));
            return;
        }
        try {
            SampleOperatorSession receipt = new SampleOperatorSession(staff.id, staff.personId,
                    staff.name, verifiedAt, connectionKey, SystemClock.elapsedRealtime(),
                    proof.token, proof.sha256, operatorProofOwner);
            if (!receipt.hasProof())
                throw new IllegalArgumentException(getString(R.string.sample_operator_invalid));
            claimOperator(receipt, currentRevision);
        } catch (IllegalArgumentException invalid) {
            discardUnclaimedProof(proof.token);
            error(getString(R.string.sample_operator_invalid));
            renderOperator();
        }
        if (resumed && checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
            startCamera();
    }

    private void showWorkstation() {
        inlineFaceGate.stop();
        findViewById(R.id.sampleWorkstation).setVisibility(View.VISIBLE);
        View step = findViewById(R.id.sampleDishStep);
        if (step != null) step.setVisibility(faceEnabled() ? View.VISIBLE : View.GONE);
        ((TextView) findViewById(R.id.navTitle)).setText(R.string.sample_ui_entry_title);
    }

    /**
     * 发送电子秤去皮或置零指令，并重置当前识别等待周期。
     */
    private void sendScaleCommand(boolean tare) {
        String actionName = getString(tare ? R.string.sample_scale_tare : R.string.sample_scale_zero);
        if (scale == null) {
            error(scaleFailure.isEmpty() ? getString(R.string.sample_ui_weight_waiting) : scaleFailure);
            return;
        }
        boolean sent = tare ? scale.tare() : scale.zero();
        if (sent) {
            success(getString(R.string.sample_scale_command_sent, actionName));
        } else {
            error(getString(R.string.sample_scale_command_unsupported, actionName));
        }
    }

    private void stopMaterialCamera() {
        latest = null;
        camera.removeListener(listener);
        camera.unbind(preview);
    }

    @Override
    protected void onPostResume() {
        super.onPostResume();
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != IDENTIFY_OPERATOR) return;
        awaitingOperator = false;
        String proofToken = data == null ? null : data.getStringExtra(FaceActivity.PROOF_TOKEN);
        if (!faceEnabled()) {
            discardUnclaimedProof(proofToken);
            return;
        }
        if (operatorLaunchRevision != prefs.getInt("sample_face_revision", 0)) {
            discardUnclaimedProof(proofToken);
            clearOperatorSession();
            renderOperator();
            error(getString(R.string.sample_operator_invalid));
            return;
        }
        if (result != RESULT_OK || data == null) {
            discardUnclaimedProof(proofToken);
            renderOperator();
            error(getString(R.string.sample_operator_required));
            return;
        }
        long id = data.getLongExtra("staffId", 0);
        long person = data.getLongExtra("personId", 0);
        long verifiedAt = data.getLongExtra("verifiedAt", 0);
        String endpoint = data.getStringExtra("connectionKey");
        String proofSha256 = data.getStringExtra(FaceActivity.PROOF_SHA256);
        try {
            SampleOperatorSession receipt = new SampleOperatorSession(id, person,
                    data.getStringExtra(FaceActivity.NAME), verifiedAt, endpoint, SystemClock.elapsedRealtime(),
                    proofToken, proofSha256, operatorProofOwner);
            if (!receipt.hasProof())
                throw new IllegalArgumentException(getString(R.string.sample_operator_invalid));
            claimOperator(receipt, prefs.getInt("sample_face_revision", 0));
        } catch (IllegalArgumentException invalid) {
            discardUnclaimedProof(proofToken);
            error(getString(R.string.sample_operator_invalid));
            renderOperator();
        }
    }

    private void claimOperator(SampleOperatorSession receipt, int revision) {
        if (busy || isFinishing()) {
            discardOperatorProof(receipt);
            return;
        }
        pendingOperator = receipt;
        operatorReceiptRevision = revision;
        int attempt = ++operatorAttempt;
        openingOperator = true;
        task(getString(R.string.sample_operator_checking), () -> {
            SampleStaff staff = SampleApplication.getInstance().store.staff(receipt.staffId);
            long age = System.currentTimeMillis() - receipt.verifiedAt;
            if (staff == null || !staff.active || staff.personId != receipt.personId || staff.faceUid <= 0
                    || !receipt.connectionKey.equals(staff.faceEndpoint)
                    || !receipt.valid(SystemClock.elapsedRealtime(), SampleApplication.getInstance().sdk.connectionKey())
                    || !faceEnabled() || revision != prefs.getInt("sample_face_revision", 0)
                    || age < -60000L || age > SampleOperatorSession.AWAY_TIMEOUT_MS)
                throw new IllegalStateException(getString(R.string.sample_operator_invalid));
            new SampleFaceProofStore(getApplicationContext()).claim(receipt.proofToken, receipt.proofSha256,
                    staff.id, staff.personId, receipt.connectionKey, receipt.verifiedAt, receipt.proofOwner);
            return new SampleOperatorSession(staff.id, staff.personId, staff.name, receipt.verifiedAt,
                    receipt.connectionKey, SystemClock.elapsedRealtime(), receipt.proofToken, receipt.proofSha256, receipt.proofOwner);
        }, session -> {
            openingOperator = false;
            if (pendingOperator != receipt || attempt != operatorAttempt || !faceEnabled()
                    || revision != prefs.getInt("sample_face_revision", 0)
                    || !session.valid(SystemClock.elapsedRealtime(), SampleApplication.getInstance().sdk.connectionKey())) {
                discardOperatorProof(session);
                if (pendingOperator == receipt) pendingOperator = null;
            } else {
                pendingOperator = null;
                operatorSession = session;
            }
            renderOperator();
        });
    }

    private void clearOperatorSession() {
        SampleOperatorSession previous = operatorSession, receiving = pendingOperator;
        operatorSession = null;
        pendingOperator = null;
        operatorAttempt++;
        discardOperatorProof(previous);
        if (receiving != previous) discardOperatorProof(receiving);
    }

    private void discardOperatorProof(SampleOperatorSession session) {
        if (session != null) SampleApplication.getInstance().worker.execute(() -> {
            SampleFaceProofStore proofs = new SampleFaceProofStore(getApplicationContext());
            proofs.discard(session);
            proofs.discardUnclaimed(session.proofToken);
        });
    }

    private void discardUnclaimedProof(String token) {
        if (token != null) SampleApplication.getInstance().worker.execute(() ->
                new SampleFaceProofStore(getApplicationContext()).discardUnclaimed(token));
    }

    private SampleOperatorSession restoreOperator(Bundle state, String prefix) {
        if (state.getLong(prefix + "StaffId") <= 0) return null;
        try {
            SampleOperatorSession restored = new SampleOperatorSession(state.getLong(prefix + "StaffId"), state.getLong(prefix + "PersonId"),
                    state.getString(prefix + "Name"), state.getLong(prefix + "VerifiedAt"),
                    state.getString(prefix + "Endpoint"), state.getLong(prefix + "LastActive"),
                    state.getString(prefix + "ProofToken"), state.getString(prefix + "ProofSha256"), state.getString(prefix + "ProofOwner"));
            if (restored.hasProof() && operatorProofOwner.equals(restored.proofOwner))
                return restored;
        } catch (IllegalArgumentException ignored) {
            // 旧版本或失效状态重新采集，不能用不完整回执启用确认。
        }
        discardSavedOperator(state, prefix);
        return null;
    }

    private void discardSavedOperator(Bundle state, String prefix) {
        String token = state.getString(prefix + "ProofToken", ""), owner = state.getString(prefix + "ProofOwner", "");
        if (!token.isEmpty() && operatorProofOwner.equals(owner))
            SampleApplication.getInstance().worker.execute(() -> {
                SampleFaceProofStore proofs = new SampleFaceProofStore(getApplicationContext());
                proofs.discard(token, owner);
                proofs.discardUnclaimed(token);
            });
    }

    private void pickMeal() {
        if (busy || hasSelectionDialog()) return;
        cc.huoyan.sample.common.ui.ToastEx.dismiss();
        String[] labels = new String[MEALS.length];
        for (int i = 0; i < MEALS.length; i++) labels[i] = AppText.meal(MEALS[i]);
        ChoiceDialog.create(getString(R.string.sample_ui_choose_meal), "pickMeal", labels, MEALS).show(getSupportFragmentManager(), "pickMeal");
    }

    private void pickDish() {
        if (busy || hasSelectionDialog()) return;
        cc.huoyan.sample.common.ui.ToastEx.dismiss();
        SampleDishPickerDialog.create(dishText).show(getSupportFragmentManager(), "pickDish");
    }

    private void pickCatalog(String kind, String label, String key) {
        if (busy || hasSelectionDialog()) return;
        cc.huoyan.sample.common.ui.ToastEx.dismiss();
        task(getString(R.string.sample_ui_read_catalog, label), () -> SampleApplication.getInstance().store.catalog(kind, ""), rows -> {
            if (rows.isEmpty()) {
                error(getString(R.string.sample_ui_catalog_missing, label));
                return;
            }
            String[] names = names(rows);
            ChoiceDialog.create(getString(R.string.sample_ui_choose_catalog, label), key, names, names).show(getSupportFragmentManager(), key);
        });
    }

    private String[] names(List<cc.huoyan.sample.data.SampleStore.Entry> rows) {
        String[] names = new String[rows.size()];
        for (int i = 0; i < names.length; i++) names[i] = rows.get(i).name;
        return names;
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        ++generation;
        if (cycle.requiredMatches() != RecognitionSettings.sampleConfirmations()) {
            clearPending(true);
            cycle = new SampleRecognitionCycle(RecognitionSettings.sampleConfirmations());
        }
        boolean enabled = faceEnabled();
        int revision = prefs.getInt("sample_face_revision", 0);
        if (faceWasEnabled != enabled || revision != faceSettingsRevision) {
            clearOperatorSession();
            operatorPrompted = false;
        }
        faceWasEnabled = enabled;
        faceSettingsRevision = revision;
        if (enabled && operatorSession != null && !identifiedOperator()) {
            clearOperatorSession();
            operatorPrompted = false;
        }
        renderOperator();
        refreshOperator();
        // 开启人脸核验且当前无有效会话时，直接进入内嵌人脸核验步骤，避免首帧闪跳并避免抢占物料相机。
        if (!enabled || operatorReady()) {
            showWorkstation();
            if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
                startCamera();
        } else if (!openingOperator) {
            identifyOperator();
        }
        startScale();
        // 每次进入都允许重新识别一次；没有菜品时给出引导文案
        if (dishText.isEmpty()) {
            if (phaseText.isEmpty()) phaseText = getString(R.string.sample_entry_wait_weight);
            render();
        }
        freshness.run();
    }

    /**
     * 离开人员管理后重新核对档案，停用人员不能一直显示为可用身份。
     */
    private void refreshOperator() {
        SampleOperatorSession expected = operatorSession;
        if (!faceEnabled() || expected == null) return;
        SampleApplication app = SampleApplication.getInstance();
        app.worker.execute(() -> {
            SampleStaff selected = null;
            boolean available = false;
            try {
                selected = app.store.staff(expected.staffId);
                available = selected != null && selected.active && selected.personId == expected.personId
                        && selected.faceUid > 0 && expected.connectionKey.equals(selected.faceEndpoint);
                if (available) new SampleFaceProofStore(getApplicationContext()).read(expected);
            } catch (Exception ignored) {
                available = false;
            }
            SampleStaff staff = selected;
            boolean valid = available;
            runOnUiThread(() -> {
                if (isDestroyed() || isFinishing() || operatorSession != expected) return;
                if (!valid || !identifiedOperator()) clearOperatorSession();
                else if (!expected.name.equals(staff.name))
                    operatorSession = new SampleOperatorSession(expected.staffId, expected.personId, staff.name,
                            expected.verifiedAt, expected.connectionKey, expected.lastActive(),
                            expected.proofToken, expected.proofSha256, expected.proofOwner);
                renderOperator();
            });
        });
    }

    private void ensureCamera() {
        if (pending != null || busy) return;
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.CAMERA}, 71);
        else startCamera();
    }

    private void startCamera() {
        cycle.restart(SystemClock.elapsedRealtime());
        clearPending(false);
        latest = null;
        camera.unbind(preview);
        if (cc.huoyan.sample.device.DevicePreferences.prepareCamera("material", camera).isEmpty())
            return;
        camera.addListener(listener, frame -> {
            latest = frame;
            frameAt = SystemClock.elapsedRealtime();
            // 画面约束在视频区域内，不挤占下方提示及重量。
            main.post(() -> fitPreview(frame.getWidth(), frame.getHeight()));
        });
        camera.bind(preview);
    }

    /**
     * 按视频区域可用宽高等比缩放，横竖画面都不侵入底部信息栏。
     */
    private void fitPreview(int frameWidth, int frameHeight) {
        View card = findViewById(R.id.previewCard);
        View viewport = findViewById(R.id.previewViewport);
        if (viewport.getWidth() <= 0 || viewport.getHeight() <= 0 || frameWidth <= 0 || frameHeight <= 0)
            return;
        float factor = Math.min(viewport.getWidth() / (float) frameWidth, viewport.getHeight() / (float) frameHeight);
        int width = Math.max(1, Math.round(frameWidth * factor));
        int height = Math.max(1, Math.round(frameHeight * factor));
        if (card.getLayoutParams().width != width || card.getLayoutParams().height != height) {
            card.getLayoutParams().width = width;
            card.getLayoutParams().height = height;
            card.requestLayout();
        }
    }

    private void startScale() {
        reading = null;
        stable = false;
        scale = new ReceiptScale(this);
        int token = generation;
        ReceiptScale.Listener sink = new ReceiptScale.Listener() {
            public void reading(ScaleReading value, boolean isStable) {
                main.post(() -> {
                    if (!resumed || generation != token) return;
                    reading = value;
                    stable = isStable;
                    scaleFailure = "";
                    autoRecognize();
                    renderWeight();
                });
            }

            public void error(String message) {
                main.post(() -> {
                    if (!resumed || generation != token) return;
                    reading = null;
                    stable = false;
                    scaleFailure = message == null ? getString(R.string.sample_ui_scale_failed) : AppText.diagnostic(message);
                    autoRecognize();
                    renderWeight();
                });
            }
        };
        try {
            cc.huoyan.sample.device.DevicePreferences.startScale(scale, sink);
        } catch (RuntimeException e) {
            sink.error(e.getMessage());
        }
    }

    private boolean freshWeight() {
        long now = SystemClock.elapsedRealtime();
        return reading != null && now >= reading.receivedAt && now - reading.receivedAt <= 2000;
    }

    private void renderWeight() {
        long now = SystemClock.elapsedRealtime();
        boolean fresh = freshWeight();
        BigDecimal weight = pending != null && cycle.canConfirm(now) ? pending.weight : fresh ? reading.kg : null;
        TextView gramsView = findViewById(R.id.gramsValue);
        gramsView.setText(weight == null ? "-- g" : SampleRecord.grams(weight) + " g");
        View weightCard = findViewById(R.id.weightRow);
        TextView badge = findViewById(R.id.weightStatusBadge);
        if (weightCard != null && badge != null) {
            int bgColor;
            int fgColor;
            int labelRes;
            if (!fresh || weight == null) {
                bgColor = 0xFFEEF2F7;
                fgColor = 0xFF637187;
                labelRes = R.string.sample_weight_status_offline;
            } else if (weight.signum() < 0) {
                bgColor = 0xFFFEE2E2;
                fgColor = 0xFFDC2626;
                labelRes = R.string.sample_weight_status_negative;
            } else if (!stable) {
                bgColor = 0xFFFEF9C3;
                fgColor = 0xFFB45309;
                labelRes = R.string.sample_weight_status_changing;
            } else {
                bgColor = 0xFFE6F7EC;
                fgColor = 0xFF15803D;
                labelRes = R.string.sample_weight_status_stable;
            }
            weightCard.setBackgroundTintList(android.content.res.ColorStateList.valueOf(bgColor));
            badge.setText(labelRes);
            badge.setTextColor(fgColor);
            gramsView.setTextColor(fgColor);
        }
        String hint;
        if (!fresh) {
            stickyPhase = false;
            hint = scaleFailure.isEmpty() ? getString(R.string.sample_ui_weight_waiting) : scaleFailure;
        } else if (!stable) {
            stickyPhase = false;
            hint = getString(R.string.sample_ui_weight_changing);
        } else if (completedWeight != null) {
            hint = getString(R.string.sample_ui_sample_already_saved);
        } else if (pending != null) {
            hint = pending.learningUnknown
                    ? getString(R.string.sample_ui_correction_unknown_hint) : getString(R.string.sample_ui_sample_frozen);
        } else if (cycle.count() > 0) {
            stickyPhase = false;
            hint = getString(R.string.sample_ui_dish_confirming, cycle.count(), cycle.requiredMatches());
        } else if (recognizing && !stickyPhase) {
            hint = getString(R.string.sample_ui_dish_recognizing);
        } else {
            hint = phaseText.isEmpty() ? getString(R.string.sample_ui_sample_waiting) : phaseText;
        }
        ((TextView) findViewById(R.id.sampleHint)).setText(hint);
        renderOperator();
    }

    /**
     * 秤上有稳定重量且本轮未识别过时，自动识别一次。
     */
    private void autoRecognize() {
        long now = SystemClock.elapsedRealtime();
        if (reading == null) cycle.unavailable();
        else cycle.weight(reading.kg, stable, reading.receivedAt, now);
        cycle.expire(now);
        if (pending != null && !cycle.isLocked()) clearPending(true);
        if (completedWeight != null && freshWeight() && stable
                && (reading.kg.compareTo(new BigDecimal("0.020")) < 0
                || reading.kg.subtract(completedWeight).abs().compareTo(new BigDecimal("0.005")) > 0)) {
            completedWeight = null;
            waitingForRemoval = false;
            armed = true;
        }
        if (!resumed || recognizing || busy || loadingDishSelection || completedWeight != null
                || (faceEnabled() && !operatorReady()) || hasSelectionDialog()) return;
        if (!cycle.ready(now, frameAt)) return;
        recognizeOnce();
    }

    private boolean hasSelectionDialog() {
        for (androidx.fragment.app.Fragment fragment : getSupportFragmentManager().getFragments())
            if (fragment instanceof androidx.fragment.app.DialogFragment
                    && !(fragment instanceof cc.huoyan.sample.common.ui.LoadingDialog)
                    && fragment.isAdded() && !fragment.isRemoving())
                return true;
        return false;
    }

    /**
     * 重新识别：清空上一次结果并允许再识别一次。
     */
    private void retryRecognize() {
        if (busy) return;
        dishSelectionRevision++;
        loadingDishSelection = false;
        clearPending(true);
        cycle.restart(SystemClock.elapsedRealtime());
        completedWeight = null;
        stickyPhase = false;
        phaseText = getString(R.string.sample_ui_sample_retrying);
        render();
        armed = true;
    }

    private void recognizeOnce() {
        CameraFrame frame = latest;
        if (frame == null || !camera.isCurrent(frame) || SystemClock.elapsedRealtime() - frameAt > 1500) {
            phaseText = getString(R.string.sample_ui_sample_no_camera);
            render();
            return;
        }
        SampleRecognitionCycle.Ticket ticket = cycle.begin(SystemClock.elapsedRealtime(), frameAt);
        if (ticket == null) return;
        recognizing = true;
        long selectionRevision = dishSelectionRevision;
        long stallRevision = stallSelectionRevision;
        String connection = SampleApplication.getInstance().sdk.connectionKey();
        boolean manualSelection = manualDish && !recognizedClass.isEmpty();
        String manualClass = recognizedClass;
        int token = generation;
        armed = false;
        if (!stickyPhase) phaseText = getString(R.string.sample_ui_recognizing);
        render();
        final int frameWidth = frame.getWidth(), frameHeight = frame.getHeight();
        worker.execute(() -> {
            String clazz = null, name = null, stall = "", failure = null, multiple = null;
            List<float[]> mapped = new ArrayList<>();
            int count = 0;
            Bitmap full = null;
            byte[] large = null;
            MaterialRgbFrame small = null;
            try {
                SampleSdk.MaterialInput input = SampleApplication.getInstance().sdk.material(frame);
                Rect crop = input.crop;
                if (manualSelection) {
                    List<float[]> detected = input.detect();
                    count = detected.size();
                    for (float[] box : detected)
                        mapped.add(new float[]{
                                (crop.left + box[0] * crop.width()) / input.width,
                                (crop.top + box[1] * crop.height()) / input.height,
                                box[2] * crop.width() / input.width, box[3] * crop.height() / input.height});
                } else {
                    RecognizeResult result = input.recognize();
                    List<RecognitionItem> items = result.getItems();
                    count = items.size();
                    mapped.addAll(normalize(items, crop, input.width, input.height));
                    if (count == 1) {
                        RecognitionItem item = items.get(0);
                        clazz = item.getClazz();
                        SampleStore.Entry dish = SampleApplication.getInstance().store.dishByClass(clazz);
                        if (dish != null) {
                            name = dish.name;
                            stall = dish.stallName;
                        }
                    }
                }
                if (count == 1 && mapped.size() == 1) {
                    MaterialRgbFrame pixels = input.fullRgb();
                    small = pixels.sample(mapped.get(0));
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    if (!new YuvImage(frame.getNv(), ImageFormat.NV21, frameWidth, frameHeight, null)
                            .compressToJpeg(new Rect(0, 0, frameWidth, frameHeight), 95, out))
                        throw new IllegalStateException(getString(R.string.sample_ui_camera_encode_failed));
                    large = out.toByteArray();
                    full = pixels.bitmap();
                } else if (count > 1) {
                    multiple = getString(R.string.sample_ui_multiple_dishes);
                }
            } catch (Exception e) {
                failure = e.getMessage() == null ? getString(R.string.status_recognition_failed) : AppText.diagnostic(e.getMessage());
            }
            final String fClazz = clazz, fName = name, fStall = stall, fFailure = failure, fMultiple = multiple;
            final List<float[]> fBoxes = mapped;
            final int fCount = count;
            final byte[] fullJpeg = large;
            final MaterialRgbFrame sampleRgb = small;
            final Bitmap frozen = full;
            runOnUiThread(() -> {
                recognizing = false;
                if (!resumed || token != generation || selectionRevision != dishSelectionRevision
                        || !camera.isCurrent(frame)
                        || !connection.equals(SampleApplication.getInstance().sdk.connectionKey())) {
                    cycle.reject(ticket);
                    if (frozen != null) frozen.recycle();
                    return;
                }
                if (reading == null) cycle.unavailable();
                else
                    cycle.weight(reading.kg, stable, reading.receivedAt, SystemClock.elapsedRealtime());
                if (ticket.generation != cycle.generation()) {
                    if (frozen != null) frozen.recycle();
                    render();
                    return;
                }
                if (fFailure != null) {
                    cycle.reject(ticket);
                    stickyPhase = true;
                    phaseText = fFailure;
                    if (frozen != null) frozen.recycle();
                    render();
                    return;
                }
                String matched = manualSelection ? "manual:" + manualClass : fClazz;
                boolean locked = fCount == 1 && sampleRgb != null
                        && cycle.accept(ticket, matched, SystemClock.elapsedRealtime());
                if (locked) {
                    stickyPhase = false;
                    String originalClass = manualSelection ? manualClass : fClazz;
                    String originalName = manualSelection ? dishText : fName;
                    pending = new PendingRecognition(fullJpeg, sampleRgb, frozen, originalClass, originalName,
                            ticket.kg, connection, ticket.generation);
                    if (!manualSelection) {
                        dishText = fName == null ? "" : fName;
                        recognizedName = dishText;
                        recognizedClass = fClazz == null ? "" : fClazz;
                        if (stallRevision == stallSelectionRevision) stallText = fStall;
                    }
                    waitingForRemoval = true;
                    armed = false;
                    frozenImage.setImageBitmap(frozen);
                    frozenImage.setVisibility(View.VISIBLE);
                    boxes.setLabel(dishText.isEmpty() ? getString(R.string.sample_ui_choose_dish_manually) : dishText);
                    phaseText = getString(R.string.sample_ui_sample_check_dish);
                } else if (fCount == 1 && sampleRgb != null) {
                    stickyPhase = false;
                } else if (fCount == 0) {
                    cycle.reject(ticket);
                    stickyPhase = true;
                    phaseText = getString(R.string.sample_ui_sample_no_match);
                } else if (fCount > 1) {
                    cycle.reject(ticket);
                    stickyPhase = true;
                    phaseText = fMultiple;
                } else if (sampleRgb == null) {
                    cycle.reject(ticket);
                    stickyPhase = true;
                    phaseText = getString(R.string.sample_ui_sample_invalid_box);
                }
                if (!locked && frozen != null) frozen.recycle();
                render();
                // 视频卡片已按帧比例缩放；直接按当前预览尺寸绘框，提示换行重排后仍能对齐。
                if (boxes != null)
                    boxes.show(fBoxes, preview, null);
            });
        });
    }

    /**
     * 识别框由裁剪图坐标换算为整帧归一化坐标。
     */
    private List<float[]> normalize(List<RecognitionItem> items, Rect crop, int frameWidth, int frameHeight) {
        List<float[]> boxes = new ArrayList<>();
        float cw = Math.max(1, crop.width()), ch = Math.max(1, crop.height());
        for (RecognitionItem item : items) {
            float left = item.getLeft(), top = item.getTop();
            float right = item.getRight(), bottom = item.getBottom();
            if (right <= left || bottom <= top) continue;
            boxes.add(new float[]{
                    (crop.left + left) / frameWidth,
                    (crop.top + top) / frameHeight,
                    (right - left) / frameWidth,
                    (bottom - top) / frameHeight});
        }
        return boxes;
    }

    private void clearPending(boolean clearDish) {
        PendingRecognition previous = pending;
        pending = null;
        frozenImage.setImageDrawable(null);
        frozenImage.setVisibility(View.GONE);
        if (previous != null && previous.bitmap != null) previous.bitmap.recycle();
        if (boxes != null) boxes.show(new ArrayList<>(), preview, null);
        if (clearDish) {
            dishSelectionRevision++;
            loadingDishSelection = false;
            dishText = "";
            selectedDishId = 0;
            recognizedClass = "";
            recognizedName = "";
            manualDish = false;
            stickyPhase = false;
            phaseText = getString(R.string.sample_ui_sample_weight_changed);
        }
    }

    /**
     * 确认期间只消费同一张大图和框内小图；纠错学习与本地保存失败可分别留痕。
     */
    private static final class PendingRecognition {
        final byte[] fullJpeg;
        final MaterialRgbFrame sampleRgb;
        final Bitmap bitmap;
        final String originalClass, originalName, connection;
        final BigDecimal weight;
        final long cycleGeneration;
        final java.util.Set<String> learnedClasses = new java.util.HashSet<>();
        volatile boolean learningUnknown;

        PendingRecognition(byte[] fullJpeg, MaterialRgbFrame sampleRgb,
                           Bitmap bitmap, String originalClass,
                           String originalName, BigDecimal weight, String connection, long cycleGeneration) {
            this.fullJpeg = fullJpeg;
            this.sampleRgb = sampleRgb;
            this.bitmap = bitmap;
            this.originalClass = originalClass;
            this.originalName = originalName;
            this.weight = weight;
            this.connection = connection;
            this.cycleGeneration = cycleGeneration;
        }
    }

    private void save() {
        long clickNow = SystemClock.elapsedRealtime();
        if (busy || loadingDishSelection || clickNow - lastSaveClickAt < 500L) return;
        lastSaveClickAt = clickNow;
        // 提交前再次消费真实秤状态，旧偏好或伪造的手工克数结果不能绕过称重。
        long now = SystemClock.elapsedRealtime();
        if (reading == null) cycle.unavailable();
        else cycle.weight(reading.kg, stable, reading.receivedAt, now);
        PendingRecognition snapshot = pending;
        if (snapshot == null || !cycle.canConfirm(now) || completedWeight != null
                || snapshot.cycleGeneration != cycle.generation()) {
            if (pending != null && !cycle.isLocked()) clearPending(true);
            render();
            error(getString(R.string.sample_ui_sample_wait_to_confirm));
            return;
        }
        if (!snapshot.connection.equals(SampleApplication.getInstance().sdk.connectionKey())) {
            error(getString(R.string.sample_ui_sample_connection_changed));
            return;
        }
        if (snapshot.learningUnknown) {
            error(getString(R.string.sample_ui_correction_unconfirmed));
            return;
        }
        if (faceEnabled() && !operatorReady()) {
            error(getString(R.string.sample_operator_required));
            identifyOperator();
            return;
        }
        SampleOperatorSession operatorSnapshot = (faceEnabled() && identifiedOperator()) ? new SampleOperatorSession(operatorSession.staffId,
                operatorSession.personId, operatorSession.name, operatorSession.verifiedAt, operatorSession.connectionKey,
                operatorSession.lastActive(), operatorSession.proofToken, operatorSession.proofSha256, operatorSession.proofOwner) : null;
        int operatorRevision = prefs.getInt("sample_face_revision", 0);
        SampleRecord row = new SampleRecord();
        row.stall = stallText.trim();
        row.meal = mealText.trim();
        row.chef = chefText.trim();
        row.dish = dishText.trim();
        row.operator = operatorText.trim();
        if (operatorSnapshot != null) {
            row.operator = operatorSnapshot.name;
            row.operatorId = operatorSnapshot.staffId;
            row.operatorPersonId = operatorSnapshot.personId;
            row.operatorVerifiedAt = operatorSnapshot.verifiedAt;
            row.operatorEndpoint = operatorSnapshot.connectionKey;
            row.operatorSource = "face";
        }
        row.clazz = recognizedClass;
        row.grams = SampleRecord.grams(snapshot.weight);
        row.weightSource = "电子秤";
        try {
            row.validate();
        } catch (RuntimeException e) {
            error(e.getMessage());
            return;
        }
        // 固定本次确认的打印选择，后台认领与详情展示必须使用同一次决定。
        boolean autoPrint = SPManager.getInstance().isAutoPrintEnabled();
        task(getString(R.string.sample_ui_sample_saving), () -> {
            // 先验证本次确认的人脸原图，再执行纠错学习等写操作。
            byte[] faceJpeg = null;
            if (operatorSnapshot != null) {
                requireOperatorForSave(operatorSnapshot, operatorRevision);
                faceJpeg = new SampleFaceProofStore(getApplicationContext()).read(operatorSnapshot);
            }
            // 手工纠正菜品仍遵守授权门槛；重量、原图及小图已经在用户确认时固定。
            SampleApplication.getInstance().sdk.model();
            cc.huoyan.sample.data.SampleStore store = SampleApplication.getInstance().store;
            SampleStore.Entry selectedDish = row.clazz == null || row.clazz.isEmpty()
                    ? store.dishByName(row.dish) : store.dishByClass(row.clazz);
            if (selectedDish == null)
                throw new IllegalStateException(getString(R.string.sample_dish_missing));
            row.dish = selectedDish.name;
            row.clazz = selectedDish.clazz;
            // 仅当自动识别出明确菜品分类且人工改为另一道不同菜品时，才触发纠错学习。
            if (snapshot.originalClass != null && !snapshot.originalClass.isEmpty()
                    && !row.clazz.equals(snapshot.originalClass)
                    && !snapshot.learnedClasses.contains(row.clazz)) {
                if (snapshot.learningUnknown)
                    throw new IllegalStateException(getString(R.string.sample_ui_correction_check_samples));
                // 在调用前标记未知；回执丢失时禁止再次点击确认重放同一张小图。
                snapshot.learningUnknown = true;
                try {
                    SampleApplication.getInstance().sdk.learnRgb(snapshot.sampleRgb.pixels,
                            snapshot.sampleRgb.width, snapshot.sampleRgb.height, row.clazz, snapshot.connection);
                    snapshot.learnedClasses.add(row.clazz);
                    snapshot.learningUnknown = false;
                } catch (Exception failure) {
                    android.util.Log.w("SampleMain", "纠错学习失败: clazz=" + row.clazz, failure);
                    String detail = failure.getMessage();
                    String message = detail == null || detail.trim().isEmpty()
                            ? getString(R.string.sample_ui_correction_save_failed)
                            : getString(R.string.sample_ui_correction_save_failed) + " (" + AppText.diagnostic(detail) + ")";
                    throw new java.io.IOException(message, failure);
                }
            }
            store.putEntry("stall", row.stall);
            store.putEntry("staff", row.chef);
            if (!"face".equals(row.operatorSource)) store.putEntry("staff", row.operator);
            if (operatorSnapshot != null)
                requireOperatorForSave(operatorSnapshot, operatorRevision);
            SampleRecord saved = store.save(row, snapshot.fullJpeg, faceJpeg);
            // 保存成功即认领本次自动打印，发送不依赖已销毁页面的回调是否仍能交付。
            if (autoPrint)
                SampleApplication.getInstance().printJobs.start("initial:" + saved.id, saved.id);
            return saved;
        }, saved -> {
            clearOperatorSession();
            completedWeight = snapshot.weight;
            clearPending(true);
            phaseText = getString(R.string.sample_ui_sample_remove_previous);
            armed = false;
            waitingForRemoval = true;
            render();
            success(getString(R.string.sample_ui_sample_saved));
            // 保留留样识别页在返回栈中，详情页返回时可直接回到留样识别页。
            startActivity(new Intent(this, LabelActivity.class)
                    .putExtra("id", saved.id)
                    .putExtra("autoPrint", autoPrint)
                    .putExtra("fromSampling", true));
        });
    }

    private void requireOperatorForSave(SampleOperatorSession session, int revision) {
        if (!faceEnabled() || revision != prefs.getInt("sample_face_revision", 0)
                || !operatorProofOwner.equals(session.proofOwner) || !session.hasProof()
                || !session.valid(SystemClock.elapsedRealtime(), SampleApplication.getInstance().sdk.connectionKey()))
            throw new IllegalStateException(getString(R.string.sample_operator_invalid));
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        state.putString("recognizedName", recognizedName);
        state.putString("recognizedClass", recognizedClass);
        state.putString("dishText", dishText);
        state.putLong("selectedDishId", selectedDishId);
        state.putString("mealText", mealText);
        state.putBoolean("manualDish", manualDish);
        state.putString("completedWeight", completedWeight == null ? "" : completedWeight.toPlainString());
        state.putBoolean("armed", armed);
        state.putBoolean("waitingForRemoval", waitingForRemoval);
        state.putBoolean("loadingDishSelection", loadingDishSelection);
        state.putBoolean("applyDishStall", applyDishStall);
        state.putString("manualOperator", operatorText);
        state.putBoolean("manualOperatorOverride", manualOperatorOverride);
        state.putString("manualChef", chefText);
        state.putString("manualStall", stallText);
        state.putBoolean("awaitingOperator", awaitingOperator);
        state.putBoolean("operatorPrompted", operatorPrompted);
        state.putInt("faceSettingsRevision", faceSettingsRevision);
        state.putInt("operatorLaunchRevision", operatorLaunchRevision);
        state.putString("operatorProcess", PROCESS_ID);
        state.putString("operatorProofOwner", operatorProofOwner);
        state.putInt("operatorReceiptRevision", operatorReceiptRevision);
        saveOperatorState(state, "operator", operatorSession);
        saveOperatorState(state, "operatorPending", pendingOperator);
        super.onSaveInstanceState(state);
    }

    private void saveOperatorState(Bundle state, String prefix, SampleOperatorSession session) {
        if (session == null) return;
        state.putLong(prefix + "StaffId", session.staffId);
        state.putLong(prefix + "PersonId", session.personId);
        state.putString(prefix + "Name", session.name);
        state.putLong(prefix + "VerifiedAt", session.verifiedAt);
        state.putString(prefix + "Endpoint", session.connectionKey);
        state.putLong(prefix + "LastActive", session.lastActive());
        state.putString(prefix + "ProofToken", session.proofToken);
        state.putString(prefix + "ProofSha256", session.proofSha256);
        state.putString(prefix + "ProofOwner", session.proofOwner);
    }

    @Override
    protected void onTaskFailure(Exception error) {
        boolean claiming = openingOperator;
        openingOperator = false;
        SampleOperatorSession failedReceipt = pendingOperator;
        pendingOperator = null;
        if (failedReceipt != null) discardOperatorProof(failedReceipt);
        // 仅在认领人脸身份失败时刷新身份；普通保存/纠错失败不误清已确认的留样人会话。
        if (claiming) refreshOperator();
        renderOperator();
        super.onTaskFailure(error);
    }

    @Override
    protected void onPause() {
        resumed = false;
        ++generation;
        main.removeCallbacks(freshness);
        inlineFaceGate.stop();
        stopMaterialCamera();
        if (scale != null) {
            scale.close();
            scale = null;
        }
        reading = null;
        cycle.unavailable();
        clearPending(false);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        inlineFaceGate.destroy();
        worker.shutdownNow();
        // 配置重建仍属于同次登记；真正退出时按应用串行队列清理，排在正在保存的读取之后。
        if (!isChangingConfigurations()) clearOperatorSession();
        super.onDestroy();
    }

    @Override
    public void onRequestPermissionsResult(int request, String[] permissions, int[] result) {
        super.onRequestPermissionsResult(request, permissions, result);
        if (request == 71 && result.length > 0 && result[0] == PackageManager.PERMISSION_GRANTED)
            startCamera();
        else if (request == 72 && result.length > 0 && result[0] == PackageManager.PERMISSION_GRANTED)
            inlineFaceGate.onCameraPermissionGranted();
        else error(getString(R.string.sample_ui_camera_permission_manual));
    }
}
