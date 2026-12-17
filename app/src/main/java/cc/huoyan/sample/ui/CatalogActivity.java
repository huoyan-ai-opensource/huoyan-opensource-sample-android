package cc.huoyan.sample.ui;

import android.content.Intent;
import android.os.Bundle;
import android.view.*;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;

import java.util.*;

import cc.huoyan.sample.R;
import cc.huoyan.sample.SampleApplication;
import cc.huoyan.sample.data.SampleStore;
import cc.huoyan.sample.domain.SampleStaff;

/**
 * 档口、菜品及人员共用本地资料表，学习继续保留在菜品管理内。
 */
public final class CatalogActivity extends ManagementActivity {
    private String kind;
    private String staffFilter = "all";
    private final FaceAvatarLoader avatars = new FaceAvatarLoader();
    private final DishAvatarLoader dishAvatars = new DishAvatarLoader();

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        staffFilter = state == null ? "all" : state.getString("staffFilter", "all");
        kind = getIntent().getStringExtra("kind");
        if (!Arrays.asList("dish", "staff", "stall").contains(kind)) kind = "dish";
        String label = getString("dish".equals(kind) ? R.string.sample_entry_dish
                : "staff".equals(kind) ? R.string.sample_ui_staff : R.string.sample_entry_stall);
        setupManagement(getString(R.string.sample_ui_catalog_title, label), getString(R.string.sample_ui_catalog_search, label),
                "stall".equals(kind) ? label : getString(R.string.sample_ui_catalog_columns, label));
        findViewById(R.id.managementSort).setVisibility(View.GONE);
        findViewById(R.id.managementPricing).setVisibility(View.GONE);
        TextView add = findViewById(R.id.managementAdd);
        add.setText(getString(R.string.sample_ui_catalog_add, label));
        add.setOnClickListener(v -> EntryDialog.create(kind).show(getSupportFragmentManager(), "entry"));
        if ("staff".equals(kind)) configureStaff();
        getSupportFragmentManager().setFragmentResultListener("entrySaved", this, (key, result) -> load());
        getSupportFragmentManager().setFragmentResultListener("staffFilter", this, (key, result) -> {
            staffFilter = result.getString("id", "all");
            renderStaffFilter();
            load();
        });
    }

    private void configureStaff() {
        ((TextView) findViewById(R.id.navTitle)).setText(R.string.sample_face_staff_title);
        search.setHint(R.string.sample_face_staff_search);
        ((TextView) findViewById(R.id.managementColumnTitle)).setText(R.string.sample_face_staff_columns);
        ((TextView) findViewById(R.id.managementAdd)).setText(R.string.sample_face_staff_add);
        findViewById(R.id.managementPricing).setVisibility(View.VISIBLE);
        findViewById(R.id.managementPricing).setOnClickListener(v -> ChoiceDialog.create(
                        getString(R.string.sample_face_staff_filter), "staffFilter",
                        new String[]{getString(R.string.sample_face_staff_all), getString(R.string.sample_face_staff_active),
                                getString(R.string.sample_face_staff_inactive)}, new String[]{"all", "active", "inactive"})
                .persistSelection().show(getSupportFragmentManager(), "staffFilter"));
        renderStaffFilter();
    }

    private void renderStaffFilter() {
        if (!"staff".equals(kind)) return;
        ((TextView) findViewById(R.id.managementPricing)).setText("active".equals(staffFilter)
                ? R.string.sample_face_staff_active : "inactive".equals(staffFilter)
                ? R.string.sample_face_staff_inactive : R.string.sample_face_staff_all);
    }

    @Override
    protected void load() {
        dishAvatars.clear();
        if ("staff".equals(kind)) {
            loadStaff();
            return;
        }
        String keyword = search.getText().toString().trim();
        SampleApplication app = SampleApplication.getInstance();
        String endpoint = app.sdk.endpoint();
        query(() -> {
            List<SampleStore.Entry> rows = app.store.catalog(kind, keyword);
            Map<Long, Integer> counts = new HashMap<>();
            if ("dish".equals(kind)) {
                Map<String, Integer> sdkCounts = readSdkClassCounts(app);
                for (SampleStore.Entry row : rows) {
                    if (row.clazz == null) counts.put(row.id, 0);
                    else if (sdkCounts != null) counts.put(row.id, sdkCounts.getOrDefault(row.clazz, 0));
                    else counts.put(row.id, app.store.learnedCount(endpoint, row.clazz));
                }
            }
            return new CatalogRows(rows, counts);
        }, data -> {
            List<SampleStore.Entry> rows = data.rows;
            showCount(rows.size(), getString(keyword.isEmpty() ? R.string.sample_ui_catalog_empty : R.string.sample_ui_catalog_no_match),
                    getString(R.string.sample_ui_catalog_count, rows.size()));
            list.setAdapter(new RecyclerView.Adapter<RecyclerView.ViewHolder>() {
                @Override
                public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int type) {
                    return new RecyclerView.ViewHolder(getLayoutInflater().inflate(R.layout.sample_catalog_item, parent, false)) {
                    };
                }

                @Override
                public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
                    SampleStore.Entry row = rows.get(position);
                    boolean dish = "dish".equals(kind);
                    ImageView avatar = holder.itemView.findViewById(R.id.sampleDishAvatar);
                    avatar.setVisibility(dish ? View.VISIBLE : View.GONE);
                    if (dish) dishAvatars.bind(avatar, row.clazz);
                    else dishAvatars.unbind(avatar);
                    TextView name = holder.itemView.findViewById(R.id.entryName);
                    name.setText(row.name);
                    ((ViewGroup.MarginLayoutParams) name.getLayoutParams()).bottomMargin = dish
                            ? getResources().getDimensionPixelSize(R.dimen.dp_4) : 0;
                    TextView info = holder.itemView.findViewById(R.id.entryInfo);
                    info.setVisibility(dish ? View.VISIBLE : View.GONE);
                    if (dish) {
                        int count = data.counts.get(row.id);
                        info.setText(getString(R.string.sample_dish_sample_count, count));
                    }
                    View edit = holder.itemView.findViewById(R.id.entryEdit);
                    edit.setOnClickListener(v -> EntryDialog.edit(kind, row.id, row.name).show(getSupportFragmentManager(), "entry"));
                    ((View) edit.getParent()).getLayoutParams().width = ViewGroup.LayoutParams.WRAP_CONTENT;
                    edit.getLayoutParams().width = getResources().getDimensionPixelSize(dish ? R.dimen.dp_40 : R.dimen.dp_50);
                    ((ViewGroup.MarginLayoutParams) edit.getLayoutParams()).setMarginStart(dish
                            ? getResources().getDimensionPixelSize(R.dimen.dp_2) : 0);
                    TextView action = holder.itemView.findViewById(R.id.entryAction);
                    action.setVisibility(dish ? View.VISIBLE : View.GONE);
                    action.setOnClickListener(dish ? v -> startActivity(new Intent(CatalogActivity.this, LearningActivity.class)
                            .putExtra("dish", row.name).putExtra("clazz", row.clazz)) : null);
                    View delete = holder.itemView.findViewById(R.id.entryDelete);
                    delete.setVisibility(View.VISIBLE);
                    delete.setOnClickListener(dish ? v -> deleteDish(row) : v -> deleteStall(row));
                }

                @Override
                public void onViewRecycled(RecyclerView.ViewHolder holder) {
                    dishAvatars.unbind(holder.itemView.findViewById(R.id.sampleDishAvatar));
                }

                @Override
                public int getItemCount() {
                    return rows.size();
                }
            });
        });
    }

    /**
     * 优先从当前已连接的 SDK 实时读取各分类样本数，避免本地计数表与真实底库不一致；未就绪时返回 null 回退本地表。
     */
    private Map<String, Integer> readSdkClassCounts(SampleApplication app) {
        try {
            cc.huoyan.sdk.client.HuoyanSdkClient client = app.sdk.client();
            if (client == null || !client.isConnected()) return null;
            Map<String, Integer> result = new HashMap<>();
            int page = 1;
            int totalPages = 1;
            while (page <= totalPages && page <= 50) {
                cc.huoyan.sdk.client.model.ItemClazzList response = client.listClasses(page, 100);
                if (response == null || response.getCode() != 0) return null;
                String[] clazzes = response.getClazz();
                long[] uidCounts = response.getUidCount();
                if (clazzes != null && uidCounts != null) {
                    int len = Math.min(clazzes.length, uidCounts.length);
                    for (int i = 0; i < len; i++) {
                        result.put(clazzes[i], (int) Math.max(0L, uidCounts[i]));
                    }
                }
                totalPages = Math.max(1, response.getPages());
                page++;
            }
            return result;
        } catch (Exception ignored) {
            return null;
        }
    }

    private void deleteDish(SampleStore.Entry dish) {
        confirm(getString(R.string.sample_dish_delete_title), getString(R.string.sample_dish_delete_confirm, dish.name),
                () -> task(getString(R.string.sample_dish_delete_title), () -> {
                    SampleApplication.getInstance().store.deleteDish(dish.id);
                    return true;
                }, deleted -> {
                    success(getString(R.string.sample_dish_deleted));
                    load();
                }));
    }

    /**
     * 确认后删除本地档口，保留历史留样记录快照。
     */
    private void deleteStall(SampleStore.Entry stall) {
        confirm(getString(R.string.sample_stall_delete_title), getString(R.string.sample_stall_delete_confirm, stall.name),
                () -> task(getString(R.string.sample_stall_delete_title), () -> {
                    SampleApplication.getInstance().store.deleteStall(stall.id);
                    return true;
                }, deleted -> {
                    success(getString(R.string.sample_stall_deleted));
                    load();
                }));
    }

    private void loadStaff() {
        avatars.clear();
        String keyword = search.getText().toString().trim();
        String requestedFilter = staffFilter;
        SampleApplication app = SampleApplication.getInstance();
        String connection = app.sdk.connectionKey();
        query(() -> {
            List<SampleStaff> rows = app.store.staffList(keyword, true);
            rows.removeIf(row -> "active".equals(requestedFilter) && !row.active
                    || "inactive".equals(requestedFilter) && row.active);
            return rows;
        }, rows -> {
            showCount(rows.size(), keyword.isEmpty() && "all".equals(requestedFilter)
                            ? getString(R.string.sample_face_staff_empty) : getString(R.string.sample_face_staff_no_match),
                    getString(R.string.sample_face_staff_count, rows.size()));
            list.setAdapter(new RecyclerView.Adapter<RecyclerView.ViewHolder>() {
                @Override
                public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int type) {
                    return new RecyclerView.ViewHolder(getLayoutInflater().inflate(R.layout.sample_staff_item, parent, false)) {
                    };
                }

                @Override
                public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
                    SampleStaff staff = rows.get(position);
                    View item = holder.itemView;
                    boolean enrolled = staff.faceUid > 0 && connection.equals(staff.faceEndpoint);
                    ((TextView) item.findViewById(R.id.entryName)).setText(staff.name);
                    ((TextView) item.findViewById(R.id.entryInfo)).setText(
                            staff.active ? R.string.sample_face_staff_active : R.string.sample_face_staff_inactive);
                    avatars.bind(item.findViewById(R.id.sampleStaffAvatar), staff.id, enrolled);
                    item.findViewById(R.id.entryEdit).setOnClickListener(v -> EntryDialog.editStaff(
                            staff.id, staff.name, staff.active).show(getSupportFragmentManager(), "entry"));
                    item.findViewById(R.id.entryAction).setEnabled(staff.active);
                    item.findViewById(R.id.entryAction).setAlpha(staff.active ? 1f : .45f);
                    item.findViewById(R.id.entryAction).setOnClickListener(v -> startActivity(new Intent(
                            CatalogActivity.this, FaceActivity.class).putExtra("mode", "enroll")
                            .putExtra("staffId", staff.id).putExtra("name", staff.name)));
                    item.findViewById(R.id.entryDelete).setVisibility(staff.active ? View.VISIBLE : View.INVISIBLE);
                    item.findViewById(R.id.entryDelete).setOnClickListener(v -> deleteStaff(staff));
                }

                @Override
                public int getItemCount() {
                    return rows.size();
                }
            });
        });
    }

    private void deleteStaff(SampleStaff staff) {
        confirm(getString(R.string.sample_face_staff_delete_title),
                getString(R.string.sample_face_staff_delete_message, staff.name), () -> task(
                        getString(R.string.sample_face_staff_delete_title), () -> {
                            SampleApplication.getInstance().store.setStaffActive(staff.id, false);
                            return true;
                        }, done -> {
                            success(getString(R.string.sample_face_staff_deleted));
                            load();
                        }));
    }

    private static final class CatalogRows {
        final List<SampleStore.Entry> rows;
        final Map<Long, Integer> counts;

        CatalogRows(List<SampleStore.Entry> rows, Map<Long, Integer> counts) {
            this.rows = rows;
            this.counts = counts;
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        state.putString("staffFilter", staffFilter);
        super.onSaveInstanceState(state);
    }

    @Override
    protected void onPause() {
        avatars.clear();
        dishAvatars.clear();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        avatars.close();
        dishAvatars.close();
        super.onDestroy();
    }
}
