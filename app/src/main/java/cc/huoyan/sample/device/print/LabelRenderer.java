package cc.huoyan.sample.device.print;

import android.graphics.*;

import com.google.zxing.*;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.oned.Code128Writer;

import cc.huoyan.sample.domain.SampleRecord;
import cc.huoyan.sample.common.AppText;
import cc.huoyan.sample.R;

import java.util.*;

/**
 * 固定的食品留样标签模板；字体按打印点数定义，不随页面布局改变。
 */
public final class LabelRenderer {
    private LabelRenderer() {
    }

    public static Bitmap render(SampleRecord row) {
        int width = 320;
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(Color.BLACK);
        paint.setTextSize(18);
        List<String> lines = new ArrayList<>();
        for (String field : new String[]{AppText.text(R.string.sample_core_message_133) + row.stall, AppText.text(R.string.sample_core_message_134) + AppText.meal(row.meal), AppText.text(R.string.sample_core_message_135) + row.chef,
                AppText.text(R.string.sample_core_message_136) + row.dish, AppText.text(R.string.sample_core_message_137) + row.grams + " g", AppText.text(R.string.sample_core_message_138) + row.time(), AppText.text(R.string.sample_core_message_139) + row.operator}) {
            while (!field.isEmpty()) {
                int count = paint.breakText(field, true, width - 24, null);
                if (count == 0) count = 1;
                lines.add(field.substring(0, count));
                field = field.substring(count);
            }
        }
        int height = 70 + lines.size() * 25 + 105;
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(Color.WHITE);
        paint.setTextSize(24);
        paint.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        paint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText(AppText.text(R.string.sample_core_message_140), width / 2f, 36, paint);
        paint.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        paint.setTextSize(18);
        paint.setTextAlign(Paint.Align.LEFT);
        int y = 68;
        for (String line : lines) {
            canvas.drawText(line, 12, y, paint);
            y += 25;
        }
        Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
        hints.put(EncodeHintType.MARGIN, 20);
        BitMatrix code = new Code128Writer().encode(row.id, BarcodeFormat.CODE_128, width, 66, hints);
        paint.setAntiAlias(false);
        for (int py = 0; py < code.getHeight(); py++)
            for (int px = 0; px < code.getWidth(); px++)
                if (code.get(px, py)) canvas.drawPoint(px, y + py, paint);
        paint.setAntiAlias(true);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(14);
        canvas.drawText(row.id, width / 2f, y + 85, paint);
        return bitmap;
    }
}

