package cc.huoyan.sample.sdk;

import cc.huoyan.sdk.client.model.StatusSnapshot;

import org.junit.Test;

import static org.junit.Assert.*;

/**
 * 主页、学习和识别使用相同门槛，断线及授权失效不会沿用旧就绪状态。
 */
public class SdkStateTest {
    private StatusSnapshot status(String state, boolean model, Boolean valid, boolean keyLost) {
        return new StatusSnapshot(0, null, "device", null, null, "v1", keyLost, false, state, model, false, null, 0L, valid);
    }

    @Test
    public void disconnectedAndExpiredModelsCannotRecognize() {
        assertFalse(new SdkState(status("READY", true, true, false), "", false).ready());
        SdkState expired = new SdkState(status("CERTIFICATE_EXPIRED", true, false, false), "", true);
        assertTrue(expired.activationNeeded());
        assertFalse(expired.ready());
        assertFalse(new SdkState(status("READY", true, true, true), "", true).ready());
    }

    @Test
    public void rotationAndCleanupCannotUseAnOldReadyFlag() {
        for (String state : new String[]{"KEY_ROTATION_PENDING", "KEY_ROTATION_REJECTED", "KEY_ROTATION_RATE_LIMITED", "KEY_ROTATION_RESTORING", "CLEANUP_PENDING", "DISABLED"}) {
            assertFalse(state, new SdkState(status(state, true, true, false), "", true).ready());
        }
    }

    @Test
    public void activatedModelSupportsOfflineAndActivationIsShared() {
        assertTrue(new SdkState(status("OFFLINE", true, true, false), "", true).ready());
        assertFalse(new SdkState(status("OFFLINE", true, null, false), "", true).ready());
        SdkState inactive = new SdkState(status("NOT_ACTIVATED", false, false, false), "", true);
        assertTrue(inactive.activationNeeded());
        assertFalse(inactive.ready());
        assertEquals("设备待激活", inactive.title());
        assertFalse(new SdkState(status("MODEL_PREPARING", false, true, false), "", true).ready());
    }
}
