package be.quivrmorphe.extension.quivr.favorites;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import be.quivrmorphe.extension.quivr.widget.WidgetResources;

/**
 * Persistent store for favorited menu items, dish metadata (for GraphQL mutation interception),
 * and daily favorite-dish notification settings.
 */
public final class FavoriteDishPrefs {
    private static final String PREFS_NAME = "quivr_favorite_dishes";

    private static final String KEY_FAVORITES_MAP = "favorite_dishes_map_json";
    private static final String KEY_REMOVED_SERVER_FAVS = "removed_server_favorites";
    private static final String KEY_DISH_META_MAP = "dish_meta_map_json";

    private static final String KEY_NOTIF_ENABLED = "notif_enabled";
    private static final String KEY_NOTIF_EXPLICIT = "notif_explicit";
    private static final String KEY_NOTIF_HOUR = "notif_hour";
    private static final String KEY_NOTIF_MINUTE = "notif_minute";
    private static final String KEY_SERVER_NOTIF_PERM_ID = "server_notif_perm_id";
    private static final String KEY_LAST_SETTINGS_JSON = "last_settings_json";

    private static final String KEY_LAST_NOTIFIED_DATE = "last_notified_date";
    private static final String KEY_LAST_NOTIFIED_FP = "last_notified_fingerprint";

    private static final int MAX_DISH_META_ENTRIES = 400;

    private static volatile boolean patchEnabledFlag = false;

    private FavoriteDishPrefs() {
    }

    public static final class DishMeta {
        public final String id;
        public final String name;
        public final boolean originalDaily;
        public final boolean originalFavorite;
        public final String rawJson;

        public DishMeta(
                String id,
                String name,
                boolean originalDaily,
                boolean originalFavorite,
                String rawJson
        ) {
            this.id = id == null ? "" : id;
            this.name = name == null ? "" : name.trim();
            this.originalDaily = originalDaily;
            this.originalFavorite = originalFavorite;
            this.rawJson = rawJson == null ? "" : rawJson;
        }
    }

    public static void markPatchEnabled() {
        patchEnabledFlag = true;
    }

    /**
     * Returns true when the Favorite menu items patch is installed in this APK.
     * Allows the Student menu widget patch to stay completely untouched if installed alone.
     */
    public static boolean isPatchEnabled(Context context) {
        if (patchEnabledFlag) {
            return true;
        }
        if (context == null) {
            return false;
        }
        if (WidgetResources.string(context, "quivr_fav_patch_marker") != 0) {
            patchEnabledFlag = true;
            return true;
        }
        return false;
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    /**
     * Canonicalizes a dish name so the same dish served across different days matches reliably.
     */
    public static String normalizeDishName(String raw) {
        if (raw == null) {
            return "";
        }
        String trimmed = raw.trim().replaceAll("\\s+", " ");
        return trimmed.toLowerCase(Locale.ROOT);
    }

    public static synchronized boolean isFavorite(Context context, String dishName) {
        String key = normalizeDishName(dishName);
        if (key.isEmpty() || context == null) {
            return false;
        }
        return loadFavoritesMap(context).has(key);
    }

    public static synchronized boolean setFavorite(Context context, String dishName, boolean favorite) {
        String key = normalizeDishName(dishName);
        if (key.isEmpty() || context == null) {
            return false;
        }
        JSONObject map = loadFavoritesMap(context);
        SharedPreferences p = prefs(context);
        Set<String> removed = new HashSet<>(p.getStringSet(KEY_REMOVED_SERVER_FAVS, Collections.<String>emptySet()));

        if (favorite) {
            try {
                map.put(key, dishName.trim().replaceAll("\\s+", " "));
            } catch (JSONException ignored) {
            }
            removed.remove(key);
        } else {
            map.remove(key);
            removed.add(key);
        }

        p.edit()
                .putString(KEY_FAVORITES_MAP, map.toString())
                .putStringSet(KEY_REMOVED_SERVER_FAVS, removed)
                .apply();
        return favorite;
    }

    public static synchronized boolean toggleFavorite(Context context, String dishName) {
        boolean next = !isFavorite(context, dishName);
        setFavorite(context, dishName, next);
        return next;
    }

    /**
     * Imports a server-side favorite flag without resurrecting dishes the user explicitly unfavorited.
     */
    public static synchronized void syncServerFavorite(Context context, String dishName, boolean serverFavorite) {
        if (!serverFavorite || context == null) {
            return;
        }
        String key = normalizeDishName(dishName);
        if (key.isEmpty()) {
            return;
        }
        SharedPreferences p = prefs(context);
        Set<String> removed = p.getStringSet(KEY_REMOVED_SERVER_FAVS, Collections.<String>emptySet());
        if (removed.contains(key)) {
            return;
        }
        JSONObject map = loadFavoritesMap(context);
        if (!map.has(key)) {
            try {
                map.put(key, dishName.trim().replaceAll("\\s+", " "));
                p.edit().putString(KEY_FAVORITES_MAP, map.toString()).apply();
            } catch (JSONException ignored) {
            }
        }
    }

    public static synchronized Set<String> getFavoriteDishKeys(Context context) {
        if (context == null) {
            return Collections.emptySet();
        }
        JSONObject map = loadFavoritesMap(context);
        Set<String> result = new HashSet<>();
        Iterator<String> keys = map.keys();
        while (keys.hasNext()) {
            result.add(keys.next());
        }
        return result;
    }

    public static synchronized List<String> getFavoriteDishDisplayNames(Context context) {
        if (context == null) {
            return Collections.emptyList();
        }
        JSONObject map = loadFavoritesMap(context);
        List<String> list = new ArrayList<>();
        Iterator<String> keys = map.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            String display = map.optString(key, key);
            if (!display.isEmpty()) {
                list.add(display);
            }
        }
        Collections.sort(list, new Comparator<String>() {
            @Override
            public int compare(String a, String b) {
                return a.compareToIgnoreCase(b);
            }
        });
        return list;
    }

    private static JSONObject loadFavoritesMap(Context context) {
        String raw = prefs(context).getString(KEY_FAVORITES_MAP, "");
        if (raw.isEmpty()) {
            return new JSONObject();
        }
        try {
            return new JSONObject(raw);
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    public static synchronized void saveDishMetaBatch(Context context, List<DishMeta> metas) {
        if (context == null || metas == null || metas.isEmpty()) {
            return;
        }
        JSONObject map = loadDishMetaMap(context);
        long now = System.currentTimeMillis();
        for (DishMeta meta : metas) {
            if (meta == null || meta.id.isEmpty() || meta.name.isEmpty()) {
                continue;
            }
            try {
                JSONObject entry = new JSONObject();
                entry.put("name", meta.name);
                entry.put("daily", meta.originalDaily);
                entry.put("fav", meta.originalFavorite);
                entry.put("raw", meta.rawJson);
                entry.put("ts", now);
                map.put(meta.id, entry);
            } catch (JSONException ignored) {
            }
        }

        // Trim oldest entries if cache grows past cap.
        if (map.length() > MAX_DISH_META_ENTRIES) {
            List<String> ids = new ArrayList<>();
            Iterator<String> it = map.keys();
            while (it.hasNext()) {
                ids.add(it.next());
            }
            final JSONObject finalMap = map;
            Collections.sort(ids, new Comparator<String>() {
                @Override
                public int compare(String a, String b) {
                    JSONObject oa = finalMap.optJSONObject(a);
                    JSONObject ob = finalMap.optJSONObject(b);
                    long ta = oa != null ? oa.optLong("ts", 0L) : 0L;
                    long tb = ob != null ? ob.optLong("ts", 0L) : 0L;
                    return Long.compare(ta, tb);
                }
            });
            int toRemove = map.length() - MAX_DISH_META_ENTRIES;
            for (int i = 0; i < toRemove && i < ids.size(); i++) {
                map.remove(ids.get(i));
            }
        }

        prefs(context).edit().putString(KEY_DISH_META_MAP, map.toString()).apply();
    }

    public static synchronized DishMeta lookupDishMeta(Context context, String dishId) {
        if (context == null || dishId == null || dishId.isEmpty()) {
            return null;
        }
        JSONObject map = loadDishMetaMap(context);
        JSONObject entry = map.optJSONObject(dishId);
        if (entry == null) {
            return null;
        }
        return new DishMeta(
                dishId,
                entry.optString("name", ""),
                entry.optBoolean("daily", false),
                entry.optBoolean("fav", false),
                entry.optString("raw", "")
        );
    }

    private static JSONObject loadDishMetaMap(Context context) {
        String raw = prefs(context).getString(KEY_DISH_META_MAP, "");
        if (raw.isEmpty()) {
            return new JSONObject();
        }
        try {
            return new JSONObject(raw);
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    public static boolean isNotificationsEnabled(Context context) {
        if (context == null) {
            return false;
        }
        return prefs(context).getBoolean(KEY_NOTIF_ENABLED, true);
    }

    public static boolean hasExplicitNotificationPreference(Context context) {
        if (context == null) {
            return false;
        }
        return prefs(context).getBoolean(KEY_NOTIF_EXPLICIT, false);
    }

    public static void setNotificationsEnabled(Context context, boolean enabled) {
        if (context == null) {
            return;
        }
        prefs(context).edit()
                .putBoolean(KEY_NOTIF_ENABLED, enabled)
                .putBoolean(KEY_NOTIF_EXPLICIT, true)
                .apply();
    }

    public static void initNotificationsEnabledIfUnset(Context context, boolean enabled) {
        if (context == null || hasExplicitNotificationPreference(context)) {
            return;
        }
        prefs(context).edit()
                .putBoolean(KEY_NOTIF_ENABLED, enabled)
                .apply();
    }

    public static int getNotificationHour(Context context) {
        if (context == null) {
            return 9;
        }
        return prefs(context).getInt(KEY_NOTIF_HOUR, 9);
    }

    public static int getNotificationMinute(Context context) {
        if (context == null) {
            return 0;
        }
        return prefs(context).getInt(KEY_NOTIF_MINUTE, 0);
    }

    public static void setNotificationTime(Context context, int hour, int minute) {
        if (context == null) {
            return;
        }
        int safeHour = Math.max(0, Math.min(23, hour));
        int safeMinute = Math.max(0, Math.min(59, minute));
        prefs(context).edit()
                .putInt(KEY_NOTIF_HOUR, safeHour)
                .putInt(KEY_NOTIF_MINUTE, safeMinute)
                .apply();
    }

    public static String getServerNotifPermId(Context context) {
        if (context == null) {
            return "";
        }
        return prefs(context).getString(KEY_SERVER_NOTIF_PERM_ID, "");
    }

    public static void setServerNotifPermId(Context context, String id) {
        if (context == null || id == null || id.isEmpty()) {
            return;
        }
        prefs(context).edit().putString(KEY_SERVER_NOTIF_PERM_ID, id).apply();
    }

    public static void saveLastSettingsJson(Context context, String json) {
        if (context == null || json == null || json.isEmpty()) {
            return;
        }
        prefs(context).edit().putString(KEY_LAST_SETTINGS_JSON, json).apply();
    }

    public static String getLastSettingsJson(Context context) {
        if (context == null) {
            return "";
        }
        return prefs(context).getString(KEY_LAST_SETTINGS_JSON, "");
    }

    public static boolean wasNotifiedToday(Context context, String isoDate, String fingerprint) {
        if (context == null || isoDate == null || isoDate.isEmpty()) {
            return false;
        }
        SharedPreferences p = prefs(context);
        String lastDate = p.getString(KEY_LAST_NOTIFIED_DATE, "");
        if (!isoDate.equals(lastDate)) {
            return false;
        }
        if (fingerprint == null || fingerprint.isEmpty()) {
            return true;
        }
        String lastFp = p.getString(KEY_LAST_NOTIFIED_FP, "");
        return fingerprint.equals(lastFp);
    }

    public static boolean hasAnyNotificationToday(Context context, String isoDate) {
        if (context == null || isoDate == null || isoDate.isEmpty()) {
            return false;
        }
        return isoDate.equals(prefs(context).getString(KEY_LAST_NOTIFIED_DATE, ""));
    }

    public static void markNotifiedToday(Context context, String isoDate, String fingerprint) {
        if (context == null || isoDate == null || isoDate.isEmpty()) {
            return;
        }
        prefs(context).edit()
                .putString(KEY_LAST_NOTIFIED_DATE, isoDate)
                .putString(KEY_LAST_NOTIFIED_FP, fingerprint == null ? "" : fingerprint)
                .apply();
    }

    public static void clearNotifiedToday(Context context) {
        if (context == null) {
            return;
        }
        prefs(context).edit()
                .remove(KEY_LAST_NOTIFIED_DATE)
                .remove(KEY_LAST_NOTIFIED_FP)
                .apply();
    }
}
