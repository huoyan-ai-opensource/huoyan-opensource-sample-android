package cc.huoyan.sample.ui;

import android.os.Bundle;
import android.view.*;
import android.widget.*;

import androidx.fragment.app.DialogFragment;

import java.util.List;

import cc.huoyan.sample.R;
import cc.huoyan.sample.common.AppText;
import cc.huoyan.sample.SampleApplication;
import cc.huoyan.sample.data.SampleStore;

/**
 * 输入页只收集资料，后台写入成功后才通知列表刷新。
 */
public final class EntryDialog extends DialogFragment {
    private static final String DISH_STALL_RESULT = "dishStall";
    private boolean saving, dishLoaded, readingStalls;
    private long dishStallId, viewEpoch;
    private String dishStallName = "";

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null) {
            dishLoaded = state.getBoolean("dishLoaded");
            dishStallId = state.getLong("dishStallId");
            dishStallName = state.getString("dishStallName", "");
        }
        getChildFragmentManager().setFragmentResultListener(DISH_STALL_RESULT, this, (key, result) -> {
            if (saving) return;
            try {
                viewEpoch++;
                readingStalls = false;
                dishStallId = Long.parseLong(result.getString("id", "0"));
                dishStallName = "";
                View root = getView();
                if (root == null) return;
                if (dishStallId == 0) renderDishStall(root);
                else readSelectedStall(root);
            } catch (NumberFormatException ignored) {
                showDishStallError(getView(), R.string.sample_dish_stall_load_failed);
            }
        });
    }

    public static EntryDialog create(String kind) {
        EntryDialog dialog = new EntryDialog();
        Bundle args = new Bundle();
        args.putString("kind", kind);
        dialog.setArguments(args);
        return dialog;
    }

    public static EntryDialog edit(String kind, long id, String name) {
        EntryDialog dialog = create(kind);
        dialog.requireArguments().putLong("id", id);
        dialog.requireArguments().putString("name", name);
        return dialog;
    }

    public static EntryDialog editStaff(long id, String name, boolean active) {
        EntryDialog dialog = edit("staff", id, name);
        dialog.requireArguments().putBoolean("active", active);
        return dialog;
    }

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup parent, Bundle state) {
        viewEpoch++;
        readingStalls = false;
        View root = inflater.inflate(R.layout.sample_entry_dialog, parent, false);
        String kind = requireArguments().getString("kind");
        String label = getString("dish".equals(kind) ? R.string.sample_entry_dish
                : "staff".equals(kind) ? R.string.sample_ui_staff : R.string.sample_entry_stall);
        ((TextView) root.findViewById(R.id.entryTitle)).setText(getString(R.string.sample_ui_catalog_add, label));
        ((TextView) root.findViewById(R.id.entryInputLabel)).setText(getString(R.string.sample_ui_catalog_name, label));
        EditText input = root.findViewById(R.id.entryInput);
        long id = requireArguments().getLong("id");
        String previousName = requireArguments().getString("name", "");
        boolean staff = "staff".equals(kind);
        boolean dish = "dish".equals(kind);
        if (id > 0) {
            ((TextView) root.findViewById(R.id.entryTitle)).setText(getString(R.string.sample_ui_catalog_edit, label));
            input.setText(requireArguments().getString("name"));
        }
        CompoundButton active = root.findViewById(R.id.entryStaffActive);
        root.findViewById(R.id.entryStaffState).setVisibility(staff ? View.VISIBLE : View.GONE);
        active.setChecked(requireArguments().getBoolean("active", true));
        input.setSaveEnabled(false);
        active.setSaveEnabled(false);
        if (state != null) {
            input.setText(state.getString("entryDraftName", input.getText().toString()));
            active.setChecked(state.getBoolean("entryDraftActive", active.isChecked()));
        }
        if (staff) {
            ((TextView) root.findViewById(R.id.entryTitle)).setText(id > 0
                    ? R.string.sample_face_staff_edit_title : R.string.sample_face_staff_add);
            ((TextView) root.findViewById(R.id.entryInputLabel)).setText(R.string.sample_face_staff_name);
            input.setHint(R.string.sample_face_staff_name_hint);
            input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(40)});
            ((TextView) root.findViewById(R.id.entryCancel)).setText(R.string.button_cancel);
            ((TextView) root.findViewById(R.id.entrySave)).setText(R.string.sample_face_staff_save);
        }
        root.findViewById(R.id.entryDishStall).setVisibility(dish ? View.VISIBLE : View.GONE);
        if (dish) {
            ((TextView) root.findViewById(R.id.entryTitle)).setText(id > 0 ? R.string.sample_dish_edit : R.string.sample_dish_add);
            ((TextView) root.findViewById(R.id.entryInputLabel)).setText(R.string.sample_dish_name);
            input.setHint(R.string.sample_dish_name_hint);
            ((TextView) root.findViewById(R.id.entryCancel)).setText(R.string.button_cancel);
            ((TextView) root.findViewById(R.id.entrySave)).setText(R.string.sample_dish_save);
            if (id == 0) dishLoaded = true;
            root.findViewById(R.id.entryDishStallValue).setOnClickListener(view -> {
                if (!dishLoaded) readDish(root, id);
                else chooseDishStall(root);
            });
            renderDishStall(root);
            if (!dishLoaded) readDish(root, id);
            else if (dishStallId > 0) readSelectedStall(root);
        }
        root.findViewById(R.id.entryCancel).setOnClickListener(v -> dismiss());
        root.findViewById(R.id.entrySave).setOnClickListener(v -> {
            if (saving || dish && (!dishLoaded || readingStalls)) return;
            String name = input.getText().toString().trim();
            if (name.isEmpty() || name.length() > (staff ? 40 : 50)) {
                input.setError(staff ? getString(R.string.sample_face_staff_name_error)
                        : dish ? getString(R.string.sample_dish_name_error) : getString(R.string.sample_ui_name_invalid));
                return;
            }
            boolean staffActive = active.isChecked();
            long selectedStall = dishStallId;
            saving = true;
            setCancelable(false);
            root.findViewById(R.id.entrySave).setEnabled(false);
            root.findViewById(R.id.entryDishStallValue).setEnabled(false);
            SampleApplication app = SampleApplication.getInstance();
            android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
            app.worker.execute(() -> {
                String error = null;
                try {
                    if (dish) {
                        app.store.saveDish(id, name, selectedStall);
                    } else if (id > 0) {
                        if (staff) app.store.updateStaff(id, name, staffActive);
                        else app.store.renameEntry(id, name);
                    } else {
                        cc.huoyan.sample.data.SampleStore.Entry entry = app.store.putEntry(kind, name);
                        if (staff && !staffActive) app.store.setStaffActive(entry.id, false);
                    }
                    if (id > 0 && dish) {
                        cc.huoyan.sample.data.SPManager preferences = cc.huoyan.sample.data.SPManager.getInstance();
                        if (previousName.equals(preferences.getString("draft_dish", "")))
                            preferences.putString("draft_dish", name);
                    }
                } catch (Exception e) {
                    error = e.getMessage() == null ? getString(R.string.sample_dish_save_failed) : e.getMessage();
                }
                String failure = error;
                main.post(() -> {
                    if (!isAdded() || getView() != root) return;
                    saving = false;
                    setCancelable(true);
                    root.findViewById(R.id.entrySave).setEnabled(true);
                    root.findViewById(R.id.entryDishStallValue).setEnabled(true);
                    if (failure != null) {
                        input.setError(dish ? dishFailure(failure) : AppText.diagnostic(failure));
                        return;
                    }
                    getParentFragmentManager().setFragmentResult("entrySaved", new Bundle());
                    dismissAllowingStateLoss();
                });
            });
        });
        return root;
    }

    private void renderDishStall(View root) {
        TextView value = root.findViewById(R.id.entryDishStallValue);
        value.setText(readingStalls ? getString(R.string.sample_dish_stall_loading)
                : dishStallId == 0 ? getString(R.string.sample_dish_stall_unset) : dishStallName);
        value.setEnabled(!saving && !readingStalls);
        value.setContentDescription(getString(R.string.sample_dish_stall_label) + "：" + value.getText());
        root.findViewById(R.id.entrySave).setEnabled(!saving && dishLoaded && !readingStalls);
    }

    private String dishFailure(String message) {
        if ("已存在同名菜品，请编辑原菜品".equals(message))
            return getString(R.string.sample_dish_duplicate);
        if ("请选择有效的出餐档口".equals(message))
            return getString(R.string.sample_dish_stall_invalid);
        if ("菜品资料不存在".equals(message)) return getString(R.string.sample_dish_missing);
        if ("名称须为1至50个字符".equals(message))
            return getString(R.string.sample_dish_name_error);
        return AppText.diagnostic(message);
    }

    private void readDish(View root, long id) {
        if (saving || readingStalls) return;
        long epoch = viewEpoch;
        readingStalls = true;
        renderDishStall(root);
        SampleStore store = SampleApplication.getInstance().store;
        SampleApplication.getInstance().worker.execute(() -> {
            SampleStore.Entry dish = null;
            try {
                dish = store.entry(id);
            } catch (RuntimeException ignored) {
                // 读取失败保留表单，允许重试，不把未知的已有关联当作未设置覆盖。
            }
            SampleStore.Entry selected = dish;
            new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
                if (!currentView(root, epoch)) return;
                readingStalls = false;
                if (selected == null || !"dish".equals(selected.kind)) {
                    showDishStallError(root, R.string.sample_dish_stall_load_failed);
                    return;
                }
                dishStallId = selected.stallId;
                dishStallName = selected.stallName == null ? "" : selected.stallName;
                dishLoaded = true;
                renderDishStall(root);
            });
        });
    }

    private void readSelectedStall(View root) {
        long selectedId = dishStallId, epoch = viewEpoch;
        readingStalls = true;
        renderDishStall(root);
        SampleStore store = SampleApplication.getInstance().store;
        SampleApplication.getInstance().worker.execute(() -> {
            SampleStore.Entry stall = null;
            try {
                stall = store.entry(selectedId);
            } catch (RuntimeException ignored) {
                // 显示失败由前台处理，保存时仍由事务校验关联 ID。
            }
            SampleStore.Entry selected = stall;
            new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
                if (!currentView(root, epoch) || selectedId != dishStallId) return;
                readingStalls = false;
                if (selected == null || !"stall".equals(selected.kind)) {
                    showDishStallError(root, R.string.sample_dish_stall_load_failed);
                    return;
                }
                dishStallName = selected.name;
                renderDishStall(root);
            });
        });
    }

    private void chooseDishStall(View root) {
        if (saving || readingStalls || getChildFragmentManager().isStateSaved()
                || getChildFragmentManager().findFragmentByTag("dishStallChoice") != null) return;
        long epoch = viewEpoch;
        readingStalls = true;
        renderDishStall(root);
        SampleStore store = SampleApplication.getInstance().store;
        SampleApplication.getInstance().worker.execute(() -> {
            List<SampleStore.Entry> stalls = null;
            try {
                stalls = store.catalog("stall", "");
            } catch (RuntimeException ignored) {
                // 空清单仍可选择未设置；查询失败需明确重试，不能伪装为空清单。
            }
            List<SampleStore.Entry> choices = stalls;
            new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
                if (!currentView(root, epoch)) return;
                readingStalls = false;
                renderDishStall(root);
                if (choices == null) {
                    showDishStallError(root, R.string.sample_dish_stall_load_failed);
                    return;
                }
                if (getChildFragmentManager().isStateSaved()) return;
                String[] labels = new String[choices.size() + 1], ids = new String[choices.size() + 1];
                labels[0] = getString(R.string.sample_dish_stall_unset);
                ids[0] = "0";
                for (int i = 0; i < choices.size(); i++) {
                    labels[i + 1] = choices.get(i).name;
                    ids[i + 1] = Long.toString(choices.get(i).id);
                }
                ChoiceDialog.create(getString(R.string.sample_dish_stall_choose), DISH_STALL_RESULT, labels, ids)
                        .persistSelection().show(getChildFragmentManager(), "dishStallChoice");
            });
        });
    }

    private boolean currentView(View root, long epoch) {
        return isAdded() && getView() == root && epoch == viewEpoch;
    }

    private void showDishStallError(View root, int message) {
        if (root == null) return;
        renderDishStall(root);
        ((TextView) root.findViewById(R.id.entryDishStallValue)).setText(message);
    }

    @Override
    public void onSaveInstanceState(Bundle state) {
        View root = getView();
        if (root != null) {
            state.putString("entryDraftName", ((EditText) root.findViewById(R.id.entryInput)).getText().toString());
            state.putBoolean("entryDraftActive", ((CompoundButton) root.findViewById(R.id.entryStaffActive)).isChecked());
        }
        state.putBoolean("dishLoaded", dishLoaded);
        state.putLong("dishStallId", dishStallId);
        state.putString("dishStallName", dishStallName);
        super.onSaveInstanceState(state);
    }

    @Override
    public void onDestroyView() {
        viewEpoch++;
        super.onDestroyView();
    }

    @Override
    public void onStart() {
        super.onStart();
        Window w = requireDialog().getWindow();
        if (w != null) {
            w.setBackgroundDrawableResource(android.R.color.transparent);
            w.setLayout(Math.min(getResources().getDimensionPixelSize(R.dimen.dp_280), getResources().getDisplayMetrics().widthPixels - getResources().getDimensionPixelSize(R.dimen.dp_16)), WindowManager.LayoutParams.WRAP_CONTENT);
        }
    }
}
