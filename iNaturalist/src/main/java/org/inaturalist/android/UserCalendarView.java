package org.inaturalist.android;

import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import org.json.JSONException;
import org.json.JSONObject;
import org.tinylog.Logger;

import java.text.DateFormat;
import java.text.DateFormatSymbols;
import java.text.NumberFormat;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;

/**
 * Shows on which days of a year a user has observed something, like https://www.inaturalist.org/calendar/username.
 * Tapping a day shows its observations.
 */
public class UserCalendarView extends FrameLayout {
    private static final String TAG = "UserCalendarView";

    private static final int FIRST_YEAR = 1950; // Same as on the website
    private static final int DAYS_IN_WEEK = 7;
    private static final int MAX_WEEKS_IN_MONTH = 6;
    private static final int MAX_SHADE_COUNT = 50; // Days with at least this many observations get the darkest shade

    private final TextView mYearText;
    private final TextView mYearCount;
    private final View mPreviousYear;
    private final View mNextYear;
    private final SwipeRefreshLayout mSwipeContainer;
    private final RecyclerView mMonths;
    private final View mLoading;
    private final TextView mMessage;
    private final MonthsAdapter mAdapter = new MonthsAdapter();

    private String mUsername;
    private int mYear = Calendar.getInstance().get(Calendar.YEAR);
    private int mLoadingYear; // Zero if nothing is being loaded
    private boolean mFailed;
    // Year -> number of observations of each day (e.g. 2026-12-25)
    private final Map<Integer, Map<String, Integer>> mCounts = new HashMap<>();

    private final BroadcastReceiver mReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if ((mUsername == null) || !mUsername.equalsIgnoreCase(intent.getStringExtra(INaturalistService.USERNAME))) return;

            onYearLoaded(intent.getIntExtra(INaturalistService.YEAR, 0),
                    (BetterJSONObject) intent.getSerializableExtra(INaturalistService.RESULTS));
        }
    };

    public UserCalendarView(Context context) {
        this(context, null);
    }

    public UserCalendarView(Context context, AttributeSet attrs) {
        super(context, attrs);

        LayoutInflater.from(context).inflate(R.layout.user_calendar, this, true);
        mYearText = findViewById(R.id.calendar_year);
        mYearCount = findViewById(R.id.calendar_year_count);
        mPreviousYear = findViewById(R.id.calendar_previous_year);
        mNextYear = findViewById(R.id.calendar_next_year);
        mSwipeContainer = findViewById(R.id.calendar_swipe_container);
        mMonths = findViewById(R.id.calendar_months);
        mLoading = findViewById(R.id.calendar_loading);
        mMessage = findViewById(R.id.calendar_message);

        mMonths.setLayoutManager(new LinearLayoutManager(context));
        mMonths.setAdapter(mAdapter);

        mPreviousYear.setOnClickListener(view -> showYear(mYear - 1));
        mNextYear.setOnClickListener(view -> showYear(mYear + 1));
        findViewById(R.id.calendar_choose_year).setOnClickListener(view -> chooseYear());
        mSwipeContainer.setOnRefreshListener(() -> {
            if (mUsername == null) {
                mSwipeContainer.setRefreshing(false);
            } else {
                loadYear();
            }
        });
        mMessage.setOnClickListener(view -> {
            if (mFailed) loadYear();
        });

        refreshViewState();
    }

    public int getYear() {
        return mYear;
    }

    /** Shows the calendar of this user (null if not signed in), loading it if needed */
    public void show(String username, int year) {
        if ((username == null) ? (mUsername != null) : !username.equalsIgnoreCase(mUsername)) {
            mUsername = username;
            mCounts.clear();
            mLoadingYear = 0;
            mFailed = false;
        }

        showYear(year > 0 ? year : mYear);
    }

    private void showYear(int year) {
        if (year != mYear) {
            mYear = year;
            mFailed = false;
            mSwipeContainer.setRefreshing(false);
            mMonths.scrollToPosition(0);
        }

        if ((mUsername != null) && !mCounts.containsKey(mYear) && (mLoadingYear != mYear)) {
            loadYear();
        } else {
            refreshViewState();
        }
    }

    private void loadYear() {
        mLoadingYear = mYear;
        mFailed = false;

        Intent intent = new Intent(INaturalistService.ACTION_GET_USER_CALENDAR, null, getContext(), INaturalistService.class);
        intent.putExtra(INaturalistService.USERNAME, mUsername);
        intent.putExtra(INaturalistService.YEAR, mYear);
        INaturalistService.callService(getContext(), intent);

        refreshViewState();
    }

    private void onYearLoaded(int year, BetterJSONObject results) {
        if (year == mLoadingYear) mLoadingYear = 0;

        JSONObject counts = results != null ? results.getJSONObject() : null;
        if (counts != null) {
            Map<String, Integer> countsByDay = new HashMap<>();
            Iterator<String> days = counts.keys();
            while (days.hasNext()) {
                String day = days.next();
                int count = counts.optInt(day);
                if (count > 0) countsByDay.put(day, count);
            }
            mCounts.put(year, countsByDay);
        }

        if (year != mYear) return; // The user has moved on to another year

        mSwipeContainer.setRefreshing(false);
        mFailed = counts == null;
        if (mFailed && mCounts.containsKey(year)) {
            Toast.makeText(getContext(), R.string.couldnt_load_calendar, Toast.LENGTH_LONG).show();
        }
        refreshViewState();
    }

    private void refreshViewState() {
        int currentYear = Calendar.getInstance().get(Calendar.YEAR);
        Map<String, Integer> counts = mCounts.get(mYear);

        mYearText.setText(String.valueOf(mYear));
        setEnabled(mPreviousYear, mYear > FIRST_YEAR);
        setEnabled(mNextYear, mYear < currentYear);

        if (counts != null) {
            int total = 0;
            for (int count : counts.values()) total += count;
            mYearCount.setText(formatObservationCount(total));
        }
        mYearCount.setVisibility(counts != null ? VISIBLE : INVISIBLE);

        mMonths.setVisibility(counts != null ? VISIBLE : INVISIBLE);
        mLoading.setVisibility((counts == null) && (mLoadingYear == mYear) && !mSwipeContainer.isRefreshing() ? VISIBLE : GONE);

        int message = 0;
        if (mUsername == null) {
            message = R.string.please_sign_in;
        } else if ((counts == null) && mFailed) {
            message = R.string.couldnt_load_calendar_tap_to_retry;
        }
        mMessage.setVisibility(message != 0 ? VISIBLE : GONE);
        if (message != 0) mMessage.setText(message);

        mAdapter.notifyDataSetChanged();
    }

    private static void setEnabled(View button, boolean enabled) {
        button.setEnabled(enabled);
        button.setAlpha(enabled ? 1f : 0.25f);
    }

    private String formatObservationCount(int count) {
        return getResources().getQuantityString(R.plurals.x_observations, count, NumberFormat.getIntegerInstance().format(count));
    }

    private void chooseYear() {
        int currentYear = Calendar.getInstance().get(Calendar.YEAR);
        String[] years = new String[Math.max(currentYear, mYear) - FIRST_YEAR + 1];
        for (int i = 0; i < years.length; i++) years[i] = String.valueOf(FIRST_YEAR + years.length - 1 - i);

        new AlertDialog.Builder(getContext())
                .setSingleChoiceItems(years, FIRST_YEAR + years.length - 1 - mYear, (dialog, which) -> {
                    dialog.dismiss();
                    showYear(Integer.parseInt(years[which]));
                })
                .show();
    }

    // Shows the observations of a day in the Explore screen
    private void openDay(int month, int day) {
        ExploreSearchFilters searchFilters = new ExploreSearchFilters();
        searchFilters.isCurrentLocation = false;
        searchFilters.mapBounds = null;
        searchFilters.place = null;
        searchFilters.qualityGrade = new HashSet<>();
        searchFilters.dateFilterType = ExploreSearchFilters.DATE_TYPE_EXACT_DATE;
        searchFilters.observedOn = new GregorianCalendar(mYear, month, day).getTime();
        try {
            searchFilters.user = new JSONObject().put("login", mUsername);
        } catch (JSONException e) {
            Logger.tag(TAG).error(e);
            return;
        }

        Intent intent = new Intent(getContext(), ExploreActivity.class);
        intent.putExtra(ExploreActivity.SEARCH_FILTERS, searchFilters);
        intent.putExtra(ExploreActivity.ACTIVE_TAB, ExploreActivity.VIEW_TYPE_OBSERVATIONS);
        getContext().startActivity(intent);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        BaseFragmentActivity.safeRegisterReceiver(mReceiver, new IntentFilter(INaturalistService.USER_CALENDAR_RESULT), getContext());
    }

    @Override
    protected void onDetachedFromWindow() {
        BaseFragmentActivity.safeUnregisterReceiver(mReceiver, getContext());
        super.onDetachedFromWindow();
    }


    /** The months of the current year, latest first */
    private class MonthsAdapter extends RecyclerView.Adapter<MonthHolder> {
        @Override
        public int getItemCount() {
            Calendar today = Calendar.getInstance();
            return mYear == today.get(Calendar.YEAR) ? today.get(Calendar.MONTH) + 1 : 12;
        }

        @NonNull
        @Override
        public MonthHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new MonthHolder(LayoutInflater.from(parent.getContext()).inflate(R.layout.user_calendar_month, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull MonthHolder holder, int position) {
            holder.bind(getItemCount() - 1 - position);
        }
    }

    private class MonthHolder extends RecyclerView.ViewHolder {
        private final TextView mName;
        private final TextView mCount;
        private final TextView[] mDayNames = new TextView[DAYS_IN_WEEK];
        private final LinearLayout[] mWeeks = new LinearLayout[MAX_WEEKS_IN_MONTH];
        private final TextView[] mDays = new TextView[MAX_WEEKS_IN_MONTH * DAYS_IN_WEEK];

        MonthHolder(View view) {
            super(view);
            mName = view.findViewById(R.id.month_name);
            mCount = view.findViewById(R.id.month_count);

            LinearLayout grid = view.findViewById(R.id.month_days);
            LinearLayout header = addRow(grid, 24);
            for (int i = 0; i < DAYS_IN_WEEK; i++) mDayNames[i] = addCell(header, 12);
            for (int week = 0; week < MAX_WEEKS_IN_MONTH; week++) {
                mWeeks[week] = addRow(grid, 42);
                for (int i = 0; i < DAYS_IN_WEEK; i++) mDays[week * DAYS_IN_WEEK + i] = addCell(mWeeks[week], 15);
            }
        }

        private LinearLayout addRow(LinearLayout grid, int heightDp) {
            LinearLayout row = new LinearLayout(getContext());
            grid.addView(row, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dpToPx(heightDp)));
            return row;
        }

        private TextView addCell(LinearLayout row, int textSizeSp) {
            TextView cell = new TextView(getContext());
            cell.setGravity(Gravity.CENTER);
            cell.setTextSize(textSizeSp);
            cell.setMaxLines(1);
            cell.setTextColor(Color.parseColor("#8A8A8A"));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1);
            int margin = dpToPx(1);
            params.setMargins(margin, margin, margin, margin);
            row.addView(cell, params);
            return cell;
        }

        void bind(int month) {
            Locale locale = Locale.getDefault();
            Map<String, Integer> counts = mCounts.get(mYear);
            Calendar calendar = new GregorianCalendar(mYear, month, 1);
            DateFormat fullDate = DateFormat.getDateInstance(DateFormat.LONG, locale);

            mName.setText(new SimpleDateFormat("LLLL", locale).format(calendar.getTime()));

            int firstDayOfWeek = calendar.getFirstDayOfWeek();
            String[] dayNames = DateFormatSymbols.getInstance(locale).getShortWeekdays();
            for (int i = 0; i < DAYS_IN_WEEK; i++) {
                mDayNames[i].setText(dayNames[(firstDayOfWeek - 1 + i) % DAYS_IN_WEEK + 1]);
            }

            int offset = (calendar.get(Calendar.DAY_OF_WEEK) - firstDayOfWeek + DAYS_IN_WEEK) % DAYS_IN_WEEK;
            int daysInMonth = calendar.getActualMaximum(Calendar.DAY_OF_MONTH);
            int total = 0;

            for (int i = 0; i < mDays.length; i++) {
                int day = i - offset + 1;
                TextView cell = mDays[i];

                if ((day < 1) || (day > daysInMonth)) {
                    cell.setVisibility(INVISIBLE);
                    continue;
                }

                Integer count = counts != null ? counts.get(String.format(Locale.ENGLISH, "%04d-%02d-%02d", mYear, month + 1, day)) : null;
                calendar.set(Calendar.DAY_OF_MONTH, day);
                cell.setVisibility(VISIBLE);
                cell.setText(String.format(locale, "%d", day));

                if (count == null) {
                    cell.setBackground(null);
                    cell.setTextColor(Color.parseColor("#8A8A8A"));
                    cell.setTypeface(Typeface.DEFAULT);
                    cell.setContentDescription(null);
                    cell.setOnClickListener(null);
                    cell.setClickable(false);
                } else {
                    total += count;
                    // More observations - darker shade. Logarithmic, since most days have just a few.
                    double shade = Math.min(1, Math.log(count + 1) / Math.log(MAX_SHADE_COUNT + 1));
                    int color = ColorUtils.blendARGB(Color.parseColor("#E2EAD1"),
                            ContextCompat.getColor(getContext(), R.color.inatapptheme_color), (float) shade);
                    GradientDrawable background = new GradientDrawable();
                    background.setCornerRadius(dpToPx(6));
                    background.setColor(color);
                    cell.setBackground(background);
                    cell.setTextColor(shade > 0.7 ? Color.WHITE : Color.BLACK);
                    cell.setTypeface(Typeface.DEFAULT_BOLD);
                    cell.setContentDescription(fullDate.format(calendar.getTime()) + ", " + formatObservationCount(count));
                    cell.setOnClickListener(view -> openDay(month, day));
                }
            }

            for (int week = 0; week < MAX_WEEKS_IN_MONTH; week++) {
                mWeeks[week].setVisibility(week * DAYS_IN_WEEK < offset + daysInMonth ? VISIBLE : GONE);
            }

            mCount.setText(total > 0 ? formatObservationCount(total) : "");
        }

        private int dpToPx(int dp) {
            return Math.round(dp * getResources().getDisplayMetrics().density);
        }
    }
}
