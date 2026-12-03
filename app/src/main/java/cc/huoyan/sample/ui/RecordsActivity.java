package cc.huoyan.sample.ui;

import android.content.Intent;
import android.os.Bundle;
import android.view.*;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;

import java.util.Calendar;

import cc.huoyan.sample.R;
import cc.huoyan.sample.SampleApplication;
import cc.huoyan.sample.common.AppText;
import cc.huoyan.sample.domain.SampleRecord;

/**
 * 本地留样记录沿用管理页表格，查询后可查看留样详情及手动补打。
 */
public final class RecordsActivity extends ManagementActivity {
    private boolean today;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        today = state != null && state.getBoolean("today");
        setupManagement(getString(R.string.sample_records_title), getString(R.string.sample_records_search), getString(R.string.sample_records_columns));
        TextView create = findViewById(R.id.managementAdd);
        create.setText(R.string.sample_records_start);
        create.setOnClickListener(v -> openSampleEntry(new Intent(this, MainActivity.class)));
        findViewById(R.id.managementSort).setOnClickListener(v -> ChoiceDialog.create(getString(R.string.sample_records_date), "recordDate",
                new String[]{getString(R.string.sample_records_all_dates), getString(R.string.sample_records_today)},
                new String[]{"all", "today"}).persistSelection().show(getSupportFragmentManager(), "recordDate"));
        findViewById(R.id.managementPricing).setVisibility(View.GONE);
        getSupportFragmentManager().setFragmentResultListener("recordDate", this, (key, result) -> {
            today = "today".equals(result.getString("id"));
            updateFilters();
            load();
        });
        updateFilters();
    }

    private void updateFilters() {
        ((TextView) findViewById(R.id.managementSort)).setText(today ? R.string.sample_records_today : R.string.sample_records_all_dates);
    }

    @Override
    protected void load() {
        String keyword = search.getText().toString().trim();
        Calendar start = Calendar.getInstance();
        start.set(Calendar.HOUR_OF_DAY, 0);
        start.set(Calendar.MINUTE, 0);
        start.set(Calendar.SECOND, 0);
        start.set(Calendar.MILLISECOND, 0);
        long from = today ? start.getTimeInMillis() : 0;
        start.add(Calendar.DAY_OF_MONTH, 1);
        long to = start.getTimeInMillis();
        // 条件交给 SQLite，在限制500条之前查询，保留较早记录的搜索能力。
        query(() -> SampleApplication.getInstance().store.list(keyword, from, to), rows -> {
            showCount(rows.size(), getString(keyword.isEmpty() && !today ? R.string.sample_records_empty : R.string.sample_records_no_match),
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
                    ((TextView) holder.itemView.findViewById(R.id.recordDish)).setText(row.dish + " · " + row.grams + " g");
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
        state.putBoolean("today", today);
        super.onSaveInstanceState(state);
    }
}

