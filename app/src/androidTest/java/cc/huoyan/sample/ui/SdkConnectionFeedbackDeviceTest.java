package cc.huoyan.sample.ui;

import android.content.Context;
import android.content.SharedPreferences;
import android.widget.EditText;
import android.widget.TextView;

import androidx.fragment.app.Fragment;
import androidx.lifecycle.Lifecycle;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import cc.huoyan.sample.R;
import cc.huoyan.sample.common.ui.LoadingDialog;

import static org.junit.Assert.*;

/**
 * 隔离连接页的查询反馈和生命周期，不发起 SDK 请求，也不写入连接配置。
 */
@RunWith(AndroidJUnit4.class)
public final class SdkConnectionFeedbackDeviceTest {
    @Test
    public void queriesUseLoadingAndLeaveOnlyConnectionStateOnThePage() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        SharedPreferences preferences = context.getSharedPreferences("sample_devices", Context.MODE_PRIVATE);
        Map<String, ?> before = new HashMap<>(preferences.getAll());
        assertTrue(preferences.edit().putBoolean("sdk_local_aidl", false).putBoolean("sdk_lan", true)
                .putString("sdk_url", "ws://127.0.0.1:18086/ws").putString("sdk_lan_ip", "127.0.0.1").commit());
        try (ActivityScenario<SdkActivity> page = ActivityScenario.launch(SdkActivity.class)) {
            page.onActivity(activity -> {
                SdkConnectionPanel panel = panel(activity);
                panel.querying(false, "127.0.0.1");
                assertTrue(activity.getSupportFragmentManager().findFragmentByTag("sdkQuery") instanceof LoadingDialog);
                assertEquals(activity.getString(R.string.land_connection_untested), text(activity, R.id.wsStatus));
                assertFalse(activity.findViewById(R.id.wsProbe).isEnabled());
                panel.queryResult(false, "127.0.0.1", false, Collections.emptyList());
                activity.getSupportFragmentManager().executePendingTransactions();
                assertNull(activity.getSupportFragmentManager().findFragmentByTag("sdkQuery"));
                assertEquals(activity.getString(R.string.receipt_sdk_unavailable), text(activity, R.id.wsStatus));
                assertTrue(activity.findViewById(R.id.wsProbe).isEnabled());
                panel.querying(true, "127.0.0.1");
                panel.queryResult(true, "127.0.0.1", false, Arrays.asList("192.168.1.10", "192.168.1.20"));
                activity.getSupportFragmentManager().executePendingTransactions();
                RecyclerView addresses = activity.findViewById(R.id.wsResults);
                assertEquals(2, addresses.getAdapter().getItemCount());
                assertEquals(activity.getString(R.string.land_connection_untested), text(activity, R.id.wsStatus));
                assertEquals("127.0.0.1", ((EditText) activity.findViewById(R.id.wsAddress)).getText().toString());
                panel.querying(false, "127.0.0.1");
                panel.queryResult(false, "127.0.0.1", true, Collections.emptyList());
                activity.getSupportFragmentManager().executePendingTransactions();
                assertEquals(activity.getString(R.string.receipt_sdk_available), text(activity, R.id.wsStatus));
                panel.querying(true, "127.0.0.1");
            });
            page.moveToState(Lifecycle.State.CREATED);
            page.moveToState(Lifecycle.State.RESUMED);
            page.onActivity(activity -> {
                activity.getSupportFragmentManager().executePendingTransactions();
                Fragment loading = activity.getSupportFragmentManager().findFragmentByTag("sdkQuery");
                assertNull("离开再返回不能遗留查询遮罩", loading);
                assertTrue(activity.findViewById(R.id.wsDiscover).isEnabled());
                assertEquals(activity.getString(R.string.land_connection_untested), text(activity, R.id.wsStatus));
            });
            assertEquals("只读查询不能改写连接地址", "127.0.0.1", preferences.getString("sdk_lan_ip", ""));
            assertFalse(preferences.getBoolean("sdk_local_aidl", true));
        } finally {
            SharedPreferences.Editor restore = preferences.edit().clear();
            for (Map.Entry<String, ?> entry : before.entrySet()) {
                Object value = entry.getValue();
                if (value instanceof String) restore.putString(entry.getKey(), (String) value);
                else if (value instanceof Boolean)
                    restore.putBoolean(entry.getKey(), (Boolean) value);
                else if (value instanceof Integer) restore.putInt(entry.getKey(), (Integer) value);
                else if (value instanceof Long) restore.putLong(entry.getKey(), (Long) value);
                else if (value instanceof Float) restore.putFloat(entry.getKey(), (Float) value);
                else if (value instanceof java.util.Set)
                    restore.putStringSet(entry.getKey(), (java.util.Set<String>) value);
            }
            assertTrue(restore.commit());
        }
    }

    private static SdkConnectionPanel panel(SdkActivity activity) {
        try {
            Field field = SdkActivity.class.getDeclaredField("connection");
            field.setAccessible(true);
            return (SdkConnectionPanel) field.get(activity);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError("无法读取连接页控制器", failure);
        }
    }

    private static String text(SdkActivity activity, int id) {
        return ((TextView) activity.findViewById(id)).getText().toString();
    }
}
