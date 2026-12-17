package cc.huoyan.sample.ui;

import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.DialogFragment;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import cc.huoyan.sample.R;

/**
 * 留样记录日历区间选择弹窗：支持快捷区间与月历点选起止日期。
 */
public final class SampleDateRangeDialog extends DialogFragment {
    public static final String RESULT = "recordDateRange";
    public static final String START_MILLIS = "startMillis";
    public static final String END_MILLIS = "endMillis";
    private static long lastShownAt;

    @Override
    public void show(@NonNull androidx.fragment.app.FragmentManager manager, @Nullable String tag) {
        if (manager.isStateSaved()) return;
        long now = android.os.SystemClock.elapsedRealtime();
        if (now - lastShownAt < 350L) return;
        for (androidx.fragment.app.Fragment f : manager.getFragments()) {
            if (f instanceof DialogFragment
                    && !(f instanceof cc.huoyan.sample.common.ui.LoadingDialog)
                    && f.isAdded() && !f.isRemoving()) return;
        }
        lastShownAt = now;
        super.show(manager, tag);
    }

    private int displayYear;
    private int displayMonth; // 0-based
    private long startDayMillis;
    private long endDayMillis;
    private TextView monthTitle;
    private TextView summary;
    private DayAdapter adapter;
    private final List<Long> cells = new ArrayList<>();

    /**
     * 创建日历区间弹窗并回显已选起止日期（0 表示全部日期）。
     */
    public static SampleDateRangeDialog create(long startDayMillis, long endDayMillis) {
        SampleDateRangeDialog dialog = new SampleDateRangeDialog();
        Bundle args = new Bundle();
        args.putLong(START_MILLIS, startDayMillis);
        args.putLong(END_MILLIS, endDayMillis);
        dialog.setArguments(args);
        return dialog;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle state) {
        View root = inflater.inflate(R.layout.sample_date_range_dialog, container, false);
        Bundle source = state != null ? state : requireArguments();
        startDayMillis = source.getLong(START_MILLIS, 0L);
        endDayMillis = source.getLong(END_MILLIS, 0L);
        Calendar anchor = Calendar.getInstance();
        if (state != null && state.containsKey("displayYear")) {
            displayYear = state.getInt("displayYear");
            displayMonth = state.getInt("displayMonth");
        } else {
            if (startDayMillis > 0) anchor.setTimeInMillis(startDayMillis);
            displayYear = anchor.get(Calendar.YEAR);
            displayMonth = anchor.get(Calendar.MONTH);
        }

        monthTitle = root.findViewById(R.id.calendarMonthTitle);
        summary = root.findViewById(R.id.dateRangeSummary);
        buildWeekHeader(root.findViewById(R.id.calendarWeekHeader));

        RecyclerView grid = root.findViewById(R.id.calendarGrid);
        grid.setLayoutManager(new GridLayoutManager(requireContext(), 7));
        grid.setItemAnimator(null);
        adapter = new DayAdapter();
        grid.setAdapter(adapter);

        root.findViewById(R.id.calendarPrevMonth).setOnClickListener(v -> shiftMonth(-1));
        root.findViewById(R.id.calendarNextMonth).setOnClickListener(v -> shiftMonth(1));
        root.findViewById(R.id.presetAll).setOnClickListener(v -> {
            startDayMillis = 0L;
            endDayMillis = 0L;
            deliverAndDismiss();
        });
        root.findViewById(R.id.presetToday).setOnClickListener(v -> {
            long today = startOfToday();
            startDayMillis = today;
            endDayMillis = today;
            deliverAndDismiss();
        });
        root.findViewById(R.id.preset7Days).setOnClickListener(v -> applyLastDays(7));
        root.findViewById(R.id.preset30Days).setOnClickListener(v -> applyLastDays(30));
        root.findViewById(R.id.dateRangeCancel).setOnClickListener(v -> dismiss());
        root.findViewById(R.id.dateRangeConfirm).setOnClickListener(v -> deliverAndDismiss());

        refreshCalendar();
        return root;
    }

    private void buildWeekHeader(LinearLayout header) {
        header.removeAllViews();
        String[] labels = getResources().getStringArray(R.array.sample_calendar_weekdays);
        for (String label : labels) {
            TextView tv = new TextView(requireContext());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            tv.setLayoutParams(lp);
            tv.setGravity(Gravity.CENTER);
            tv.setText(label);
            tv.setTextColor(0xFF637187);
            tv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, getResources().getDimension(R.dimen.sp_7));
            tv.setPadding(0, getResources().getDimensionPixelSize(R.dimen.dp_2), 0, getResources().getDimensionPixelSize(R.dimen.dp_2));
            header.addView(tv);
        }
    }

    private void applyLastDays(int days) {
        Calendar cal = Calendar.getInstance();
        clearTime(cal);
        endDayMillis = cal.getTimeInMillis();
        cal.add(Calendar.DAY_OF_MONTH, -(days - 1));
        startDayMillis = cal.getTimeInMillis();
        deliverAndDismiss();
    }

    private void shiftMonth(int delta) {
        Calendar cal = Calendar.getInstance();
        cal.set(displayYear, displayMonth, 1, 0, 0, 0);
        cal.set(Calendar.MILLISECOND, 0);
        cal.add(Calendar.MONTH, delta);
        displayYear = cal.get(Calendar.YEAR);
        displayMonth = cal.get(Calendar.MONTH);
        refreshCalendar();
    }

    private void refreshCalendar() {
        monthTitle.setText(getString(R.string.sample_records_month_title, displayYear, displayMonth + 1));
        updateSummary();
        cells.clear();
        Calendar cal = Calendar.getInstance();
        cal.set(displayYear, displayMonth, 1, 0, 0, 0);
        cal.set(Calendar.MILLISECOND, 0);
        int firstWeekDay = cal.get(Calendar.DAY_OF_WEEK) - Calendar.SUNDAY;
        for (int i = 0; i < firstWeekDay; i++) cells.add(0L);
        int daysInMonth = cal.getActualMaximum(Calendar.DAY_OF_MONTH);
        for (int day = 1; day <= daysInMonth; day++) {
            cal.set(Calendar.DAY_OF_MONTH, day);
            cells.add(cal.getTimeInMillis());
        }
        while (cells.size() < 42) cells.add(0L);
        adapter.notifyDataSetChanged();
    }

    private void updateSummary() {
        if (startDayMillis <= 0L) {
            summary.setText(R.string.sample_records_all_dates);
            return;
        }
        SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        String from = fmt.format(new Date(startDayMillis));
        if (endDayMillis <= 0L || endDayMillis == startDayMillis) {
            summary.setText(from);
        } else {
            summary.setText(getString(R.string.sample_records_range_value, from, fmt.format(new Date(endDayMillis))));
        }
    }

    private void onDayClicked(long dayMillis) {
        if (dayMillis <= 0L) return;
        if (startDayMillis <= 0L || (startDayMillis > 0L && endDayMillis > 0L)) {
            startDayMillis = dayMillis;
            endDayMillis = 0L;
        } else {
            if (dayMillis < startDayMillis) {
                endDayMillis = startDayMillis;
                startDayMillis = dayMillis;
            } else {
                endDayMillis = dayMillis;
            }
        }
        updateSummary();
        adapter.notifyDataSetChanged();
    }

    private void deliverAndDismiss() {
        long finalStart = startDayMillis;
        long finalEnd = startDayMillis <= 0L ? 0L : (endDayMillis <= 0L ? startDayMillis : endDayMillis);
        Bundle result = new Bundle();
        result.putLong(START_MILLIS, finalStart);
        result.putLong(END_MILLIS, finalEnd);
        getParentFragmentManager().setFragmentResult(RESULT, result);
        dismiss();
    }

    private static long startOfToday() {
        Calendar cal = Calendar.getInstance();
        clearTime(cal);
        return cal.getTimeInMillis();
    }

    private static void clearTime(Calendar cal) {
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
    }

    @Override
    public void onStart() {
        super.onStart();
        Window window = requireDialog().getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int maxWidth = getResources().getDimensionPixelSize(R.dimen.dp_300);
            int margin = getResources().getDimensionPixelSize(R.dimen.dp_20);
            int width = Math.min(maxWidth, getResources().getDisplayMetrics().widthPixels - margin);
            window.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        outState.putInt("displayYear", displayYear);
        outState.putInt("displayMonth", displayMonth);
        outState.putLong(START_MILLIS, startDayMillis);
        outState.putLong(END_MILLIS, endDayMillis);
        super.onSaveInstanceState(outState);
    }

    private final class DayAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        private final long todayMillis = startOfToday();
        private final float radius = getResources().getDimension(R.dimen.receipt_corner_control);

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.sample_calendar_day, parent, false);
            return new RecyclerView.ViewHolder(v) {
            };
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            TextView tv = (TextView) holder.itemView;
            long dayMillis = cells.get(position);
            if (dayMillis <= 0L) {
                tv.setText("");
                tv.setBackground(null);
                tv.setOnClickListener(null);
                return;
            }
            Calendar cal = Calendar.getInstance();
            cal.setTimeInMillis(dayMillis);
            tv.setText(String.valueOf(cal.get(Calendar.DAY_OF_MONTH)));
            boolean isEdge = dayMillis == startDayMillis || (endDayMillis > 0L && dayMillis == endDayMillis);
            boolean isBetween = startDayMillis > 0L && endDayMillis > startDayMillis
                    && dayMillis > startDayMillis && dayMillis < endDayMillis;
            boolean isToday = dayMillis == todayMillis;

            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(radius);
            if (isEdge) {
                bg.setColor(0xFF3F3EED);
                tv.setTextColor(Color.WHITE);
                tv.setTypeface(null, Typeface.BOLD);
            } else if (isBetween) {
                bg.setColor(0xFFEEF0FF);
                tv.setTextColor(0xFF3F3EED);
                tv.setTypeface(null, Typeface.NORMAL);
            } else {
                bg.setColor(Color.TRANSPARENT);
                if (isToday) {
                    bg.setStroke(Math.max(1, getResources().getDimensionPixelSize(R.dimen.dp_0_5)), 0xFF3F3EED);
                    tv.setTextColor(0xFF3F3EED);
                    tv.setTypeface(null, Typeface.BOLD);
                } else {
                    tv.setTextColor(0xFF293A51);
                    tv.setTypeface(null, Typeface.NORMAL);
                }
            }
            tv.setBackground(bg);
            tv.setOnClickListener(v -> onDayClicked(dayMillis));
        }

        @Override
        public int getItemCount() {
            return cells.size();
        }
    }
}
