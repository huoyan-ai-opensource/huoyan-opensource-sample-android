package cc.huoyan.sample.device.camera;

import android.graphics.Bitmap;
import android.graphics.PointF;
import android.graphics.Rect;

import java.util.List;

import cc.huoyan.sample.data.SPManager;

/**
 * 识别区域裁剪：学习与识别都只使用框内画面，与识物 App 口径一致。
 */
public final class RecognizeAreaCrop {

    private RecognizeAreaCrop() {
    }

    /**
     * 按已保存的识别区域裁出画面；区域接近整幅时直接返回原图。
     */
    public static Bitmap crop(Bitmap source) {
        if (source == null) return null;
        Rect rect = areaFor(source.getWidth(), source.getHeight());
        int width = rect.width();
        int height = rect.height();
        if (width <= 0 || height <= 0) return source;
        // 大于 98% 视为全画幅，不复制
        if (width >= source.getWidth() * 0.98f && height >= source.getHeight() * 0.98f)
            return source;
        Bitmap cropped = Bitmap.createBitmap(source, rect.left, rect.top, width, height);
        return cropped == null ? source : cropped;
    }

    /**
     * 当前识别区域外接矩形（像素坐标）。
     */
    public static Rect areaFor(int width, int height) {
        return rect(SPManager.getInstance().getRecognizeArea(width, height));
    }

    /**
     * 四点转外接矩形，并夹紧到画面内。
     */
    private static Rect rect(RecognizeAreaEntity area) {
        List<PointF> points = area == null ? null : area.getPoints();
        if (points == null || points.size() != 4) return new Rect(0, 0, 0, 0);
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        for (PointF point : points) {
            minX = Math.min(minX, point.x);
            minY = Math.min(minY, point.y);
            maxX = Math.max(maxX, point.x);
            maxY = Math.max(maxY, point.y);
        }
        int left = Math.max(0, Math.round(minX));
        int top = Math.max(0, Math.round(minY));
        int right = Math.min(area.getWidth(), Math.round(maxX));
        int bottom = Math.min(area.getHeight(), Math.round(maxY));
        if (right <= left || bottom <= top) return new Rect(0, 0, 0, 0);
        return new Rect(left, top, right, bottom);
    }
}
