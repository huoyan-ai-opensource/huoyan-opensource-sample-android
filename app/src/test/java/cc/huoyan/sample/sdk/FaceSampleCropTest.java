package cc.huoyan.sample.sdk;

import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.*;

/**
 * 校验原帧坐标、RGB行步长与边界，不依赖 Android Bitmap 或真实人脸服务。
 */
public final class FaceSampleCropTest {
    @Test
    public void faceMarginUsesOriginalCoordinatesAndPreservesEveryRgbChannelWithoutScaling() {
        byte[] source = rgb(64, 48);
        byte[] original = Arrays.copyOf(source, source.length);
        FaceSampleCrop.RgbSample sample = FaceSampleCrop.crop(source, 64, 48,
                new float[]{0.1f, 0.2f, 0.5f, 0.6f});
        assertEquals(43, sample.width);
        assertEquals(38, sample.height);
        assertPixels(source, 64, sample, 1, 5);
        assertArrayEquals("提取学习样本不能改写原始检测图", original, source);
    }

    @Test
    public void expansionIsClampedAtEveryImageEdgeAndKeepsCompactRgbRows() {
        byte[] source = rgb(64, 48);
        FaceSampleCrop.RgbSample topLeft = FaceSampleCrop.crop(source, 64, 48,
                new float[]{0, 0, 0.25f, 0.25f});
        assertEquals(19, topLeft.width);
        assertEquals(14, topLeft.height);
        assertPixels(source, 64, topLeft, 0, 0);
        FaceSampleCrop.RgbSample bottomRight = FaceSampleCrop.crop(source, 64, 48,
                new float[]{0.75f, 0.75f, 0.25f, 0.25f});
        assertEquals(19, bottomRight.width);
        assertEquals(14, bottomRight.height);
        assertPixels(source, 64, bottomRight, 45, 34);
        FaceSampleCrop.RgbSample crossing = FaceSampleCrop.crop(source, 64, 48,
                new float[]{0.75f, 0.75f, 0.5f, 0.5f});
        assertEquals(21, crossing.width);
        assertEquals(16, crossing.height);
        assertPixels(source, 64, crossing, 43, 32);
    }

    @Test
    public void fullFrameAndSinglePixelHaveIndependentOwnershipAndUnchangedGeometry() {
        byte[] source = rgb(8, 6);
        FaceSampleCrop.RgbSample full = FaceSampleCrop.crop(source, 8, 6, new float[]{0, 0, 1, 1});
        assertEquals(8, full.width);
        assertEquals(6, full.height);
        assertArrayEquals(source, full.rgb);
        assertNotSame(source, full.rgb);
        full.rgb[0] ^= 0x7f;
        assertNotEquals(source[0], full.rgb[0]);
        FaceSampleCrop.RgbSample pixel = FaceSampleCrop.crop(new byte[]{10, 20, 30}, 1, 1,
                new float[]{0.1f, 0.1f, 0.1f, 0.1f});
        assertEquals(1, pixel.width);
        assertEquals(1, pixel.height);
        assertArrayEquals(new byte[]{10, 20, 30}, pixel.rgb);
    }

    @Test
    public void malformedFramesAndNonFiniteOrEmptyBoundsAreRejected() {
        byte[] source = rgb(8, 6);
        invalid(() -> FaceSampleCrop.crop(source, 0, 6, new float[]{0, 0, 1, 1}));
        invalid(() -> FaceSampleCrop.crop(source, Integer.MAX_VALUE, Integer.MAX_VALUE, new float[]{0, 0, 1, 1}));
        invalid(() -> FaceSampleCrop.crop(Arrays.copyOf(source, source.length - 1), 8, 6, new float[]{0, 0, 1, 1}));
        invalid(() -> FaceSampleCrop.crop(null, 8, 6, new float[]{0, 0, 1, 1}));
        invalid(() -> FaceSampleCrop.crop(source, 8, 6, null));
        invalid(() -> FaceSampleCrop.crop(source, 8, 6, new float[]{0, 0, 1}));
        for (float[] box : new float[][]{
                {Float.NaN, 0, 1, 1}, {0, 0, Float.POSITIVE_INFINITY, 1},
                {-0.1f, 0, 1, 1}, {0, 0, 0, 1}, {1, 0, 0.1f, 1}, {0, 1, 1, 0.1f}
        })
            invalid(() -> FaceSampleCrop.crop(source, 8, 6, box));
    }

    private static byte[] rgb(int width, int height) {
        byte[] rgb = new byte[width * height * 3];
        for (int y = 0; y < height; y++)
            for (int x = 0; x < width; x++) {
                int offset = (y * width + x) * 3;
                rgb[offset] = (byte) x;
                rgb[offset + 1] = (byte) y;
                rgb[offset + 2] = (byte) (x + y * 3);
            }
        return rgb;
    }

    private static void assertPixels(byte[] source, int sourceWidth, FaceSampleCrop.RgbSample sample, int left, int top) {
        assertEquals(sample.width * sample.height * 3, sample.rgb.length);
        for (int y = 0; y < sample.height; y++)
            for (int x = 0; x < sample.width; x++) {
                int expected = ((top + y) * sourceWidth + left + x) * 3;
                int actual = (y * sample.width + x) * 3;
                for (int channel = 0; channel < 3; channel++)
                    assertEquals(source[expected + channel], sample.rgb[actual + channel]);
            }
    }

    private static void invalid(Runnable work) {
        try {
            work.run();
            fail("无效图像或人脸框不能进入样本写入");
        } catch (IllegalArgumentException expected) {
        }
    }
}
