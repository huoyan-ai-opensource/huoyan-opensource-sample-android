package cc.huoyan.sample.ui;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.FrameLayout;

/**
 * 菜品学习取景容器：铺满可用预览区域，避免左右出现黑边。
 */
public final class LearningPreviewFrame extends FrameLayout {
    public LearningPreviewFrame(Context context, AttributeSet attrs) {
        super(context, attrs);
    }
}
