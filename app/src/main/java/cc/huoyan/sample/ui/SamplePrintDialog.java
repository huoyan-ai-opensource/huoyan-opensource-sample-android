package cc.huoyan.sample.ui;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.TextView;

import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.FragmentManager;

import java.util.UUID;

import cc.huoyan.sample.R;
import cc.huoyan.sample.SampleApplication;
import cc.huoyan.sample.common.AppText;
import cc.huoyan.sample.common.ui.BoundedDialogLayout;
import cc.huoyan.sample.device.print.SamplePrintJobs;

/**
 * 打印进行中屏蔽页面操作；回执或异常保留到用户明确关闭。
 */
public final class SamplePrintDialog extends DialogFragment {
    public static final String TAG = "samplePrint";
    private boolean finished;

    public static void show(FragmentManager manager, String recordId, boolean automatic) {
        if (manager.isStateSaved() || manager.findFragmentByTag(TAG) != null) return;
        SamplePrintDialog dialog = new SamplePrintDialog();
        Bundle args = new Bundle();
        args.putString("record", recordId);
        args.putString("request", automatic ? "initial:" + recordId : UUID.randomUUID().toString());
        dialog.setArguments(args);
        dialog.showNow(manager, TAG);
    }

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        setCancelable(false);
    }

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup parent, Bundle state) {
        return inflater.inflate(R.layout.sample_print_dialog, parent, false);
    }

    @Override
    public void onViewCreated(View view, Bundle state) {
        super.onViewCreated(view, state);
        finished = false;
        view.findViewById(R.id.printClose).setOnClickListener(v -> {
            if (finished) dismiss();
        });
        SampleApplication.getInstance().printJobs.start(requireArguments().getString("request"),
                        requireArguments().getString("record"))
                .observe(getViewLifecycleOwner(), result -> render(view, result));
    }

    private void render(View root, SamplePrintJobs.Result result) {
        boolean done = result.finished();
        finished = done;
        root.findViewById(R.id.printProgress).setVisibility(done ? View.GONE : View.VISIBLE);
        root.findViewById(R.id.printClose).setEnabled(done);
        root.findViewById(R.id.printClose).setAlpha(done ? 1f : .4f);
        int title = !done ? R.string.sample_print_working
                : result.state == SamplePrintJobs.State.SENT ? R.string.sample_print_sent
                : result.state == SamplePrintJobs.State.UNKNOWN ? R.string.sample_print_unknown : R.string.sample_print_failed;
        ((TextView) root.findViewById(R.id.printTitle)).setText(title);
        String message = getString(!done ? R.string.sample_print_wait
                : result.state == SamplePrintJobs.State.SENT ? R.string.sample_print_sent_hint : R.string.sample_print_failure_hint);
        if (!result.detail.isEmpty())
            message = AppText.diagnostic(result.detail) + "\n\n" + message;
        ((TextView) root.findViewById(R.id.printMessage)).setText(message);
    }

    @Override
    public void onStart() {
        super.onStart();
        requireDialog().setCanceledOnTouchOutside(false);
        Window window = requireDialog().getWindow();
        if (window != null) {
            window.setBackgroundDrawableResource(android.R.color.transparent);
            View host = requireActivity().getWindow().getDecorView();
            int width = host.getWidth() > 0 ? host.getWidth() : getResources().getDisplayMetrics().widthPixels;
            int height = host.getHeight() > 0 ? host.getHeight() : getResources().getDisplayMetrics().heightPixels;
            int inset = getResources().getDimensionPixelSize(R.dimen.dp_24);
            ((BoundedDialogLayout) requireView()).setMaxHeight(Math.min(height - inset,
                    getResources().getDimensionPixelSize(R.dimen.dp_200)));
            window.setLayout(Math.max(1, Math.min(getResources().getDimensionPixelSize(R.dimen.dp_260), width - inset)),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }
}
