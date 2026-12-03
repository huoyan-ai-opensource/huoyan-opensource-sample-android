package cc.huoyan.sample.ui;

import android.os.Bundle;
import android.view.View;
import android.widget.*;

import java.util.*;
import java.util.function.Consumer;

import cc.huoyan.sample.R;
import cc.huoyan.sample.common.AppText;
import cc.huoyan.sample.data.SPManager;
import cc.huoyan.sample.device.DevicePreferences;
import cc.huoyan.sample.device.scale.*;

/**
 * 收菜原版配置与预览布局；暂停即释放相机或电子秤。
 */
public final class DeviceSettingsActivity extends ScreenActivity {
    private String page, cameraRole = "material";
    private CameraSettingsPanel cameraSettings;
    private ReceiptScale scale;
    private TextView scaleLabel;
    private ScaleReading reading;
    private boolean stable;
    private long scaleGeneration;
    private Consumer<String> selection;
    private final Map<String, EditText> fields = new HashMap<>();

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        page = getIntent().getStringExtra("page");
        if (state != null) cameraRole = state.getString("role", "material");
        getSupportFragmentManager().setFragmentResultListener("deviceChoice", this, (key, result) -> {
            Consumer<String> action = selection;
            selection = null;
            if (action != null) action.accept(result.getString("id"));
        });
        if ("camera".equals(page)) {
            settingsScreen(getString(R.string.home_camera_title), getString(R.string.land_camera_display_settings));
            visible(R.id.settingsPreviewFrame, true);
            text(R.id.settingsPreviewHint, getString(R.string.sample_ui_camera_preview_hint));
            cameraSettings = new CameraSettingsPanel(this, this::choose, cameraRole);
        } else {
            DevicePreferences.migrateScale();
            renderScalePage();
            if (state != null) for (Map.Entry<String, EditText> entry : fields.entrySet())
                if (state.containsKey("draft_" + entry.getKey()))
                    entry.getValue().setText(state.getString("draft_" + entry.getKey()));
        }
    }

    private void settingsScreen(String title, String heading) {
        stopScale();
        fields.clear();
        setContentView(R.layout.receipt_settings);
        text(R.id.navTitle, title);
        text(R.id.navBack, getString(R.string.home_back));
        findViewById(R.id.navBack).setOnClickListener(v -> onBackPressed());
        text(R.id.settingsTitle, heading);
        for (int id : new int[]{R.id.settingsRoles, R.id.settingsType, R.id.settingsDevice, R.id.settingsResolution,
                R.id.settingsRotation, R.id.settingsProtocol, R.id.settingsMirrorRow, R.id.settingsSerial, R.id.settingsBaud,
                R.id.settingsObjectUrl, R.id.settingsFaceUrl, R.id.settingsChooseSerial, R.id.settingsPreviewFrame, R.id.settingsWeight})
            visible(id, false);
    }

    private void settingsRow(int id, String label, String value, Runnable click) {
        View row = findViewById(id);
        row.setVisibility(View.VISIBLE);
        ((TextView) row.findViewById(R.id.settingLabel)).setText(label);
        ((TextView) row.findViewById(R.id.settingValue)).setText(value.replace("  ›", ""));
        row.setOnClickListener(v -> {
            try {
                click.run();
            } catch (RuntimeException e) {
                error(e.getMessage());
            }
        });
    }

    private void editorField(int id, String key, String label, String value, boolean numeric) {
        View row = findViewById(id);
        row.setVisibility(View.VISIBLE);
        ((TextView) row.findViewById(R.id.fieldLabel)).setText(label);
        EditText edit = row.findViewById(R.id.fieldInput);
        edit.setSaveEnabled(false);
        edit.setText(value);
        edit.setInputType(numeric ? android.text.InputType.TYPE_CLASS_NUMBER : android.text.InputType.TYPE_CLASS_TEXT);
        fields.put(key, edit);
    }

    private String value(String key) {
        return fields.get(key).getText().toString().trim();
    }

    private void text(int id, String value) {
        ((TextView) findViewById(id)).setText(value);
    }

    private void visible(int id, boolean visible) {
        findViewById(id).setVisibility(visible ? View.VISIBLE : View.GONE);
    }

    private void action(int id, String title, Runnable action) {
        UiKit.bindAction(findViewById(id), title, action);
    }

    private void options(String title, String[] values, Consumer<String> action) {
        List<String> labels = new ArrayList<>();
        for (String value : values) labels.add(AppText.deviceOption(value));
        choose(title, labels, Arrays.asList(values), action);
    }

    private void choose(String title, List<String> labels, List<String> ids, Consumer<String> action) {
        if (ids.isEmpty()) {
            error(getString(R.string.sample_ui_device_not_found));
            return;
        }
        selection = action;
        ChoiceDialog.create(title, "deviceChoice", labels.toArray(new String[0]), ids.toArray(new String[0])).show(getSupportFragmentManager(), "deviceChoice");
    }

    private void renderScalePage() {
        settingsScreen(getString(R.string.home_scale_title), getString(R.string.sample_ui_connection_config));
        SPManager sp = SPManager.getInstance();
        String transport = sp.getString("scale_transport", "USB 串口");
        boolean serial = "设备串口".equals(transport);
        boolean aclas = "顶尖 Aclas".equals(transport);
        settingsRow(R.id.settingsType, getString(R.string.checkout_sdk_connection), AppText.deviceOption(transport) + "  ›",
                () -> options(getString(R.string.sample_ui_scale_connection), new String[]{"USB 串口", "设备串口", "顶尖 Aclas"}, selected -> {
                    sp.putString("scale_transport", selected);
                    renderScalePage();
                }));
        settingsRow(R.id.settingsDevice, getString(aclas ? R.string.sample_ui_scale_aclas_port
                        : serial ? R.string.sample_ui_device_serial_port : R.string.sample_ui_usb_serial_scale),
                (aclas ? sp.getString("scale_aclas_path", getString(R.string.sample_ui_choose)) : serial ? sp.getString("scale_serial_path", "/dev/ttyS1") : sp.getString("scale_device", getString(R.string.sample_ui_choose))) + "  ›", () -> {
                    if (aclas) {
                        task(getString(R.string.sample_ui_aclas_reading_ports), () -> {
                            try (ReceiptScale s = new ReceiptScale(this)) {
                                return s.aclasPaths();
                            } catch (LinkageError e) {
                                throw new IllegalStateException(getString(R.string.sample_ui_aclas_driver_failed), e);
                            }
                        }, paths -> choose(getString(R.string.sample_ui_scale_aclas_port), paths, paths, path -> {
                            sp.putString("scale_aclas_path", path);
                            renderScalePage();
                        }));
                        return;
                    }
                    try (ReceiptScale s = new ReceiptScale(this)) {
                        if (serial) {
                            List<String> paths = s.serialPaths();
                            choose(getString(R.string.sample_ui_device_serial_port), paths, paths, path -> {
                                sp.putString("scale_serial_path", path);
                                renderScalePage();
                            });
                        } else {
                            List<String> labels = new ArrayList<>(), ids = new ArrayList<>();
                            for (com.hoho.android.usbserial.driver.UsbSerialDriver d : s.devices()) {
                                labels.add((d.getDevice().getProductName() == null ? AppText.deviceOption("USB 串口") : d.getDevice().getProductName()) + " " + ReceiptScale.id(d));
                                ids.add(ReceiptScale.id(d));
                            }
                            choose(getString(R.string.sample_ui_choose_scale), labels, ids, id -> {
                                sp.putString("scale_device", id);
                                renderScalePage();
                            });
                        }
                    }
                });
        if (!aclas)
            settingsRow(R.id.settingsProtocol, getString(R.string.sample_ui_device_protocol), AppText.deviceOption(sp.getString("scale_protocol", "触为")) + "  ›",
                    () -> options(getString(R.string.sample_ui_scale_protocol), new String[]{"触为", "恒定"}, protocol -> {
                        sp.putString("scale_protocol", protocol);
                        renderScalePage();
                    }));
        if (serial)
            editorField(R.id.settingsSerial, "serialPath", getString(R.string.sample_ui_serial_path), sp.getString("scale_serial_path", "/dev/ttyS1"), false);
        if (!aclas)
            editorField(R.id.settingsBaud, "baud", getString(R.string.sample_ui_baud), sp.getString("scale_baud", "9600"), true);
        text(R.id.settingsConfigHint, getString(aclas ? R.string.sample_ui_aclas_config_hint : R.string.sample_ui_scale_config_hint));
        text(R.id.settingsPreviewTitle, getString(R.string.sample_ui_live_weight));
        text(R.id.settingsPreviewHint, getString(R.string.sample_ui_scale_preview_hint));
        visible(R.id.settingsWeight, true);
        scaleLabel = findViewById(R.id.settingsWeight);
        action(R.id.settingsSave, getString(R.string.sample_ui_serial_save), () -> {
            saveScaleSettings();
            success(getString(R.string.sample_ui_serial_saved));
        });
        action(R.id.settingsSecondary, getString(R.string.sample_ui_scale_connect_weight), () -> {
            saveScaleSettings();
            startScale();
        });
    }

    private void saveScaleSettings() {
        SPManager sp = SPManager.getInstance();
        if ("顶尖 Aclas".equals(sp.getString("scale_transport", "USB 串口"))) {
            if (sp.getString("scale_aclas_path", "").isEmpty())
                throw new IllegalArgumentException(getString(R.string.sample_ui_choose_aclas_port));
            return;
        }
        int baud;
        try {
            baud = Integer.parseInt(value("baud"));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(getString(R.string.sample_ui_invalid_baud));
        }
        if (!Arrays.asList(1200, 2400, 4800, 9600, 19200, 38400, 57600, 115200).contains(baud))
            throw new IllegalArgumentException(getString(R.string.sample_ui_unsupported_baud));
        if (fields.containsKey("serialPath")) {
            String path = value("serialPath");
            if (!path.matches("/dev/tty(?:S|USB|ACM|AMA)[0-9]+"))
                throw new IllegalArgumentException(getString(R.string.sample_ui_invalid_serial_path));
            sp.putString("scale_serial_path", path);
        }
        sp.putString("scale_baud", Integer.toString(baud));
    }

    private void startScale() {
        TextView label = scaleLabel;
        stopScale();
        scaleLabel = label;
        long token = ++scaleGeneration;
        SPManager sp = SPManager.getInstance();
        scale = new ReceiptScale(this);
        try {
            ReceiptScale.Listener listener = new ReceiptScale.Listener() {
                @Override
                public void reading(ScaleReading v, boolean isStable) {
                    runOnUiThread(() -> {
                        if (token != scaleGeneration || scale == null || isFinishing()) return;
                        reading = v;
                        stable = isStable;
                        if (scaleLabel != null)
                            scaleLabel.setText(v.kg.toPlainString() + " kg · " + getString(isStable ? R.string.text_stable : R.string.sample_ui_weight_unstable));
                    });
                }

                @Override
                public void error(String text) {
                    runOnUiThread(() -> {
                        if (token == scaleGeneration && scale != null) {
                            reading = null;
                            stable = false;
                            if (scaleLabel != null) scaleLabel.setText("— kg");
                            DeviceSettingsActivity.this.error(text);
                        }
                    });
                }
            };
            DevicePreferences.startScale(scale, listener);
        } catch (Exception e) {
            stopScale();
            error(getString(R.string.sample_ui_scale_connection_failed, e.getMessage()));
        }
    }

    private void stopScale() {
        scaleGeneration++;
        if (scale != null) {
            scale.close();
            scale = null;
        }
        reading = null;
        stable = false;
        if (scaleLabel != null) scaleLabel.setText("— kg");
    }


    @Override
    protected void onPostResume() {
        super.onPostResume();
        // AppCompat 在当前回调之后才分发 RESUMED，下一次主线程调度再绑定预览。
        getWindow().getDecorView().post(() -> {
            if (cameraSettings != null) cameraSettings.start();
        });
    }

    @Override
    protected void onPause() {
        if (cameraSettings != null) cameraSettings.stop();
        stopScale();
        super.onPause();
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        if (cameraSettings != null) state.putString("role", cameraSettings.role());
        for (Map.Entry<String, EditText> entry : fields.entrySet())
            state.putString("draft_" + entry.getKey(), entry.getValue().getText().toString());
        super.onSaveInstanceState(state);
    }

    @Override
    public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request == 72 && results.length > 0 && results[0] == android.content.pm.PackageManager.PERMISSION_GRANTED && cameraSettings != null)
            cameraSettings.start();
    }
}
