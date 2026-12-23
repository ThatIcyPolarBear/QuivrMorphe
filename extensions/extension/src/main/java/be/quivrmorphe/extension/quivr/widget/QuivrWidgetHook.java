package be.quivrmorphe.extension.quivr.widget;

import android.app.Application;
import android.content.Context;
import android.util.Log;

import okhttp3.Interceptor;
import okhttp3.OkHttpClient;

/**
 * Entry points invoked by Morphe bytecode hooks inside Quivr.
 */
@SuppressWarnings("unused")
public final class QuivrWidgetHook {
    private static final String TAG = "QuivrMenuWidget";
    private static volatile Context appContext;

    private QuivrWidgetHook() {
    }

    public static void onApplicationCreate(Application application) {
        if (application != null) {
            appContext = application.getApplicationContext();
        }
    }

    public static Context getContext() {
        return appContext;
    }

    /**
     * Idempotently attaches {@link QuivrNetworkInterceptor} to an OkHttpClient.Builder.
     */
    public static OkHttpClient.Builder attachInterceptor(OkHttpClient.Builder builder) {
        if (builder == null) {
            return null;
        }
        try {
            for (Interceptor existing : builder.interceptors()) {
                if (existing instanceof QuivrNetworkInterceptor) {
                    return builder;
                }
            }
            builder.addInterceptor(new QuivrNetworkInterceptor());
        } catch (Throwable t) {
            Log.w(TAG, "Unable to attach QuivrNetworkInterceptor", t);
        }
        return builder;
    }
}
