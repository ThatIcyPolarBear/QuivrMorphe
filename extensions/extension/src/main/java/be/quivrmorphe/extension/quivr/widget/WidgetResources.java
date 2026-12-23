package be.quivrmorphe.extension.quivr.widget;

import android.content.Context;
import android.content.res.Resources;

/**
 * Runtime resource lookup helper so extension code works reliably with
 * dynamically generated resource IDs from Morphe Patcher.
 */
public final class WidgetResources {
    private WidgetResources() {
    }

    public static int id(Context context, String name) {
        return getIdentifier(context, name, "id");
    }

    public static int layout(Context context, String name) {
        return getIdentifier(context, name, "layout");
    }

    public static int string(Context context, String name) {
        return getIdentifier(context, name, "string");
    }

    public static int color(Context context, String name) {
        return getIdentifier(context, name, "color");
    }

    public static int drawable(Context context, String name) {
        return getIdentifier(context, name, "drawable");
    }

    public static String getString(Context context, String name, String fallback) {
        int resId = string(context, name);
        if (resId == 0) {
            return fallback;
        }
        try {
            return context.getString(resId);
        } catch (Resources.NotFoundException e) {
            return fallback;
        }
    }

    private static int getIdentifier(Context context, String name, String defType) {
        return context.getResources().getIdentifier(name, defType, context.getPackageName());
    }
}
