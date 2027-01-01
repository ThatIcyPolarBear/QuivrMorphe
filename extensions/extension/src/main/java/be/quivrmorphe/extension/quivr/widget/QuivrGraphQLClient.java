package be.quivrmorphe.extension.quivr.widget;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Lightweight GraphQL client matching Quivr's RestaurantList and RestaurantDetail operations.
 */
public final class QuivrGraphQLClient {
    private static final String TAG = "QuivrMenuWidget";
    private static final int CONNECT_TIMEOUT_MS = 4500;
    private static final int READ_TIMEOUT_MS = 5000;

    private static final String QUERY_RESTAURANT_LIST =
            "query RestaurantList { "
                    + "restaurants { "
                    + "id name "
                    + "openingHours { data { openFrom openUntil } day } "
                    + "} "
                    + "}";

    private static final String QUERY_RESTAURANT_DETAIL =
            "query RestaurantDetail($ids: [ID!], $timeRange: TimeRangeInput) { "
                    + "restaurants(ids: $ids) { "
                    + "id name "
                    + "dishes(timeRange: $timeRange) { "
                    + "id day name prices discountedPrice imageUrl vegetarian vegan fixed allergens daily favorite "
                    + "} "
                    + "openingHours(timeRange: $timeRange) { data { openFrom openUntil } day } "
                    + "} "
                    + "}";

    public static final class FetchResult<T> {
        public final T data;
        public final String error;
        public final boolean authRequired;

        private FetchResult(T data, String error, boolean authRequired) {
            this.data = data;
            this.error = error;
            this.authRequired = authRequired;
        }

        public static <T> FetchResult<T> ok(T data) {
            return new FetchResult<>(data, null, false);
        }

        public static <T> FetchResult<T> authError(String error) {
            return new FetchResult<>(null, error, true);
        }

        public static <T> FetchResult<T> failure(String error) {
            return new FetchResult<>(null, error, false);
        }
    }

    private QuivrGraphQLClient() {
    }

    public static FetchResult<List<MenuModels.RestaurantInfo>> fetchRestaurantList(Context context) {
        if (!WidgetPrefs.hasCredentials(context)) {
            return FetchResult.authError("Not signed in");
        }
        try {
            JSONObject payload = new JSONObject();
            payload.put("operationName", "RestaurantList");
            payload.put("query", QUERY_RESTAURANT_LIST);
            payload.put("variables", new JSONObject());

            FetchResult<JSONObject> resp = executeGraphQl(context, payload);
            if (resp.data == null) {
                return resp.authRequired
                        ? FetchResult.<List<MenuModels.RestaurantInfo>>authError(resp.error)
                        : FetchResult.<List<MenuModels.RestaurantInfo>>failure(resp.error);
            }

            JSONObject dataObj = resp.data.optJSONObject("data");
            JSONArray restaurantsArr = dataObj != null ? dataObj.optJSONArray("restaurants") : null;
            List<MenuModels.RestaurantInfo> list = new ArrayList<>();
            if (restaurantsArr != null) {
                for (int i = 0; i < restaurantsArr.length(); i++) {
                    JSONObject item = restaurantsArr.optJSONObject(i);
                    if (item != null) {
                        MenuModels.RestaurantInfo info = MenuModels.RestaurantInfo.fromJson(item);
                        if (!info.id.isEmpty() && !info.name.isEmpty()) {
                            list.add(info);
                        }
                    }
                }
            }
            if (!list.isEmpty()) {
                WidgetPrefs.saveRestaurants(context, list);
            }
            return FetchResult.ok(list);
        } catch (Exception e) {
            Log.w(TAG, "fetchRestaurantList failed", e);
            return FetchResult.failure(e.getMessage());
        }
    }

    public static FetchResult<MenuModels.RestaurantMenu> fetchRestaurantMenu(
            Context context,
            String restaurantId
    ) {
        if (restaurantId == null || restaurantId.isEmpty()) {
            return FetchResult.failure("No restaurant selected");
        }
        if (!WidgetPrefs.hasCredentials(context)) {
            return FetchResult.authError("Not signed in");
        }
        try {
            Calendar startCal = Calendar.getInstance();
            startCal.add(Calendar.DAY_OF_YEAR, -1);
            setStartOfDay(startCal);

            Calendar endCal = Calendar.getInstance();
            endCal.add(Calendar.DAY_OF_YEAR, 10);
            setEndOfDay(endCal);

            JSONObject timeRange = new JSONObject();
            timeRange.put("startTime", formatIsoOffset(startCal));
            timeRange.put("endTime", formatIsoOffset(endCal));

            JSONArray ids = new JSONArray();
            ids.put(restaurantId);

            JSONObject variables = new JSONObject();
            variables.put("ids", ids);
            variables.put("timeRange", timeRange);

            JSONObject payload = new JSONObject();
            payload.put("operationName", "RestaurantDetail");
            payload.put("query", QUERY_RESTAURANT_DETAIL);
            payload.put("variables", variables);

            FetchResult<JSONObject> resp = executeGraphQl(context, payload);
            if (resp.data == null) {
                return resp.authRequired
                        ? FetchResult.<MenuModels.RestaurantMenu>authError(resp.error)
                        : FetchResult.<MenuModels.RestaurantMenu>failure(resp.error);
            }

            JSONObject dataObj = resp.data.optJSONObject("data");
            JSONArray restaurantsArr = dataObj != null ? dataObj.optJSONArray("restaurants") : null;
            if (restaurantsArr == null || restaurantsArr.length() == 0) {
                return FetchResult.failure("Restaurant not found");
            }

            JSONObject restaurantObj = restaurantsArr.optJSONObject(0);
            if (restaurantObj == null) {
                return FetchResult.failure("Invalid restaurant response");
            }

            MenuModels.RestaurantMenu menu =
                    MenuModels.RestaurantMenu.fromGraphQlJson(restaurantObj, System.currentTimeMillis());
            WidgetPrefs.saveRestaurantMenu(context, menu);
            return FetchResult.ok(menu);
        } catch (Exception e) {
            Log.w(TAG, "fetchRestaurantMenu failed", e);
            return FetchResult.failure(e.getMessage());
        }
    }

    private static FetchResult<JSONObject> executeGraphQl(Context context, JSONObject payload) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(WidgetPrefs.getGraphQlUrl(context));
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setDoOutput(true);
            conn.setDoInput(true);

            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("Accept-Language", WidgetPrefs.getAcceptLanguage(context));
            conn.setRequestProperty("uid", WidgetPrefs.getUid(context));
            conn.setRequestProperty("client", WidgetPrefs.getClient(context));
            conn.setRequestProperty("access-token", WidgetPrefs.getAccessToken(context));

            String xQuivr = WidgetPrefs.getXQuivr(context);
            if (xQuivr.isEmpty()) {
                xQuivr = buildDefaultXQuivrHeader(context);
            }
            if (!xQuivr.isEmpty()) {
                conn.setRequestProperty("X-Quivr", xQuivr);
            }
            String xQuivrMode = WidgetPrefs.getXQuivrMode(context);
            if (!xQuivrMode.isEmpty()) {
                conn.setRequestProperty("X-Quivr-Mode", xQuivrMode);
            }

            byte[] bodyBytes = payload.toString().getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(bodyBytes);
            }

            int code = conn.getResponseCode();

            // Persist rotated devise_token_auth tokens when returned.
            WidgetPrefs.updateRotatedAuthHeaders(
                    context,
                    conn.getHeaderField("access-token"),
                    conn.getHeaderField("client"),
                    conn.getHeaderField("uid")
            );

            InputStream stream = (code >= 200 && code < 300)
                    ? conn.getInputStream()
                    : conn.getErrorStream();
            String responseText = readAll(stream);

            if (code == 401 || code == 403) {
                return FetchResult.authError("HTTP " + code);
            }
            if (code < 200 || code >= 300) {
                return FetchResult.failure("HTTP " + code);
            }

            JSONObject json = new JSONObject(responseText);
            JSONArray errors = json.optJSONArray("errors");
            if (errors != null && errors.length() > 0 && json.isNull("data")) {
                String msg = errors.optJSONObject(0) != null
                        ? errors.optJSONObject(0).optString("message", "GraphQL error")
                        : "GraphQL error";
                String lower = msg.toLowerCase(Locale.US);
                if (lower.contains("sign in") || lower.contains("unauthenticated") || lower.contains("unauthorized")) {
                    return FetchResult.authError(msg);
                }
                return FetchResult.failure(msg);
            }
            return FetchResult.ok(json);
        } catch (JSONException e) {
            return FetchResult.failure("Parse error");
        } catch (Exception e) {
            return FetchResult.failure(e.getMessage() != null ? e.getMessage() : "Network error");
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private static String readAll(InputStream stream) throws Exception {
        if (stream == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line);
            }
        }
        return sb.toString();
    }

    private static String buildDefaultXQuivrHeader(Context context) {
        try {
            PackageInfo pi = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            String versionName = pi.versionName != null ? pi.versionName : "9.2.3";
            long versionCode = Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
            return "Android/" + versionName + "/" + versionCode;
        } catch (Exception e) {
            return "Android/9.2.3/1569";
        }
    }

    private static void setStartOfDay(Calendar cal) {
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
    }

    private static void setEndOfDay(Calendar cal) {
        cal.set(Calendar.HOUR_OF_DAY, 23);
        cal.set(Calendar.MINUTE, 59);
        cal.set(Calendar.SECOND, 59);
        cal.set(Calendar.MILLISECOND, 999);
    }

    private static String formatIsoOffset(Calendar cal) {
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US);
        sdf.setTimeZone(cal.getTimeZone());
        String base = sdf.format(cal.getTime());

        TimeZone tz = cal.getTimeZone();
        int offsetMs = tz.getOffset(cal.getTimeInMillis());
        int totalMinutes = offsetMs / 60000;
        char sign = totalMinutes >= 0 ? '+' : '-';
        int absMin = Math.abs(totalMinutes);
        return String.format(Locale.US, "%s%c%02d:%02d", base, sign, absMin / 60, absMin % 60);
    }
}
