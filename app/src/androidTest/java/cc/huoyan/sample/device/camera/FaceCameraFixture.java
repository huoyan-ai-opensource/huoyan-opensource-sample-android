package cc.huoyan.sample.device.camera;

import android.os.Handler;
import android.os.Looper;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 只输出合成 NV21 色块，不打开系统相机、不保存照片的测试驱动。
 */
public final class FaceCameraFixture implements CameraSource, AutoCloseable {
    public static final int WIDTH = 64;
    public static final int HEIGHT = 48;
    public final AtomicInteger starts = new AtomicInteger();
    public final AtomicInteger stops = new AtomicInteger();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final CameraController camera = CameraController.getInstance();
    private final Field sourceField;
    private final Object previousSource;
    private Callback callback;
    private boolean opened;
    private volatile boolean pausedFrames;
    private volatile int luma = 120;

    private final Runnable frames = new Runnable() {
        @Override
        public void run() {
            if (!opened) return;
            if (!pausedFrames && callback != null) {
                byte[] pixels = new byte[WIDTH * HEIGHT * 3 / 2];
                Arrays.fill(pixels, 0, WIDTH * HEIGHT, (byte) luma);
                Arrays.fill(pixels, WIDTH * HEIGHT, pixels.length, (byte) 128);
                callback.frame(pixels, WIDTH, HEIGHT);
            }
            main.postDelayed(this, 100);
        }
    };

    /**
     * 调用方须在主线程安装，且已把 face 与全局相机类型都设为 CAMERA2。
     */
    public FaceCameraFixture() throws Exception {
        camera.stopCamera();
        sourceField = CameraController.class.getDeclaredField("source");
        sourceField.setAccessible(true);
        previousSource = sourceField.get(camera);
        sourceField.set(camera, this);
    }

    public void pauseFrames(boolean paused) {
        pausedFrames = paused;
    }

    /**
     * 改变后续帧的像素，以区分匹配帧和确认按钮点击时的新帧。
     */
    public void luma(int value) {
        if (value < 16 || value > 235) throw new IllegalArgumentException("隔离相机亮度超出范围");
        luma = value;
    }

    @Override
    public List<CameraDeviceInfo> devices() {
        return Collections.singletonList(new CameraDeviceInfo("isolated-face-camera", "隔离合成相机"));
    }

    @Override
    public List<CameraSize> sizes() {
        return Collections.singletonList(new CameraSize(WIDTH, HEIGHT));
    }

    @Override
    public String id() {
        return "isolated-face-camera";
    }

    @Override
    public void start(AutoFitTextureView preview, Callback target) {
        main.removeCallbacks(frames);
        preview.setAspectRatio(WIDTH, HEIGHT);
        callback = target;
        opened = true;
        starts.incrementAndGet();
        main.post(frames);
    }

    @Override
    public void stop() {
        opened = false;
        callback = null;
        stops.incrementAndGet();
        main.removeCallbacks(frames);
    }

    @Override
    public boolean open() {
        return opened;
    }

    @Override
    public boolean opening() {
        return false;
    }

    @Override
    public void mirror(boolean enabled) {
    }

    @Override
    public void close() throws Exception {
        camera.stopCamera();
        sourceField.set(camera, previousSource);
        main.removeCallbacksAndMessages(null);
    }
}
