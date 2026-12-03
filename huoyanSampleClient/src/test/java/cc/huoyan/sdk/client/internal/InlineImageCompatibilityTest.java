package cc.huoyan.sdk.client.internal;

import cc.huoyan.app.aidl.ImageRequestParcel;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

/**
 * 屏蔽新平台类后执行真实内联与 WS 图像映射，避免 JVM 上已有 SharedMemory 替身掩盖低版本链接错误。
 */
public final class InlineImageCompatibilityTest {
    @Test
    public void inlineRgbJpegAndPhotoPathsDoNotLoadSharedMemory() throws Exception {
        AtomicInteger forbiddenLoads = new AtomicInteger();
        ClassLoader isolated = new ClassLoader(getClass().getClassLoader()) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if ("android.os.SharedMemory".equals(name)) {
                    forbiddenLoads.incrementAndGet();
                    throw new ClassNotFoundException("低版本平台没有 SharedMemory");
                }
                if (!name.startsWith("cc.huoyan.app.aidl.") && !name.startsWith("cc.huoyan.sdk.client."))
                    return super.loadClass(name, resolve);
                synchronized (this) {
                    Class<?> type = findLoadedClass(name);
                    if (type == null) {
                        String path = name.replace('.', '/') + ".class";
                        try (InputStream input = getParent().getResourceAsStream(path)) {
                            if (input == null) throw new ClassNotFoundException(name);
                            ByteArrayOutputStream output = new ByteArrayOutputStream();
                            byte[] buffer = new byte[8192];
                            int count;
                            while ((count = input.read(buffer)) != -1)
                                output.write(buffer, 0, count);
                            byte[] bytes = output.toByteArray();
                            type = defineClass(name, bytes, 0, bytes.length);
                        } catch (IOException failure) {
                            throw new ClassNotFoundException(name, failure);
                        }
                    }
                    if (resolve) resolveClass(type);
                    return type;
                }
            }
        };
        Class<?> probe = Class.forName(BytesProbe.class.getName(), true, isolated);
        Callable<?> operation = (Callable<?>) probe.getDeclaredConstructor().newInstance();
        assertEquals(Boolean.TRUE, operation.call());
        assertEquals("字节路径不能尝试解析 API 27 的平台类", 0, forbiddenLoads.get());
    }

    /**
     * 通过编译后的直接调用执行，反射枚举 DTO 方法会额外解析保留兼容的 API 27 getter 签名。
     */
    public static final class BytesProbe implements Callable<Boolean> {
        @Override
        public Boolean call() {
            WsSdkBridge bridge = new WsSdkBridge();
            byte[] rgb = {1, 2, 3, 4, 5, 6};
            ImageRequestParcel image = bridge.createImageRequest(rgb, 2, 1);
            assertNull(image.validate());
            assertFalse(image.hasSharedMemory());
            assertEquals(0, image.describeContents());
            image.closeSharedMemory();
            ImageRequestParcel same = ImageRequestParcel.inlineBytes(rgb, rgb.length, 2, 1,
                    ImageRequestParcel.FORMAT_RGB888);
            assertEquals(image, same);
            assertEquals(image.hashCode(), same.hashCode());
            assertTrue(image.toString().contains("sharedMemory=null"));
            WsSdkBridge.ImagePayload payload = WsSdkBridge.toImagePayload(image);
            assertNull(payload.errorReason);
            assertSame(rgb, payload.bytes);
            assertEquals(2, payload.width);
            assertEquals(1, payload.height);

            byte[] jpeg = {(byte) 0xff, (byte) 0xd8, 1, (byte) 0xff, (byte) 0xd9};
            ImageRequestParcel encoded = bridge.createEncodedImageRequest(jpeg, 20, 10,
                    ImageRequestParcel.FORMAT_JPEG);
            assertNull(encoded.validate());
            payload = WsSdkBridge.toImagePayload(encoded);
            assertNull(payload.errorReason);
            assertSame(jpeg, payload.bytes);
            assertEquals(20, payload.width);
            assertEquals(10, payload.height);

            for (int format : new int[]{ImageRequestParcel.FORMAT_JPEG, ImageRequestParcel.FORMAT_PNG}) {
                ImageRequestParcel photo = bridge.createPhotoRequest(jpeg, format);
                assertNull(photo.validate());
                assertFalse(photo.hasSharedMemory());
                assertSame(jpeg, photo.getBytes());
                assertEquals(format, photo.getFormat());
                photo.closeSharedMemory();
            }
            // WS 保留自己的图像上限，不能因共享 DTO 的 Binder 1 MiB 限制丢掉真实大帧。
            byte[] large = new byte[1076 * 756 * 3];
            payload = WsSdkBridge.toImagePayload(bridge.createImageRequest(large, 1076, 756));
            assertNull(payload.errorReason);
            assertSame(large, payload.bytes);
            return true;
        }
    }
}
