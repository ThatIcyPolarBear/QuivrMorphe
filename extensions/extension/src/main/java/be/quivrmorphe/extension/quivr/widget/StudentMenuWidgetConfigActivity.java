package be.quivrmorphe.extension.quivr.widget;

import android.app.Activity;
import android.appwidget.AppWidgetManager;
import android.content.Intent;
import android.graphics.Insets;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import be.quivrmorphe.extension.quivr.favorites.FavoriteDishNotifier;
import be.quivrmorphe.extension.quivr.favorites.FavoriteDishPrefs;
import be.quivrmorphe.extension.quivr.favorites.FavoriteDishScheduler;
import be.quivrmorphe.extension.quivr.favorites.FavoriteDishesActivity;

/**
 * Configuration Activity shown when adding or reconfiguring the Quivr Student Menu homescreen widget.
 * Allows searching and picking a student restaurant, toggling fixed/vegetarian sorting,
 * and refreshing the restaurant list directly from Quivr's GraphQL backend.
 */
public class StudentMenuWidgetConfigActivity extends Activity {
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private int appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID;
    private final List<MenuModels.RestaurantInfo> allRestaurants = new ArrayList<>();
    private final List<MenuModels.RestaurantInfo> filteredRestaurants = new ArrayList<>();

    private String selectedRestaurantId = "";
    private String selectedRestaurantName = "";
    private String favoriteRestaurantId = "";
    private String currentFilter = "";

    private RestaurantAdapter adapter;
    private ProgressBar progressBar;
    private TextView statusText;
    private Button openQuivrBtn;
    private Button saveBtn;
    private CheckBox showFixedCheckbox;
    private CheckBox veggieFirstCheckbox;
    private CheckBox favNotifyCheckbox;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // Cancel widget placement if the user backs out before saving.
        setResult(RESULT_CANCELED);

        Intent intent = getIntent();
        if (intent != null) {
            appWidgetId = intent.getIntExtra(
                    AppWidgetManager.EXTRA_APPWIDGET_ID,
                    AppWidgetManager.INVALID_APPWIDGET_ID
            );
        }
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish();
            return;
        }

        int layoutId = WidgetResources.layout(this, "quivr_menu_widget_config");
        if (layoutId == 0) {
            finish();
            return;
        }
        setContentView(layoutId);

        View rootView = findViewById(WidgetResources.id(this, "quivr_config_root"));
        applyEdgeToEdgeInsets(rootView);

        EditText searchInput = findViewById(WidgetResources.id(this, "quivr_config_search"));
        ListView listView = findViewById(WidgetResources.id(this, "quivr_config_list"));
        progressBar = findViewById(WidgetResources.id(this, "quivr_config_progress"));
        statusText = findViewById(WidgetResources.id(this, "quivr_config_status"));
        openQuivrBtn = findViewById(WidgetResources.id(this, "quivr_config_open_quivr"));
        Button refreshBtn = findViewById(WidgetResources.id(this, "quivr_config_refresh"));
        saveBtn = findViewById(WidgetResources.id(this, "quivr_config_save"));
        showFixedCheckbox = findViewById(WidgetResources.id(this, "quivr_config_show_fixed"));
        veggieFirstCheckbox = findViewById(WidgetResources.id(this, "quivr_config_veggie_first"));

        View favSection = findViewById(WidgetResources.id(this, "quivr_config_fav_section"));
        favNotifyCheckbox = findViewById(WidgetResources.id(this, "quivr_config_fav_notify"));
        Button manageFavsBtn = findViewById(WidgetResources.id(this, "quivr_config_manage_favs"));
        if (favSection != null && FavoriteDishPrefs.isPatchEnabled(this)) {
            favSection.setVisibility(View.VISIBLE);
            if (favNotifyCheckbox != null) {
                favNotifyCheckbox.setChecked(FavoriteDishPrefs.isNotificationsEnabled(this));
                favNotifyCheckbox.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                        FavoriteDishPrefs.setNotificationsEnabled(StudentMenuWidgetConfigActivity.this, isChecked);
                        if (isChecked) {
                            FavoriteDishNotifier.ensureNotificationChannel(StudentMenuWidgetConfigActivity.this);
                            FavoriteDishScheduler.scheduleDailyCheck(StudentMenuWidgetConfigActivity.this);
                        } else {
                            FavoriteDishScheduler.cancelScheduledCheck(StudentMenuWidgetConfigActivity.this);
                            FavoriteDishNotifier.cancelNotification(StudentMenuWidgetConfigActivity.this);
                        }
                    }
                });
            }
            if (manageFavsBtn != null) {
                manageFavsBtn.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        startActivity(new Intent(StudentMenuWidgetConfigActivity.this, FavoriteDishesActivity.class));
                    }
                });
            }
        }

        // Restore existing config when reconfiguring an already-placed widget.
        selectedRestaurantId = WidgetPrefs.getWidgetRestaurantId(this, appWidgetId);
        selectedRestaurantName = WidgetPrefs.getWidgetRestaurantName(this, appWidgetId);
        favoriteRestaurantId = WidgetPrefs.getFavoriteRestaurantId(this);
        if (selectedRestaurantId.isEmpty() && !favoriteRestaurantId.isEmpty()) {
            selectedRestaurantId = favoriteRestaurantId;
        }

        showFixedCheckbox.setChecked(WidgetPrefs.getWidgetShowFixed(this, appWidgetId));
        veggieFirstCheckbox.setChecked(WidgetPrefs.getWidgetVeggieFirst(this, appWidgetId));

        adapter = new RestaurantAdapter();
        listView.setAdapter(adapter);
        listView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                if (position >= 0 && position < filteredRestaurants.size()) {
                    MenuModels.RestaurantInfo chosen = filteredRestaurants.get(position);
                    selectedRestaurantId = chosen.id;
                    selectedRestaurantName = chosen.name;
                    adapter.notifyDataSetChanged();
                    updateSaveButtonState();
                }
            }
        });

        searchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                currentFilter = s != null ? s.toString().trim().toLowerCase(Locale.getDefault()) : "";
                applyFilter();
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        refreshBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                loadRestaurantsFromNetwork();
            }
        });

        openQuivrBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent launch = getPackageManager().getLaunchIntentForPackage(getPackageName());
                if (launch == null) {
                    launch = new Intent();
                    launch.setClassName(getPackageName(), "be.kulapp.mobile.MainActivity");
                }
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(launch);
            }
        });

        saveBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveAndFinish();
            }
        });

        // Show cached restaurants immediately if available, then fetch fresh list.
        List<MenuModels.RestaurantInfo> cached = WidgetPrefs.getCachedRestaurants(this);
        if (!cached.isEmpty()) {
            setRestaurants(cached);
        }
        updateSaveButtonState();
        loadRestaurantsFromNetwork();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (favNotifyCheckbox != null && FavoriteDishPrefs.isPatchEnabled(this)) {
            favNotifyCheckbox.setChecked(FavoriteDishPrefs.isNotificationsEnabled(this));
        }
        // If user just went to Quivr to sign in and came back, reload automatically.
        if (allRestaurants.isEmpty() && WidgetPrefs.hasCredentials(this)) {
            loadRestaurantsFromNetwork();
        }
    }

    private void loadRestaurantsFromNetwork() {
        if (!WidgetPrefs.hasCredentials(this)) {
            progressBar.setVisibility(View.GONE);
            if (allRestaurants.isEmpty()) {
                statusText.setText(WidgetResources.getString(
                        this,
                        "quivr_menu_widget_config_signin_needed",
                        "Open Quivr once while signed in so the widget can load your campus restaurants, then come back and tap Refresh."
                ));
                statusText.setVisibility(View.VISIBLE);
                openQuivrBtn.setVisibility(View.VISIBLE);
            }
            return;
        }

        openQuivrBtn.setVisibility(View.GONE);
        progressBar.setVisibility(View.VISIBLE);
        if (allRestaurants.isEmpty()) {
            statusText.setText(WidgetResources.getString(
                    this,
                    "quivr_menu_widget_config_loading",
                    "Loading student restaurants…"
            ));
            statusText.setVisibility(View.VISIBLE);
        }

        EXECUTOR.execute(new Runnable() {
            @Override
            public void run() {
                final QuivrGraphQLClient.FetchResult<List<MenuModels.RestaurantInfo>> res =
                        QuivrGraphQLClient.fetchRestaurantList(StudentMenuWidgetConfigActivity.this);
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing() || isDestroyed()) {
                            return;
                        }
                        progressBar.setVisibility(View.GONE);
                        if (res.data != null && !res.data.isEmpty()) {
                            statusText.setVisibility(View.GONE);
                            openQuivrBtn.setVisibility(View.GONE);
                            setRestaurants(res.data);
                        } else if (res.data != null) {
                            if (allRestaurants.isEmpty()) {
                                statusText.setText(WidgetResources.getString(
                                        StudentMenuWidgetConfigActivity.this,
                                        "quivr_menu_widget_config_empty",
                                        "No restaurants found for your institution."
                                ));
                                statusText.setVisibility(View.VISIBLE);
                            }
                        } else if (res.authRequired) {
                            statusText.setText(WidgetResources.getString(
                                    StudentMenuWidgetConfigActivity.this,
                                    "quivr_menu_widget_config_signin_needed",
                                    "Open Quivr once while signed in so the widget can load your campus restaurants, then come back and tap Refresh."
                            ));
                            statusText.setVisibility(View.VISIBLE);
                            openQuivrBtn.setVisibility(View.VISIBLE);
                        } else if (allRestaurants.isEmpty()) {
                            statusText.setText(WidgetResources.getString(
                                    StudentMenuWidgetConfigActivity.this,
                                    "quivr_menu_widget_config_error",
                                    "Could not load restaurants. Check your connection and tap Refresh."
                            ));
                            statusText.setVisibility(View.VISIBLE);
                        }
                    }
                });
            }
        });
    }

    private void setRestaurants(List<MenuModels.RestaurantInfo> list) {
        allRestaurants.clear();
        allRestaurants.addAll(list);
        Collections.sort(allRestaurants, new Comparator<MenuModels.RestaurantInfo>() {
            @Override
            public int compare(MenuModels.RestaurantInfo a, MenuModels.RestaurantInfo b) {
                boolean aFav = !favoriteRestaurantId.isEmpty() && favoriteRestaurantId.equals(a.id);
                boolean bFav = !favoriteRestaurantId.isEmpty() && favoriteRestaurantId.equals(b.id);
                if (aFav != bFav) {
                    return aFav ? -1 : 1;
                }
                return a.name.compareToIgnoreCase(b.name);
            }
        });

        // Match selected name if only ID was pre-selected (e.g. from favorite restaurant).
        boolean foundSelected = false;
        for (MenuModels.RestaurantInfo info : allRestaurants) {
            if (info.id.equals(selectedRestaurantId)) {
                selectedRestaurantName = info.name;
                foundSelected = true;
                break;
            }
        }
        if (!foundSelected && !allRestaurants.isEmpty() && selectedRestaurantId.isEmpty()) {
            selectedRestaurantId = allRestaurants.get(0).id;
            selectedRestaurantName = allRestaurants.get(0).name;
        }
        applyFilter();
        updateSaveButtonState();
    }

    private void applyFilter() {
        filteredRestaurants.clear();
        for (MenuModels.RestaurantInfo info : allRestaurants) {
            if (currentFilter.isEmpty()
                    || info.name.toLowerCase(Locale.getDefault()).contains(currentFilter)) {
                filteredRestaurants.add(info);
            }
        }
        adapter.notifyDataSetChanged();
    }

    private void updateSaveButtonState() {
        boolean ready = selectedRestaurantId != null && !selectedRestaurantId.isEmpty();
        saveBtn.setEnabled(ready);
        saveBtn.setAlpha(ready ? 1.0f : 0.45f);
    }

    private void saveAndFinish() {
        if (selectedRestaurantId == null || selectedRestaurantId.isEmpty()) {
            Toast.makeText(
                    this,
                    WidgetResources.getString(this, "quivr_menu_widget_config_pick_one", "Please select a restaurant"),
                    Toast.LENGTH_SHORT
            ).show();
            return;
        }

        WidgetPrefs.saveWidgetConfig(
                this,
                appWidgetId,
                selectedRestaurantId,
                selectedRestaurantName,
                showFixedCheckbox.isChecked(),
                veggieFirstCheckbox.isChecked()
        );

        StudentMenuWidgetProvider.updateSingleWidgetWithFreshFetch(this, appWidgetId);

        Intent resultValue = new Intent();
        resultValue.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId);
        setResult(RESULT_OK, resultValue);
        finish();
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

    private final class RestaurantAdapter extends BaseAdapter {
        private final String todayIso = WidgetPrefs.todayStamp();

        @Override
        public int getCount() {
            return filteredRestaurants.size();
        }

        @Override
        public MenuModels.RestaurantInfo getItem(int position) {
            return filteredRestaurants.get(position);
        }

        @Override
        public long getItemId(int position) {
            return filteredRestaurants.get(position).id.hashCode();
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View row = convertView;
            if (row == null) {
                int itemLayout = WidgetResources.layout(
                        StudentMenuWidgetConfigActivity.this,
                        "quivr_menu_widget_config_item"
                );
                row = LayoutInflater.from(StudentMenuWidgetConfigActivity.this)
                        .inflate(itemLayout, parent, false);
            }

            MenuModels.RestaurantInfo info = getItem(position);
            RadioButton radio = row.findViewById(WidgetResources.id(StudentMenuWidgetConfigActivity.this, "quivr_config_item_radio"));
            TextView nameView = row.findViewById(WidgetResources.id(StudentMenuWidgetConfigActivity.this, "quivr_config_item_name"));
            TextView subView = row.findViewById(WidgetResources.id(StudentMenuWidgetConfigActivity.this, "quivr_config_item_hours"));

            boolean isSelected = info.id.equals(selectedRestaurantId);
            boolean isFavorite = !favoriteRestaurantId.isEmpty() && info.id.equals(favoriteRestaurantId);

            radio.setChecked(isSelected);
            nameView.setText(isFavorite ? ("★ " + info.name) : info.name);

            String hours = info.getOpeningHoursForDate(todayIso);
            if (!hours.isEmpty()) {
                subView.setText(hours);
                subView.setVisibility(View.VISIBLE);
            } else {
                subView.setVisibility(View.GONE);
            }
            return row;
        }
    }
}
