package cc.huoyan.sample.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.View;

import cc.huoyan.sample.R;

/**
 * 人脸框使用原图归一化坐标，按完整等比预览映射，保留姓名标签和边界裁剪。
 */
public final class FaceBoundsView extends View {
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint background = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint label = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private float[] bounds;
    private View preview;
    private RectF content;
    private String name;

    public FaceBoundsView(Context context, AttributeSet attrs) {
        super(context, attrs);
        stroke.setColor(0xFF32D583);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(getResources().getDimension(R.dimen.dp_1));
        background.setColor(0xE61B2638);
        label.setColor(0xFFFFFFFF);
        label.setTextSize(getResources().getDimension(R.dimen.sp_9));
        label.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
    }

    public void show(float[] bounds, View preview, RectF content, String name) {
        this.bounds = bounds == null ? null : bounds.clone();
        this.preview = preview;
        this.content = content == null ? null : new RectF(content);
        this.name = name;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (bounds == null || preview == null || content == null) return;
        RectF area = new RectF(content);
        area.offset(preview.getLeft() - getLeft(), preview.getTop() - getTop());
        RectF box = new RectF(area.left + bounds[0] * area.width(), area.top + bounds[1] * area.height(),
                area.left + (bounds[0] + bounds[2]) * area.width(), area.top + (bounds[1] + bounds[3]) * area.height());
        int save = canvas.save();
        canvas.clipRect(area);
        canvas.drawRect(box, stroke);
        if (!TextUtils.isEmpty(name)) {
            float inset = getResources().getDimension(R.dimen.dp_4);
            Paint.FontMetrics font = label.getFontMetrics();
            String text = TextUtils.ellipsize(name, label, Math.max(0, area.width() - inset * 2), TextUtils.TruncateAt.END).toString();
            float width = label.measureText(text) + inset * 2;
            float height = font.bottom - font.top + inset;
            float left = Math.max(area.left, Math.min(box.centerX() - width / 2, area.right - width));
            float top = Math.max(area.top, Math.min(box.top - height, area.bottom - height));
            float corner = getResources().getDimension(R.dimen.receipt_corner_control);
            canvas.drawRoundRect(left, top, left + width, top + height, corner, corner, background);
            canvas.drawText(text, left + inset, top + inset / 2 - font.top, label);
        }
        canvas.restoreToCount(save);
    }
}
