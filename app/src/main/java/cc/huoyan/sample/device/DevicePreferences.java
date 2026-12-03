package cc.huoyan.sample.device;

import cc.huoyan.sample.data.SPManager;
import cc.huoyan.sample.device.camera.CameraController;
import cc.huoyan.sample.device.scale.ReceiptScale;

/**
 * 设置和业务共用设备参数，首次读取时保留旧版本配置。
 */
public final class DevicePreferences {
    private DevicePreferences() {
    }

    public static void migrateCamera() {
        SPManager p = SPManager.getInstance();
        if (p.contains("material_camera_type")) return;
        String type = p.getString("camera_source", CameraController.UVC);
        String id = p.getString(CameraController.CAMERA2.equals(type) ? "camera2_device" : "usb_camera", "");
        p.putString("material_camera_id", id);
        p.putString("material_resolution", p.getString(CameraController.CAMERA2.equals(type) ? "camera2_resolution_" + id : "fbl_" + id, "1280*720"));
        p.putInt("material_rotation", p.getInt("cameraRotation", 180));
        p.putBoolean("material_mirror", p.getBoolean("sample_mirror"));
        p.putString("material_camera_type", type);
    }

    public static String prepareCamera(String role, CameraController camera) {
        migrateCamera();
        SPManager p = SPManager.getInstance();
        String type = p.getString(role + "_camera_type", CameraController.UVC);
        camera.selectType(type);
        String id = p.getString(role + "_camera_id", "");
        if (id.isEmpty() && !camera.getDevices().isEmpty()) id = camera.getDevices().get(0).id;
        if (id.isEmpty()) return "";
        camera.selectCamera(id);
        p.putString(CameraController.CAMERA2.equals(type) ? "camera2_resolution_" + id : "fbl_" + id, p.getString(role + "_resolution", "1280*720"));
        p.putInt("cameraRotation", p.getInt(role + "_rotation", 0));
        camera.setMirrorEnabled(p.getBoolean(role + "_mirror"));
        return id;
    }

    public static void migrateScale() {
        SPManager p = SPManager.getInstance();
        if (p.contains("scale_transport")) return;
        String old = p.getString("scale_mode", "USB串口");
        String id = p.getString("scale_device", "");
        if ("设备串口".equals(old)) p.putString("scale_serial_path", id);
        if ("顶尖秤体".equals(old)) p.putString("scale_aclas_path", id);
        p.putString("scale_transport", "USB串口".equals(old) ? "USB 串口" : "顶尖秤体".equals(old) ? "顶尖 Aclas" : old);
    }

    public static void startScale(ReceiptScale scale, ReceiptScale.Listener listener) {
        migrateScale();
        SPManager p = SPManager.getInstance();
        String transport = p.getString("scale_transport", "USB 串口");
        String protocol = p.getString("scale_protocol", "触为");
        int baud = p.getInt("scale_baud", 9600);
        if ("顶尖 Aclas".equals(transport))
            scale.startAclas(p.getString("scale_aclas_path", ""), listener);
        else if ("设备串口".equals(transport))
            scale.startSerial(p.getString("scale_serial_path", "/dev/ttyS1"), protocol, baud, listener);
        else if (!"关闭".equals(transport))
            scale.start(p.getString("scale_device", ""), protocol, baud, listener);
    }
}
