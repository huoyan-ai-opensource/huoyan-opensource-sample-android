package cc.huoyan.sample.ui;

import androidx.lifecycle.ViewModelProvider;
import androidx.fragment.app.Fragment;

import cc.huoyan.sample.common.ui.LoadingDialog;
import cc.huoyan.sample.common.ui.SelectOptionDialog;
import cc.huoyan.sample.R;

/**
 * 主页和授权页共用激活交互，页面重建只恢复展示，不重复提交。
 */
final class ActivationController {
    private final ScreenActivity host;
    private final ActivationModel model;
    private final Runnable completed;
    private boolean modelChoicePending;

    ActivationController(ScreenActivity host) {
        this(host, null);
    }

    ActivationController(ScreenActivity host, Runnable completed) {
        this.host = host;
        this.completed = completed;
        model = new ViewModelProvider(host).get(ActivationModel.class);
        host.getSupportFragmentManager().setFragmentResultListener("activationCode", host, (k, b) -> model.query(b.getString("code")));
        host.getSupportFragmentManager().setFragmentResultListener("activationModel", host, (k, b) -> model.select(b.getString("id")));
        SelectOptionDialog.listen(host.getSupportFragmentManager(), host, "activationModelSelection", (position, value) -> {
            if (position >= 0) model.select(value);
            else {
                boolean cancelled = model.stage.getValue() == ActivationModel.Stage.CHOOSING;
                model.cancelChoice();
                if (cancelled && completed != null) completed.run();
            }
        });
        host.getSupportFragmentManager().setFragmentResultListener("activationInputCancelled", host, (k, b) -> {
            if (model.stage.getValue() == ActivationModel.Stage.IDLE && completed != null)
                completed.run();
        });
        host.getSupportFragmentManager().setFragmentResultListener("activationModelDismiss", host, (k, b) -> {
            boolean cancelled = model.stage.getValue() == ActivationModel.Stage.CHOOSING;
            model.cancelChoice();
            if (cancelled && completed != null) completed.run();
        });
        model.stage.observe(host, value -> render());
    }

    void open() {
        if (model.stage.getValue() != ActivationModel.Stage.IDLE || host.getSupportFragmentManager().isStateSaved())
            return;
        if (host.getSupportFragmentManager().findFragmentByTag("activationInput") == null)
            new ActivateCodeDialog().show(host.getSupportFragmentManager(), "activationInput");
    }

    boolean working() {
        return model.working();
    }

    boolean choosing() {
        return model.stage.getValue() == ActivationModel.Stage.CHOOSING;
    }

    void render() {
        if (host.getSupportFragmentManager().isStateSaved()) return;
        ActivationModel.Stage stage = model.stage.getValue();
        Fragment waiting = host.getSupportFragmentManager().findFragmentByTag("activationWork");
        if (model.working()) {
            if (waiting == null) {
                LoadingDialog dialog = new LoadingDialog(host.getString(stage == ActivationModel.Stage.QUERYING
                        ? R.string.sample_ui_activation_querying : R.string.receipt_activation_working));
                dialog.setCancelable(false);
                dialog.showNow(host.getSupportFragmentManager(), "activationWork");
            }
        } else if (waiting instanceof LoadingDialog) ((LoadingDialog) waiting).dismiss();
        if (stage != ActivationModel.Stage.CHOOSING) modelChoicePending = false;
        if (stage == ActivationModel.Stage.CHOOSING && !modelChoicePending
                && host.getSupportFragmentManager().findFragmentByTag("selectOption") == null
                && host.getSupportFragmentManager().findFragmentByTag("modelChoice") == null) {
            modelChoicePending = true;
            java.util.List<String> labels = new java.util.ArrayList<>(), ids = new java.util.ArrayList<>();
            for (cc.huoyan.sdk.client.model.LicenseModel item : model.models) {
                labels.add(item.getModelName());
                ids.add(item.getModelCode());
            }
            SelectOptionDialog.show(host.getSupportFragmentManager(), "activationModelSelection",
                    host.getString(R.string.sample_sdk_choose_model_title), host.getString(R.string.sample_sdk_choose_model_hint),
                    labels, ids, null, true);
        }
        if (stage == ActivationModel.Stage.FINISHED) {
            if (model.success) host.success(model.message);
            else host.error(model.message);
            model.consumed();
            // 流程结束后重新核对真实授权，失败或结果未知也不能沿用旧证书。
            if (completed != null) completed.run();
        }
    }
}
