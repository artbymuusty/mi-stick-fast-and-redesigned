package com.gathin.tvhome;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.Bundle;
import android.os.Environment;
import android.provider.Settings;
import android.text.format.Formatter;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * The panel the remote's Settings button opens when {@code settings_key_panel} is on (HomeKeyService), and the
 * on-screen Settings button with {@code settings_button_panel}: a sheet at the end edge, over Home or whatever app is
 * playing, in the look of All settings. Two cards tell how the connection and the storage stand; every card and row
 * leads into its section of All settings. Translucent and in a task of its own, so the app behind keeps running and
 * Back returns to it. Pressing Settings again closes the panel.
 */
public final class QuickSettingsActivity extends Activity {
    private final List<View> stops = new ArrayList<>();
    private int cards, at, lastCard;
    private boolean rtl;
    private TextView hint;

    @Override
    protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(LauncherLocale.wrap(base));   // locale
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_quick_settings);
        rtl = getResources().getBoolean(R.bool.rtl_menu_bar);
        View scrim = findViewById(R.id.scrim);
        scrim.setLayoutDirection(rtl ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        scrim.setOnClickListener(v -> finish());
        hint = findViewById(R.id.rowHint);
        LinearLayout rows = findViewById(R.id.rows);

        LinearLayout line = new LinearLayout(this);
        rows.addView(line, new LinearLayout.LayoutParams(-1, -2));
        NetworkCapabilities now = connection();
        boolean wired = now != null && now.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET);
        addCard(line, wired ? R.drawable.ic_line_globe : R.drawable.ic_line_wifi,
                wired ? R.string.quick_wired : R.string.quick_network, R.string.all_network_about,
                AllSettingsActivity.connection(this, now), AllSettingsActivity.Section.NETWORK);
        long total = Environment.getDataDirectory().getTotalSpace(), free = Environment.getDataDirectory().getUsableSpace();
        View storage = addCard(line, R.drawable.ic_line_storage, R.string.quick_storage, R.string.all_storage_about,
                getString(R.string.quick_storage_free, Formatter.formatShortFileSize(this, free)),
                AllSettingsActivity.Section.STORAGE);
        ProgressBar bar = storage.findViewById(R.id.meter);
        bar.setProgress(AllSettingsActivity.share(total - free, total));
        bar.setVisibility(View.VISIBLE);
        cards = stops.size();

        LinearLayout group = addGroup(rows);
        // After a firmware update took Home or the remote's keys away; hidden while both are as they should be.
        View repair = null;
        if (!StockHomeWatch.isHome(this)) repair = alert(addRow(group, R.drawable.ic_line_home, R.string.all_repair_home,
                R.string.quick_repair_home, null, new Intent(this, HomeSettingsActivity.class)));
        if (StockHomeWatch.helper() == null) {
            View keys = alert(addRow(group, R.drawable.ic_line_remote, R.string.all_repair_keys,
                    R.string.quick_repair_keys, null, SystemSettings.intent(this, Settings.ACTION_ACCESSIBILITY_SETTINGS)));
            if (repair == null) repair = keys;
        }
        addRow(group, R.drawable.ic_line_tv, R.string.quick_display_sound, R.string.all_display_about,
                AllSettingsActivity.resolution(this), AllSettingsActivity.Section.DISPLAY);
        addRow(group, R.drawable.ic_line_remote, R.string.quick_accessories, R.string.all_accessories_about,
                null, AllSettingsActivity.Section.REMOTE);
        addRow(group, R.drawable.ic_line_home, R.string.quick_home, R.string.all_home_about,
                null, AllSettingsActivity.Section.HOME);
        addRow(group, R.drawable.ic_line_apps, R.string.quick_apps, R.string.quick_apps_about,
                null, AllSettingsActivity.Section.APPS);
        if (SystemSettings.known(this, SystemSettings.ACTION_SYSTEM_UPDATE) != null) {
            addRow(group, R.drawable.ic_line_update, R.string.quick_update, R.string.all_update_hint,
                    AllSettingsActivity.patch(this, "LLLL yyyy"), AllSettingsActivity.Section.SYSTEM);
        }
        addRow(addGroup(rows), R.drawable.ic_line_settings, R.string.quick_all, R.string.quick_all_about,
                null, (AllSettingsActivity.Section) null);

        (repair != null ? repair : stops.get(0)).requestFocus();
        ChoiceSheet.slideIn(this, findViewById(R.id.panel), rtl);
    }

    /** The same way through cards and rows as in All settings. */
    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        int key = event.getKeyCode();
        if (key < KeyEvent.KEYCODE_DPAD_UP || key > KeyEvent.KEYCODE_DPAD_RIGHT) return super.dispatchKeyEvent(event);
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            if (rtl && key == KeyEvent.KEYCODE_DPAD_LEFT) key = KeyEvent.KEYCODE_DPAD_RIGHT;
            else if (rtl && key == KeyEvent.KEYCODE_DPAD_RIGHT) key = KeyEvent.KEYCODE_DPAD_LEFT;
            int next = SettingsFocus.next(key, at, cards, stops.size(), lastCard);
            if (next != SettingsFocus.SECTIONS && next != at) {
                if (at < cards) lastCard = at;
                stops.get(next).requestFocus();
            }
        }
        return true;
    }

    private NetworkCapabilities connection() {
        ConnectivityManager cm = getSystemService(ConnectivityManager.class);
        return cm == null ? null : cm.getNetworkCapabilities(cm.getActiveNetwork());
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
        group.setBackgroundResource(R.drawable.pane_glass);
        LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(-1, -2);
        place.topMargin = dp(10);
        rows.addView(group, place);
        return group;
    }

    private View addCard(LinearLayout line, int icon, int name, int about, String state, AllSettingsActivity.Section to) {
        View card = getLayoutInflater().inflate(R.layout.item_panel_card, line, false);
        if (line.getChildCount() > 0) ((LinearLayout.LayoutParams) card.getLayoutParams()).setMarginStart(dp(10));
        line.addView(card);
        return stop(card, icon, name, about, state, AllSettingsActivity.to(this, to));
    }

    private View addRow(LinearLayout group, int icon, int name, int about, String state, AllSettingsActivity.Section to) {
        return addRow(group, icon, name, about, state, AllSettingsActivity.to(this, to));
    }

    private View addRow(LinearLayout group, int icon, int name, int about, String state, Intent target) {
        if (group.getChildCount() > 0) group.addView(AllSettingsActivity.divider(this, 47));
        View row = getLayoutInflater().inflate(R.layout.item_pane_row, group, false);
        row.getLayoutParams().height = dp(42);
        row.findViewById(R.id.arrow).setVisibility(View.VISIBLE);
        row.setFocusable(true);
        group.addView(row);
        return stop(row, icon, name, about, state, target);
    }

    private static View alert(View row) {
        ((ImageView) row.findViewById(R.id.icon)).setImageTintList(ColorStateList.valueOf(0xFFFF8A80));
        return row;
    }

    private View stop(View view, int icon, int name, int about, String state, Intent target) {
        ((ImageView) view.findViewById(R.id.icon)).setImageResource(icon);
        ((TextView) view.findViewById(R.id.title)).setText(name);
        TextView status = view.findViewById(R.id.status);
        status.setText(state);
        status.setVisibility(state == null ? View.GONE : View.VISIBLE);
        int stop = stops.size();
        stops.add(view);
        view.setOnFocusChangeListener((v, focused) -> {
            if (((ViewGroup) v.getParent()).getBackground() != null) AllSettingsActivity.dividers(v, focused);
            if (!focused) return;
            at = stop;
            hint.setText(about);
        });
        view.setOnClickListener(v -> {
            try {
                startActivity(target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                finish();
            } catch (ActivityNotFoundException | SecurityException e) {
                Notice.show(this, R.string.not_available, false);
            }
        });
        return view;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
