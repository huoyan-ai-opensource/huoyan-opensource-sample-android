package cc.huoyan.sample.ui;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;

import androidx.lifecycle.AndroidViewModel;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 配置重建只恢复设备测试的等待与回执，已经提交的打印继续完成。
 */
public final class PrintSettingsModel extends AndroidViewModel {
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    final PrintSettingsPresenter presenter;

    public PrintSettingsModel(Application application) {
        super(application);
        presenter = new PrintSettingsPresenter(null, worker, new Handler(Looper.getMainLooper())::post,
                new PrinterSettingsDevice(application));
    }

    @Override
    protected void onCleared() {
        presenter.detach();
        worker.shutdown();
    }
}
