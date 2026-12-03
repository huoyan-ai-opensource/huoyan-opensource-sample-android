package cc.huoyan.sample.ui;

import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

import cc.huoyan.sample.BuildConfig;
import cc.huoyan.sample.R;
import cc.huoyan.sample.SampleApplication;
import cc.huoyan.sample.sdk.SdkState;

/**
 * 留样工作台；业务入口按共享授权状态展示，本地资料始终可访问。
 */
public final class HomeActivity extends ScreenActivity {
    private SdkState status;
    private ActivationController activation;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_home);
        activation = new ActivationController(this);
        bind(R.id.homeRecognition, () -> open(RecordsActivity.class));
        bind(R.id.homePrint, () -> settings("printer"));
        bind(R.id.homeLearning, () -> catalog("dish"));
        bind(R.id.homeShop, () -> catalog("stall"));
        bind(R.id.homeGoods, () -> catalog("staff"));
        bind(R.id.homeMaintenance, () -> settings("system"));
        bind(R.id.homeScale, () -> settings("scale"));
        bind(R.id.homeCamera, () -> settings("camera"));
        bind(R.id.homeSdk, () -> open(SdkActivity.class));
        bind(R.id.aboutDevice, () -> settings("system"));
        bind(R.id.enterCheckout, () -> {
            HomeSampleState entry = HomeSampleState.from(status);
            if (entry == HomeSampleState.ACTIVATION_REQUIRED) activation.open();
            else if (entry == HomeSampleState.READY)
                openSampleEntry(new Intent(this, MainActivity.class));
        });
        text(R.id.homeClientVersion, getString(R.string.sample_ui_client_version, BuildConfig.VERSION_NAME));
        text(R.id.homeSdkVersion, "SDK: " + shellVersion());
        text(R.id.homeSerial, "SN: " + deviceSerial());
        text(R.id.homeConnection, getString(R.string.sample_ui_sdk_connection_mode, linkMode()));
        SampleApplication.getInstance().sdkState.observe(this, value -> {
            status = value;
            View progress = findViewById(R.id.homeSdkStartupProgress);
            if (progress != null) progress.setVisibility(value.ready() ? View.GONE : View.VISIBLE);
            renderEntry(HomeSampleState.from(value));
        });
    }


    /**
     * 识物壳版本号；未安装时显示占位。
     */
    private String shellVersion() {
        try {
            return getPackageManager().getPackageInfo("cc.huoyan", 0).versionName;
        } catch (Exception e) {
            return "—";
        }
    }

    /**
     * 设备硬件序列号；取不到时显示占位，不以 Android ID 冒充。
     */
    @android.annotation.SuppressLint("MissingPermission")
    private String deviceSerial() {
        String serial = null;
        try {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                // targetSdk 28 先检查电话权限；新系统仍可能限制序列号，异常时只读属性兜底。
                if (checkSelfPermission(android.Manifest.permission.READ_PHONE_STATE)
                        == android.content.pm.PackageManager.PERMISSION_GRANTED)
                    serial = android.os.Build.getSerial();
            } else {
                //noinspection deprecation
                serial = android.os.Build.SERIAL;
            }
        } catch (Exception ignored) {
            // 忽略，走系统属性兜底
        }
        if (serial == null || serial.isEmpty() || "unknown".equalsIgnoreCase(serial)) {
            serial = systemProperty("ro.serialno");
        }
        return (serial == null || serial.isEmpty() || "unknown".equalsIgnoreCase(serial)) ? "—" : serial;
    }

    /**
     * 读 ro.serialno 等系统属性（部分机型 Build.getSerial 返回 unknown）。
     */
    private String systemProperty(String key) {
        try {
            Class<?> clazz = Class.forName("android.os.SystemProperties");
            Object value = clazz.getMethod("get", String.class).invoke(null, key);
            return value instanceof String ? (String) value : null;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 当前 SDK 连接方式。
     */
    private String linkMode() {
        String saved = getSharedPreferences("sdk", MODE_PRIVATE).getString("link_mode", null);
        return getString("lan".equals(saved) ? R.string.land_sdk_ws : R.string.land_sdk_aidl);
    }

    @Override
    protected void onResume() {
        super.onResume();
        SampleApplication app = SampleApplication.getInstance();
        app.worker.execute(() -> {
            String summary = app.store.overview();
            runOnUiThread(() -> {
                if (!isDestroyed()) text(R.id.homeStoreSubtitle, summary);
            });
        });
        app.sdkState.refresh();
    }

    private void renderEntry(HomeSampleState state) {
        boolean ready = state == HomeSampleState.READY;
        boolean warning = state == HomeSampleState.ACTIVATION_REQUIRED || state.isRotation();
        int cardColor = getColor(warning ? R.color.home_checkout_unactivated
                : ready ? R.color.home_checkout_primary : R.color.home_checkout_starting);
        int buttonColor = getColor(warning ? R.color.home_checkout_action_unactivated
                : ready ? R.color.home_checkout_action_ready : R.color.home_checkout_action_starting);
        int foreground = getColor(ready ? R.color.home_checkout_primary : R.color.white);
        View card = findViewById(R.id.enterCheckout);
        card.setBackgroundTintList(android.content.res.ColorStateList.valueOf(cardColor));
        card.setEnabled(state.actionable());
        String hint = getString(state.hint);
        ((TextView) findViewById(R.id.homeActivationHint)).setText(hint);
        TextView action = findViewById(R.id.homeCheckoutAction);
        action.setText(state.action);
        action.setEnabled(state.actionable());
        action.setTextColor(foreground);
        action.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0,
                findViewById(R.id.homeCheckoutArrow) == null && state.actionable() ? R.drawable.land_icon_arrow_right : 0, 0);
        androidx.core.widget.TextViewCompat.setCompoundDrawableTintList(action, ColorStateList.valueOf(foreground));
        View button = findViewById(R.id.homeCheckoutButton);
        (button == null ? action : button).setBackgroundTintList(ColorStateList.valueOf(buttonColor));
        android.widget.ImageView arrow = findViewById(R.id.homeCheckoutArrow);
        if (arrow != null) {
            arrow.setImageTintList(ColorStateList.valueOf(foreground));
            arrow.setVisibility(state.actionable() ? View.VISIBLE : View.GONE);
        }
        findViewById(R.id.homeSdkStartupProgress).setVisibility(state == HomeSampleState.STARTING ? View.VISIBLE : View.GONE);
    }

    @Override
    protected void onPostResume() {
        super.onPostResume();
        if (activation != null) activation.render();
    }

    @Override
    public void onBackPressed() {
        if (activation == null || !activation.working()) super.onBackPressed();
    }

    private void text(int id, String text) {
        TextView view = findViewById(id);
        if (view != null) view.setText(text);
    }

    private void bind(int id, Runnable action) {
        View view = findViewById(id);
        if (view != null) view.setOnClickListener(v -> action.run());
    }

    private void open(Class<?> type) {
        startActivity(new Intent(this, type));
    }

    private void settings(String page) {
        Class<?> target = "system".equals(page) ? MaintenanceActivity.class
                : "printer".equals(page) ? SettingsActivity.class : DeviceSettingsActivity.class;
        startActivity(new Intent(this, target).putExtra("page", page));
    }

    private void catalog(String kind) {
        startActivity(new Intent(this, CatalogActivity.class).putExtra("kind", kind));
    }
}
