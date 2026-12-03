package cc.huoyan.sample.ui;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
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
import cc.huoyan.sample.SampleApplication;
import cc.huoyan.sample.common.AppText;

/**
 * 查看保存到这条留样的识别原图；读取与校验在后台，关闭后不交付过期位图。
 */
public final class SampleEvidenceDialog extends DialogFragment {
    private ExecutorService worker;
    private Bitmap bitmap;

    public static SampleEvidenceDialog create(String recordId) {
        return create(recordId, false);
    }

    public static SampleEvidenceDialog create(String recordId, boolean face) {
        SampleEvidenceDialog dialog = new SampleEvidenceDialog();
        Bundle args = new Bundle();
        args.putString("recordId", recordId);
        args.putBoolean("face", face);
        dialog.setArguments(args);
        return dialog;
    }

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup parent, Bundle state) {
        View root = inflater.inflate(R.layout.sample_evidence_preview, parent, false);
        root.findViewById(R.id.sampleEvidenceClose).setOnClickListener(v -> dismiss());
        TextView status = root.findViewById(R.id.sampleEvidenceStatus);
        String recordId = requireArguments().getString("recordId", "");
        boolean face = requireArguments().getBoolean("face");
        ((TextView) root.findViewById(R.id.sampleEvidenceTitle)).setText(face
                ? R.string.sample_face_evidence_title : R.string.sample_evidence_title);
        root.findViewById(R.id.sampleEvidenceImage).setContentDescription(getString(face
                ? R.string.sample_face_evidence_view : R.string.sample_evidence_view));
        cc.huoyan.sample.data.SampleStore store = SampleApplication.getInstance().store;
        ExecutorService request = Executors.newSingleThreadExecutor();
        worker = request;
        request.execute(() -> {
            Bitmap image = null;
            String failure = null;
            try {
                byte[] jpeg = face ? store.faceEvidence(recordId) : store.evidence(recordId);
                BitmapFactory.Options size = new BitmapFactory.Options();
                size.inJustDecodeBounds = true;
                BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, size);
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inSampleSize = 1;
                while (size.outWidth / options.inSampleSize > 2048 || size.outHeight / options.inSampleSize > 2048)
                    options.inSampleSize *= 2;
                image = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, options);
                if (image == null) failure = getString(R.string.sample_evidence_unavailable);
            } catch (Exception error) {
                failure = error.getMessage();
            }
            Bitmap result = image;
            String message = failure;
            new Handler(Looper.getMainLooper()).post(() -> {
                if (!isAdded() || getView() != root || worker != request) {
                    if (result != null) result.recycle();
                    return;
                }
                bitmap = result;
                if (result == null)
                    status.setText(message == null || message.isEmpty() ? getString(R.string.sample_evidence_unavailable) : AppText.diagnostic(message));
                else {
                    ((ImageView) root.findViewById(R.id.sampleEvidenceImage)).setImageBitmap(result);
                    status.setVisibility(View.GONE);
                }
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
            ((ImageView) getView().findViewById(R.id.sampleEvidenceImage)).setImageDrawable(null);
        if (bitmap != null) bitmap.recycle();
        bitmap = null;
        super.onDestroyView();
    }
}
