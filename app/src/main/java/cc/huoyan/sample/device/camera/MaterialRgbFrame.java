package cc.huoyan.sample.device.camera;

import android.graphics.Bitmap;
import android.graphics.Rect;

/**
 * 相机同帧的 RGB888，用于 AIDL、检测框裁图和画面预览。
 */
public final class MaterialRgbFrame {
    public final byte[] pixels;
    public final int width;
    public final int height;

    private MaterialRgbFrame(byte[] pixels, int width, int height) {
        this.pixels = pixels;
        this.width = width;
        this.height = height;
    }

    /**
     * 使用已有 RGA/CPU 原尺寸转换，调用后不再借用相机源数据。
     */
    public static MaterialRgbFrame fromCamera(CameraFrame frame) {
        Nv21Rgb.Frame rgb = Nv21Rgb.convert(frame.getNv(), frame.getWidth(), frame.getHeight(), 0);
        return new MaterialRgbFrame(rgb.pixels, rgb.width, rgb.height);
    }

    /**
     * 保留与原位图路径相同的识别区域及接近整幅时不裁剪的规则。
     */
    public Rect recognitionArea() {
        return recognitionArea(width, height);
    }

    public static Rect recognitionArea(int width, int height) {
        Rect area = RecognizeAreaCrop.areaFor(width, height);
        if (area.width() <= 0 || area.height() <= 0
                || area.width() >= width * 0.98f && area.height() >= height * 0.98f)
            return new Rect(0, 0, width, height);
        return new Rect(area);
    }

    /**
     * 矩形裁剪按行生成紧凑 RGB888；整幅返回当前只读帧。
     */
    public MaterialRgbFrame crop(Rect area) {
        if (area == null || area.left < 0 || area.top < 0 || area.right > width || area.bottom > height
                || area.width() <= 0 || area.height() <= 0)
            throw new IllegalArgumentException("物料检测框无效，请重新拍摄");
        if (area.left == 0 && area.top == 0 && area.right == width && area.bottom == height)
            return this;
        int rowBytes = area.width() * 3;
        byte[] output = new byte[rowBytes * area.height()];
        for (int row = 0; row < area.height(); row++)
            System.arraycopy(pixels, ((area.top + row) * width + area.left) * 3,
                    output, row * rowBytes, rowBytes);
        return new MaterialRgbFrame(output, area.width(), area.height());
    }

    /**
     * 同帧归一化框按左上 floor、右下 ceil 裁小图，保持原学习范围。
     */
    public MaterialRgbFrame sample(float[] box) {
        if (box == null || box.length != 4)
            throw new IllegalArgumentException("物料检测框无效，请重新拍摄");
        for (float value : box)
            if (!Float.isFinite(value))
                throw new IllegalArgumentException("物料检测框无效，请重新拍摄");
        if (box[2] <= 0 || box[3] <= 0)
            throw new IllegalArgumentException("物料检测框无效，请重新拍摄");
        return crop(new Rect(Math.max(0, (int) Math.floor(box[0] * width)),
                Math.max(0, (int) Math.floor(box[1] * height)),
                Math.min(width, (int) Math.ceil((box[0] + box[2]) * width)),
                Math.min(height, (int) Math.ceil((box[1] + box[3]) * height))));
    }

    /**
     * 仅在推理后制作界面冻结图；不将此位图再转回 RGB 送入 SDK。
     */
    public Bitmap bitmap() {
        int[] colors = new int[width * height];
        for (int index = 0, offset = 0; index < colors.length; index++, offset += 3)
            colors[index] = 0xff000000 | (pixels[offset] & 255) << 16
                    | (pixels[offset + 1] & 255) << 8 | (pixels[offset + 2] & 255);
        return Bitmap.createBitmap(colors, width, height, Bitmap.Config.ARGB_8888);
    }
}
