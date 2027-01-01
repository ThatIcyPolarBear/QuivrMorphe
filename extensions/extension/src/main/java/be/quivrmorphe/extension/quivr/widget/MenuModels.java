package be.quivrmorphe.extension.quivr.widget;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import be.quivrmorphe.extension.quivr.favorites.FavoriteDishPrefs;

/**
 * Data models and JSON serialization for Quivr student restaurants and menus.
 */
public final class MenuModels {
    private MenuModels() {
    }

    public static final class OpeningRange {
        public final String openFrom;
        public final String openUntil;

        public OpeningRange(String openFrom, String openUntil) {
            this.openFrom = openFrom == null ? "" : openFrom;
            this.openUntil = openUntil == null ? "" : openUntil;
        }

        public JSONObject toJson() throws JSONException {
            JSONObject obj = new JSONObject();
            obj.put("openFrom", openFrom);
            obj.put("openUntil", openUntil);
            return obj;
        }

        public static OpeningRange fromJson(JSONObject obj) {
            return new OpeningRange(
                    obj.optString("openFrom", ""),
                    obj.optString("openUntil", "")
            );
        }

        public String formatShort() {
            String from = extractTime(openFrom);
            String until = extractTime(openUntil);
            if (!from.isEmpty() && !until.isEmpty()) {
                return from + " – " + until;
            }
            if (!from.isEmpty()) {
                return from;
            }
            return until;
        }
    }

    public static final class DayOpeningHours {
        public final String day; // Normalized YYYY-MM-DD when available
        public final List<OpeningRange> ranges;

        public DayOpeningHours(String day, List<OpeningRange> ranges) {
            this.day = normalizeDate(day);
            this.ranges = ranges == null ? Collections.<OpeningRange>emptyList() : ranges;
        }

        public JSONObject toJson() throws JSONException {
            JSONObject obj = new JSONObject();
            obj.put("day", day);
            JSONArray arr = new JSONArray();
            for (OpeningRange r : ranges) {
                arr.put(r.toJson());
            }
            obj.put("data", arr);
            return obj;
        }

        public static DayOpeningHours fromJson(JSONObject obj) {
            List<OpeningRange> list = new ArrayList<>();
            JSONArray arr = obj.optJSONArray("data");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject item = arr.optJSONObject(i);
                    if (item != null) {
                        list.add(OpeningRange.fromJson(item));
                    }
                }
            }
            return new DayOpeningHours(obj.optString("day", ""), list);
        }

        public String formatRanges() {
            if (ranges.isEmpty()) {
                return "";
            }
            StringBuilder sb = new StringBuilder();
            for (OpeningRange r : ranges) {
                String formatted = r.formatShort();
                if (!formatted.isEmpty()) {
                    if (sb.length() > 0) {
                        sb.append(", ");
                    }
                    sb.append(formatted);
                }
            }
            return sb.toString();
        }
    }

    public static final class RestaurantInfo {
        public final String id;
        public final String name;
        public final List<DayOpeningHours> openingHours;

        public RestaurantInfo(String id, String name, List<DayOpeningHours> openingHours) {
            this.id = id == null ? "" : id;
            this.name = name == null ? "" : name;
            this.openingHours = openingHours == null
                    ? Collections.<DayOpeningHours>emptyList()
                    : openingHours;
        }

        public JSONObject toJson() throws JSONException {
            JSONObject obj = new JSONObject();
            obj.put("id", id);
            obj.put("name", name);
            JSONArray arr = new JSONArray();
            for (DayOpeningHours doh : openingHours) {
                arr.put(doh.toJson());
            }
            obj.put("openingHours", arr);
            return obj;
        }

        public static RestaurantInfo fromJson(JSONObject obj) {
            List<DayOpeningHours> hours = new ArrayList<>();
            JSONArray arr = obj.optJSONArray("openingHours");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject item = arr.optJSONObject(i);
                    if (item != null) {
                        hours.add(DayOpeningHours.fromJson(item));
                    }
                }
            }
            return new RestaurantInfo(
                    obj.optString("id", ""),
                    obj.optString("name", ""),
                    hours
            );
        }

        public String getOpeningHoursForDate(String isoDate) {
            if (isoDate == null || isoDate.isEmpty()) {
                return "";
            }
            for (DayOpeningHours doh : openingHours) {
                if (isoDate.equals(doh.day)) {
                    return doh.formatRanges();
                }
            }
            return "";
        }
    }

    public static final class DishItem {
        public final String id;
        public final String day; // Normalized YYYY-MM-DD (empty if date-agnostic fixed dish)
        public final String name;
        public final String priceText;
        public final boolean vegetarian;
        public final boolean vegan;
        public final boolean fixed;
        public final boolean daily;
        public final boolean favorite;

        public DishItem(
                String id,
                String day,
                String name,
                String priceText,
                boolean vegetarian,
                boolean vegan,
                boolean fixed,
                boolean daily
        ) {
            this(id, day, name, priceText, vegetarian, vegan, fixed, daily, false);
        }

        public DishItem(
                String id,
                String day,
                String name,
                String priceText,
                boolean vegetarian,
                boolean vegan,
                boolean fixed,
                boolean daily,
                boolean favorite
        ) {
            this.id = id == null ? "" : id;
            this.day = normalizeDate(day);
            this.name = name == null ? "" : name.trim();
            this.priceText = priceText == null ? "" : priceText.trim();
            this.vegetarian = vegetarian;
            this.vegan = vegan;
            this.fixed = fixed;
            this.daily = daily;
            this.favorite = favorite;
        }

        public JSONObject toJson() throws JSONException {
            JSONObject obj = new JSONObject();
            obj.put("id", id);
            obj.put("day", day);
            obj.put("name", name);
            obj.put("priceText", priceText);
            obj.put("vegetarian", vegetarian);
            obj.put("vegan", vegan);
            obj.put("fixed", fixed);
            obj.put("daily", daily);
            obj.put("favorite", favorite);
            return obj;
        }

        public static DishItem fromCachedJson(JSONObject obj) {
            return new DishItem(
                    obj.optString("id", ""),
                    obj.optString("day", ""),
                    obj.optString("name", ""),
                    obj.optString("priceText", ""),
                    obj.optBoolean("vegetarian", false),
                    obj.optBoolean("vegan", false),
                    obj.optBoolean("fixed", false),
                    obj.optBoolean("daily", false),
                    obj.optBoolean("favorite", false)
            );
        }

        public static DishItem fromGraphQlJson(JSONObject obj) {
            String id = obj.optString("id", "");
            String day = obj.isNull("day") ? "" : obj.optString("day", "");
            String name = obj.optString("name", "").trim();
            boolean vegetarian = obj.optBoolean("vegetarian", false);
            boolean vegan = obj.optBoolean("vegan", false);
            boolean fixed = obj.optBoolean("fixed", false);
            boolean daily = obj.optBoolean("daily", false);
            boolean favorite = obj.optBoolean("favorite", false);
            String priceText = formatDishPrice(obj);
            return new DishItem(id, day, name, priceText, vegetarian, vegan, fixed, daily, favorite);
        }
    }

    public static final class RestaurantMenu {
        public final RestaurantInfo info;
        public final List<DishItem> dishes;
        public final long updatedAtMs;

        public RestaurantMenu(RestaurantInfo info, List<DishItem> dishes, long updatedAtMs) {
            this.info = info;
            this.dishes = dishes == null ? Collections.<DishItem>emptyList() : dishes;
            this.updatedAtMs = updatedAtMs;
        }

        public JSONObject toJson() throws JSONException {
            JSONObject obj = new JSONObject();
            obj.put("info", info.toJson());
            JSONArray arr = new JSONArray();
            for (DishItem d : dishes) {
                arr.put(d.toJson());
            }
            obj.put("dishes", arr);
            obj.put("updatedAtMs", updatedAtMs);
            return obj;
        }

        public static RestaurantMenu fromCachedJson(JSONObject obj) {
            JSONObject infoObj = obj.optJSONObject("info");
            RestaurantInfo info = infoObj != null
                    ? RestaurantInfo.fromJson(infoObj)
                    : new RestaurantInfo("", "", Collections.<DayOpeningHours>emptyList());
            List<DishItem> dishes = new ArrayList<>();
            JSONArray arr = obj.optJSONArray("dishes");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject item = arr.optJSONObject(i);
                    if (item != null) {
                        dishes.add(DishItem.fromCachedJson(item));
                    }
                }
            }
            return new RestaurantMenu(info, dishes, obj.optLong("updatedAtMs", 0L));
        }

        public static RestaurantMenu fromGraphQlJson(JSONObject restaurantObj, long nowMs) {
            RestaurantInfo info = RestaurantInfo.fromJson(restaurantObj);
            List<DishItem> dishes = new ArrayList<>();
            JSONArray arr = restaurantObj.optJSONArray("dishes");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject item = arr.optJSONObject(i);
                    if (item != null) {
                        DishItem dish = DishItem.fromGraphQlJson(item);
                        if (!dish.name.isEmpty()) {
                            dishes.add(dish);
                        }
                    }
                }
            }
            return new RestaurantMenu(info, dishes, nowMs);
        }
    }

    public static final class WidgetRow {
        public static final int TYPE_HEADER = 0;
        public static final int TYPE_DISH = 1;

        public final int viewType;
        public final String headerTitle;
        public final DishItem dish;
        public final boolean isFavorite;

        private WidgetRow(int viewType, String headerTitle, DishItem dish, boolean isFavorite) {
            this.viewType = viewType;
            this.headerTitle = headerTitle;
            this.dish = dish;
            this.isFavorite = isFavorite;
        }

        public static WidgetRow header(String title) {
            return new WidgetRow(TYPE_HEADER, title, null, false);
        }

        public static WidgetRow dish(DishItem dish) {
            return new WidgetRow(TYPE_DISH, null, dish, false);
        }

        public static WidgetRow dish(DishItem dish, boolean isFavorite) {
            return new WidgetRow(TYPE_DISH, null, dish, isFavorite);
        }
    }

    public static List<WidgetRow> buildRowsForDay(
            RestaurantMenu menu,
            String isoDate,
            boolean showFixedDishes,
            boolean veggieFirst,
            String dailyHeader,
            String fixedHeader
    ) {
        return buildRowsForDay(menu, isoDate, showFixedDishes, veggieFirst, dailyHeader, fixedHeader, null, null);
    }

    public static List<WidgetRow> buildRowsForDay(
            RestaurantMenu menu,
            String isoDate,
            boolean showFixedDishes,
            boolean veggieFirst,
            String dailyHeader,
            String fixedHeader,
            Set<String> favoriteDishKeys,
            String favoritesHeader
    ) {
        if (menu == null || menu.dishes.isEmpty()) {
            return Collections.emptyList();
        }
        List<DishItem> favoriteList = new ArrayList<>();
        List<DishItem> dailyList = new ArrayList<>();
        List<DishItem> fixedList = new ArrayList<>();

        boolean hasFavoriteKeys = favoriteDishKeys != null && !favoriteDishKeys.isEmpty();

        for (DishItem dish : menu.dishes) {
            boolean matchesDate = isoDate.equals(dish.day) || (dish.fixed && dish.day.isEmpty());
            if (!matchesDate) {
                continue;
            }
            boolean isFixedOnly = dish.fixed && !dish.daily;
            if (isFixedOnly && !showFixedDishes) {
                continue;
            }
            if (hasFavoriteKeys && favoriteDishKeys.contains(FavoriteDishPrefs.normalizeDishName(dish.name))) {
                favoriteList.add(dish);
            } else if (isFixedOnly) {
                fixedList.add(dish);
            } else {
                dailyList.add(dish);
            }
        }

        if (veggieFirst) {
            Comparator<DishItem> vegComparator = new Comparator<DishItem>() {
                @Override
                public int compare(DishItem a, DishItem b) {
                    int scoreA = a.vegan ? 2 : (a.vegetarian ? 1 : 0);
                    int scoreB = b.vegan ? 2 : (b.vegetarian ? 1 : 0);
                    return Integer.compare(scoreB, scoreA);
                }
            };
            Collections.sort(favoriteList, vegComparator);
            Collections.sort(dailyList, vegComparator);
            Collections.sort(fixedList, vegComparator);
        }

        List<WidgetRow> rows = new ArrayList<>();
        int nonEmptySections = (favoriteList.isEmpty() ? 0 : 1)
                + (dailyList.isEmpty() ? 0 : 1)
                + (fixedList.isEmpty() ? 0 : 1);
        boolean showSectionHeaders = nonEmptySections > 1;

        if (!favoriteList.isEmpty()) {
            if (showSectionHeaders && favoritesHeader != null && !favoritesHeader.isEmpty()) {
                rows.add(WidgetRow.header(favoritesHeader));
            }
            for (DishItem d : favoriteList) {
                rows.add(WidgetRow.dish(d, true));
            }
        }
        if (!dailyList.isEmpty()) {
            if (showSectionHeaders) {
                rows.add(WidgetRow.header(dailyHeader));
            }
            for (DishItem d : dailyList) {
                rows.add(WidgetRow.dish(d, false));
            }
        }
        if (!fixedList.isEmpty()) {
            if (showSectionHeaders) {
                rows.add(WidgetRow.header(fixedHeader));
            }
            for (DishItem d : fixedList) {
                rows.add(WidgetRow.dish(d, false));
            }
        }
        return rows;
    }

    public static String serializeRestaurants(List<RestaurantInfo> restaurants) {
        JSONArray arr = new JSONArray();
        if (restaurants != null) {
            for (RestaurantInfo r : restaurants) {
                try {
                    arr.put(r.toJson());
                } catch (JSONException ignored) {
                }
            }
        }
        return arr.toString();
    }

    public static List<RestaurantInfo> parseCachedRestaurants(String json) {
        if (json == null || json.isEmpty()) {
            return Collections.emptyList();
        }
        List<RestaurantInfo> result = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject obj = arr.optJSONObject(i);
                if (obj != null) {
                    RestaurantInfo info = RestaurantInfo.fromJson(obj);
                    if (!info.id.isEmpty() && !info.name.isEmpty()) {
                        result.add(info);
                    }
                }
            }
        } catch (JSONException ignored) {
        }
        return result;
    }

    public static String normalizeDate(String raw) {
        if (raw == null) {
            return "";
        }
        String trimmed = raw.trim();
        if (trimmed.length() >= 10 && trimmed.charAt(4) == '-' && trimmed.charAt(7) == '-') {
            return trimmed.substring(0, 10);
        }
        return trimmed;
    }

    public static String extractTime(String raw) {
        if (raw == null) {
            return "";
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            return "";
        }
        int tIdx = trimmed.indexOf('T');
        if (tIdx >= 0 && trimmed.length() >= tIdx + 6) {
            return trimmed.substring(tIdx + 1, tIdx + 6);
        }
        if (trimmed.length() >= 5 && trimmed.charAt(2) == ':') {
            return trimmed.substring(0, 5);
        }
        return trimmed;
    }

    private static String formatDishPrice(JSONObject dishObj) {
        // Prefer student/discounted price if explicitly provided, else format prices array/value.
        String discounted = formatSinglePriceValue(dishObj.opt("discountedPrice"));
        Object pricesRaw = dishObj.opt("prices");

        List<String> formattedPrices = new ArrayList<>();
        if (pricesRaw instanceof JSONArray) {
            JSONArray arr = (JSONArray) pricesRaw;
            for (int i = 0; i < arr.length(); i++) {
                String p = formatSinglePriceValue(arr.opt(i));
                if (!p.isEmpty() && !formattedPrices.contains(p)) {
                    formattedPrices.add(p);
                }
            }
        } else {
            String single = formatSinglePriceValue(pricesRaw);
            if (!single.isEmpty()) {
                formattedPrices.add(single);
            }
        }

        if (!discounted.isEmpty()) {
            return discounted;
        }
        if (formattedPrices.isEmpty()) {
            return "";
        }
        if (formattedPrices.size() == 1) {
            return formattedPrices.get(0);
        }
        // Show lowest/student price first, or compact range if 2 prices.
        return formattedPrices.get(0) + " / " + formattedPrices.get(1);
    }

    private static String formatSinglePriceValue(Object raw) {
        if (raw == null || raw == JSONObject.NULL) {
            return "";
        }
        if (raw instanceof Number) {
            double val = ((Number) raw).doubleValue();
            if (val <= 0.0) {
                return "";
            }
            return String.format(Locale.US, "€ %.2f", val).replace('.', ',');
        }
        if (raw instanceof JSONObject) {
            JSONObject o = (JSONObject) raw;
            String candidate = formatSinglePriceValue(o.opt("student"));
            if (!candidate.isEmpty()) return candidate;
            candidate = formatSinglePriceValue(o.opt("price"));
            if (!candidate.isEmpty()) return candidate;
            candidate = formatSinglePriceValue(o.opt("amount"));
            if (!candidate.isEmpty()) return candidate;
            return "";
        }
        String s = String.valueOf(raw).trim();
        if (s.isEmpty() || "null".equalsIgnoreCase(s)) {
            return "";
        }
        if (s.contains("€")) {
            return s;
        }
        try {
            double val = Double.parseDouble(s.replace(',', '.'));
            if (val <= 0.0) {
                return "";
            }
            return String.format(Locale.US, "€ %.2f", val).replace('.', ',');
        } catch (NumberFormatException ignored) {
            return s;
        }
    }
}
