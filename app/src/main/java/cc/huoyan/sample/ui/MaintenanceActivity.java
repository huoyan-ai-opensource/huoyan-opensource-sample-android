package cc.huoyan.sample.ui;

import android.content.Intent;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.CompoundButton;
import android.widget.TextView;

import androidx.core.content.FileProvider;

import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Arrays;

import cc.huoyan.sample.BuildConfig;
import cc.huoyan.sample.R;
import cc.huoyan.sample.data.SPManager;
import cc.huoyan.sample.data.RecognitionSettings;
import cc.huoyan.sample.common.LocalePreference;
import cc.huoyan.sample.common.ui.AlertConfirmDialogListener;
import cc.huoyan.sample.common.ui.AlertDialog;
import cc.huoyan.sample.common.ui.SelectOptionDialog;
import cc.huoyan.sample.device.DeviceInformation;
import cc.huoyan.sdk.client.HuoyanSdkClient;
import cc.huoyan.sdk.client.SdkConfig;
import cc.huoyan.sdk.client.model.Capability;
import cc.huoyan.sdk.client.model.CertInfo;
import cc.huoyan.sdk.client.model.StatusSnapshot;

/**
 * 留样系统设置：沿用收菜授权、安装包下载、语言和退出应用页面。
 */
public final class MaintenanceActivity extends ScreenActivity {
    public static final String SDK_APK_URL = cc.huoyan.sdk.client.deployment.SdkShell.DEFAULT_APK_URL;
    public static final String CLIENT_APK_URL = "http://f.huoyan.cc/apk/sample_app_lastest.apk";
    private static final String SDK_PACKAGE = "cc.huoyan";
    private boolean authorization, startedInAuthorization, awaitingPermission;
    private ActivationController activation;
    private InstallTarget pendingApk;

    private enum InstallTarget {
        SDK(SDK_APK_URL, SDK_PACKAGE, "object_sdk_lastest.apk", R.string.receipt_get_sdk,
                R.string.receipt_sdk_download_confirm, R.string.receipt_sdk_downloading,
                R.string.receipt_sdk_download_error, R.string.receipt_sdk_invalid_apk,
                R.string.receipt_sdk_install_error, R.string.receipt_sdk_permission),
        CLIENT(CLIENT_APK_URL, BuildConfig.APPLICATION_ID, "sample_app_lastest.apk", R.string.receipt_get_client,
                R.string.receipt_client_download_confirm, R.string.receipt_client_downloading,
                R.string.receipt_client_download_error, R.string.receipt_client_invalid_apk,
                R.string.receipt_client_install_error, R.string.receipt_client_permission);

        final String url, packageName, fileName;
        final int title, confirmation, downloading, downloadError, invalidApk, installError, permission;

        InstallTarget(String url, String packageName, String fileName, int title, int confirmation,
                      int downloading, int downloadError, int invalidApk, int installError, int permission) {
            this.url = url;
            this.packageName = packageName;
            this.fileName = fileName;
            this.title = title;
            this.confirmation = confirmation;
            this.downloading = downloading;
            this.downloadError = downloadError;
            this.invalidApk = invalidApk;
            this.installError = installError;
            this.permission = permission;
        }
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null) {
            authorization = state.getBoolean("authorization");
            awaitingPermission = state.getBoolean("awaitingPermission");
            String target = state.getString("pendingInstallTarget");
            if (target != null) pendingApk = InstallTarget.valueOf(target);
            else if (state.getBoolean("pendingApk")) pendingApk = InstallTarget.SDK;
        }
        SelectOptionDialog.listen(getSupportFragmentManager(), this, "maintenanceLanguage", (position, value) -> {
            LocalePreference.set(this, value);
            recreate();
        });
        startedInAuthorization = getIntent().getBooleanExtra("authorization", false);
        if (state == null) authorization = startedInAuthorization;
        activation = new ActivationController(this, () -> {
            if (authorization) readAuthorization();
        });
        render();
        boolean requestActivation = state == null && getIntent().getBooleanExtra("activate", false);
        if (authorization && !requestActivation && !activation.working()
                && getSupportFragmentManager().findFragmentByTag("activationInput") == null)
            readAuthorization();
        if (requestActivation)
            getWindow().getDecorView().post(activation::open);
    }

    private void render() {
        setContentView(authorization ? R.layout.receipt_authorization : R.layout.receipt_maintenance);
        ((TextView) findViewById(R.id.navTitle)).setText(authorization ? R.string.receipt_authorization : R.string.home_maintenance_title);
        ((TextView) findViewById(R.id.navBack)).setText(R.string.home_back);
        findViewById(R.id.navBack).setOnClickListener(v -> onBackPressed());
        if (authorization) {
            renderDeviceInformation(selectedSdkConfig());
            findViewById(R.id.authorizationRefresh).setOnClickListener(v -> readAuthorization());
            findViewById(R.id.authorizationObject).setOnClickListener(v -> activate());
        } else {
            String language = LocalePreference.get(this);
            ((TextView) findViewById(R.id.maintenanceLanguageValue)).setText(
                    "zh".equals(language) ? R.string.receipt_language_zh :
                            "en".equals(language) ? R.string.receipt_language_en : R.string.receipt_language_system);
            findViewById(R.id.maintenanceAuthorization).setOnClickListener(v -> {
                authorization = true;
                render();
                readAuthorization();
            });
            findViewById(R.id.maintenanceSdk).setOnClickListener(v -> confirmDownload(InstallTarget.SDK));
            findViewById(R.id.maintenanceClient).setOnClickListener(v -> confirmDownload(InstallTarget.CLIENT));
            CompoundButton faceEnabled = findViewById(R.id.maintenanceFaceSwitch);
            faceEnabled.setOnCheckedChangeListener(null);
            faceEnabled.setChecked(SPManager.getInstance().getBoolean("sample_face_enabled"));
            faceEnabled.setOnCheckedChangeListener((button, enabled) -> {
                SPManager preferences = SPManager.getInstance();
                if (preferences.getBoolean("sample_face_enabled") == enabled) return;
                preferences.putBoolean("sample_face_enabled", enabled);
                preferences.putInt("sample_face_revision", preferences.getInt("sample_face_revision", 0) + 1);
            });
            bindRecognitionSetting(R.id.recognitionSettingsFace, R.string.sample_recognition_settings_face,
                    "sampleFaceConfirmations", RecognitionSettings::faceConfirmations, RecognitionSettings::setFaceConfirmations);
            bindRecognitionSetting(R.id.recognitionSettingsSample, R.string.sample_recognition_settings_sample,
                    "sampleDishConfirmations", RecognitionSettings::sampleConfirmations, RecognitionSettings::setSampleConfirmations);
            findViewById(R.id.maintenanceLanguage).setOnClickListener(v -> SelectOptionDialog.show(
                    getSupportFragmentManager(), "maintenanceLanguage", getString(R.string.receipt_language),
                    Arrays.asList(getString(R.string.receipt_language_system), getString(R.string.receipt_language_zh),
                            getString(R.string.receipt_language_en)), Arrays.asList("system", "zh", "en"),
                    LocalePreference.get(this)));
            findViewById(R.id.maintenanceQuit).setOnClickListener(v -> finishAffinity());
        }
    }

    private void bindRecognitionSetting(int id, int title, String key,
                                        java.util.function.IntSupplier current, java.util.function.IntConsumer save) {
        android.view.View row = findViewById(id);
        ((TextView) row.findViewById(R.id.recognitionSettingLabel)).setText(title);
        TextView value = row.findViewById(R.id.recognitionSettingValue);
        value.setText(getString(R.string.sample_recognition_settings_count, current.getAsInt()));
        java.util.List<String> labels = new java.util.ArrayList<>(), values = new java.util.ArrayList<>();
        for (int count = RecognitionSettings.MIN_CONFIRMATIONS; count <= RecognitionSettings.MAX_CONFIRMATIONS; count++) {
            labels.add(getString(R.string.sample_recognition_settings_count, count));
            values.add(String.valueOf(count));
        }
        row.setOnClickListener(v -> SelectOptionDialog.show(getSupportFragmentManager(), key, getString(title),
                labels, values, String.valueOf(current.getAsInt())));
        SelectOptionDialog.listen(getSupportFragmentManager(), this, key, (position, selected) -> {
            if (position < 0 || position >= values.size() || !values.get(position).equals(selected))
                return;
            int count = Integer.parseInt(selected);
            save.accept(count);
            if (!authorization)
                ((TextView) findViewById(id).findViewById(R.id.recognitionSettingValue))
                        .setText(getString(R.string.sample_recognition_settings_count, count));
        });
    }

    private void activate() {
        if (!busy) activation.open();
    }

    private void readAuthorization() {
        // 选模弹窗重建后保持当前操作，取消或完成时再刷新授权，避免等待窗遮挡选择。
        if (busy || activation.working() || activation.choosing()) return;
        SdkConfig config = selectedSdkConfig();
        String connection = cc.huoyan.sample.SampleApplication.getInstance().sdk.connectionKey();
        renderDeviceInformation(config);
        for (int id : new int[]{R.id.authorizationInfo, R.id.service_start_time,
                R.id.service_expire_time, R.id.serial_type})
            ((TextView) findViewById(id)).setText(R.string.text_unavailable);
        task(getString(R.string.sample_authorization_reading), () -> {
            AuthorizationData data = new AuthorizationData();
            // 使用独立只读连接，不修改主页的状态轮询或触发初始化、激活。
            try (HuoyanSdkClient sdk = HuoyanSdkClient.create(getApplicationContext(), config)) {
                sdk.connect();
                long deadline = android.os.SystemClock.elapsedRealtime() + 6000;
                while (!sdk.isConnected() && android.os.SystemClock.elapsedRealtime() < deadline)
                    Thread.sleep(50);
                if (!sdk.isConnected())
                    throw new IOException(getString(R.string.sample_authorization_connection_failed));
                try {
                    Capability reply = sdk.getCapabilities();
                    if (reply != null && reply.getCode() == 0) data.capability = reply;
                    else
                        data.failure = authorizationFailure(reply == null ? null : reply.getReason());
                } catch (RuntimeException failure) {
                    data.failure = authorizationFailure(failure.getMessage());
                }
                try {
                    StatusSnapshot reply = sdk.getStatus();
                    if (reply != null && reply.getCode() == 0) data.status = reply;
                    else
                        data.failure = authorizationFailure(reply == null ? null : reply.getReason());
                } catch (RuntimeException failure) {
                    data.failure = authorizationFailure(failure.getMessage());
                }
                try {
                    CertInfo reply = sdk.getCertInfo();
                    if (reply != null && reply.getCode() == 0) data.certificate = reply;
                    else
                        data.failure = authorizationFailure(reply == null ? null : reply.getReason());
                } catch (RuntimeException failure) {
                    data.failure = authorizationFailure(failure.getMessage());
                }
            }
            return data;
        }, data -> {
            if (!connection.equals(cc.huoyan.sample.SampleApplication.getInstance().sdk.connectionKey())) {
                readAuthorization();
                return;
            }
            renderAuthorization(data);
        });
    }

    private void renderAuthorization(AuthorizationData data) {
        Boolean valid = data.status == null ? null : data.status.getCertificateValid();
        ((TextView) findViewById(R.id.authorizationInfo)).setText(valid == null ? R.string.receipt_unknown
                : valid ? R.string.panel_activation_status_active : R.string.panel_activation_status_inactive);
        String version = data.capability == null ? null : available(data.capability.getSdkVersionName());
        if (version == null && data.certificate != null)
            version = available(data.certificate.getSdkVersionName());
        if (version != null) showValue(R.id.sdk_version, version);
        if (data.certificate != null) {
            showValue(R.id.service_start_time, authorizationTime(data.certificate.getActivatedAt()));
            showValue(R.id.service_expire_time, authorizationTime(data.certificate.getExpiresAt()));
            showValue(R.id.serial_type, data.certificate.getLicenseType());
        }
        if (available(data.failure) != null)
            error(getString(R.string.sample_authorization_read_failed, data.failure));
    }

    private SdkConfig selectedSdkConfig() {
        SPManager preferences = SPManager.getInstance();
        return preferences.getBoolean("sdk_local_aidl") && Build.VERSION.SDK_INT >= 27 ? SdkConfig.aidl()
                : SdkConfig.websocket(preferences.getString("sdk_url", SdkConfig.DEFAULT_WS_ENDPOINT));
    }

    private String authorizationFailure(String reason) {
        String text = available(reason);
        return text == null ? getString(R.string.receipt_unknown) : text;
    }

    private void renderDeviceInformation(SdkConfig config) {
        showValue(R.id.app_version, BuildConfig.VERSION_NAME);
        showValue(R.id.device_model, Build.MODEL);
        showValue(R.id.hardware_serial, DeviceInformation.hardwareSerial(this));
        String version = null;
        if (config.requiresLocalShell()) {
            try {
                version = getPackageManager().getPackageInfo(SDK_PACKAGE, 0).versionName;
            } catch (android.content.pm.PackageManager.NameNotFoundException unavailable) {
                version = getString(R.string.receipt_not_installed);
            }
        }
        showValue(R.id.sdk_version, version);
    }

    private String authorizationTime(long seconds) {
        if (seconds <= 0 || seconds > Long.MAX_VALUE / 1000L) return null;
        return new java.text.SimpleDateFormat("yyyy/MM/dd HH:mm:ss", LocalePreference.locale(this))
                .format(new java.util.Date(seconds * 1000L));
    }

    private void showValue(int id, String value) {
        String text = available(value);
        ((TextView) findViewById(id)).setText(text == null ? getString(R.string.text_unavailable) : text);
    }

    private static String available(String value) {
        if (value == null) return null;
        String text = value.trim();
        return text.isEmpty() || "unknown".equalsIgnoreCase(text) || "null".equalsIgnoreCase(text) ? null : text;
    }

    private static final class AuthorizationData {
        Capability capability;
        StatusSnapshot status;
        CertInfo certificate;
        String failure;
    }

    private void confirmDownload(InstallTarget target) {
        if (busy || getSupportFragmentManager().findFragmentByTag("confirm") != null) return;
        new AlertDialog(getString(target.title), getString(target.confirmation, target.url),
                getString(R.string.button_confirm), getString(R.string.button_cancel), new AlertConfirmDialogListener() {
            @Override
            public void onConfirm() {
                downloadApk(target);
            }

            @Override
            public void onCancel() {
            }
        }).show(getSupportFragmentManager(), "confirm");
    }

    private File apkFile(InstallTarget target) {
        return new File(getCacheDir(), "sdk-install/" + target.fileName);
    }

    /**
     * 后台下载到专用缓存；校验真实包名后才交给系统安装器。
     */
    private void downloadApk(InstallTarget target) {
        task(getString(target.downloading), () -> {
            File apk = apkFile(target);
            File directory = apk.getParentFile();
            if (!directory.isDirectory() && !directory.mkdirs())
                throw new IOException(getString(target.downloadError));
            File partial = File.createTempFile("download-", ".apk", directory);
            HttpURLConnection connection = null;
            try {
                URL url = new URL(target.url);
                for (int redirects = 0; redirects <= 5; redirects++) {
                    connection = (HttpURLConnection) url.openConnection();
                    connection.setConnectTimeout(15000);
                    connection.setReadTimeout(30000);
                    connection.setInstanceFollowRedirects(false);
                    int code = connection.getResponseCode();
                    if (Arrays.asList(301, 302, 303, 307, 308).contains(code)) {
                        String location = connection.getHeaderField("Location");
                        if (location == null || redirects == 5)
                            throw new IOException(getString(target.downloadError));
                        url = new URL(url, location);
                        if (!"https".equals(url.getProtocol()) && !"http".equals(url.getProtocol()))
                            throw new IOException(getString(target.downloadError));
                        connection.disconnect();
                        continue;
                    }
                    if (code != 200)
                        throw new IOException(getString(target.downloadError) + " (HTTP " + code + ")");
                    long total = 0;
                    long lastProgress = 0;
                    try (InputStream input = connection.getInputStream(); FileOutputStream output = new FileOutputStream(partial)) {
                        byte[] buffer = new byte[32768];
                        int count;
                        while ((count = input.read(buffer)) != -1) {
                            total += count;
                            if (Thread.currentThread().isInterrupted() || total > 512L * 1024 * 1024)
                                throw new IOException(getString(target.downloadError));
                            output.write(buffer, 0, count);
                            long now = android.os.SystemClock.elapsedRealtime();
                            if (now - lastProgress >= 200) {
                                lastProgress = now;
                                showDownloadProgress(total, connection.getContentLengthLong());
                            }
                        }
                        output.getFD().sync();
                    }
                    if (total == 0 || (connection.getContentLengthLong() >= 0 && total != connection.getContentLengthLong()))
                        throw new IOException(getString(target.downloadError));
                    validateApk(partial, target);
                    if (apk.exists() && !apk.delete())
                        throw new IOException(getString(target.downloadError));
                    if (!partial.renameTo(apk))
                        throw new IOException(getString(target.downloadError));
                    return target;
                }
                throw new IOException(getString(target.downloadError));
            } finally {
                if (connection != null) connection.disconnect();
                partial.delete();
            }
        }, downloaded -> {
            pendingApk = downloaded;
            installApk();
        }, true);
    }

    private void validateApk(File file, InstallTarget target) throws IOException {
        PackageInfo archive = getPackageManager().getPackageArchiveInfo(file.getAbsolutePath(), 0);
        if (archive == null || !target.packageName.equals(archive.packageName))
            throw new IOException(getString(target.invalidApk));
    }

    /**
     * 下载进度复用识物的横向进度弹窗；回调只更新当前页面仍持有的等待框。
     */
    private void showDownloadProgress(long downloaded, long total) {
        runOnUiThread(() -> {
            androidx.fragment.app.Fragment fragment = getSupportFragmentManager().findFragmentByTag("work");
            if (!isFinishing() && fragment instanceof cc.huoyan.sample.common.ui.LoadingDialog) {
                ((cc.huoyan.sample.common.ui.LoadingDialog) fragment).setDownloadProgress(downloaded, total);
            }
        });
    }

    private void installApk() {
        if (pendingApk == null) return;
        InstallTarget target = pendingApk;
        try {
            File apk = apkFile(target);
            validateApk(apk, target);
            if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
                awaitingPermission = true;
                startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName())));
                return;
            }
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".sdkfiles", apk);
            startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
            pendingApk = null;
        } catch (Exception e) {
            awaitingPermission = false;
            pendingApk = null;
            error(getString(target.installError));
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (awaitingPermission) {
            awaitingPermission = false;
            if (Build.VERSION.SDK_INT < 26 || getPackageManager().canRequestPackageInstalls())
                installApk();
            else {
                InstallTarget target = pendingApk;
                pendingApk = null;
                error(getString(target == null ? R.string.receipt_sdk_permission : target.permission));
            }
        }
    }

    @Override
    public void onBackPressed() {
        if (busy || activation.working()) return;
        // 直接从首页等外部入口打开授权信息页时，点击返回应回到来源页；从系统设置切入时才返回系统设置。
        if (authorization && !startedInAuthorization) {
            authorization = false;
            render();
        } else super.onBackPressed();
    }

    @Override
    protected void onPostResume() {
        super.onPostResume();
        if (activation != null) activation.render();
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        state.putBoolean("authorization", authorization);
        state.putBoolean("awaitingPermission", awaitingPermission);
        if (pendingApk != null) state.putString("pendingInstallTarget", pendingApk.name());
        super.onSaveInstanceState(state);
    }
}
