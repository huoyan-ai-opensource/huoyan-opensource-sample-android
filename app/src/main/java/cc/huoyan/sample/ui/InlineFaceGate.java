package cc.huoyan.sample.ui;

import android.Manifest;
import android.content.pm.PackageManager;
import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.YuvImage;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import cc.huoyan.sample.R;
import cc.huoyan.sample.SampleApplication;
import cc.huoyan.sample.data.RecognitionSettings;
import cc.huoyan.sample.data.SPManager;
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
 * 留样登记页内嵌的人脸核验步骤控制器：复用 face 独立相机参数，
 * 识别匹配后原地展示圆形头像与姓名人工确认，确认后生成一次性完整帧凭证交给留样流程。
 */
final class InlineFaceGate {
    interface Listener {
        void onOperatorVerified(SampleStaff staff, long verifiedAt, String connectionKey, SampleFaceProofStore.Proof proof);

        void onManualPickRequested();
    }

    private static final long FRAME_FRESHNESS = 1500L;
    private final MainActivity activity;
    private final View root;
    private final AutoFitTextureView preview;
    private final FaceBoundsView bounds;
    private final TextView progressText;
    private final TextView guideText;
    private final View candidateBox;
    private final View spacer;
    private final View confirmActions;
    private final ImageView avatarView;
    private final TextView nameView;
    private final Listener listener;
    private final CameraController camera = CameraController.getInstance();
    private final String cameraListenerKey = "inline-face-" + UUID.randomUUID();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final FaceAvatarLoader avatarLoader = new FaceAvatarLoader();

    private ConsecutiveFaceMatch matches = new ConsecutiveFaceMatch(RecognitionSettings.faceConfirmations());
    private volatile boolean active;
    private volatile long session;
    private volatile Frame latest;
    private boolean detecting;
    private boolean confirming;
    private long nextDetection;
    private String activeConnection;
    private SampleStaff candidate;
    private Frame candidateFrame;
    private String candidateConnection;
    private long candidateAt;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!active) return;
            if (activeConnection != null && !activeConnection.equals(SampleFaceSdk.connectionKey())) {
                resetCandidate();
                stopCamera();
                startCamera();
                setProgress(R.string.sample_face_session_changed);
            }
            if (candidate == null && activeConnection != null) {
                Frame live = latest;
                if (!fresh(live)) {
                    if (matches.count() > 0) matches.reset();
                    bounds.show(null, preview, null, null);
                    setProgress(R.string.sample_face_stalled);
                } else if (!detecting && !confirming && SystemClock.elapsedRealtime() >= nextDetection
                        && activity.getSupportFragmentManager().findFragmentByTag("inlineFaceCamera") == null) {
                    detect(live);
                }
            }
            main.postDelayed(this, 250);
        }
    };

    InlineFaceGate(MainActivity activity, View root, Listener listener) {
        this.activity = activity;
        this.root = root;
        this.listener = listener;
        this.preview = root.findViewById(R.id.inlineFacePreview);
        this.preview.setFitInside(true);
        this.bounds = root.findViewById(R.id.inlineFaceBounds);
        this.progressText = root.findViewById(R.id.inlineFaceProgress);
        this.guideText = root.findViewById(R.id.inlineFaceGuide);
        this.candidateBox = root.findViewById(R.id.inlineFaceCandidateBox);
        this.spacer = root.findViewById(R.id.inlineFaceSpacer);
        this.confirmActions = root.findViewById(R.id.inlineFaceConfirmActions);
        this.avatarView = root.findViewById(R.id.inlineFaceAvatar);
        this.nameView = root.findViewById(R.id.inlineFaceName);

        root.findViewById(R.id.inlineFaceConfirm).setOnClickListener(v -> confirmCandidate());
        root.findViewById(R.id.inlineFaceRetry).setOnClickListener(v -> retry());
        root.findViewById(R.id.inlineFaceSwitchCamera).setOnClickListener(v -> switchCamera());
        root.findViewById(R.id.inlineFaceManualPick).setOnClickListener(v -> {
            if (!confirming) listener.onManualPickRequested();
        });
    }

    boolean isActive() {
        return active;
    }

    /**
     * 进入内嵌人脸核验步骤；调用前由宿主先释放物料相机。
     */
    void start() {
        if (active) return;
        active = true;
        session++;
        matches = new ConsecutiveFaceMatch(RecognitionSettings.faceConfirmations());
        resetCandidate();
        root.setVisibility(View.VISIBLE);
        setProgress(R.string.sample_face_position);
        if (activity.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            activity.requestPermissions(new String[]{Manifest.permission.CAMERA}, 72);
            return;
        }
        startCamera();
        main.removeCallbacks(tick);
        main.post(tick);
    }

    /**
     * 相机权限授予后启动人脸预览。
     */
    void onCameraPermissionGranted() {
        if (!active) return;
        startCamera();
        main.removeCallbacks(tick);
        main.post(tick);
    }

    /**
     * 退出内嵌人脸核验步骤并彻底释放人脸相机。
     */
    void stop() {
        if (!active) {
            root.setVisibility(View.GONE);
            return;
        }
        active = false;
        session++;
        detecting = false;
        confirming = false;
        main.removeCallbacks(tick);
        resetCandidate();
        stopCamera();
        root.setVisibility(View.GONE);
    }

    /**
     * 页面销毁时释放后台线程与头像缓存。
     */
    void destroy() {
        stop();
        avatarLoader.close();
        worker.shutdownNow();
    }

    /**
     * 应用用户选择的相机并重启人脸预览。
     */
    void applyCameraChoice(String selected) {
        if (!active) return;
        if (selected != null && selected.contains("|")) {
            int split = selected.indexOf('|');
            String type = selected.substring(0, split), id = selected.substring(split + 1);
            SPManager prefs = SPManager.getInstance();
            prefs.putString("face_camera_type", type);
            prefs.putString("face_camera_id", id);
        }
        startCamera();
    }

    void onCameraDialogDismissed() {
        if (active && activeConnection == null) startCamera();
    }

    private void startCamera() {
        stopCamera();
        if (!active) return;
        activeConnection = SampleFaceSdk.connectionKey();
        if (DevicePreferences.prepareCamera("face", camera).isEmpty()) {
            activeConnection = null;
            setProgress(R.string.sample_face_camera_missing);
            return;
        }
        camera.addListener(cameraListenerKey, value -> latest = new Frame(value, SystemClock.elapsedRealtime()));
        camera.bind(preview);
    }

    private void stopCamera() {
        latest = null;
        activeConnection = null;
        camera.removeListener(cameraListenerKey);
        camera.unbind(preview);
        bounds.show(null, preview, null, null);
    }

    private boolean fresh(Frame frame) {
        return frame != null && camera.isCurrent(frame.value)
                && SystemClock.elapsedRealtime() - frame.at <= FRAME_FRESHNESS;
    }

    private void detect(Frame frame) {
        detecting = true;
        long token = session;
        String connection = activeConnection;
        worker.execute(() -> {
            float[] box = null;
            SampleStaff person = null;
            Exception failure = null;
            try (SampleFaceSdk sdk = SampleFaceSdk.open()) {
                if (!connection.equals(sdk.key()))
                    throw new IllegalStateException(activity.getString(R.string.sample_face_session_changed));
                SampleFaceSdk.FaceRecognition recognition = sdk.detectAndIdentify(frame.value);
                box = recognition.bounds;
                SampleFaceSdk.FaceMatch match = recognition.match;
                if (match != null && match.matched)
                    person = SampleApplication.getInstance().store.staffByPersonId(match.personId);
            } catch (Exception e) {
                failure = e;
            }
            float[] result = box;
            SampleStaff staff = person;
            Exception error = failure;
            main.post(() -> {
                detecting = false;
                nextDetection = SystemClock.elapsedRealtime() + 260;
                if (!active || token != session || !connection.equals(SampleFaceSdk.connectionKey())) return;
                if (error != null || result == null) {
                    matches.reset();
                    bounds.show(null, preview, null, null);
                    String msg = error == null || error.getMessage() == null ? "" : error.getMessage();
                    if (msg.contains("未检测到人脸") || msg.contains("多张人脸") || msg.contains("人脸坐标") || msg.contains("人脸框") || msg.isEmpty())
                        setProgress(R.string.sample_face_position);
                    else setProgress(R.string.sample_face_service_failed);
                    return;
                }
                boolean matched = staff != null && staff.active && staff.faceUid > 0 && connection.equals(staff.faceEndpoint);
                bounds.show(result, preview, contentRect(frame.value), matched ? staff.name : null);
                if (!matched) {
                    matches.reset();
                    setProgress(R.string.sample_face_not_matched);
                    return;
                }
                boolean confirmed = matches.accept(staff.id, frame.at);
                setProgressText(activity.getString(R.string.sample_face_progress,
                        matches.count(), matches.requiredMatches()));
                if (confirmed) showCandidate(staff, connection, frame);
            });
        });
    }

    private RectF contentRect(CameraFrame frame) {
        float viewWidth = preview.getWidth();
        float viewHeight = preview.getHeight();
        int frameWidth = frame.getWidth();
        int frameHeight = frame.getHeight();
        if (viewWidth <= 0 || viewHeight <= 0 || frameWidth <= 0 || frameHeight <= 0)
            return new RectF(0, 0, viewWidth, viewHeight);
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
        return new RectF((viewWidth - width) / 2f, (viewHeight - height) / 2f,
                (viewWidth + width) / 2f, (viewHeight + height) / 2f);
    }

    private void showCandidate(SampleStaff staff, String connection, Frame frame) {
        candidate = staff;
        candidateFrame = frame;
        candidateConnection = connection;
        candidateAt = SystemClock.elapsedRealtime();
        nameView.setText(staff.name);
        avatarLoader.bind(avatarView, staff.id, staff.faceUid > 0);
        candidateBox.setVisibility(View.VISIBLE);
        confirmActions.setVisibility(View.VISIBLE);
        spacer.setVisibility(View.GONE);
        guideText.setVisibility(View.GONE);
        setProgress(R.string.sample_face_confirm_identity);
    }

    private void resetCandidate() {
        candidate = null;
        candidateFrame = null;
        candidateConnection = null;
        matches.reset();
        candidateBox.setVisibility(View.GONE);
        confirmActions.setVisibility(View.GONE);
        spacer.setVisibility(View.VISIBLE);
        guideText.setVisibility(View.VISIBLE);
    }

    private void retry() {
        if (confirming) return;
        resetCandidate();
        setProgress(R.string.sample_face_position);
        if (active && activeConnection == null) startCamera();
    }

    private void confirmCandidate() {
        if (confirming || candidate == null) return;
        Frame frame = candidateFrame;
        if (frame == null || !camera.isCurrent(frame.value)
                || !candidateConnection.equals(SampleFaceSdk.connectionKey())
                || SystemClock.elapsedRealtime() - candidateAt > 60_000L) {
            retry();
            setProgress(R.string.sample_face_session_changed);
            return;
        }
        confirming = true;
        long id = candidate.id, personId = candidate.personId, token = session;
        long verifiedAt = System.currentTimeMillis();
        String connection = candidateConnection;
        setProgress(R.string.sample_operator_checking);
        worker.execute(() -> {
            SampleStaff selected = null;
            SampleFaceProofStore.Proof created = null;
            SampleFaceProofStore proofs = new SampleFaceProofStore(activity.getApplicationContext());
            Exception failure = null;
            try {
                if (!active || token != session || !connection.equals(SampleFaceSdk.connectionKey()))
                    throw new IllegalStateException(activity.getString(R.string.sample_face_session_changed));
                selected = SampleApplication.getInstance().store.staff(id);
                if (selected == null || !selected.active || selected.personId != personId || selected.faceUid <= 0
                        || !connection.equals(selected.faceEndpoint) || !camera.isCurrent(frame.value))
                    throw new IllegalStateException(activity.getString(R.string.sample_face_inactive));
                ByteArrayOutputStream jpeg = new ByteArrayOutputStream();
                int width = frame.value.getWidth(), height = frame.value.getHeight();
                if (!new YuvImage(frame.value.getNv(), ImageFormat.NV21, width, height, null)
                        .compressToJpeg(new Rect(0, 0, width, height), 95, jpeg))
                    throw new java.io.IOException(activity.getString(R.string.sample_ui_face_photo_failed));
                created = proofs.create(id, personId, connection, verifiedAt, jpeg.toByteArray());
            } catch (Exception e) {
                failure = e;
                if (created != null) proofs.discardUnclaimed(created.token);
            }
            SampleStaff person = selected;
            SampleFaceProofStore.Proof proof = created;
            Exception error = failure;
            main.post(() -> {
                confirming = false;
                if (!active || token != session || activity.isFinishing() || activity.isDestroyed()) {
                    if (proof != null) SampleApplication.getInstance().worker.execute(() ->
                            new SampleFaceProofStore(activity.getApplicationContext()).discardUnclaimed(proof.token));
                    return;
                }
                if (error != null || proof == null || person == null) {
                    retry();
                    setProgressText(error != null && error.getMessage() != null
                            ? error.getMessage() : activity.getString(R.string.sample_face_staff_failed));
                    return;
                }
                stop();
                listener.onOperatorVerified(person, verifiedAt, connection, proof);
            });
        });
    }

    private void switchCamera() {
        if (confirming || candidate != null
                || activity.getSupportFragmentManager().findFragmentByTag("inlineFaceCamera") != null)
            return;
        stopCamera();
        List<String> labels = new ArrayList<>(), ids = new ArrayList<>();
        for (String type : new String[]{CameraController.UVC, CameraController.CAMERA2}) {
            camera.selectType(type);
            for (CameraDeviceInfo device : camera.getDevices()) {
                labels.add(activity.getString(CameraController.UVC.equals(type)
                        ? R.string.sample_face_usb_camera : R.string.sample_face_builtin_camera, device.label));
                ids.add(type + "|" + device.id);
            }
        }
        if (ids.isEmpty()) {
            setProgress(R.string.sample_face_camera_missing);
            return;
        }
        ChoiceDialog.create(activity.getString(R.string.sample_face_switch_camera), "inlineFaceCamera",
                        labels.toArray(new String[0]), ids.toArray(new String[0]))
                .persistSelection().show(activity.getSupportFragmentManager(), "inlineFaceCamera");
    }

    private void setProgress(int resId) {
        progressText.setText(resId);
    }

    private void setProgressText(String text) {
        progressText.setText(text);
    }

    private static final class Frame {
        final CameraFrame value;
        final long at;

        Frame(CameraFrame value, long at) {
            this.value = value;
            this.at = at;
        }
    }
}
