package cc.huoyan.sample.ui;

import android.os.Handler;
import android.os.Looper;

import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;

import java.util.Collections;
import java.util.List;

import cc.huoyan.sample.SampleApplication;
import cc.huoyan.sample.R;
import cc.huoyan.sample.common.AppText;
import cc.huoyan.sdk.client.HuoyanSdkClient;
import cc.huoyan.sdk.client.model.*;
import cc.huoyan.sdk.client.activation.ActivationCode;

/**
 * 查询、选模和提交属于同一会话；重建页面只重放展示，不重发激活请求。
 */
public final class ActivationModel extends ViewModel {
    public enum Stage {IDLE, QUERYING, CHOOSING, ACTIVATING, FINISHED}

    public final MutableLiveData<Stage> stage = new MutableLiveData<>(Stage.IDLE);
    public List<LicenseModel> models = Collections.emptyList();
    public String message;
    public boolean success;
    private HuoyanSdkClient client;
    private String code;
    private final Handler main = new Handler(Looper.getMainLooper());

    public boolean working() {
        return stage.getValue() == Stage.QUERYING || stage.getValue() == Stage.ACTIVATING;
    }

    public void query(String input) {
        if (stage.getValue() != Stage.IDLE) return;
        code = ActivationCode.normalize(input);
        stage.setValue(Stage.QUERYING);
        SampleApplication app = SampleApplication.getInstance();
        app.devices.execute(() -> {
            try {
                HuoyanSdkClient target = app.sdk.ready();
                LicenseModels reply = target.queryLicenseModels(code);
                if (reply == null || reply.getCode() != 0)
                    throw new IllegalStateException(reply == null ? AppText.text(R.string.sample_ui_activation_no_reply) : reply.getReason());
                if (reply.getModels().isEmpty())
                    throw new IllegalStateException(AppText.text(R.string.sample_ui_activation_no_models));
                for (LicenseModel model : reply.getModels())
                    if (model == null || model.getModelCode() == null || model.getModelName() == null)
                        throw new IllegalStateException(AppText.text(R.string.sample_ui_activation_incomplete_model));
                main.post(() -> {
                    client = target;
                    models = reply.getModels();
                    stage.setValue(Stage.CHOOSING);
                });
            } catch (Exception e) {
                main.post(() -> finish(false, e.getMessage() == null ? AppText.text(R.string.sample_ui_activation_query_failed) : e.getMessage()));
            }
        });
    }

    public void select(String selected) {
        if (stage.getValue() != Stage.CHOOSING) return;
        boolean exists = false;
        for (LicenseModel model : models) if (model.getModelCode().equals(selected)) exists = true;
        if (!exists) return;
        stage.setValue(Stage.ACTIVATING);
        SampleApplication.getInstance().devices.execute(() -> {
            BaseResult reply;
            try {
                reply = client.activate(code, selected);
            } catch (Exception e) {
                reply = null;
            }
            BaseResult result = reply;
            main.post(() -> {
                finish(result != null && result.getCode() == 0, result == null ? AppText.text(R.string.sample_ui_activation_unknown)
                        : result.getCode() == 0 ? AppText.text(R.string.sample_ui_activation_complete) : result.getReason());
                SampleApplication.getInstance().sdkState.refresh();
            });
        });
    }

    public void cancelChoice() {
        if (stage.getValue() == Stage.CHOOSING) stage.setValue(Stage.IDLE);
    }

    public void consumed() {
        if (stage.getValue() == Stage.FINISHED) {
            code = null;
            client = null;
            stage.setValue(Stage.IDLE);
        }
    }

    private void finish(boolean ok, String text) {
        success = ok;
        message = text;
        stage.setValue(Stage.FINISHED);
    }
}
