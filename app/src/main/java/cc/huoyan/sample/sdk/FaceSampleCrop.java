package cc.huoyan.sample.sdk;

/**
 * 从同帧单人脸检测框提取学习小图；检测和身份识别仍使用完整原图。
 */
public final class FaceSampleCrop {
    private static final double EDGE_RATIO = 0.15;

    private FaceSampleCrop() {
    }

    public static RgbSample crop(byte[] rgb, int width, int height, float[] bounds) {
        long pixels = (long) width * height;
        if (width <= 0 || height <= 0 || pixels > Integer.MAX_VALUE / 3
                || rgb == null || pixels * 3 != rgb.length)
            throw new IllegalArgumentException("人脸原图尺寸无效");
        if (bounds == null || bounds.length != 4)
            throw new IllegalArgumentException("人脸检测框无效");
        for (float value : bounds)
            if (!Float.isFinite(value) || value < 0 || value > 1)
                throw new IllegalArgumentException("人脸检测框无效");
        if (bounds[0] >= 1 || bounds[1] >= 1 || bounds[2] <= 0 || bounds[3] <= 0)
            throw new IllegalArgumentException("人脸检测框没有画内面积");

        double x = (double) bounds[0] * width;
        double y = (double) bounds[1] * height;
        double faceWidth = (double) bounds[2] * width;
        double faceHeight = (double) bounds[3] * height;
        // 每边保留检测框宽/高的 15%，只扩边与裁切，不缩放、旋转或拉伸五官。
        int left = (int) Math.floor(Math.max(0, x - faceWidth * EDGE_RATIO));
        int top = (int) Math.floor(Math.max(0, y - faceHeight * EDGE_RATIO));
        int right = (int) Math.ceil(Math.min(width, x + faceWidth * (1 + EDGE_RATIO)));
        int bottom = (int) Math.ceil(Math.min(height, y + faceHeight * (1 + EDGE_RATIO)));
        int cropWidth = right - left, cropHeight = bottom - top;
        if (cropWidth <= 0 || cropHeight <= 0)
            throw new IllegalArgumentException("人脸检测框没有画内面积");
        int sourceStride = width * 3, cropStride = cropWidth * 3;
        byte[] cropped = new byte[cropStride * cropHeight];
        for (int row = 0; row < cropHeight; row++)
            System.arraycopy(rgb, (top + row) * sourceStride + left * 3,
                    cropped, row * cropStride, cropStride);
        // 即使检测框覆盖整帧也返回独立像素，写入期间不依赖相机缓冲区所有权。
        return new RgbSample(cropped, cropWidth, cropHeight);
    }

    public static final class RgbSample {
        public final byte[] rgb;
        public final int width, height;

        private RgbSample(byte[] rgb, int width, int height) {
            this.rgb = rgb;
            this.width = width;
            this.height = height;
        }
    }
}
