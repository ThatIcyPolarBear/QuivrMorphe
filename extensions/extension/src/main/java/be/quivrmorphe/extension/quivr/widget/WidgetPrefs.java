package be.quivrmorphe.extension.quivr.widget;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONException;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * Persistent SharedPreferences store for Quivr auth headers, restaurant list cache,
 * per-restaurant menu caches, and per-widget configuration.
 */
public final class WidgetPrefs {
    private static final String PREFS_NAME = "quivr_student_menu_widget";

    public static final String DEFAULT_GRAPHQL_URL = "https://rails-prod.quivr.be/graphql";
    private static final String KEY_GRAPHQL_URL = "auth_graphql_url";
    private static final String KEY_UID = "auth_uid";
    private static final String KEY_CLIENT = "auth_client";
    private static final String KEY_ACCESS_TOKEN = "auth_access_token";
    private static final String KEY_X_QUIVR = "auth_x_quivr";
    private static final String KEY_X_QUIVR_MODE = "auth_x_quivr_mode";
    private static final String KEY_ACCEPT_LANGUAGE = "auth_accept_language";

    private static final String KEY_RESTAURANTS_JSON = "cache_restaurants_json";
    private static final String KEY_FAV_RESTAURANT_ID = "fav_restaurant_id";
    private static final String KEY_FAV_RESTAURANT_NAME = "fav_restaurant_name";

    private static final String PREFIX_WIDGET_RESTO_ID = "widget_resto_id_";
    private static final String PREFIX_WIDGET_RESTO_NAME = "widget_resto_name_";
    private static final String PREFIX_WIDGET_DAY_OFFSET = "widget_day_offset_";
    private static final String PREFIX_WIDGET_DAY_STAMP = "widget_day_stamp_";
    private static final String PREFIX_WIDGET_SHOW_FIXED = "widget_show_fixed_";
    private static final String PREFIX_WIDGET_VEGGIE_FIRST = "widget_veggie_first_";
    private static final String PREFIX_MENU_CACHE = "cache_menu_";

    private WidgetPrefs() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static synchronized void saveAuthHeaders(
            Context context,
            String graphqlUrl,
            String uid,
            String client,
            String accessToken,
            String xQuivr,
            String xQuivrMode,
            String acceptLanguage
    ) {
        SharedPreferences.Editor ed = prefs(context).edit();
        if (graphqlUrl != null && !graphqlUrl.isEmpty()) {
            ed.putString(KEY_GRAPHQL_URL, graphqlUrl);
        }
        if (uid != null && !uid.isEmpty()) {
            ed.putString(KEY_UID, uid);
        }
        if (client != null && !client.isEmpty()) {
            ed.putString(KEY_CLIENT, client);
        }
        if (accessToken != null && !accessToken.isEmpty()) {
            ed.putString(KEY_ACCESS_TOKEN, accessToken);
        }
        if (xQuivr != null && !xQuivr.isEmpty()) {
            ed.putString(KEY_X_QUIVR, xQuivr);
        }
        if (xQuivrMode != null && !xQuivrMode.isEmpty()) {
            ed.putString(KEY_X_QUIVR_MODE, xQuivrMode);
        }
        if (acceptLanguage != null && !acceptLanguage.isEmpty()) {
            ed.putString(KEY_ACCEPT_LANGUAGE, acceptLanguage);
        }
        ed.apply();
    }

    public static synchronized void updateRotatedAuthHeaders(
            Context context,
            String accessToken,
            String client,
            String uid
    ) {
        // Per devise_token_auth spec, only overwrite when a non-empty access-token is returned.
        if (accessToken == null || accessToken.isEmpty()) {
            return;
        }
        SharedPreferences.Editor ed = prefs(context).edit();
        ed.putString(KEY_ACCESS_TOKEN, accessToken);
        if (client != null && !client.isEmpty()) {
            ed.putString(KEY_CLIENT, client);
        }
        if (uid != null && !uid.isEmpty()) {
            ed.putString(KEY_UID, uid);
        }
        ed.apply();
    }

    public static boolean hasCredentials(Context context) {
        SharedPreferences p = prefs(context);
        String uid = p.getString(KEY_UID, "");
        String client = p.getString(KEY_CLIENT, "");
        String token = p.getString(KEY_ACCESS_TOKEN, "");
        return !uid.isEmpty() && !client.isEmpty() && !token.isEmpty();
    }

    public static String getGraphQlUrl(Context context) {
        return prefs(context).getString(KEY_GRAPHQL_URL, DEFAULT_GRAPHQL_URL);
    }

    public static String getUid(Context context) {
        return prefs(context).getString(KEY_UID, "");
    }

    public static String getClient(Context context) {
        return prefs(context).getString(KEY_CLIENT, "");
    }

    public static String getAccessToken(Context context) {
        return prefs(context).getString(KEY_ACCESS_TOKEN, "");
    }

    public static String getXQuivr(Context context) {
        return prefs(context).getString(KEY_X_QUIVR, "");
    }

    public static String getXQuivrMode(Context context) {
        return prefs(context).getString(KEY_X_QUIVR_MODE, "");
    }

    public static String getAcceptLanguage(Context context) {
        String stored = prefs(context).getString(KEY_ACCEPT_LANGUAGE, "");
        if (!stored.isEmpty()) {
            return stored;
        }
        String lang = Locale.getDefault().getLanguage();
        return "nl".equalsIgnoreCase(lang) ? "nl" : "en";
    }

    public static void saveRestaurants(Context context, List<MenuModels.RestaurantInfo> restaurants) {
        if (restaurants == null || restaurants.isEmpty()) {
            return;
        }
        prefs(context).edit()
                .putString(KEY_RESTAURANTS_JSON, MenuModels.serializeRestaurants(restaurants))
                .apply();
    }

    public static List<MenuModels.RestaurantInfo> getCachedRestaurants(Context context) {
        return MenuModels.parseCachedRestaurants(prefs(context).getString(KEY_RESTAURANTS_JSON, ""));
    }

    public static void saveFavoriteRestaurantId(Context context, String restaurantId) {
        if (restaurantId != null && !restaurantId.isEmpty()) {
            prefs(context).edit().putString(KEY_FAV_RESTAURANT_ID, restaurantId).apply();
        }
    }

    public static void saveFavoriteRestaurant(Context context, String restaurantId, String restaurantName) {
        if (restaurantId == null || restaurantId.isEmpty()) {
            return;
        }
        SharedPreferences.Editor ed = prefs(context).edit();
        ed.putString(KEY_FAV_RESTAURANT_ID, restaurantId);
        if (restaurantName != null && !restaurantName.isEmpty()) {
            ed.putString(KEY_FAV_RESTAURANT_NAME, restaurantName);
        }
        ed.apply();
    }

    public static String getFavoriteRestaurantId(Context context) {
        return prefs(context).getString(KEY_FAV_RESTAURANT_ID, "");
    }

    public static String getFavoriteRestaurantName(Context context) {
        SharedPreferences p = prefs(context);
        String name = p.getString(KEY_FAV_RESTAURANT_NAME, "");
        if (!name.isEmpty()) {
            return name;
        }
        String id = getFavoriteRestaurantId(context);
        if (id != null && !id.isEmpty()) {
            for (MenuModels.RestaurantInfo info : getCachedRestaurants(context)) {
                if (id.equals(info.id) && !info.name.isEmpty()) {
                    return info.name;
                }
            }
        }
        return "";
    }

    public static void saveRestaurantMenu(Context context, MenuModels.RestaurantMenu menu) {
        if (menu == null || menu.info == null || menu.info.id.isEmpty()) {
            return;
        }
        try {
            prefs(context).edit()
                    .putString(PREFIX_MENU_CACHE + menu.info.id, menu.toJson().toString())
                    .apply();
        } catch (JSONException ignored) {
        }
    }

    public static MenuModels.RestaurantMenu getCachedRestaurantMenu(Context context, String restaurantId) {
        if (restaurantId == null || restaurantId.isEmpty()) {
            return null;
        }
        String raw = prefs(context).getString(PREFIX_MENU_CACHE + restaurantId, "");
        if (raw.isEmpty()) {
            return null;
        }
        try {
            return MenuModels.RestaurantMenu.fromCachedJson(new JSONObject(raw));
        } catch (JSONException e) {
            return null;
        }
    }

    public static void saveWidgetConfig(
            Context context,
            int appWidgetId,
            String restaurantId,
            String restaurantName,
            boolean showFixedDishes,
            boolean veggieFirst
    ) {
        prefs(context).edit()
                .putString(PREFIX_WIDGET_RESTO_ID + appWidgetId, restaurantId)
                .putString(PREFIX_WIDGET_RESTO_NAME + appWidgetId, restaurantName)
                .putBoolean(PREFIX_WIDGET_SHOW_FIXED + appWidgetId, showFixedDishes)
                .putBoolean(PREFIX_WIDGET_VEGGIE_FIRST + appWidgetId, veggieFirst)
                .putInt(PREFIX_WIDGET_DAY_OFFSET + appWidgetId, 0)
                .putString(PREFIX_WIDGET_DAY_STAMP + appWidgetId, todayStamp())
                .apply();
    }

    public static String getWidgetRestaurantId(Context context, int appWidgetId) {
        return prefs(context).getString(PREFIX_WIDGET_RESTO_ID + appWidgetId, "");
    }

    public static String getWidgetRestaurantName(Context context, int appWidgetId) {
        return prefs(context).getString(PREFIX_WIDGET_RESTO_NAME + appWidgetId, "");
    }

    public static boolean getWidgetShowFixed(Context context, int appWidgetId) {
        return prefs(context).getBoolean(PREFIX_WIDGET_SHOW_FIXED + appWidgetId, true);
    }

    public static boolean getWidgetVeggieFirst(Context context, int appWidgetId) {
        return prefs(context).getBoolean(PREFIX_WIDGET_VEGGIE_FIRST + appWidgetId, false);
    }

    public static int getWidgetDayOffset(Context context, int appWidgetId) {
        SharedPreferences p = prefs(context);
        String today = todayStamp();
        String savedStamp = p.getString(PREFIX_WIDGET_DAY_STAMP + appWidgetId, "");
        if (!today.equals(savedStamp)) {
            // Reset offset automatically when a new calendar day starts.
            p.edit()
                    .putInt(PREFIX_WIDGET_DAY_OFFSET + appWidgetId, 0)
                    .putString(PREFIX_WIDGET_DAY_STAMP + appWidgetId, today)
                    .apply();
            return 0;
        }
        return p.getInt(PREFIX_WIDGET_DAY_OFFSET + appWidgetId, 0);
    }

    public static int adjustWidgetDayOffset(Context context, int appWidgetId, int delta) {
        int current = getWidgetDayOffset(context, appWidgetId);
        int updated = Math.max(-1, Math.min(10, current + delta));
        prefs(context).edit()
                .putInt(PREFIX_WIDGET_DAY_OFFSET + appWidgetId, updated)
                .putString(PREFIX_WIDGET_DAY_STAMP + appWidgetId, todayStamp())
                .apply();
        return updated;
    }

    public static void resetWidgetDayOffset(Context context, int appWidgetId) {
        prefs(context).edit()
                .putInt(PREFIX_WIDGET_DAY_OFFSET + appWidgetId, 0)
                .putString(PREFIX_WIDGET_DAY_STAMP + appWidgetId, todayStamp())
                .apply();
    }

    public static void deleteWidgetConfig(Context context, int appWidgetId) {
        prefs(context).edit()
                .remove(PREFIX_WIDGET_RESTO_ID + appWidgetId)
                .remove(PREFIX_WIDGET_RESTO_NAME + appWidgetId)
                .remove(PREFIX_WIDGET_DAY_OFFSET + appWidgetId)
                .remove(PREFIX_WIDGET_DAY_STAMP + appWidgetId)
                .remove(PREFIX_WIDGET_SHOW_FIXED + appWidgetId)
                .remove(PREFIX_WIDGET_VEGGIE_FIRST + appWidgetId)
                .apply();
    }

    public static String todayStamp() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Calendar.getInstance().getTime());
    }
}
