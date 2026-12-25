package org.inaturalist.android;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.AbsListView;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;

/** Shows the observations a user has added to their favorites, like https://www.inaturalist.org/faves/username */
public class UserFavoritesView extends FrameLayout {
    private static final int LOAD_MORE_THRESHOLD = 12;

    private final SwipeRefreshLayout mSwipeContainer;
    private final GridViewExtended mGrid;
    private final View mLoading;
    private final View mLoadingMore;
    private final TextView mMessage;

    private String mUsername;
    private ArrayList<JSONObject> mFavorites; // Null if not loaded yet
    private ObservationGridAdapter mAdapter;
    private int mAdapterColumnWidth;
    private int mLastPage;
    private int mLoadingPage; // Zero if nothing is being loaded
    private boolean mHasMore;
    private boolean mFailed;

    private final BroadcastReceiver mReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            int page = intent.getIntExtra(INaturalistService.PAGE_NUMBER, 0);
            if ((page != mLoadingPage) || (mUsername == null) ||
                    !mUsername.equalsIgnoreCase(intent.getStringExtra(INaturalistService.USERNAME))) {
                // Results of an earlier request
                return;
            }

            onPageLoaded(page, (BetterJSONObject) intent.getSerializableExtra(INaturalistService.RESULTS));
        }
    };

    public UserFavoritesView(Context context) {
        this(context, null);
    }

    public UserFavoritesView(Context context, AttributeSet attrs) {
        super(context, attrs);

        LayoutInflater.from(context).inflate(R.layout.user_favorites, this, true);
        mSwipeContainer = findViewById(R.id.favorites_swipe_container);
        mGrid = findViewById(R.id.favorites_grid);
        mLoading = findViewById(R.id.favorites_loading);
        mLoadingMore = findViewById(R.id.favorites_loading_more);
        mMessage = findViewById(R.id.favorites_message);

        mGrid.setNestedScrollingEnabled(true);
        mGrid.setOnItemClickListener((parent, view, position, id) -> {
            Intent intent = new Intent(getContext(), ObservationViewerSlider.class);
            intent.putExtra("observation", mFavorites.get(position).toString());
            intent.putExtra("read_only", true);
            intent.putExtra("reload", true);
            getContext().startActivity(intent);
        });
        mGrid.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(AbsListView view, int scrollState) {
                // Scrolling again retries, if the next page couldn't be loaded
                if (scrollState == SCROLL_STATE_TOUCH_SCROLL) mFailed = false;
            }

            @Override
            public void onScroll(AbsListView view, int firstVisibleItem, int visibleItemCount, int totalItemCount) {
                loadMoreIfNeeded();
            }
        });

        mSwipeContainer.setOnRefreshListener(() -> {
            if (mUsername == null) {
                mSwipeContainer.setRefreshing(false);
            } else {
                loadPage(1);
            }
        });
        mMessage.setOnClickListener(view -> {
            if (mFailed) loadPage(1);
        });

        refreshViewState();
    }

    /** Shows the favorites of this user (null if not signed in), loading them if needed */
    public void show(String username) {
        if ((username == null) ? (mUsername != null) : !username.equalsIgnoreCase(mUsername)) {
            mUsername = username;
            mFavorites = null;
            mLoadingPage = 0;
            mFailed = false;
            mHasMore = false;
            mSwipeContainer.setRefreshing(false);
        }

        if ((mUsername != null) && (mFavorites == null) && (mLoadingPage == 0)) {
            loadPage(1);
        } else {
            refreshViewState();
        }
    }

    private void loadPage(int page) {
        mLoadingPage = page;
        mFailed = false;

        Intent intent = new Intent(INaturalistService.ACTION_GET_USER_FAVORITES, null, getContext(), INaturalistService.class);
        intent.putExtra(INaturalistService.USERNAME, mUsername);
        intent.putExtra(INaturalistService.PAGE_NUMBER, page);
        INaturalistService.callService(getContext(), intent);

        refreshViewState();
    }

    private void loadMoreIfNeeded() {
        if ((mFavorites == null) || !mHasMore || (mLoadingPage != 0) || mFailed) return;

        if (mGrid.getLastVisiblePosition() >= mFavorites.size() - LOAD_MORE_THRESHOLD) loadPage(mLastPage + 1);
    }

    private void onPageLoaded(int page, BetterJSONObject results) {
        mLoadingPage = 0;
        mSwipeContainer.setRefreshing(false);

        SerializableJSONArray observations = results != null ? results.getJSONArray("results") : null;
        if (observations == null) {
            mFailed = true;
            if (mFavorites != null) Toast.makeText(getContext(), R.string.couldnt_load_favorites, Toast.LENGTH_LONG).show();
            refreshViewState();
            return;
        }

        if (page == 1) {
            mFavorites = new ArrayList<>();
            mAdapter = null;
        }

        ArrayList<JSONObject> newFavorites = new ArrayList<>();
        JSONArray array = observations.getJSONArray();
        for (int i = 0; i < array.length(); i++) {
            JSONObject observation = array.optJSONObject(i);
            if (observation != null) newFavorites.add(observation);
        }
        // Pages overlap if something was faved after the first page was loaded
        mFavorites.addAll(ObservationUtils.getNewObservations(mFavorites, newFavorites));

        mLastPage = page;
        mHasMore = Boolean.TRUE.equals(results.getBoolean(INaturalistService.HAS_MORE));
        refreshViewState();

        // This page might not have filled the screen
        post(this::loadMoreIfNeeded);
    }

    private void refreshViewState() {
        boolean isEmpty = (mFavorites == null) || mFavorites.isEmpty();
        boolean isLoading = mLoadingPage != 0;

        mLoading.setVisibility(isEmpty && (isLoading || mHasMore) && !mFailed && !mSwipeContainer.isRefreshing() ? VISIBLE : GONE);
        mLoadingMore.setVisibility(!isEmpty && (mLoadingPage > 1) ? VISIBLE : GONE);

        int message = 0;
        if (mUsername == null) {
            message = R.string.please_sign_in;
        } else if (isEmpty && mFailed) {
            message = R.string.couldnt_load_favorites_tap_to_retry;
        } else if ((mFavorites != null) && isEmpty && !isLoading && !mHasMore) {
            message = R.string.no_favorites_yet;
        }
        mMessage.setVisibility(message != 0 ? VISIBLE : GONE);
        if (message != 0) mMessage.setText(message);

        refreshGrid();
    }

    private void refreshGrid() {
        if (mFavorites == null) {
            mAdapter = null;
            mGrid.setAdapter(null);
            return;
        }

        int columnWidth = mGrid.getColumnWidth();
        if (columnWidth <= 0) return; // Not laid out yet - see onLayout

        if ((mAdapter == null) || (columnWidth != mAdapterColumnWidth)) {
            int position = mAdapter != null ? mGrid.getFirstVisiblePosition() : 0;
            mAdapter = new ObservationGridAdapter(getContext(), columnWidth, mFavorites);
            mAdapterColumnWidth = columnWidth;
            mGrid.setAdapter(mAdapter);
            mGrid.setSelection(position);
        } else {
            mAdapter.notifyDataSetChanged();
        }
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);

        if ((mFavorites != null) && ((mAdapter == null) || (mGrid.getColumnWidth() != mAdapterColumnWidth))) {
            post(this::refreshGrid);
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        BaseFragmentActivity.safeRegisterReceiver(mReceiver, new IntentFilter(INaturalistService.USER_FAVORITES_RESULT), getContext());
    }

    @Override
    protected void onDetachedFromWindow() {
        BaseFragmentActivity.safeUnregisterReceiver(mReceiver, getContext());
        super.onDetachedFromWindow();
    }
}
