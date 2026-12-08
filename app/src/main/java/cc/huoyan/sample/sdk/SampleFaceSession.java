package cc.huoyan.sample.sdk;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Looper;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import cc.huoyan.sample.sdk.client.HuoyanSampleClient;
import cc.huoyan.sample.sdk.client.SdkConfig;
import cc.huoyan.sample.sdk.client.SdkConnectionResult;

/**
 * 进程持有人脸客户端；专属线程串行访问，页面仅借用当前配置的一代会话。
 * 正常请求及页面退出不关闭连接，配置切换才释放旧客户端；故障只重连、不重放业务。
 */
public final class SampleFaceSession {
    private final Context context;
    private final SharedPreferences preferences;
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(command -> {
        Thread thread = new Thread(command, "sample-face-session");
        thread.setDaemon(true);
        return thread;
    });
    private final SharedPreferences.OnSharedPreferenceChangeListener configurationListener = (prefs, key) -> {
        if ("sdk_url".equals(key) || "sdk_local_aidl".equals(key)) configurationChanged();
    };
    private volatile Connection current;
    private Connection connected;
    private HuoyanSampleClient client;
    private ScheduledFuture<?> probe;
    private long retryMillis = 500;
    /**
     * 专属线程当前请求的取消标识；已发写入仍按原连接收尾。
     */
    private AtomicBoolean cancellation;

    /**
     * 应用持有监听器和线程，不引用页面。
     */
    public SampleFaceSession(Context context) {
        this.context = context.getApplicationContext();
        preferences = this.context.getSharedPreferences("sample_devices", Context.MODE_PRIVATE);
        current = readConnection();
        preferences.registerOnSharedPreferenceChangeListener(configurationListener);
    }

    /**
     * 启动只读连接维护，不初始化、激活或导入任何样本。
     */
    public void start() {
        scheduleProbe(0);
    }

    /**
     * 借用当前配置代次；即使地址切走后又切回，旧借用也不能提交到新连接。
     */
    Connection connection() {
        configurationChanged();
        return current;
    }

    /**
     * 在客户端专属线程执行一次业务，不在异常路径自动重放。
     */
    <T> T call(Connection expected, Operation<T> operation) throws Exception {
        if (Looper.myLooper() == Looper.getMainLooper())
            throw new IllegalStateException("人脸 SDK 调用必须在后台线程执行");
        if (Thread.currentThread().isInterrupted())
            throw new InterruptedException("人脸 SDK 调用已取消");
        AtomicBoolean cancelled = new AtomicBoolean();
        Future<T> request = worker.submit(() -> {
            cancellation = cancelled;
            try {
                requireCurrent(expected);
                HuoyanSampleClient selected = client(expected);
                return operation.run(selected);
            } catch (Exception failure) {
                if (current == expected) scheduleProbe(500);
                throw failure;
            } finally {
                cancellation = null;
            }
        });
        try {
            return request.get();
        } catch (InterruptedException failure) {
            // 尚未执行的业务取消；已发送的写入仍收尾，不打断回执或重放。
            cancelled.set(true);
            request.cancel(false);
            Thread.currentThread().interrupt();
            throw failure;
        } catch (ExecutionException failure) {
            Throwable cause = failure.getCause();
            if (cause instanceof Exception) throw (Exception) cause;
            if (cause instanceof Error) throw (Error) cause;
            throw new IllegalStateException("人脸 SDK 调用失败", cause);
        }
    }

    /**
     * 实际发送前校验配置和代次，不把旧任务迁移到新端点。
     */
    void requireCurrent(Connection expected) throws IOException {
        configurationChanged();
        if (current != expected) throw new IOException("SDK 连接已变化，请重新操作");
        if (cancellation != null && cancellation.get())
            throw new IOException("人脸 SDK 操作已取消");
    }

    /**
     * 仅专属线程创建、替换和释放底层客户端。
     */
    private HuoyanSampleClient client(Connection target) {
        if (connected != target || client == null) {
            if (client != null) client.close();
            client = null;
            SdkConfig config = target.aidl ? SdkConfig.aidl() : SdkConfig.websocket(target.endpoint);
            client = new HuoyanSampleClient(context, config);
            connected = target;
        }
        return client;
    }

    /**
     * 主线程偏好通知仅更新代次，阻塞连接和旧客户端释放交给后台线程。
     */
    private synchronized void configurationChanged() {
        Connection next = readConnection();
        if (next.key.equals(current.key)) return;
        current = next;
        retryMillis = 500;
        scheduleProbe(0);
    }

    /**
     * 一次快照读取模式和地址，避免拼出半份配置。
     */
    private Connection readConnection() {
        Map<String, ?> values = preferences.getAll();
        Object saved = values.get("sdk_url");
        String endpoint = saved == null ? cc.huoyan.sdk.client.SdkConfig.DEFAULT_WS_ENDPOINT : String.valueOf(saved);
        boolean local = Boolean.TRUE.equals(values.get("sdk_local_aidl"));
        return new Connection(endpoint + "|" + local, endpoint, local && Build.VERSION.SDK_INT >= 27);
    }

    /**
     * 只保留一个只读维护任务；失败指数退避，已连接后低频检查断线。
     */
    private synchronized void scheduleProbe(long delayMillis) {
        if (probe != null) probe.cancel(false);
        probe = worker.schedule(this::probeConnection, delayMillis, TimeUnit.MILLISECONDS);
    }

    /**
     * 只检查连通和能力；未安装或未激活不触发任何学习、删除或激活请求。
     */
    private void probeConnection() {
        Connection target = connection();
        boolean available = false;
        try {
            requireCurrent(target);
            SdkConnectionResult result = client(target).connect();
            available = result != null && result.isConnected();
        } catch (Exception failure) {
            if (Thread.currentThread().isInterrupted()) return;
        }
        synchronized (this) {
            if (current != target) return;
            long delay = available ? 30_000 : retryMillis;
            retryMillis = available ? 500 : Math.min(retryMillis * 2, 30_000);
            scheduleProbe(delay);
        }
    }

    /**
     * 单次借用固定的配置及代次，只有会话维护器能替换。
     */
    static final class Connection {
        final String key;
        final String endpoint;
        final boolean aidl;

        Connection(String key, String endpoint, boolean aidl) {
            this.key = key;
            this.endpoint = endpoint;
            this.aidl = aidl;
        }
    }

    /**
     * 业务只接收当前会话客户端，不获取连接释放权。
     */
    interface Operation<T> {
        T run(HuoyanSampleClient client) throws Exception;
    }
}
