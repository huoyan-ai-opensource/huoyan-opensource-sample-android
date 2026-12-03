package cc.huoyan.sample.ui;

import cc.huoyan.sample.R;
import cc.huoyan.sample.sdk.SdkState;

/**
 * 首页入口只使用本次真实状态；能力接线或连接成功均不能代替授权与模型就绪。
 * 声明顺序按阻断优先级排列，识物单域按真实授权和模型状态控制入口。
 */
enum HomeSampleState {
    UNAVAILABLE(R.string.home_service_unavailable, R.string.home_checkout_unavailable),
    ROTATION_PENDING(R.string.home_rotation_pending, R.string.home_waiting_review),
    ROTATION_REJECTED(R.string.status_sdk_key_rotation_rejected, R.string.home_checkout_unavailable),
    ROTATION_RATE_LIMITED(R.string.status_sdk_key_rotation_rate_limited, R.string.home_checkout_unavailable),
    ROTATION_RESTORING(R.string.status_sdk_key_rotation_restoring, R.string.home_restoring_service),
    STARTING(R.string.home_checkout_starting_hint, R.string.home_checkout_starting),
    ACTIVATION_REQUIRED(R.string.home_activation_required, R.string.home_activate_now),
    READY(R.string.receipt_home_ready_hint, R.string.receipt_home_enter);

    final int hint, action;

    HomeSampleState(int hint, int action) {
        this.hint = hint;
        this.action = action;
    }

    static HomeSampleState from(SdkState status) {
        if (status == null) return STARTING;
        if (!status.connected || status.snapshot == null)
            return "正在连接识物 SDK".equals(status.message) ? STARTING : UNAVAILABLE;
        String state = status.snapshot.getSdkState();
        if (state == null) return UNAVAILABLE;
        switch (state) {
            case "KEY_ROTATION_PENDING":
                return ROTATION_PENDING;
            case "KEY_ROTATION_REJECTED":
                return ROTATION_REJECTED;
            case "KEY_ROTATION_RATE_LIMITED":
                return ROTATION_RATE_LIMITED;
            case "KEY_ROTATION_RESTORING":
                return ROTATION_RESTORING;
            case "NOT_INIT":
            case "INITIALIZING":
            case "MODEL_PREPARING":
            case "CLEANUP_PENDING":
                return STARTING;
            default:
                if (Boolean.TRUE.equals(status.snapshot.getKeyLost())) return UNAVAILABLE;
                if (status.activationNeeded()) return ACTIVATION_REQUIRED;
                return status.ready() ? READY : UNAVAILABLE;
        }
    }

    boolean actionable() {
        return this == READY || this == ACTIVATION_REQUIRED;
    }

    boolean isRotation() {
        return this == ROTATION_PENDING || this == ROTATION_REJECTED
                || this == ROTATION_RATE_LIMITED || this == ROTATION_RESTORING;
    }
}
