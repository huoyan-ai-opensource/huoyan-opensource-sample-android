package cc.huoyan.sample;

import android.annotation.TargetApi;
import android.graphics.Bitmap;
import android.os.Parcel;
import android.os.Parcelable;
import android.os.SharedMemory;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;

import cc.huoyan.app.aidl.ImageRequestParcel;

import static org.junit.Assert.*;

/**
 * 真实 Android Parcel 验证通信 JAR 的图像线契约，不启动页面或连接外部设备。
 */
@RunWith(AndroidJUnit4.class)
public final class SampleClientImageParcelDeviceTest {
    @Test
    @SdkSuppress(minSdkVersion = 24)
    public void inlineRgbAndJpegKeepTheirPublicWireOrderAndBytesAcrossMarshall() {
        byte[] rgb = {12, 24, 36, 48, 60, 72};
        assertInlineRoundTrip(rgb, rgb.length, 2, 1, ImageRequestParcel.FORMAT_RGB888);
        // size=0 是原有“使用全部字节”语义，跨 Parcel 不应被改写为数组长度。
        assertInlineRoundTrip(jpeg(), 0, 5, 3, ImageRequestParcel.FORMAT_JPEG);
    }

    @Test
    @SdkSuppress(minSdkVersion = 27)
    public void legacySixArgumentConstructorTransfersARealSharedMemoryHandleAndPixelBytes() throws Exception {
        Api27.roundTrip();
    }

    private static void assertInlineRoundTrip(byte[] bytes, int size, int width, int height, int format) {
        ImageRequestParcel original = ImageRequestParcel.inlineBytes(bytes, size, width, height, format);
        Parcel outgoing = Parcel.obtain(), incoming = Parcel.obtain();
        ImageRequestParcel restored = null;
        try {
            assertNull(original.validate());
            original.writeToParcel(outgoing, 0);
            assertFalse("内联载体不能携带文件描述符", outgoing.hasFileDescriptors());
            byte[] transport = outgoing.marshall();
            incoming.unmarshall(transport, 0, transport.length);
            incoming.setDataPosition(0);

            // 独立按既有接收方的字段顺序读取，防止写入与 CREATOR 一起改序而互相掩盖。
            assertNull("首字段仍为 legacy shmKey", incoming.readString());
            assertNull("内联模式的第二字段必须是 null 平台载体", incoming.readValue(ImageRequestParcel.class.getClassLoader()));
            assertArrayEquals(bytes, incoming.createByteArray());
            assertEquals(size, incoming.readInt());
            assertEquals(width, incoming.readInt());
            assertEquals(height, incoming.readInt());
            assertEquals(format, incoming.readInt());
            assertEquals("既有接收方应完整消费全部线字段", incoming.dataSize(), incoming.dataPosition());

            incoming.setDataPosition(0);
            restored = ImageRequestParcel.CREATOR.createFromParcel(incoming);
            assertNull(restored.getShmKey());
            assertFalse("API 24 字节路径不应调用返回 SharedMemory 的新平台 getter", restored.hasSharedMemory());
            assertArrayEquals(bytes, restored.getBytes());
            assertEquals(size, restored.getSize());
            assertEquals(width, restored.getWidth());
            assertEquals(height, restored.getHeight());
            assertEquals(format, restored.getFormat());
            assertEquals(0, restored.describeContents());
            assertNull(restored.validate());
            assertEquals(incoming.dataSize(), incoming.dataPosition());
        } finally {
            if (restored != null) restored.closeSharedMemory();
            original.closeSharedMemory();
            incoming.recycle();
            outgoing.recycle();
        }
    }

    private static byte[] jpeg() {
        Bitmap image = Bitmap.createBitmap(5, 3, Bitmap.Config.ARGB_8888);
        try {
            image.eraseColor(0xff287c49);
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            assertTrue(image.compress(Bitmap.CompressFormat.JPEG, 95, bytes));
            return bytes.toByteArray();
        } finally {
            image.recycle();
        }
    }

    /**
     * 新平台类型只在对应设备用例中解析，低版本仍可执行内联字节回归。
     */
    @TargetApi(27)
    private static final class Api27 {
        static void roundTrip() throws Exception {
            byte[] pixels = {1, 21, 41, 61, 81, 101, 121, (byte) 141, (byte) 161,
                    (byte) 181, (byte) 201, (byte) 221, (byte) 241, 11, 31, 51, 71, 91};
            SharedMemory sender = SharedMemory.create("sample-client-parcel-test", 256);
            Parcel transport = Parcel.obtain();
            SharedMemory wireHandle = null;
            ImageRequestParcel original = null, restored = null;
            ByteBuffer writing = null, reading = null;
            try {
                writing = sender.mapReadWrite();
                writing.put(pixels);
                SharedMemory.unmap(writing);
                writing = null;

                original = new ImageRequestParcel(sender, null, pixels.length, 3, 2,
                        ImageRequestParcel.FORMAT_RGB888);
                assertTrue(original.hasSharedMemory());
                assertSame("六参构造和 getter 保持原平台类型", sender, original.getSharedMemory());
                assertNull(original.validate());
                assertEquals(Parcelable.CONTENTS_FILE_DESCRIPTOR,
                        original.describeContents() & Parcelable.CONTENTS_FILE_DESCRIPTOR);
                original.writeToParcel(transport, 0);
                assertTrue("共享内存传输必须保留真实文件描述符", transport.hasFileDescriptors());
                transport.setDataPosition(0);

                assertNull(transport.readString());
                Object value = transport.readValue(ImageRequestParcel.class.getClassLoader());
                assertTrue("线字段必须是 Android SharedMemory，不能泄露内部 carrier 包装", value instanceof SharedMemory);
                wireHandle = (SharedMemory) value;
                assertNotSame("接收方取得独立平台句柄", sender, wireHandle);
                assertNull(transport.createByteArray());
                assertEquals(pixels.length, transport.readInt());
                assertEquals(3, transport.readInt());
                assertEquals(2, transport.readInt());
                assertEquals(ImageRequestParcel.FORMAT_RGB888, transport.readInt());
                assertEquals(transport.dataSize(), transport.dataPosition());

                transport.setDataPosition(0);
                restored = ImageRequestParcel.CREATOR.createFromParcel(transport);
                assertTrue(restored.hasSharedMemory());
                assertNull(restored.getShmKey());
                assertNull(restored.getBytes());
                assertEquals(pixels.length, restored.getSize());
                assertEquals(3, restored.getWidth());
                assertEquals(2, restored.getHeight());
                assertEquals(ImageRequestParcel.FORMAT_RGB888, restored.getFormat());
                assertEquals(256, restored.getSharedMemory().getSize());
                assertNotSame(sender, restored.getSharedMemory());
                assertNull(restored.validate());
                assertEquals(transport.dataSize(), transport.dataPosition());

                // 发送方和独立线读取句柄关闭后，CREATOR 取得的句柄仍须真实映射出原图字节。
                original.closeSharedMemory();
                wireHandle.close();
                wireHandle = null;
                reading = restored.getSharedMemory().mapReadOnly();
                byte[] received = new byte[restored.getSize()];
                reading.get(received);
                assertArrayEquals("内核共享区域及有效字节数在真实 Parcel 中保持不变", pixels, received);
            } finally {
                if (reading != null) SharedMemory.unmap(reading);
                if (writing != null) SharedMemory.unmap(writing);
                if (restored != null) restored.closeSharedMemory();
                if (wireHandle != null) wireHandle.close();
                if (original != null) original.closeSharedMemory();
                sender.close();
                transport.recycle();
            }
        }
    }
}
