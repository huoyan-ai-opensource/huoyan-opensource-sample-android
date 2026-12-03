package cc.huoyan.sample.ui;

import androidx.lifecycle.ViewModelProvider;
import androidx.fragment.app.Fragment;

import cc.huoyan.sample.common.ui.LoadingDialog;
import cc.huoyan.sample.R;

/**
 * 主页和授权页共用激活交互，页面重建只恢复展示，不重复提交。
 */
final class ActivationController {
    private final ScreenActivity host;
    private final ActivationModel model;
    private boolean modelChoicePending;

    ActivationController(ScreenActivity host) {
        this.host = host;
        model = new ViewModelProvider(host).get(ActivationModel.class);
        host.getSupportFragmentManager().setFragmentResultListener("activationCode", host, (k, b) -> model.query(b.getString("code")));
        host.getSupportFragmentManager().setFragmentResultListener("activationModel", host, (k, b) -> model.select(b.getString("id")));
        host.getSupportFragmentManager().setFragmentResultListener("activationModelDismiss", host, (k, b) -> model.cancelChoice());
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
        if (stage == ActivationModel.Stage.CHOOSING && !modelChoicePending && host.getSupportFragmentManager().findFragmentByTag("modelChoice") == null) {
            modelChoicePending = true;
            String[] labels = new String[model.models.size()], ids = new String[labels.length];
            for (int i = 0; i < labels.length; i++) {
                cc.huoyan.sdk.client.model.LicenseModel item = model.models.get(i);
                labels[i] = item.getModelName() + " · " + item.getChip();
                ids[i] = item.getModelCode();
            }
            ChoiceDialog.create(host.getString(R.string.sample_ui_activation_choose_model), "activationModel", labels, ids).persistSelection().show(host.getSupportFragmentManager(), "modelChoice");
        }
        if (stage == ActivationModel.Stage.FINISHED) {
            if (model.success) host.success(model.message);
            else host.error(model.message);
            model.consumed();
        }
    }
}
