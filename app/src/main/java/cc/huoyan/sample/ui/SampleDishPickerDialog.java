package cc.huoyan.sample.ui;

import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.icu.text.AlphabeticIndex;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.fragment.app.DialogFragment;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import cc.huoyan.sample.R;
import cc.huoyan.sample.SampleApplication;
import cc.huoyan.sample.common.ui.ToastEx;
import cc.huoyan.sample.data.SampleStore;

/**
 * 复用收菜的搜索、分类网格和显式确认；选择结果仍由登记页重新核对菜品资料。
 */
public final class SampleDishPickerDialog extends DialogFragment {
    public static final String RESULT = "pickDish", DISMISS = "pickDishDismiss";
    private static long lastShownAt;

    @Override
    public void show(androidx.fragment.app.FragmentManager manager, String tag) {
        if (manager == null || manager.isStateSaved()) return;
        long now = android.os.SystemClock.elapsedRealtime();
        if (now - lastShownAt < 350L) return;
        for (androidx.fragment.app.Fragment f : manager.getFragments()) {
            if (f instanceof DialogFragment
                    && !(f instanceof cc.huoyan.sample.common.ui.LoadingDialog)
                    && f.isAdded() && !f.isRemoving()) return;
        }
        lastShownAt = now;
        cc.huoyan.sample.common.ui.ToastEx.dismiss();
        super.show(manager, tag);
    }
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final DishAvatarLoader dishAvatars = new DishAvatarLoader();
    private List<Dish> all = Collections.emptyList(), visible = Collections.emptyList();
    private List<Category> categories = Collections.emptyList();
    private String query = "", category, selectedName = "";
    private long selectedId, viewEpoch, filterEpoch;
    private boolean confirmed, cancelled, confirming;
    private View root, activityDecor;
    private ItemAdapter itemAdapter;
    private CategoryAdapter categoryAdapter;
    private final ViewTreeObserver.OnGlobalLayoutListener windowLayout = this::fitWindow;

    public static SampleDishPickerDialog create(String selectedName) {
        return create(selectedName, null);
    }

    /**
     * 创建带自定义标题的菜品搜索选择弹窗，供登记页和学习页复用。
     */
    public static SampleDishPickerDialog create(String selectedName, String title) {
        SampleDishPickerDialog dialog = new SampleDishPickerDialog();
        Bundle args = new Bundle();
        args.putString("selectedName", selectedName == null ? "" : selectedName);
        if (title != null && !title.trim().isEmpty()) args.putString("title", title.trim());
        dialog.setArguments(args);
        return dialog;
    }

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup parent, Bundle state) {
        ++viewEpoch;
        Bundle saved = state == null ? requireArguments() : state;
        query = saved.getString("query", "");
        category = saved.getString("category");
        selectedName = saved.getString("selectedName", "");
        selectedId = saved.getLong("selectedId");
        root = inflater.inflate(R.layout.sample_dish_picker, parent, false);
        String customTitle = requireArguments().getString("title");
        if (customTitle != null && !customTitle.isEmpty())
            ((TextView) root.findViewById(R.id.materialPickerTitle)).setText(customTitle);
        RecyclerView items = root.findViewById(R.id.materialPickerItems);
        items.setLayoutManager(new GridLayoutManager(requireContext(), getResources().getInteger(R.integer.receipt_material_columns)));
        itemAdapter = new ItemAdapter();
        items.setAdapter(itemAdapter);
        RecyclerView groups = root.findViewById(R.id.materialPickerCategories);
        groups.setLayoutManager(new LinearLayoutManager(requireContext()));
        categoryAdapter = new CategoryAdapter();
        groups.setAdapter(categoryAdapter);
        EditText search = root.findViewById(R.id.materialPickerSearch);
        search.setText(query);
        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence value, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence value, int start, int before, int count) {
                query = value.toString();
                filter();
            }

            @Override
            public void afterTextChanged(Editable value) {
            }
        });
        search.setOnEditorActionListener((view, action, event) -> {
            hideKeyboard();
            return true;
        });
        root.findViewById(R.id.materialPickerClear).setOnClickListener(v -> {
            search.setText("");
            hideKeyboard();
        });
        root.findViewById(R.id.materialPickerClose).setOnClickListener(v -> {
            cancelled = true;
            hideKeyboard();
            dismiss();
        });
        root.findViewById(R.id.materialPickerConfirm).setOnClickListener(v -> confirm());
        root.findViewById(R.id.materialPickerCount).setOnClickListener(v -> load());
        selection();
        load();
        return root;
    }

    private void load() {
        if (root == null) return;
        long epoch = viewEpoch;
        ((TextView) root.findViewById(R.id.materialPickerCount)).setText(R.string.sample_dish_picker_loading);
        worker.execute(() -> {
            try {
                AlphabeticIndex.ImmutableIndex<Object> initials = new AlphabeticIndex<Object>(Locale.CHINA)
                        .addLabels(Locale.ENGLISH).buildImmutableIndex();
                List<Dish> loaded = new ArrayList<>();
                Map<String, Category> groups = new LinkedHashMap<>();
                for (SampleStore.Entry entry : SampleApplication.getInstance().store.catalog("dish", "")) {
                    Dish dish = new Dish(entry, initials);
                    loaded.add(dish);
                    Category group = groups.get(dish.category);
                    if (group == null) {
                        group = new Category(dish.category, entry.stallName);
                        groups.put(dish.category, group);
                    }
                    group.count++;
                }
                List<Category> loadedCategories = new ArrayList<>();
                Category every = new Category(null, "");
                every.count = loaded.size();
                loadedCategories.add(every);
                loadedCategories.addAll(groups.values());
                main.post(() -> {
                    if (!current(epoch)) return;
                    all = loaded;
                    categories = loadedCategories;
                    if (categories.stream().noneMatch(group -> Objects.equals(group.key, category)))
                        category = null;
                    if (selectedId == 0)
                        for (Dish dish : all)
                            if (dish.entry.name.equals(selectedName)) selectedId = dish.entry.id;
                    if (selected() == null) {
                        selectedId = 0;
                        selectedName = "";
                    }
                    categoryAdapter.notifyDataSetChanged();
                    selection();
                    filter();
                });
            } catch (RuntimeException error) {
                main.post(() -> {
                    if (!current(epoch)) return;
                    ((TextView) root.findViewById(R.id.materialPickerCount)).setText(R.string.sample_dish_picker_load_failed);
                });
            }
        });
    }

    private void filter() {
        if (root == null) return;
        long epoch = viewEpoch, request = ++filterEpoch;
        String text = query.trim().toLowerCase(Locale.ROOT), group = category;
        List<Dish> source = all;
        worker.execute(() -> {
            List<Dish> result = new ArrayList<>();
            for (Dish dish : source)
                if ((group == null || group.equals(dish.category)) && dish.search.contains(text))
                    result.add(dish);
            main.post(() -> {
                if (!current(epoch) || request != filterEpoch) return;
                visible = result;
                itemAdapter.notifyDataSetChanged();
                ((RecyclerView) root.findViewById(R.id.materialPickerItems)).scrollToPosition(0);
                ((TextView) root.findViewById(R.id.materialPickerCount)).setText(getString(R.string.sample_dish_picker_count, result.size()));
                root.findViewById(R.id.materialPickerEmpty).setVisibility(result.isEmpty() ? View.VISIBLE : View.GONE);
            });
        });
    }

    private Dish selected() {
        for (Dish dish : all) if (dish.entry.id == selectedId) return dish;
        return null;
    }

    private void selection() {
        if (root == null) return;
        Dish dish = selected();
        ((TextView) root.findViewById(R.id.materialPickerSelected)).setText(dish == null
                ? getString(R.string.sample_dish_picker_no_selection)
                : getString(R.string.sample_dish_picker_selected, dish.entry.name));
        View button = root.findViewById(R.id.materialPickerConfirm);
        button.setEnabled(dish != null && !confirming);
        button.setAlpha(dish == null || confirming ? .45f : 1f);
    }

    private void confirm() {
        Dish chosen = selected();
        if (chosen == null || confirming) return;
        confirming = true;
        selection();
        long epoch = viewEpoch;
        worker.execute(() -> {
            SampleStore.Entry loaded = null;
            RuntimeException failure = null;
            try {
                loaded = SampleApplication.getInstance().store.entry(chosen.entry.id);
            } catch (RuntimeException error) {
                failure = error;
            }
            SampleStore.Entry entry = loaded;
            RuntimeException error = failure;
            main.post(() -> {
                if (!current(epoch)) return;
                confirming = false;
                if (selectedId != chosen.entry.id) {
                    selection();
                    return;
                }
                if (error != null) {
                    ToastEx.showFailureToast(requireContext(), getString(R.string.sample_dish_load_failed));
                    selection();
                    return;
                }
                if (entry == null || !"dish".equals(entry.kind)) {
                    selectedId = 0;
                    // 旧 ID 已删除时不能按同名自动换成后来新建的另一道菜。
                    selectedName = "";
                    ToastEx.showFailureToast(requireContext(), getString(R.string.sample_dish_missing));
                    load();
                    selection();
                    return;
                }
                confirmed = true;
                Bundle result = new Bundle();
                result.putString("id", entry.name);
                result.putString("clazz", entry.clazz);
                result.putLong("entryId", entry.id);
                getParentFragmentManager().setFragmentResult(RESULT, result);
                hideKeyboard();
                dismiss();
            });
        });
    }

    private boolean current(long epoch) {
        return epoch == viewEpoch && root != null && isAdded();
    }

    private void hideKeyboard() {
        if (root == null) return;
        InputMethodManager keyboard = (InputMethodManager) requireContext().getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
        if (keyboard != null) keyboard.hideSoftInputFromWindow(root.getWindowToken(), 0);
        root.requestFocus();
    }

    @Override
    public void onStart() {
        super.onStart();
        Window window = requireDialog().getWindow();
        if (window == null) return;
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        root.getViewTreeObserver().addOnGlobalLayoutListener(windowLayout);
        activityDecor = requireActivity().getWindow().getDecorView();
        activityDecor.getViewTreeObserver().addOnGlobalLayoutListener(windowLayout);
        fitWindow();
    }

    private void fitWindow() {
        if (root == null || activityDecor == null || getDialog() == null || getDialog().getWindow() == null)
            return;
        Window window = getDialog().getWindow();
        Rect visibleFrame = new Rect();
        activityDecor.getWindowVisibleDisplayFrame(visibleFrame);
        int screenHeight = getResources().getDisplayMetrics().heightPixels;
        int available = visibleFrame.height() > 0 ? visibleFrame.height() : screenHeight;
        boolean keyboard = screenHeight - available > screenHeight / 4;
        int padding = getResources().getDimensionPixelSize(keyboard ? R.dimen.dp_6 : R.dimen.dp_12);
        if (root.getPaddingTop() != padding) {
            root.setPadding(padding, padding, padding, padding);
            root.findViewById(R.id.materialPickerHeader).setVisibility(keyboard ? View.GONE : View.VISIBLE);
            root.findViewById(R.id.materialPickerCount).setVisibility(keyboard ? View.GONE : View.VISIBLE);
            topMargin(R.id.materialPickerSearchRow, keyboard ? R.dimen.dp_4 : R.dimen.dp_10);
            topMargin(R.id.materialPickerFooter, keyboard ? R.dimen.dp_4 : R.dimen.dp_10);
        }
        int screenWidth = getResources().getDisplayMetrics().widthPixels;
        int width = Math.max(1, (int) (screenWidth * 0.88f));
        int height = Math.max(1, Math.min((int) (screenHeight * 0.86f), available - getResources().getDimensionPixelSize(R.dimen.dp_16)));
        if (height > 0 && (window.getAttributes().width != width || window.getAttributes().height != height))
            window.setLayout(width, height);
    }

    private void topMargin(int id, int dimension) {
        View child = root.findViewById(id);
        ViewGroup.MarginLayoutParams params = (ViewGroup.MarginLayoutParams) child.getLayoutParams();
        params.topMargin = getResources().getDimensionPixelSize(dimension);
        child.setLayoutParams(params);
    }

    @Override
    public void onSaveInstanceState(Bundle state) {
        state.putString("query", query);
        state.putString("category", category);
        state.putString("selectedName", selectedName);
        state.putLong("selectedId", selectedId);
        super.onSaveInstanceState(state);
    }

    @Override
    public void onCancel(DialogInterface dialog) {
        cancelled = true;
        super.onCancel(dialog);
    }

    @Override
    public void onDismiss(DialogInterface dialog) {
        if (confirmed || cancelled) {
            Bundle result = new Bundle();
            result.putBoolean("confirmed", confirmed);
            getParentFragmentManager().setFragmentResult(DISMISS, result);
        }
        super.onDismiss(dialog);
    }

    @Override
    public void onDestroyView() {
        dishAvatars.clear();
        if (root != null) root.getViewTreeObserver().removeOnGlobalLayoutListener(windowLayout);
        if (activityDecor != null)
            activityDecor.getViewTreeObserver().removeOnGlobalLayoutListener(windowLayout);
        activityDecor = null;
        ++viewEpoch;
        ++filterEpoch;
        root = null;
        super.onDestroyView();
    }

    @Override
    public void onDestroy() {
        dishAvatars.close();
        worker.shutdownNow();
        super.onDestroy();
    }

    private final class ItemAdapter extends RecyclerView.Adapter<Holder> {
        @Override
        public Holder onCreateViewHolder(ViewGroup parent, int type) {
            return new Holder(LayoutInflater.from(parent.getContext()).inflate(R.layout.sample_dish_picker_item, parent, false));
        }

        @Override
        public void onBindViewHolder(Holder holder, int position) {
            Dish dish = visible.get(position);
            ImageView avatar = holder.itemView.findViewById(R.id.materialPickerItemAvatar);
            dishAvatars.bind(avatar, dish.entry.clazz);
            ((TextView) holder.itemView.findViewById(R.id.materialPickerItemName)).setText(dish.entry.name);
            ((TextView) holder.itemView.findViewById(R.id.materialPickerItemStall)).setText(getString(
                    R.string.sample_dish_picker_stall, dish.entry.stallName.isEmpty()
                            ? getString(R.string.sample_dish_picker_no_stall) : dish.entry.stallName));
            holder.itemView.setSelected(dish.entry.id == selectedId);
            holder.itemView.setContentDescription(dish.entry.name);
            holder.itemView.setOnClickListener(v -> {
                selectedId = dish.entry.id;
                selectedName = dish.entry.name;
                notifyDataSetChanged();
                selection();
            });
        }

        @Override
        public void onViewRecycled(Holder holder) {
            dishAvatars.unbind(holder.itemView.findViewById(R.id.materialPickerItemAvatar));
        }

        @Override
        public int getItemCount() {
            return visible.size();
        }
    }

    private final class CategoryAdapter extends RecyclerView.Adapter<Holder> {
        @Override
        public Holder onCreateViewHolder(ViewGroup parent, int type) {
            return new Holder(LayoutInflater.from(parent.getContext()).inflate(R.layout.sample_dish_picker_category, parent, false));
        }

        @Override
        public void onBindViewHolder(Holder holder, int position) {
            Category group = categories.get(position);
            String name = group.key == null ? getString(R.string.sample_dish_picker_all)
                    : group.name.isEmpty() ? getString(R.string.sample_dish_picker_no_stall) : group.name;
            TextView label = (TextView) holder.itemView;
            label.setText(getString(R.string.sample_dish_picker_category_count, name, group.count));
            label.setSelected(Objects.equals(group.key, category));
            label.setOnClickListener(v -> {
                category = group.key;
                notifyDataSetChanged();
                filter();
            });
        }

        @Override
        public int getItemCount() {
            return categories.size();
        }
    }

    private static final class Holder extends RecyclerView.ViewHolder {
        Holder(View view) {
            super(view);
        }
    }

    private static final class Category {
        final String key, name;
        int count;

        Category(String key, String name) {
            this.key = key;
            this.name = name;
        }
    }

    private static final class Dish {
        final SampleStore.Entry entry;
        final String category, search;

        Dish(SampleStore.Entry entry, AlphabeticIndex.ImmutableIndex<Object> initials) {
            this.entry = entry;
            category = entry.stallName.isEmpty() ? "0" : Long.toString(entry.stallId);
            StringBuilder letters = new StringBuilder();
            for (int offset = 0; offset < entry.name.length(); ) {
                int code = entry.name.codePointAt(offset);
                String character = new String(Character.toChars(code));
                if (code >= 0x3400 && code <= 0x9fff) {
                    String label = initials.getBucket(initials.getBucketIndex(character)).getLabel();
                    letters.append(label.length() == 1 ? label : character);
                } else if (Character.isLetterOrDigit(code)) letters.append(character);
                offset += Character.charCount(code);
            }
            search = (entry.name + "\n" + entry.stallName + "\n" + letters).toLowerCase(Locale.ROOT);
        }
    }
}
