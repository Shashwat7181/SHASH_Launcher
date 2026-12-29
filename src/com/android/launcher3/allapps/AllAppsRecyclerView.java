/*
 * Copyright (C) 2015 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.android.launcher3.allapps;

import static androidx.constraintlayout.widget.ConstraintSet.MATCH_CONSTRAINT;
import static androidx.constraintlayout.widget.ConstraintSet.WRAP_CONTENT;

import static com.android.launcher3.logger.LauncherAtom.ContainerInfo;
import static com.android.launcher3.logger.LauncherAtom.SearchResultContainer;
import static com.android.launcher3.logging.StatsLogManager.LauncherEvent.LAUNCHER_ALLAPPS_PERSONAL_SCROLLED_DOWN;
import static com.android.launcher3.logging.StatsLogManager.LauncherEvent.LAUNCHER_ALLAPPS_PERSONAL_SCROLLED_UP;
import static com.android.launcher3.logging.StatsLogManager.LauncherEvent.LAUNCHER_ALLAPPS_SCROLLED_UNKNOWN_DIRECTION;
import static com.android.launcher3.logging.StatsLogManager.LauncherEvent.LAUNCHER_ALLAPPS_SEARCH_SCROLLED_DOWN;
import static com.android.launcher3.logging.StatsLogManager.LauncherEvent.LAUNCHER_ALLAPPS_SEARCH_SCROLLED_UP;
import static com.android.launcher3.logging.StatsLogManager.LauncherEvent.LAUNCHER_ALLAPPS_VERTICAL_SWIPE_BEGIN;
import static com.android.launcher3.logging.StatsLogManager.LauncherEvent.LAUNCHER_ALLAPPS_VERTICAL_SWIPE_END;
import static com.android.launcher3.logging.StatsLogManager.LauncherEvent.LAUNCHER_WORK_FAB_BUTTON_COLLAPSE;
import static com.android.launcher3.logging.StatsLogManager.LauncherEvent.LAUNCHER_WORK_FAB_BUTTON_EXTEND;
import static com.android.launcher3.recyclerview.AllAppsRecyclerViewPoolKt.EXTRA_ICONS_COUNT;
import static com.android.launcher3.recyclerview.AllAppsRecyclerViewPoolKt.PREINFLATE_ICONS_ROW_COUNT;
import static com.android.launcher3.util.LogConfig.SEARCH_LOGGING;

import android.content.Context;
import android.graphics.Canvas;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.constraintlayout.widget.ConstraintSet;
import androidx.core.util.Consumer;
import androidx.dynamicanimation.animation.FloatValueHolder;
import androidx.dynamicanimation.animation.SpringAnimation;
import androidx.dynamicanimation.animation.SpringForce;
import androidx.recyclerview.widget.RecyclerView;

import com.android.launcher3.DeviceProfile;
import com.android.launcher3.ExtendedEditText;
import com.android.launcher3.FastScrollRecyclerView;
import com.android.launcher3.Flags;
import com.android.launcher3.LauncherAppState;
import com.android.launcher3.R;
import com.android.launcher3.Utilities;
import com.android.launcher3.logging.StatsLogManager;
import com.android.launcher3.pageindicators.PageIndicatorDots;
import com.android.launcher3.views.ActivityContext;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * A RecyclerView with custom fast scroll support for the all apps view.
 */
public class AllAppsRecyclerView extends FastScrollRecyclerView {
    protected static final String TAG = "AllAppsRecyclerView";
    private static final boolean DEBUG = false;
    private static final boolean DEBUG_LATENCY = Utilities.isPropertyEnabled(SEARCH_LOGGING);
    private static final float PAGE_FLING_VELOCITY_DP_PER_SECOND = 900f;
    private Consumer<View> mChildAttachedConsumer;

    protected final int mNumAppsPerRow;
    private final AllAppsFastScrollHelper mFastScrollHelper;
    private int mCumulativeVerticalScroll;
    private ConstraintLayout mLetterList;
    private boolean mHorizontalPagingEnabled;
    private boolean mShowPageIndicator;
    private int mLastPageLayoutWidth = -1;
    private int mLastPageLayoutHeight = -1;
    private int mLastPageCellHeight = -1;
    private int mLastPageColumnCount = -1;
    private boolean mPageScrollListenerRegistered;
    private RecyclerView.Adapter<?> mObservedPageAdapter;
    private PageIndicatorDots mPageIndicator;
    private SpringAnimation mPageSnapAnimation;
    private int mLastPageCount = -1;
    private long mLastHorizontalScrollTime;
    private float mLastHorizontalScrollVelocity;
    private boolean mPageIndicatorUpdateScheduled;
    private final Runnable mPageIndicatorUpdateRunnable = () -> {
        mPageIndicatorUpdateScheduled = false;
        updatePageIndicator();
    };
    private final AdapterDataObserver mPageAdapterObserver = new AdapterDataObserver() {
        @Override
        public void onChanged() {
            schedulePageIndicatorUpdate();
        }

        @Override
        public void onItemRangeChanged(int positionStart, int itemCount) {
            schedulePageIndicatorUpdate();
        }

        @Override
        public void onItemRangeChanged(int positionStart, int itemCount, Object payload) {
            schedulePageIndicatorUpdate();
        }

        @Override
        public void onItemRangeInserted(int positionStart, int itemCount) {
            schedulePageIndicatorUpdate();
        }

        @Override
        public void onItemRangeRemoved(int positionStart, int itemCount) {
            schedulePageIndicatorUpdate();
        }

        @Override
        public void onItemRangeMoved(int fromPosition, int toPosition, int itemCount) {
            schedulePageIndicatorUpdate();
        }
    };

    public AlphabeticalAppsList<?> mApps;

    public AllAppsRecyclerView(Context context) {
        this(context, null);
    }

    public AllAppsRecyclerView(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public AllAppsRecyclerView(Context context, AttributeSet attrs, int defStyleAttr) {
        this(context, attrs, defStyleAttr, 0);
    }

    public AllAppsRecyclerView(Context context, AttributeSet attrs, int defStyleAttr,
            int defStyleRes) {
        super(context, attrs, defStyleAttr);
        mNumAppsPerRow = LauncherAppState.getIDP(context).numColumns;
        mFastScrollHelper = new AllAppsFastScrollHelper(this);
    }

    /**
     * Sets the list of apps in this view, used to determine the fastscroll position.
     */
    public void setApps(AlphabeticalAppsList<?> apps) {
        mApps = apps;
    }

    public AlphabeticalAppsList<?> getApps() {
        return mApps;
    }

    protected void updatePoolSize() {
        updatePoolSize(false);
    }

    void updatePoolSize(boolean hasWorkProfile) {
        DeviceProfile grid = ActivityContext.lookupContext(getContext()).getDeviceProfile();
        RecyclerView.RecycledViewPool pool = getRecycledViewPool();
        pool.setMaxRecycledViews(AllAppsGridAdapter.VIEW_TYPE_EMPTY_SEARCH, 1);
        pool.setMaxRecycledViews(AllAppsGridAdapter.VIEW_TYPE_ALL_APPS_DIVIDER, 1);

        // By default the max num of pool size for app icons is num of app icons in one page of
        // all apps.
        int maxPoolSizeForAppIcons = grid.getMaxAllAppsRowCount()
                * grid.numShownAllAppsColumns;
        // If we set all apps' hidden visibility to GONE and enable pre-inflation, we want to
        // preinflate one page of all apps icons plus [PREINFLATE_ICONS_ROW_COUNT] rows +
        // [EXTRA_ICONS_COUNT]. Thus we need to bump the max pool size of app icons accordingly.
        maxPoolSizeForAppIcons +=
                PREINFLATE_ICONS_ROW_COUNT * grid.numShownAllAppsColumns + EXTRA_ICONS_COUNT;
        if (hasWorkProfile) {
            maxPoolSizeForAppIcons *= 2;
        }
        pool.setMaxRecycledViews(
                AllAppsGridAdapter.VIEW_TYPE_ICON, maxPoolSizeForAppIcons);
    }

    @Override
    public void onDraw(Canvas c) {
        if (DEBUG) {
            Log.d(TAG, "onDraw at = " + System.currentTimeMillis());
        }
        if (DEBUG_LATENCY) {
            Log.d(SEARCH_LOGGING,  getClass().getSimpleName() + " onDraw; time stamp = "
                    + System.currentTimeMillis());
        }
        super.onDraw(c);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        updatePoolSize();
        if (mHorizontalPagingEnabled) {
            updateHorizontalPageLayout();
            schedulePageIndicatorUpdate();
        }
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        if (mHorizontalPagingEnabled && updateHorizontalPageLayout()) {
            schedulePageIndicatorUpdate();
        }
    }

    private boolean updateHorizontalPageLayout() {
        if (getWidth() == 0 || getHeight() == 0
                || !(getAdapter() instanceof AllAppsGridAdapter)) {
            return false;
        }
        DeviceProfile profile = ActivityContext.lookupContext(getContext()).getDeviceProfile();
        int cellHeight = profile.getAllAppsProfile().getCellHeightPx();
        int availableHeight = getHeight() - getPaddingTop() - getPaddingBottom();
        int availableWidth = getWidth() - getPaddingLeft() - getPaddingRight();
        int columns = ((AllAppsGridAdapter<?>) getAdapter()).getDrawerColumnCount();
        if (availableWidth == mLastPageLayoutWidth
                && availableHeight == mLastPageLayoutHeight
                && cellHeight == mLastPageCellHeight
                && columns == mLastPageColumnCount) {
            return false;
        }
        mLastPageLayoutWidth = availableWidth;
        mLastPageLayoutHeight = availableHeight;
        mLastPageCellHeight = cellHeight;
        mLastPageColumnCount = columns;

        int rows = Math.max(2, availableHeight / Math.max(1, cellHeight));
        ((AllAppsGridAdapter<?>) getAdapter()).setHorizontalPageRows(rows);

        int cellWidth = Math.max(1, availableWidth / columns);
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            RecyclerView.ViewHolder holder = getChildViewHolder(child);
            int viewType = holder.getItemViewType();
            if (!AllAppsGridAdapter.isIconViewType(viewType)
                    && viewType != AllAppsGridAdapter.VIEW_TYPE_FOLDER) {
                continue;
            }
            ViewGroup.LayoutParams layoutParams = child.getLayoutParams();
            if (layoutParams.width != cellWidth) {
                layoutParams.width = cellWidth;
                child.requestLayout();
            }
        }
        return true;
    }

    public void onSearchResultsChanged() {
        // Always scroll the view to the top so the user can see the changed results
        scrollToTop();
    }

    public void setHorizontalPagingEnabled(
            boolean enabled, PageIndicatorDots pageIndicator, boolean showPageIndicator) {
        mHorizontalPagingEnabled = enabled;
        mPageIndicator = pageIndicator;
        mShowPageIndicator = showPageIndicator;
        if (enabled) {
            if (!mPageScrollListenerRegistered) {
                addOnScrollListener(mPageScrollListener);
                mPageScrollListenerRegistered = true;
            }
            registerPageAdapterObserver();
            updateHorizontalPageLayout();
            updatePageIndicator();
        } else {
            if (mPageScrollListenerRegistered) {
                removeOnScrollListener(mPageScrollListener);
                mPageScrollListenerRegistered = false;
            }
            unregisterPageAdapterObserver();
            removeCallbacks(mPageIndicatorUpdateRunnable);
            mPageIndicatorUpdateScheduled = false;
            if (mPageSnapAnimation != null) {
                mPageSnapAnimation.cancel();
            }
            if (mPageIndicator != null) {
                mPageIndicator.setVisibility(View.GONE);
            }
        }
    }

    public void updatePageIndicator() {
        if (mPageIndicator == null) {
            return;
        }
        if (!mHorizontalPagingEnabled || !mShowPageIndicator || getWidth() == 0) {
            mPageIndicator.setVisibility(View.GONE);
            return;
        }
        int extent = computeHorizontalScrollExtent();
        int range = computeHorizontalScrollRange();
        int maxScroll = Math.max(0, range - extent);
        int pageCount = extent == 0 ? 0 : (range + extent - 1) / extent;
        int markerCount = Math.max(1, pageCount);
        if (markerCount != mLastPageCount) {
            mPageIndicator.setMarkersCount(markerCount);
            mLastPageCount = markerCount;
        }
        mPageIndicator.setScroll(computeHorizontalScrollOffset(), maxScroll);
        mPageIndicator.setVisibility(pageCount > 1 ? View.VISIBLE : View.GONE);
    }

    private final OnScrollListener mPageScrollListener = new OnScrollListener() {
        @Override
        public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
            if (mPageSnapAnimation == null || !mPageSnapAnimation.isRunning()) {
                long now = SystemClock.uptimeMillis();
                if (mLastHorizontalScrollTime > 0 && dx != 0) {
                    long elapsed = now - mLastHorizontalScrollTime;
                    if (elapsed > 0) {
                        float velocity = dx * 1000f / elapsed;
                        mLastHorizontalScrollVelocity =
                                0.65f * mLastHorizontalScrollVelocity + 0.35f * velocity;
                    }
                }
                mLastHorizontalScrollTime = now;
            }
            schedulePageIndicatorUpdate();
        }

        @Override
        public void onScrollStateChanged(@NonNull RecyclerView recyclerView, int newState) {
            if (newState == SCROLL_STATE_DRAGGING && mPageSnapAnimation != null) {
                mPageSnapAnimation.cancel();
            }
            if (newState == SCROLL_STATE_DRAGGING) {
                mLastHorizontalScrollVelocity = 0;
                mLastHorizontalScrollTime = SystemClock.uptimeMillis();
            } else if (newState == SCROLL_STATE_IDLE) {
                snapToPage();
            }
        }
    };

    private void schedulePageIndicatorUpdate() {
        if (mHorizontalPagingEnabled && mShowPageIndicator && mPageIndicator != null
                && !mPageIndicatorUpdateScheduled) {
            mPageIndicatorUpdateScheduled = true;
            postOnAnimation(mPageIndicatorUpdateRunnable);
        }
    }

    private void registerPageAdapterObserver() {
        RecyclerView.Adapter<?> adapter = getAdapter();
        if (!mHorizontalPagingEnabled || adapter == null || adapter == mObservedPageAdapter) {
            return;
        }
        unregisterPageAdapterObserver();
        adapter.registerAdapterDataObserver(mPageAdapterObserver);
        mObservedPageAdapter = adapter;
    }

    private void unregisterPageAdapterObserver() {
        if (mObservedPageAdapter != null) {
            mObservedPageAdapter.unregisterAdapterDataObserver(mPageAdapterObserver);
            mObservedPageAdapter = null;
        }
    }

    private void snapToPage() {
        int extent = getHorizontalPageExtent();
        int range = computeHorizontalScrollRange();
        int maxScroll = Math.max(0, range - extent);
        if (extent == 0 || maxScroll == 0) {
            updatePageIndicator();
            return;
        }
        float currentScroll = computeHorizontalScrollOffset();
        float pagePosition = currentScroll / extent;
        int targetPage = Math.round(pagePosition);
        float flingVelocityThreshold = PAGE_FLING_VELOCITY_DP_PER_SECOND
                * getResources().getDisplayMetrics().density;
        if (Math.abs(mLastHorizontalScrollVelocity) >= flingVelocityThreshold) {
            targetPage = mLastHorizontalScrollVelocity > 0
                    ? (int) Math.floor(pagePosition) + 1
                    : (int) Math.ceil(pagePosition) - 1;
        }
        float targetScroll = Math.min(maxScroll, Math.max(0, targetPage * extent));
        if (Math.abs(currentScroll - targetScroll) < 1f) {
            mLastHorizontalScrollVelocity = 0;
            updatePageIndicator();
            return;
        }
        if (mPageSnapAnimation != null) {
            mPageSnapAnimation.cancel();
        }
        FloatValueHolder scrollValue = new FloatValueHolder(currentScroll);
        int[] lastScroll = {Math.round(currentScroll)};
        mPageSnapAnimation = new SpringAnimation(scrollValue, targetScroll)
                .setSpring(new SpringForce(targetScroll)
                        .setStiffness(1200f)
                        .setDampingRatio(0.82f))
                .setStartVelocity(Math.max(-extent * 4f,
                        Math.min(extent * 4f, mLastHorizontalScrollVelocity)))
                .setMinValue(0)
                .setMaxValue(maxScroll)
                .setMinimumVisibleChange(1f)
                .addUpdateListener((animation, value, velocity) -> {
                    int nextScroll = Math.round(value);
                    scrollBy(nextScroll - lastScroll[0], 0);
                    lastScroll[0] = nextScroll;
                });
        mLastHorizontalScrollVelocity = 0;
        mPageSnapAnimation.start();
    }

    private int getHorizontalPageExtent() {
        return Math.max(1, getWidth() - getPaddingLeft() - getPaddingRight());
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        registerPageAdapterObserver();
        schedulePageIndicatorUpdate();
    }

    @Override
    protected void onDetachedFromWindow() {
        unregisterPageAdapterObserver();
        removeCallbacks(mPageIndicatorUpdateRunnable);
        mPageIndicatorUpdateScheduled = false;
        if (mPageSnapAnimation != null) {
            mPageSnapAnimation.cancel();
            mPageSnapAnimation = null;
        }
        super.onDetachedFromWindow();
    }

    @Override
    public void onScrollStateChanged(int state) {
        super.onScrollStateChanged(state);

        if (mHorizontalPagingEnabled) {
            if (state == SCROLL_STATE_DRAGGING) {
                requestFocus();
                ActivityContext.lookupContext(getContext()).hideKeyboard();
            }
            return;
        }

        StatsLogManager mgr = ActivityContext.lookupContext(getContext()).getStatsLogManager();
        switch (state) {
            case SCROLL_STATE_DRAGGING:
                mCumulativeVerticalScroll = 0;
                requestFocus();
                mgr.logger().sendToInteractionJankMonitor(
                        LAUNCHER_ALLAPPS_VERTICAL_SWIPE_BEGIN, this);
                ActivityContext.lookupContext(getContext()).hideKeyboard();
                break;
            case SCROLL_STATE_IDLE:
                mgr.logger().sendToInteractionJankMonitor(
                        LAUNCHER_ALLAPPS_VERTICAL_SWIPE_END, this);
                logCumulativeVerticalScroll();
                break;
        }
    }

    @Override
    public void onScrolled(int dx, int dy) {
        super.onScrolled(dx, dy);
        mCumulativeVerticalScroll += dy;
    }

    /**
     * Maps the touch (from 0..1) to the adapter position that should be visible.
     */
    @Override
    public CharSequence scrollToPositionAtProgress(float touchFraction) {
        int rowCount = mApps.getNumAppRows();
        if (rowCount == 0) {
            return "";
        }

        // Find the fastscroll section that maps to this touch fraction
        List<AlphabeticalAppsList.FastScrollSectionInfo> fastScrollSections =
                mApps.getFastScrollerSections();
        int count = fastScrollSections.size();
        if (count == 0) {
            return "";
        }
        int index = Utilities.boundToRange((int) (touchFraction * count), 0, count - 1);
        AlphabeticalAppsList.FastScrollSectionInfo section = fastScrollSections.get(index);
        mFastScrollHelper.smoothScrollToSection(section);
        return section.sectionName;
    }

    @Override
    public void onFastScrollCompleted() {
        super.onFastScrollCompleted();
        mFastScrollHelper.onFastScrollCompleted();
    }

    @Override
    protected boolean isPaddingOffsetRequired() {
        return true;
    }

    @Override
    protected int getTopPaddingOffset() {
        return -getPaddingTop();
    }

    /**
     * Updates the bounds for the scrollbar.
     */
    @Override
    public void onUpdateScrollbar(int dy) {
        if (mApps == null) {
            return;
        }
        List<AllAppsGridAdapter.AdapterItem> items = mApps.getAdapterItems();

        // Skip early if there are no items or we haven't been measured
        if (items.isEmpty() || mNumAppsPerRow == 0 || getChildCount() == 0) {
            mScrollbar.setThumbOffsetY(-1);
            return;
        }

        // Skip early if, there no child laid out in the container.
        int scrollY = computeVerticalScrollOffset();
        if (scrollY < 0) {
            mScrollbar.setThumbOffsetY(-1);
            return;
        }

        if (Flags.letterFastScroller() && !mScrollbar.isDraggingThumb()) {
            setLettersToScrollLayout(mApps.getFastScrollerSections());
        }
        // Only show the scrollbar if there is height to be scrolled
        int availableScrollBarHeight = getAvailableScrollBarHeight();
        int availableScrollHeight = getAvailableScrollHeight();
        if (availableScrollHeight <= 0) {
            mScrollbar.setThumbOffsetY(-1);
            return;
        }

        if (mScrollbar.isThumbDetached()) {
            if (!mScrollbar.isDraggingThumb()) {
                // Calculate the current scroll position, the scrollY of the recycler view accounts
                // for the view padding, while the scrollBarY is drawn right up to the background
                // padding (ignoring padding)
                int scrollBarY = (int)
                        (((float) scrollY / availableScrollHeight) * availableScrollBarHeight);

                int thumbScrollY = mScrollbar.getThumbOffsetY();
                int diffScrollY = scrollBarY - thumbScrollY;
                if (diffScrollY * dy > 0f) {
                    // User is scrolling in the same direction the thumb needs to catch up to the
                    // current scroll position.  We do this by mapping the difference in movement
                    // from the original scroll bar position to the difference in movement necessary
                    // in the detached thumb position to ensure that both speed towards the same
                    // position at either end of the list.
                    if (dy < 0) {
                        int offset = (int) ((dy * thumbScrollY) / (float) scrollBarY);
                        thumbScrollY += Math.max(offset, diffScrollY);
                    } else {
                        int offset = (int) ((dy * (availableScrollBarHeight - thumbScrollY)) /
                                (float) (availableScrollBarHeight - scrollBarY));
                        thumbScrollY += Math.min(offset, diffScrollY);
                    }
                    thumbScrollY = Math.max(0, Math.min(availableScrollBarHeight, thumbScrollY));
                    mScrollbar.setThumbOffsetY(thumbScrollY);
                    if (scrollBarY == thumbScrollY) {
                        mScrollbar.reattachThumbToScroll();
                    }
                } else {
                    // User is scrolling in an opposite direction to the direction that the thumb
                    // needs to catch up to the scroll position.  Do nothing except for updating
                    // the scroll bar x to match the thumb width.
                    mScrollbar.setThumbOffsetY(thumbScrollY);
                }
            }
        } else {
            synchronizeScrollBarThumbOffsetToViewScroll(scrollY, availableScrollHeight);
        }
    }

    /**
     * This will be called just before a new child is attached to the window. Passing in null will
     * remove the consumer.
     */
    protected void setChildAttachedConsumer(@Nullable Consumer<View> childAttachedConsumer) {
        mChildAttachedConsumer = childAttachedConsumer;
    }

    @Override
    public void onChildAttachedToWindow(@NonNull View child) {
        if (mChildAttachedConsumer != null) {
            mChildAttachedConsumer.accept(child);
        }
        super.onChildAttachedToWindow(child);
    }

    @Override
    public int getScrollBarTop() {
        return getResources().getDimensionPixelOffset(R.dimen.all_apps_header_top_padding);
    }

    @Override
    public int getScrollBarMarginBottom() {
        return getRootWindowInsets() == null ? 0
                : getRootWindowInsets().getSystemWindowInsetBottom();
    }

    @Override
    public boolean hasOverlappingRendering() {
        return false;
    }

    public void setLettersToScrollLayout(
            List<AlphabeticalAppsList.FastScrollSectionInfo> fastScrollSections) {
        if (fastScrollSections.isEmpty()) {
            return;
        }
        if (mLetterList != null) {
            mLetterList.removeAllViews();
        }
        Context context = getContext();
        ActivityAllAppsContainerView<?> allAppsContainerView =
                ActivityContext.lookupContext(context).getAppsView();
        mLetterList = allAppsContainerView.getFastScrollerLetterList();
        mLetterList.setPadding(0, getScrollBarTop(), 0, getScrollBarMarginBottom());
        List<LetterListTextView> textViews = new ArrayList<>();
        for (int i = 0; i < fastScrollSections.size(); i++) {
            AlphabeticalAppsList.FastScrollSectionInfo sectionInfo = fastScrollSections.get(i);
            LetterListTextView textView =
                    (LetterListTextView) LayoutInflater.from(context).inflate(
                            R.layout.fast_scroller_letter_list_text_view, mLetterList, false);
            int viewId = View.generateViewId();
            textView.apply(sectionInfo /* FastScrollSectionInfo */, viewId /* viewId */);
            sectionInfo.setId(viewId);
            if (i == fastScrollSections.size() - 1) {
                // The last section info is just a duplicate so that user can scroll to the bottom.
                textView.setVisibility(INVISIBLE);
            }
            textViews.add(textView);
            mLetterList.addView(textView);
        }
        // Need to add an extra textview to be aligned.
        LetterListTextView lastLetterListTextView = new LetterListTextView(context);
        int currentId = View.generateViewId();
        lastLetterListTextView.setId(currentId);
        lastLetterListTextView.setVisibility(INVISIBLE);
        textViews.add(lastLetterListTextView);
        mLetterList.addView(lastLetterListTextView);
        constraintTextViewsVertically(mLetterList, textViews);
        mLetterList.setVisibility(VISIBLE);
        // Set the alpha to 0 to avoid the letter list being shown when it shouldn't be.
        mLetterList.setAlpha(0);
    }

    private void constraintTextViewsVertically(ConstraintLayout constraintLayout,
            List<LetterListTextView> textViews) {
        ConstraintSet chain = new ConstraintSet();
        chain.clone(constraintLayout);
        for (int i = 0; i < textViews.size(); i++) {
            LetterListTextView currentView = textViews.get(i);
            if (i == 0) {
                chain.connect(currentView.getId(), ConstraintSet.TOP, ConstraintSet.PARENT_ID,
                        ConstraintSet.TOP);
            } else {
                chain.connect(currentView.getId(), ConstraintSet.TOP, textViews.get(i-1).getId(),
                        ConstraintSet.BOTTOM);
            }
            chain.connect(currentView.getId(), ConstraintSet.START, constraintLayout.getId(),
                    ConstraintSet.START);
            chain.connect(currentView.getId(), ConstraintSet.END, constraintLayout.getId(),
                    ConstraintSet.END);
        }
        int[] viewIds = textViews.stream().mapToInt(TextView::getId).toArray();
        float[] weights = new float[textViews.size()];
        Arrays.fill(weights,1); // fill with 1 for equal weights
        chain.createVerticalChain(constraintLayout.getId(), ConstraintSet.TOP,
                constraintLayout.getId(), ConstraintSet.BOTTOM, viewIds, weights,
                ConstraintSet.CHAIN_SPREAD);
        chain.applyTo(constraintLayout);
    }

    @Override
    public ConstraintLayout getLetterList() {
        return mLetterList;
    }

    private void logCumulativeVerticalScroll() {
        ActivityContext context = ActivityContext.lookupContext(getContext());
        StatsLogManager mgr = context.getStatsLogManager();
        ActivityAllAppsContainerView<?> appsView = context.getAppsView();
        ExtendedEditText editText = appsView.getSearchUiManager().getEditText();
        ContainerInfo containerInfo = ContainerInfo.newBuilder().setSearchResultContainer(
                SearchResultContainer
                        .newBuilder()
                        .setQueryLength((editText == null) ? -1 : editText.length())).build();
        if (mCumulativeVerticalScroll == 0) {
            // mCumulativeVerticalScroll == 0 when user comes back to original position, we
            // don't know the direction of scrolling.
            mgr.logger().withContainerInfo(containerInfo).log(
                    LAUNCHER_ALLAPPS_SCROLLED_UNKNOWN_DIRECTION);
            return;
        } else if (appsView.isSearching()) {
            // In search results page
            mgr.logger().withContainerInfo(containerInfo).log((mCumulativeVerticalScroll > 0)
                    ? LAUNCHER_ALLAPPS_SEARCH_SCROLLED_DOWN
                    : LAUNCHER_ALLAPPS_SEARCH_SCROLLED_UP);
            return;
        } else if (appsView.mViewPager != null) {
            int currentPage = appsView.mViewPager.getCurrentPage();
            if (currentPage == ActivityAllAppsContainerView.AdapterHolder.WORK) {
                // In work A-Z list
                mgr.logger().withContainerInfo(containerInfo).log((mCumulativeVerticalScroll > 0)
                        ? LAUNCHER_WORK_FAB_BUTTON_COLLAPSE
                        : LAUNCHER_WORK_FAB_BUTTON_EXTEND);
                return;
            }
        }
        // In personal A-Z list
        mgr.logger().withContainerInfo(containerInfo).log((mCumulativeVerticalScroll > 0)
                ? LAUNCHER_ALLAPPS_PERSONAL_SCROLLED_DOWN
                : LAUNCHER_ALLAPPS_PERSONAL_SCROLLED_UP);
    }
}
