package cc.huoyan.sample.ui;

import cc.huoyan.sample.R;
import cc.huoyan.sample.common.AppText;

import android.graphics.*;
import android.os.SystemClock;

import java.io.ByteArrayOutputStream;
import java.util.UUID;

import cc.huoyan.sample.data.SPManager;
import cc.huoyan.sample.device.camera.*;

/**
 * 预览只由当前可见页面持有；拍照冻结当前代次的帧并在后台解码。
 */
final class PreviewSession {
    private final CameraController camera = CameraController.getInstance();
    private final AutoFitTextureView view;
    private final String key = "preview-" + UUID.randomUUID();
    private volatile CameraFrame frame;
    private volatile long received;

    PreviewSession(AutoFitTextureView view) {
        this.view = view;
        view.setFitInside(true);
    }

    void start() {
        stop();
        if (cc.huoyan.sample.device.DevicePreferences.prepareCamera("material", camera).isEmpty())
            return;
        camera.addListener(key, value -> {
            frame = value;
            received = SystemClock.elapsedRealtime();
        });
        camera.bind(view);
    }

    CameraFrame snapshot() {
        CameraFrame value = frame;
        if (value == null || !camera.isCurrent(value) || SystemClock.elapsedRealtime() - received > 1500)
            throw new IllegalStateException(AppText.text(R.string.sample_ui_camera_frame_missing));
        return value;
    }

    boolean fresh() {
        try {
            snapshot();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    static Bitmap decode(CameraFrame frame) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (!new YuvImage(frame.getNv(), ImageFormat.NV21, frame.getWidth(), frame.getHeight(), null).compressToJpeg(new Rect(0, 0, frame.getWidth(), frame.getHeight()), 95, out))
            throw new IllegalStateException(AppText.text(R.string.sample_ui_camera_encode_failed));
        byte[] bytes = out.toByteArray();
        Bitmap image = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
        if (image == null)
            throw new IllegalStateException(AppText.text(R.string.sample_ui_camera_decode_failed));
        return image;
    }

    void stop() {
        frame = null;
        camera.removeListener(key);
        camera.unbind(view);
    }
}
