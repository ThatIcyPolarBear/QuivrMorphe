package be.quivrmorphe.extension.quivr.favorites;

import android.app.job.JobParameters;
import android.app.job.JobService;
import android.content.Context;
import android.util.Log;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import be.quivrmorphe.extension.quivr.widget.StudentMenuWidgetProvider;

/**
 * Background JobService that fetches the user's favorite restaurant menu once daily
 * and pushes a notification if any favorited dish is served today.
 */
public class FavoriteDishCheckJobService extends JobService {
    private static final String TAG = "QuivrFavDishes";
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();

    @Override
    public boolean onStartJob(final JobParameters params) {
        final Context appCtx = getApplicationContext();
        EXECUTOR.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    FavoriteDishNotifier.fetchAndCheckNow(appCtx, false);
                    StudentMenuWidgetProvider.refreshAllWidgetsFromCache(appCtx);
                } catch (Throwable t) {
                    Log.w(TAG, "Daily favorite dish check failed", t);
                } finally {
                    FavoriteDishScheduler.scheduleDailyCheck(appCtx);
                    jobFinished(params, false);
                }
            }
        });
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        // Reschedule if interrupted by system constraints.
        return true;
    }
}
