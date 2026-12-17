package cc.huoyan.sample.ui;

import android.content.Intent;
import android.os.Bundle;
import android.view.*;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

import cc.huoyan.sample.R;
import cc.huoyan.sample.SampleApplication;
import cc.huoyan.sample.common.AppText;
import cc.huoyan.sample.domain.SampleRecord;

/**
 * 本地留样记录沿用管理页表格，支持日历区间筛选、查看留样详情及手动补打。
 */
public final class RecordsActivity extends ManagementActivity {
    private long startDayMillis;
    private long endDayMillis;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null) {
            startDayMillis = state.getLong("startDayMillis", 0L);
            endDayMillis = state.getLong("endDayMillis", 0L);
        }
        setupManagement(getString(R.string.sample_records_title), getString(R.string.sample_records_search), getString(R.string.sample_records_columns));
        TextView searchAction = findViewById(R.id.managementAdd);
        searchAction.setText(R.string.sample_records_search_action);
        searchAction.setOnClickListener(v -> {
            android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null && search != null) imm.hideSoftInputFromWindow(search.getWindowToken(), 0);
            load();
        });
        findViewById(R.id.managementSort).setOnClickListener(v -> {
            if (getSupportFragmentManager().findFragmentByTag("recordDateRange") == null)
                SampleDateRangeDialog.create(startDayMillis, endDayMillis)
                        .show(getSupportFragmentManager(), "recordDateRange");
        });
        findViewById(R.id.managementPricing).setVisibility(View.GONE);
        getSupportFragmentManager().setFragmentResultListener(SampleDateRangeDialog.RESULT, this, (key, result) -> {
            startDayMillis = result.getLong(SampleDateRangeDialog.START_MILLIS, 0L);
            endDayMillis = result.getLong(SampleDateRangeDialog.END_MILLIS, 0L);
            updateFilters();
            load();
        });
        updateFilters();
    }

    private void updateFilters() {
        TextView filter = findViewById(R.id.managementSort);
        if (startDayMillis <= 0L) {
            filter.setText(R.string.sample_records_all_dates);
            return;
        }
        Calendar today = Calendar.getInstance();
        today.set(Calendar.HOUR_OF_DAY, 0);
        today.set(Calendar.MINUTE, 0);
        today.set(Calendar.SECOND, 0);
        today.set(Calendar.MILLISECOND, 0);
        long todayMillis = today.getTimeInMillis();
        long end = endDayMillis <= 0L ? startDayMillis : endDayMillis;
        if (startDayMillis == todayMillis && end == todayMillis) {
            filter.setText(R.string.sample_records_today);
        } else if (startDayMillis == end) {
            filter.setText(new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date(startDayMillis)));
        } else {
            SimpleDateFormat fmt = new SimpleDateFormat("MM-dd", Locale.US);
            filter.setText(getString(R.string.sample_records_range_value,
                    fmt.format(new Date(startDayMillis)), fmt.format(new Date(end))));
        }
    }

    @Override
    protected void load() {
        String keyword = search.getText().toString().trim();
        long from = startDayMillis > 0L ? startDayMillis : 0L;
        long to;
        if (startDayMillis > 0L) {
            Calendar end = Calendar.getInstance();
            end.setTimeInMillis(endDayMillis > 0L ? endDayMillis : startDayMillis);
            end.set(Calendar.HOUR_OF_DAY, 0);
            end.set(Calendar.MINUTE, 0);
            end.set(Calendar.SECOND, 0);
            end.set(Calendar.MILLISECOND, 0);
            end.add(Calendar.DAY_OF_MONTH, 1);
            to = end.getTimeInMillis();
        } else {
            Calendar end = Calendar.getInstance();
            end.add(Calendar.DAY_OF_MONTH, 1);
            to = end.getTimeInMillis();
        }
        boolean filtered = startDayMillis > 0L;
        // 条件交给 SQLite，在限制500条之前查询，保留较早记录的搜索能力。
        query(() -> SampleApplication.getInstance().store.list(keyword, from, to), rows -> {
            showCount(rows.size(), getString(keyword.isEmpty() && !filtered ? R.string.sample_records_empty : R.string.sample_records_no_match),
                    getString(R.string.sample_records_count, rows.size()));
            list.setAdapter(new RecyclerView.Adapter<RecyclerView.ViewHolder>() {
                @Override
                public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int type) {
                    return new RecyclerView.ViewHolder(getLayoutInflater().inflate(R.layout.sample_record_item, parent, false)) {
                    };
                }

                @Override
                public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
                    SampleRecord row = rows.get(position);
                    ((TextView) holder.itemView.findViewById(R.id.recordDish)).setText(row.dish + "  " + row.grams + " g");
                    ((TextView) holder.itemView.findViewById(R.id.recordInfo)).setText(getString(R.string.sample_records_info,
                            row.stall, AppText.meal(row.meal), row.operator, row.time()));
                    View.OnClickListener label = v -> startActivity(new Intent(RecordsActivity.this, LabelActivity.class).putExtra("id", row.id));
                    holder.itemView.findViewById(R.id.recordLabel).setOnClickListener(label);
                    holder.itemView.findViewById(R.id.recordReprint).setOnClickListener(v -> SamplePrintDialog.show(
                            getSupportFragmentManager(), row.id, false));
                }

                @Override
                public int getItemCount() {
                    return rows.size();
                }
            });
        });
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        state.putLong("startDayMillis", startDayMillis);
        state.putLong("endDayMillis", endDayMillis);
        super.onSaveInstanceState(state);
    }
}

