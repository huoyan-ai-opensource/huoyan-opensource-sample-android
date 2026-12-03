package cc.huoyan.sample.sdk;

import cc.huoyan.sdk.client.model.StatusSnapshot;
import cc.huoyan.sdk.client.status.SdkStatus;

/**
 * 所有页面共用同一份实时事实；断线后不沿用历史模型就绪状态。
 */
public final class SdkState {
    public final StatusSnapshot snapshot;
    public final String message;
    public final boolean connected;

    public SdkState(StatusSnapshot snapshot, String message, boolean connected) {
        this.snapshot = snapshot;
        this.message = message;
        this.connected = connected;
    }

    public boolean ready() {
        return connected && SdkStatus.shellStarted(snapshot) && SdkStatus.modelReady(snapshot) && !activationNeeded()
                && !Boolean.TRUE.equals(snapshot.getKeyLost())
                && Boolean.TRUE.equals(snapshot.getCertificateValid());
    }

    public boolean activationNeeded() {
        if (!connected || snapshot == null) return false;
        String s = snapshot.getSdkState();
        if (("READY".equals(s) || "OFFLINE".equals(s)) && Boolean.FALSE.equals(snapshot.getCertificateValid()))
            return true;
        return "NOT_ACTIVATED".equals(s) || "REGISTERED".equals(s) || "CERTIFICATE_EXPIRED".equals(s) || "CERTIFICATE_INVALID".equals(s);
    }

    public String title() {
        if (!connected) return "SDK 未连接";
        if (ready()) return "识别服务已就绪";
        if (activationNeeded()) return "设备待激活";
        if (snapshot == null) return "正在读取设备状态";
        String s = snapshot.getSdkState();
        if ("MODEL_PREPARING".equals(s)) return "模型准备中";
        if ("BACKEND_UNAVAILABLE".equals(s)) return "授权服务暂不可用";
        if ("INITIALIZING".equals(s) || "NOT_INIT".equals(s)) return "识别服务启动中";
        if ("DISABLED".equals(s)) return "设备已停用";
        return "识别服务暂未就绪";
    }
}
