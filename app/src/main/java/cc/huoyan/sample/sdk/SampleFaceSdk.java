package cc.huoyan.sample.sdk;

import android.os.Build;
import android.os.Looper;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import cc.huoyan.sample.sdk.client.HuoyanSampleClient;
import cc.huoyan.sample.sdk.client.SdkConfig;
import cc.huoyan.sample.sdk.client.SdkFaceIdentity;
import cc.huoyan.sample.sdk.client.SdkLearningPage;
import cc.huoyan.sample.sdk.client.SdkSnapshot;
import cc.huoyan.sample.SampleApplication;
import cc.huoyan.sample.data.SPManager;
import cc.huoyan.sample.data.SampleStore;
import cc.huoyan.sample.domain.SampleStaff;

/**
 * 人脸沿用收菜客户端的完整 RGB888 协议，使用留样当前选定的同一台 SDK。
 * 每个实例仅在创建它的后台线程中调用和关闭，写入回执未知时不重放请求。
 */
public final class SampleFaceSdk implements AutoCloseable {
    private final HuoyanSampleClient client;
    private final SampleStore store;
    private final String endpoint;
    private final Thread owner = Thread.currentThread();
    private boolean closed;

    private SampleFaceSdk() {
        requireBackground();
        SampleApplication app = SampleApplication.getInstance();
        endpoint = connectionKey();
        boolean aidl = SPManager.getInstance().getBoolean("sdk_local_aidl") && Build.VERSION.SDK_INT >= 27;
        SdkConfig config = aidl ? SdkConfig.aidl() : SdkConfig.websocket(app.sdk.endpoint());
        client = new HuoyanSampleClient(app, config);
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
        prepare();
        return client.detectSingleFaceBounds(rgb, width, height);
    }

    public FaceMatch identify(byte[] rgb, int width, int height) throws Exception {
        prepare();
        // 识别必须对应同一张原图中的单个人脸，不能把多人中的任意命中当作操作者。
        client.detectSingleFaceBounds(rgb, width, height);
        SdkFaceIdentity result = client.faceIdentify(rgb, width, height);
        if (!result.isMatched()) return new FaceMatch(0, 0, false);
        if (result.getPersonId() <= 0 || !Float.isFinite(result.getSimilarity())
                || result.getSimilarity() < 0 || result.getSimilarity() > 1)
            throw new IOException("SDK 返回的人脸识别结果无效");
        SampleStaff staff = store.staffByPersonId(result.getPersonId());
        // 共享 SDK 可能包含收菜或其它客户端的人员，必须能映射到本机在职档案。
        boolean allowed = staff != null && staff.active && staff.faceUid > 0 && endpoint.equals(staff.faceEndpoint);
        return allowed ? new FaceMatch(result.getPersonId(), result.getSimilarity(), true)
                : new FaceMatch(0, 0, false);
    }

    public SampleStaff register(long staffId, byte[] rgb, int width, int height) throws Exception {
        SampleStaff staff = activeStaff(staffId);
        prepare();
        // 先用整帧排除无脸或多人，再按同一帧的自动检测框保存人脸小图。
        float[] bounds = client.detectSingleFaceBounds(rgb, width, height);
        FaceSampleCrop.RgbSample sample = FaceSampleCrop.crop(rgb, width, height, bounds);
        // 检测可能耗时，首次写入前重新核对设备和在职状态，不能提交已经过时的学习。
        if (!endpoint.equals(connectionKey())) throw new IOException("SDK 连接已变化，请重新操作");
        activeStaff(staffId);
        long uid = client.faceRegister(sample.rgb, sample.width, sample.height, staff.personId);
        try {
            activeStaff(staffId);
            store.updateStaffFace(staffId, uid, endpoint);
        } catch (RuntimeException failure) {
            // SDK 已确认成功、本地保存却失败时，仅按本次 UID 回滚，不能清空整个人员组。
            try {
                client.faceForgetByUid(uid);
            } catch (Exception rollback) {
                failure.addSuppressed(rollback);
            }
            throw failure;
        }
        return store.staff(staffId);
    }

    public List<FaceSample> samples(long staffId) throws Exception {
        SampleStaff staff = activeStaff(staffId);
        prepare();
        List<FaceSample> result = readSamples(staff.personId);
        saveSampleState(staff, result);
        return result;
    }

    public List<FaceSample> removeSample(long staffId, long uid) throws Exception {
        if (uid <= 0) throw new IllegalArgumentException("人脸样本编号无效");
        SampleStaff staff = activeStaff(staffId);
        prepare();
        List<FaceSample> previous = readSamples(staff.personId);
        boolean belongs = false;
        for (FaceSample sample : previous) if (sample.uid == uid) belongs = true;
        if (!belongs) throw new IOException("该样本不属于当前人员，请刷新样本列表");
        client.faceForgetByUid(uid);
        List<FaceSample> remaining = new ArrayList<>(previous);
        remaining.removeIf(sample -> sample.uid == uid);
        saveSampleState(staff, remaining);
        return Collections.unmodifiableList(remaining);
    }

    public void clearSamples(long staffId) throws Exception {
        SampleStaff staff = activeStaff(staffId);
        prepare();
        client.faceForget(staff.personId);
        store.updateStaffFace(staffId, 0, endpoint);
    }

    private List<FaceSample> readSamples(long personId) throws Exception {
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
        checkOwner();
        SampleStaff staff = store.staff(staffId);
        if (staff == null || !staff.active || staff.personId <= 0)
            throw new IllegalArgumentException("请选择在职人员");
        return staff;
    }

    private void prepare() throws Exception {
        checkOwner();
        if (!endpoint.equals(connectionKey())) throw new IOException("SDK 连接已变化，请重新操作");
        // 人员管理可先于菜品页面进入；公共初始化不等于激活，之后仍校验真实授权与模型。
        client.initialize();
        SdkSnapshot.Domain face = client.inspect().face;
        if (face == null || !face.detectFace || !Boolean.TRUE.equals(face.modelReady)
                || !Boolean.TRUE.equals(face.certificateValid) || Boolean.TRUE.equals(face.keyLost)
                || !("READY".equals(face.state) || "OFFLINE".equals(face.state)))
            throw new IOException("人脸服务未就绪，请检查当前 SDK 的人脸模型、授权与连接");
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
        client.close();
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
