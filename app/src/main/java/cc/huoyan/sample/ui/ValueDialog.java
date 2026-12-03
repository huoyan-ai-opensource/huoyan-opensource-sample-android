package cc.huoyan.sample.ui;

import android.os.Bundle;
import android.text.InputType;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.TextView;

import androidx.fragment.app.DialogFragment;

import cc.huoyan.sample.R;

/**
 * 单值输入弹窗；只回传文本，校验与写入由调用页负责。
 */
public final class ValueDialog extends DialogFragment {

    public static ValueDialog create(String key, String title, String label, String hint, String value, boolean numeric) {
        ValueDialog dialog = new ValueDialog();
        Bundle args = new Bundle();
        args.putString("key", key);
        args.putString("title", title);
        args.putString("label", label);
        args.putString("hint", hint);
        args.putString("value", value);
        args.putBoolean("numeric", numeric);
        dialog.setArguments(args);
        return dialog;
    }

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup parent, Bundle state) {
        View root = inflater.inflate(R.layout.sample_entry_dialog, parent, false);
        Bundle args = requireArguments();
        ((TextView) root.findViewById(R.id.entryTitle)).setText(args.getString("title"));
        ((TextView) root.findViewById(R.id.entryInputLabel)).setText(args.getString("label"));
        EditText input = root.findViewById(R.id.entryInput);
        input.setHint(args.getString("hint"));
        if (args.getBoolean("numeric"))
            input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        String value = args.getString("value", "");
        if (value != null && !value.isEmpty()) {
            input.setText(value);
            input.setSelection(input.getText().length());
        }
        root.findViewById(R.id.entryCancel).setOnClickListener(v -> dismiss());
        root.findViewById(R.id.entrySave).setOnClickListener(v -> {
            Bundle result = new Bundle();
            result.putString("value", input.getText().toString().trim());
            getParentFragmentManager().setFragmentResult(args.getString("key"), result);
            dismiss();
        });
        return root;
    }

    @Override
    public void onStart() {
        super.onStart();
        Window w = requireDialog().getWindow();
        if (w != null) {
            w.setBackgroundDrawableResource(android.R.color.transparent);
            w.setLayout(Math.min(getResources().getDimensionPixelSize(R.dimen.dp_280),
                            getResources().getDisplayMetrics().widthPixels - getResources().getDimensionPixelSize(R.dimen.dp_16)),
                    WindowManager.LayoutParams.WRAP_CONTENT);
        }
    }
}
