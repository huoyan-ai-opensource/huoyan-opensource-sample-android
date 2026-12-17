package cc.huoyan.sample.ui;

import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;

import cc.huoyan.sample.SampleApplication;
import cc.huoyan.sample.R;
import cc.huoyan.sample.common.AppText;
import cc.huoyan.sample.common.ui.*;

import java.util.concurrent.Callable;
import java.util.function.Consumer;

/**
 * 前台页面拥有回调和等待弹窗；退出后旧任务只完成本地写入，不向新页面回调。
 */
public abstract class ScreenActivity extends AppCompatActivity {
    private String appliedLanguage;
    protected boolean busy;
    private long generation;
    private Runnable pendingDelivery;
    private int previousOrientation;

    @Override
    protected void attachBaseContext(android.content.Context base) {
        appliedLanguage = cc.huoyan.sample.common.LocalePreference.locale(base).toLanguageTag();
        super.attachBaseContext(cc.huoyan.sample.common.LocalePreference.wrap(base));
    }

    @Override
    protected void onCreate(Bundle state) {
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO);
        super.onCreate(state);
        applyFullscreen();
        if (state != null && state.containsKey("work_previous_orientation"))
            setRequestedOrientation(state.getInt("work_previous_orientation"));
        androidx.fragment.app.Fragment old = getSupportFragmentManager().findFragmentByTag("work");
        if (old instanceof LoadingDialog) ((LoadingDialog) old).dismissAllowingStateLoss();
        // 确认操作只属于原前台页面；重建后取消未提交的弹窗，避免按钮持有失效回调。
        if (state != null)
            for (androidx.fragment.app.Fragment fragment : getSupportFragmentManager().getFragments())
                if (fragment instanceof AlertDialog || (fragment instanceof ChoiceDialog
                        && !fragment.requireArguments().getBoolean("persistentChoice")))
                    ((androidx.fragment.app.DialogFragment) fragment).dismissAllowingStateLoss();
    }

    @Override
    protected void onResume() {
        super.onResume();
        applyFullscreen();
    }

    @Override
    public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (focus) applyFullscreen();
    }

    /**
     * 在窗口创建与恢复焦点时立即进入沉浸式全屏，避免切页期间系统状态栏与导航栏闪现。
     */
    private void applyFullscreen() {
        Window window = getWindow();
        if (window == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            WindowManager.LayoutParams attributes = window.getAttributes();
            if (attributes.layoutInDisplayCutoutMode
                    != WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES) {
                attributes.layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
                window.setAttributes(attributes);
            }
        }
        View decorView = window.getDecorView();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsetsController controller = window.getInsetsController();
            if (controller != null) {
                controller.setSystemBarsBehavior(
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                controller.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
            }
            return;
        }
        decorView.setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    protected void error(String text) {
        ToastEx.showFailureToast(this, AppText.diagnostic(text));
    }

    protected void success(String text) {
        ToastEx.showSuccessToast(this, text);
    }

    protected void openSampleEntry(android.content.Intent intent) {
        cc.huoyan.sample.sdk.SdkState state = SampleApplication.getInstance().sdkState.getValue();
        if (state != null && state.ready()) startActivity(intent);
        else if (state != null && state.activationNeeded())
            startActivity(new android.content.Intent(this, MaintenanceActivity.class).putExtra("authorization", true).putExtra("activate", true));
        else startActivity(new android.content.Intent(this, SdkActivity.class));
    }

    protected void confirm(String title, String message, Runnable action) {
        new AlertDialog(title, message, getString(R.string.sample_face_confirm), getString(R.string.sample_face_cancel), new AlertConfirmDialogListener() {
            @Override
            public void onConfirm() {
                action.run();
            }

            @Override
            public void onCancel() {
            }
        }).show(getSupportFragmentManager(), "confirm");
    }

    protected <T> void task(String label, Callable<T> work, Consumer<T> result) {
        task(label, work, result, false);
    }

    protected <T> void task(String label, Callable<T> work, Consumer<T> result, boolean download) {
        if (busy || isFinishing()) return;
        busy = true;
        long token = ++generation;
        previousOrientation = getRequestedOrientation();
        setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LOCKED);
        LoadingDialog loading = new LoadingDialog(label);
        if (download) loading.setDownloadProgress(0, -1);
        loading.setCancelable(false);
        loading.show(getSupportFragmentManager(), "work");
        SampleApplication.getInstance().worker.execute(() -> {
            T value = null;
            Exception failure = null;
            try {
                value = work.call();
            } catch (Exception e) {
                failure = e;
            }
            final T completed = value;
            final Exception failed = failure;
            runOnUiThread(() -> {
                if (token != generation || isDestroyed() || isFinishing()) return;
                Runnable deliver = () -> {
                    busy = false;
                    loading.dismissAllowingStateLoss();
                    setRequestedOrientation(previousOrientation);
                    if (failed != null) onTaskFailure(failed);
                    else result.accept(completed);
                };
                if (getLifecycle().getCurrentState().isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))
                    deliver.run();
                else pendingDelivery = deliver;
            });
        });
    }

    protected void onTaskFailure(Exception e) {
        error(e.getMessage() == null ? getString(R.string.sample_ui_operation_failed) : e.getMessage());
    }

    @Override
    protected void onPostResume() {
        super.onPostResume();
        if (!cc.huoyan.sample.common.LocalePreference.locale(this).toLanguageTag().equals(appliedLanguage)) {
            recreate();
            return;
        }
        if (pendingDelivery != null) {
            Runnable delivery = pendingDelivery;
            pendingDelivery = null;
            delivery.run();
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        if (busy) state.putInt("work_previous_orientation", previousOrientation);
        super.onSaveInstanceState(state);
    }

    @Override
    public void onBackPressed() {
        if (!busy) super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        generation++;
        pendingDelivery = null;
        super.onDestroy();
    }
}
