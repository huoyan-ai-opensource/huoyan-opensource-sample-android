package cc.huoyan.sample.sdk;

import android.graphics.Bitmap;
import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.graphics.YuvImage;

import java.io.ByteArrayOutputStream;

import cc.huoyan.sample.device.camera.CameraFrame;
import cc.huoyan.sdk.client.SdkImage;

final class SampleImageEncoding {
    private SampleImageEncoding() {
    }

    /**
     * 正常相机尺寸直接从 NV21 编码；超过限制交给调用方按比例转换后再编码。
     */
    static byte[] cameraJpeg(CameraFrame frame) {
        int width = frame.getWidth(), height = frame.getHeight();
        if (width <= 0 || height <= 0 || (width & 1) != 0 || (height & 1) != 0
                || !SdkImage.isEncodedSizeAllowed(width, height)) return null;
        return cameraJpeg(frame, new Rect(0, 0, frame.getWidth(), frame.getHeight()));
    }

    static byte[] cameraJpeg(CameraFrame frame, Rect area) {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        if (!new YuvImage(frame.getNv(), ImageFormat.NV21, frame.getWidth(), frame.getHeight(), null)
                .compressToJpeg(new Rect(area), 90, output))
            throw new IllegalArgumentException("相机图像 JPEG 编码失败");
        return checkedBytes(output);
    }

    static SdkImage jpeg(byte[] rgb, int width, int height) {
        return SdkImage.encoded(jpegBytes(rgb, width, height), width, height, SdkImage.FORMAT_JPEG);
    }

    static byte[] jpegBytes(byte[] rgb, int width, int height) {
        long count = (long) width * height;
        if (width <= 0 || height <= 0 || !SdkImage.isEncodedSizeAllowed(width, height)
                || rgb == null || rgb.length != count * 3)
            throw new IllegalArgumentException("SDK 图像尺寸无效或超过传输限制");
        int[] pixels = new int[(int) count];
        for (int index = 0, offset = 0; index < pixels.length; index++, offset += 3)
            pixels[index] = 0xff000000 | (rgb[offset] & 255) << 16
                    | (rgb[offset + 1] & 255) << 8 | (rgb[offset + 2] & 255);
        Bitmap bitmap = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888);
        try {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 90, output))
                throw new IllegalArgumentException("SDK 图像 JPEG 编码失败");
            return checkedBytes(output);
        } finally {
            bitmap.recycle();
        }
    }

    private static byte[] checkedBytes(ByteArrayOutputStream output) {
        if (output.size() == 0 || output.size() > SdkImage.MAX_TRANSPORT_BYTES)
            throw new IllegalArgumentException("图像超出 SDK 传输限制");
        return output.toByteArray();
    }
}
