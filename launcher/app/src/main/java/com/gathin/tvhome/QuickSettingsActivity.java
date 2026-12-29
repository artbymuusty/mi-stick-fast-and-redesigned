package com.gathin.tvhome;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.Bundle;
import android.os.Environment;
import android.provider.Settings;
import android.text.format.Formatter;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * The panel the remote's Settings button opens when {@code settings_key_panel} is on (HomeKeyService):
 * and the on-screen Settings button with {@code settings_button_panel}: a sheet of grouped rows at the
 * end edge, over Home or whatever app is playing. Translucent and in a task of its own, so the app behind keeps running and Back returns to it. Pressing Settings again
 * closes the panel.
 */
public final class QuickSettingsActivity extends Activity {
    @Override
    protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(LauncherLocale.wrap(base));   // locale
    }


    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_quick_settings);
        View panel = findViewById(R.id.panel);
        boolean rtl = getResources().getBoolean(R.bool.rtl_menu_bar);
        if (rtl) {
            android.widget.FrameLayout.LayoutParams position =
                    (android.widget.FrameLayout.LayoutParams) panel.getLayoutParams();
            position.gravity = Gravity.CENTER_VERTICAL | Gravity.LEFT;
            int inset = position.getMarginEnd();
            position.setMarginEnd(0);
            position.setMargins(inset, position.topMargin, 0, position.bottomMargin);
            panel.setLayoutParams(position);
        }
        findViewById(R.id.scrim).setOnClickListener(v -> finish());
        LinearLayout rows = findViewById(R.id.rows);

        // After a firmware update took Home or the remote's keys away; hidden while both are as they should be.
        boolean home = StockHomeWatch.isHome(this), keys = StockHomeWatch.helper() != null;
        LinearLayout group;
        if (!home || !keys) {
            group = addGroup(rows);
            if (!home) addRow(group, R.drawable.ic_home_settings, 0xFFD9453B, R.string.all_repair_home, null,
                    new Intent(this, HomeSettingsActivity.class));
            if (!keys) addRow(group, R.drawable.ic_remote, 0xFFD9453B, R.string.all_repair_keys, null,
                    SystemSettings.intent(this, Settings.ACTION_ACCESSIBILITY_SETTINGS));
        }
        group = addGroup(rows);
        addRow(group, R.drawable.ic_wifi, 0xFF0A84FF, R.string.quick_network, networkState(),
                SystemSettings.intent(this, Settings.ACTION_WIFI_SETTINGS));
        addRow(group, R.drawable.ic_picture, 0xFF5E5CE6, R.string.quick_display_sound, null,
                SystemSettings.known(this, Settings.ACTION_SOUND_SETTINGS));
        Intent pairing = SystemSettings.known(this, SystemSettings.ACTION_CONNECT_INPUT);
        addRow(group, R.drawable.ic_remote, 0xFF636366, R.string.quick_accessories, null,
                pairing != null ? pairing : SystemSettings.intent(this, Settings.ACTION_SETTINGS));

        group = addGroup(rows);
        // Through Home, so it rebuilds with the new choices when Launcher settings closes.
        addRow(group, R.drawable.ic_home_settings, 0xFF30A2B8, R.string.quick_home, null,
                new Intent(this, MainActivity.class).setAction(MainActivity.ACTION_LAUNCHER_SETTINGS));
        addRow(group, R.drawable.ic_apps, 0xFFE8890C, R.string.quick_apps, null,
                SystemSettings.intent(this, Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS));
        addRow(group, R.drawable.ic_storage, 0xFF8E5BD6, R.string.quick_storage, freeStorage(),
                SystemSettings.known(this, Settings.ACTION_INTERNAL_STORAGE_SETTINGS));

        group = addGroup(rows);
        addRow(group, R.drawable.ic_update, 0xFF2AA84A, R.string.quick_update, null,
                SystemSettings.known(this, SystemSettings.ACTION_SYSTEM_UPDATE));
        addRow(group, R.drawable.ic_settings, 0xFF636366, R.string.quick_all, null,
                // Always from its first page, not the one that was open when Home was last pressed.
                new Intent(this, AllSettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK));

        ((ViewGroup) rows.getChildAt(0)).getChildAt(0).requestFocus();
        if (getSharedPreferences(Config.SETTINGS_NAME, MODE_PRIVATE).getBoolean("animations", true)) {
            panel.setAlpha(0f);
            panel.setTranslationX((rtl ? -28 : 28) * getResources().getDisplayMetrics().density);
            panel.animate().alpha(1f).translationX(0f).setDuration(170)
                    .setInterpolator(new DecelerateInterpolator(1.8f)).withLayer();
        }
    }

    /** What carries the connection now: Wi-Fi, a cable, or nothing. */
    private String networkState() {
        ConnectivityManager cm = getSystemService(ConnectivityManager.class);
        NetworkCapabilities now = cm == null ? null : cm.getNetworkCapabilities(cm.getActiveNetwork());
        if (now == null) return getString(R.string.offline);
        return getString(now.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
                ? R.string.quick_wired : R.string.connected);
    }

    private String freeStorage() {
        long free = Environment.getDataDirectory().getUsableSpace();
        return free <= 0 ? null : getString(R.string.quick_storage_free, Formatter.formatShortFileSize(this, free));
    }

    /** Settings pressed again while the panel is up. */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        finish();
    }

    /** Anything else taking the screen (Home, an app, a screensaver) closes the panel. */
    @Override
    @SuppressWarnings("deprecation")
    protected void onPause() {
        super.onPause();
        finish();
        overridePendingTransition(0, 0);
    }

    private LinearLayout addGroup(LinearLayout rows) {
        LinearLayout group = new LinearLayout(this);
        group.setOrientation(LinearLayout.VERTICAL);
        group.setBackgroundResource(R.drawable.settings_group_bg);
        LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        place.topMargin = (int) (12 * getResources().getDisplayMetrics().density);
        rows.addView(group, place);
        return group;
    }

    /** A row that opens target; no row where the TV has no such page (target null). */
    private void addRow(LinearLayout group, int icon, int colour, int title, String state, Intent target) {
        if (target == null) return;
        View row = getLayoutInflater().inflate(R.layout.item_setting, group, false);
        ImageView image = row.findViewById(R.id.icon);
        image.setImageResource(icon);
        GradientDrawable square = new GradientDrawable();
        square.setColor(colour);
        square.setCornerRadius(7 * getResources().getDisplayMetrics().density);
        image.setBackground(square);
        ((TextView) row.findViewById(R.id.title)).setText(title);
        TextView status = row.findViewById(R.id.status);
        if (state != null) status.setText(state);
        else status.setVisibility(View.GONE);
        row.setOnClickListener(v -> {
            try {
                startActivity(target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (ActivityNotFoundException | SecurityException e) {
                Toast.makeText(this, R.string.not_available, Toast.LENGTH_SHORT).show();
            }
            finish();
        });
        group.addView(row);
    }
}
