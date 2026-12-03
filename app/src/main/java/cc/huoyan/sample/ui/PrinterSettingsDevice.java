package cc.huoyan.sample.ui;

import android.content.Context;
import android.graphics.Bitmap;

import java.util.List;

import cc.huoyan.sample.R;
import cc.huoyan.sample.data.SPManager;
import cc.huoyan.sample.device.print.LabelRenderer;
import cc.huoyan.sample.device.print.SamplePrinter;
import cc.huoyan.sample.domain.SampleRecord;

/**
 * 设置页使用同一 USB 传输和固定留样模板试打，不写入示例业务记录。
 */
final class PrinterSettingsDevice implements PrintSettingsPresenter.Device {
    private final Context context;

    PrinterSettingsDevice(Context context) {
        this.context = context.getApplicationContext();
    }

    @Override
    public List<String> list() {
        return SamplePrinter.devices(context);
    }

    @Override
    public String selected(List<String> devices) {
        return SamplePrinter.resolveSelection(devices, SPManager.getInstance().getString("printer_device", ""));
    }

    @Override
    public String connect(String selected) {
        try {
            SamplePrinter.test(context, selected);
            return null;
        } catch (Exception failure) {
            return message(failure);
        }
    }

    @Override
    public String print(String selected, int paperWidthMm) {
        Bitmap label = null;
        try {
            SampleRecord row = new SampleRecord();
            row.id = "202611160000000001";
            row.stall = cc.huoyan.sample.common.AppText.text(R.string.sample_printer_test_stall);
            row.meal = "午餐";
            row.chef = cc.huoyan.sample.common.AppText.text(R.string.sample_printer_test_chef);
            row.dish = cc.huoyan.sample.common.AppText.text(R.string.sample_printer_test_dish);
            row.operator = cc.huoyan.sample.common.AppText.text(R.string.sample_printer_test_operator);
            row.grams = "125";
            row.createdAt = System.currentTimeMillis();
            label = LabelRenderer.render(row);
            SamplePrinter.print(context, selected, paperWidthMm, label);
            return null;
        } catch (Exception failure) {
            return message(failure);
        } finally {
            if (label != null) label.recycle();
        }
    }

    private static String message(Exception failure) {
        String message = failure.getMessage();
        return message == null || message.isEmpty() ? failure.getClass().getSimpleName() : message;
    }
}
