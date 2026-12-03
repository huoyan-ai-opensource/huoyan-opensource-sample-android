package cc.huoyan.sample.ui;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import cc.huoyan.sample.R;
import cc.huoyan.sample.sdk.SampleFaceSdk;

/**
 * 页面持有的真实人脸头像加载器，连接变化和列表复用都使旧请求失效。
 */
public final class FaceAvatarLoader implements AutoCloseable {
    private final ExecutorService worker = Executors.newFixedThreadPool(2);
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<ImageView, Future<?>> requests = new WeakHashMap<>();
    private final Map<ImageView, Object> tokens = new WeakHashMap<>();
    private final LruCache<String, Bitmap> cache = new LruCache<String, Bitmap>(4 * 1024 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value.getByteCount();
        }
    };
    private boolean closed;
    private long generation;

    public void bind(ImageView view, long staffId, boolean enrolled) {
        Future<?> old = requests.remove(view);
        if (old != null) old.cancel(true);
        view.setBackgroundResource(R.drawable.sample_staff_avatar_circle);
        view.setClipToOutline(true);
        view.setScaleType(ImageView.ScaleType.CENTER_CROP);
        view.setImageResource(R.drawable.sample_staff_avatar);
        view.setContentDescription(view.getContext().getString(R.string.sample_face_avatar));
        Object token = new Object();
        tokens.put(view, token);
        if (closed || !enrolled || staffId <= 0) return;
        String connection = SampleFaceSdk.connectionKey();
        String key = connection + ":" + staffId;
        Bitmap cached = cache.get(key);
        if (cached != null) {
            view.setImageBitmap(cached);
            return;
        }
        long requested = generation;
        requests.put(view, worker.submit(() -> {
            Bitmap image = null;
            try (SampleFaceSdk sdk = SampleFaceSdk.open()) {
                if (!connection.equals(sdk.key())) return;
                List<SampleFaceSdk.FaceSample> samples = sdk.samples(staffId);
                SampleFaceSdk.FaceSample first = null;
                for (SampleFaceSdk.FaceSample sample : samples)
                    if (sample.imageAvailable && (first == null || sample.uid < first.uid))
                        first = sample;
                if (first != null) image = readImage(first.imageUrl, 256);
            } catch (Exception ignored) {
                // 没有实际样本或原图不可用时保留默认头像，不拿别人的样本替代。
            }
            Bitmap result = image;
            main.post(() -> {
                if (closed || requested != generation || !connection.equals(SampleFaceSdk.connectionKey())) {
                    if (result != null) result.recycle();
                    return;
                }
                if (result != null) cache.put(key, result);
                if (tokens.get(view) == token) {
                    if (result != null) view.setImageBitmap(result);
                    requests.remove(view);
                }
            });
        }));
    }

    static Bitmap readImage(String address, int maxDimension) throws Exception {
        URL url = new URL(address);
        if (!"http".equals(url.getProtocol()) && !"https".equals(url.getProtocol()))
            throw new IllegalArgumentException("人脸样本地址无效");
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setConnectTimeout(4000);
        connection.setReadTimeout(4000);
        try {
            if (connection.getResponseCode() != 200)
                throw new IllegalStateException("人脸样本原图不可用");
            byte[] data;
            try (InputStream input = connection.getInputStream(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192];
                int count;
                while ((count = input.read(buffer)) >= 0) {
                    if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                    if (output.size() + count > 16 * 1024 * 1024)
                        throw new IllegalStateException("人脸原图过大");
                    output.write(buffer, 0, count);
                }
                data = output.toByteArray();
            }
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, options);
            if (options.outWidth <= 0 || options.outHeight <= 0)
                throw new IllegalStateException("人脸原图解码失败");
            options.inSampleSize = 1;
            while (options.outWidth / options.inSampleSize > maxDimension || options.outHeight / options.inSampleSize > maxDimension)
                options.inSampleSize *= 2;
            options.inJustDecodeBounds = false;
            return BitmapFactory.decodeByteArray(data, 0, data.length, options);
        } finally {
            connection.disconnect();
        }
    }

    public void clear() {
        generation++;
        for (Future<?> request : requests.values()) request.cancel(true);
        requests.clear();
        tokens.clear();
        cache.evictAll();
        main.removeCallbacksAndMessages(null);
    }

    @Override
    public void close() {
        closed = true;
        clear();
        worker.shutdownNow();
    }
}
