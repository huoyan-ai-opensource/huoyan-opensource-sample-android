package cc.huoyan.sample.ui;

import org.junit.Test;

import cc.huoyan.sample.sdk.SdkState;
import cc.huoyan.sdk.client.model.StatusSnapshot;

import static org.junit.Assert.*;

/**
 * 入口状态不能由连接或旧模型状态越过授权门槛。
 */
public class HomeSampleStateTest {
    private SdkState status(String state, Boolean valid, boolean keyLost, boolean ready) {
        return new SdkState(new StatusSnapshot(0, null, "device", null, null, "v1", keyLost, false, state, ready, false, null, 0L, valid), "", true);
    }

    @Test
    public void inactiveAndExpiredOfferActivation() {
        assertEquals(HomeSampleState.ACTIVATION_REQUIRED, HomeSampleState.from(status("NOT_ACTIVATED", false, false, false)));
        assertEquals(HomeSampleState.ACTIVATION_REQUIRED, HomeSampleState.from(status("READY", false, false, true)));
        assertEquals(HomeSampleState.ACTIVATION_REQUIRED, HomeSampleState.from(status("CERTIFICATE_EXPIRED", false, false, true)));
    }

    @Test
    public void startingAndRotationBlockEntry() {
        assertEquals(HomeSampleState.STARTING, HomeSampleState.from(status("MODEL_PREPARING", true, false, false)));
        for (String rotation : new String[]{"KEY_ROTATION_PENDING", "KEY_ROTATION_REJECTED", "KEY_ROTATION_RATE_LIMITED", "KEY_ROTATION_RESTORING"}) {
            HomeSampleState state = HomeSampleState.from(status(rotation, true, false, true));
            assertTrue(state.isRotation());
            assertFalse(state.actionable());
        }
    }

    @Test
    public void readyRequiresValidCertificateCurrentConnectionAndKey() {
        assertEquals(HomeSampleState.READY, HomeSampleState.from(status("OFFLINE", true, false, true)));
        assertEquals(HomeSampleState.UNAVAILABLE, HomeSampleState.from(status("READY", null, false, true)));
        assertEquals(HomeSampleState.UNAVAILABLE, HomeSampleState.from(status("READY", true, true, true)));
        SdkState active = status("READY", true, false, true);
        assertEquals(HomeSampleState.UNAVAILABLE, HomeSampleState.from(new SdkState(active.snapshot, "连接失败", false)));
    }
}
