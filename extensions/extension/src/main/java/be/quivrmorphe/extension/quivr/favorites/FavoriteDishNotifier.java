package be.quivrmorphe.extension.quivr.favorites;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.util.Log;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import be.quivrmorphe.extension.quivr.widget.MenuModels;
import be.quivrmorphe.extension.quivr.widget.QuivrGraphQLClient;
import be.quivrmorphe.extension.quivr.widget.WidgetPrefs;
import be.quivrmorphe.extension.quivr.widget.WidgetResources;

/**
 * Checks whether the user's favorite restaurant serves any favorited dish today
 * and posts a local Android notification (with deduplication and quick-mute action).
 */
public final class FavoriteDishNotifier {
    private static final String TAG = "QuivrFavDishes";
    public static final String CHANNEL_ID = "quivr_favorite_dishes";
    public static final int NOTIFICATION_ID = 49102;

    private FavoriteDishNotifier() {
    }

    public static void ensureNotificationChannel(Context context) {
        if (context == null || Build.VERSION.SDK_INT < 26) {
            return;
        }
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) {
            return;
        }
        String name = WidgetResources.getString(context, "quivr_fav_notif_channel_name", "Favorite dishes");
        String desc = WidgetResources.getString(
                context,
                "quivr_fav_notif_channel_desc",
                "Alerts when your favorite restaurant serves a favorited dish today"
        );
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                name,
                NotificationManager.IMPORTANCE_DEFAULT
        );
        channel.setDescription(desc);
        nm.createNotificationChannel(channel);
    }

    public static boolean hasNotificationPermission(Context context) {
        if (context == null) {
            return false;
        }
        if (Build.VERSION.SDK_INT >= 33) {
            return context.checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                    == PackageManager.PERMISSION_GRANTED;
        }
        return true;
    }

    public static void cancelNotification(Context context) {
        if (context == null) {
            return;
        }
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.cancel(NOTIFICATION_ID);
        }
    }

    /**
     * Finds all favorited dishes served today in the given menu.
     * Date-agnostic fixed dishes are only matched if the restaurant appears open today
     * (has opening hours today or at least one dated dish for today).
     */
    public static List<MenuModels.DishItem> findTodaysFavoriteDishes(
            Context context,
            MenuModels.RestaurantMenu menu,
            String todayIso
    ) {
        if (context == null || menu == null || menu.dishes.isEmpty() || todayIso == null || todayIso.isEmpty()) {
            return Collections.emptyList();
        }
        Set<String> favKeys = FavoriteDishPrefs.getFavoriteDishKeys(context);
        if (favKeys.isEmpty()) {
            return Collections.emptyList();
        }

        boolean hasDatedDishToday = false;
        for (MenuModels.DishItem dish : menu.dishes) {
            if (todayIso.equals(dish.day)) {
                hasDatedDishToday = true;
                break;
            }
        }
        boolean hasOpeningHoursToday = menu.info != null
                && !menu.info.getOpeningHoursForDate(todayIso).isEmpty();
        boolean restaurantOpenToday = hasDatedDishToday || hasOpeningHoursToday;

        List<MenuModels.DishItem> matched = new ArrayList<>();
        Set<String> seenKeys = new HashSet<>();
        for (MenuModels.DishItem dish : menu.dishes) {
            boolean servedToday = todayIso.equals(dish.day)
                    || (dish.fixed && dish.day.isEmpty() && restaurantOpenToday);
            if (!servedToday) {
                continue;
            }
            String key = FavoriteDishPrefs.normalizeDishName(dish.name);
            if (favKeys.contains(key) && seenKeys.add(key)) {
                matched.add(dish);
            }
        }
        return matched;
    }

    /**
     * Evaluates a menu and pushes a notification if it belongs to the user's favorite restaurant
     * and contains one or more favorited dishes today.
     *
     * @param force when true, bypasses the once-per-day deduplication check (used for manual "Check now").
     * @return number of matched favorite dishes that triggered a notification (0 if skipped/none).
     */
    public static int checkAndNotifyFromMenu(
            Context context,
            MenuModels.RestaurantMenu menu,
            boolean force
    ) {
        if (context == null || menu == null || menu.info == null) {
            return 0;
        }
        if (!FavoriteDishPrefs.isPatchEnabled(context)) {
            return 0;
        }
        if (!force && !FavoriteDishPrefs.isNotificationsEnabled(context)) {
            return 0;
        }
        String favRestoId = WidgetPrefs.getFavoriteRestaurantId(context);
        if (favRestoId == null || favRestoId.isEmpty() || !favRestoId.equals(menu.info.id)) {
            return 0;
        }

        String todayIso = WidgetPrefs.todayStamp();
        List<MenuModels.DishItem> matched = findTodaysFavoriteDishes(context, menu, todayIso);
        if (matched.isEmpty()) {
            return 0;
        }

        String fingerprint = buildFingerprint(favRestoId, matched);
        if (!force && FavoriteDishPrefs.wasNotifiedToday(context, todayIso, fingerprint)) {
            return 0;
        }

        if (!hasNotificationPermission(context)) {
            Log.w(TAG, "POST_NOTIFICATIONS not granted; skipping favorite dish alert.");
            return 0;
        }

        String restaurantName = menu.info.name;
        if (restaurantName == null || restaurantName.isEmpty()) {
            restaurantName = WidgetPrefs.getFavoriteRestaurantName(context);
        }
        if (restaurantName == null || restaurantName.isEmpty()) {
            restaurantName = "Quivr";
        }

        postNotification(context, restaurantName, matched);
        FavoriteDishPrefs.markNotifiedToday(context, todayIso, fingerprint);
        return matched.size();
    }

    /**
     * Fetches the user's favorite restaurant menu from Quivr GraphQL and checks today's dishes.
     */
    public static int fetchAndCheckNow(Context context, boolean force) {
        if (context == null || !FavoriteDishPrefs.isPatchEnabled(context)) {
            return 0;
        }
        if (!force && !FavoriteDishPrefs.isNotificationsEnabled(context)) {
            return 0;
        }
        if (FavoriteDishPrefs.getFavoriteDishKeys(context).isEmpty()) {
            return 0;
        }
        String favRestoId = WidgetPrefs.getFavoriteRestaurantId(context);
        if (favRestoId == null || favRestoId.isEmpty()) {
            return 0;
        }

        MenuModels.RestaurantMenu menu = null;
        if (WidgetPrefs.hasCredentials(context)) {
            QuivrGraphQLClient.FetchResult<MenuModels.RestaurantMenu> res =
                    QuivrGraphQLClient.fetchRestaurantMenu(context, favRestoId);
            if (res.data != null) {
                menu = res.data;
            }
        }
        if (menu == null) {
            menu = WidgetPrefs.getCachedRestaurantMenu(context, favRestoId);
        }
        if (menu == null) {
            return 0;
        }
        return checkAndNotifyFromMenu(context, menu, force);
    }

    private static String buildFingerprint(String restaurantId, List<MenuModels.DishItem> matched) {
        List<String> keys = new ArrayList<>(matched.size());
        for (MenuModels.DishItem d : matched) {
            keys.add(FavoriteDishPrefs.normalizeDishName(d.name));
        }
        Collections.sort(keys);
        StringBuilder sb = new StringBuilder(restaurantId).append('|');
        for (int i = 0; i < keys.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(keys.get(i));
        }
        return sb.toString();
    }

    @SuppressLint("NotificationPermission")
    private static void postNotification(
            Context context,
            String restaurantName,
            List<MenuModels.DishItem> matched
    ) {
        ensureNotificationChannel(context);
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) {
            return;
        }

        String title;
        if (matched.size() == 1) {
            String fmt = WidgetResources.getString(
                    context,
                    "quivr_fav_notif_title_single",
                    "Favorite dish at %s!"
            );
            title = safeFormat(fmt, restaurantName);
        } else {
            String fmt = WidgetResources.getString(
                    context,
                    "quivr_fav_notif_title_multi",
                    "%1$d favorite dishes at %2$s!"
            );
            title = safeFormatMulti(fmt, matched.size(), restaurantName);
        }

        StringBuilder shortSummary = new StringBuilder();
        StringBuilder bigText = new StringBuilder();
        for (int i = 0; i < matched.size(); i++) {
            MenuModels.DishItem d = matched.get(i);
            if (i > 0) {
                shortSummary.append(", ");
                bigText.append('\n');
            }
            shortSummary.append(d.name);
            bigText.append("★ ").append(d.name);
            if (d.priceText != null && !d.priceText.isEmpty()) {
                bigText.append(" (").append(d.priceText).append(')');
            }
        }

        Intent launchIntent = context.getPackageManager().getLaunchIntentForPackage(context.getPackageName());
        if (launchIntent == null) {
            launchIntent = new Intent();
            launchIntent.setClassName(context.getPackageName(), "be.kulapp.mobile.MainActivity");
        }
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent contentPi = PendingIntent.getActivity(
                context,
                NOTIFICATION_ID,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        Intent manageIntent = new Intent(context, FavoriteDishesActivity.class);
        manageIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent managePi = PendingIntent.getActivity(
                context,
                NOTIFICATION_ID + 1,
                manageIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        Intent muteIntent = new Intent(context, FavoriteDishActionReceiver.class);
        muteIntent.setAction(FavoriteDishActionReceiver.ACTION_DISABLE_NOTIFICATIONS);
        PendingIntent mutePi = PendingIntent.getBroadcast(
                context,
                NOTIFICATION_ID + 2,
                muteIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        int smallIcon = WidgetResources.drawable(context, "quivr_fav_ic_notification");
        if (smallIcon == 0) {
            smallIcon = context.getApplicationInfo().icon;
        }

        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(context, CHANNEL_ID)
                : new Notification.Builder(context);

        builder.setSmallIcon(smallIcon)
                .setContentTitle(title)
                .setContentText(shortSummary.toString())
                .setStyle(new Notification.BigTextStyle().bigText(bigText.toString()))
                .setAutoCancel(true)
                .setContentIntent(contentPi)
                .setCategory(Notification.CATEGORY_REMINDER);

        int accentColorId = WidgetResources.color(context, "quivr_fav_gold_accent");
        if (accentColorId != 0) {
            builder.setColor(context.getColor(accentColorId));
        }

        String manageLabel = WidgetResources.getString(context, "quivr_fav_notif_action_manage", "Manage");
        String muteLabel = WidgetResources.getString(context, "quivr_fav_notif_action_mute", "Turn off");

        builder.addAction(new Notification.Action.Builder(null, manageLabel, managePi).build());
        builder.addAction(new Notification.Action.Builder(null, muteLabel, mutePi).build());

        try {
            nm.notify(NOTIFICATION_ID, builder.build());
        } catch (SecurityException e) {
            Log.w(TAG, "Unable to post favorite dish notification", e);
        }
    }

    private static String safeFormat(String fmt, String restaurantName) {
        try {
            return String.format(fmt, restaurantName);
        } catch (Exception e) {
            return "Favorite dish at " + restaurantName + "!";
        }
    }

    private static String safeFormatMulti(String fmt, int count, String restaurantName) {
        try {
            return String.format(fmt, count, restaurantName);
        } catch (Exception e) {
            return count + " favorite dishes at " + restaurantName + "!";
        }
    }
}
