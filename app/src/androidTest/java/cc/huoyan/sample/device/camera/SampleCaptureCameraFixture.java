package cc.huoyan.sample.device.camera;

import android.os.Handler;
import android.os.Looper;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 留样回归使用逐帧变化的合成像素，验证保存的是锁定帧而不是确认时的新画面。
 */
public final class SampleCaptureCameraFixture implements CameraSource, AutoCloseable {
    public static final int WIDTH = 64;
    public static final int HEIGHT = 48;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final CameraController camera = CameraController.getInstance();
    private final Field sourceField;
    private final Object previousSource;
    private final AtomicInteger sequence = new AtomicInteger();
    private Callback callback;
    private boolean opened;

    private final Runnable frames = new Runnable() {
        @Override
        public void run() {
            if (!opened) return;
            int current = sequence.incrementAndGet();
            byte[] pixels = new byte[WIDTH * HEIGHT * 3 / 2];
            for (int y = 0; y < HEIGHT; y++)
                for (int x = 0; x < WIDTH; x++)
                    pixels[y * WIDTH + x] = (byte) (40 + (x * 2 + y + current * 9) % 170);
            Arrays.fill(pixels, WIDTH * HEIGHT, pixels.length, (byte) 128);
            Callback target = callback;
            if (target != null) target.frame(pixels, WIDTH, HEIGHT);
            main.postDelayed(this, 100);
        }
    };

    public SampleCaptureCameraFixture() throws Exception {
        camera.stopCamera();
        sourceField = CameraController.class.getDeclaredField("source");
        sourceField.setAccessible(true);
        previousSource = sourceField.get(camera);
        sourceField.set(camera, this);
    }

    @Override
    public List<CameraDeviceInfo> devices() {
        return Collections.singletonList(new CameraDeviceInfo(id(), "隔离留样相机"));
    }

    @Override
    public List<CameraSize> sizes() {
        return Collections.singletonList(new CameraSize(WIDTH, HEIGHT));
    }

    @Override
    public String id() {
        return "isolated-sample-capture";
    }

    @Override
    public void start(AutoFitTextureView preview, Callback target) {
        main.removeCallbacks(frames);
        preview.setAspectRatio(WIDTH, HEIGHT);
        callback = target;
        opened = true;
        main.post(frames);
    }

    @Override
    public void stop() {
        opened = false;
        callback = null;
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
