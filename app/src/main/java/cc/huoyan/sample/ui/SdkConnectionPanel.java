package cc.huoyan.sample.ui;

import android.content.Context;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import cc.huoyan.sample.R;
import cc.huoyan.sample.common.ui.AlertConfirmDialogListener;
import cc.huoyan.sample.common.ui.AlertDialog;
import cc.huoyan.sample.common.ui.LoadingDialog;
import cc.huoyan.sample.data.SPManager;
import cc.huoyan.sdk.client.HuoyanSdkClient;
import cc.huoyan.sdk.client.SdkConfig;
import cc.huoyan.sdk.client.SdkDiscovery;
import cc.huoyan.sdk.client.model.StatusSnapshot;

/**
 * 识物 SDK 连接页的静态布局与交互，后台任务不持有页面 Context。
 */
final class SdkConnectionPanel implements SdkConnectionPresenter.View {
    private final ScreenActivity activity;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final SdkConnectionPresenter presenter;
    private final EditText address;
    private final TextView status;
    private final TextView probe;
    private final TextView discover;
    private final RecyclerView results;
    private final AddressAdapter adapter = new AddressAdapter();
    private boolean changingAddress;

    SdkConnectionPanel(ScreenActivity activity, Bundle state) {
        this.activity = activity;
        address = activity.findViewById(R.id.wsAddress);
        status = activity.findViewById(R.id.wsStatus);
        probe = activity.findViewById(R.id.wsProbe);
        discover = activity.findViewById(R.id.wsDiscover);
        results = activity.findViewById(R.id.wsResults);
        results.setLayoutManager(new LinearLayoutManager(activity));
        results.setAdapter(adapter);
        results.addItemDecoration(new RecyclerView.ItemDecoration() {
            @Override
            public void getItemOffsets(android.graphics.Rect out, View view, RecyclerView parent, RecyclerView.State state) {
                if (parent.getChildAdapterPosition(view) > 0)
                    out.top = activity.getResources().getDimensionPixelSize(R.dimen.dp_3);
            }
        });
        SPManager sp = SPManager.getInstance();
        SdkConnectionPresenter.Store store = new SdkConnectionPresenter.Store() {
            @Override
            public boolean isLan() {
                // 按业务实际使用的通道显示；历史本机 WS 仍归入 WS，不冒充 AIDL。
                return !sp.getBoolean("sdk_local_aidl");
            }

            @Override
            public String ip() {
                return sp.getString("sdk_lan_ip", SdkDiscovery.ipFromEndpoint(sp.getString("sdk_url", SdkConfig.DEFAULT_WS_ENDPOINT)));
            }

            @Override
            public void save(boolean lan, String ip) {
                sp.putSdkConnection(lan, ip);
            }
        };
        presenter = new SdkConnectionPresenter(this, store,
                new SdkGateway(activity.getApplicationContext()), worker, ui::post);
        address.setText(state == null ? store.ip() : state.getString("address", store.ip()));
        address.setContentDescription(activity.getString(R.string.land_sdk_device_ip));
        presenter.restore(state == null ? store.isLan() : state.getBoolean("lan"));
        activity.findViewById(R.id.sdkAidl).setOnClickListener(v -> {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O_MR1) {
                activity.error(activity.getString(R.string.sdk_local_aidl_requires_android));
                return;
            }
            presenter.selectLocal();
        });
        activity.findViewById(R.id.sdkWs).setOnClickListener(v -> presenter.selectLan());
        probe.setOnClickListener(v -> presenter.query(false, address.getText().toString()));
        discover.setOnClickListener(v -> presenter.query(true, address.getText().toString()));
        activity.findViewById(R.id.confirm).setOnClickListener(v -> presenter.save(address.getText().toString()));
        address.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (!changingAddress) presenter.addressChanged();
            }

            @Override
            public void afterTextChanged(Editable value) {
            }
        });
        resume();
    }

    @Override
    public void showChannel(boolean lan) {
        for (int id : new int[]{R.id.sdkAidl, R.id.sdkWs}) {
            TextView tab = activity.findViewById(id);
            boolean active = (id == R.id.sdkWs) == lan;
            tab.setSelected(active);
            tab.setTextColor(Color.parseColor(active ? "#3F3EED" : "#6E7C90"));
        }
        activity.findViewById(R.id.sdkLanContent).setVisibility(lan ? View.VISIBLE : View.GONE);
        activity.findViewById(R.id.sdkLocalContent).setVisibility(lan ? View.GONE : View.VISIBLE);
        activity.findViewById(R.id.sdkActions).setVisibility(lan ? View.VISIBLE : View.GONE);
        address.setEnabled(lan);
        ((TextView) activity.findViewById(R.id.sdkLocalStatus)).setText(R.string.land_connection_untested);
        resetQuery();
    }

    @Override
    public void invalidAddress() {
        address.setError(activity.getString(R.string.ws_invalid));
        activity.error(activity.getString(R.string.ws_invalid));
    }

    @Override
    public void saved(boolean lan, String ip) {
        if (lan) {
            changingAddress = true;
            address.setText(ip);
            address.setError(null);
            changingAddress = false;
        }
        activity.success(activity.getString(R.string.sdk_connection_saved,
                activity.getString(lan ? R.string.land_sdk_ws : R.string.land_sdk_aidl)));
    }

    @Override
    public void resetQuery() {
        closeLoading();
        setBusy(false);
        status.setText(R.string.land_connection_untested);
        showAddresses(java.util.Collections.emptyList());
    }

    @Override
    public void querying(boolean scan, String ip) {
        closeLoading();
        setBusy(true);
        showAddresses(java.util.Collections.emptyList());
        status.setText(R.string.land_connection_untested);
        if (activity.getSupportFragmentManager().isStateSaved()) return;
        LoadingDialog loading = new LoadingDialog(scan ? activity.getString(R.string.ws_scanning)
                : activity.getString(R.string.ws_testing, ip));
        loading.setCancelAction(() -> {
            presenter.cancel();
            resetQuery();
        });
        loading.showNow(activity.getSupportFragmentManager(), "sdkQuery");
    }

    @Override
    public void queryResult(boolean scan, String ip, Boolean result, List<String> found) {
        closeLoading();
        setBusy(false);
        if (scan) {
            showAddresses(found);
            if (found.isEmpty()) activity.error(activity.getString(R.string.ws_not_found));
            else activity.success(activity.getString(R.string.ws_found, found.size()));
        } else {
            boolean connected = Boolean.TRUE.equals(result);
            status.setText(connected ? R.string.receipt_sdk_available : R.string.receipt_sdk_unavailable);
            if (connected) activity.success(activity.getString(R.string.ws_test_success, ip));
            else activity.error(activity.getString(R.string.ws_test_failed, ip));
        }
    }

    private void closeLoading() {
        androidx.fragment.app.Fragment previous = activity.getSupportFragmentManager().findFragmentByTag("sdkQuery");
        if (previous instanceof LoadingDialog)
            ((LoadingDialog) previous).dismissAllowingStateLoss();
    }

    @Override
    public void localResult(Boolean result) {
        TextView local = activity.findViewById(R.id.sdkLocalStatus);
        if (Boolean.TRUE.equals(result)) local.setText(R.string.land_sdk_connected);
        else local.setText(Build.VERSION.SDK_INT < Build.VERSION_CODES.O_MR1
                ? R.string.sdk_local_aidl_requires_android : R.string.sdk_local_unavailable);
    }

    private String connectionLabel(boolean connected) {
        return activity.getString(connected ? R.string.receipt_sdk_available : R.string.receipt_sdk_unavailable);
    }

    private void showAddresses(List<String> found) {
        adapter.values.clear();
        adapter.values.addAll(found);
        adapter.notifyDataSetChanged();
        results.setVisibility(found.isEmpty() ? View.GONE : View.VISIBLE);
        activity.findViewById(R.id.sdkDiscoveryEmpty).setVisibility(found.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void setBusy(boolean busy) {
        probe.setEnabled(!busy);
        discover.setEnabled(!busy);
        probe.setAlpha(busy ? 0.5f : 1f);
        discover.setAlpha(busy ? 0.5f : 1f);
    }

    /**
     * 保存和放弃共用识物 App 的确认框；非法草稿不能通过“保存”退出。
     */
    void leave(Runnable exit) {
        if (!presenter.hasUnsaved(address.getText().toString())) {
            exit.run();
            return;
        }
        if (activity.getSupportFragmentManager().findFragmentByTag("sdk_unsaved") != null) return;
        new AlertDialog(activity.getString(R.string.settings_unsaved_title),
                activity.getString(R.string.settings_unsaved_message),
                activity.getString(R.string.button_save_config), activity.getString(R.string.settings_discard_exit),
                new AlertConfirmDialogListener() {
                    @Override
                    public void onConfirm() {
                        if (presenter.save(address.getText().toString())) exit.run();
                    }

                    @Override
                    public void onCancel() {
                        exit.run();
                    }
                }).show(activity.getSupportFragmentManager(), "sdk_unsaved");
    }

    Bundle saveState() {
        Bundle state = new Bundle();
        state.putString("address", address.getText().toString());
        state.putBoolean("lan", presenter.isLan());
        return state;
    }

    void pause() {
        presenter.cancel();
        resetQuery();
    }

    void resume() {
        presenter.connectLocal();
    }

    void close() {
        closeLoading();
        presenter.detach();
        worker.shutdownNow();
        ui.removeCallbacksAndMessages(null);
    }

    /**
     * 仅保留 Application Context，查询结束即释放临时客户端和本机服务绑定。
     */
    private static final class SdkGateway implements SdkConnectionPresenter.Gateway {
        private final Context context;

        SdkGateway(Context context) {
            this.context = context;
        }

        @Override
        public Boolean connectLocal() throws Exception {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O_MR1
                    || !SPManager.getInstance().getBoolean("sdk_local_aidl")) return false;
            try (HuoyanSdkClient client = HuoyanSdkClient.create(context, SdkConfig.aidl())) {
                client.connect();
                long until = android.os.SystemClock.elapsedRealtime() + 6000;
                while (!client.isConnected() && android.os.SystemClock.elapsedRealtime() < until) {
                    if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                    Thread.sleep(100);
                }
                if (!client.isConnected()) return false;
                StatusSnapshot state = client.getStatus();
                return state != null && state.getCode() == 0;
            }
        }

        @Override
        public Boolean probe(String ip) throws Exception {
            return SdkDiscovery.probe(SdkDiscovery.endpointForIp(ip));
        }

        @Override
        public List<String> discover(String ip) throws Exception {
            return SdkDiscovery.discover(ip);
        }
    }

    private final class AddressAdapter extends RecyclerView.Adapter<AddressHolder> {
        private final List<String> values = new ArrayList<>();

        @Override
        public AddressHolder onCreateViewHolder(ViewGroup parent, int type) {
            return new AddressHolder((TextView) LayoutInflater.from(parent.getContext()).inflate(R.layout.item_ws_address, parent, false));
        }

        @Override
        public void onBindViewHolder(AddressHolder holder, int position) {
            String ip = values.get(position);
            holder.text.setText(ip);
            holder.text.setActivated(ip.equals(address.getText().toString().trim()));
            holder.text.setOnClickListener(v -> {
                presenter.cancel();
                changingAddress = true;
                address.setText(ip);
                changingAddress = false;
                notifyDataSetChanged();
            });
        }

        @Override
        public int getItemCount() {
            return values.size();
        }
    }

    private static final class AddressHolder extends RecyclerView.ViewHolder {
        private final TextView text;

        AddressHolder(TextView text) {
            super(text);
            this.text = text;
        }
    }
}
