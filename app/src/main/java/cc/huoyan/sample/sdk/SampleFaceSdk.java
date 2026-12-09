package cc.huoyan.sample.sdk;

import android.os.Looper;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import cc.huoyan.sample.sdk.client.HuoyanSampleClient;
import cc.huoyan.sample.sdk.client.SdkFaceIdentity;
import cc.huoyan.sample.sdk.client.SdkLearningPage;
import cc.huoyan.sample.sdk.client.SdkSnapshot;
import cc.huoyan.sample.SampleApplication;
import cc.huoyan.sample.data.SampleStore;
import cc.huoyan.sample.device.camera.CameraFrame;
import cc.huoyan.sample.device.camera.Nv21Rgb;
import cc.huoyan.sample.domain.SampleStaff;

/**
 * 人脸使用留样当前选定的 SDK，AIDL 送 RGB888，WS 送 JPEG。
 * 页面借用固定配置的一代应用会话；关闭借用不关闭连接，写入回执未知时不重放请求。
 */
public final class SampleFaceSdk implements AutoCloseable {
    private final SampleFaceSession session;
    private final SampleFaceSession.Connection connection;
    private final SampleStore store;
    private final String endpoint;
    private final Thread owner = Thread.currentThread();
    private boolean closed;

    private SampleFaceSdk() {
        requireBackground();
        SampleApplication app = SampleApplication.getInstance();
        session = app.faceSession;
        connection = session.connection();
        endpoint = connection.key;
        store = app.store;
    }

    public static SampleFaceSdk open() {
        return new SampleFaceSdk();
    }

    public static String connectionKey() {
        return SampleApplication.getInstance().sdk.connectionKey();
    }

    /**
     * 本实例冻结的连接标识，回执始终归属于实际发送的设备。
     */
    public String key() {
        return endpoint;
    }

    public float[] detect(byte[] rgb, int width, int height) throws Exception {
        return detect(rgb, width, height, null);
    }

    public float[] detect(CameraFrame frame) throws Exception {
        byte[] jpeg = connection.aidl ? null : SampleImageEncoding.cameraJpeg(frame);
        if (jpeg != null) return detect(null, 0, 0, jpeg);
        Nv21Rgb.Frame rgb = Nv21Rgb.convert(frame.getNv(), frame.getWidth(), frame.getHeight(), 0);
        return detect(rgb.pixels, rgb.width, rgb.height, null);
    }

    private float[] detect(byte[] rgb, int width, int height, byte[] preparedJpeg) throws Exception {
        checkOwner();
        return session.call(connection, client -> {
            prepare(client);
            byte[] jpeg = jpeg(preparedJpeg, rgb, width, height);
            return jpeg == null ? client.detectSingleFaceBounds(rgb, width, height)
                    : client.detectSingleFaceBoundsEncoded(jpeg, "jpeg");
        });
    }

    public FaceMatch identify(byte[] rgb, int width, int height) throws Exception {
        return detectAndIdentify(rgb, width, height, null).match;
    }

    public FaceRecognition detectAndIdentify(CameraFrame frame) throws Exception {
        byte[] jpeg = connection.aidl ? null : SampleImageEncoding.cameraJpeg(frame);
        if (jpeg != null) return detectAndIdentify(null, 0, 0, jpeg);
        Nv21Rgb.Frame rgb = Nv21Rgb.convert(frame.getNv(), frame.getWidth(), frame.getHeight(), 0);
        return detectAndIdentify(rgb.pixels, rgb.width, rgb.height, null);
    }

    private FaceRecognition detectAndIdentify(byte[] rgb, int width, int height, byte[] preparedJpeg) throws Exception {
        checkOwner();
        return session.call(connection, client -> {
            prepare(client);
            // 识别必须对应同一张原图中的单个人脸，不能把多人中的任意命中当作操作者。
            byte[] jpeg = jpeg(preparedJpeg, rgb, width, height);
            float[] bounds = jpeg == null ? client.detectSingleFaceBounds(rgb, width, height)
                    : client.detectSingleFaceBoundsEncoded(jpeg, "jpeg");
            session.requireCurrent(connection);
            SdkFaceIdentity result = jpeg == null ? client.faceIdentify(rgb, width, height)
                    : client.faceIdentifyEncoded(jpeg, "jpeg");
            if (!result.isMatched()) return new FaceRecognition(bounds, new FaceMatch(0, 0, false));
            if (result.getPersonId() <= 0 || !Float.isFinite(result.getSimilarity())
                    || result.getSimilarity() < 0 || result.getSimilarity() > 1)
                throw new IOException("SDK 返回的人脸识别结果无效");
            SampleStaff staff = store.staffByPersonId(result.getPersonId());
            // 共享 SDK 可能包含收菜或其它客户端的人员，必须能映射到本机在职档案。
            boolean allowed = staff != null && staff.active && staff.faceUid > 0 && endpoint.equals(staff.faceEndpoint);
            return new FaceRecognition(bounds, allowed ? new FaceMatch(result.getPersonId(), result.getSimilarity(), true)
                    : new FaceMatch(0, 0, false));
        });
    }

    public static final class FaceRecognition {
        public final float[] bounds;
        public final FaceMatch match;

        private FaceRecognition(float[] bounds, FaceMatch match) {
            this.bounds = bounds;
            this.match = match;
        }
    }

    private byte[] jpeg(byte[] prepared, byte[] rgb, int width, int height) {
        if (connection.aidl) return null;
        return prepared != null ? prepared : SampleImageEncoding.jpegBytes(rgb, width, height);
    }

    public SampleStaff register(long staffId, byte[] rgb, int width, int height) throws Exception {
        checkOwner();
        return session.call(connection, client -> {
            SampleStaff staff = activeStaff(staffId);
            prepare(client);
            // 先用整帧排除无脸或多人，再按同一帧的自动检测框保存人脸小图。
            byte[] jpeg = jpeg(null, rgb, width, height);
            float[] bounds = jpeg == null ? client.detectSingleFaceBounds(rgb, width, height)
                    : client.detectSingleFaceBoundsEncoded(jpeg, "jpeg");
            FaceSampleCrop.RgbSample sample = FaceSampleCrop.crop(rgb, width, height, bounds);
            session.requireCurrent(connection);
            activeStaff(staffId);
            long uid = connection.aidl ? client.faceRegister(sample.rgb, sample.width, sample.height, staff.personId)
                    : client.faceRegisterEncoded(SampleImageEncoding.jpegBytes(sample.rgb, sample.width, sample.height),
                    "jpeg", staff.personId);
            try {
                activeStaff(staffId);
                store.updateStaffFace(staffId, uid, endpoint);
            } catch (RuntimeException failure) {
                // 已发送的写入仍按原连接收尾，配置切换不能把回滚迁移到新端点。
                try {
                    client.faceForgetByUid(uid);
                } catch (Exception rollback) {
                    failure.addSuppressed(rollback);
                }
                throw failure;
            }
            return store.staff(staffId);
        });
    }

    public List<FaceSample> samples(long staffId) throws Exception {
        checkOwner();
        return session.call(connection, client -> {
            SampleStaff staff = activeStaff(staffId);
            prepare(client);
            List<FaceSample> result = readSamples(client, staff.personId);
            session.requireCurrent(connection);
            saveSampleState(staff, result);
            return result;
        });
    }

    public List<FaceSample> removeSample(long staffId, long uid) throws Exception {
        if (uid <= 0) throw new IllegalArgumentException("人脸样本编号无效");
        checkOwner();
        return session.call(connection, client -> {
            SampleStaff staff = activeStaff(staffId);
            prepare(client);
            List<FaceSample> previous = readSamples(client, staff.personId);
            boolean belongs = false;
            for (FaceSample sample : previous) if (sample.uid == uid) belongs = true;
            if (!belongs) throw new IOException("该样本不属于当前人员，请刷新样本列表");
            session.requireCurrent(connection);
            client.faceForgetByUid(uid);
            List<FaceSample> remaining = new ArrayList<>(previous);
            remaining.removeIf(sample -> sample.uid == uid);
            saveSampleState(staff, remaining);
            return Collections.unmodifiableList(remaining);
        });
    }

    public void clearSamples(long staffId) throws Exception {
        checkOwner();
        session.call(connection, client -> {
            SampleStaff staff = activeStaff(staffId);
            prepare(client);
            client.faceForget(staff.personId);
            store.updateStaffFace(staffId, 0, endpoint);
            return null;
        });
    }

    private List<FaceSample> readSamples(HuoyanSampleClient client, long personId) throws Exception {
        List<FaceSample> result = new ArrayList<>();
        for (SdkLearningPage.Image image : client.faceUserSamples(personId))
            result.add(new FaceSample(image.uid, image.available, image.url));
        return Collections.unmodifiableList(result);
    }

    private void saveSampleState(SampleStaff staff, List<FaceSample> images) {
        long uid = 0;
        for (FaceSample image : images) {
            uid = image.uid;
            if (image.uid == staff.faceUid) break;
        }
        store.updateStaffFace(staff.id, uid, endpoint);
    }

    private SampleStaff activeStaff(long staffId) {
        SampleStaff staff = store.staff(staffId);
        if (staff == null || !staff.active || staff.personId <= 0)
            throw new IllegalArgumentException("请选择在职人员");
        return staff;
    }

    private void prepare(HuoyanSampleClient client) throws Exception {
        session.requireCurrent(connection);
        // 人员管理可先于菜品页面进入；公共初始化不等于激活，之后仍校验真实授权与模型。
        client.initialize();
        SdkSnapshot.Domain face = client.inspect().face;
        if (face == null || !face.detectFace || !Boolean.TRUE.equals(face.modelReady)
                || !Boolean.TRUE.equals(face.certificateValid) || Boolean.TRUE.equals(face.keyLost)
                || !("READY".equals(face.state) || "OFFLINE".equals(face.state)))
            throw new IOException("人脸服务未就绪，请检查当前 SDK 的人脸模型、授权与连接");
        session.requireCurrent(connection);
    }

    private static void requireBackground() {
        if (Looper.myLooper() == Looper.getMainLooper())
            throw new IllegalStateException("人脸 SDK 调用必须在后台线程执行");
    }

    private void checkOwner() {
        requireBackground();
        if (closed || Thread.currentThread() != owner)
            throw new IllegalStateException("人脸 SDK 客户端已关闭或调用线程发生变化");
    }

    @Override
    public void close() {
        if (closed) return;
        checkOwner();
        closed = true;
    }

    public static final class FaceSample {
        public final long uid;
        public final boolean imageAvailable;
        public final String imageUrl;

        public FaceSample(long uid, boolean imageAvailable, String imageUrl) {
            this.uid = uid;
            this.imageAvailable = imageAvailable;
            this.imageUrl = imageUrl;
        }
    }

    public static final class FaceMatch {
        public final long personId;
        public final float similarity;
        public final boolean matched;

        public FaceMatch(long personId, float similarity, boolean matched) {
            this.personId = personId;
            this.similarity = similarity;
            this.matched = matched;
        }
    }
}
