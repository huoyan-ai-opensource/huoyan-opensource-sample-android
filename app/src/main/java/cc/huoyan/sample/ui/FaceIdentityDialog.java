package cc.huoyan.sample.ui;

import android.content.DialogInterface;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.TextView;

import androidx.fragment.app.DialogFragment;

import cc.huoyan.sample.R;

/**
 * 匹配结果仍须本人确认，取消与重试都不会返回已识别身份。
 */
public final class FaceIdentityDialog extends DialogFragment {
    public static final String RESULT = "sampleFaceIdentity";
    private FaceAvatarLoader avatars;
    private boolean submitted;

    public static FaceIdentityDialog create(long staffId, String name) {
        FaceIdentityDialog dialog = new FaceIdentityDialog();
        Bundle args = new Bundle();
        args.putLong("staffId", staffId);
        args.putString("name", name);
        dialog.setArguments(args);
        return dialog;
    }

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup parent, Bundle state) {
        View root = inflater.inflate(R.layout.sample_face_identity, parent, false);
        ((TextView) root.findViewById(R.id.faceIdentityName)).setText(requireArguments().getString("name"));
        avatars = new FaceAvatarLoader();
        avatars.bind(root.findViewById(R.id.faceIdentityAvatar), requireArguments().getLong("staffId"), true);
        root.findViewById(R.id.faceIdentityRetry).setOnClickListener(v -> publish(false));
        root.findViewById(R.id.faceIdentityConfirm).setOnClickListener(v -> publish(true));
        return root;
    }

    private void publish(boolean confirmed) {
        if (submitted || getParentFragmentManager().isStateSaved()) return;
        submitted = true;
        Bundle result = new Bundle();
        result.putBoolean("confirmed", confirmed);
        result.putLong("staffId", requireArguments().getLong("staffId"));
        dismiss();
        getParentFragmentManager().setFragmentResult(RESULT, result);
    }

    @Override
    public void onCancel(DialogInterface dialog) {
        super.onCancel(dialog);
        publish(false);
    }

    @Override
    public void onStart() {
        super.onStart();
        requireDialog().setCanceledOnTouchOutside(false);
        Window window = requireDialog().getWindow();
        if (window == null) return;
        window.setBackgroundDrawableResource(android.R.color.transparent);
        window.setLayout(Math.min(getResources().getDimensionPixelSize(R.dimen.dp_280),
                getResources().getDisplayMetrics().widthPixels - getResources().getDimensionPixelSize(R.dimen.dp_16)), ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    @Override
    public void onDestroyView() {
        if (avatars != null) avatars.close();
        avatars = null;
        super.onDestroyView();
    }
}
