package be.quivrmorphe.extension.quivr.favorites;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Lightweight Android View-tree decorator for Quivr's React Native MainActivity.
 * Finds rendered menu rows whose dish name is in {@link FavoriteDishPrefs} and applies
 * a theme-aware golden highlight via {@link View#setForeground(Drawable)} so it never
 * interferes with React Native's own CSSBackgroundDrawable.
 */
public final class InAppMenuHighlighter {
    private static final int TAG_HIGHLIGHT_MARKER = 0x51564648; // "QVFH"
    private static final long DEBOUNCE_MS = 70L;

    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());
    private static final Set<ActivityBinding> ACTIVE_BINDINGS = new HashSet<>();

    private InAppMenuHighlighter() {
    }

    public static void attach(Activity activity) {
        if (activity == null || !FavoriteDishPrefs.isPatchEnabled(activity)) {
            return;
        }
        synchronized (ACTIVE_BINDINGS) {
            for (ActivityBinding b : ACTIVE_BINDINGS) {
                if (b.activityRef.get() == activity) {
                    b.schedulePass();
                    return;
                }
            }
            ActivityBinding binding = new ActivityBinding(activity);
            ACTIVE_BINDINGS.add(binding);
            binding.start();
        }
    }

    public static void detach(Activity activity) {
        if (activity == null) {
            return;
        }
        synchronized (ACTIVE_BINDINGS) {
            Iterator<ActivityBinding> it = ACTIVE_BINDINGS.iterator();
            while (it.hasNext()) {
                ActivityBinding b = it.next();
                Activity a = b.activityRef.get();
                if (a == null || a == activity) {
                    b.stop();
                    it.remove();
                }
            }
        }
    }

    public static void requestRefreshAll() {
        MAIN_HANDLER.post(new Runnable() {
            @Override
            public void run() {
                synchronized (ACTIVE_BINDINGS) {
                    Iterator<ActivityBinding> it = ACTIVE_BINDINGS.iterator();
                    while (it.hasNext()) {
                        ActivityBinding b = it.next();
                        if (b.activityRef.get() == null) {
                            b.stop();
                            it.remove();
                        } else {
                            b.schedulePass();
                        }
                    }
                }
            }
        });
    }

    private static final class ActivityBinding {
        final WeakReference<Activity> activityRef;
        private final Set<View> highlightedViews =
                Collections.newSetFromMap(new WeakHashMap<View, Boolean>());
        private boolean scheduled = false;

        private final Runnable scanRunnable = new Runnable() {
            @Override
            public void run() {
                scheduled = false;
                runScan();
            }
        };

        private final ViewTreeObserver.OnGlobalLayoutListener layoutListener =
                new ViewTreeObserver.OnGlobalLayoutListener() {
                    @Override
                    public void onGlobalLayout() {
                        schedulePass();
                    }
                };

        private final ViewTreeObserver.OnScrollChangedListener scrollListener =
                new ViewTreeObserver.OnScrollChangedListener() {
                    @Override
                    public void onScrollChanged() {
                        schedulePass();
                    }
                };

        ActivityBinding(Activity activity) {
            this.activityRef = new WeakReference<>(activity);
        }

        void start() {
            Activity activity = activityRef.get();
            if (activity == null || activity.getWindow() == null) {
                return;
            }
            View decor = activity.getWindow().getDecorView();
            if (decor != null && decor.getViewTreeObserver().isAlive()) {
                decor.getViewTreeObserver().addOnGlobalLayoutListener(layoutListener);
                decor.getViewTreeObserver().addOnScrollChangedListener(scrollListener);
            }
            schedulePass();
        }

        void stop() {
            MAIN_HANDLER.removeCallbacks(scanRunnable);
            scheduled = false;
            Activity activity = activityRef.get();
            if (activity != null && activity.getWindow() != null) {
                View decor = activity.getWindow().getDecorView();
                if (decor != null && decor.getViewTreeObserver().isAlive()) {
                    decor.getViewTreeObserver().removeOnGlobalLayoutListener(layoutListener);
                    decor.getViewTreeObserver().removeOnScrollChangedListener(scrollListener);
                }
            }
            clearAllHighlights();
        }

        void schedulePass() {
            if (scheduled) {
                return;
            }
            scheduled = true;
            MAIN_HANDLER.postDelayed(scanRunnable, DEBOUNCE_MS);
        }

        private void clearAllHighlights() {
            for (View v : highlightedViews) {
                if (v != null && Boolean.TRUE.equals(v.getTag(TAG_HIGHLIGHT_MARKER))) {
                    v.setForeground(null);
                    v.setTag(TAG_HIGHLIGHT_MARKER, null);
                }
            }
            highlightedViews.clear();
        }

        private void runScan() {
            Activity activity = activityRef.get();
            if (activity == null || activity.isFinishing() || activity.isDestroyed() || activity.getWindow() == null) {
                return;
            }
            View root = activity.findViewById(android.R.id.content);
            if (!(root instanceof ViewGroup)) {
                return;
            }

            Set<String> favKeys = FavoriteDishPrefs.getFavoriteDishKeys(activity);
            if (favKeys.isEmpty()) {
                if (!highlightedViews.isEmpty()) {
                    clearAllHighlights();
                }
                return;
            }

            float density = activity.getResources().getDisplayMetrics().density;
            int minRowHeightPx = Math.round(28f * density);
            int maxRowHeightPx = Math.round(180f * density);
            int minRowWidthPx = Math.max(Math.round(180f * density), (int) (root.getWidth() * 0.50f));
            boolean isDark = (activity.getResources().getConfiguration().uiMode
                    & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;

            Set<View> matchedRows = new HashSet<>();
            findFavoriteDishRows((ViewGroup) root, favKeys, minRowHeightPx, maxRowHeightPx, minRowWidthPx, matchedRows);

            // Clear stale highlights on recycled or un-favorited views.
            Iterator<View> it = highlightedViews.iterator();
            while (it.hasNext()) {
                View prev = it.next();
                if (prev == null) {
                    it.remove();
                    continue;
                }
                if (!matchedRows.contains(prev)) {
                    if (Boolean.TRUE.equals(prev.getTag(TAG_HIGHLIGHT_MARKER))) {
                        prev.setForeground(null);
                        prev.setTag(TAG_HIGHLIGHT_MARKER, null);
                    }
                    it.remove();
                }
            }

            // Apply highlight to newly matched dish rows.
            for (View row : matchedRows) {
                if (!Boolean.TRUE.equals(row.getTag(TAG_HIGHLIGHT_MARKER))) {
                    row.setForeground(createHighlightDrawable(activity, density, isDark));
                    row.setTag(TAG_HIGHLIGHT_MARKER, Boolean.TRUE);
                    highlightedViews.add(row);
                }
            }
        }

        private static void findFavoriteDishRows(
                ViewGroup group,
                Set<String> favKeys,
                int minRowHeightPx,
                int maxRowHeightPx,
                int minRowWidthPx,
                Set<View> outRows
        ) {
            int childCount = group.getChildCount();
            for (int i = 0; i < childCount; i++) {
                View child = group.getChildAt(i);
                if (child == null || child.getVisibility() != View.VISIBLE) {
                    continue;
                }
                if (child instanceof TextView) {
                    CharSequence cs = ((TextView) child).getText();
                    if (cs != null && cs.length() >= 2 && cs.length() <= 140) {
                        String norm = FavoriteDishPrefs.normalizeDishName(cs.toString());
                        if (favKeys.contains(norm)) {
                            View row = findEnclosingDishRow(child, minRowHeightPx, maxRowHeightPx, minRowWidthPx);
                            if (row != null) {
                                outRows.add(row);
                            }
                        }
                    }
                } else if (child instanceof ViewGroup) {
                    findFavoriteDishRows((ViewGroup) child, favKeys, minRowHeightPx, maxRowHeightPx, minRowWidthPx, outRows);
                }
            }
        }

        /**
         * Walks up 1..4 levels from a matching dish-name TextView to locate the compact
         * DishesSingleDayRow container (avoiding modal headers or full-screen wrappers).
         */
        private static View findEnclosingDishRow(
                View textView,
                int minRowHeightPx,
                int maxRowHeightPx,
                int minRowWidthPx
        ) {
            View bestFallback = null;
            ViewParent parent = textView.getParent();
            for (int depth = 0; depth < 4 && parent instanceof ViewGroup; depth++) {
                ViewGroup vg = (ViewGroup) parent;
                int h = vg.getHeight();
                int w = vg.getWidth();
                if (h >= minRowHeightPx && h <= maxRowHeightPx && w >= minRowWidthPx) {
                    if (vg.isClickable()) {
                        return vg;
                    }
                    if (containsPriceText(vg)) {
                        bestFallback = vg;
                    }
                }
                parent = vg.getParent();
            }
            return bestFallback;
        }

        private static boolean containsPriceText(ViewGroup vg) {
            int count = vg.getChildCount();
            for (int i = 0; i < count; i++) {
                View c = vg.getChildAt(i);
                if (c instanceof TextView) {
                    CharSequence t = ((TextView) c).getText();
                    if (t != null && t.toString().contains("€")) {
                        return true;
                    }
                } else if (c instanceof ViewGroup) {
                    if (containsPriceText((ViewGroup) c)) {
                        return true;
                    }
                }
            }
            return false;
        }

        private static Drawable createHighlightDrawable(Context context, float density, boolean isDark) {
            int fillColor = isDark ? 0x2EFFC107 : 0x22FFB300;
            int strokeColor = isDark ? 0xB8FFD54F : 0xCCE6A100;
            int accentColor = isDark ? 0xFFFFD54F : 0xFFE6A100;

            float radiusPx = 10f * density;
            int strokeWidthPx = Math.max(1, Math.round(1.5f * density));

            GradientDrawable cardWash = new GradientDrawable();
            cardWash.setShape(GradientDrawable.RECTANGLE);
            cardWash.setCornerRadius(radiusPx);
            cardWash.setColor(fillColor);
            cardWash.setStroke(strokeWidthPx, strokeColor);

            GradientDrawable leftStripe = new GradientDrawable();
            leftStripe.setShape(GradientDrawable.RECTANGLE);
            leftStripe.setColor(accentColor);
            leftStripe.setCornerRadii(new float[]{
                    radiusPx, radiusPx,
                    0f, 0f,
                    0f, 0f,
                    radiusPx, radiusPx
            });

            LayerDrawable layers = new LayerDrawable(new Drawable[]{cardWash, leftStripe});
            int stripeWidthPx = Math.max(3, Math.round(4f * density));
            // Restrict the left stripe to the leading edge (API 23+ supports setLayerWidth/Gravity).
            layers.setLayerWidth(1, stripeWidthPx);
            layers.setLayerGravity(1, android.view.Gravity.START | android.view.Gravity.FILL_VERTICAL);
            return layers;
        }
    }
}
