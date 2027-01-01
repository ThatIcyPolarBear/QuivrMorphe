package be.quivrmorphe.extension.quivr.widget;

import android.content.Context;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import be.quivrmorphe.extension.quivr.favorites.FavoriteDishNotifier;
import be.quivrmorphe.extension.quivr.favorites.FavoriteDishPrefs;
import be.quivrmorphe.extension.quivr.favorites.FavoriteGraphQLProcessor;
import okhttp3.Interceptor;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * Passive OkHttp interceptor attached to Quivr's React Native OkHttpClient.
 * Captures live GraphQL session headers and opportunistically caches restaurant/menu responses
 * so homescreen widgets stay in sync without requiring separate authentication.
 */
public final class QuivrNetworkInterceptor implements Interceptor {
    private static final String TAG = "QuivrMenuWidget";
    private static final long MAX_PEEK_BYTES = 512L * 1024L;

    @Override
    public Response intercept(Chain chain) throws IOException {
        Request request = chain.request();
        String url = request.url().toString();
        boolean isQuivrGraphQl = isQuivrGraphQlUrl(url);

        Context context = QuivrWidgetHook.getContext();
        JSONObject reqJson = null;
        if (isQuivrGraphQl && context != null) {
            try {
                WidgetPrefs.saveAuthHeaders(
                        context,
                        url,
                        request.header("uid"),
                        request.header("client"),
                        request.header("access-token"),
                        request.header("X-Quivr"),
                        request.header("X-Quivr-Mode"),
                        request.header("Accept-Language")
                );
            } catch (Throwable t) {
                Log.w(TAG, "Failed capturing request headers", t);
            }

            if (FavoriteDishPrefs.isPatchEnabled(context)) {
                reqJson = FavoriteGraphQLProcessor.tryReadRequestJson(request);
                Response handled = FavoriteGraphQLProcessor.handleMutationIfApplicable(
                        context,
                        chain,
                        request,
                        reqJson
                );
                if (handled != null) {
                    return handled;
                }
            }
        }

        Response response = chain.proceed(request);

        if (isQuivrGraphQl && context != null) {
            try {
                WidgetPrefs.updateRotatedAuthHeaders(
                        context,
                        response.header("access-token"),
                        response.header("client"),
                        response.header("uid")
                );

                if (response.isSuccessful()) {
                    ResponseBody peeked = response.peekBody(MAX_PEEK_BYTES);
                    String bodyStr = peeked.string();
                    if (bodyStr != null) {
                        if (bodyStr.contains("\"restaurants\"") || bodyStr.contains("\"favRestaurant\"")) {
                            processGraphQlResponse(context, bodyStr);
                        }
                        if (FavoriteDishPrefs.isPatchEnabled(context)) {
                            String rewritten = FavoriteGraphQLProcessor.rewriteGraphQlResponseIfNeeded(context, bodyStr);
                            if (rewritten != null) {
                                response = FavoriteGraphQLProcessor.replaceResponseBody(response, rewritten);
                            }
                        }
                    }
                }
            } catch (Throwable t) {
                Log.w(TAG, "Failed inspecting GraphQL response", t);
            }
        }

        return response;
    }

    private static boolean isQuivrGraphQlUrl(String url) {
        if (url == null) {
            return false;
        }
        return url.contains("quivr.be/") && url.contains("/graphql");
    }

    private static void processGraphQlResponse(Context context, String bodyStr) {
        try {
            JSONObject root = new JSONObject(bodyStr);
            JSONObject data = root.optJSONObject("data");
            if (data == null) {
                return;
            }

            // Capture favorite restaurant ID & name from Settings or SetUserSettings responses.
            captureFavRestaurantObject(context, data.optJSONObject("settings"));
            captureFavRestaurantObject(context, data.optJSONObject("setUserSettings"));
            captureFavRestaurantObject(context, data.optJSONObject("editSettings"));

            // Capture restaurants list and/or restaurant detail menus.
            JSONArray restaurantsArr = data.optJSONArray("restaurants");
            if (restaurantsArr == null || restaurantsArr.length() == 0) {
                return;
            }

            boolean hasDishes = false;
            List<MenuModels.RestaurantInfo> list = new ArrayList<>();
            long now = System.currentTimeMillis();

            for (int i = 0; i < restaurantsArr.length(); i++) {
                JSONObject item = restaurantsArr.optJSONObject(i);
                if (item == null) {
                    continue;
                }
                MenuModels.RestaurantInfo info = MenuModels.RestaurantInfo.fromJson(item);
                if (!info.id.isEmpty() && !info.name.isEmpty()) {
                    list.add(info);
                }
                if (item.has("dishes") && !item.isNull("dishes")) {
                    hasDishes = true;
                    MenuModels.RestaurantMenu menu = MenuModels.RestaurantMenu.fromGraphQlJson(item, now);
                    WidgetPrefs.saveRestaurantMenu(context, menu);
                    if (FavoriteDishPrefs.isPatchEnabled(context)) {
                        for (MenuModels.DishItem d : menu.dishes) {
                            FavoriteDishPrefs.syncServerFavorite(context, d.name, d.favorite);
                        }
                        FavoriteDishNotifier.checkAndNotifyFromMenu(context, menu, false);
                    }
                }
            }

            // Only replace the full restaurant list cache when multiple restaurants are returned
            // (or when the cache is currently empty).
            if (list.size() > 1 || WidgetPrefs.getCachedRestaurants(context).isEmpty()) {
                WidgetPrefs.saveRestaurants(context, list);
            }

            if (hasDishes) {
                StudentMenuWidgetProvider.refreshAllWidgetsFromCache(context);
            }
        } catch (Throwable ignored) {
        }
    }

    private static void captureFavRestaurantObject(Context context, JSONObject container) {
        if (container == null) {
            return;
        }
        JSONObject fav = container.optJSONObject("favRestaurant");
        if (fav != null) {
            WidgetPrefs.saveFavoriteRestaurant(
                    context,
                    fav.optString("id", ""),
                    fav.optString("name", "")
            );
        }
    }
}
