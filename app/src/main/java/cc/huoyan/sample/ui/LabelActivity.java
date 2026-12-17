package cc.huoyan.sample.ui;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.widget.*;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import cc.huoyan.sample.R;
import cc.huoyan.sample.SampleApplication;
import cc.huoyan.sample.common.AppText;
import cc.huoyan.sample.domain.SampleRecord;

/**
 * 已保存留样的识别图片、资料及显式补打。
 */
public final class LabelActivity extends ScreenActivity {
    private SampleRecord record;
    private boolean automaticPrintHandled;
    private Bitmap evidenceBitmap;
    private boolean evidenceLoading;
    private long evidenceRequest;
    private Bitmap faceEvidenceBitmap;
    private boolean faceEvidenceLoading;
    private long faceEvidenceRequest;
    private final ExecutorService imageWorker = Executors.newSingleThreadExecutor();

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        automaticPrintHandled = state != null && state.getBoolean("automaticPrintHandled");
        setContentView(R.layout.sample_label);
        ((TextView) findViewById(R.id.navTitle)).setText(R.string.sample_records_label_title);
        TextView back = findViewById(R.id.navBack);
        back.setText(getIntent().getBooleanExtra("fromSampling", false)
                ? R.string.sample_records_back_sampling : R.string.sample_records_back_list);
        back.setOnClickListener(v -> onBackPressed());
        findViewById(R.id.labelEvidenceImage).setOnClickListener(v -> {
            if (record != null && evidenceBitmap != null)
                SampleEvidenceDialog.create(record.id).show(getSupportFragmentManager(), "sampleEvidence");
        });
        findViewById(R.id.labelEvidenceRetry).setOnClickListener(v -> {
            if (record != null && !evidenceLoading) loadEvidence(record);
        });
        findViewById(R.id.labelFaceEvidenceImage).setOnClickListener(v -> {
            if (record != null && faceEvidenceBitmap != null)
                SampleEvidenceDialog.create(record.id, true).show(getSupportFragmentManager(), "sampleFaceEvidence");
        });
        findViewById(R.id.labelFaceEvidenceRetry).setOnClickListener(v -> {
            if (record != null && !faceEvidenceLoading) loadFaceEvidence(record);
        });
        TextView home = findViewById(R.id.navAction);
        home.setText(R.string.sample_records_home);
        home.setVisibility(android.view.View.VISIBLE);
        home.setOnClickListener(v -> startActivity(new android.content.Intent(this, HomeActivity.class).addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP | android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)));
        findViewById(R.id.printLabel).setOnClickListener(v -> {
            if (record != null && !busy)
                SamplePrintDialog.show(getSupportFragmentManager(), record.id, false);
        });
        String id = getIntent().getStringExtra("id");
        task(getString(R.string.sample_records_loading_label), () -> SampleApplication.getInstance().store.get(id), row -> {
            record = row;
            renderDetails();
            loadEvidence(row);
            loadFaceEvidence(row);
            if (getIntent().getBooleanExtra("autoPrint", false) && !automaticPrintHandled) {
                automaticPrintHandled = true;
                SamplePrintDialog.show(getSupportFragmentManager(), row.id, true);
            }
        });
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        state.putBoolean("automaticPrintHandled", automaticPrintHandled);
        super.onSaveInstanceState(state);
    }

    private void renderDetails() {
        detail(R.id.labelDish, getString(R.string.sample_records_dish), record.dish);
        detail(R.id.labelGrams, getString(R.string.sample_records_weight), record.grams + " g");
        detail(R.id.labelStall, getString(R.string.sample_records_stall), record.stall);
        detail(R.id.labelMeal, getString(R.string.sample_records_meal), AppText.meal(record.meal));
        detail(R.id.labelChef, getString(R.string.sample_records_chef), record.chef);
        detail(R.id.labelOperator, getString(R.string.sample_records_operator), record.operator);
        detail(R.id.labelOperatorSource, getString(R.string.sample_operator_source),
                getString("face".equals(record.operatorSource) ? R.string.sample_operator_face_source : R.string.sample_operator_manual_source));
        detail(R.id.labelTime, getString(R.string.sample_records_time), record.time());
        detail(R.id.labelBarcode, getString(R.string.sample_records_barcode), record.id);
    }

    private void detail(int id, String label, String value) {
        android.view.View field = findViewById(id);
        ((TextView) field.findViewById(R.id.detailFieldLabel)).setText(label);
        ((TextView) field.findViewById(R.id.detailFieldValue)).setText(value);
    }

    private void loadEvidence(SampleRecord expected) {
        long request = ++evidenceRequest;
        ImageView photo = findViewById(R.id.labelEvidenceImage);
        photo.setVisibility(android.view.View.GONE);
        photo.setImageDrawable(null);
        if (evidenceBitmap != null) evidenceBitmap.recycle();
        evidenceBitmap = null;
        if (expected.evidencePath == null || expected.evidencePath.isEmpty()) {
            evidenceLoading = false;
            showEvidencePlaceholder(R.string.sample_evidence_empty, false, false);
            return;
        }
        evidenceLoading = true;
        showEvidencePlaceholder(R.string.sample_evidence_loading, true, false);
        cc.huoyan.sample.data.SampleStore store = SampleApplication.getInstance().store;
        imageWorker.execute(() -> {
            Bitmap image = null;
            try {
                byte[] jpeg = store.evidence(expected.id);
                BitmapFactory.Options size = new BitmapFactory.Options();
                size.inJustDecodeBounds = true;
                BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, size);
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inSampleSize = 1;
                while (size.outWidth / options.inSampleSize > 1536 || size.outHeight / options.inSampleSize > 1536)
                    options.inSampleSize *= 2;
                image = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, options);
            } catch (Exception ignored) {
                // 图片缺失或校验失败统一显示可重试空态，不用其他记录的照片替代。
            }
            Bitmap result = image;
            runOnUiThread(() -> {
                if (isDestroyed() || isFinishing() || record != expected || evidenceRequest != request) {
                    if (result != null) result.recycle();
                    return;
                }
                evidenceLoading = false;
                evidenceBitmap = result;
                if (result == null)
                    showEvidencePlaceholder(R.string.sample_evidence_unavailable, false, true);
                else {
                    photo.setImageBitmap(result);
                    photo.setVisibility(android.view.View.VISIBLE);
                    findViewById(R.id.labelEvidenceEmpty).setVisibility(android.view.View.GONE);
                }
            });
        });
    }

    private void showEvidencePlaceholder(int message, boolean loading, boolean retry) {
        findViewById(R.id.labelEvidenceEmpty).setVisibility(android.view.View.VISIBLE);
        findViewById(R.id.labelEvidenceEmptyIcon).setVisibility(loading ? android.view.View.GONE : android.view.View.VISIBLE);
        ((TextView) findViewById(R.id.labelEvidenceStatus)).setText(message);
        findViewById(R.id.labelEvidenceDescription).setVisibility(retry ? android.view.View.VISIBLE : android.view.View.GONE);
        findViewById(R.id.labelEvidenceRetry).setVisibility(retry ? android.view.View.VISIBLE : android.view.View.GONE);
    }

    private void loadFaceEvidence(SampleRecord expected) {
        long request = ++faceEvidenceRequest;
        ImageView photo = findViewById(R.id.labelFaceEvidenceImage);
        photo.setVisibility(android.view.View.GONE);
        photo.setImageDrawable(null);
        if (faceEvidenceBitmap != null) faceEvidenceBitmap.recycle();
        faceEvidenceBitmap = null;
        boolean available = expected.faceEvidencePath != null && !expected.faceEvidencePath.isEmpty();
        findViewById(R.id.labelFaceEvidenceCard).setVisibility(android.view.View.VISIBLE);
        if (!available) {
            faceEvidenceLoading = false;
            showFaceEvidencePlaceholder(R.string.sample_face_evidence_none, false, false);
            return;
        }
        faceEvidenceLoading = true;
        showFaceEvidencePlaceholder(R.string.sample_evidence_loading, true, false);
        cc.huoyan.sample.data.SampleStore store = SampleApplication.getInstance().store;
        imageWorker.execute(() -> {
            Bitmap image = null;
            try {
                byte[] jpeg = store.faceEvidence(expected.id);
                BitmapFactory.Options size = new BitmapFactory.Options();
                size.inJustDecodeBounds = true;
                BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, size);
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inSampleSize = 1;
                while (size.outWidth / options.inSampleSize > 1536 || size.outHeight / options.inSampleSize > 1536)
                    options.inSampleSize *= 2;
                image = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, options);
            } catch (Exception ignored) {
                // 只能展示这次留样确认的人脸整图，文件不可用时不能拿头像补齐。
            }
            Bitmap result = image;
            runOnUiThread(() -> {
                if (isDestroyed() || isFinishing() || record != expected || faceEvidenceRequest != request) {
                    if (result != null) result.recycle();
                    return;
                }
                faceEvidenceLoading = false;
                faceEvidenceBitmap = result;
                if (result == null)
                    showFaceEvidencePlaceholder(R.string.sample_evidence_unavailable, false, true);
                else {
                    photo.setImageBitmap(result);
                    photo.setVisibility(android.view.View.VISIBLE);
                    findViewById(R.id.labelFaceEvidenceEmpty).setVisibility(android.view.View.GONE);
                }
            });
        });
    }

    private void showFaceEvidencePlaceholder(int message, boolean loading, boolean retry) {
        findViewById(R.id.labelFaceEvidenceEmpty).setVisibility(android.view.View.VISIBLE);
        findViewById(R.id.labelFaceEvidenceEmptyIcon).setVisibility(loading ? android.view.View.GONE : android.view.View.VISIBLE);
        ((TextView) findViewById(R.id.labelFaceEvidenceStatus)).setText(message);
        findViewById(R.id.labelFaceEvidenceRetry).setVisibility(retry ? android.view.View.VISIBLE : android.view.View.GONE);
    }

    @Override
    protected void onDestroy() {
        evidenceRequest++;
        faceEvidenceRequest++;
        imageWorker.shutdownNow();
        ((ImageView) findViewById(R.id.labelEvidenceImage)).setImageDrawable(null);
        if (evidenceBitmap != null) evidenceBitmap.recycle();
        ((ImageView) findViewById(R.id.labelFaceEvidenceImage)).setImageDrawable(null);
        if (faceEvidenceBitmap != null) faceEvidenceBitmap.recycle();
        super.onDestroy();
    }
}

