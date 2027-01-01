package be.quivrmorphe.extension.quivr.favorites;

import android.content.Context;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import be.quivrmorphe.extension.quivr.widget.MenuModels;
import be.quivrmorphe.extension.quivr.widget.StudentMenuWidgetProvider;
import be.quivrmorphe.extension.quivr.widget.WidgetPrefs;
import be.quivrmorphe.extension.quivr.widget.WidgetResources;
import okhttp3.Interceptor;
import okhttp3.MediaType;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.Buffer;

/**
 * Intercepts Quivr GraphQL requests/responses when the Favorite menu items patch is enabled:
 * 1. Rewrites RestaurantDetail dishes so all menu items expose Quivr's native heart button
 *    and sort favorited items to the top of the menu.
 * 2. Intercepts FavoriteDish / UnfavoriteDish mutations to persist favorites locally by
 *    dish name, sync to homescreen widgets, and succeed cleanly even for non-daily dishes.
 * 3. Injects / syncs a "Favorite dishes" notification toggle inside Quivr's own
 *    Settings -> Notifications screen and intercepts EditNotificationPermissions mutations.
 */
public final class FavoriteGraphQLProcessor {
    private static final String TAG = "QuivrFavDishes";
    public static final String SYNTHETIC_NOTIF_PERM_ID = "quivr_morphe_favorite_dish_notif";
    private static final long MAX_REQ_BODY_BYTES = 256L * 1024L;
    private static final MediaType JSON_MEDIA_TYPE = MediaType.parse("application/json; charset=utf-8");

    private FavoriteGraphQLProcessor() {
    }

    /**
     * Reads and parses a GraphQL POST JSON request body without consuming it for downstream.
     */
    public static JSONObject tryReadRequestJson(Request request) {
        if (request == null || !"POST".equalsIgnoreCase(request.method())) {
            return null;
        }
        RequestBody body = request.body();
        if (body == null || body.isDuplex() || body.isOneShot()) {
            return null;
        }
        try {
            long len = body.contentLength();
            if (len > MAX_REQ_BODY_BYTES) {
                return null;
            }
            Buffer buffer = new Buffer();
            body.writeTo(buffer);
            String raw = buffer.readString(StandardCharsets.UTF_8);
            if (raw == null || raw.isEmpty() || raw.charAt(0) != '{') {
                return null;
            }
            return new JSONObject(raw);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * Handles FavoriteDish, UnfavoriteDish, and EditNotificationPermissions mutations before
     * or around network dispatch. Returns a non-null Response if this processor handled the
     * request completely; returns null to let the caller proceed normally.
     */
    public static Response handleMutationIfApplicable(
            Context context,
            Interceptor.Chain chain,
            Request request,
            JSONObject reqJson
    ) throws IOException {
        if (context == null || reqJson == null || !FavoriteDishPrefs.isPatchEnabled(context)) {
            return null;
        }

        // Capture favorite restaurant updates from SetUserSettings variables early.
        captureFavoriteRestaurantFromRequest(context, reqJson);

        String opName = reqJson.optString("operationName", "");
        String query = reqJson.optString("query", "");

        if (isFavoriteDishMutation(opName, query)) {
            return handleFavoriteDishMutation(context, chain, request, reqJson, true);
        }
        if (isUnfavoriteDishMutation(opName, query)) {
            return handleFavoriteDishMutation(context, chain, request, reqJson, false);
        }
        if (isEditNotifPermissionMutation(opName, query)) {
            return handleEditNotificationPermission(context, chain, request, reqJson);
        }
        return null;
    }

    /**
     * Rewrites successful GraphQL JSON responses (RestaurantDetail, Settings) when needed.
     * Returns the modified JSON string if changed, or null if unchanged.
     */
    public static String rewriteGraphQlResponseIfNeeded(Context context, String bodyStr) {
        if (context == null || bodyStr == null || bodyStr.isEmpty()) {
            return null;
        }
        if (!FavoriteDishPrefs.isPatchEnabled(context)) {
            return null;
        }
        boolean hasDishes = bodyStr.contains("\"dishes\"");
        boolean hasNotifPerms = bodyStr.contains("\"notificationPermissions\"");
        if (!hasDishes && !hasNotifPerms) {
            return null;
        }

        try {
            JSONObject root = new JSONObject(bodyStr);
            JSONObject data = root.optJSONObject("data");
            if (data == null) {
                return null;
            }

            boolean modified = false;

            if (hasDishes) {
                JSONArray restaurants = data.optJSONArray("restaurants");
                if (restaurants != null && rewriteRestaurantsDishes(context, restaurants)) {
                    modified = true;
                }
            }

            if (hasNotifPerms) {
                JSONObject settings = data.optJSONObject("settings");
                if (settings != null && rewriteSettingsNotificationPermissions(context, settings)) {
                    modified = true;
                }
            }

            return modified ? root.toString() : null;
        } catch (Throwable t) {
            Log.w(TAG, "Failed rewriting GraphQL response", t);
            return null;
        }
    }

    /**
     * Rebuilds an OkHttp Response with replacement JSON content.
     */
    public static Response replaceResponseBody(Response original, String newBody) {
        MediaType contentType = original.body() != null ? original.body().contentType() : null;
        if (contentType == null) {
            contentType = JSON_MEDIA_TYPE;
        }
        byte[] bytes = newBody.getBytes(StandardCharsets.UTF_8);
        ResponseBody replacement = ResponseBody.create(bytes, contentType);
        return original.newBuilder()
                .removeHeader("Content-Length")
                .header("Content-Length", String.valueOf(bytes.length))
                .body(replacement)
                .build();
    }

    private static boolean isFavoriteDishMutation(String opName, String query) {
        return "FavoriteDish".equalsIgnoreCase(opName)
                || (query != null && query.contains("favoriteDish") && !query.contains("unfavoriteDish"));
    }

    private static boolean isUnfavoriteDishMutation(String opName, String query) {
        return "UnfavoriteDish".equalsIgnoreCase(opName)
                || (query != null && query.contains("unfavoriteDish"));
    }

    private static boolean isEditNotifPermissionMutation(String opName, String query) {
        return "EditNotificationPermissions".equalsIgnoreCase(opName)
                || (query != null && query.contains("editNotificationPermission"));
    }

    private static Response handleFavoriteDishMutation(
            Context context,
            Interceptor.Chain chain,
            Request request,
            JSONObject reqJson,
            boolean isAdding
    ) throws IOException {
        JSONObject vars = reqJson.optJSONObject("variables");
        String dishId = "";
        if (vars != null) {
            dishId = vars.optString("dishId", "");
            if (dishId.isEmpty()) {
                dishId = vars.optString("id", "");
            }
        }

        FavoriteDishPrefs.DishMeta meta = FavoriteDishPrefs.lookupDishMeta(context, dishId);
        String dishName = meta != null ? meta.name : resolveDishNameFromCachedMenus(context, dishId);
        if (!dishName.isEmpty()) {
            FavoriteDishPrefs.setFavorite(context, dishName, isAdding);
            StudentMenuWidgetProvider.refreshAllWidgetsFromCache(context);
            InAppMenuHighlighter.requestRefreshAll();
        }

        String fieldName = isAdding ? "favoriteDish" : "unfavoriteDish";
        String query = reqJson.optString("query", "");

        // Only hit Quivr's server when the dish was originally a server-side daily dish;
        // non-daily / fixed dishes are handled cleanly locally without failing on the server.
        if (meta != null && meta.originalDaily) {
            Response serverResp = null;
            try {
                serverResp = chain.proceed(request);
                if (serverResp.isSuccessful() && serverResp.body() != null) {
                    String respText = serverResp.body().string();
                    JSONObject respJson = new JSONObject(respText);
                    JSONArray errors = respJson.optJSONArray("errors");
                    JSONObject data = respJson.optJSONObject("data");
                    if ((errors == null || errors.length() == 0) && data != null && !data.isNull(fieldName)) {
                        patchFavoriteMutationResult(data, fieldName, isAdding);
                        return replaceResponseBody(serverResp, respJson.toString());
                    }
                }
            } catch (Throwable t) {
                Log.w(TAG, "Server favorite mutation failed; falling back to local response", t);
            } finally {
                if (serverResp != null && serverResp.body() != null) {
                    try {
                        serverResp.close();
                    } catch (Throwable ignored) {
                    }
                }
            }
        }

        String synthetic = buildSyntheticFavoriteMutationResponse(query, fieldName, dishId, dishName, meta, isAdding);
        return buildSyntheticOkResponse(request, synthetic);
    }

    private static void patchFavoriteMutationResult(JSONObject data, String fieldName, boolean isAdding) {
        Object fieldVal = data.opt(fieldName);
        if (fieldVal instanceof JSONObject) {
            JSONObject obj = (JSONObject) fieldVal;
            try {
                if (obj.has("dish") && obj.optJSONObject("dish") != null) {
                    JSONObject dish = obj.optJSONObject("dish");
                    dish.put("daily", true);
                    dish.put("favorite", isAdding);
                } else if (obj.has("id") || obj.has("favorite")) {
                    obj.put("daily", true);
                    obj.put("favorite", isAdding);
                }
            } catch (JSONException ignored) {
            }
        }
    }

    private static String buildSyntheticFavoriteMutationResponse(
            String query,
            String fieldName,
            String dishId,
            String dishName,
            FavoriteDishPrefs.DishMeta meta,
            boolean isAdding
    ) {
        try {
            JSONObject dishObj = buildPatchedDishJson(dishId, dishName, meta, isAdding);
            String selection = extractFieldSelectionSet(query, fieldName);

            JSONObject data = new JSONObject();
            if (selection == null) {
                // Scalar return (e.g. Boolean)
                data.put(fieldName, true);
            } else if (selection.contains("dish") && selection.indexOf('{') >= 0) {
                // Wrapper payload { dish { ... } }
                JSONObject wrapper = new JSONObject();
                wrapper.put("__typename", isAdding ? "FavoriteDishPayload" : "UnfavoriteDishPayload");
                wrapper.put("dish", dishObj);
                data.put(fieldName, wrapper);
            } else {
                // Direct Dish object return
                data.put(fieldName, dishObj);
            }

            JSONObject root = new JSONObject();
            root.put("data", data);
            return root.toString();
        } catch (JSONException e) {
            return "{\"data\":{\"" + fieldName + "\":true}}";
        }
    }

    private static JSONObject buildPatchedDishJson(
            String dishId,
            String dishName,
            FavoriteDishPrefs.DishMeta meta,
            boolean isAdding
    ) throws JSONException {
        JSONObject dishObj = null;
        if (meta != null && !meta.rawJson.isEmpty()) {
            try {
                dishObj = new JSONObject(meta.rawJson);
            } catch (JSONException ignored) {
            }
        }
        if (dishObj == null) {
            dishObj = new JSONObject();
            dishObj.put("__typename", "Dish");
            dishObj.put("id", dishId);
            dishObj.put("name", dishName);
        }
        if (!dishObj.has("__typename")) {
            dishObj.put("__typename", "Dish");
        }
        dishObj.put("daily", true);
        dishObj.put("favorite", isAdding);
        return dishObj;
    }

    private static Response handleEditNotificationPermission(
            Context context,
            Interceptor.Chain chain,
            Request request,
            JSONObject reqJson
    ) throws IOException {
        JSONObject vars = reqJson.optJSONObject("variables");
        if (vars == null) {
            return null;
        }

        String targetId = "";
        Boolean targetEnabled = null;

        Object inputObj = vars.opt("editNotificationPermissionInput");
        if (inputObj instanceof JSONObject) {
            JSONObject inp = (JSONObject) inputObj;
            targetId = inp.optString("id", "");
            if (inp.has("enabled")) {
                targetEnabled = inp.optBoolean("enabled");
            }
        } else if (inputObj instanceof JSONArray) {
            JSONArray arr = (JSONArray) inputObj;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject inp = arr.optJSONObject(i);
                if (inp == null) continue;
                String id = inp.optString("id", "");
                if (SYNTHETIC_NOTIF_PERM_ID.equals(id) || id.equals(FavoriteDishPrefs.getServerNotifPermId(context))) {
                    targetId = id;
                    if (inp.has("enabled")) {
                        targetEnabled = inp.optBoolean("enabled");
                    }
                    break;
                }
            }
        } else if (vars.has("id")) {
            targetId = vars.optString("id", "");
            if (vars.has("enabled")) {
                targetEnabled = vars.optBoolean("enabled");
            }
        }

        if (targetId.isEmpty()) {
            return null;
        }

        boolean isSynthetic = SYNTHETIC_NOTIF_PERM_ID.equals(targetId);
        String serverId = FavoriteDishPrefs.getServerNotifPermId(context);
        boolean isServerFavDishNotif = !serverId.isEmpty() && serverId.equals(targetId);

        if (!isSynthetic && !isServerFavDishNotif) {
            return null;
        }

        boolean nextEnabled = targetEnabled != null
                ? targetEnabled
                : !FavoriteDishPrefs.isNotificationsEnabled(context);

        FavoriteDishPrefs.setNotificationsEnabled(context, nextEnabled);
        if (nextEnabled) {
            FavoriteDishNotifier.ensureNotificationChannel(context);
            FavoriteDishScheduler.scheduleDailyCheck(context);
        } else {
            FavoriteDishScheduler.cancelScheduledCheck(context);
            FavoriteDishNotifier.cancelNotification(context);
        }

        if (!isSynthetic) {
            // Real server permission: let Quivr's server handle it too.
            return null;
        }

        String query = reqJson.optString("query", "");
        String synthetic = buildSyntheticEditNotifResponse(context, query, nextEnabled);
        return buildSyntheticOkResponse(request, synthetic);
    }

    private static String buildSyntheticEditNotifResponse(
            Context context,
            String query,
            boolean enabled
    ) {
        String fieldName = query.contains("editNotificationPermissions")
                ? "editNotificationPermissions"
                : "editNotificationPermission";
        String selection = extractFieldSelectionSet(query, fieldName);

        try {
            JSONObject cachedSettings = null;
            String lastSettingsRaw = FavoriteDishPrefs.getLastSettingsJson(context);
            if (!lastSettingsRaw.isEmpty()) {
                try {
                    cachedSettings = new JSONObject(lastSettingsRaw);
                } catch (JSONException ignored) {
                }
            }

            JSONObject updatedPerm = null;
            if (cachedSettings != null) {
                JSONArray perms = cachedSettings.optJSONArray("notificationPermissions");
                if (perms != null) {
                    for (int i = 0; i < perms.length(); i++) {
                        JSONObject p = perms.optJSONObject(i);
                        if (p != null && SYNTHETIC_NOTIF_PERM_ID.equals(p.optString("id", ""))) {
                            p.put("enabled", enabled);
                            updatedPerm = p;
                            break;
                        }
                    }
                }
                FavoriteDishPrefs.saveLastSettingsJson(context, cachedSettings.toString());
            }

            if (updatedPerm == null) {
                updatedPerm = createSyntheticNotifPermission(context, null, enabled);
            }

            JSONObject data = new JSONObject();
            if (selection == null) {
                data.put(fieldName, true);
            } else if (selection.contains("notificationPermissions") && cachedSettings != null) {
                data.put(fieldName, cachedSettings);
            } else if (selection.contains("settings") && cachedSettings != null) {
                JSONObject wrapper = new JSONObject();
                wrapper.put("settings", cachedSettings);
                data.put(fieldName, wrapper);
            } else {
                data.put(fieldName, updatedPerm);
            }

            JSONObject root = new JSONObject();
            root.put("data", data);
            return root.toString();
        } catch (JSONException e) {
            return "{\"data\":{\"" + fieldName + "\":true}}";
        }
    }

    private static boolean rewriteRestaurantsDishes(Context context, JSONArray restaurants) {
        boolean modified = false;
        List<FavoriteDishPrefs.DishMeta> metas = new ArrayList<>();

        for (int i = 0; i < restaurants.length(); i++) {
            JSONObject resto = restaurants.optJSONObject(i);
            if (resto == null) {
                continue;
            }
            JSONArray dishes = resto.optJSONArray("dishes");
            if (dishes == null || dishes.length() == 0) {
                continue;
            }

            for (int j = 0; j < dishes.length(); j++) {
                JSONObject dish = dishes.optJSONObject(j);
                if (dish == null) {
                    continue;
                }
                String id = dish.optString("id", "");
                String name = dish.optString("name", "").trim();
                if (name.isEmpty()) {
                    continue;
                }
                boolean origDaily = dish.optBoolean("daily", false);
                boolean origFav = dish.optBoolean("favorite", false);

                metas.add(new FavoriteDishPrefs.DishMeta(id, name, origDaily, origFav, dish.toString()));
                FavoriteDishPrefs.syncServerFavorite(context, name, origFav);
                boolean isFav = FavoriteDishPrefs.isFavorite(context, name);

                try {
                    // Setting daily=true exposes Quivr's native heart button on all dishes
                    // and activates Quivr's built-in favorite-first sorting in compare().
                    if (!origDaily || origFav != isFav || !dish.has("favorite") || !dish.has("daily")) {
                        dish.put("daily", true);
                        dish.put("favorite", isFav);
                        modified = true;
                    }
                } catch (JSONException ignored) {
                }
            }
        }

        if (!metas.isEmpty()) {
            FavoriteDishPrefs.saveDishMetaBatch(context, metas);
        }
        return modified;
    }

    private static boolean rewriteSettingsNotificationPermissions(Context context, JSONObject settings) {
        JSONArray perms = settings.optJSONArray("notificationPermissions");
        if (perms == null) {
            return false;
        }

        boolean found = false;
        boolean modified = false;
        for (int i = 0; i < perms.length(); i++) {
            JSONObject item = perms.optJSONObject(i);
            if (item == null) {
                continue;
            }
            if (isFavoriteDishNotifPermission(item)) {
                found = true;
                String id = item.optString("id", "");
                if (!id.isEmpty() && !SYNTHETIC_NOTIF_PERM_ID.equals(id)) {
                    FavoriteDishPrefs.setServerNotifPermId(context, id);
                }
                boolean serverEnabled = item.optBoolean("enabled", true);
                if (FavoriteDishPrefs.hasExplicitNotificationPreference(context)) {
                    boolean localEnabled = FavoriteDishPrefs.isNotificationsEnabled(context);
                    if (localEnabled != serverEnabled) {
                        try {
                            item.put("enabled", localEnabled);
                            modified = true;
                        } catch (JSONException ignored) {
                        }
                    }
                } else {
                    FavoriteDishPrefs.initNotificationsEnabledIfUnset(context, serverEnabled);
                }
                break;
            }
        }

        if (!found) {
            JSONObject template = perms.length() > 0 ? perms.optJSONObject(0) : null;
            JSONObject synthetic = createSyntheticNotifPermission(
                    context,
                    template,
                    FavoriteDishPrefs.isNotificationsEnabled(context)
            );
            perms.put(synthetic);
            modified = true;
        }

        FavoriteDishPrefs.saveLastSettingsJson(context, settings.toString());
        return modified;
    }

    private static boolean isFavoriteDishNotifPermission(JSONObject item) {
        String id = item.optString("id", "");
        if (SYNTHETIC_NOTIF_PERM_ID.equals(id)) {
            return true;
        }
        String kind = item.optString("kind", "") + " " + item.optString("type", "") + " " + item.optString("notificationType", "");
        String title = item.optString("title", "");
        String combined = (kind + " " + title).toLowerCase(Locale.ROOT);
        return combined.contains("favoritedish")
                || combined.contains("favorite_dish")
                || combined.contains("favorite dish")
                || combined.contains("favoriete maaltijd")
                || combined.contains("favoriet gerecht")
                || combined.contains("favoriete gerechten");
    }

    private static JSONObject createSyntheticNotifPermission(
            Context context,
            JSONObject template,
            boolean enabled
    ) {
        JSONObject obj = new JSONObject();
        if (template != null) {
            Iterator<String> keys = template.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                try {
                    Object v = template.get(k);
                    if (v instanceof String) {
                        obj.put(k, v);
                    } else if (v instanceof Boolean) {
                        obj.put(k, v);
                    } else if (v instanceof Number) {
                        obj.put(k, v);
                    } else {
                        obj.put(k, JSONObject.NULL);
                    }
                } catch (JSONException ignored) {
                }
            }
        }
        try {
            if (!obj.has("__typename")) {
                obj.put("__typename", "NotificationPermission");
            }
            obj.put("id", SYNTHETIC_NOTIF_PERM_ID);
            obj.put("title", WidgetResources.getString(
                    context,
                    "quivr_fav_notif_perm_title",
                    "Favorite dishes"
            ));
            obj.put("explanation", WidgetResources.getString(
                    context,
                    "quivr_fav_notif_perm_explanation",
                    "Receive a notification when your favorite restaurant serves a favorited dish today."
            ));
            obj.put("enabled", enabled);
        } catch (JSONException ignored) {
        }
        return obj;
    }

    private static void captureFavoriteRestaurantFromRequest(Context context, JSONObject reqJson) {
        try {
            JSONObject vars = reqJson.optJSONObject("variables");
            if (vars == null) {
                return;
            }
            String favRestoId = "";
            JSONObject editSettings = vars.optJSONObject("editSettingsInput");
            if (editSettings != null && editSettings.has("favRestaurantId")) {
                favRestoId = editSettings.optString("favRestaurantId", "");
            } else if (vars.has("favRestaurantId")) {
                favRestoId = vars.optString("favRestaurantId", "");
            }
            if (favRestoId != null && !favRestoId.isEmpty() && !"null".equalsIgnoreCase(favRestoId)) {
                String name = "";
                for (MenuModels.RestaurantInfo info : WidgetPrefs.getCachedRestaurants(context)) {
                    if (favRestoId.equals(info.id)) {
                        name = info.name;
                        break;
                    }
                }
                WidgetPrefs.saveFavoriteRestaurant(context, favRestoId, name);
            }
        } catch (Throwable ignored) {
        }
    }

    private static String resolveDishNameFromCachedMenus(Context context, String dishId) {
        if (dishId == null || dishId.isEmpty()) {
            return "";
        }
        for (MenuModels.RestaurantInfo info : WidgetPrefs.getCachedRestaurants(context)) {
            MenuModels.RestaurantMenu menu = WidgetPrefs.getCachedRestaurantMenu(context, info.id);
            if (menu == null) continue;
            for (MenuModels.DishItem dish : menu.dishes) {
                if (dishId.equals(dish.id) && !dish.name.isEmpty()) {
                    return dish.name;
                }
            }
        }
        return "";
    }

    /**
     * Extracts the selection set inside `{ ... }` immediately following a GraphQL field call,
     * or returns null if the field has no selection set (scalar return).
     */
    private static String extractFieldSelectionSet(String query, String fieldName) {
        if (query == null || query.isEmpty() || fieldName == null || fieldName.isEmpty()) {
            return null;
        }
        Pattern pattern = Pattern.compile("\\b" + Pattern.quote(fieldName) + "\\s*(?:\\([^)]*\\))?\\s*\\{");
        Matcher matcher = pattern.matcher(query);
        if (!matcher.find()) {
            return null;
        }
        int start = matcher.end();
        int depth = 1;
        int i = start;
        while (i < query.length() && depth > 0) {
            char c = query.charAt(i);
            if (c == '{') depth++;
            else if (c == '}') depth--;
            i++;
        }
        return depth == 0 ? query.substring(start, i - 1) : query.substring(start);
    }

    private static Response buildSyntheticOkResponse(Request request, String jsonBody) {
        byte[] bytes = jsonBody.getBytes(StandardCharsets.UTF_8);
        return new Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .header("Content-Type", "application/json; charset=utf-8")
                .header("Content-Length", String.valueOf(bytes.length))
                .body(ResponseBody.create(bytes, JSON_MEDIA_TYPE))
                .build();
    }
}
