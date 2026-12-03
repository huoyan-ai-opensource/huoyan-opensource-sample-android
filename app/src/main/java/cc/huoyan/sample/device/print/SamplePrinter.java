package cc.huoyan.sample.device.print;

import android.content.Context;
import android.graphics.Bitmap;

import java.io.IOException;
import java.util.List;

/**
 * 沿用识物的 USB 传输与 ESC/POS；设备互斥，不自动重发不确定输出。
 */
public final class SamplePrinter {
    private static final Object LOCK = new Object();

    private SamplePrinter() {
    }

    public static List<String> devices(Context context) {
        return UsbPrinterTransport.devices(context);
    }

    /**
     * 显示产品名称，连接和保存仍使用包含 USB 身份及地址的完整值。
     */
    public static String displayName(String device) {
        return device.replaceFirst(" \\[[0-9A-F]{4}:[0-9A-F]{4}\\] · /dev/.*$", "");
    }

    /**
     * 仅恢复同一台已选设备，不自动选择任意新设备。
     */
    public static String resolveSelection(List<String> devices, String selected) {
        return UsbPrinterSelection.resolve(devices, selected);
    }

    public static void test(Context context, String device) throws IOException {
        synchronized (LOCK) {
            try (UsbPrinterTransport usb = UsbPrinterTransport.open(context, device)) {
                usb.checkReady(context);
            }
        }
    }

    /**
     * 返回仅代表全部打印字节已提交；物理出纸须现场核对。
     */
    public static void print(Context context, String device, int paper, Bitmap label) throws IOException {
        synchronized (LOCK) {
            try (UsbPrinterTransport usb = UsbPrinterTransport.open(context, device)) {
                usb.checkReady(context);
                // 使用识物原有顺序、条带编码、切纸及设备缓冲等待。
                EscPosReceiptWriter.print(raster(label), empty(), ReceiptPaper.fromMillimeters(paper), usb);
            }
        }
    }

    private static EscPosReceiptWriter.Raster raster(Bitmap bitmap) {
        return new EscPosReceiptWriter.Raster() {
            public int width() {
                return bitmap.getWidth();
            }

            public int height() {
                return bitmap.getHeight();
            }

            public int[] rows(int top, int height) {
                int[] pixels = new int[width() * height];
                bitmap.getPixels(pixels, 0, width(), 0, top, width(), height);
                return pixels;
            }
        };
    }

    private static EscPosReceiptWriter.Raster empty() {
        return new EscPosReceiptWriter.Raster() {
            public int width() {
                return 320;
            }

            public int height() {
                return 0;
            }

            public int[] rows(int top, int height) {
                return new int[0];
            }
        };
    }
}

