package be.quivrmorphe.extension.quivr.favorites;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;

import java.util.Collections;
import java.util.List;

import be.quivrmorphe.extension.quivr.widget.QuivrWidgetHook;
import be.quivrmorphe.extension.quivr.widget.WidgetResources;

/**
 * Entry points invoked by Morphe bytecode hooks for the Favorite menu items patch.
 */
@SuppressWarnings("unused")
public final class QuivrFavoriteHook {
    private static final String TAG = "QuivrFavDishes";
    private static final String SHORTCUT_ID = "quivr_favorite_dishes";
    private static volatile boolean initialized = false;

    private QuivrFavoriteHook() {
    }

    public static void onApplicationCreate(Application application) {
        if (application == null) {
            return;
        }
        FavoriteDishPrefs.markPatchEnabled();
        QuivrWidgetHook.onApplicationCreate(application);

        if (initialized) {
            return;
        }
        initialized = true;

        Context appCtx = application.getApplicationContext();
        try {
            FavoriteDishNotifier.ensureNotificationChannel(appCtx);
            FavoriteDishScheduler.scheduleDailyCheck(appCtx);
            registerLauncherShortcut(appCtx);
            registerActivityCallbacks(application);
        } catch (Throwable t) {
            Log.w(TAG, "Error initializing Favorite menu items patch", t);
        }
    }

    private static void registerActivityCallbacks(Application application) {
        application.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override
            public void onActivityCreated(Activity activity, Bundle savedInstanceState) {
                if (isMainActivity(activity)) {
                    InAppMenuHighlighter.attach(activity);
                }
            }

            @Override
            public void onActivityStarted(Activity activity) {
            }

            @Override
            public void onActivityResumed(Activity activity) {
                if (isMainActivity(activity)) {
                    InAppMenuHighlighter.attach(activity);
                    InAppMenuHighlighter.requestRefreshAll();
                }
            }

            @Override
            public void onActivityPaused(Activity activity) {
            }

            @Override
            public void onActivityStopped(Activity activity) {
            }

            @Override
            public void onActivitySaveInstanceState(Activity activity, Bundle outState) {
            }

            @Override
            public void onActivityDestroyed(Activity activity) {
                if (isMainActivity(activity)) {
                    InAppMenuHighlighter.detach(activity);
                }
            }
        });
    }

    private static boolean isMainActivity(Activity activity) {
        return activity != null && "be.kulapp.mobile.MainActivity".equals(activity.getClass().getName());
    }

    private static void registerLauncherShortcut(Context context) {
        if (Build.VERSION.SDK_INT < 25) {
            return;
        }
        try {
            ShortcutManager sm = context.getSystemService(ShortcutManager.class);
            if (sm == null) {
                return;
            }
            Intent intent = new Intent(context, FavoriteDishesActivity.class);
            intent.setAction(Intent.ACTION_VIEW);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);

            String shortLabel = WidgetResources.getString(
                    context,
                    "quivr_fav_shortcut_short",
                    "Favorite dishes"
            );
            String longLabel = WidgetResources.getString(
                    context,
                    "quivr_fav_shortcut_long",
                    "Favorite dishes & alerts"
            );

            ShortcutInfo.Builder sb = new ShortcutInfo.Builder(context, SHORTCUT_ID)
                    .setShortLabel(shortLabel)
                    .setLongLabel(longLabel)
                    .setIntent(intent);

            int iconId = WidgetResources.drawable(context, "quivr_fav_ic_star_filled");
            if (iconId != 0) {
                sb.setIcon(Icon.createWithResource(context, iconId));
            }

            List<ShortcutInfo> shortcuts = Collections.singletonList(sb.build());
            sm.addDynamicShortcuts(shortcuts);
        } catch (Throwable t) {
            Log.w(TAG, "Unable to register launcher shortcut", t);
        }
    }
}
