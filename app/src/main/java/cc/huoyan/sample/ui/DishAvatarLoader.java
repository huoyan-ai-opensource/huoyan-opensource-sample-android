package cc.huoyan.sample.ui;

import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.IOException;
import java.net.URI;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.CancellationException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.function.BooleanSupplier;

import cc.huoyan.sample.R;
import cc.huoyan.sample.SampleApplication;
import cc.huoyan.sample.sdk.SampleSdk;
import cc.huoyan.sdk.client.HuoyanSdkClient;
import cc.huoyan.sdk.client.model.ItemClazzImage;
import cc.huoyan.sdk.client.model.ItemClazzImagePage;

/**
 * 菜品列表只展示所属分类最早可用的学习小图，页面离开后旧请求不再回写。
 */
public final class DishAvatarLoader implements AutoCloseable {
    public interface PageReader {
        ItemClazzImagePage listImages(String clazz, int page, int size) throws Exception;
    }

    public interface Source {
        String connectionKey();

        PageReader open(String expectedConnection) throws Exception;
    }

    private final Source source;
    private final ThreadPoolExecutor worker = (ThreadPoolExecutor) Executors.newFixedThreadPool(2);
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<ImageView, Future<?>> requests = new WeakHashMap<>();
    private final Map<ImageView, Object> tokens = new WeakHashMap<>();
    private final Map<String, ItemClazzImage> samples = new HashMap<>();
    private final LruCache<String, Bitmap> cache = new LruCache<String, Bitmap>(4 * 1024 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value.getByteCount();
        }
    };
    private volatile long generation;
    private volatile boolean closed;

    public DishAvatarLoader() {
        this(new Source() {
            @Override
            public String connectionKey() {
                return SampleApplication.getInstance().sdk.connectionKey();
            }

            @Override
            public PageReader open(String expectedConnection) throws Exception {
                SampleSdk sdk = SampleApplication.getInstance().sdk;
                if (!expectedConnection.equals(sdk.connectionKey()))
                    throw new CancellationException();
                HuoyanSdkClient client = sdk.model();
                if (!expectedConnection.equals(sdk.connectionKey()))
                    throw new CancellationException();
                // 客户端由应用持有；一次查询固定该实例，不能逐页切换到另一个 SDK。
                return client::listImages;
            }
        });
    }

    public DishAvatarLoader(Source source) {
        this.source = source;
    }

    public void bind(ImageView view, String clazz) {
        unbind(view);
        if (closed || clazz == null || !clazz.matches("[A-Za-z0-9]{1,50}")) return;
        String connection = source.connectionKey();
        String classKey = connection + "\n" + clazz;
        Object token = new Object();
        tokens.put(view, token);
        boolean known = samples.containsKey(classKey);
        ItemClazzImage sample = samples.get(classKey);
        if (known && sample == null) return;
        Bitmap cached = sample == null ? null : cache.get(imageKey(connection, clazz, sample));
        if (cached != null) {
            show(view, cached);
            return;
        }
        long requested = generation;
        requests.put(view, worker.submit(() -> {
            ItemClazzImage first = sample;
            Bitmap bitmap = null;
            boolean ownsBitmap = false;
            boolean resolved = known;
            try {
                BooleanSupplier current = () -> current(requested, connection);
                checkCurrent(current);
                if (!known) {
                    first = earliest(source.open(connection), clazz, current);
                    resolved = true;
                }
                checkCurrent(current);
                if (first != null) {
                    bitmap = cache.get(imageKey(connection, clazz, first));
                    if (bitmap == null) {
                        bitmap = FaceAvatarLoader.readImage(first.getImageUrl(), 256);
                        ownsBitmap = bitmap != null;
                    }
                }
            } catch (Exception ignored) {
                // 缺图或 SDK 不可用时保留默认图，不使用留样照片或其他菜品的样本。
            }
            ItemClazzImage resultSample = first;
            Bitmap result = bitmap;
            boolean release = ownsBitmap;
            boolean resultResolved = resolved;
            main.post(() -> {
                if (!current(requested, connection)) {
                    if (release && result != null) result.recycle();
                    return;
                }
                if (resultResolved) samples.put(classKey, resultSample);
                if (result != null) cache.put(imageKey(connection, clazz, resultSample), result);
                if (tokens.get(view) == token) {
                    if (result != null) show(view, result);
                    requests.remove(view);
                }
            });
        }));
    }

    /**
     * SDK 按 UID 升序分页；首个含可用图片的页面即可确定最早的小图。
     */
    public static ItemClazzImage earliest(PageReader reader, String clazz, BooleanSupplier current) throws Exception {
        for (int page = 1; page > 0; page++) {
            checkCurrent(current);
            ItemClazzImagePage result = reader.listImages(clazz, page, 24);
            checkCurrent(current);
            if (result == null || result.getCode() != 0)
                throw new IOException(result == null ? "菜品样本未收到回执" : result.getReason());
            if (result.getCurrent() != page || result.getPages() < 0
                    || result.getItems().isEmpty() && page < result.getPages())
                throw new IOException("菜品样本分页异常");
            ItemClazzImage first = null;
            for (ItemClazzImage item : result.getItems()) {
                if (item != null && item.getUid() > 0 && item.isImageAvailable() && isHttpUrl(item.getImageUrl())
                        && (first == null || item.getUid() < first.getUid())) first = item;
            }
            if (first != null || page >= result.getPages()) return first;
        }
        throw new IOException("菜品样本分页异常");
    }

    private static boolean isHttpUrl(String address) {
        try {
            URI uri = new URI(address == null ? "" : address);
            return ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                    && uri.getHost() != null;
        } catch (Exception ignored) {
            return false;
        }
    }

    private static void checkCurrent(BooleanSupplier current) {
        if (Thread.currentThread().isInterrupted() || !current.getAsBoolean())
            throw new CancellationException();
    }

    private boolean current(long requested, String connection) {
        return !closed && requested == generation && connection.equals(source.connectionKey());
    }

    private static String imageKey(String connection, String clazz, ItemClazzImage sample) {
        return connection + "\n" + clazz + "\n" + sample.getUid() + "\n" + sample.getImageUrl();
    }

    private static void show(ImageView view, Bitmap bitmap) {
        view.setImageBitmap(bitmap);
        view.setContentDescription(view.getContext().getString(R.string.sample_dish_avatar));
    }

    public void unbind(ImageView view) {
        Future<?> old = requests.remove(view);
        if (old != null) old.cancel(true);
        worker.purge();
        tokens.remove(view);
        view.setBackgroundResource(R.drawable.sample_staff_avatar_circle);
        view.setClipToOutline(true);
        view.setScaleType(ImageView.ScaleType.CENTER_CROP);
        view.setImageResource(R.drawable.sample_dish_avatar);
        view.setContentDescription(view.getContext().getString(R.string.sample_dish_avatar_default));
    }

    public void clear() {
        generation++;
        for (ImageView view : tokens.keySet()) {
            view.setImageResource(R.drawable.sample_dish_avatar);
            view.setContentDescription(view.getContext().getString(R.string.sample_dish_avatar_default));
        }
        for (Future<?> request : requests.values()) request.cancel(true);
        requests.clear();
        worker.purge();
        tokens.clear();
        samples.clear();
        cache.evictAll();
    }

    @Override
    public void close() {
        closed = true;
        clear();
        worker.shutdownNow();
    }
}
