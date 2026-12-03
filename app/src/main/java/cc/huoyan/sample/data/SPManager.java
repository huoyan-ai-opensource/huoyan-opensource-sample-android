package cc.huoyan.sample.data;

import android.content.SharedPreferences;

import com.google.gson.Gson;

import cc.huoyan.sample.SampleApplication;
import cc.huoyan.sample.device.camera.CameraConfigEntity;
import cc.huoyan.sample.device.camera.RecognizeAreaEntity;

/**
 * 复用收菜相机接口的本地设备配置。
 */
public final class SPManager {
    private static final SPManager INSTANCE = new SPManager();

    private SharedPreferences prefs() {
        return SampleApplication.getInstance().getSharedPreferences("sample_devices", 0);
    }

    public static SPManager getInstance() {
        return INSTANCE;
    }

    public String getString(String key, String fallback) {
        Object value = prefs().getAll().get(key);
        return value == null ? fallback : String.valueOf(value);
    }

    public int getInt(String key, int fallback) {
        Object value = prefs().getAll().get(key);
        try {
            return value == null ? fallback : Integer.parseInt(String.valueOf(value));
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    public boolean getBoolean(String key) {
        return prefs().getBoolean(key, false);
    }

    /**
     * 留样确认后自动打印；未设置时延续现有的自动打印行为。
     */
    public boolean isAutoPrintEnabled() {
        return prefs().getBoolean("printer_auto_print", true);
    }

    /**
     * 即时保存自动打印开关，不影响记录补打和明确点击的打印测试。
     */
    public void putAutoPrintEnabled(boolean enabled) {
        putBoolean("printer_auto_print", enabled);
    }

    public boolean contains(String key) {
        return prefs().contains(key);
    }

    /**
     * 模式和地址一起保存，防止读取到半份连接配置。
     */
    public void putSdkConnection(boolean lan, String ip) {
        prefs().edit().putBoolean("sdk_lan", lan).putString("sdk_lan_ip", ip)
                .putBoolean("sdk_local_aidl", !lan)
                .putString("sdk_url", lan ? cc.huoyan.sdk.client.SdkDiscovery.endpointForIp(ip)
                        : cc.huoyan.sdk.client.SdkConfig.DEFAULT_WS_ENDPOINT).apply();
        SampleApplication.getInstance().sdkState.reset();
    }

    public void putString(String key, String value) {
        prefs().edit().putString(key, value).apply();
    }

    public void putInt(String key, int value) {
        prefs().edit().putInt(key, value).apply();
    }

    public void putBoolean(String key, boolean value) {
        prefs().edit().putBoolean(key, value).apply();
    }

    public CameraConfigEntity getCameraConfig() {
        String text = getString("camera_config", "");
        return text.isEmpty() ? new CameraConfigEntity() : new Gson().fromJson(text, CameraConfigEntity.class);
    }

    public void putCameraConfig(CameraConfigEntity config) {
        putString("camera_config", new Gson().toJson(config));
    }

    /**
     * 识别区域存储键（4 点坐标 + 参考帧尺寸）。
     */
    public static final String SP_RECOGNIZE_AREA = "SP_RECOGNIZE_AREA";

    /**
     * 默认识别区域：居中，横向留 10%、纵向留 15%。
     */
    public static RecognizeAreaEntity createDefaultRecognizeArea(int w, int h) {
        float mx = Math.max(1f, w * 0.1f);
        float my = Math.max(1f, h * 0.15f);
        java.util.List<android.graphics.PointF> points = new java.util.ArrayList<>();
        points.add(new android.graphics.PointF(mx, my));
        points.add(new android.graphics.PointF(w - mx, my));
        points.add(new android.graphics.PointF(w - mx, h - my));
        points.add(new android.graphics.PointF(mx, h - my));
        RecognizeAreaEntity area = new RecognizeAreaEntity();
        area.setWidth(w);
        area.setHeight(h);
        area.setPoints(points);
        return area;
    }

    /**
     * 读取已保存的识别区域，并按当前帧尺寸等比缩放。
     */
    public RecognizeAreaEntity getRecognizeArea(int w, int h) {
        String json = getString(SP_RECOGNIZE_AREA, "");
        if (json == null || json.trim().isEmpty()) return createDefaultRecognizeArea(w, h);
        try {
            RecognizeAreaEntity saved = new com.google.gson.Gson().fromJson(json, RecognizeAreaEntity.class);
            if (saved == null || saved.getPoints() == null || saved.getPoints().size() != 4
                    || saved.getWidth() <= 0 || saved.getHeight() <= 0)
                return createDefaultRecognizeArea(w, h);
            float sx = (float) w / saved.getWidth();
            float sy = (float) h / saved.getHeight();
            java.util.List<android.graphics.PointF> points = new java.util.ArrayList<>();
            for (android.graphics.PointF point : saved.getPoints())
                points.add(new android.graphics.PointF(point.x * sx, point.y * sy));
            RecognizeAreaEntity area = new RecognizeAreaEntity();
            area.setWidth(w);
            area.setHeight(h);
            area.setPoints(points);
            return area;
        } catch (Exception e) {
            return createDefaultRecognizeArea(w, h);
        }
    }

    /**
     * 保存识别区域。
     */
    public void putRecognizeArea(RecognizeAreaEntity area) {
        if (area == null || area.getPoints() == null || area.getPoints().size() != 4) return;
        putString(SP_RECOGNIZE_AREA, new com.google.gson.Gson().toJson(area));
    }
}

