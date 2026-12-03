package cc.huoyan.sample.ui;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

import androidx.recyclerview.widget.RecyclerView;

import cc.huoyan.sample.R;
import cc.huoyan.sdk.client.model.ItemClazzImage;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.LongConsumer;

/**
 * 复用识物样本卡片；缩略图仅从 SDK 返回的地址读取。
 */
final class LearningPictureAdapter extends RecyclerView.Adapter<LearningPictureAdapter.Holder> {
    private final List<ItemClazzImage> images = new ArrayList<>();
    private final Set<Long> captured = new HashSet<>();
    private final LongConsumer remove;
    private final ThreadPoolExecutor loader = (ThreadPoolExecutor) Executors.newFixedThreadPool(2);
    private final Handler main = new Handler(Looper.getMainLooper());
    private final LruCache<String, Bitmap> cache = new LruCache<String, Bitmap>(8 * 1024 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value.getByteCount();
        }
    };
    private boolean closed;

    LearningPictureAdapter(LongConsumer remove) {
        this.remove = remove;
    }

    void replace(List<ItemClazzImage> next) {
        images.clear();
        images.addAll(next);
        notifyDataSetChanged();
    }

    void markCaptured(long uid) {
        captured.add(uid);
    }

    long[] capturedIds() {
        long[] result = new long[captured.size()];
        int i = 0;
        for (long uid : captured) result[i++] = uid;
        return result;
    }

    void restoreCaptured(long[] ids) {
        if (ids != null) for (long uid : ids) captured.add(uid);
    }

    void clearCaptured() {
        captured.clear();
    }

    @Override
    public Holder onCreateViewHolder(ViewGroup parent, int type) {
        return new Holder(LayoutInflater.from(parent.getContext()).inflate(R.layout.sample_learn_picture, parent, false));
    }

    @Override
    public void onBindViewHolder(Holder holder, int position) {
        if (holder.request != null) holder.request.cancel(true);
        loader.purge();
        ItemClazzImage image = images.get(position);
        holder.picture.setImageDrawable(null);
        holder.picture.setContentDescription(holder.itemView.getContext().getString(image.isImageAvailable()
                ? R.string.sample_ui_learned_image_description : R.string.sample_ui_missing_image_description, image.getUid()));
        holder.itemView.findViewById(R.id.newPicture).setVisibility(captured.contains(image.getUid()) ? View.VISIBLE : View.GONE);
        holder.itemView.findViewById(R.id.del).setOnClickListener(v -> remove.accept(image.getUid()));
        String key = image.getUid() + ":" + image.getImageUrl();
        holder.picture.setTag(key);
        if (!image.isImageAvailable()) return;
        Bitmap cached = cache.get(key);
        if (cached != null) {
            holder.picture.setImageBitmap(cached);
            return;
        }
        holder.request = loader.submit(() -> {
            Bitmap bitmap = null;
            try {
                byte[] bytes = read(image.getImageUrl());
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inJustDecodeBounds = true;
                BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
                if (options.outWidth <= 0 || options.outHeight <= 0) return;
                options.inSampleSize = 1;
                while (options.outWidth / options.inSampleSize > 384 || options.outHeight / options.inSampleSize > 384)
                    options.inSampleSize *= 2;
                options.inJustDecodeBounds = false;
                bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
            } catch (Exception ignored) { /* 图片不可用时保留样本及删除入口，不能伪造原图。 */ }
            Bitmap result = bitmap;
            main.post(() -> {
                if (closed || result == null) return;
                cache.put(key, result);
                if (key.equals(holder.picture.getTag())) holder.picture.setImageBitmap(result);
            });
        });
    }

    private static byte[] read(String address) throws Exception {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setConnectTimeout(4000);
        connection.setReadTimeout(4000);
        try {
            if (connection.getResponseCode() != 200)
                throw new IllegalStateException("样本图片读取失败");
            try (InputStream input = connection.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                    if (out.size() + count > 16 * 1024 * 1024)
                        throw new IllegalStateException("样本原图过大");
                    out.write(buffer, 0, count);
                }
                return out.toByteArray();
            }
        } finally {
            connection.disconnect();
        }
    }

    @Override
    public void onViewRecycled(Holder holder) {
        if (holder.request != null) holder.request.cancel(true);
        loader.purge();
        holder.picture.setTag(null);
        holder.picture.setImageDrawable(null);
    }

    @Override
    public int getItemCount() {
        return images.size();
    }

    void close() {
        closed = true;
        loader.shutdownNow();
        main.removeCallbacksAndMessages(null);
        cache.evictAll();
    }

    static final class Holder extends RecyclerView.ViewHolder {
        final ImageView picture;
        Future<?> request;

        Holder(View root) {
            super(root);
            picture = root.findViewById(R.id.img);
        }
    }
}
