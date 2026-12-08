package cc.huoyan.sample;

import android.app.Application;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import cc.huoyan.sample.common.ui.ToastEx;
import cc.huoyan.sample.data.SampleStore;
import cc.huoyan.sample.sdk.SampleSdk;

/**
 * 应用级仓库和后台任务；页面不直接管理数据库连接或打印线程。
 */
public final class SampleApplication extends Application {
    private static SampleApplication instance;
    public final ExecutorService worker = Executors.newSingleThreadExecutor();
    public final ExecutorService devices = Executors.newSingleThreadExecutor();
    public SampleStore store;
    public SampleSdk sdk;
    public cc.huoyan.sample.sdk.SampleFaceSession faceSession;
    public cc.huoyan.sample.sdk.SdkMonitor sdkState;
    public cc.huoyan.sample.device.print.SamplePrintJobs printJobs;

    public static SampleApplication getInstance() {
        return instance;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        ToastEx.initialize(this);
        store = new SampleStore(this);
        sdk = new SampleSdk(this);
        faceSession = new cc.huoyan.sample.sdk.SampleFaceSession(this);
        sdkState = new cc.huoyan.sample.sdk.SdkMonitor();
        printJobs = new cc.huoyan.sample.device.print.SamplePrintJobs(this);
        sdk.startPersistentConnection();
        faceSession.start();
    }
}

