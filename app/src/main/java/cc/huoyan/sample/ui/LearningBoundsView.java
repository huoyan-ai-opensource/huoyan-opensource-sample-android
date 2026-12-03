package cc.huoyan.sample.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.View;

import java.util.Collections;
import java.util.List;

import cc.huoyan.sample.R;

/**
 * 预览检测框：坐标为整帧归一化比例，绘制时映射到预览控件内的实际画面区域（忽略黑边）。
 */
public final class LearningBoundsView extends View {
    private List<float[]> boxes = Collections.emptyList();
    private View preview;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelBackground = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint labelPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private String label = "";
    /**
     * 画面在控件内的实际矩形；null 表示贴合控件。
     */
    private RectF content;

    public LearningBoundsView(Context context, AttributeSet attrs) {
        super(context, attrs);
        paint.setColor(0xFFFFFFFF);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(getResources().getDimension(R.dimen.dp_1));
        labelBackground.setColor(0xD9293A51);
        labelPaint.setColor(0xFFFFFFFF);
        labelPaint.setTextSize(getResources().getDimension(R.dimen.sp_8));
    }

    /**
     * 当前识别名称只作图片标注，学习预览沿用无标签的检测框。
     */
    void setLabel(String label) {
        this.label = label == null ? "" : label;
        invalidate();
    }

    void show(List<float[]> boxes, View preview) {
        show(boxes, preview, null);
    }

    /**
     * @param boxes   整帧归一化框（x, y, w, h）
     * @param preview 预览控件
     * @param content 画面在控件内的像素矩形，null 表示无黑边
     */
    void show(List<float[]> boxes, View preview, RectF content) {
        this.boxes = boxes == null ? Collections.emptyList() : boxes;
        this.preview = preview;
        this.content = content;
        if (this.boxes.isEmpty()) label = "";
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (preview == null) return;
        float left = preview.getLeft();
        float top = preview.getTop();
        float width = preview.getWidth();
        float height = preview.getHeight();
        if (content != null) {
            left += content.left;
            top += content.top;
            width = content.width();
            height = content.height();
        }
        for (float[] box : boxes) {
            float boxLeft = left + box[0] * width, boxTop = top + box[1] * height;
            canvas.drawRect(boxLeft, boxTop,
                    left + (box[0] + box[2]) * width, top + (box[1] + box[3]) * height, paint);
            if (!label.isEmpty()) drawLabel(canvas, label, boxLeft, boxTop);
        }
    }

    private void drawLabel(Canvas canvas, String text, float left, float top) {
        float padding = getResources().getDimension(R.dimen.dp_3);
        String visible = TextUtils.ellipsize(text, labelPaint,
                Math.max(1, getWidth() - padding * 2), TextUtils.TruncateAt.END).toString();
        Paint.FontMetrics metrics = labelPaint.getFontMetrics();
        float labelWidth = labelPaint.measureText(visible) + padding * 2;
        float labelHeight = metrics.descent - metrics.ascent + padding * 2;
        float x = Math.max(0, Math.min(left, getWidth() - labelWidth));
        float y = top >= labelHeight ? top - labelHeight : Math.max(0, top);
        float radius = getResources().getDimension(R.dimen.receipt_corner_control);
        canvas.drawRoundRect(x, y, x + labelWidth, y + labelHeight, radius, radius, labelBackground);
        canvas.drawText(visible, x + padding, y + padding - metrics.ascent, labelPaint);
    }
}
