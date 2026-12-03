package cc.huoyan.sample.device.print;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import org.json.JSONObject;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import cc.huoyan.sample.SampleApplication;
import cc.huoyan.sample.data.SPManager;
import cc.huoyan.sample.data.SampleStore;
import cc.huoyan.sample.domain.SampleRecord;

/**
 * 打印尝试独立于留样记录；先持久认领再发送，页面重建或进程重启均不能重放。
 */
public final class SamplePrintJobs implements AutoCloseable {
    public interface Printer {
        void print(Context context, String device, int paper, Bitmap label) throws Exception;
    }

    public enum State {RUNNING, SENT, FAILED, UNKNOWN}

    public static final class Result {
        public final State state;
        public final String detail;

        Result(State state, String detail) {
            this.state = state;
            this.detail = detail;
        }

        public boolean finished() {
            return state != State.RUNNING;
        }
    }

    private final Context context;
    private final Printer printer;
    private final SharedPreferences journal;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Map<String, MutableLiveData<Result>> jobs = new HashMap<>();
    private final Handler main = new Handler(Looper.getMainLooper());
    private boolean closed;

    public SamplePrintJobs(Context context) {
        this(context, SamplePrinter::print, "sample_print_attempts");
    }

    public SamplePrintJobs(Context context, Printer printer, String journalName) {
        this.context = context.getApplicationContext();
        this.printer = printer;
        journal = context.getSharedPreferences(journalName, Context.MODE_PRIVATE);
    }

    public synchronized LiveData<Result> start(String requestId, String recordId) {
        if (closed) throw new IllegalStateException("打印任务已关闭");
        if (requestId == null || requestId.isEmpty() || recordId == null || recordId.isEmpty())
            throw new IllegalArgumentException("打印记录无效");
        MutableLiveData<Result> current = jobs.get(requestId);
        if (current != null) return current;
        MutableLiveData<Result> result = new MutableLiveData<>(new Result(State.RUNNING, ""));
        jobs.put(requestId, result);
        SampleStore store = SampleApplication.getInstance().store;
        // 固定本次设备与纸宽，等待期间改设置不能把同一标签发向另一设备。
        String device = SPManager.getInstance().getString("printer_device", "");
        int paper = SPManager.getInstance().getInt("printer_paper", 58);
        worker.execute(() -> execute(requestId, recordId, store, device, paper, result));
        return result;
    }

    private void execute(String requestId, String recordId, SampleStore store, String device, int paper,
                         MutableLiveData<Result> observer) {
        Result result;
        Bitmap label = null;
        boolean claimed = false;
        try {
            String saved = journal.getString(requestId, null);
            if (saved != null) {
                JSONObject old = new JSONObject(saved);
                State state = State.valueOf(old.getString("state"));
                if (!recordId.equals(old.getString("record"))) state = State.UNKNOWN;
                result = new Result(state == State.RUNNING ? State.UNKNOWN : state, old.optString("detail"));
            } else {
                SampleRecord row = store.get(recordId);
                label = LabelRenderer.render(row);
                // 每次补打有独立请求号；已认领请求即使未完成也只能由用户另行补打。
                if (!save(requestId, recordId, State.RUNNING, ""))
                    throw new IllegalStateException("打印请求保存失败，未发送打印数据");
                claimed = true;
                printer.print(context, device, paper, label);
                result = new Result(State.SENT, "");
            }
        } catch (Exception failure) {
            String message = failure.getMessage();
            result = new Result(State.FAILED, message == null || message.isEmpty()
                    ? failure.getClass().getSimpleName() : message);
        } finally {
            if (label != null) label.recycle();
        }
        if (claimed) save(requestId, recordId, result.state, result.detail);
        Result completed = result;
        main.post(() -> observer.setValue(completed));
    }

    private boolean save(String requestId, String recordId, State state, String detail) {
        try {
            JSONObject value = new JSONObject().put("record", recordId).put("state", state.name()).put("detail", detail);
            return journal.edit().putString(requestId, value.toString()).commit();
        } catch (Exception failure) {
            android.util.Log.e("SamplePrint", "打印请求凭证保存失败", failure);
            return false;
        }
    }

    @Override
    public synchronized void close() {
        closed = true;
        // 只停止接收新任务，已提交的打印不能被页面退出中断或自动重发。
        worker.shutdown();
    }
}
