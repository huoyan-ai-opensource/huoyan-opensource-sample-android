package cc.huoyan.sdk.client.internal;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import cc.huoyan.app.aidl.BaseResultParcel;
import cc.huoyan.sdk.client.SdkLog;

/**
 * 进程连接上的应用资料上报。连接确认后独立调度，与识别请求线程隔离。
 */
final class ClientAppInfoReporter {
    /** 旧 SDK 对新 WS 命令的回执，也用于表示旧 AIDL 无对应事务。 */
    static final int UNSUPPORTED = 40002;
    /** SDK 尚未连接时的小间隔探测，不发送请求。 */
    private static final long CONNECT_RECHECK_SECONDS = 5;
    /** 应用资料上报周期。 */
    private static final long REPORT_INTERVAL_SECONDS = 180;
    /** 统一日志来源，日志不记录资料字段或远端原始消息。 */
    private static final String TAG = "ClientAppInfoReporter";

    /** 只持有应用上下文，读取当前安装包自身资料。 */
    private final Context context;
    /** 跟随当前客户端复用既有连接。 */
    private final SdkChannelBridge transport;
    /** 客户端统一日志出口。 */
    private final SdkLog log;
    /** 在 start 和 close 的同步边界内持有，切换客户端时关闭。 */
    private ScheduledExecutorService worker;
    private boolean observedConnected;
    private boolean unsupportedOnConnection;

    /** 绑定资料读取源和客户端通道，首次启动时才分配工作线程。 */
    ClientAppInfoReporter(Context context, SdkChannelBridge transport, SdkLog log) {
        this.context = context;
        this.transport = transport;
        this.log = log;
    }

    /** 幂等启用后台调度。 */
    synchronized void start() {
        if (worker != null) return;
        worker = Executors.newSingleThreadScheduledExecutor(command -> {
            Thread thread = new Thread(command, "sdk-client-app-info");
            thread.setDaemon(true);
            return thread;
        });
        worker.execute(this::reportAndSchedule);
    }

    /** 客户端关闭时取消排队上报，运行中的旧请求结束后不会再安排下一次。 */
    synchronized void close() {
        if (worker == null) return;
        worker.shutdownNow();
        worker = null;
        observedConnected = false;
        unsupportedOnConnection = false;
    }

    /** 通道未连接时等待原有重连，已发请求按资料上报周期再次调度。 */
    private void reportAndSchedule() {
        long delay = REPORT_INTERVAL_SECONDS;
        try {
            if (!transport.isConnected()) {
                observedConnected = false;
                unsupportedOnConnection = false;
                delay = CONNECT_RECHECK_SECONDS;
                return;
            }
            if (!observedConnected) {
                observedConnected = true;
                unsupportedOnConnection = false;
            }
            if (unsupportedOnConnection) {
                delay = CONNECT_RECHECK_SECONDS;
                return;
            }
            BaseResultParcel result = report();
            if (result == null) log.log(TAG, "应用资料上报未收到回执");
            else if (result.getCode() == UNSUPPORTED) {
                unsupportedOnConnection = true;
                delay = CONNECT_RECHECK_SECONDS;
            } else if (result.getCode() != 0)
                log.log(TAG, "应用资料上报失败，错误码 " + result.getCode());
        } catch (PackageManager.NameNotFoundException | RuntimeException failure) {
            log.log(TAG, "应用资料上报未完成：" + failure.getClass().getSimpleName());
        } finally {
            synchronized (this) {
                if (worker != null) worker.schedule(this::reportAndSchedule, delay, TimeUnit.SECONDS);
            }
        }
    }

    /** 读取本机应用安装信息，并用同一通道的一条普通请求提交。 */
    private BaseResultParcel report() throws PackageManager.NameNotFoundException {
        String appPackage = context.getPackageName();
        PackageManager manager = context.getPackageManager();
        PackageInfo info = manager.getPackageInfo(appPackage, 0);
        if (info.versionName == null || info.versionName.trim().isEmpty()) return null;
        CharSequence label = manager.getApplicationLabel(context.getApplicationInfo());
        String appName = label == null ? "" : label.toString().trim();
        if (appName.isEmpty()) appName = appPackage;
        return transport.reportClientAppInfo(appPackage, appName, info.versionName, serial());
    }

    /** Android 可能限制普通应用读取硬件序列号，缺失时由 SDK 读取本机来源。 */
    @SuppressLint({"HardwareIds", "MissingPermission"})
    private static String serial() {
        try {
            String value = Build.VERSION.SDK_INT >= 26 ? Build.getSerial() : Build.SERIAL;
            return value == null || value.trim().isEmpty() || Build.UNKNOWN.equalsIgnoreCase(value.trim())
                    ? null : value.trim();
        } catch (SecurityException unavailable) {
            return null;
        }
    }
}
