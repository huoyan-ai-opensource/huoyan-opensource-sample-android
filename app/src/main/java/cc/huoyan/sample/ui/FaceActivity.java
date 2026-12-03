package cc.huoyan.sample.ui;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.YuvImage;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.fragment.app.DialogFragment;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import cc.huoyan.sample.R;
import cc.huoyan.sample.SampleApplication;
import cc.huoyan.sample.common.ui.AlertConfirmDialogListener;
import cc.huoyan.sample.common.ui.AlertDialog;
import cc.huoyan.sample.data.SPManager;
import cc.huoyan.sample.data.RecognitionSettings;
import cc.huoyan.sample.data.SampleFaceProofStore;
import cc.huoyan.sample.device.DevicePreferences;
import cc.huoyan.sample.device.camera.AutoFitTextureView;
import cc.huoyan.sample.device.camera.CameraController;
import cc.huoyan.sample.device.camera.CameraDeviceInfo;
import cc.huoyan.sample.device.camera.CameraFrame;
import cc.huoyan.sample.domain.ConsecutiveFaceMatch;
import cc.huoyan.sample.domain.SampleStaff;
import cc.huoyan.sample.sdk.SampleFaceSdk;

/**
 * 人脸识别保持浮层确认；人脸学习使用与菜品学习一致的完整工作页。
 * 采集只属于当前可见相机会话；学习结果未知时只刷新实际样本，不自动重发写操作。
 */
public final class FaceActivity extends ScreenActivity {
    public static final String MODE = "mode";
    public static final String IDENTIFY = "identify";
    public static final String ENROLL = "enroll";
    public static final String STAFF_ID = "staffId";
    public static final String PERSON_ID = "personId";
    public static final String NAME = "name";
    public static final String VERIFIED_AT = "verifiedAt";
    public static final String CONNECTION_KEY = "connectionKey";
    public static final String PROOF_TOKEN = "faceProofToken";
    public static final String PROOF_SHA256 = "faceProofSha256";
    private static final String IDENTITY_DIALOG = "sample-face-identity";
    private static final long FRAME_FRESHNESS = 1500;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final CameraController camera = CameraController.getInstance();
    private final String listener = "sample-face-" + UUID.randomUUID();
    private ConsecutiveFaceMatch matches = new ConsecutiveFaceMatch(RecognitionSettings.faceConfirmations());
    private AutoFitTextureView preview;
    private FaceBoundsView bounds;
    private FaceSampleAdapter samples;
    private boolean enrollment, detecting, writing, samplesLoading, samplesVerified, confirming;
    private volatile boolean resumed;
    private volatile long session;
    private volatile Frame latest;
    private Frame detected;
    private Frame candidateFrame;
    private volatile SampleFaceProofStore.Proof pendingProof;
    private boolean proofDelivered;
    private long staffId, interruptedAt, nextDetection, nextSamples;
    private SampleStaff candidate;
    private String candidateConnection, activeConnection, samplesConnection;
    private long candidateAt;

    public static void openIdentify(Activity owner, int requestCode) {
        owner.startActivityForResult(new Intent(owner, FaceActivity.class).putExtra(MODE, IDENTIFY), requestCode);
    }

    public static void openEnrollment(Activity owner, long staffId) {
        owner.startActivity(new Intent(owner, FaceActivity.class).putExtra(MODE, ENROLL).putExtra(STAFF_ID, staffId));
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!resumed) return;
            if (activeConnection != null && !activeConnection.equals(SampleFaceSdk.connectionKey())) {
                discardCandidate();
                samplesVerified = false;
                samplesConnection = null;
                if (samples != null) samples.setEnabled(false);
                stopCamera();
                startCamera();
                nextSamples = 0;
                status(R.string.sample_face_session_changed, true);
            }
            if (candidate == null && activeConnection != null) {
                Frame live = latest;
                if (!fresh(live)) {
                    if (detected != null || matches.count() > 0) interruptRecognition();
                    status(R.string.sample_face_stalled, true);
                } else if (!detecting && !writing && SystemClock.elapsedRealtime() >= nextDetection
                        && getSupportFragmentManager().findFragmentByTag("faceCamera") == null)
                    detect(live);
            }
            if (enrollment && !writing && !samplesLoading && SystemClock.elapsedRealtime() >= nextSamples
                    && getSupportFragmentManager().findFragmentByTag("confirm") == null)
                refreshSamples();
            main.postDelayed(this, 250);
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        enrollment = ENROLL.equals(getIntent().getStringExtra(MODE));
        // 学习必须是完整页面；识别沿用独立浮层，两种模式在创建 Window 前确定主题。
        if (enrollment) setTheme(R.style.SampleFaceLearning);
        super.onCreate(state);
        setContentView(enrollment ? R.layout.sample_face_learn_page : R.layout.sample_face_activity);
        setFinishOnTouchOutside(false);
        staffId = getIntent().getLongExtra(STAFF_ID, 0);
        if (enrollment && staffId <= 0) {
            finish();
            return;
        }
        preview = findViewById(R.id.facePreview);
        preview.setFitInside(true);
        bounds = findViewById(R.id.faceBounds);
        ((TextView) findViewById(R.id.faceTitle)).setText(enrollment
                ? (getIntent().getStringExtra(NAME) == null ? "" : getIntent().getStringExtra(NAME))
                : getString(R.string.sample_face_identify_title));
        if (enrollment) {
            ((TextView) findViewById(R.id.navTitle)).setText(R.string.sample_face_learning_title);
            findViewById(R.id.faceProgress).setVisibility(View.GONE);
        } else {
            // 收菜身份核验只保留视频内提示，不展示拍照、关闭和底部状态栏。
            findViewById(R.id.faceCameraName).setVisibility(View.GONE);
            findViewById(R.id.faceStatus).setVisibility(View.GONE);
            findViewById(R.id.faceActions).setVisibility(View.GONE);
        }
        findViewById(R.id.faceClose).setOnClickListener(v -> onBackPressed());
        findViewById(R.id.faceSwitch).setOnClickListener(v -> switchCamera());
        findViewById(R.id.faceShutter).setOnClickListener(v -> capture());
        findViewById(R.id.faceSamplesPanel).setVisibility(enrollment ? View.VISIBLE : View.GONE);
        findViewById(R.id.faceShutter).setVisibility(enrollment ? View.VISIBLE : View.GONE);
        if (enrollment) {
            RecyclerView grid = findViewById(R.id.faceSamples);
            GridLayoutManager columns = new GridLayoutManager(this, 2);
            grid.setLayoutManager(columns);
            grid.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
                int minimum = getResources().getDimensionPixelSize(R.dimen.dp_72);
                int count = Math.max(1, Math.min(3, (right - left) / minimum));
                if (count != columns.getSpanCount()) columns.setSpanCount(count);
            });
            grid.setItemAnimator(null);
            samples = new FaceSampleAdapter(this::removeSample, this::previewSample);
            grid.setAdapter(samples);
            findViewById(R.id.faceSamplesClear).setOnClickListener(v -> clearSamples());
            findViewById(R.id.faceSamplesEmpty).setOnClickListener(v -> refreshSamples());
        }
        // 页面重建必须重新采集确认，不把销毁前的候选身份当作已经确认。
        androidx.fragment.app.Fragment old = getSupportFragmentManager().findFragmentByTag(IDENTITY_DIALOG);
        if (old instanceof DialogFragment) ((DialogFragment) old).dismissAllowingStateLoss();
        getSupportFragmentManager().setFragmentResultListener(FaceIdentityDialog.RESULT, this, (key, result) -> {
            if (result.getBoolean("confirmed") && candidate != null && result.getLong(STAFF_ID) == candidate.id)
                confirmIdentity();
            else retryIdentity();
        });
        getSupportFragmentManager().setFragmentResultListener("faceCamera", this, (key, result) -> {
            String selected = result.getString("id", "");
            int separator = selected.indexOf('|');
            if (separator > 0) {
                SPManager.getInstance().putString("face_camera_type", selected.substring(0, separator));
                SPManager.getInstance().putString("face_camera_id", selected.substring(separator + 1));
            }
            startCamera();
        });
        getSupportFragmentManager().setFragmentResultListener("faceCameraDismiss", this, (key, result) -> startCamera());
        status(R.string.sample_face_position, false);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (preview == null) return;
        if (matches.requiredMatches() != RecognitionSettings.faceConfirmations()) {
            discardCandidate();
            matches = new ConsecutiveFaceMatch(RecognitionSettings.faceConfirmations());
        }
        resumed = true;
        if (enrollment)
            getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        else {
            int inset = getResources().getDimensionPixelSize(R.dimen.dp_16);
            getWindow().setLayout(Math.min(getResources().getDimensionPixelSize(R.dimen.dp_480), getResources().getDisplayMetrics().widthPixels - inset),
                    Math.min(getResources().getDimensionPixelSize(R.dimen.dp_320), getResources().getDisplayMetrics().heightPixels - inset));
        }
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
            startCamera();
        else requestPermissions(new String[]{Manifest.permission.CAMERA}, 75);
        main.removeCallbacks(tick);
        main.post(tick);
        if (enrollment) refreshSamples();
    }

    private void startCamera() {
        if (!resumed || writing || candidate != null) return;
        stopCamera();
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED)
            return;
        activeConnection = SampleFaceSdk.connectionKey();
        String id = DevicePreferences.prepareCamera("face", camera);
        if (id.isEmpty()) {
            activeConnection = null;
            status(R.string.sample_face_camera_missing, true);
            return;
        }
        String label = id;
        for (CameraDeviceInfo device : camera.getDevices())
            if (id.equals(device.id)) label = device.label;
        ((TextView) findViewById(R.id.faceCameraName)).setText(getString(R.string.sample_face_camera_name, label));
        long token = session;
        camera.addListener(listener, frame -> {
            if (token == session) latest = new Frame(frame, SystemClock.elapsedRealtime());
        });
        camera.bind(preview);
        nextDetection = 0;
    }

    private void stopCamera() {
        session++;
        activeConnection = null;
        latest = null;
        camera.removeListener(listener);
        camera.unbind(preview);
        interruptRecognition();
    }

    private boolean fresh(Frame frame) {
        return frame != null && camera.isCurrent(frame.value) && SystemClock.elapsedRealtime() - frame.capturedAt <= FRAME_FRESHNESS;
    }

    private void interruptRecognition() {
        interruptedAt = SystemClock.elapsedRealtime();
        matches.reset();
        detected = null;
        if (bounds != null) bounds.show(null, preview, null, null);
        shutter(false);
    }

    private void detect(Frame frame) {
        detecting = true;
        nextDetection = SystemClock.elapsedRealtime() + 600;
        long token = session;
        String connection = SampleFaceSdk.connectionKey();
        worker.execute(() -> {
            float[] box = null;
            SampleStaff person = null;
            Exception failure = null;
            Bitmap bitmap = null;
            try (SampleFaceSdk sdk = SampleFaceSdk.open()) {
                bitmap = PreviewSession.decode(frame.value);
                byte[] rgb = rgb(bitmap);
                requireSession(token, connection);
                box = sdk.detect(rgb, bitmap.getWidth(), bitmap.getHeight());
                if (!enrollment) {
                    SampleFaceSdk.FaceMatch match = sdk.identify(rgb, bitmap.getWidth(), bitmap.getHeight());
                    if (match.matched)
                        person = SampleApplication.getInstance().store.staffByPersonId(match.personId);
                }
            } catch (Exception error) {
                failure = error;
            } finally {
                if (bitmap != null) bitmap.recycle();
            }
            float[] result = box;
            SampleStaff staff = person;
            Exception error = failure;
            main.post(() -> {
                detecting = false;
                if (!resumed || token != session || isFinishing() || writing || candidate != null
                        || !connection.equals(SampleFaceSdk.connectionKey()) || frame.capturedAt <= interruptedAt)
                    return;
                // 实时供帧继续时允许慢 SDK 回执；停帧之前的结果不能参与恢复后的连续确认。
                if (!fresh(latest) || !camera.isCurrent(frame.value)) {
                    interruptRecognition();
                    status(R.string.sample_face_stalled, true);
                    return;
                }
                if (error != null || result == null) {
                    interruptRecognition();
                    status(errorPrompt(error), true);
                    return;
                }
                if (enrollment) {
                    detected = frame;
                    bounds.show(result, preview, contentRect(frame.value), null);
                    shutter(samplesVerified && fresh(latest));
                    status(samplesVerified ? R.string.sample_face_clear_position : R.string.sample_face_samples_failed, false);
                    return;
                }
                boolean matched = staff != null && staff.active && staff.faceUid > 0 && connection.equals(staff.faceEndpoint);
                bounds.show(result, preview, contentRect(frame.value), matched ? staff.name : null);
                if (!matched) {
                    matches.reset();
                    status(R.string.sample_face_not_matched, true);
                    return;
                }
                boolean complete = matches.accept(staff.id, frame.capturedAt);
                status(getString(R.string.sample_face_progress, matches.count(), matches.requiredMatches()), false);
                if (complete) showIdentity(staff, connection, frame);
            });
        });
    }

    private int errorPrompt(Exception error) {
        String text = error == null || error.getMessage() == null ? "" : error.getMessage();
        if (text.contains("未检测到人脸") || text.contains("多张人脸") || text.contains("人脸坐标") || text.contains("人脸框"))
            return R.string.sample_face_position;
        return R.string.sample_face_service_failed;
    }

    private void showIdentity(SampleStaff staff, String connection, Frame frame) {
        if (getSupportFragmentManager().isStateSaved()) return;
        candidate = staff;
        // 连续确认的最后一帧就是本次凭证；弹窗打开后的实时帧不能替换它。
        candidateFrame = frame;
        candidateConnection = connection;
        candidateAt = SystemClock.elapsedRealtime();
        FaceIdentityDialog.create(staff.id, staff.name).show(getSupportFragmentManager(), IDENTITY_DIALOG);
    }

    private void retryIdentity() {
        discardCandidate();
        interruptRecognition();
        status(R.string.sample_face_position, false);
        if (resumed) startCamera();
    }

    private void discardCandidate() {
        candidate = null;
        candidateFrame = null;
        candidateConnection = null;
        androidx.fragment.app.Fragment dialog = getSupportFragmentManager().findFragmentByTag(IDENTITY_DIALOG);
        if (dialog instanceof DialogFragment) ((DialogFragment) dialog).dismissAllowingStateLoss();
    }

    private void confirmIdentity() {
        if (confirming || candidate == null) return;
        Frame frame = candidateFrame;
        if (frame == null || !camera.isCurrent(frame.value)
                || !candidateConnection.equals(SampleFaceSdk.connectionKey()) || SystemClock.elapsedRealtime() - candidateAt > 60000) {
            retryIdentity();
            status(R.string.sample_face_session_changed, true);
            return;
        }
        confirming = true;
        long id = candidate.id, personId = candidate.personId, token = session;
        long verifiedAt = System.currentTimeMillis();
        String connection = candidateConnection;
        worker.execute(() -> {
            SampleStaff selected = null;
            SampleFaceProofStore.Proof created = null;
            SampleFaceProofStore proofs = new SampleFaceProofStore(getApplicationContext());
            Exception failure = null;
            try {
                requireSession(token, connection);
                selected = SampleApplication.getInstance().store.staff(id);
                if (selected == null || !selected.active || selected.personId != personId || selected.faceUid <= 0
                        || !connection.equals(selected.faceEndpoint) || !camera.isCurrent(frame.value))
                    throw new IllegalStateException(getString(R.string.sample_face_inactive));
                ByteArrayOutputStream jpeg = new ByteArrayOutputStream();
                int width = frame.value.getWidth(), height = frame.value.getHeight();
                if (!new YuvImage(frame.value.getNv(), ImageFormat.NV21, width, height, null)
                        .compressToJpeg(new Rect(0, 0, width, height), 95, jpeg))
                    throw new java.io.IOException(getString(R.string.sample_ui_face_photo_failed));
                requireSession(token, connection);
                created = proofs.create(id, personId, connection, verifiedAt, jpeg.toByteArray());
                pendingProof = created;
                requireSession(token, connection);
            } catch (Exception error) {
                failure = error;
                if (created != null) proofs.discardUnclaimed(created.token);
            }
            SampleStaff person = selected;
            SampleFaceProofStore.Proof proof = created;
            Exception error = failure;
            main.post(() -> {
                confirming = false;
                if (!resumed || token != session || isFinishing() || isDestroyed()) {
                    discardProof(proof);
                    return;
                }
                if (error != null || proof == null) {
                    retryIdentity();
                    status(error != null && getString(R.string.sample_face_inactive).equals(error.getMessage())
                            ? R.string.sample_face_inactive : R.string.sample_face_staff_failed, true);
                    return;
                }
                if (person == null || !person.active || person.personId != personId || person.faceUid <= 0
                        || !connection.equals(person.faceEndpoint) || !connection.equals(SampleFaceSdk.connectionKey())) {
                    discardProof(proof);
                    retryIdentity();
                    status(R.string.sample_face_inactive, true);
                    return;
                }
                setResult(RESULT_OK, new Intent().putExtra(STAFF_ID, person.id).putExtra(PERSON_ID, person.personId)
                        .putExtra(NAME, person.name).putExtra(VERIFIED_AT, verifiedAt).putExtra(CONNECTION_KEY, connection)
                        .putExtra(PROOF_TOKEN, proof.token).putExtra(PROOF_SHA256, proof.sha256));
                proofDelivered = true;
                finish();
            });
        });
    }

    private void discardProof(SampleFaceProofStore.Proof proof) {
        if (proof != null)
            SampleApplication.getInstance().worker.execute(() ->
                    new SampleFaceProofStore(getApplicationContext()).discardUnclaimed(proof.token));
    }

    private void capture() {
        // 推理可能比供帧慢；点击时冻结最新完整帧，注册接口会再次核对该帧只有一张人脸。
        Frame frame = latest;
        if (!enrollment || writing || detected == null || !samplesVerified
                || !SampleFaceSdk.connectionKey().equals(samplesConnection) || !fresh(frame))
            return;
        writing = true;
        samplesVerified = false;
        shutter(false);
        samples.setEnabled(false);
        long token = session;
        String connection = SampleFaceSdk.connectionKey();
        status(R.string.sample_face_working, false);
        worker.execute(() -> {
            SampleStaff saved = null;
            Exception failure = null;
            Bitmap bitmap = null;
            try (SampleFaceSdk sdk = SampleFaceSdk.open()) {
                bitmap = PreviewSession.decode(frame.value);
                byte[] pixels = rgb(bitmap);
                requireSession(token, connection);
                saved = sdk.register(staffId, pixels, bitmap.getWidth(), bitmap.getHeight());
            } catch (Exception error) {
                failure = error;
            } finally {
                if (bitmap != null) bitmap.recycle();
            }
            SampleStaff person = saved;
            Exception error = failure;
            main.post(() -> {
                writing = false;
                if (!resumed || isFinishing() || isDestroyed()) return;
                if (token != session || !connection.equals(SampleFaceSdk.connectionKey())) {
                    // 写回执只能落原底库；恢复前台只读回真实样本，不能重发学习。
                    startCamera();
                    refreshSamples();
                    return;
                }
                interruptRecognition();
                if (person != null) {
                    samples.markCaptured(person.faceUid);
                    success(getString(R.string.sample_face_learned));
                    setResult(RESULT_OK, new Intent().putExtra(STAFF_ID, person.id));
                } else error(getString(R.string.sample_face_write_unknown));
                if (error != null) android.util.Log.w("SampleFace", "人脸学习未确认", error);
                refreshSamples();
            });
        });
    }

    private void requireSession(long token, String connection) {
        if (!resumed || token != session || !connection.equals(SampleFaceSdk.connectionKey()))
            throw new IllegalStateException(getString(R.string.sample_face_session_changed));
    }

    private void refreshSamples() {
        if (!enrollment || !resumed || writing || samplesLoading) return;
        samplesLoading = true;
        long token = session;
        String connection = SampleFaceSdk.connectionKey();
        ((TextView) findViewById(R.id.faceSamplesStatus)).setText(R.string.sample_face_samples_loading);
        worker.execute(() -> {
            List<SampleFaceSdk.FaceSample> result = null;
            SampleStaff staff = null;
            try (SampleFaceSdk sdk = SampleFaceSdk.open()) {
                if (connection.equals(sdk.key())) {
                    result = sdk.samples(staffId);
                    staff = SampleApplication.getInstance().store.staff(staffId);
                }
            } catch (Exception ignored) { /* 失败后保留重试入口，不伪造空底库。 */ }
            List<SampleFaceSdk.FaceSample> images = result;
            SampleStaff person = staff;
            main.post(() -> {
                samplesLoading = false;
                nextSamples = SystemClock.elapsedRealtime() + 5000;
                if (!resumed || isFinishing() || isDestroyed()) return;
                if (token != session || writing || !connection.equals(SampleFaceSdk.connectionKey())) {
                    nextSamples = 0;
                    return;
                }
                samplesVerified = images != null && person != null && person.active;
                samplesConnection = samplesVerified ? connection : null;
                samples.setEnabled(samplesVerified);
                if (person != null)
                    ((TextView) findViewById(R.id.faceTitle)).setText(person.name);
                View empty = findViewById(R.id.faceSamplesEmpty);
                TextView emptyText = findViewById(R.id.faceSamplesEmptyText);
                TextView emptyHint = findViewById(R.id.faceSamplesEmptyHint);
                if (samplesVerified) {
                    samples.replace(images, connection);
                    emptyText.setText(R.string.sample_face_learning_empty);
                    emptyHint.setText(R.string.sample_face_learning_empty_hint);
                    empty.setVisibility(images.isEmpty() ? View.VISIBLE : View.GONE);
                    findViewById(R.id.faceSamples).setVisibility(images.isEmpty() ? View.GONE : View.VISIBLE);
                    ((TextView) findViewById(R.id.faceSamplesStatus)).setText(getString(R.string.sample_face_samples_count, images.size()));
                } else {
                    samples.replace(new ArrayList<>(), connection);
                    emptyText.setText(R.string.sample_face_learning_unavailable);
                    emptyHint.setText(R.string.sample_face_learning_retry_hint);
                    empty.setVisibility(View.VISIBLE);
                    findViewById(R.id.faceSamples).setVisibility(View.GONE);
                    ((TextView) findViewById(R.id.faceSamplesStatus)).setText(R.string.sample_face_samples_title);
                    shutter(false);
                }
                findViewById(R.id.faceSamplesClear).setEnabled(samplesVerified && !images.isEmpty());
            });
        });
    }

    private void removeSample(long uid) {
        if (!samplesVerified || writing || !SampleFaceSdk.connectionKey().equals(samplesConnection))
            return;
        confirmOperation(getString(R.string.sample_face_sample_delete), getString(R.string.sample_face_sample_delete_confirm), () -> changeSamples(uid));
    }

    private void clearSamples() {
        if (!samplesVerified || writing || !SampleFaceSdk.connectionKey().equals(samplesConnection) || samples.getItemCount() == 0)
            return;
        confirmOperation(getString(R.string.sample_face_samples_clear), getString(R.string.sample_face_samples_clear_confirm), () -> changeSamples(0));
    }

    private void changeSamples(long uid) {
        if (!resumed || writing || !samplesVerified || !SampleFaceSdk.connectionKey().equals(samplesConnection))
            return;
        writing = true;
        samplesVerified = false;
        samples.setEnabled(false);
        shutter(false);
        long token = session;
        String connection = SampleFaceSdk.connectionKey();
        worker.execute(() -> {
            Exception failure = null;
            try (SampleFaceSdk sdk = SampleFaceSdk.open()) {
                requireSession(token, connection);
                if (uid == 0) sdk.clearSamples(staffId);
                else sdk.removeSample(staffId, uid);
            } catch (Exception error) {
                failure = error;
            }
            Exception error = failure;
            main.post(() -> {
                writing = false;
                if (!resumed || isFinishing() || isDestroyed()) return;
                if (token != session || !connection.equals(SampleFaceSdk.connectionKey())) {
                    startCamera();
                    refreshSamples();
                    return;
                }
                if (error != null) error(getString(R.string.sample_face_write_unknown));
                refreshSamples();
            });
        });
    }

    private void confirmOperation(String title, String message, Runnable action) {
        new AlertDialog(title, message, getString(R.string.sample_face_confirm), getString(R.string.sample_face_cancel),
                new AlertConfirmDialogListener() {
                    public void onConfirm() {
                        action.run();
                    }

                    public void onCancel() {
                    }
                }).show(getSupportFragmentManager(), "confirm");
    }

    private void previewSample(SampleFaceSdk.FaceSample sample) {
        if (!writing && samplesVerified && SampleFaceSdk.connectionKey().equals(samplesConnection)
                && sample.imageAvailable && getSupportFragmentManager().findFragmentByTag("face-image") == null)
            FaceImageDialog.create(sample.imageUrl, samplesConnection).show(getSupportFragmentManager(), "face-image");
    }

    private void switchCamera() {
        if (writing || candidate != null || getSupportFragmentManager().findFragmentByTag("faceCamera") != null)
            return;
        stopCamera();
        List<String> labels = new ArrayList<>(), ids = new ArrayList<>();
        for (String type : new String[]{CameraController.UVC, CameraController.CAMERA2}) {
            camera.selectType(type);
            for (CameraDeviceInfo device : camera.getDevices()) {
                labels.add(getString(CameraController.UVC.equals(type) ? R.string.sample_face_usb_camera : R.string.sample_face_builtin_camera, device.label));
                ids.add(type + "|" + device.id);
            }
        }
        if (ids.isEmpty()) {
            status(R.string.sample_face_camera_missing, true);
            return;
        }
        ChoiceDialog.create(getString(R.string.sample_face_switch_camera), "faceCamera", labels.toArray(new String[0]), ids.toArray(new String[0]))
                .persistSelection().show(getSupportFragmentManager(), "faceCamera");
    }

    private void shutter(boolean enabled) {
        View shutter = findViewById(R.id.faceShutter);
        if (shutter != null) {
            shutter.setEnabled(enabled);
            shutter.setAlpha(enabled ? 1f : .4f);
        }
    }

    private void status(int text, boolean warning) {
        status(getString(text), warning);
    }

    private void status(String text, boolean warning) {
        TextView status = findViewById(R.id.faceStatus);
        status.setText(text);
        status.setVisibility(enrollment ? View.VISIBLE : View.GONE);
        TextView progress = findViewById(R.id.faceProgress);
        progress.setText(text);
        progress.setTextColor(warning ? 0xFFFF4D4F : matches.count() > 0 ? 0xFF32D583 : 0xFFFFFFFF);
        progress.setVisibility(enrollment ? View.GONE : View.VISIBLE);
    }

    private RectF contentRect(CameraFrame frame) {
        float width = preview.getWidth(), height = preview.getHeight();
        float scale = Math.min(width / frame.getWidth(), height / frame.getHeight());
        float imageWidth = frame.getWidth() * scale, imageHeight = frame.getHeight() * scale;
        return new RectF((width - imageWidth) / 2, (height - imageHeight) / 2, (width + imageWidth) / 2, (height + imageHeight) / 2);
    }

    private static byte[] rgb(Bitmap bitmap) {
        int count = Math.multiplyExact(bitmap.getWidth(), bitmap.getHeight());
        int[] pixels = new int[count];
        bitmap.getPixels(pixels, 0, bitmap.getWidth(), 0, 0, bitmap.getWidth(), bitmap.getHeight());
        byte[] rgb = new byte[Math.multiplyExact(count, 3)];
        for (int i = 0, offset = 0; i < count; i++) {
            int pixel = pixels[i];
            rgb[offset++] = (byte) (pixel >> 16);
            rgb[offset++] = (byte) (pixel >> 8);
            rgb[offset++] = (byte) pixel;
        }
        return rgb;
    }

    @Override
    public void onRequestPermissionsResult(int request, String[] permissions, int[] result) {
        super.onRequestPermissionsResult(request, permissions, result);
        if (request != 75) return;
        if (result.length > 0 && result[0] == PackageManager.PERMISSION_GRANTED) startCamera();
        else status(R.string.sample_face_camera_permission, true);
    }

    @Override
    protected void onPause() {
        resumed = false;
        main.removeCallbacks(tick);
        stopCamera();
        discardCandidate();
        super.onPause();
    }

    @Override
    public void onBackPressed() {
        if (!writing && !confirming) super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        worker.shutdownNow();
        if (!proofDelivered) discardProof(pendingProof);
        if (samples != null) samples.close();
        main.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private static final class Frame {
        final CameraFrame value;
        final long capturedAt;

        Frame(CameraFrame value, long capturedAt) {
            this.value = value;
            this.capturedAt = capturedAt;
        }
    }
}
