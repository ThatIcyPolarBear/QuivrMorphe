package be.quivrmorphe.extension.quivr.widget;

import android.appwidget.AppWidgetManager;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.widget.RemoteViews;
import android.widget.RemoteViewsService;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import be.quivrmorphe.extension.quivr.favorites.FavoriteDishPrefs;

/**
 * RemoteViewsService supplying the scrollable list of student restaurant dishes for a widget
 * (used on Android 11 and below; Android 12+ binds items directly via RemoteCollectionItems).
 */
public class StudentMenuRemoteViewsService extends RemoteViewsService {

    @Override
    public RemoteViewsFactory onGetViewFactory(Intent intent) {
        int appWidgetId = intent != null
                ? intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                : AppWidgetManager.INVALID_APPWIDGET_ID;
        return new MenuRemoteViewsFactory(getApplicationContext(), appWidgetId);
    }

    static RemoteViews buildRowRemoteView(Context context, MenuModels.WidgetRow row) {
        return buildRowRemoteView(context, row, FavoriteDishPrefs.isPatchEnabled(context));
    }

    static RemoteViews buildRowRemoteView(
            Context context,
            MenuModels.WidgetRow row,
            boolean favoritesEnabled
    ) {
        if (row.viewType == MenuModels.WidgetRow.TYPE_HEADER) {
            int layoutId = WidgetResources.layout(context, "quivr_menu_widget_section_header");
            RemoteViews rv = new RemoteViews(context.getPackageName(), layoutId);
            int titleId = WidgetResources.id(context, "quivr_widget_section_title");
            rv.setTextViewText(titleId, row.headerTitle);
            return rv;
        }

        int layoutId = WidgetResources.layout(context, "quivr_menu_widget_item");
        RemoteViews rv = new RemoteViews(context.getPackageName(), layoutId);

        MenuModels.DishItem dish = row.dish;
        int rootId = WidgetResources.id(context, "quivr_widget_item_root");
        int contentId = WidgetResources.id(context, "quivr_widget_dish_content");
        int nameId = WidgetResources.id(context, "quivr_widget_dish_name");
        int badgeId = WidgetResources.id(context, "quivr_widget_dish_badge");
        int priceId = WidgetResources.id(context, "quivr_widget_dish_price");
        int favBtnId = WidgetResources.id(context, "quivr_widget_dish_fav_btn");

        rv.setTextViewText(nameId, dish.name);

        if (dish.vegan) {
            rv.setTextViewText(
                    badgeId,
                    WidgetResources.getString(context, "quivr_menu_widget_badge_vegan", "Vegan")
            );
            rv.setViewVisibility(badgeId, View.VISIBLE);
            int veganColorId = WidgetResources.color(context, "quivr_widget_badge_vegan");
            if (veganColorId != 0) {
                rv.setTextColor(badgeId, context.getColor(veganColorId));
            }
        } else if (dish.vegetarian) {
            rv.setTextViewText(
                    badgeId,
                    WidgetResources.getString(context, "quivr_menu_widget_badge_veggie", "Veggie")
            );
            rv.setViewVisibility(badgeId, View.VISIBLE);
            int veggieColorId = WidgetResources.color(context, "quivr_widget_badge_veggie");
            if (veggieColorId != 0) {
                rv.setTextColor(badgeId, context.getColor(veggieColorId));
            }
        } else {
            rv.setViewVisibility(badgeId, View.GONE);
        }

        if (dish.priceText != null && !dish.priceText.isEmpty()) {
            rv.setTextViewText(priceId, dish.priceText);
            rv.setViewVisibility(priceId, View.VISIBLE);
        } else {
            rv.setViewVisibility(priceId, View.GONE);
        }

        int normalBgId = WidgetResources.drawable(context, "quivr_widget_item_bg");
        int favBgId = WidgetResources.drawable(context, "quivr_widget_item_fav_bg");
        if (favoritesEnabled && row.isFavorite && favBgId != 0) {
            rv.setInt(rootId, "setBackgroundResource", favBgId);
        } else if (normalBgId != 0) {
            rv.setInt(rootId, "setBackgroundResource", normalBgId);
        }

        if (favoritesEnabled && favBtnId != 0) {
            rv.setViewVisibility(favBtnId, View.VISIBLE);
            int starRes = WidgetResources.drawable(
                    context,
                    row.isFavorite ? "quivr_widget_ic_star_filled" : "quivr_widget_ic_star_outline"
            );
            if (starRes != 0) {
                rv.setImageViewResource(favBtnId, starRes);
            }

            Intent toggleIntent = new Intent();
            toggleIntent.putExtra(
                    StudentMenuWidgetProvider.EXTRA_ITEM_ACTION,
                    StudentMenuWidgetProvider.ITEM_ACTION_TOGGLE_FAV
            );
            toggleIntent.putExtra(StudentMenuWidgetProvider.EXTRA_DISH_NAME, dish.name);
            toggleIntent.putExtra(StudentMenuWidgetProvider.EXTRA_DISH_ID, dish.id);
            rv.setOnClickFillInIntent(favBtnId, toggleIntent);

            Intent openIntent = new Intent();
            openIntent.putExtra(
                    StudentMenuWidgetProvider.EXTRA_ITEM_ACTION,
                    StudentMenuWidgetProvider.ITEM_ACTION_OPEN_APP
            );
            if (contentId != 0) {
                rv.setOnClickFillInIntent(contentId, openIntent);
            } else {
                rv.setOnClickFillInIntent(rootId, openIntent);
            }
        } else {
            if (favBtnId != 0) {
                rv.setViewVisibility(favBtnId, View.GONE);
            }
            rv.setOnClickFillInIntent(rootId, new Intent());
        }
        return rv;
    }

    static long getRowStableId(MenuModels.WidgetRow row, int position) {
        String key;
        if (row.viewType == MenuModels.WidgetRow.TYPE_HEADER) {
            key = "hdr_" + row.headerTitle;
        } else {
            key = row.dish.id.isEmpty() ? row.dish.name : row.dish.id;
        }
        return (((long) row.viewType) << 48)
                | (((long) (key.hashCode() & 0xFFFFFFFFL)) << 12)
                | (position & 0xFFFL);
    }

    private static final class MenuRemoteViewsFactory implements RemoteViewsFactory {
        private final Context context;
        private final int appWidgetId;
        private final List<MenuModels.WidgetRow> rows = new ArrayList<>();

        MenuRemoteViewsFactory(Context context, int appWidgetId) {
            this.context = context;
            this.appWidgetId = appWidgetId;
        }

        @Override
        public void onCreate() {
            reload();
        }

        @Override
        public void onDataSetChanged() {
            reload();
        }

        private void reload() {
            rows.clear();
            if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
                return;
            }
            String restaurantId = WidgetPrefs.getWidgetRestaurantId(context, appWidgetId);
            if (restaurantId.isEmpty()) {
                return;
            }
            MenuModels.RestaurantMenu menu = WidgetPrefs.getCachedRestaurantMenu(context, restaurantId);
            if (menu == null) {
                return;
            }

            int dayOffset = WidgetPrefs.getWidgetDayOffset(context, appWidgetId);
            String isoDate = dateForOffset(dayOffset);
            boolean showFixed = WidgetPrefs.getWidgetShowFixed(context, appWidgetId);
            boolean veggieFirst = WidgetPrefs.getWidgetVeggieFirst(context, appWidgetId);

            String dailyHeader = WidgetResources.getString(context, "quivr_menu_widget_section_daily", "Daily menu");
            String fixedHeader = WidgetResources.getString(context, "quivr_menu_widget_section_fixed", "Fixed menu");
            boolean favoritesEnabled = FavoriteDishPrefs.isPatchEnabled(context);
            Set<String> favKeys = favoritesEnabled ? FavoriteDishPrefs.getFavoriteDishKeys(context) : null;
            String favHeader = favoritesEnabled
                    ? WidgetResources.getString(context, "quivr_menu_widget_section_favorites", "★ Favorites")
                    : null;

            rows.addAll(MenuModels.buildRowsForDay(
                    menu,
                    isoDate,
                    showFixed,
                    veggieFirst,
                    dailyHeader,
                    fixedHeader,
                    favKeys,
                    favHeader
            ));
        }

        @Override
        public void onDestroy() {
            rows.clear();
        }

        @Override
        public int getCount() {
            return rows.size();
        }

        @Override
        public RemoteViews getViewAt(int position) {
            if (position < 0 || position >= rows.size()) {
                return null;
            }
            return buildRowRemoteView(context, rows.get(position));
        }

        @Override
        public RemoteViews getLoadingView() {
            return null;
        }

        @Override
        public int getViewTypeCount() {
            return 2;
        }

        @Override
        public long getItemId(int position) {
            if (position < 0 || position >= rows.size()) {
                return position;
            }
            return getRowStableId(rows.get(position), position);
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        private static String dateForOffset(int dayOffset) {
            Calendar cal = Calendar.getInstance();
            cal.add(Calendar.DAY_OF_YEAR, dayOffset);
            return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cal.getTime());
        }
    }
}
