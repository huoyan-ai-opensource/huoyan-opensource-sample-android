package cc.huoyan.sample.ui;

import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.TextView;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.concurrent.Callable;
import java.util.function.Consumer;

import cc.huoyan.sample.R;
import cc.huoyan.sample.SampleApplication;

/**
 * 本地管理页共用搜索和表格，读取不占用提交操作的等待弹窗。
 */
public abstract class ManagementActivity extends ScreenActivity {
    protected RecyclerView list;
    protected EditText search;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable searchTask = this::load;
    private boolean active;
    private long queryGeneration;

    protected void setupManagement(String title, String hint, String column) {
        setContentView(R.layout.activity_sample_management);
        ((TextView) findViewById(R.id.navTitle)).setText(title);
        findViewById(R.id.navBack).setOnClickListener(v -> onBackPressed());
        ((TextView) findViewById(R.id.managementColumnTitle)).setText(column);
        search = findViewById(R.id.managementSearch);
        search.setHint(hint);
        list = findViewById(R.id.managementList);
        list.setLayoutManager(new LinearLayoutManager(this));
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            public void onTextChanged(CharSequence s, int start, int before, int count) {
                queryGeneration++;
                main.removeCallbacks(searchTask);
                if (active) main.postDelayed(searchTask, 250);
            }

            public void afterTextChanged(Editable s) {
            }
        });
        search.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_SEARCH) return false;
            main.removeCallbacks(searchTask);
            load();
            return true;
        });
    }

    protected abstract void load();

    protected <T> void query(Callable<T> work, Consumer<T> result) {
        if (!active || isFinishing()) return;
        main.removeCallbacks(searchTask);
        long token = ++queryGeneration;
        SampleApplication.getInstance().worker.execute(() -> {
            try {
                T value = work.call();
                main.post(() -> {
                    // 搜索、筛选和页面返回都使旧查询失效，避免迟到结果覆盖新条件。
                    if (active && token == queryGeneration && !isFinishing()) result.accept(value);
                });
            } catch (Exception e) {
                main.post(() -> {
                    if (active && token == queryGeneration && !isFinishing()) {
                        error(getString(R.string.sample_ui_list_failed));
                        android.util.Log.e("SampleManagement", "读取本地列表失败", e);
                    }
                });
            }
        });
    }

    protected void showCount(int count, String empty, String summary) {
        TextView placeholder = findViewById(R.id.managementEmpty);
        placeholder.setText(empty);
        placeholder.setVisibility(count == 0 ? View.VISIBLE : View.GONE);
        ((TextView) findViewById(R.id.managementCount)).setText(summary);
    }

    @Override
    protected void onResume() {
        super.onResume();
        active = true;
        load();
    }

    @Override
    protected void onPause() {
        active = false;
        queryGeneration++;
        main.removeCallbacksAndMessages(null);
        super.onPause();
    }
}
