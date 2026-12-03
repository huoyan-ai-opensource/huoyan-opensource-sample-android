package cc.huoyan.sample.ui;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;

import cc.huoyan.sdk.client.SdkDiscovery;

/**
 * 沿用识物连接页的草稿、保存与只读查询边界，所有回执在 UI 线程按代次交付。
 */
final class SdkConnectionPresenter {
    interface View {
        void showChannel(boolean lan);

        void invalidAddress();

        void saved(boolean lan, String ip);

        void resetQuery();

        void querying(boolean scan, String ip);

        void queryResult(boolean scan, String ip, Boolean result, List<String> found);

        void localResult(Boolean result);
    }

    interface Store {
        boolean isLan();

        String ip();

        void save(boolean lan, String ip);
    }

    interface Gateway {
        Boolean connectLocal() throws Exception;

        Boolean probe(String ip) throws Exception;

        List<String> discover(String ip) throws Exception;
    }

    private View view;
    private final Store store;
    private final Gateway gateway;
    private final ExecutorService worker;
    private final Executor ui;
    private Future<?> pending;
    private int generation;
    private boolean lan;

    SdkConnectionPresenter(View view, Store store, Gateway gateway, ExecutorService worker, Executor ui) {
        this.view = view;
        this.store = store;
        this.gateway = gateway;
        this.worker = worker;
        this.ui = ui;
        lan = store.isLan();
    }

    boolean isLan() {
        return lan;
    }

    /**
     * 重建只恢复草稿，不能因为恢复到局域网页而保存配置。
     */
    void restore(boolean selectedLan) {
        cancel();
        lan = selectedLan;
        if (view != null) view.showChannel(lan);
    }

    void selectLan() {
        restore(true);
    }

    /**
     * 本机选项与识物页一致，点击即保存并连接，保留上次局域网 IP。
     */
    void selectLocal() {
        store.save(false, store.ip());
        restore(false);
        if (view != null) view.saved(false, store.ip());
        connectLocal();
    }

    /**
     * 校验成功才保存识物连接配置；失败保留草稿并阻止退出。
     */
    boolean save(String address) {
        if (view == null) return false;
        if (!lan) {
            selectLocal();
            return true;
        }
        String ip = validIp(address);
        if (ip == null) return false;
        store.save(true, ip);
        restore(true);
        view.saved(true, ip);
        query(false, ip);
        return true;
    }

    boolean hasUnsaved(String address) {
        return lan != store.isLan() || lan && !address.trim().equals(store.ip());
    }

    void addressChanged() {
        cancel();
        if (view != null) view.resetQuery();
    }

    /**
     * 测试与发现只读，不调用 Store；切页、输入变化及销毁均作废旧回执。
     */
    void query(boolean scan, String address) {
        if (view == null || !lan) return;
        String ip = validIp(address);
        if (ip == null) return;
        cancel();
        int request = generation;
        view.querying(scan, ip);
        Gateway source = gateway;
        pending = worker.submit(() -> {
            Boolean result = false;
            List<String> found = Collections.emptyList();
            try {
                if (scan) found = source.discover(ip);
                else result = source.probe(ip);
            } catch (Exception error) {
                if (error instanceof InterruptedException) Thread.currentThread().interrupt();
            }
            Boolean completed = result;
            List<String> matches = found;
            ui.execute(() -> {
                if (view != null && request == generation)
                    view.queryResult(scan, ip, completed, matches);
            });
        });
    }

    void connectLocal() {
        if (view == null || lan) return;
        cancel();
        int request = generation;
        Gateway source = gateway;
        pending = worker.submit(() -> {
            Boolean result = false;
            try {
                result = source.connectLocal();
            } catch (Exception error) {
                if (error instanceof InterruptedException) Thread.currentThread().interrupt();
            }
            Boolean completed = result;
            ui.execute(() -> {
                if (view != null && request == generation) view.localResult(completed);
            });
        });
    }

    void cancel() {
        generation++;
        if (pending != null) {
            pending.cancel(true);
            pending = null;
        }
    }

    void detach() {
        cancel();
        view = null;
    }

    private String validIp(String address) {
        try {
            return SdkDiscovery.ipFromEndpoint(SdkDiscovery.endpointForIp(address));
        } catch (IllegalArgumentException error) {
            view.invalidAddress();
            return null;
        }
    }
}
