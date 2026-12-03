package cc.huoyan.sample;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import cc.huoyan.sample.sdk.client.SdkException;
import cc.huoyan.sample.data.SampleStore;
import cc.huoyan.sample.domain.SampleStaff;
import cc.huoyan.sample.sdk.SampleFaceSdk;

import static org.junit.Assert.*;

/**
 * 用真实客户端连接隔离回环协议桩，验证人脸业务边界，不启动或改写真实 SDK。
 */
@RunWith(AndroidJUnit4.class)
public final class SampleFaceSdkDeviceTest {
    private static final int WIDTH = 7;
    private static final int HEIGHT = 5;
    private static final byte[] RGB = frame();
    private final SampleApplication app = (SampleApplication) InstrumentationRegistry
            .getInstrumentation().getTargetContext().getApplicationContext();

    @Test
    public void completeFaceFlowDetectsOriginalRgbRegistersFaceCropAndOnlyMutatesTheSelectedLocalStaff() throws Exception {
        try (Fixture fixture = new Fixture(); SampleFaceSdk sdk = SampleFaceSdk.open()) {
            SampleFaceSdkStub stub = fixture.stub;
            SampleStore store = fixture.store;
            long staffId = store.putEntry("staff", "留样员甲").id;
            long personId = store.staff(staffId).personId;
            long foreignUid = 8801;
            stub.samples.put(foreignUid, 1L);
            assertArrayEquals(new float[]{0.1f, 0.2f, 0.5f, 0.6f}, sdk.detect(RGB, WIDTH, HEIGHT), 0.001f);
            SampleStaff registered = sdk.register(staffId, RGB, WIDTH, HEIGHT);
            long first = registered.faceUid;
            assertEquals(9101, first);
            assertEquals(sdk.key(), registered.faceEndpoint);
            assertEquals(personId, (long) stub.samples.get(first));
            long second = sdk.register(staffId, RGB, WIDTH, HEIGHT).faceUid;
            assertEquals(9102, second);
            List<SampleFaceSdk.FaceSample> actual = sdk.samples(staffId);
            assertEquals(2, actual.size());
            assertEquals(first, actual.get(0).uid);
            assertTrue(actual.get(0).imageAvailable);
            assertTrue(actual.get(0).imageUrl.endsWith("/" + first));
            assertEquals(second, actual.get(1).uid);
            assertFalse(actual.get(1).imageAvailable);
            assertEquals("", actual.get(1).imageUrl);

            stub.identifyPersonId = personId;
            SampleFaceSdk.FaceMatch match = sdk.identify(RGB, WIDTH, HEIGHT);
            assertTrue(match.matched);
            assertEquals(personId, match.personId);
            assertEquals(0.93f, match.similarity, 0.001f);
            stub.identifyPersonId = 1L;
            assertFalse("共享 SDK 的外部人员不能作为留样人", sdk.identify(RGB, WIDTH, HEIGHT).matched);
            long unenrolled = store.putEntry("staff", "尚未录入人员").id;
            stub.identifyPersonId = store.staff(unenrolled).personId;
            assertFalse("没有当前端点录入凭据的本机人员不能通过", sdk.identify(RGB, WIDTH, HEIGHT).matched);
            stub.identifyPersonId = personId;
            store.setStaffActive(staffId, false);
            assertFalse("停用人员不能通过识别", sdk.identify(RGB, WIDTH, HEIGHT).matched);
            store.setStaffActive(staffId, true);

            failure(() -> sdk.removeSample(staffId, foreignUid));
            assertEquals("不能向 SDK 提交外部样本的删除", 0, stub.count("forgetByUid"));
            List<SampleFaceSdk.FaceSample> remaining = sdk.removeSample(staffId, first);
            assertEquals(1, remaining.size());
            assertEquals(second, remaining.get(0).uid);
            assertEquals(second, store.staff(staffId).faceUid);
            assertTrue(stub.samples.containsKey(foreignUid));
            sdk.clearSamples(staffId);
            assertEquals(0, store.staff(staffId).faceUid);
            assertTrue(stub.userSamples(personId).isEmpty());
            assertEquals(1, stub.samples.size());
            assertTrue(stub.samples.containsKey(foreignUid));
            assertFalse("样本清空后不能凭旧匹配回执通过", sdk.identify(RGB, WIDTH, HEIGHT).matched);

            assertEquals("同一连接只初始化一次", 1, stub.count("init"));
            assertTrue(stub.commands.indexOf("init") < stub.commands.indexOf("getStatus"));
            assertTrue(stub.commands.indexOf("getStatus") < stub.commands.indexOf("detectFace"));
            assertEquals(2, stub.count("register"));
            assertEquals(1, stub.count("forgetByUid"));
            assertEquals(1, stub.count("forget"));
            for (SampleFaceSdkStub.Frame image : stub.frames) {
                assertEquals("rgb", image.params.get("format").getAsString());
                if ("register".equals(image.command)) {
                    // 7×5 原图的框(.1,.2,.5,.6)扩边后覆盖[0,0,5,5]，按行取前5列。
                    assertEquals(5, image.params.get("width").getAsInt());
                    assertEquals(5, image.params.get("height").getAsInt());
                    assertEquals(5 * 5 * 3, image.rgb.length);
                    for (int row = 0; row < 5; row++)
                        for (int channel = 0; channel < 5 * 3; channel++)
                            assertEquals("学习小图像素必须来自本次原图", RGB[row * WIDTH * 3 + channel],
                                    image.rgb[row * 5 * 3 + channel]);
                    assertEquals(personId, image.params.get("person_id").getAsLong());
                } else {
                    assertEquals(WIDTH, image.params.get("width").getAsInt());
                    assertEquals(HEIGHT, image.params.get("height").getAsInt());
                    assertArrayEquals("检测和识别继续发送完整 RGB888 原图", RGB, image.rgb);
                }
            }
            assertTrue(stub.failures.toString(), stub.failures.isEmpty());
        }
    }

    @Test
    public void successfulInitDoesNotBypassMissingFaceCapabilityModelOrAuthorization() throws Exception {
        try (Fixture fixture = new Fixture()) {
            SampleFaceSdkStub stub = fixture.stub;
            long staffId = fixture.store.putEntry("staff", "留样员甲").id;
            for (int blocked = 0; blocked < 5; blocked++) {
                stub.faceCapability = blocked != 0;
                stub.modelReady = blocked != 1;
                stub.certificateValid = blocked != 2;
                stub.keyLost = blocked == 3;
                stub.state = blocked == 4 ? "MODEL_PREPARING" : "READY";
                try (SampleFaceSdk sdk = SampleFaceSdk.open()) {
                    assertTrue(failure(() -> sdk.register(staffId, RGB, WIDTH, HEIGHT))
                            .getMessage().contains("人脸服务未就绪"));
                }
            }
            assertEquals(5, stub.count("init"));
            assertEquals(5, stub.count("getStatus"));
            assertEquals(0, stub.count("detectFace"));
            assertEquals(0, stub.count("register"));
            assertEquals(0, fixture.store.staff(staffId).faceUid);
            assertTrue(stub.samples.isEmpty());
            assertTrue(stub.failures.toString(), stub.failures.isEmpty());
        }
    }

    @Test
    public void noFaceAndMultipleFacesNeverRegisterOrIdentifyAnOperator() throws Exception {
        try (Fixture fixture = new Fixture(); SampleFaceSdk sdk = SampleFaceSdk.open()) {
            SampleFaceSdkStub stub = fixture.stub;
            long staffId = fixture.store.putEntry("staff", "留样员甲").id;
            for (int faces : new int[]{0, 2}) {
                stub.faceCount = faces;
                failure(() -> sdk.register(staffId, RGB, WIDTH, HEIGHT));
                failure(() -> sdk.identify(RGB, WIDTH, HEIGHT));
            }
            assertEquals(4, stub.count("detectFace"));
            assertEquals(0, stub.count("register"));
            assertEquals(0, stub.count("identify"));
            assertEquals(0, fixture.store.staff(staffId).faceUid);
            // 离线授权有效且模型可用时仍允许本机工作。
            stub.faceCount = 1;
            stub.state = "OFFLINE";
            assertNotNull(sdk.detect(RGB, WIDTH, HEIGHT));
            assertTrue(stub.failures.toString(), stub.failures.isEmpty());
        }
    }

    @Test
    public void changingEndpointRejectsTheOldClientAndKeepsEqualUidsInDifferentStoresIsolated() throws Exception {
        try (Fixture fixture = new Fixture(); SampleFaceSdk first = SampleFaceSdk.open();
             SampleFaceSdkStub secondStub = new SampleFaceSdkStub()) {
            long staffId = fixture.store.putEntry("staff", "留样员甲").id;
            long personId = fixture.store.staff(staffId).personId;
            long firstUid = first.register(staffId, RGB, WIDTH, HEIGHT).faceUid;
            String firstKey = first.key();
            assertTrue(fixture.preferences.edit().putString("sdk_url", secondStub.endpoint()).commit());
            assertEquals("换设备不能沿用旧设备录入标记", 0, fixture.store.staff(staffId).faceUid);
            failure(() -> first.register(staffId, RGB, WIDTH, HEIGHT));
            failure(() -> first.clearSamples(staffId));
            assertEquals("冻结旧连接的客户端不能继续提交写入", 1, fixture.stub.count("register"));
            assertEquals(0, fixture.stub.count("forget"));
            assertTrue(secondStub.commands.isEmpty());
            try (SampleFaceSdk second = SampleFaceSdk.open()) {
                assertNotEquals(firstKey, second.key());
                SampleStaff onSecond = second.register(staffId, RGB, WIDTH, HEIGHT);
                assertEquals(personId, onSecond.personId);
                assertEquals("两台SDK可能返回相同UID", firstUid, onSecond.faceUid);
                assertEquals(second.key(), onSecond.faceEndpoint);
                second.clearSamples(staffId);
                assertEquals(0, fixture.store.staff(staffId).faceUid);
                assertTrue(secondStub.samples.isEmpty());
            }
            assertTrue(fixture.preferences.edit().putString("sdk_url", fixture.stub.endpoint()).commit());
            assertEquals(firstUid, fixture.store.staff(staffId).faceUid);
            assertEquals(firstKey, fixture.store.staff(staffId).faceEndpoint);
            fixture.stub.identifyPersonId = personId;
            assertTrue(first.identify(RGB, WIDTH, HEIGHT).matched);
            assertEquals("只清空第二台设备的人脸样本", 1, fixture.stub.samples.size());
            assertTrue(fixture.stub.failures.toString(), fixture.stub.failures.isEmpty());
            assertTrue(secondStub.failures.toString(), secondStub.failures.isEmpty());
        }
    }

    @Test
    public void switchingSdkOrDeactivatingStaffDuringDetectionPreventsTheFirstRegistrationWrite() throws Exception {
        try (Fixture fixture = new Fixture(); SampleFaceSdk sdk = SampleFaceSdk.open()) {
            long staffId = fixture.store.putEntry("staff", "留样员甲").id;
            fixture.stub.beforeNextDetectReply = () -> {
                if (!fixture.preferences.edit().putString("sdk_url", "ws://127.0.0.1:9/ws").commit())
                    throw new IllegalStateException("隔离测试切换端点失败");
            };
            failure(() -> sdk.register(staffId, RGB, WIDTH, HEIGHT));
            assertEquals(1, fixture.stub.count("detectFace"));
            assertEquals("耗时检测期间换设备不能继续写入旧底库", 0, fixture.stub.count("register"));
            assertTrue(fixture.preferences.edit().putString("sdk_url", fixture.stub.endpoint()).commit());
            fixture.stub.beforeNextDetectReply = () -> fixture.store.setStaffActive(staffId, false);
            failure(() -> sdk.register(staffId, RGB, WIDTH, HEIGHT));
            assertEquals(2, fixture.stub.count("detectFace"));
            assertEquals("耗时检测期间停用人员不能继续录入", 0, fixture.stub.count("register"));
            assertEquals(0, fixture.store.staff(staffId).faceUid);
            assertTrue(fixture.stub.samples.isEmpty());
            assertTrue(fixture.stub.failures.toString(), fixture.stub.failures.isEmpty());
        }
    }

    @Test
    public void unknownRegistrationIsNotReplayedOrRolledBackAndCanBeReconciledReadOnly() throws Exception {
        try (Fixture fixture = new Fixture(); SampleFaceSdk sdk = SampleFaceSdk.open()) {
            long staffId = fixture.store.putEntry("staff", "留样员甲").id;
            fixture.stub.disconnectNextWrite = "register";
            assertUnknown(failure(() -> sdk.register(staffId, RGB, WIDTH, HEIGHT)));
            assertEquals(1, fixture.stub.count("register"));
            assertEquals(0, fixture.stub.count("forgetByUid"));
            assertEquals(0, fixture.store.staff(staffId).faceUid);
            assertEquals(1, fixture.stub.samples.size());
            long uid = sdk.samples(staffId).get(0).uid;
            assertEquals(9101, uid);
            assertEquals(uid, fixture.store.staff(staffId).faceUid);
            assertEquals("查询核对不能重放注册", 1, fixture.stub.count("register"));
            assertEquals(0, fixture.stub.count("forgetByUid"));
            assertEquals(2, fixture.stub.count("init"));
            assertTrue(fixture.stub.failures.toString(), fixture.stub.failures.isEmpty());
        }
    }

    @Test
    public void unknownSingleAndGroupDeletionNeverClaimLocalSuccessOrReplayWrites() throws Exception {
        try (Fixture fixture = new Fixture(); SampleFaceSdk sdk = SampleFaceSdk.open()) {
            long staffId = fixture.store.putEntry("staff", "留样员甲").id;
            long first = sdk.register(staffId, RGB, WIDTH, HEIGHT).faceUid;
            fixture.stub.disconnectNextWrite = "forgetByUid";
            assertUnknown(failure(() -> sdk.removeSample(staffId, first)));
            assertEquals("回执未知时保留本地凭据直到查询核对", first, fixture.store.staff(staffId).faceUid);
            assertTrue(sdk.samples(staffId).isEmpty());
            assertEquals(0, fixture.store.staff(staffId).faceUid);
            assertEquals(1, fixture.stub.count("forgetByUid"));

            long second = sdk.register(staffId, RGB, WIDTH, HEIGHT).faceUid;
            fixture.stub.samples.put(8801L, 1L);
            fixture.stub.disconnectNextWrite = "forget";
            assertUnknown(failure(() -> sdk.clearSamples(staffId)));
            assertEquals(second, fixture.store.staff(staffId).faceUid);
            assertTrue(sdk.samples(staffId).isEmpty());
            assertEquals(0, fixture.store.staff(staffId).faceUid);
            assertEquals(1, fixture.stub.count("forget"));
            assertEquals(1, fixture.stub.count("forgetByUid"));
            assertTrue(fixture.stub.samples.containsKey(8801L));
            assertTrue(fixture.stub.failures.toString(), fixture.stub.failures.isEmpty());
        }
    }

    private static byte[] frame() {
        byte[] rgb = new byte[WIDTH * HEIGHT * 3];
        for (int i = 0; i < rgb.length; i++) rgb[i] = (byte) (i * 37 + 11);
        return rgb;
    }

    private static Exception failure(Checked work) throws Exception {
        try {
            work.run();
            fail("本次操作必须拒绝或返回未知结果");
            throw new AssertionError();
        } catch (Exception expected) {
            return expected;
        }
    }

    private static void assertUnknown(Exception failure) {
        assertTrue(failure.toString(), failure instanceof SdkException);
        assertTrue("回执中断必须标记结果未知", ((SdkException) failure).isResultUnknown());
    }

    private interface Checked {
        void run() throws Exception;
    }

    private final class Fixture implements AutoCloseable {
        final SharedPreferences preferences = app.getSharedPreferences("sample_devices", Context.MODE_PRIVATE);
        final Map<String, ?> previousPreferences = new HashMap<>(preferences.getAll());
        final SampleStore previousStore = app.store;
        final String database = "sample-face-protocol-" + UUID.randomUUID() + ".db";
        final SampleStore store = new SampleStore(app, database);
        final SampleFaceSdkStub stub;

        Fixture() throws Exception {
            stub = new SampleFaceSdkStub();
            assertTrue(preferences.edit().putString("sdk_url", stub.endpoint())
                    .putBoolean("sdk_local_aidl", false).putBoolean("sample_face_enabled", false).commit());
            app.store = store;
        }

        @Override
        public void close() throws Exception {
            app.store = previousStore;
            try {
                store.close();
                app.deleteDatabase(database);
                SharedPreferences.Editor restore = preferences.edit().clear();
                for (Map.Entry<String, ?> entry : previousPreferences.entrySet()) {
                    Object value = entry.getValue();
                    if (value instanceof String) restore.putString(entry.getKey(), (String) value);
                    else if (value instanceof Boolean)
                        restore.putBoolean(entry.getKey(), (Boolean) value);
                    else if (value instanceof Integer)
                        restore.putInt(entry.getKey(), (Integer) value);
                    else if (value instanceof Long) restore.putLong(entry.getKey(), (Long) value);
                    else if (value instanceof Float)
                        restore.putFloat(entry.getKey(), (Float) value);
                    else if (value instanceof Set)
                        restore.putStringSet(entry.getKey(), new HashSet<>((Set<String>) value));
                }
                assertTrue("恢复原设备偏好", restore.commit());
            } finally {
                stub.close();
            }
        }
    }
}
