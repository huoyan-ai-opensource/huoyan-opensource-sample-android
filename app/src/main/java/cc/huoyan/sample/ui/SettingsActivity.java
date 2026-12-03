package cc.huoyan.sample.ui;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Switch;
import android.widget.TextView;

import androidx.fragment.app.DialogFragment;
import androidx.lifecycle.ViewModelProvider;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import cc.huoyan.sample.R;
import cc.huoyan.sample.common.ui.LoadingDialog;
import cc.huoyan.sample.common.ui.SelectOptionDialog;
import cc.huoyan.sample.data.SPManager;
import cc.huoyan.sample.device.print.SamplePrinter;

/**
 * 标签打印沿用识物的设备、纸宽和测试交互，自动打印只控制确认留样后的首次输出。
 */
public final class SettingsActivity extends ScreenActivity implements PrintSettingsPresenter.View {
    private static final String PROGRESS_TAG = "printerProgress";
    private final SPManager prefs = SPManager.getInstance();
    private PrintSettingsPresenter presenter;
    private Switch printModule;
    private TextView printerModel;
    private boolean refreshingSwitch;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        String page = getIntent().getStringExtra("page");
        if (!"printer".equals(page)) {
            Class<?> target = "camera".equals(page) || "scale".equals(page) ? DeviceSettingsActivity.class : MaintenanceActivity.class;
            startActivity(new Intent(this, target).putExtra("page", page));
            finish();
            return;
        }
        setContentView(R.layout.sample_settings);
        ((TextView) findViewById(R.id.navTitle)).setText(R.string.home_print_title);
        findViewById(R.id.navBack).setOnClickListener(v -> onBackPressed());
        presenter = new ViewModelProvider(this).get(PrintSettingsModel.class).presenter;
        printModule = findViewById(R.id.printModule);
        printModule.setContentDescription(getString(R.string.sample_auto_print_title));
        printModule.setChecked(prefs.isAutoPrintEnabled());
        printModule.setOnCheckedChangeListener((button, checked) -> {
            if (!refreshingSwitch && !presenter.isBusy()) prefs.putAutoPrintEnabled(checked);
        });
        printerModel = findViewById(R.id.printerModel);
        ((TextView) findViewById(R.id.printerTypeName)).setText(R.string.printer_escpos);
        findViewById(R.id.printInitNameLayout).setOnClickListener(v -> {
            if (presenter.isBusy()) return;
            List<String> types = Collections.singletonList(getString(R.string.printer_escpos));
            SelectOptionDialog.show(getSupportFragmentManager(), "printerType",
                    getString(R.string.settings_system_printer_type), types, types.get(0));
        });
        findViewById(R.id.printerModelLayout).setOnClickListener(v -> presenter.refresh(true));
        findViewById(R.id.printerPaperLayout).setOnClickListener(v -> {
            if (presenter.isBusy()) return;
            SelectOptionDialog.show(getSupportFragmentManager(), "printerPaper",
                    getString(R.string.printer_paper_width),
                    Arrays.asList(getString(R.string.printer_paper_58), getString(R.string.printer_paper_80)),
                    Arrays.asList("58", "80"), String.valueOf(prefs.getInt("printer_paper", 58)));
        });
        SelectOptionDialog.listen(getSupportFragmentManager(), this, "printerPaper", (position, value) -> {
            if (presenter.isBusy() || !("58".equals(value) || "80".equals(value))) return;
            prefs.putInt("printer_paper", Integer.parseInt(value));
            refreshPaper();
        });
        SelectOptionDialog.listen(getSupportFragmentManager(), this, "printerDevice", (position, value) -> {
            if (presenter.isBusy()) return;
            if (!presenter.devices().contains(value)) {
                error(getString(R.string.select_option_unavailable));
                return;
            }
            prefs.putString("printer_device", value);
            presenter.selectionChanged(value);
        });
        findViewById(R.id.communicationTest).setOnClickListener(v -> presenter.testConnection());
        findViewById(R.id.printTest).setOnClickListener(v -> presenter.print(prefs.getInt("printer_paper", 58)));
        findViewById(R.id.printerStatus).setVisibility(View.GONE);
        refreshPaper();
    }

    /**
     * 可见时静默枚举设备，不申请 USB 权限、不发送打印数据。
     */
    @Override
    protected void onPostResume() {
        super.onPostResume();
        if (presenter == null) return;
        refreshingSwitch = true;
        printModule.setChecked(prefs.isAutoPrintEnabled());
        refreshingSwitch = false;
        presenter.attach(this);
        // 进程重建不会重放测试打印；移除已没有对应任务的恢复等待窗。
        if (!presenter.isBusy()) dismissProgress();
        presenter.refresh(false);
    }

    private void refreshPaper() {
        ((TextView) findViewById(R.id.printerPaperWidth)).setText(prefs.getInt("printer_paper", 58) == 80
                ? R.string.printer_paper_80 : R.string.printer_paper_58);
    }

    @Override
    public void showSelection(String selected) {
        printerModel.setTextColor(android.graphics.Color.parseColor(selected == null ? "#C93636" : "#293A51"));
        printerModel.setText(selected == null ? getString(R.string.settings_system_printer_model_pick)
                : SamplePrinter.displayName(selected));
    }

    @Override
    public void showDevices(List<String> devices, String selected) {
        if (devices.isEmpty()) {
            noPrinter();
            return;
        }
        List<String> names = new ArrayList<>();
        for (String device : devices) names.add(SamplePrinter.displayName(device));
        SelectOptionDialog.show(getSupportFragmentManager(), "printerDevice",
                getString(R.string.settings_system_printer_model), names, devices, selected);
    }

    @Override
    public void showError(String message) {
        error(message);
    }

    @Override
    public void noPrinter() {
        error(getString(R.string.printer_select_device));
    }

    @Override
    public void connectionStarted() {
        showProgress();
    }

    @Override
    public void printStarted() {
        showProgress();
    }

    @Override
    public void connectionFinished(String failure) {
        dismissProgress();
        if (failure == null) success(getString(R.string.toast_printer_connected));
        else error(failure);
    }

    @Override
    public void printFinished(String failure) {
        dismissProgress();
        if (failure == null) success(getString(R.string.sample_print_sent));
        else error(failure);
    }

    /**
     * 等待状态由 ViewModel 恢复，旋转或返回前台不会重新提交测试打印。
     */
    private void showProgress() {
        setControlsEnabled(false);
        if (getSupportFragmentManager().isStateSaved()
                || getSupportFragmentManager().findFragmentByTag(PROGRESS_TAG) != null) return;
        LoadingDialog dialog = new LoadingDialog(getString(R.string.printer_working));
        dialog.setCancelable(false);
        dialog.showNow(getSupportFragmentManager(), PROGRESS_TAG);
    }

    private void dismissProgress() {
        setControlsEnabled(true);
        DialogFragment dialog = (DialogFragment) getSupportFragmentManager().findFragmentByTag(PROGRESS_TAG);
        if (dialog != null) dialog.dismissAllowingStateLoss();
    }

    private void setControlsEnabled(boolean enabled) {
        for (int id : new int[]{R.id.printInitNameLayout, R.id.printerModelLayout,
                R.id.communicationTest, R.id.printTest, R.id.printModule, R.id.printerPaperLayout})
            findViewById(id).setEnabled(enabled);
    }

    @Override
    public void onBackPressed() {
        if (presenter == null || !presenter.isBusy()) super.onBackPressed();
    }

    /**
     * 后台只保留应用上下文，离开页面时暂存一次性回执。
     */
    @Override
    protected void onStop() {
        if (presenter != null) presenter.detach();
        super.onStop();
    }
}
