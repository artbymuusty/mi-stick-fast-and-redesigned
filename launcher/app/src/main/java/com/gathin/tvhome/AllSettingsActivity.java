package com.gathin.tvhome;

import android.accessibilityservice.AccessibilityService;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.hardware.display.DisplayManager;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.format.DateFormat;
import android.text.format.Formatter;
import android.util.AttributeSet;
import android.view.Display;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextClock;
import android.widget.TextView;

import java.text.Collator;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/**
 * All settings in the launcher's own look: the sections at the start, and beside them the open section's cards (how
 * things stand now) and rows (what can be changed). The launcher's own choices change in place; the rest opens the
 * TV's page. A page the TV does not have gets no row (SystemSettings.known), so a firmware update that drops or
 * moves one leaves no dead row behind, and the TV's own settings stay reachable from the System section.
 */
public final class AllSettingsActivity extends Activity {
    private static final String AMBIENT = "com.google.android.tv.settings.ambient";
    private static final String ENERGY = "com.google.android.tv.settings.energymodes";
    private static final String DEVICE_NAME = "android.settings.DEVICE_NAME";
    private static final String PRIVACY = "android.settings.PRIVACY_SETTINGS";
    private static final String STATE_SECTION = "section", STATE_STOP = "stop";
    private static final Integer[] COLUMNS = {4, 5, 6, 7}, DOCK_OPACITIES = {100, 70, 50, 30};
    private static final String[] CLOCKS = {"system", "12", "24"};
    /** Holding Down runs through the sections; one is filled once the focus rests on it this long. */
    private static final long REST_MS = 60;
    /** How far down the page (from the pane's top, dp) a focused row may reach: the rest is lost on a TV that overscans. */
    private static final int LOWEST = 369;

    /** The section to open, by name; its first stop then has the focus. */
    private static final String OPEN = "open";

    enum Section {
        NETWORK(R.drawable.ic_line_wifi, R.string.all_network, R.string.all_network_about),
        DISPLAY(R.drawable.ic_line_tv, R.string.quick_display_sound, R.string.all_display_about),
        HOME(R.drawable.ic_line_home, R.string.quick_home, R.string.all_home_about),
        APPS(R.drawable.ic_line_apps, R.string.quick_apps, R.string.all_apps_about),
        STORAGE(R.drawable.ic_line_storage, R.string.all_storage_memory, R.string.all_storage_about),
        REMOTE(R.drawable.ic_line_remote, R.string.quick_accessories, R.string.all_accessories_about),
        ACCOUNTS(R.drawable.ic_line_account, R.string.all_accounts, R.string.all_accounts_about),
        SYSTEM(R.drawable.ic_line_settings, R.string.all_system, R.string.all_system_about),
        ABOUT(R.drawable.ic_line_info, R.string.all_about, R.string.all_about_about);

        final int icon, name, about;

        Section(int icon, int name, int about) {
            this.icon = icon;
            this.name = name;
            this.about = about;
        }
    }

    /** One card or row. Without an action it only tells, and the focus passes it by. */
    private static final class Item {
        final int icon;
        final CharSequence name;
        int hint;
        String badge;
        ResolveInfo app;
        Supplier<String> value = () -> null;
        Supplier<Drawable> picture;
        BooleanSupplier on;
        IntSupplier full;
        Runnable action;
        boolean arrow, alert;
        View view;

        Item(int icon, CharSequence name) {
            this.icon = icon;
            this.name = name;
        }

        Item says(String text) {
            value = () -> text;
            return this;
        }

        Item says(Supplier<String> text) {
            value = text;
            return this;
        }

        Item hint(int text) {
            hint = text;
            return this;
        }

        Item does(Runnable what) {
            action = what;
            return this;
        }
    }

    /** One app that can be opened, stopped or removed, with its name read off the UI thread. */
    private static final class App {
        final ResolveInfo entry;
        final String label;

        App(ResolveInfo entry, String label) {
            this.entry = entry;
            this.label = label;
        }
    }

    /** Fades what leaves at the top only, and leaves following the focus to the activity, which glides there. */
    public static final class Pane extends ScrollView {
        public Pane(Context context, AttributeSet attributes) {
            super(context, attributes);
        }

        @Override
        protected float getBottomFadingEdgeStrength() {
            return 0f;
        }

        @Override
        protected int computeScrollDeltaToGetChildRectOnScreen(Rect rect) {
            return 0;
        }
    }

    /** Labels and artwork open each app's resources: off the UI thread, one at a time. */
    private final ExecutorService loader = Executors.newSingleThreadExecutor();
    private final Map<String, Drawable> art = new HashMap<>();
    private final List<Item> cards = new ArrayList<>(), rows = new ArrayList<>(), stops = new ArrayList<>();
    private final View[] sections = new View[Section.values().length];
    private final Runnable fill = this::fill;
    private List<App> apps;
    private Section section = Section.DISPLAY;
    /** The focused stop of the open section, or SettingsFocus.SECTIONS while the focus is in the list. */
    private int at = SettingsFocus.SECTIONS;
    private int lastCard;
    /** jump: the pane was just filled, so its first scroll is no movement the eye should follow. */
    private boolean filling, pending, jump, rtl;
    private LinearLayout pane;
    private Pane scroll;
    private TextView title, hint;
    private SharedPreferences choices;
    private Config config;
    private int columns, dockOpacity;
    private String clockFormat;
    private boolean animations, effects;

    /** All settings at one of its sections, or with the focus in the list of them (null). Always a fresh page. */
    static Intent to(Context from, Section section) {
        Intent page = new Intent(from, AllSettingsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        return section == null ? page : page.putExtra(OPEN, section.name());
    }

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(LauncherLocale.wrap(base));   // locale
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_all_settings);
        rtl = getResources().getBoolean(R.bool.rtl_menu_bar);
        if (rtl) findViewById(android.R.id.content).setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        SettingsSky sky = new SettingsSky();
        getWindow().setBackgroundDrawable(rtl ? sky.mirrored() : sky);
        pane = findViewById(R.id.rows);
        scroll = findViewById(R.id.scroll);
        title = findViewById(R.id.pageTitle);
        hint = findViewById(R.id.rowHint);
        choices = getSharedPreferences(Config.SETTINGS_NAME, MODE_PRIVATE);
        // After an update took Home or the remote's keys away, open where that is put right.
        if (!StockHomeWatch.isHome(this)) section = Section.HOME;
        else if (StockHomeWatch.helper() == null) section = Section.REMOTE;
        String asked = getIntent().getStringExtra(OPEN);
        if (asked != null) {
            section = Section.valueOf(asked);
            at = 0;
        }
        if (state != null) {
            section = Section.values()[state.getInt(STATE_SECTION)];
            at = state.getInt(STATE_STOP);
        }
        LinearLayout list = findViewById(R.id.sections);
        for (Section s : Section.values()) {
            View row = LayoutInflater.from(this).inflate(R.layout.item_pane_section, list, false);
            ((ImageView) row.findViewById(R.id.icon)).setImageResource(s.icon);
            ((TextView) row.findViewById(R.id.title)).setText(s.name);
            row.setOnFocusChangeListener((v, focused) -> {
                if (focused && !filling) rest(s);
            });
            row.setOnClickListener(v -> {
                rest(s);
                enter();
            });
            list.addView(row);
            sections[s.ordinal()] = row;
        }
    }

    /** Filled again each time it comes back to the front: what a page of the TV changed shows at once. */
    @Override
    protected void onResume() {
        super.onResume();
        config = Config.load(this);
        columns = config.columns;
        dockOpacity = config.dockOpacity;
        clockFormat = config.clockFormat;
        animations = config.animations;
        effects = animations && config.advancedEffects;
        clock();
        network();
        sections[Section.HOME.ordinal()].findViewById(R.id.alert)
                .setVisibility(StockHomeWatch.isHome(this) ? View.GONE : View.VISIBLE);
        sections[Section.REMOTE.ordinal()].findViewById(R.id.alert)
                .setVisibility(StockHomeWatch.helper() != null ? View.GONE : View.VISIBLE);
        fill();
        loadApps();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt(STATE_SECTION, section.ordinal());
        out.putInt(STATE_STOP, at);
    }

    @Override
    protected void onDestroy() {
        pane.removeCallbacks(fill);
        loader.shutdownNow();
        super.onDestroy();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (at == SettingsFocus.SECTIONS) super.onBackPressed();
        else sections[section.ordinal()].requestFocus();
    }

    // ---- The remote ----

    /** The arrows go where the page says, not where a search by position would: always the section's first stop. */
    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        int key = event.getKeyCode();
        if (key < KeyEvent.KEYCODE_DPAD_UP || key > KeyEvent.KEYCODE_DPAD_RIGHT) return super.dispatchKeyEvent(event);
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            if (rtl && key == KeyEvent.KEYCODE_DPAD_LEFT) key = KeyEvent.KEYCODE_DPAD_RIGHT;
            else if (rtl && key == KeyEvent.KEYCODE_DPAD_RIGHT) key = KeyEvent.KEYCODE_DPAD_LEFT;
            move(key);
        }
        return true;
    }

    private void move(int key) {
        if (at == SettingsFocus.SECTIONS) {
            int step = key == KeyEvent.KEYCODE_DPAD_UP ? -1 : key == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : 0;
            if (step != 0) sections[Math.max(0, Math.min(sections.length - 1, section.ordinal() + step))].requestFocus();
            else if (key == KeyEvent.KEYCODE_DPAD_RIGHT) enter();
            return;
        }
        int leading = 0;
        for (Item card : cards) if (card.action != null) leading++;
        int next = SettingsFocus.next(key, at, leading, stops.size(), lastCard);
        if (next == SettingsFocus.SECTIONS) sections[section.ordinal()].requestFocus();
        else {
            if (at < leading) lastCard = at;
            stops.get(next).view.requestFocus();
        }
    }

    private void enter() {
        if (pending) fill();
        lastCard = 0;
        if (!stops.isEmpty()) stops.get(0).view.requestFocus();
    }

    /** The focus rests on a section: mark it now, fill the pane once it stays. */
    private void rest(Section next) {
        at = SettingsFocus.SECTIONS;
        if (next == section) {
            if (!pending) hint.setText(section.about);
            return;
        }
        section = next;
        mark();
        pane.removeCallbacks(fill);
        pending = true;
        pane.postDelayed(fill, REST_MS);
    }

    private void mark() {
        for (int i = 0; i < sections.length; i++) sections[i].setSelected(i == section.ordinal());
    }

    /** Keeps the focused row, and the one after it, above the page's lower edge. */
    private void follow(Item item) {
        if (item.view == null || !item.view.isAttachedToWindow()) return;
        int top = 0;
        if (rows.contains(item)) {
            Rect place = new Rect(0, 0, item.view.getWidth(), item.view.getHeight());
            pane.offsetDescendantRectToMyCoords(item.view, place);
            boolean last = item == rows.get(rows.size() - 1);
            top = Math.max(0, place.bottom + (last ? 0 : place.height()) - dp(LOWEST));
        }
        if (animations && !jump) scroll.smoothScrollTo(0, top);
        else scroll.scrollTo(0, top);
        jump = false;
    }

    // ---- The pane ----

    private void fill() {
        pane.removeCallbacks(fill);
        pending = false;
        filling = true;
        int wanted = at;
        cards.clear();
        rows.clear();
        stops.clear();
        switch (section) {
            case NETWORK: networkSection(); break;
            case DISPLAY: displaySection(); break;
            case HOME: homeSection(); break;
            case APPS: appsSection(); break;
            case STORAGE: storageSection(); break;
            case REMOTE: remoteSection(); break;
            case ACCOUNTS: accountsSection(); break;
            case SYSTEM: systemSection(); break;
            default: aboutSection();
        }
        pane.removeAllViews();
        title.setText(section.name);
        hint.setText(section.about);
        mark();
        if (!cards.isEmpty()) {
            LinearLayout line = new LinearLayout(this);
            for (Item card : cards) {
                place(card, line, R.layout.item_pane_card);
                LinearLayout.LayoutParams size = (LinearLayout.LayoutParams) card.view.getLayoutParams();
                if (line.getChildCount() > 1) size.setMarginStart(dp(11));
                if (card.full != null) size.height = dp(123);
            }
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, -2);
            size.bottomMargin = dp(11);
            pane.addView(line, size);
        }
        if (!rows.isEmpty()) {
            LinearLayout group = new LinearLayout(this);
            group.setOrientation(LinearLayout.VERTICAL);
            group.setBackgroundResource(R.drawable.pane_glass);
            for (Item row : rows) {
                if (group.getChildCount() > 0) group.addView(divider(this, row.app != null ? 73 : 47));
                place(row, group, R.layout.item_pane_row);
            }
            pane.addView(group, new LinearLayout.LayoutParams(-1, -2));
        }
        filling = false;
        scroll.scrollTo(0, 0);
        jump = wanted != SettingsFocus.SECTIONS;
        if (wanted != SettingsFocus.SECTIONS && !stops.isEmpty())
            stops.get(Math.max(0, Math.min(stops.size() - 1, wanted))).view.requestFocus();
        else sections[section.ordinal()].requestFocus();
    }

    /** The line between two rows, from start (dp): under the names, not under the pictures. */
    static View divider(Context context, int start) {
        float density = context.getResources().getDisplayMetrics().density;
        View line = new View(context);
        line.setBackgroundColor(0x24A9C1FF);
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, Math.round(density));
        size.setMarginStart(Math.round(start * density));
        size.setMarginEnd(Math.round(14 * density));
        line.setLayoutParams(size);
        return line;
    }

    private void place(Item item, LinearLayout into, int layout) {
        View view = item.view = LayoutInflater.from(this).inflate(layout, into, false);
        ((TextView) view.findViewById(R.id.title)).setText(item.name);
        ImageView icon = view.findViewById(R.id.icon);
        if (item.app != null) artwork(icon, item.app);
        else if (item.icon != 0) icon.setImageResource(item.icon);
        if (item.picture != null) {
            icon.getLayoutParams().width = ViewGroup.LayoutParams.WRAP_CONTENT;
            icon.setScaleType(ImageView.ScaleType.CENTER);
        }
        if (item.alert) icon.setImageTintList(ColorStateList.valueOf(0xFFFF8A80));
        if (item.badge != null) {
            icon.setVisibility(View.GONE);
            TextView badge = view.findViewById(R.id.badge);
            badge.setVisibility(View.VISIBLE);
            badge.setText(item.badge);
        }
        view.findViewById(R.id.arrow).setVisibility(item.arrow ? View.VISIBLE : View.GONE);
        bind(item);
        into.addView(view);
        if (item.action == null) return;
        int stop = stops.size();
        stops.add(item);
        view.setFocusable(true);
        view.setOnClickListener(v -> {
            item.action.run();
            for (Item card : cards) bind(card);
            for (Item row : rows) bind(row);
        });
        view.setOnFocusChangeListener((v, focused) -> {
            dividers(v, focused);
            if (!focused) return;
            at = stop;
            hint.setText(item.hint != 0 ? item.hint : section.about);
            if (scroll.isLayoutRequested()) scroll.post(() -> follow(item));
            else follow(item);
        });
    }

    /** The lines above and below a focused row give way to its blue. */
    static void dividers(View row, boolean focused) {
        if (!(row.getParent() instanceof ViewGroup)) return;
        ViewGroup group = (ViewGroup) row.getParent();
        int place = group.indexOfChild(row);
        for (int i = place - 1; i <= place + 1; i += 2) {
            View line = group.getChildAt(i);
            if (line != null && !line.isFocusable() && line.findViewById(R.id.title) == null)
                line.setVisibility(focused ? View.INVISIBLE : View.VISIBLE);
        }
    }

    /** What can change while the page is open: the value, the switch, the bar and the drawn picture. */
    private void bind(Item item) {
        View view = item.view;
        if (view == null) return;
        String value = item.value.get();
        TextView status = view.findViewById(R.id.status);
        status.setText(value);
        status.setVisibility(value == null || value.isEmpty() ? View.GONE : View.VISIBLE);
        if (item.picture != null) ((ImageView) view.findViewById(R.id.icon)).setImageDrawable(item.picture.get());
        if (item.on != null) {
            boolean on = item.on.getAsBoolean();
            view.findViewById(R.id.toggle).setVisibility(View.VISIBLE);
            view.setActivated(on);
            view.setContentDescription(item.name + ", " + getString(on ? R.string.on : R.string.off));
        }
        if (item.full != null) {
            ProgressBar bar = view.findViewById(R.id.meter);
            bar.setVisibility(View.VISIBLE);
            bar.setProgress(item.full.getAsInt());
        }
    }

    private Item card(int icon, int name) {
        Item item = new Item(icon, getString(name));
        cards.add(item);
        return item;
    }

    private Item row(int icon, int name) {
        Item item = new Item(icon, getString(name));
        rows.add(item);
        return item;
    }

    /** A card that opens one of the TV's pages, or only tells when the TV has no such page. */
    private Item card(int icon, int name, Intent target) {
        Item item = card(icon, name);
        return target == null ? item : leads(item, target);
    }

    /** A row that opens one of the TV's pages; no row when the TV has no such page. */
    private Item row(int icon, int name, Intent target) {
        return target == null ? new Item(icon, "") : leads(row(icon, name), target);
    }

    /** In this task, so Back from the page returns here. */
    private Item leads(Item item, Intent target) {
        item.arrow = true;
        return item.does(() -> {
            try {
                startActivity(target);
            } catch (ActivityNotFoundException | SecurityException e) {
                Notice.show(this, R.string.not_available, false);
            }
        });
    }

    /** Only after something went wrong, a firmware update above all: the first row leads to what puts it right. */
    private void repair(int icon, int name, int explain, Intent target) {
        row(icon, name, target).hint(explain).alert = true;
    }

    // ---- Sections ----

    private void networkSection() {
        ConnectivityManager cm = getSystemService(ConnectivityManager.class);
        NetworkCapabilities now = cm.getNetworkCapabilities(cm.getActiveNetwork());
        WifiInfo wifi = wifi(now);
        boolean wired = now != null && now.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET);
        card(wired ? R.drawable.ic_line_globe : R.drawable.ic_line_wifi, wired ? R.string.quick_wired : R.string.quick_network)
                .says(connection(this, now));
        if (wifi != null && wifi.getLinkSpeed() > 0)
            card(R.drawable.ic_line_speed, R.string.all_link_speed).says(wifi.getLinkSpeed() + " Mbps");
        String address = address(cm.getLinkProperties(cm.getActiveNetwork()));
        if (address != null) card(R.drawable.ic_line_globe, R.string.all_ip).says(address);
        row(R.drawable.ic_line_wifi, R.string.all_choose_network, SystemSettings.intent(this, Settings.ACTION_WIFI_SETTINGS))
                .hint(R.string.all_choose_network_hint);
        row(R.drawable.ic_line_speed, R.string.all_speed_test, launch(getString(R.string.speed_test_app)))
                .hint(R.string.all_speed_test_hint);
    }

    private void displaySection() {
        Intent page = SystemSettings.known(this, Settings.ACTION_SOUND_SETTINGS);
        Display screen = getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
        Display.Mode mode = screen.getMode();
        int lines = lines(mode);
        Item size = card(0, R.string.all_resolution, page).hint(R.string.all_resolution_hint)
                .says(resolution(this));
        size.badge = lines >= 2160 ? "4K" : lines >= 720 ? "HD" : "SD";
        Item range = card(0, R.string.all_hdr, page).hint(R.string.all_hdr_hint).says(hdr(screen, mode));
        range.badge = "HDR";
        card(R.drawable.ic_line_sound, R.string.all_sound_output, page).hint(R.string.all_sound_output_hint).says(sound());
        row(R.drawable.ic_line_position, R.string.all_position, page).hint(R.string.all_position_hint);
        row(R.drawable.ic_line_film, R.string.all_frame_rate, page).hint(R.string.all_frame_rate_hint).says(frameRate());
        row(R.drawable.ic_line_captions, R.string.all_captions, SystemSettings.known(this, Settings.ACTION_CAPTIONING_SETTINGS))
                .hint(R.string.all_captions_hint);
        row(R.drawable.ic_line_moon, R.string.all_ambient, SystemSettings.known(this, AMBIENT)).hint(R.string.all_ambient_hint);
        row(R.drawable.ic_line_power, R.string.all_energy, SystemSettings.known(this, ENERGY)).hint(R.string.all_energy_hint);
    }

    private void homeSection() {
        if (!StockHomeWatch.isHome(this)) repair(R.drawable.ic_line_home, R.string.all_repair_home,
                R.string.all_repair_home_hint, new Intent(this, HomeSettingsActivity.class));
        Item layout = card(0, R.string.all_columns).hint(R.string.all_columns_hint)
                .says(() -> getString(R.string.all_columns_value, columns))
                .does(() -> {
                    columns = SettingsFocus.after(COLUMNS, columns);
                    choices.edit().putInt("columns", columns).apply();
                    LauncherSettingsActivity.changed(choices);
                });
        layout.picture = () -> new Bars(columns, getResources().getDisplayMetrics().density);
        card(R.drawable.ic_line_clock, R.string.all_clock).hint(R.string.all_clock_hint)
                .says(() -> getString("12".equals(clockFormat) ? R.string.clock_format_12
                        : "24".equals(clockFormat) ? R.string.clock_format_24 : R.string.clock_format_system))
                .does(() -> {
                    clockFormat = SettingsFocus.after(CLOCKS, clockFormat);
                    choices.edit().putString(Config.CLOCK_FORMAT_KEY, clockFormat).apply();
                    LauncherSettingsActivity.changed(choices);
                    clock();
                });
        card(R.drawable.ic_line_wallpaper, R.string.wallpaper_label).hint(R.string.all_wallpaper_hint)
                .says(() -> LauncherSettingsActivity.wallpaperLabel(this, choices))
                .does(() -> LauncherSettingsActivity.pickWallpaper(this, choices, this::fill)).arrow = true;
        row(R.drawable.ic_line_play, R.string.all_animations).hint(R.string.all_animations_hint)
                .does(() -> motion(!animations, false)).on = () -> animations;
        row(R.drawable.ic_line_effects, R.string.advanced_effects).hint(R.string.all_effects_hint)
                // The effects are motion too: switching them on brings the animations along.
                .does(() -> motion(animations || !effects, !effects)).on = () -> effects;
        row(R.drawable.ic_line_dock, R.string.dock_opacity_label).hint(R.string.all_dock_hint)
                .says(() -> java.text.NumberFormat.getPercentInstance(locale()).format(dockOpacity / 100.0))
                .does(() -> {
                    dockOpacity = SettingsFocus.after(DOCK_OPACITIES, dockOpacity);
                    choices.edit().putInt(Config.DOCK_OPACITY_KEY, dockOpacity).apply();
                    LauncherSettingsActivity.changed(choices);
                });
        if (config.openOnStartChoice) {
            row(R.drawable.ic_line_power, R.string.open_on_start_label).hint(R.string.all_open_on_start_hint)
                    .says(() -> LauncherSettingsActivity.openOnStartLabel(this, choices))
                    .does(() -> LauncherSettingsActivity.pickOpenOnStart(this, choices, this::fill)).arrow = true;
        }
        row(R.drawable.ic_line_home, R.string.all_default_home, new Intent(this, HomeSettingsActivity.class))
                .hint(R.string.all_default_home_hint)
                .says(StockHomeWatch.isHome(this) ? getString(R.string.all_this_home) : null);
    }

    private void motion(boolean moving, boolean more) {
        animations = moving;
        effects = more;
        choices.edit().putBoolean("animations", moving).putBoolean("advanced_effects", more).apply();
        LauncherSettingsActivity.changed(choices);
    }

    private void appsSection() {
        card(R.drawable.ic_line_apps, R.string.all_every_app,
                SystemSettings.intent(this, Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS))
                .hint(R.string.all_every_app_hint).says(getString(R.string.all_every_app_value));
        Intent sources = SystemSettings.known(this, Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES);
        if (sources != null) card(R.drawable.ic_line_package, R.string.all_unknown_sources, sources)
                .hint(R.string.all_unknown_sources_hint).says(getString(R.string.all_unknown_sources_value));
        if (apps == null) return;
        for (App app : apps) {
            Intent info = SystemSettings.appInfo(this, app.entry.activityInfo.packageName);
            if (info == null) return;
            Item item = leads(new Item(0, app.label), info).hint(R.string.all_app_hint);
            item.app = app.entry;
            rows.add(item);
        }
    }

    private void storageSection() {
        java.io.File data = Environment.getDataDirectory();
        long total = data.getTotalSpace(), used = total - data.getUsableSpace();
        card(R.drawable.ic_line_storage, R.string.quick_storage).says(usedOf(used, total)).full = () -> share(used, total);
        long[] memory = MemoryCleaner.usage(this);
        card(R.drawable.ic_line_memory, R.string.all_memory).says(() -> usedOf(memory[0], memory[1]))
                .full = () -> share(memory[0], memory[1]);
        if (MemoryCleaner.available()) {
            String[] state = {null};
            Item clean = row(R.drawable.ic_line_clean, R.string.clean).hint(R.string.all_clean_hint).says(() -> state[0]);
            clean.does(() -> {
                if (!MemoryCleaner.run(this, freed -> {
                    state[0] = cleaned(this, freed);
                    long[] after = MemoryCleaner.usage(this);
                    memory[0] = after[0];
                    memory[1] = after[1];
                    // The page may show another section by now; these views are then gone and nobody sees them.
                    for (Item card : cards) bind(card);
                    bind(clean);
                })) return;
                state[0] = getString(R.string.cleaning);
            });
        }
        row(R.drawable.ic_line_storage, R.string.all_storage_detail,
                SystemSettings.known(this, Settings.ACTION_INTERNAL_STORAGE_SETTINGS)).hint(R.string.all_storage_detail_hint);
    }

    private void remoteSection() {
        boolean helper = StockHomeWatch.helper() != null;
        if (!helper) repair(R.drawable.ic_line_remote, R.string.all_repair_keys, R.string.all_repair_keys_hint,
                SystemSettings.intent(this, Settings.ACTION_ACCESSIBILITY_SETTINGS));
        card(R.drawable.ic_line_remote, R.string.all_remote_keys)
                .says(getString(helper ? R.string.all_remote_keys_on : R.string.off));
        String keys = keyApps();
        if (keys != null) card(R.drawable.ic_line_play, R.string.all_app_keys).says(keys);
        Intent pairing = SystemSettings.known(this, SystemSettings.ACTION_CONNECT_INPUT);
        row(R.drawable.ic_line_device, R.string.all_pair,
                pairing != null ? pairing : SystemSettings.intent(this, Settings.ACTION_SETTINGS))
                .hint(pairing != null ? R.string.all_accessories_hint : R.string.all_accessories_list_hint);
        row(R.drawable.ic_line_tv, R.string.all_cec, SystemSettings.known(this, Settings.ACTION_SOUND_SETTINGS))
                .hint(R.string.all_cec_hint);
        row(R.drawable.ic_line_keyboard, R.string.all_keyboard,
                SystemSettings.known(this, Settings.ACTION_INPUT_METHOD_SETTINGS)).hint(R.string.all_keyboard_hint);
    }

    private void accountsSection() {
        row(R.drawable.ic_line_account, R.string.all_google_accounts, SystemSettings.known(this, Settings.ACTION_SYNC_SETTINGS))
                .hint(R.string.all_accounts_hint);
        row(R.drawable.ic_line_privacy, R.string.all_privacy, SystemSettings.known(this, PRIVACY))
                .hint(R.string.all_privacy_hint);
        row(R.drawable.ic_line_shield, R.string.all_security, SystemSettings.known(this, Settings.ACTION_SECURITY_SETTINGS))
                .hint(R.string.all_security_hint);
    }

    private void systemSection() {
        String patch = patch(this, "LLLL yyyy");
        card(R.drawable.ic_line_update, R.string.quick_update, SystemSettings.known(this, SystemSettings.ACTION_SYSTEM_UPDATE))
                .hint(R.string.all_update_hint).says(patch == null ? null : getString(R.string.all_last_patch, patch));
        AccessibilityService helper = StockHomeWatch.helper();
        if (helper != null) {
            card(R.drawable.ic_line_restart, R.string.all_restart).hint(R.string.all_restart_hint).says(this::uptime)
                    .does(() -> helper.performGlobalAction(AccessibilityService.GLOBAL_ACTION_POWER_DIALOG)).arrow = true;
        }
        Locale locale = locale();
        row(R.drawable.ic_line_globe, R.string.all_language, SystemSettings.known(this, Settings.ACTION_LOCALE_SETTINGS))
                .hint(R.string.all_language_hint).says(locale.getDisplayLanguage(locale));
        row(R.drawable.ic_line_clock, R.string.all_date_time, SystemSettings.known(this, Settings.ACTION_DATE_SETTINGS))
                .hint(R.string.all_date_time_hint).says(() -> DateFormat.getTimeFormat(this).format(new Date()));
        row(R.drawable.ic_line_accessibility, R.string.all_accessibility,
                SystemSettings.known(this, Settings.ACTION_ACCESSIBILITY_SETTINGS)).hint(R.string.all_accessibility_hint);
        if (Settings.Global.getInt(getContentResolver(), Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) != 0) {
            row(R.drawable.ic_line_code, R.string.all_developer,
                    SystemSettings.known(this, Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
                    .hint(R.string.all_developer_hint);
        }
        row(R.drawable.ic_line_settings, R.string.all_classic, SystemSettings.intent(this, Settings.ACTION_SETTINGS))
                .hint(R.string.all_classic_hint);
    }

    private void aboutSection() {
        card(R.drawable.ic_line_device, R.string.all_model).says(Build.MODEL);
        card(R.drawable.ic_line_info, R.string.all_android).says(Build.VERSION.RELEASE);
        String patch = patch(this, "d MMMM yyyy");
        if (patch != null) card(R.drawable.ic_line_shield, R.string.all_patch).says(patch);
        row(R.drawable.ic_line_name, R.string.all_device_name, SystemSettings.known(this, DEVICE_NAME))
                .hint(R.string.all_device_name_hint)
                .says(Settings.Global.getString(getContentResolver(), Settings.Global.DEVICE_NAME));
        row(R.drawable.ic_line_info, R.string.all_details, SystemSettings.known(this, Settings.ACTION_DEVICE_INFO_SETTINGS))
                .hint(R.string.all_details_hint);
    }

    // ---- What the TV reports ----

    /** The line at the top end: what carries the connection, and the clock. No network name: reading it needs location. */
    private void network() {
        ConnectivityManager cm = getSystemService(ConnectivityManager.class);
        NetworkCapabilities now = cm.getNetworkCapabilities(cm.getActiveNetwork());
        boolean wired = now != null && now.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET);
        String band = band(this, wifi(now));
        ((ImageView) findViewById(R.id.networkIcon))
                .setImageResource(wired ? R.drawable.ic_line_globe : R.drawable.ic_line_wifi);
        ((TextView) findViewById(R.id.networkState)).setText(now == null ? getString(R.string.offline)
                : wired ? getString(R.string.quick_wired) : band != null ? band : getString(R.string.connected));
    }

    private void clock() {
        TextClock clock = findViewById(R.id.clock);
        clock.setFormat12Hour("h:mm");
        clock.setFormat24Hour("HH:mm");
        ClockFormat.apply(clock, clockFormat);
    }

    private static WifiInfo wifi(NetworkCapabilities now) {
        return Build.VERSION.SDK_INT >= 29 && now != null && now.getTransportInfo() instanceof WifiInfo
                ? (WifiInfo) now.getTransportInfo() : null;
    }

    /** "Connected, 5 GHz", or that there is no connection. */
    static String connection(Context context, NetworkCapabilities now) {
        String band = band(context, wifi(now));
        return context.getString(now == null ? R.string.offline : R.string.connected) + (band == null ? "" : ", " + band);
    }

    private static int lines(Display.Mode mode) {
        return Math.min(mode.getPhysicalHeight(), mode.getPhysicalWidth());
    }

    /** The picture sent to the TV: "1080p, 60 Hz". */
    static String resolution(Context context) {
        Display.Mode mode = context.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY).getMode();
        int lines = lines(mode);
        return (lines >= 2160 ? "4K" : lines + "p") + ", " + Math.round(mode.getRefreshRate()) + " Hz";
    }

    private static String band(Context context, WifiInfo wifi) {
        int mhz = wifi == null ? 0 : wifi.getFrequency();
        return mhz <= 0 ? null : mhz > 5900 ? "6 GHz" : mhz > 4900 ? "5 GHz"
                : "2.4 GHz".replace('.', java.text.DecimalFormatSymbols.getInstance(locale(context)).getDecimalSeparator());
    }

    private static String address(LinkProperties link) {
        if (link == null) return null;
        for (LinkAddress a : link.getLinkAddresses()) {
            if (a.getAddress().getAddress().length == 4) return a.getAddress().getHostAddress();   // IPv4
        }
        return null;
    }

    /** The best HDR format the screen takes, or that it takes none. */
    @SuppressWarnings("deprecation")
    private String hdr(Display screen, Display.Mode mode) {
        int[] types = new int[0];
        if (Build.VERSION.SDK_INT >= 34) types = mode.getSupportedHdrTypes();
        else if (screen.getHdrCapabilities() != null) types = screen.getHdrCapabilities().getSupportedHdrTypes();
        Set<Integer> known = new HashSet<>();
        for (int type : types) known.add(type);
        return known.contains(Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION) ? "Dolby Vision"
                : known.contains(Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS) ? "HDR10+"
                : known.contains(Display.HdrCapabilities.HDR_TYPE_HDR10) ? "HDR10"
                : known.contains(Display.HdrCapabilities.HDR_TYPE_HLG) ? "HLG" : getString(R.string.all_unsupported);
    }

    /** How surround sound is chosen (Android 12L and later), or null. */
    private String sound() {
        if (Build.VERSION.SDK_INT < 32) return null;
        switch (getSystemService(AudioManager.class).getEncodedSurroundMode()) {
            case AudioManager.ENCODED_SURROUND_OUTPUT_AUTO: return getString(R.string.all_automatic);
            case AudioManager.ENCODED_SURROUND_OUTPUT_NEVER: return getString(R.string.all_stereo);
            case AudioManager.ENCODED_SURROUND_OUTPUT_ALWAYS:
            case AudioManager.ENCODED_SURROUND_OUTPUT_MANUAL: return getString(R.string.all_by_hand);
            default: return null;
        }
    }

    private String frameRate() {
        if (Build.VERSION.SDK_INT < 31) return null;
        switch (getSystemService(DisplayManager.class).getMatchContentFrameRateUserPreference()) {
            case DisplayManager.MATCH_CONTENT_FRAMERATE_NEVER: return getString(R.string.off);
            case DisplayManager.MATCH_CONTENT_FRAMERATE_SEAMLESSS_ONLY: return getString(R.string.all_seamless);
            case DisplayManager.MATCH_CONTENT_FRAMERATE_ALWAYS: return getString(R.string.all_always);
            default: return null;
        }
    }

    /** The names of the apps the remote's own buttons open, as installed. */
    private String keyApps() {
        PackageManager pm = getPackageManager();
        StringBuilder names = new StringBuilder();
        for (String entry : config.appKeys) {
            String pkg = entry.substring(entry.lastIndexOf(':') + 1).trim();
            try {
                String name = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
                if (names.indexOf(name) >= 0) continue;
                names.append(names.length() == 0 ? "" : ", ").append(name);
            } catch (PackageManager.NameNotFoundException notInstalled) {
                // Its button does nothing, so it is not named.
            }
        }
        return names.length() == 0 ? null : names.toString();
    }

    private Intent launch(String pkg) {
        if (pkg.isEmpty()) return null;
        PackageManager pm = getPackageManager();
        Intent tv = pm.getLeanbackLaunchIntentForPackage(pkg);
        return tv != null ? tv : pm.getLaunchIntentForPackage(pkg);
    }

    static String patch(Context context, String pattern) {
        try {
            return LocalDate.parse(Build.VERSION.SECURITY_PATCH).format(DateTimeFormatter.ofPattern(pattern, locale(context)));
        } catch (DateTimeParseException unknown) {
            return null;
        }
    }

    private String uptime() {
        long minutes = SystemClock.elapsedRealtime() / 60_000;
        return minutes >= 1440 ? getString(R.string.all_up_days, minutes / 1440)
                : minutes >= 60 ? getString(R.string.all_up_hours, minutes / 60) : getString(R.string.all_up_minutes, minutes);
    }

    private String usedOf(long used, long total) {
        return getString(R.string.all_used_of, Formatter.formatShortFileSize(this, used),
                Formatter.formatShortFileSize(this, total));
    }

    static int share(long used, long total) {
        return total <= 0 ? 0 : (int) (used * 1000 / total);
    }

    /** What the Clean up pill and row say afterwards. */
    static String cleaned(Context context, long freedMb) {
        return freedMb == MemoryCleaner.FAILED ? context.getString(R.string.clean_failed)
                : freedMb < 10 ? context.getString(R.string.clean_already) : context.getString(R.string.cleaned, freedMb);
    }

    private Locale locale() {
        return locale(this);
    }

    private static Locale locale(Context context) {
        return context.getResources().getConfiguration().getLocales().get(0);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    // ---- Apps ----

    /** Every app with a TV entry, and what the owner installed besides; the page is refilled when it is on show. */
    private void loadApps() {
        PackageManager pm = getPackageManager();
        String self = getPackageName(), settings = "com.android.tv.settings";
        Map<String, String> names = config.appLabels;
        Collator order = Collator.getInstance(locale());
        loader.execute(() -> {
            List<App> found = new ArrayList<>();
            Set<String> seen = new HashSet<>();
            seen.add(self);
            seen.add(settings);
            for (String kind : new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
                for (ResolveInfo entry : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(kind), 0)) {
                    ApplicationInfo info = entry.activityInfo.applicationInfo;
                    if (kind.equals(Intent.CATEGORY_LAUNCHER) && (info.flags & ApplicationInfo.FLAG_SYSTEM) != 0) continue;
                    if (!seen.add(info.packageName)) continue;
                    String label = names.get(info.packageName);
                    if (label == null) try {
                        label = Cards.cleanLabel(String.valueOf(info.loadLabel(pm)), info.packageName);
                    } catch (RuntimeException unavailable) {
                        label = info.packageName;
                    }
                    found.add(new App(entry, label));
                }
            }
            found.sort((a, b) -> order.compare(a.label, b.label));
            runOnUiThread(() -> {
                if (isDestroyed() || same(apps, found)) return;
                apps = found;
                if (section == Section.APPS && !pending) fill();
            });
        });
    }

    private static boolean same(List<App> a, List<App> b) {
        if (a == null || a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) {
            if (!a.get(i).label.equals(b.get(i).label) || !a.get(i).entry.activityInfo.packageName
                    .equals(b.get(i).entry.activityInfo.packageName)) return false;
        }
        return true;
    }

    private void artwork(ImageView view, ResolveInfo app) {
        view.getLayoutParams().width = dp(46);
        view.getLayoutParams().height = dp(26);
        String pkg = app.activityInfo.packageName;
        Drawable known = art.get(pkg);
        view.setImageDrawable(known);
        if (known != null) return;
        PackageManager pm = getPackageManager();
        int width = dp(46), height = dp(26), corner = dp(5);
        loader.execute(() -> {
            Bitmap small;
            try {
                small = thumbnail(pm, app, width, height, corner);
            } catch (RuntimeException unavailable) {
                return;
            }
            Drawable picture = new BitmapDrawable(getResources(), small);
            runOnUiThread(() -> {
                art.put(pkg, picture);
                view.setImageDrawable(picture);
            });
        });
    }

    /** The app's TV banner, or its icon on a plain card, drawn once at the size of the row. */
    private static Bitmap thumbnail(PackageManager pm, ResolveInfo app, int width, int height, int corner) {
        Drawable banner = app.activityInfo.loadBanner(pm);
        if (banner == null) banner = app.activityInfo.applicationInfo.loadBanner(pm);
        boolean fits = banner != null && AppAdapter.isBannerShaped(banner.getIntrinsicWidth(), banner.getIntrinsicHeight());
        Bitmap out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        Path card = new Path();
        card.addRoundRect(0, 0, width, height, corner, corner, Path.Direction.CW);
        canvas.clipPath(card);
        canvas.drawColor(0xFF27314A);
        Drawable picture = fits ? banner : app.loadIcon(pm);
        if (picture == null) return out;
        int side = height * 4 / 5;
        if (fits) picture.setBounds(0, 0, width, height);
        else picture.setBounds((width - side) / 2, (height - side) / 2, (width + side) / 2, (height + side) / 2);
        picture.draw(canvas);
        return out;
    }

    /** As many small tiles as Home has in a row. */
    private static final class Bars extends Drawable {
        private final int count;
        private final float unit;
        private final Paint white = new Paint(Paint.ANTI_ALIAS_FLAG);

        Bars(int count, float unit) {
            this.count = count;
            this.unit = unit;
            white.setColor(0xFFFFFFFF);
        }

        @Override
        public void draw(Canvas canvas) {
            Rect all = getBounds();
            float scale = all.width() / (float) getIntrinsicWidth(), tile = 11 * unit * scale, step = 14 * unit * scale;
            for (int i = 0; i < count; i++) {
                float left = all.left + i * step;
                canvas.drawRoundRect(left, all.top, left + tile, all.bottom, 3 * unit * scale, 3 * unit * scale, white);
            }
        }

        @Override
        public int getIntrinsicWidth() {
            return Math.round((14 * count - 3) * unit);
        }

        @Override
        public int getIntrinsicHeight() {
            return Math.round(18 * unit);
        }

        @Override
        public void setAlpha(int alpha) {
        }

        @Override
        public void setColorFilter(ColorFilter filter) {
        }

        @Override
        @SuppressWarnings("deprecation")
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
