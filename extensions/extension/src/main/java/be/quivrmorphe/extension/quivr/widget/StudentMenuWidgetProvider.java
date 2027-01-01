package be.quivrmorphe.extension.quivr.widget;

import android.annotation.TargetApi;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.view.View;
import android.widget.RemoteViews;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import be.quivrmorphe.extension.quivr.favorites.FavoriteDishNotifier;
import be.quivrmorphe.extension.quivr.favorites.FavoriteDishPrefs;
import be.quivrmorphe.extension.quivr.favorites.InAppMenuHighlighter;

/**
 * Android homescreen AppWidgetProvider displaying the daily student restaurant menu from Quivr.
 */
public class StudentMenuWidgetProvider extends AppWidgetProvider {
    public static final String ACTION_REFRESH = "be.quivrmorphe.quivr.ACTION_WIDGET_REFRESH";
    public static final String ACTION_PREV_DAY = "be.quivrmorphe.quivr.ACTION_WIDGET_PREV_DAY";
    public static final String ACTION_NEXT_DAY = "be.quivrmorphe.quivr.ACTION_WIDGET_NEXT_DAY";
    public static final String ACTION_TODAY = "be.quivrmorphe.quivr.ACTION_WIDGET_TODAY";
    public static final String ACTION_ITEM_CLICK = "be.quivrmorphe.quivr.ACTION_WIDGET_ITEM_CLICK";

    public static final String EXTRA_ITEM_ACTION = "quivr_item_action";
    public static final String ITEM_ACTION_TOGGLE_FAV = "toggle_fav";
    public static final String ITEM_ACTION_OPEN_APP = "open_app";
    public static final String EXTRA_DISH_NAME = "quivr_dish_name";
    public static final String EXTRA_DISH_ID = "quivr_dish_id";

    private static final int MAX_INLINE_COLLECTION_ITEMS = 60;
    private static final ExecutorService EXECUTOR = Executors.newCachedThreadPool();

    @Override
    public void onUpdate(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds) {
        if (appWidgetIds == null || appWidgetIds.length == 0) {
            return;
        }
        // Render cached state immediately for crisp UX, then refresh from Quivr GraphQL.
        for (int widgetId : appWidgetIds) {
            renderWidget(context, appWidgetManager, widgetId, null);
        }
        fetchAndUpdateAsync(context, appWidgetIds);
    }

    @Override
    public void onDeleted(Context context, int[] appWidgetIds) {
        if (appWidgetIds == null) {
            return;
        }
        for (int widgetId : appWidgetIds) {
            WidgetPrefs.deleteWidgetConfig(context, widgetId);
        }
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        super.onReceive(context, intent);
        if (intent == null || intent.getAction() == null) {
            return;
        }
        String action = intent.getAction();
        int appWidgetId = intent.getIntExtra(
                AppWidgetManager.EXTRA_APPWIDGET_ID,
                AppWidgetManager.INVALID_APPWIDGET_ID
        );
        AppWidgetManager manager = AppWidgetManager.getInstance(context);

        if (ACTION_PREV_DAY.equals(action) && appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            WidgetPrefs.adjustWidgetDayOffset(context, appWidgetId, -1);
            renderWidget(context, manager, appWidgetId, null);
            notifyLegacyListChanged(context, manager, appWidgetId);
        } else if (ACTION_NEXT_DAY.equals(action) && appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            WidgetPrefs.adjustWidgetDayOffset(context, appWidgetId, 1);
            renderWidget(context, manager, appWidgetId, null);
            notifyLegacyListChanged(context, manager, appWidgetId);
        } else if (ACTION_TODAY.equals(action) && appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            WidgetPrefs.resetWidgetDayOffset(context, appWidgetId);
            renderWidget(context, manager, appWidgetId, null);
            notifyLegacyListChanged(context, manager, appWidgetId);
        } else if (ACTION_ITEM_CLICK.equals(action)) {
            String itemAction = intent.getStringExtra(EXTRA_ITEM_ACTION);
            if (ITEM_ACTION_TOGGLE_FAV.equals(itemAction) && FavoriteDishPrefs.isPatchEnabled(context)) {
                String dishName = intent.getStringExtra(EXTRA_DISH_NAME);
                if (dishName != null && !dishName.trim().isEmpty()) {
                    FavoriteDishPrefs.toggleFavorite(context, dishName);
                    refreshAllWidgetsFromCache(context);
                    InAppMenuHighlighter.requestRefreshAll();
                }
            } else {
                launchQuivrApp(context);
            }
        } else if (ACTION_REFRESH.equals(action)) {
            int[] ids = appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID
                    ? new int[]{appWidgetId}
                    : getAllWidgetIds(context);
            if (ids.length > 0) {
                String loading = WidgetResources.getString(context, "quivr_menu_widget_loading", "Refreshing menu…");
                for (int id : ids) {
                    renderWidget(context, manager, id, loading);
                }
                fetchAndUpdateAsync(context, ids);
            }
        }
    }

    public static void refreshAllWidgetsFromCache(Context context) {
        if (context == null) {
            return;
        }
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        int[] ids = getAllWidgetIds(context);
        for (int id : ids) {
            renderWidget(context, manager, id, null);
            notifyLegacyListChanged(context, manager, id);
        }
    }

    public static void updateSingleWidgetWithFreshFetch(final Context context, final int appWidgetId) {
        final Context appCtx = context.getApplicationContext();
        final AppWidgetManager manager = AppWidgetManager.getInstance(appCtx);
        renderWidget(appCtx, manager, appWidgetId, null);
        notifyLegacyListChanged(appCtx, manager, appWidgetId);

        EXECUTOR.execute(new Runnable() {
            @Override
            public void run() {
                fetchOneWidget(appCtx, manager, appWidgetId);
            }
        });
    }

    private void fetchAndUpdateAsync(final Context context, final int[] appWidgetIds) {
        final Context appCtx = context.getApplicationContext();
        final PendingResult pendingResult = goAsync();
        EXECUTOR.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    AppWidgetManager manager = AppWidgetManager.getInstance(appCtx);
                    for (int widgetId : appWidgetIds) {
                        fetchOneWidget(appCtx, manager, widgetId);
                    }
                } finally {
                    if (pendingResult != null) {
                        pendingResult.finish();
                    }
                }
            }
        });
    }

    private static void fetchOneWidget(Context context, AppWidgetManager manager, int appWidgetId) {
        String restaurantId = WidgetPrefs.getWidgetRestaurantId(context, appWidgetId);
        if (restaurantId.isEmpty()) {
            renderWidget(context, manager, appWidgetId, null);
            return;
        }
        QuivrGraphQLClient.FetchResult<MenuModels.RestaurantMenu> result =
                QuivrGraphQLClient.fetchRestaurantMenu(context, restaurantId);
        if (result.data != null) {
            if (FavoriteDishPrefs.isPatchEnabled(context)) {
                for (MenuModels.DishItem d : result.data.dishes) {
                    FavoriteDishPrefs.syncServerFavorite(context, d.name, d.favorite);
                }
                FavoriteDishNotifier.checkAndNotifyFromMenu(context, result.data, false);
            }
            renderWidget(context, manager, appWidgetId, null);
            notifyLegacyListChanged(context, manager, appWidgetId);
        } else {
            String statusMsg = null;
            MenuModels.RestaurantMenu cached = WidgetPrefs.getCachedRestaurantMenu(context, restaurantId);
            if (cached == null) {
                statusMsg = result.authRequired
                        ? WidgetResources.getString(context, "quivr_menu_widget_sign_in_prompt", "Open Quivr to sign in and sync your menu.")
                        : WidgetResources.getString(context, "quivr_menu_widget_error", "Could not load menu. Tap refresh.");
            }
            renderWidget(context, manager, appWidgetId, statusMsg);
        }
    }

    public static void renderWidget(
            Context context,
            AppWidgetManager manager,
            int appWidgetId,
            String statusOverride
    ) {
        int layoutId = WidgetResources.layout(context, "quivr_menu_widget");
        if (layoutId == 0) {
            return;
        }
        RemoteViews views = new RemoteViews(context.getPackageName(), layoutId);

        String restaurantId = WidgetPrefs.getWidgetRestaurantId(context, appWidgetId);
        String restaurantName = WidgetPrefs.getWidgetRestaurantName(context, appWidgetId);
        int dayOffset = WidgetPrefs.getWidgetDayOffset(context, appWidgetId);
        Calendar selectedCal = Calendar.getInstance();
        selectedCal.add(Calendar.DAY_OF_YEAR, dayOffset);
        String isoDate = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(selectedCal.getTime());

        MenuModels.RestaurantMenu cachedMenu = WidgetPrefs.getCachedRestaurantMenu(context, restaurantId);
        if ((restaurantName == null || restaurantName.isEmpty()) && cachedMenu != null && !cachedMenu.info.name.isEmpty()) {
            restaurantName = cachedMenu.info.name;
        }
        if (restaurantName == null || restaurantName.isEmpty()) {
            restaurantName = WidgetResources.getString(context, "quivr_menu_widget_label", "Student Menu");
        }

        int titleId = WidgetResources.id(context, "quivr_widget_title");
        int subtitleId = WidgetResources.id(context, "quivr_widget_subtitle");
        int dateId = WidgetResources.id(context, "quivr_widget_date");
        int prevId = WidgetResources.id(context, "quivr_widget_prev_day");
        int nextId = WidgetResources.id(context, "quivr_widget_next_day");
        int refreshId = WidgetResources.id(context, "quivr_widget_refresh");
        int settingsId = WidgetResources.id(context, "quivr_widget_settings");
        int listId = WidgetResources.id(context, "quivr_widget_list");
        int emptyId = WidgetResources.id(context, "quivr_widget_empty");
        int headerId = WidgetResources.id(context, "quivr_widget_header");

        views.setTextViewText(titleId, restaurantName);
        views.setTextViewText(dateId, formatDayLabel(context, selectedCal, dayOffset));

        // Opening hours subtitle — hide cleanly when the restaurant does not publish hours.
        String hours = "";
        if (cachedMenu != null) {
            hours = cachedMenu.info.getOpeningHoursForDate(isoDate);
        }
        if (hours.isEmpty() && !restaurantId.isEmpty()) {
            for (MenuModels.RestaurantInfo info : WidgetPrefs.getCachedRestaurants(context)) {
                if (restaurantId.equals(info.id)) {
                    hours = info.getOpeningHoursForDate(isoDate);
                    break;
                }
            }
        }
        if (!hours.isEmpty()) {
            views.setTextViewText(subtitleId, hours);
            views.setViewVisibility(subtitleId, View.VISIBLE);
        } else {
            views.setViewVisibility(subtitleId, View.GONE);
        }

        // Build rows for the selected day
        String dailyHeader = WidgetResources.getString(context, "quivr_menu_widget_section_daily", "Daily menu");
        String fixedHeader = WidgetResources.getString(context, "quivr_menu_widget_section_fixed", "Fixed menu");
        boolean favoritesEnabled = FavoriteDishPrefs.isPatchEnabled(context);
        Set<String> favKeys = favoritesEnabled ? FavoriteDishPrefs.getFavoriteDishKeys(context) : null;
        String favHeader = favoritesEnabled
                ? WidgetResources.getString(context, "quivr_menu_widget_section_favorites", "★ Favorites")
                : null;
        List<MenuModels.WidgetRow> dayRows = cachedMenu != null
                ? MenuModels.buildRowsForDay(
                cachedMenu,
                isoDate,
                WidgetPrefs.getWidgetShowFixed(context, appWidgetId),
                WidgetPrefs.getWidgetVeggieFirst(context, appWidgetId),
                dailyHeader,
                fixedHeader,
                favKeys,
                favHeader
        )
                : Collections.<MenuModels.WidgetRow>emptyList();

        // Empty state message
        String emptyMessage;
        if (statusOverride != null && !statusOverride.isEmpty()) {
            emptyMessage = statusOverride;
        } else if (restaurantId.isEmpty()) {
            emptyMessage = WidgetResources.getString(
                    context,
                    "quivr_menu_widget_tap_configure",
                    "Tap the gear icon to choose a restaurant."
            );
        } else if (!WidgetPrefs.hasCredentials(context) && cachedMenu == null) {
            emptyMessage = WidgetResources.getString(
                    context,
                    "quivr_menu_widget_sign_in_prompt",
                    "Open Quivr to sign in and sync your menu."
            );
        } else if (cachedMenu == null) {
            emptyMessage = WidgetResources.getString(context, "quivr_menu_widget_loading", "Loading menu…");
        } else if (dayRows.isEmpty()) {
            emptyMessage = WidgetResources.getString(context, "quivr_menu_widget_no_dishes", "No menu available for this day.");
        } else {
            emptyMessage = "";
        }
        views.setTextViewText(emptyId, emptyMessage);

        // Bind scrollable ListView adapter:
        // On Android 12+ (API 31+), push RemoteCollectionItems directly for instant, reliable
        // rendering without RemoteViewsService IPC binding issues.
        if (Build.VERSION.SDK_INT >= 31) {
            Api31CollectionBinder.bind(context, views, listId, dayRows);
        } else {
            Intent serviceIntent = new Intent(context, StudentMenuRemoteViewsService.class);
            serviceIntent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId);
            serviceIntent.setData(Uri.parse(serviceIntent.toUri(Intent.URI_INTENT_SCHEME)));
            views.setRemoteAdapter(listId, serviceIntent);
        }
        views.setEmptyView(listId, emptyId);

        // Wire click handlers
        PendingIntent launchAppPi = createLaunchAppPendingIntent(context, appWidgetId);
        views.setOnClickPendingIntent(headerId, launchAppPi);
        views.setOnClickPendingIntent(emptyId, launchAppPi);
        if (favoritesEnabled) {
            views.setPendingIntentTemplate(listId, createItemActionTemplatePendingIntent(context, appWidgetId));
        } else {
            views.setPendingIntentTemplate(listId, launchAppPi);
        }

        views.setOnClickPendingIntent(prevId, createActionPendingIntent(context, appWidgetId, ACTION_PREV_DAY, 1));
        views.setOnClickPendingIntent(nextId, createActionPendingIntent(context, appWidgetId, ACTION_NEXT_DAY, 2));
        views.setOnClickPendingIntent(dateId, createActionPendingIntent(context, appWidgetId, ACTION_TODAY, 3));
        views.setOnClickPendingIntent(refreshId, createActionPendingIntent(context, appWidgetId, ACTION_REFRESH, 4));
        views.setOnClickPendingIntent(settingsId, createConfigPendingIntent(context, appWidgetId));

        manager.updateAppWidget(appWidgetId, views);
    }

    @TargetApi(31)
    private static final class Api31CollectionBinder {
        static void bind(
                Context context,
                RemoteViews views,
                int listId,
                List<MenuModels.WidgetRow> dayRows
        ) {
            RemoteViews.RemoteCollectionItems.Builder builder =
                    new RemoteViews.RemoteCollectionItems.Builder()
                            .setHasStableIds(true)
                            .setViewTypeCount(2);

            int count = Math.min(dayRows.size(), MAX_INLINE_COLLECTION_ITEMS);
            for (int i = 0; i < count; i++) {
                MenuModels.WidgetRow row = dayRows.get(i);
                builder.addItem(
                        StudentMenuRemoteViewsService.getRowStableId(row, i),
                        StudentMenuRemoteViewsService.buildRowRemoteView(context, row)
                );
            }
            views.setRemoteAdapter(listId, builder.build());
        }
    }

    private static void notifyLegacyListChanged(Context context, AppWidgetManager manager, int appWidgetId) {
        if (Build.VERSION.SDK_INT >= 31) {
            return;
        }
        int listId = WidgetResources.id(context, "quivr_widget_list");
        if (listId != 0) {
            manager.notifyAppWidgetViewDataChanged(appWidgetId, listId);
        }
    }

    private static int[] getAllWidgetIds(Context context) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        ComponentName component = new ComponentName(context, StudentMenuWidgetProvider.class);
        int[] ids = manager.getAppWidgetIds(component);
        return ids != null ? ids : new int[0];
    }

    private static PendingIntent createActionPendingIntent(
            Context context,
            int appWidgetId,
            String action,
            int codeOffset
    ) {
        Intent intent = new Intent(context, StudentMenuWidgetProvider.class);
        intent.setAction(action);
        intent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId);
        intent.setData(Uri.parse("quivrwidget://" + action + "/" + appWidgetId));
        return PendingIntent.getBroadcast(
                context,
                appWidgetId * 16 + codeOffset,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
    }

    private static PendingIntent createConfigPendingIntent(Context context, int appWidgetId) {
        Intent intent = new Intent(context, StudentMenuWidgetConfigActivity.class);
        intent.setAction(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE);
        intent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId);
        intent.setData(Uri.parse("quivrwidget://config/" + appWidgetId));
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(
                context,
                appWidgetId * 16 + 5,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
    }

    private static PendingIntent createItemActionTemplatePendingIntent(Context context, int appWidgetId) {
        Intent intent = new Intent(context, StudentMenuWidgetProvider.class);
        intent.setAction(ACTION_ITEM_CLICK);
        intent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 31) {
            flags |= PendingIntent.FLAG_MUTABLE;
        }
        return PendingIntent.getBroadcast(
                context,
                appWidgetId * 16 + 7,
                intent,
                flags
        );
    }

    private static void launchQuivrApp(Context context) {
        Intent intent = context.getPackageManager().getLaunchIntentForPackage(context.getPackageName());
        if (intent == null) {
            intent = new Intent();
            intent.setClassName(context.getPackageName(), "be.kulapp.mobile.MainActivity");
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        try {
            context.startActivity(intent);
        } catch (Throwable ignored) {
        }
    }

    private static PendingIntent createLaunchAppPendingIntent(Context context, int appWidgetId) {
        Intent intent = context.getPackageManager().getLaunchIntentForPackage(context.getPackageName());
        if (intent == null) {
            intent = new Intent();
            intent.setClassName(context.getPackageName(), "be.kulapp.mobile.MainActivity");
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(
                context,
                appWidgetId * 16 + 6,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
    }

    private static String formatDayLabel(Context context, Calendar cal, int dayOffset) {
        SimpleDateFormat shortFmt = new SimpleDateFormat("EEE d MMM", Locale.getDefault());
        String formatted = shortFmt.format(cal.getTime());
        if (dayOffset == 0) {
            String today = WidgetResources.getString(context, "quivr_menu_widget_today", "Today");
            return today + " · " + formatted;
        }
        if (dayOffset == 1) {
            String tomorrow = WidgetResources.getString(context, "quivr_menu_widget_tomorrow", "Tomorrow");
            return tomorrow + " · " + formatted;
        }
        if (dayOffset == -1) {
            String yesterday = WidgetResources.getString(context, "quivr_menu_widget_yesterday", "Yesterday");
            return yesterday + " · " + formatted;
        }
        return formatted;
    }
}
