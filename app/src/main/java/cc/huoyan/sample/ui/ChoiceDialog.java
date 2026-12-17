package cc.huoyan.sample.ui;

import android.os.Bundle;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.*;
import android.widget.*;

import androidx.fragment.app.DialogFragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import cc.huoyan.sample.R;

/**
 * 可重建的选项弹窗；结果通过 FragmentResult 交给当前页面。
 */
public final class ChoiceDialog extends DialogFragment {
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
    @Override
    public void onCancel(android.content.DialogInterface dialog) {
        cancelled();
        super.onCancel(dialog);
    }

    private void cancelled() {
        getParentFragmentManager().setFragmentResult(requireArguments().getString("key") + "Dismiss", new Bundle());
    }

    public ChoiceDialog persistSelection() {
        requireArguments().putBoolean("persistentChoice", true);
        return this;
    }

    public static ChoiceDialog create(String title, String key, String[] labels, String[] ids) {
        ChoiceDialog d = new ChoiceDialog();
        Bundle b = new Bundle();
        b.putString("title", title);
        b.putString("key", key);
        b.putStringArray("labels", labels);
        b.putStringArray("ids", ids);
        d.setArguments(b);
        return d;
    }

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup parent, Bundle state) {
        View root = inflater.inflate(R.layout.receipt_choice_dialog, parent, false);
        ((TextView) root.findViewById(R.id.choiceTitle)).setText(requireArguments().getString("title"));
        String[] labels = requireArguments().getStringArray("labels"), ids = requireArguments().getStringArray("ids");
        RecyclerView choices = root.findViewById(R.id.choiceList);
        choices.setLayoutManager(new LinearLayoutManager(requireContext()));
        choices.setAdapter(new RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            @Override
            public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup container, int type) {
                return new RecyclerView.ViewHolder(inflater.inflate(R.layout.receipt_action_secondary, container, false)) {
                };
            }

            @Override
            public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
                String id = ids[position];
                UiKit.bindAction((TextView) holder.itemView, labels[position], () -> {
                    Bundle result = new Bundle();
                    result.putString("id", id);
                    getParentFragmentManager().setFragmentResult(requireArguments().getString("key"), result);
                    dismiss();
                });
            }

            @Override
            public int getItemCount() {
                return labels.length;
            }
        });
        root.findViewById(R.id.choiceCancel).setOnClickListener(v -> {
            cancelled();
            dismiss();
        });
        return root;
    }

    @Override
    public void onStart() {
        super.onStart();
        Window w = requireDialog().getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            android.graphics.Rect visible = new android.graphics.Rect();
            requireActivity().getWindow().getDecorView().getWindowVisibleDisplayFrame(visible);
            int maxWidth = getResources().getDimensionPixelSize(R.dimen.dp_280);
            int horizontal = getResources().getDimensionPixelSize(R.dimen.dp_16);
            int vertical = getResources().getDimensionPixelSize(R.dimen.dp_24);
            int width = Math.min(maxWidth, visible.width() - horizontal);
            w.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
            // 按实际选项数量自适应高度，超出屏幕 75% 时再滚动，避免选项少时底部大片留白。
            RecyclerView list = requireView().findViewById(R.id.choiceList);
            String[] labels = requireArguments().getStringArray("labels");
            int contentWidth = Math.max(1, width - getResources().getDimensionPixelSize(R.dimen.dp_24));
            int total = 0;
            if (labels != null) {
                for (String label : labels) {
                    TextView item = (TextView) getLayoutInflater().inflate(R.layout.receipt_action_secondary, list, false);
                    item.setText(label);
                    item.measure(View.MeasureSpec.makeMeasureSpec(contentWidth, View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                    ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) item.getLayoutParams();
                    total += item.getMeasuredHeight() + (lp == null ? 0 : lp.topMargin + lp.bottomMargin);
                }
            }
            total += list.getPaddingTop() + list.getPaddingBottom();
            list.getLayoutParams().height = 0;
            requireView().measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            int maxDialogHeight = Math.min(visible.height() - vertical, (int) (visible.height() * 0.78f));
            int maxListHeight = Math.max(getResources().getDimensionPixelSize(R.dimen.dp_32),
                    maxDialogHeight - requireView().getMeasuredHeight());
            list.getLayoutParams().height = Math.min(total, maxListHeight);
            list.requestLayout();
        }
    }
}
