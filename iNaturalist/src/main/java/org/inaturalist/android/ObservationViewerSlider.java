package org.inaturalist.android;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Parcelable;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.fragment.app.FragmentStatePagerAdapter;
import androidx.viewpager.widget.PagerAdapter;
import androidx.viewpager.widget.ViewPager;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.tinylog.Logger;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class ObservationViewerSlider extends AppCompatActivity {
    private static final String TAG = "ObservationViewerSlider";
    private ViewPager mPager;
    private ScreenSlidePagerAdapter mPagerAdapter;

    Map<Integer, Fragment> mFragmentsByPositions = new HashMap<>();
    int mLastPosition = 0;

    private static final int OBS_RESULTS_BUFFER = 5;
    private INaturalistApp mApp;

    // A result (e.g. a new ID) that arrived before the fragment it's meant for was ready
    private PendingResult mPendingResult;

    private static class PendingResult {
        final int requestCode;
        final int resultCode;
        final Intent data;

        PendingResult(int requestCode, int resultCode, Intent data) {
            this.requestCode = requestCode;
            this.resultCode = resultCode;
            this.data = data;
        }
    }

    @Override
    protected void onDestroy() {
        if (mPagerAdapter != null) {
            mPagerAdapter.destroy();
        }

        super.onDestroy();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);

        if (mPagerAdapter != null) {
            mPagerAdapter.saveResults(outState);
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.obs_viewer_slider);

        mApp = (INaturalistApp) getApplicationContext();

        // Instantiate a ViewPager and a PagerAdapter.
        mPager = (ViewPager) findViewById(R.id.pager);
        mPagerAdapter = new ScreenSlidePagerAdapter(getSupportFragmentManager(), savedInstanceState);
        mPager.setAdapter(mPagerAdapter);
        mPager.setCurrentItem(mLastPosition);

        mPager.clearOnPageChangeListeners();
        mPager.addOnPageChangeListener(new ViewPager.OnPageChangeListener() {
            @Override
            public void onPageScrolled(int position, float positionOffset, int positionOffsetPixels) {
            }

            @Override
            public void onPageSelected(int position) {
                mLastPosition = position;
            }

            @Override
            public void onPageScrollStateChanged(int state) {
            }
        });
    }

    @Override
    public void onBackPressed() {
        int position = mPager.getCurrentItem();
        Fragment fragment = mFragmentsByPositions.get(position);
        if (fragment != null) {
            ((ObservationViewerFragment)fragment).onBack();
        }
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, Intent data) {
        int position = mPager.getCurrentItem();
        Fragment fragment = mFragmentsByPositions.get(position);

        if (fragment == null) {
            // Android might destroy this screen in order to free memory while another one (e.g. ID suggestions) is
            // on top of it. It's then re-created when returning here, and gets the result before the pager has
            // its fragments - so hold on to that result until the fragment is ready.
            Logger.tag(TAG).info("onActivityResult - fragment not ready yet: " + requestCode + ":" + resultCode);
            mPendingResult = new PendingResult(requestCode, resultCode, data);
            return;
        }

        switch (requestCode) {
            // Just pass through these types of activity results
            case ObservationViewerFragment.OBSERVATION_PHOTOS_REQUEST_CODE:
            case ObservationViewerFragment.REQUEST_CODE_LOGIN:
            case ObservationViewerFragment.NEW_ID_REQUEST_CODE:
            case ObservationViewerFragment.SHARE_REQUEST_CODE:
                fragment.onActivityResult(requestCode, resultCode, data);
                return;

            case ObservationViewerFragment.REQUEST_CODE_EDIT_OBSERVATION:
                String obsUri = data != null ? data.getStringExtra(ObservationEditor.OBS_URI) : null;
                Uri currentObsUri = mPagerAdapter.getObsUriByPosition(mPager.getCurrentItem());
                boolean shouldRefresh = (obsUri != null && currentObsUri != null && !currentObsUri.toString().equals(obsUri));

                if (shouldRefresh) {
                    // Moved back from obs editor into a different observation
                    mPager.setCurrentItem(mPagerAdapter.getObsPosition(Uri.parse(obsUri)), false);
                } else {
                    // Same observation - just pass through the activity result
                    fragment.onActivityResult(requestCode, resultCode, data);
                }
        }


    }


    private void deliverPendingResult() {
        if (mPendingResult == null) return;

        Fragment fragment = mFragmentsByPositions.get(mPager.getCurrentItem());
        if ((fragment == null) || (!fragment.isResumed())) return;

        PendingResult result = mPendingResult;
        mPendingResult = null;
        onActivityResult(result.requestCode, result.resultCode, result.data);
    }

    // The key FragmentStatePagerAdapter uses for the saved states of the pages that aren't alive anymore
    private static final String PAGER_SAVED_STATES_KEY = "states";

    private class ScreenSlidePagerAdapter extends FragmentStatePagerAdapter {
        private Cursor mCursor;
        private boolean mIsReadOnly;
        private List<JSONObject> mObsResults = null;
        private boolean mLoadingNextResults = false;
        private String mLatestSearchUuid = null;
        private ExploreSearchFilters mSearchFilters;
        private int mTotalResults;
        private int mCurrentResultsPage;
        private ExploreResultsReceiver mExploreResultsReceiver;
        private GetAdditionalObsReceiver mGetAdditionalObsReceiver;
        private boolean mNoMoreObsLeft = false;

        private boolean mResultsAdded = false;

        // The receivers are registered once, when this adapter is created. They must be unregistered when the
        // activity is destroyed, since a registered receiver keeps the entire activity in memory.
        public void destroy() {
            BaseFragmentActivity.safeUnregisterReceiver(mExploreResultsReceiver, ObservationViewerSlider.this);
            BaseFragmentActivity.safeUnregisterReceiver(mGetAdditionalObsReceiver, ObservationViewerSlider.this);
            if (mCursor != null) mCursor.close();
        }

        // Makes sure that the results loaded by this screen are still there if it's re-created (otherwise, the
        // pager could end up on a different observation)
        public void saveResults(Bundle outState) {
            if (mObsResults == null) return;

            if (mResultsAdded) {
                mApp.setServiceResult("observation_results", new JSONArray(mObsResults).toString());
                mResultsAdded = false;
            }
            outState.putInt("total_results", mTotalResults);
            outState.putInt("results_page", mCurrentResultsPage);
        }

        public ScreenSlidePagerAdapter(FragmentManager fm, Bundle savedInstanceState) {
            super(fm);


            Intent intent = getIntent();
            Uri uri = intent.getData();
            mIsReadOnly = false;
            boolean isExternalId = false;

            Logger.tag(TAG).debug("Constructor 1 - " + uri);
            if ((uri != null) && (uri.getScheme().equals("https"))) {
                String path = uri.getPath();
                if (path.toLowerCase().startsWith("/observations/")) {
                    Logger.tag(TAG).debug("Constructor 2 - read only");
                    mIsReadOnly = true;
                    isExternalId = true;
                }
            } else if (intent.getBooleanExtra("read_only", false)) {
                Logger.tag(TAG).debug("Constructor 3 - read only");
                mIsReadOnly = true;
            }


            String obsJson = intent.getStringExtra("observation");
            String obsResults = (String) mApp.getServiceResult("observation_results");
            Integer obsIndex = intent.getIntExtra("observation_index", -1);
            Integer totalResults = intent.getIntExtra("total_results", 0);
            Integer resultsPage = intent.getIntExtra("results_page", 0);
            Integer obsId = null;

            if ((uri != null) && (uri.getLastPathSegment().replaceAll("[\\D]", "").length() > 0)) {
                obsId = Integer.valueOf(uri.getLastPathSegment().replaceAll("[\\D]", ""));
            } else if (obsJson != null) {
                BetterJSONObject obs = new BetterJSONObject(obsJson);
                obsId = obs.getInt("id");
                isExternalId = true;
            }

            String currentUser = mApp.currentUserLogin();
            if ((obsId != null) && (currentUser != null)) {
                Cursor c = getContentResolver().query(Observation.CONTENT_URI, Observation.PROJECTION, "id = ? and user_login = ?", new String[]{String.valueOf(obsId), currentUser}, Observation.DEFAULT_SORT_ORDER);
                if (c.getCount() > 0) {
                    Logger.tag(TAG).debug("Constructor 4 - not read only");
                    mIsReadOnly = false;
                }
                c.close();
            }

            if ((obsResults != null) && (obsIndex > -1)) {
                mLastPosition = obsIndex;
                try {
                    JSONArray array = new JSONArray(obsResults);
                    mObsResults = new ArrayList<>();
                    for (int i = 0; i < array.length(); i++) {
                        mObsResults.add(array.getJSONObject(i));
                    }
                } catch (JSONException e) {
                    e.printStackTrace();
                }
                mTotalResults = savedInstanceState != null ? savedInstanceState.getInt("total_results", totalResults) : totalResults;
                mCurrentResultsPage = savedInstanceState != null ? savedInstanceState.getInt("results_page", resultsPage) : resultsPage;
                mSearchFilters = (ExploreSearchFilters) intent.getSerializableExtra("search_filters");

                mExploreResultsReceiver = new ExploreResultsReceiver();
                IntentFilter filter = new IntentFilter();
                filter.addAction(INaturalistService.EXPLORE_GET_OBSERVATIONS_RESULT);
                BaseFragmentActivity.safeRegisterReceiver(mExploreResultsReceiver, filter, ObservationViewerSlider.this);

            } else if (mIsReadOnly) {
                // Show only one observation (don't allow swiping)
                mLastPosition = 0;
            } else if (!mIsReadOnly) {
                refreshCursor();

                // Find initial position according to the URI the activity was launched with
                mLastPosition = isExternalId ? getObsPosition(obsId, true) : getObsPosition(getIntent().getData());
                Logger.tag(TAG).debug("Constructor 5 " + isExternalId + "; " + obsId + ": " + mLastPosition);

                mGetAdditionalObsReceiver = new GetAdditionalObsReceiver();
                IntentFilter filter = new IntentFilter();
                filter.addAction(INaturalistService.ACTION_GET_ADDITIONAL_OBS_RESULT);
                BaseFragmentActivity.safeRegisterReceiver(mGetAdditionalObsReceiver, filter, ObservationViewerSlider.this);
            }
        }

        private void refreshCursor() {
            SharedPreferences prefs = getSharedPreferences("iNaturalistPreferences", Activity.MODE_PRIVATE);
            String login = prefs.getString("username", null);
            String conditions = "(_synced_at IS NULL";
            if (login != null) {
                conditions += " OR user_login = '" + login + "'";
            }
            conditions += ") AND (is_deleted = 0 OR is_deleted is NULL)"; // Don't show deleted observations

            if (mCursor != null) mCursor.close();
            mCursor = getContentResolver().query(Observation.CONTENT_URI, Observation.PROJECTION,
                    conditions, null, Observation.DEFAULT_SORT_ORDER);

        }

        @Override
        public Object instantiateItem(ViewGroup container, int position) {
            // Unlike getItem, this is also called for fragments that were restored after the activity was re-created
            Fragment fragment = (Fragment) super.instantiateItem(container, position);
            mFragmentsByPositions.put(position, fragment);
            return fragment;
        }

        @Override
        public void finishUpdate(ViewGroup container) {
            super.finishUpdate(container);
            if (mPendingResult != null) mPager.post(() -> deliverPendingResult());
        }

        @Override
        public void destroyItem(ViewGroup container, int position, Object object) {
            super.destroyItem(container, position, object);
            mFragmentsByPositions.remove(position);
        }

        @Override
        public Parcelable saveState() {
            // The base class also saves the view state of every page that was swiped past (~15KB each). After a few
            // dozen observations that's more than Android allows an activity to save, and it kills the app (with a
            // TransactionTooLargeException) when another screen is opened. Pages reload their observation anyway,
            // so only keep the pages that are currently alive (their state is saved by the fragment manager).
            Parcelable state = super.saveState();
            if (state instanceof Bundle) ((Bundle) state).remove(PAGER_SAVED_STATES_KEY);
            return state;
        }

        public int getObsPosition(Uri uri) {
            Integer initialObsId = Integer.valueOf(uri.getLastPathSegment());
            return getObsPosition(initialObsId, false);
        }
        public int getObsPosition(int initialObsId, boolean isExternal) {
            mCursor.moveToFirst();
            do {
                Long obsId = mCursor.getLong(mCursor.getColumnIndexOrThrow(isExternal ? Observation.ID : Observation._ID));
                if (obsId == initialObsId) {
                    break;
                }
            } while (mCursor.moveToNext());

            return mCursor.getPosition();
        }

        public Uri getObsUriByPosition(int position) {
            if (mCursor == null) return null;

            mCursor.moveToPosition(position);
            Observation obs = new Observation(mCursor);
            return obs.getUri();
        }

        @Override
        public Fragment getItem(int position) {
            Logger.tag(TAG).debug("getItem " + position);

            Fragment fragment = new ObservationViewerFragment();

            if (mObsResults != null) {
                Bundle args = new Bundle();
                args.putString(ObservationViewerFragment.OBSERVATION, mObsResults.get(position).toString());
                fragment.setArguments(args);

                if (position >= mObsResults.size() - OBS_RESULTS_BUFFER) {
                    // Reaching the end of the result list - download the next page
                    loadNextResultsPage();
                }
            } else if (!mIsReadOnly) {
                Logger.tag(TAG).debug("getItem " + position + ": not read only");
                Uri obsUri = getObsUriByPosition(position);
                Logger.tag(TAG).debug("getItem " + position + ": obs uri = " + obsUri);
                Bundle args = new Bundle();
                if (obsUri != null) {
                    args.putString(ObservationViewerFragment.OBS_URI, obsUri.toString());
                    fragment.setArguments(args);
                }

                if (position >= mCursor.getCount() - OBS_RESULTS_BUFFER) {
                    // Reaching the end of the result list - download the next page
                    loadNextResultsPage();
                }
            }

            return fragment;
        }

        @Override
        public int getCount() {
            if (mObsResults != null) {
                return mObsResults.size();
            } else if (mIsReadOnly) {
                return 1;
            } else {
                return mCursor.getCount();
            }
        }

        private void loadNextResultsPage() {
            if (!mApp.isNetworkAvailable()) return;

            if ((mObsResults == null) && (!mLoadingNextResults && !mNoMoreObsLeft && mApp.loggedIn())) {
                mLoadingNextResults = true;
                Intent serviceIntent = new Intent(INaturalistService.ACTION_GET_ADDITIONAL_OBS, null, ObservationViewerSlider.this, INaturalistService.class);
                INaturalistService.callService(ObservationViewerSlider.this, serviceIntent);

            } else if ((mObsResults != null) && (!mLoadingNextResults && mObsResults.size() < mTotalResults)) {
                mLoadingNextResults = true;

                String action = INaturalistService.ACTION_EXPLORE_GET_OBSERVATIONS;

                Intent serviceIntent = new Intent(action, null, ObservationViewerSlider.this, INaturalistService.class);
                serviceIntent.putExtra(INaturalistService.FILTERS, mSearchFilters);
                serviceIntent.putExtra(INaturalistService.PAGE_NUMBER, mCurrentResultsPage + 1);
                mLatestSearchUuid = UUID.randomUUID().toString();
                serviceIntent.putExtra(INaturalistService.UUID, mLatestSearchUuid);
                INaturalistService.callService(ObservationViewerSlider.this, serviceIntent);

            }
        }

        private class ExploreResultsReceiver extends BroadcastReceiver {
            @Override
            public void onReceive(Context context, Intent intent) {
                Bundle extras = intent.getExtras();

                Logger.tag(TAG).debug("ExploreResultsReceiver - ObservationViewerSlider");

                String uuid = intent.getStringExtra(INaturalistService.UUID);

                if ((uuid == null) || (mLatestSearchUuid == null)) {
                    Logger.tag(TAG).debug("Null UUID or latest search UUID");
                    return;
                }

                if (!mLatestSearchUuid.equals(uuid)) {
                    Logger.tag(TAG).debug("UUID Mismatch %s - %s", uuid, mLatestSearchUuid);
                    return;
                }

                mLoadingNextResults = false;

                String error = extras.getString("error");
                if (error != null) {
                    ActivityHelper helper = new ActivityHelper(ObservationViewerSlider.this);
                    helper.alert(String.format(getString(R.string.couldnt_load_results), error));
                    return;
                }
                Logger.tag(TAG).debug("ExploreResultsReceiver - ObservationViewerSlider - loading results");

                boolean isSharedOnApp = intent.getBooleanExtra(INaturalistService.IS_SHARED_ON_APP, false);
                BetterJSONObject resultsObject;
                SerializableJSONArray resultsJSON;

                if (isSharedOnApp) {
                    resultsObject = (BetterJSONObject) mApp.getServiceResult(intent.getAction());
                } else {
                    resultsObject = (BetterJSONObject) intent.getSerializableExtra(INaturalistService.RESULTS);
                }

                JSONArray results = null;
                int totalResults = 0;

                if (resultsObject != null) {
                    resultsJSON = resultsObject.getJSONArray("results");
                    Integer count = resultsObject.getInt("total_results");
                    mCurrentResultsPage = resultsObject.getInt("page");
                    if (count != null) {
                        totalResults = count;
                        results = resultsJSON.getJSONArray();
                    }
                }

                if (results == null) {
                    return;
                }

                ArrayList<JSONObject> resultsArray = new ArrayList<JSONObject>();

                for (int i = 0; i < results.length(); i++) {
                    try {
                        JSONObject item = results.getJSONObject(i);
                        resultsArray.add(item);
                    } catch (JSONException e) {
                        Logger.tag(TAG).error(e);
                    }
                }
                resultsArray = ObservationUtils.getNewObservations(mObsResults, resultsArray);

                Logger.tag(TAG).debug("ExploreResultsReceiver - ObservationViewerSlider - refreshing results: " + resultsArray.size());

                // Paginated results - append to old ones
                mObsResults.addAll(resultsArray);
                mResultsAdded = true;
                mTotalResults = totalResults;

                notifyDataSetChanged();
            }
        }

        private class GetAdditionalObsReceiver extends BroadcastReceiver {
            @Override
            public void onReceive(Context context, Intent intent) {
                Bundle extras = intent.getExtras();

                refreshCursor();
                notifyDataSetChanged();

                mLoadingNextResults = false;

                if (extras != null) {
                    int obsCount = extras.getInt(INaturalistService.OBSERVATION_COUNT);
                    if (obsCount == 0) {
                        // No more observations left to download
                        mNoMoreObsLeft = true;
                    }
                }
            }
        }
    }



}
