package cc.huoyan.sample.ui;

import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.fragment.app.DialogFragment;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import cc.huoyan.sample.R;
import cc.huoyan.sample.sdk.SampleFaceSdk;

/**
 * 仅显示 SDK 返回的真实样本原图，关闭后不交付过期图片。
 */
public final class FaceImageDialog extends DialogFragment {
    private ExecutorService worker;
    private Bitmap bitmap;

    static FaceImageDialog create(String url, String connectionKey) {
        FaceImageDialog dialog = new FaceImageDialog();
        Bundle args = new Bundle();
        args.putString("url", url);
        args.putString("connectionKey", connectionKey);
        dialog.setArguments(args);
        return dialog;
    }

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup parent, Bundle state) {
        View root = inflater.inflate(R.layout.sample_face_image_preview, parent, false);
        root.findViewById(R.id.faceImageClose).setOnClickListener(v -> dismiss());
        TextView status = root.findViewById(R.id.faceImageStatus);
        String connection = requireArguments().getString("connectionKey", "");
        String address = requireArguments().getString("url", "");
        ExecutorService request = Executors.newSingleThreadExecutor();
        worker = request;
        request.execute(() -> {
            Bitmap image = null;
            try {
                if (connection.equals(SampleFaceSdk.connectionKey()))
                    image = FaceAvatarLoader.readImage(address, 1024);
            } catch (Exception ignored) {
                // 不用其他样本替代失败原图。
            }
            Bitmap result = image;
            new Handler(Looper.getMainLooper()).post(() -> {
                if (!isAdded() || getView() != root || worker != request) {
                    if (result != null) result.recycle();
                    return;
                }
                if (!connection.equals(SampleFaceSdk.connectionKey())) {
                    if (result != null) result.recycle();
                    status.setText(R.string.sample_face_session_changed);
                    return;
                }
                bitmap = result;
                if (result != null) {
                    ((ImageView) root.findViewById(R.id.faceImagePreview)).setImageBitmap(result);
                    status.setVisibility(View.GONE);
                } else status.setText(R.string.sample_face_image_missing);
            });
        });
        return root;
    }

    @Override
    public void onStart() {
        super.onStart();
        Window window = requireDialog().getWindow();
        if (window == null) return;
        window.setBackgroundDrawableResource(android.R.color.transparent);
        int inset = getResources().getDimensionPixelSize(R.dimen.dp_16);
        window.setLayout(Math.min(getResources().getDimensionPixelSize(R.dimen.dp_360), getResources().getDisplayMetrics().widthPixels - inset),
                Math.min(getResources().getDimensionPixelSize(R.dimen.dp_320), getResources().getDisplayMetrics().heightPixels - inset));
    }

    @Override
    public void onDestroyView() {
        if (worker != null) worker.shutdownNow();
        worker = null;
        if (getView() != null)
            ((ImageView) getView().findViewById(R.id.faceImagePreview)).setImageDrawable(null);
        if (bitmap != null) bitmap.recycle();
        bitmap = null;
        super.onDestroyView();
    }
}
