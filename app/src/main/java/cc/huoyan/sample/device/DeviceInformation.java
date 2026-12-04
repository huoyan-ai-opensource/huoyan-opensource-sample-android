package cc.huoyan.sample.device;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;

/**
 * 当前 App 所在设备的真实硬件信息，不用 Android ID 或 SDK 设备标识替代序列号。
 */
public final class DeviceInformation {
    private DeviceInformation() {
    }

    @SuppressLint("MissingPermission")
    public static String hardwareSerial(Context context) {
        String serial = null;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                if (context.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED)
                    serial = available(Build.getSerial());
            } else serial = available(Build.SERIAL);
        } catch (SecurityException ignored) {
            // 新系统可能限制硬件序列号，继续读取允许访问的系统属性。
        }
        if (serial == null) serial = serialProperty("ro.serialno");
        if (serial == null) serial = serialProperty("ro.boot.serialno");
        return serial;
    }

    private static String serialProperty(String key) {
        try {
            Class<?> properties = Class.forName("android.os.SystemProperties");
            return available((String) properties.getMethod("get", String.class).invoke(null, key));
        } catch (ReflectiveOperationException | SecurityException ignored) {
            return null;
        }
    }

    private static String available(String value) {
        if (value == null) return null;
        String text = value.trim();
        return text.isEmpty() || "unknown".equalsIgnoreCase(text) || "null".equalsIgnoreCase(text)
                || "—".equals(text) ? null : text;
    }
}
