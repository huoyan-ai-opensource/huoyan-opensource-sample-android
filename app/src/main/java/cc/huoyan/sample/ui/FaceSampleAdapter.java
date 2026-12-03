package cc.huoyan.sample.ui;

import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;
import java.util.function.LongConsumer;

import cc.huoyan.sample.R;
import cc.huoyan.sample.sdk.SampleFaceSdk;

/**
 * 人脸学习样本网格，显示真实 UID 与原图；删除必须由所属页面确认。
 */
final class FaceSampleAdapter extends RecyclerView.Adapter<FaceSampleAdapter.Holder> implements AutoCloseable {
    private final List<SampleFaceSdk.FaceSample> images = new ArrayList<>();
    private final Set<Long> captured = new HashSet<>();
    private final LongConsumer remove;
    private final Consumer<SampleFaceSdk.FaceSample> preview;
    private final ExecutorService loader = Executors.newFixedThreadPool(2);
    private final Handler main = new Handler(Looper.getMainLooper());
    private final LruCache<String, Bitmap> cache = new LruCache<String, Bitmap>(8 * 1024 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value.getByteCount();
        }
    };
    private boolean closed;
    private boolean enabled;
    private String connectionKey;

    FaceSampleAdapter(LongConsumer remove, Consumer<SampleFaceSdk.FaceSample> preview) {
        this.remove = remove;
        this.preview = preview;
    }

    void replace(List<SampleFaceSdk.FaceSample> next, String key) {
        if (!key.equals(connectionKey)) captured.clear();
        images.clear();
        images.addAll(next);
        connectionKey = key;
        notifyDataSetChanged();
    }

    void setEnabled(boolean value) {
        enabled = value;
        notifyDataSetChanged();
    }

    void markCaptured(long uid) {
        captured.add(uid);
    }

    @Override
    public Holder onCreateViewHolder(ViewGroup parent, int type) {
        return new Holder(LayoutInflater.from(parent.getContext()).inflate(R.layout.sample_face_sample, parent, false));
    }

    @Override
    public void onBindViewHolder(Holder holder, int position) {
        if (holder.request != null) holder.request.cancel(true);
        SampleFaceSdk.FaceSample sample = images.get(position);
        String key = connectionKey + ":" + sample.uid + ":" + sample.imageUrl;
        holder.image.setTag(key);
        holder.image.setImageDrawable(null);
        holder.image.setContentDescription(holder.itemView.getContext().getString(R.string.sample_face_sample_description, sample.uid));
        holder.itemView.findViewById(R.id.newPicture).setVisibility(captured.contains(sample.uid) ? View.VISIBLE : View.GONE);
        View delete = holder.itemView.findViewById(R.id.del);
        delete.setEnabled(enabled);
        delete.setAlpha(enabled ? 1f : .4f);
        delete.setOnClickListener(v -> {
            if (enabled) remove.accept(sample.uid);
        });
        holder.image.setOnClickListener(v -> {
            if (sample.imageAvailable) preview.accept(sample);
        });
        if (!sample.imageAvailable) return;
        Bitmap saved = cache.get(key);
        if (saved != null) {
            holder.image.setImageBitmap(saved);
            return;
        }
        String endpoint = connectionKey;
        holder.request = loader.submit(() -> {
            Bitmap bitmap = null;
            try {
                bitmap = FaceAvatarLoader.readImage(sample.imageUrl, 384);
            } catch (Exception ignored) { /* 图片失败仍保留真实样本删除入口。 */ }
            Bitmap result = bitmap;
            main.post(() -> {
                if (closed || !endpoint.equals(SampleFaceSdk.connectionKey())) {
                    if (result != null) result.recycle();
                    return;
                }
                if (result == null) return;
                cache.put(key, result);
                if (key.equals(holder.image.getTag())) holder.image.setImageBitmap(result);
            });
        });
    }

    @Override
    public void onViewRecycled(Holder holder) {
        if (holder.request != null) holder.request.cancel(true);
        holder.image.setTag(null);
        holder.image.setImageDrawable(null);
    }

    @Override
    public int getItemCount() {
        return images.size();
    }

    @Override
    public void close() {
        closed = true;
        loader.shutdownNow();
        main.removeCallbacksAndMessages(null);
        cache.evictAll();
    }

    static final class Holder extends RecyclerView.ViewHolder {
        final ImageView image;
        Future<?> request;

        Holder(View view) {
            super(view);
            image = view.findViewById(R.id.img);
        }
    }
}
