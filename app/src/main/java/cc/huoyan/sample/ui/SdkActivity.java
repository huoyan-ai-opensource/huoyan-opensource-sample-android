package cc.huoyan.sample.ui;

import android.os.Bundle;
import android.widget.TextView;

import cc.huoyan.sample.R;

/**
 * 收菜原版 SDK 连接页面，单域接入识物客户端。
 */
public final class SdkActivity extends ScreenActivity {
    private SdkConnectionPanel connection;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.receipt_sdk_connection);
        ((TextView) findViewById(R.id.navTitle)).setText(R.string.home_sdk_title);
        findViewById(R.id.navBack).setOnClickListener(v -> onBackPressed());
        connection = new SdkConnectionPanel(this, state == null ? null : state.getBundle("connection"));
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (connection != null) connection.resume();
    }

    @Override
    protected void onPause() {
        if (connection != null) connection.pause();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (connection != null) connection.close();
        super.onDestroy();
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        state.putBundle("connection", connection.saveState());
        super.onSaveInstanceState(state);
    }

    @Override
    public void onBackPressed() {
        if (connection == null) super.onBackPressed();
        else connection.leave(this::finish);
    }
}
