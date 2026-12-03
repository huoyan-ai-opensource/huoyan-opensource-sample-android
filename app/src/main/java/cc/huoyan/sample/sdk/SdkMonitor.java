package cc.huoyan.sample.sdk;

import android.os.Handler;
import android.os.Looper;

import androidx.lifecycle.LiveData;

import cc.huoyan.sample.SampleApplication;
import cc.huoyan.sdk.client.model.StatusSnapshot;
import cc.huoyan.sdk.client.model.DownloadProgress;

/**
 * 有可见页面时轮询；仅一个后台请求，避免页面叠加轮询阻塞设备通道。
 */
public final class SdkMonitor extends LiveData<SdkState> {
    private final Handler main = new Handler(Looper.getMainLooper());
    private boolean running;
    private final Runnable poll = this::refresh;

    public SdkMonitor() {
        setValue(new SdkState(null, "正在连接识物 SDK", false));
    }

    @Override
    protected void onActive() {
        refresh();
    }

    @Override
    protected void onInactive() {
        main.removeCallbacks(poll);
    }

    public void reset() {
        setValue(new SdkState(null, "正在连接识物 SDK", false));
        refresh();
    }

    public void refresh() {
        main.removeCallbacks(poll);
        if (running) return;
        running = true;
        SampleApplication app = SampleApplication.getInstance();
        String endpoint = app.sdk.connectionKey();
        app.devices.execute(() -> {
            SdkState state;
            try {
                StatusSnapshot status = app.sdk.status();
                String message = "";
                if ("MODEL_PREPARING".equals(status.getSdkState())) {
                    DownloadProgress progress = app.sdk.client().getDownloadProgress();
                    if (progress != null && progress.getCode() == 0 && progress.getTotal() > 0)
                        message = "模型下载 " + Math.min(100, progress.getDownloaded() * 100 / progress.getTotal()) + "%";
                }
                if (message.isEmpty())
                    message = status.getRecentError() == null ? "" : status.getRecentError();
                state = new SdkState(status, message, app.sdk.client().isConnected());
            } catch (Exception error) {
                state = new SdkState(null, error.getMessage(), false);
            }
            SdkState result = state;
            main.post(() -> {
                running = false;
                if (endpoint.equals(app.sdk.connectionKey())) setValue(result);
                if (hasActiveObservers()) main.postDelayed(poll, 2500);
            });
        });
    }
}
