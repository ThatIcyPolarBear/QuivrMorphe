package be.quivrmorphe.extension.quivr.favorites;

import android.app.Activity;
import android.app.TimePickerDialog;
import android.graphics.Insets;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.TimePicker;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import be.quivrmorphe.extension.quivr.widget.StudentMenuWidgetProvider;
import be.quivrmorphe.extension.quivr.widget.WidgetPrefs;
import be.quivrmorphe.extension.quivr.widget.WidgetResources;

/**
 * Native settings screen to manage favorited menu items, toggle daily favorite-dish alerts,
 * choose the daily check time, and check today's menu for the favorite restaurant.
 */
public class FavoriteDishesActivity extends Activity {
    private static final int REQ_POST_NOTIFICATIONS = 49110;
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private final List<String> favorites = new ArrayList<>();
    private FavoritesAdapter adapter;

    private Switch notifSwitch;
    private TextView timeValueView;
    private View permissionBanner;
    private TextView favRestoInfoView;
    private Button checkNowBtn;
    private TextView emptyView;
    private EditText addInput;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        int layoutId = WidgetResources.layout(this, "quivr_fav_dishes_activity");
        if (layoutId == 0) {
            finish();
            return;
        }
        setContentView(layoutId);

        View rootView = findViewById(WidgetResources.id(this, "quivr_fav_root"));
        applyEdgeToEdgeInsets(rootView);

        notifSwitch = findViewById(WidgetResources.id(this, "quivr_fav_notif_switch"));
        View timeRow = findViewById(WidgetResources.id(this, "quivr_fav_time_row"));
        timeValueView = findViewById(WidgetResources.id(this, "quivr_fav_time_value"));
        permissionBanner = findViewById(WidgetResources.id(this, "quivr_fav_perm_banner"));
        Button grantPermBtn = findViewById(WidgetResources.id(this, "quivr_fav_grant_perm"));
        favRestoInfoView = findViewById(WidgetResources.id(this, "quivr_fav_resto_info"));
        checkNowBtn = findViewById(WidgetResources.id(this, "quivr_fav_check_now"));
        addInput = findViewById(WidgetResources.id(this, "quivr_fav_add_input"));
        Button addBtn = findViewById(WidgetResources.id(this, "quivr_fav_add_btn"));
        ListView listView = findViewById(WidgetResources.id(this, "quivr_fav_list"));
        emptyView = findViewById(WidgetResources.id(this, "quivr_fav_empty"));
        Button closeBtn = findViewById(WidgetResources.id(this, "quivr_fav_close"));

        notifSwitch.setChecked(FavoriteDishPrefs.isNotificationsEnabled(this));
        notifSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                FavoriteDishPrefs.setNotificationsEnabled(FavoriteDishesActivity.this, isChecked);
                if (isChecked) {
                    FavoriteDishNotifier.ensureNotificationChannel(FavoriteDishesActivity.this);
                    FavoriteDishScheduler.scheduleDailyCheck(FavoriteDishesActivity.this);
                    if (!FavoriteDishNotifier.hasNotificationPermission(FavoriteDishesActivity.this)) {
                        requestNotificationPermission();
                    }
                } else {
                    FavoriteDishScheduler.cancelScheduledCheck(FavoriteDishesActivity.this);
                    FavoriteDishNotifier.cancelNotification(FavoriteDishesActivity.this);
                }
                updatePermissionBanner();
            }
        });

        timeRow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                int hour = FavoriteDishPrefs.getNotificationHour(FavoriteDishesActivity.this);
                int minute = FavoriteDishPrefs.getNotificationMinute(FavoriteDishesActivity.this);
                new TimePickerDialog(
                        FavoriteDishesActivity.this,
                        new TimePickerDialog.OnTimeSetListener() {
                            @Override
                            public void onTimeSet(TimePicker view, int hourOfDay, int min) {
                                FavoriteDishPrefs.setNotificationTime(FavoriteDishesActivity.this, hourOfDay, min);
                                FavoriteDishScheduler.scheduleDailyCheck(FavoriteDishesActivity.this);
                                updateTimeLabel();
                            }
                        },
                        hour,
                        minute,
                        true
                ).show();
            }
        });

        grantPermBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                requestNotificationPermission();
            }
        });

        checkNowBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                runCheckNow();
            }
        });

        addBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String text = addInput.getText() != null ? addInput.getText().toString().trim() : "";
                if (text.isEmpty()) {
                    return;
                }
                FavoriteDishPrefs.setFavorite(FavoriteDishesActivity.this, text, true);
                addInput.setText("");
                reloadFavorites();
                StudentMenuWidgetProvider.refreshAllWidgetsFromCache(FavoriteDishesActivity.this);
                InAppMenuHighlighter.requestRefreshAll();
            }
        });

        closeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        adapter = new FavoritesAdapter();
        listView.setAdapter(adapter);

        updateTimeLabel();
        updatePermissionBanner();
        updateFavoriteRestaurantInfo();
        reloadFavorites();
    }

    @Override
    protected void onResume() {
        super.onResume();
        notifSwitch.setChecked(FavoriteDishPrefs.isNotificationsEnabled(this));
        updatePermissionBanner();
        updateFavoriteRestaurantInfo();
        reloadFavorites();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_POST_NOTIFICATIONS) {
            updatePermissionBanner();
        }
    }

    private void requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, REQ_POST_NOTIFICATIONS);
        }
    }

    private void updateTimeLabel() {
        int hour = FavoriteDishPrefs.getNotificationHour(this);
        int minute = FavoriteDishPrefs.getNotificationMinute(this);
        timeValueView.setText(String.format(Locale.US, "%02d:%02d", hour, minute));
    }

    private void updatePermissionBanner() {
        boolean show = FavoriteDishPrefs.isNotificationsEnabled(this)
                && !FavoriteDishNotifier.hasNotificationPermission(this);
        permissionBanner.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    private void updateFavoriteRestaurantInfo() {
        String favId = WidgetPrefs.getFavoriteRestaurantId(this);
        String favName = WidgetPrefs.getFavoriteRestaurantName(this);
        if (favId == null || favId.isEmpty()) {
            favRestoInfoView.setText(WidgetResources.getString(
                    this,
                    "quivr_fav_no_resto_hint",
                    "No favorite restaurant synced yet. Long-press a restaurant in Quivr to set your favorite restaurant."
            ));
        } else {
            String display = (favName != null && !favName.isEmpty()) ? favName : ("ID " + favId);
            String fmt = WidgetResources.getString(
                    this,
                    "quivr_fav_resto_label",
                    "Favorite restaurant: %s"
            );
            String formatted;
            try {
                formatted = String.format(fmt, display);
            } catch (Exception e) {
                formatted = display;
            }
            favRestoInfoView.setText(formatted);
        }
    }

    private void reloadFavorites() {
        favorites.clear();
        favorites.addAll(FavoriteDishPrefs.getFavoriteDishDisplayNames(this));
        adapter.notifyDataSetChanged();
        emptyView.setVisibility(favorites.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void runCheckNow() {
        if (FavoriteDishPrefs.getFavoriteDishKeys(this).isEmpty()) {
            Toast.makeText(
                    this,
                    WidgetResources.getString(this, "quivr_fav_check_no_favorites", "Add at least one favorite dish first."),
                    Toast.LENGTH_SHORT
            ).show();
            return;
        }
        String favRestoId = WidgetPrefs.getFavoriteRestaurantId(this);
        if (favRestoId == null || favRestoId.isEmpty()) {
            Toast.makeText(
                    this,
                    WidgetResources.getString(this, "quivr_fav_check_no_resto", "Set a favorite restaurant in Quivr first."),
                    Toast.LENGTH_SHORT
            ).show();
            return;
        }
        if (!FavoriteDishNotifier.hasNotificationPermission(this)) {
            requestNotificationPermission();
            return;
        }

        checkNowBtn.setEnabled(false);
        EXECUTOR.execute(new Runnable() {
            @Override
            public void run() {
                final int matched = FavoriteDishNotifier.fetchAndCheckNow(FavoriteDishesActivity.this, true);
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing() || isDestroyed()) {
                            return;
                        }
                        checkNowBtn.setEnabled(true);
                        if (matched > 0) {
                            Toast.makeText(
                                    FavoriteDishesActivity.this,
                                    WidgetResources.getString(
                                            FavoriteDishesActivity.this,
                                            "quivr_fav_check_found",
                                            "Favorite dish found today! Notification sent."
                                    ),
                                    Toast.LENGTH_SHORT
                            ).show();
                        } else {
                            Toast.makeText(
                                    FavoriteDishesActivity.this,
                                    WidgetResources.getString(
                                            FavoriteDishesActivity.this,
                                            "quivr_fav_check_none",
                                            "None of your favorite dishes are on today's menu."
                                    ),
                                    Toast.LENGTH_SHORT
                            ).show();
                        }
                    }
                });
            }
        });
    }

    private static void applyEdgeToEdgeInsets(View root) {
        if (root == null) {
            return;
        }
        final int baseLeft = root.getPaddingLeft();
        final int baseTop = root.getPaddingTop();
        final int baseRight = root.getPaddingRight();
        final int baseBottom = root.getPaddingBottom();

        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                if (Build.VERSION.SDK_INT >= 30) {
                    Insets bars = insets.getInsets(
                            WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout()
                    );
                    v.setPadding(
                            baseLeft + bars.left,
                            baseTop + bars.top,
                            baseRight + bars.right,
                            baseBottom + bars.bottom
                    );
                } else {
                    v.setPadding(
                            baseLeft + insets.getSystemWindowInsetLeft(),
                            baseTop + insets.getSystemWindowInsetTop(),
                            baseRight + insets.getSystemWindowInsetRight(),
                            baseBottom + insets.getSystemWindowInsetBottom()
                    );
                }
                return insets;
            }
        });
        root.requestApplyInsets();
    }

    private final class FavoritesAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return favorites.size();
        }

        @Override
        public String getItem(int position) {
            return favorites.get(position);
        }

        @Override
        public long getItemId(int position) {
            return favorites.get(position).hashCode();
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View row = convertView;
            if (row == null) {
                int itemLayout = WidgetResources.layout(FavoriteDishesActivity.this, "quivr_fav_dish_item");
                row = LayoutInflater.from(FavoriteDishesActivity.this).inflate(itemLayout, parent, false);
            }
            final String dishName = getItem(position);
            TextView nameView = row.findViewById(WidgetResources.id(FavoriteDishesActivity.this, "quivr_fav_item_name"));
            View removeBtn = row.findViewById(WidgetResources.id(FavoriteDishesActivity.this, "quivr_fav_item_remove"));

            nameView.setText(dishName);
            removeBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    FavoriteDishPrefs.setFavorite(FavoriteDishesActivity.this, dishName, false);
                    reloadFavorites();
                    StudentMenuWidgetProvider.refreshAllWidgetsFromCache(FavoriteDishesActivity.this);
                    InAppMenuHighlighter.requestRefreshAll();
                }
            });
            return row;
        }
    }
}
