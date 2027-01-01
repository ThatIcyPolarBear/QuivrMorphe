package be.quivrmorphe.extension.quivr.favorites;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.widget.Toast;

import be.quivrmorphe.extension.quivr.widget.WidgetResources;

/**
 * Handles quick notification actions (muting favorite dish alerts) and re-arms the daily
 * check schedule after device reboot or app update.
 */
public class FavoriteDishActionReceiver extends BroadcastReceiver {
    public static final String ACTION_DISABLE_NOTIFICATIONS =
            "be.quivrmorphe.quivr.ACTION_DISABLE_FAV_DISH_NOTIFICATIONS";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null || intent.getAction() == null) {
            return;
        }
        String action = intent.getAction();
        if (ACTION_DISABLE_NOTIFICATIONS.equals(action)) {
            FavoriteDishPrefs.setNotificationsEnabled(context, false);
            FavoriteDishScheduler.cancelScheduledCheck(context);
            FavoriteDishNotifier.cancelNotification(context);
            String msg = WidgetResources.getString(
                    context,
                    "quivr_fav_notif_disabled_toast",
                    "Favorite dish alerts turned off"
            );
            Toast.makeText(context.getApplicationContext(), msg, Toast.LENGTH_SHORT).show();
        } else if (Intent.ACTION_BOOT_COMPLETED.equals(action)
                || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            if (FavoriteDishPrefs.isPatchEnabled(context)) {
                FavoriteDishNotifier.ensureNotificationChannel(context);
                FavoriteDishScheduler.scheduleDailyCheck(context);
            }
        }
    }
}
