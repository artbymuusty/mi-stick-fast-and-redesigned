package com.gathin.tvhome;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.text.Collator;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Predicate;

/**
 * On-demand installed-app picker: a full page of banner cards, first the apps that are not on Home, then those that
 * are. No backdrop capture or blur.
 */
final class AppLibraryDialog {
    /**
     * The catalogue, the labels and the icons load here, off the UI thread: each label and icon opens the app's
     * resources, and on a TCL G09 that froze Home for 60-140 ms (2 to 4 janky frames) every time the library opened.
     */
    private static final ExecutorService LOADER = Executors.newSingleThreadExecutor();
    /** Labels kept between openings (LOADER thread only), until the app is updated. */
    private static final Map<String, Known> KNOWN = new HashMap<>();

    private static final class Known {
        final long updated;
        final String label;

        Known(long updated, String label) {
            this.updated = updated;
            this.label = label;
        }
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    /** Artwork loaded for this opening, dropped with it. */
    private final Map<String, Art> icons = new HashMap<>();
    private final Set<String> iconsLoading = new HashSet<>();
    private final Runnable dismissed;
    private boolean closed;
    /** Only the latest load fills the catalogue, and it shows the popup if an opening is waiting. */
    private final LibraryLoads loads = new LibraryLoads();
    private final Activity activity;
    private final Predicate<String> onHome;
    private final Runnable changed;
    private final LinearLayout panel;
    private final boolean reducedMotion;
    private final boolean selectionMode;
    /** library_ok_opens without app_library_selection: OK opens every app, Add to Home is in the hold menu. */
    private final boolean okOpens;
    private final boolean animations;
    private final boolean rtl;
    private TextView instructions;
    final PopupWindow popup;
    private final float density;
    private List<ResolveInfo> apps = new ArrayList<>();
    private String selectedPackage;
    private int selectedPosition;
    private final Map<String, Long> installTimes = new HashMap<>();
    private final Map<String, String> labels = new HashMap<>();
    private long catalogTime;
    private PopupWindow actionPopup;
    private RecyclerView catalog;
    /** What the grid shows, in order: a section's name (String) or an app (ResolveInfo). */
    private final List<Object> cells = new ArrayList<>();
    /** How many apps lead the list as not on Home; the rest are on Home. */
    private int missing;
    private static final int COLUMNS = 6;

    /** An app's picture: its TV banner, which fills the card, or its icon, which stands in the middle. */
    private static final class Art {
        final Drawable picture;
        final boolean banner;

        Art(Drawable picture, boolean banner) {
            this.picture = picture;
            this.banner = banner;
        }
    }

    private void stopHighlight() {
        if (catalog != null) catalog.stopScroll();
        catalog = null;
    }

    /** library_excluded_apps (config.xml), never offered in the catalogue; empty by default, so existing
     *  setups are unaffected. See LibraryApps.excludedFromCatalog(). */
    private final Set<String> excludedApps;

    AppLibraryDialog(Activity activity, boolean animations, boolean reducedMotion, boolean selectionMode, boolean okOpens, Predicate<String> onHome, Runnable changed, Runnable dismissed, Set<String> excludedApps) {
        this.activity = activity;
        this.animations = animations;
        this.rtl = activity.getResources().getBoolean(R.bool.rtl_app_grid);
        this.reducedMotion = reducedMotion;
        this.selectionMode = selectionMode;
        this.okOpens = okOpens && !selectionMode;
        this.onHome = onHome;
        this.changed = changed;
        this.dismissed = dismissed;
        this.excludedApps = excludedApps;
        density = activity.getResources().getDisplayMetrics().density;
        panel = new LinearLayout(activity);
        panel.setLayoutDirection(rtl ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundColor(Color.BLACK);
        popup = new PopupWindow(panel, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, true);
        popup.setClippingEnabled(false);
        popup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        popup.setOutsideTouchable(true);
        popup.setAnimationStyle(0);
        popup.setOnDismissListener(() -> {
            closed = true;
            dismissActions();
            stopHighlight();
            icons.clear();
            dismissed.run();
        });
    }

    void close() {
        dismissActions();
        if (popup.isShowing()) {
            popup.dismiss();
        } else if (!closed) {
            closed = true;   // still loading: it never shows
            dismissed.run();
        }
    }

    void show() {
        load(true);
    }

    private void reveal() {
        popup.showAtLocation(activity.getWindow().getDecorView(), Gravity.CENTER, 0, 0);
        panel.setAlpha(0f);
        panel.animate().alpha(1f).setDuration(reducedMotion ? Motion.REDUCED_MS : 150).start();
    }

    /** Called by the activity's existing package receiver; an uninstall cannot leave a stale action. */
    /** Packages with a leanback entry, from the last refresh. */
    private final java.util.Set<String> tvPackages = new java.util.HashSet<>();

    void refresh() {
        load(false);
    }

    /**
     * Reads the catalogue on LOADER, then fills it on the UI thread. reveal: from opening the library; the popup
     * appears once the latest load has filled it, even when a refresh replaced the opening's own load.
     */
    private void load(boolean reveal) {
        dismissActions();
        int load = loads.start(reveal);
        PackageManager pm = activity.getPackageManager();
        String self = activity.getPackageName();
        LOADER.execute(() -> {
            Map<String, ResolveInfo> unique = new LinkedHashMap<>();
            Set<String> tv = new HashSet<>();
            // Prefer the TV entry when an app declares both categories.
            for (String category : new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
                for (ResolveInfo info : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(category), 0)) {
                    if (info.activityInfo == null || !info.activityInfo.exported) continue;
                    String pkg = info.activityInfo.packageName;
                    if (Intent.CATEGORY_LEANBACK_LAUNCHER.equals(category)) tv.add(pkg);
                    if (!pkg.equals(self) && !LibraryApps.excludedFromCatalog(excludedApps, pkg) && !unique.containsKey(pkg)) unique.put(pkg, info);
                }
            }
            Map<String, String> names = new HashMap<>();
            Map<String, Long> installed = new HashMap<>();
            for (Map.Entry<String, ResolveInfo> entry : unique.entrySet()) {
                String pkg = entry.getKey();
                long updated = 0;
                try {
                    PackageInfo info = pm.getPackageInfo(pkg, 0);
                    installed.put(pkg, info.firstInstallTime);
                    updated = info.lastUpdateTime;
                } catch (PackageManager.NameNotFoundException | RuntimeException unavailable) {
                    installed.put(pkg, 0L);
                }
                Known known = KNOWN.get(pkg);
                if (known == null || known.updated != updated) {
                    known = new Known(updated, loadLabel(pm, entry.getValue()));
                    KNOWN.put(pkg, known);
                }
                names.put(pkg, known.label);
            }
            KNOWN.keySet().retainAll(unique.keySet());
            main.post(() -> {
                if (closed || !loads.isLatest(load)) return;
                tvPackages.clear();
                tvPackages.addAll(tv);
                installTimes.clear();
                installTimes.putAll(installed);
                labels.clear();
                labels.putAll(names);
                fill(new ArrayList<>(unique.values()));
                if (loads.takeReveal()) reveal();
            });
        });
    }

    private void fill(List<ResolveInfo> catalogue) {
        apps = catalogue;
        Map<String, Boolean> home = new HashMap<>();
        for (ResolveInfo app : apps) {
            String pkg = app.activityInfo.packageName;
            home.put(pkg, onHome.test(pkg));
        }
        catalogTime = System.currentTimeMillis();
        Collator collator = Collator.getInstance();
        // Not on Home first: that is what the library is opened for. Newly installed ones lead.
        apps.sort((a, b) -> {
            String pa = a.activityInfo.packageName, pb = b.activityInfo.packageName;
            if (!home.get(pa).equals(home.get(pb))) return home.get(pa) ? 1 : -1;
            boolean newA = LibraryApps.recent(installTimes.getOrDefault(pa, 0L), catalogTime);
            boolean newB = LibraryApps.recent(installTimes.getOrDefault(pb, 0L), catalogTime);
            if (!home.get(pa) && newA != newB) return newA ? -1 : 1;
            int byLabel = collator.compare(label(a), label(b));
            return byLabel != 0 ? byLabel : pa.compareTo(pb);
        });
        missing = 0;
        for (ResolveInfo app : apps) if (!home.get(app.activityInfo.packageName)) missing++;
        showCatalog();
    }

    private String label(ResolveInfo app) {
        String pkg = app.activityInfo.packageName;
        String cached = labels.get(pkg);
        if (cached != null) return cached;
        String value = loadLabel(activity.getPackageManager(), app);
        labels.put(pkg, value);
        return value;
    }

    private static String loadLabel(PackageManager pm, ResolveInfo app) {
        String pkg = app.activityInfo.packageName;
        try { return Cards.cleanLabel(String.valueOf(app.loadLabel(pm)), pkg); }
        catch (RuntimeException unavailable) { return pkg; }
    }

    /** The app's artwork from this opening's cache, or loaded on LOADER and set once it arrives. */
    private void bindIcon(ImageView view, ResolveInfo app) {
        String pkg = app.activityInfo.packageName;
        view.setTag(pkg);
        Art cached = icons.get(pkg);
        place(view, cached);
        if (cached != null || !iconsLoading.add(pkg)) return;
        PackageManager pm = activity.getPackageManager();
        LOADER.execute(() -> {
            Art loaded;
            try { loaded = loadArt(pm, app); }
            catch (RuntimeException unavailable) { loaded = null; }
            Art result = loaded;
            main.post(() -> {
                iconsLoading.remove(pkg);
                if (closed) return;
                Art shown = result != null ? result : new Art(activity.getDrawable(R.drawable.ic_apps), false);
                icons.put(pkg, shown);
                // The view may show another app by now; a view bound to it later takes it from the cache.
                if (pkg.equals(view.getTag())) place(view, shown);
            });
        });
    }

    private static Art loadArt(PackageManager pm, ResolveInfo app) {
        Drawable banner = app.activityInfo.loadBanner(pm);
        if (banner == null) banner = app.activityInfo.applicationInfo.loadBanner(pm);
        if (banner != null && AppAdapter.isBannerShaped(banner.getIntrinsicWidth(), banner.getIntrinsicHeight()))
            return new Art(banner, true);
        Drawable icon = app.loadIcon(pm);
        return icon == null ? null : new Art(icon, false);
    }

    private void place(ImageView view, Art art) {
        view.setImageDrawable(art == null ? null : art.picture);
        boolean banner = art != null && art.banner;
        view.setScaleType(banner ? ImageView.ScaleType.CENTER_CROP : ImageView.ScaleType.FIT_CENTER);
        int inset = banner ? 0 : dp(13);
        view.setPadding(inset, inset, inset, inset);
    }

    /** Reuse translated actions instead of shipping another hint in every locale. */
    private String hint(boolean home) {
        if (selectionMode) return activity.getString(android.R.string.ok) + ": "
                + activity.getString(home ? R.string.library_remove_shortcut : R.string.library_add_home);
        return activity.getString(home || okOpens ? R.string.library_hint_open : R.string.library_hint_add);
    }

    private void showCatalog() {
        stopHighlight();
        panel.removeAllViews();
        TextView title = text(activity.getString(R.string.app_library), 34, Color.WHITE);
        title.setTypeface(UiFont.get(activity, R.string.font_display_bold));
        title.setLetterSpacing(-0.02f);
        title.setSingleLine(true);
        title.setPadding(dp(56), dp(38), dp(56), 0);
        panel.addView(title, new LinearLayout.LayoutParams(-1, -2));
        instructions = text(hint(false), 15, 0xFF98989F);
        instructions.setTypeface(UiFont.get(activity, R.string.font_regular));
        instructions.setSingleLine(true);
        instructions.setEllipsize(TextUtils.TruncateAt.END);
        instructions.setPadding(dp(56), dp(8), dp(56), dp(10));
        panel.addView(instructions, new LinearLayout.LayoutParams(-1, -2));
        panel.setFocusableInTouchMode(apps.isEmpty());
        if (apps.isEmpty()) {
            instructions.setText(R.string.library_empty);
            panel.requestFocus();
            return;
        }
        cells.clear();
        if (missing > 0) {
            cells.add(activity.getString(R.string.library_not_on_home));
            cells.addAll(apps.subList(0, missing));
        }
        if (missing < apps.size()) {
            cells.add(activity.getString(R.string.library_on_home));
            cells.addAll(apps.subList(missing, apps.size()));
        }
        RecyclerView list = new RecyclerView(activity) {
            /** Only at the top, under the title: at the bottom the fade ends above the last row's lower half. */
            @Override protected float getBottomFadingEdgeStrength() { return 0f; }
        };
        list.setLayoutDirection(rtl ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        catalog = list;
        GridLayoutManager grid = new GridLayoutManager(activity, COLUMNS) {
            @Override protected boolean isLayoutRTL() { return rtl; }
            /** A row more on each side, so the row a key press goes to is already there to take the focus. */
            @Override protected void calculateExtraLayoutSpace(@NonNull RecyclerView.State state, @NonNull int[] extra) {
                extra[0] = extra[1] = dp(170);
            }
        };
        grid.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
            @Override public int getSpanSize(int position) { return cells.get(position) instanceof String ? COLUMNS : 1; }
        });
        list.setLayoutManager(grid);
        list.setItemAnimator(null);
        list.setOverScrollMode(View.OVER_SCROLL_NEVER);
        list.setClipToPadding(false);
        list.setPadding(dp(48), dp(4), dp(48), dp(40));
        list.setVerticalFadingEdgeEnabled(true);
        list.setFadingEdgeLength(dp(28));
        list.setAdapter(new Catalog());
        panel.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        int position = Math.min(selectedPosition, apps.size() - 1);
        for (int i = 0; i < apps.size(); i++) {
            if (apps.get(i).activityInfo.packageName.equals(selectedPackage)) { position = i; break; }
        }
        focusApp(position);
    }

    private int cellOf(int app) {
        return app < missing ? app + 1 : app + (missing > 0 ? 2 : 1);
    }

    /** Focus on an app's card; the first row of the page also shows the section name above it. */
    private void focusApp(int app) {
        RecyclerView list = catalog;
        if (list == null || app < 0 || app >= apps.size()) return;
        selectedPosition = app;
        int cell = cellOf(app);
        RecyclerView.ViewHolder there = list.findViewHolderForAdapterPosition(cell);
        if (there != null) {
            there.itemView.requestFocus();
            if (app < COLUMNS) list.smoothScrollToPosition(0);
            return;
        }
        if (app >= COLUMNS) list.scrollToPosition(cell);
        list.post(() -> {
            if (catalog != list) return;
            RecyclerView.ViewHolder holder = list.findViewHolderForAdapterPosition(cell);
            if (holder != null) holder.itemView.requestFocus();
        });
    }

    /** The app a key goes to from another, or -1 at an edge: rows do not wrap, sections follow each other. */
    static int step(int app, int key, int missing, int total, int columns) {
        boolean second = app >= missing;
        int start = second ? missing : 0, end = second ? total : missing;
        int column = (app - start) % columns;
        switch (key) {
            case KeyEvent.KEYCODE_DPAD_LEFT: return column > 0 ? app - 1 : -1;
            case KeyEvent.KEYCODE_DPAD_RIGHT: return column < columns - 1 && app + 1 < end ? app + 1 : -1;
            case KeyEvent.KEYCODE_DPAD_UP:
                if (app - columns >= start) return app - columns;
                if (!second || missing == 0) return -1;
                return Math.min((missing - 1) / columns * columns + column, missing - 1);
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (app + columns < end) return app + columns;
                if ((app - start) / columns < (end - 1 - start) / columns) return end - 1;
                return second || missing >= total ? -1 : Math.min(missing + column, total - 1);
            default: return -1;
        }
    }

    private void dismissActions() {
        PopupWindow menu = actionPopup;
        actionPopup = null;
        if (menu != null) menu.dismiss();
    }

    private void restoreCardFocus() {
        if (catalog == null || !popup.isShowing()) return;
        catalog.post(() -> {
            if (catalog != null && popup.isShowing() && actionPopup == null) focusApp(selectedPosition);
        });
    }

    private void changeHome(ResolveInfo app, boolean add) {
        if (!LibraryApps.save(activity, app.activityInfo.packageName, add)) {
            Toast.makeText(activity, R.string.library_save_failed, Toast.LENGTH_LONG).show();
            return;
        }
        if (selectionMode) {
            updateSelectionFocus(app, add);
            changed.run();
            fill(new ArrayList<>(apps));
            return;
        }
        // Stay at this place in the list: the next app takes the slot of the one that moved to the other section.
        int next = selectedPosition + 1 < apps.size() ? selectedPosition + 1 : selectedPosition - 1;
        if (next >= 0) selectedPackage = apps.get(next).activityInfo.packageName;
        dismissActions();
        changed.run();
        refresh();
    }

    private void updateSelectionFocus(ResolveInfo app, boolean add) {
        int position = apps.indexOf(app);
        int next = add ? -1 : LibraryApps.nextAfterRemoval(position, apps.size());
        selectedPackage = next >= 0 ? apps.get(next).activityInfo.packageName : app.activityInfo.packageName;
    }

    private void open(ResolveInfo app) {
        close();
        Intent intent = new Intent(Intent.ACTION_MAIN).setComponent(
                new ComponentName(app.activityInfo.packageName, app.activityInfo.name));
        // TV apps keep the leanback launch intent, so an app already running resumes instead of restarting.
        if (tvPackages.contains(app.activityInfo.packageName)) intent.addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try { activity.startActivity(intent); }
        catch (ActivityNotFoundException | SecurityException e) {
            Toast.makeText(activity, activity.getString(R.string.cant_open, label(app)), Toast.LENGTH_SHORT).show();
        }
    }

    private void showActions(ResolveInfo app, View anchor) {
        dismissActions();
        selectedPackage = app.activityInfo.packageName;
        String pkg = selectedPackage;
        View menuPanel = activity.getLayoutInflater().inflate(R.layout.popup_inputs, panel, false);
        LinearLayout rows = menuPanel.findViewById(R.id.rows);
        PopupWindow menu = new PopupWindow(menuPanel, dp(220), ViewGroup.LayoutParams.WRAP_CONTENT, true);
        actionPopup = menu;
        menu.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        menu.setOutsideTouchable(true);
        menu.setAnimationStyle(0);
        menu.setElevation(0f);
        menu.setOnDismissListener(() -> {
            if (actionPopup == menu) actionPopup = null;
            restoreCardFocus();
        });
        addAction(rows, R.string.library_open, () -> open(app));
        boolean home = onHome.test(pkg);
        addAction(rows, home ? R.string.library_remove_shortcut : R.string.library_add_home,
                () -> changeHome(app, !home));
        Intent info = SystemSettings.appInfo(activity, pkg);
        if (info != null) addAction(rows, R.string.library_app_info, () -> {
            close();
            try {
                activity.startActivity(info);
            } catch (ActivityNotFoundException | SecurityException e) {
                Toast.makeText(activity, activity.getString(R.string.cant_open, label(app)), Toast.LENGTH_SHORT).show();
            }
        });
        int menuWidth = dp(220);
        for (int i = 0; i < rows.getChildCount(); i++) {
            TextView title = rows.getChildAt(i).findViewById(R.id.title);
            menuWidth = Math.max(menuWidth, (int) Math.ceil(title.getPaint().measureText(title.getText().toString())) + dp(58));
            title.setEllipsize(TextUtils.TruncateAt.END);
        }
        menuWidth = Math.min(menuWidth, panel.getWidth() - dp(24));
        menu.setWidth(menuWidth);
        menuPanel.measure(View.MeasureSpec.makeMeasureSpec(menuWidth, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED);
        int[] location = new int[2];
        anchor.getLocationOnScreen(location);
        int[] panelLocation = new int[2];
        panel.getLocationOnScreen(panelLocation);
        Rect screen = new Rect(panelLocation[0], panelLocation[1],
                panelLocation[0] + panel.getWidth(), panelLocation[1] + panel.getHeight());
        int x = Math.max(screen.left + dp(12), Math.min(location[0] + anchor.getWidth() - dp(12), screen.right - menuWidth - dp(12)));
        int y = Math.max(screen.top + dp(12), Math.min(location[1] + dp(8), screen.bottom - menuPanel.getMeasuredHeight() - dp(12)));
        menuPanel.setAlpha(0f);
        menuPanel.setPivotY(0f);
        menuPanel.setScaleY(0.92f);
        menuPanel.setTranslationY(-dp(8));
        menu.showAtLocation(activity.getWindow().getDecorView(), Gravity.TOP | Gravity.START, x, y);
        menuPanel.animate().alpha(1f).scaleY(1f).translationY(0f).setDuration(reducedMotion ? Motion.REDUCED_MS : 220)
                .setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f)).start();
        rows.getChildAt(0).requestFocus();
    }

    private void addAction(LinearLayout rows, int label, Runnable action) {
        View row = activity.getLayoutInflater().inflate(R.layout.item_input, rows, false);
        ((TextView) row.findViewById(R.id.title)).setText(label);
        row.setFocusableInTouchMode(true);
        row.findViewById(R.id.icon).setVisibility(View.GONE);
        row.findViewById(R.id.dot).setVisibility(View.GONE);
        row.findViewById(R.id.status).setVisibility(View.GONE);
        row.setOnClickListener(v -> action.run());
        rows.addView(row);
        row.setOnKeyListener((v, key, event) -> {
            int index = rows.indexOfChild(v);
            return event.getAction() == KeyEvent.ACTION_DOWN && (key == KeyEvent.KEYCODE_DPAD_LEFT
                    || key == KeyEvent.KEYCODE_DPAD_RIGHT || key == KeyEvent.KEYCODE_DPAD_UP && index == 0
                    || key == KeyEvent.KEYCODE_DPAD_DOWN && index == rows.getChildCount() - 1);
        });
    }

    private TextView text(String value, int size, int color) {
        TextView view = new TextView(activity);
        view.setText(value);
        view.setTextDirection(rtl ? View.TEXT_DIRECTION_RTL : View.TEXT_DIRECTION_FIRST_STRONG);
        view.setGravity(rtl ? Gravity.RIGHT : Gravity.LEFT);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setTypeface(UiFont.get(activity, R.string.font_semibold));
        view.setLetterSpacing(-0.005f);
        view.setIncludeFontPadding(false);
        return view;
    }

    private int dp(int value) { return Math.round(value * density); }

    private final class Catalog extends RecyclerView.Adapter<Row> {
        @Override public int getItemViewType(int position) { return cells.get(position) instanceof String ? 1 : 0; }
        @NonNull @Override public Row onCreateViewHolder(@NonNull ViewGroup parent, int type) {
            if (type == 1) {
                TextView name = text("", 18, 0xFFFFFFFF);
                name.setPadding(dp(8), dp(12), dp(8), dp(6));
                name.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
                return new Row(name);
            }
            LinearLayout cell = new LinearLayout(activity);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setLayoutParams(new RecyclerView.LayoutParams(-1, dp(118)));
            cell.setPadding(dp(8), dp(8), dp(8), 0);
            cell.setClipChildren(false);
            cell.setClipToPadding(false);
            cell.setFocusableInTouchMode(true);
            cell.setClickable(true);
            FrameLayout card = new FrameLayout(activity);
            card.setId(R.id.card);
            GradientDrawable plate = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{0xFF3A3A3C, 0xFF242426});
            plate.setCornerRadius(dp(13));
            card.setBackground(plate);
            card.setClipToOutline(true);
            ImageView icon = new ImageView(activity);
            icon.setId(R.id.icon);
            card.addView(icon, new FrameLayout.LayoutParams(-1, -1));
            View check = new View(activity);
            check.setId(R.id.dot);
            check.setBackgroundResource(R.drawable.library_check);
            FrameLayout.LayoutParams badge = new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.TOP | Gravity.END);
            badge.setMargins(0, dp(5), dp(5), 0);
            card.addView(check, badge);
            cell.addView(card, new LinearLayout.LayoutParams(-1, dp(72)));
            TextView name = text("", 13, 0xFFAEAEB2);
            name.setId(R.id.title);
            name.setTypeface(UiFont.get(activity, R.string.font_medium));
            name.setGravity(Gravity.CENTER_HORIZONTAL);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams under = new LinearLayout.LayoutParams(-1, -2);
            under.topMargin = dp(9);
            cell.addView(name, under);
            return new Row(cell);
        }
        @Override public void onBindViewHolder(@NonNull Row holder, int position) {
            Object item = cells.get(position);
            if (item instanceof String) {
                ((TextView) holder.itemView).setText((String) item);
                return;
            }
            ResolveInfo app = (ResolveInfo) item;
            String pkg = app.activityInfo.packageName;
            View card = holder.itemView.findViewById(R.id.card);
            TextView name = holder.itemView.findViewById(R.id.title);
            bindIcon(holder.itemView.findViewById(R.id.icon), app);
            boolean home = onHome.test(pkg);
            // A blue dot before the name marks an app installed in the last days, as on a phone's home screen.
            SpannableStringBuilder shown = new SpannableStringBuilder(label(app));
            if (!home && LibraryApps.recent(installTimes.getOrDefault(pkg, 0L), catalogTime)) {
                shown.insert(0, "● ");
                shown.setSpan(new ForegroundColorSpan(0xFF0A84FF), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                shown.setSpan(new RelativeSizeSpan(0.7f), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            name.setText(shown);
            holder.itemView.findViewById(R.id.dot).setVisibility(selectionMode && home ? View.VISIBLE : View.GONE);
            show(card, name, holder.itemView.hasFocus(), false);
            holder.itemView.setOnClickListener(v -> {
                boolean onHomeNow = onHome.test(pkg);
                if (LibraryApps.okOpens(selectionMode, okOpens, onHomeNow)) open(app);
                else changeHome(app, !onHomeNow);
            });
            holder.itemView.setOnLongClickListener(selectionMode ? null : v -> { showActions(app, card); return true; });
            holder.itemView.setOnFocusChangeListener((v, focused) -> {
                show(card, name, focused, animations);
                v.setZ(focused ? 1f : 0f);
                if (!focused) return;
                selectedPackage = pkg;
                instructions.setText(hint(onHome.test(pkg)));
                selectedPosition = apps.indexOf(app);
            });
            holder.itemView.setOnKeyListener((v, key, event) -> {
                if (key != KeyEvent.KEYCODE_DPAD_UP && key != KeyEvent.KEYCODE_DPAD_DOWN
                        && key != KeyEvent.KEYCODE_DPAD_LEFT && key != KeyEvent.KEYCODE_DPAD_RIGHT) return false;
                if (event.getAction() != KeyEvent.ACTION_DOWN) return true;
                int way = !rtl ? key : key == KeyEvent.KEYCODE_DPAD_LEFT ? KeyEvent.KEYCODE_DPAD_RIGHT
                        : key == KeyEvent.KEYCODE_DPAD_RIGHT ? KeyEvent.KEYCODE_DPAD_LEFT : key;
                int to = step(apps.indexOf(app), way, missing, apps.size(), COLUMNS);
                if (to >= 0) focusApp(to);
                return true;
            });
        }
        @Override public int getItemCount() { return cells.size(); }

        /** The focused card grows inside a white ring and its name turns white. */
        private void show(View card, TextView name, boolean focused, boolean animate) {
            GradientDrawable ring = null;
            if (focused) {
                ring = new GradientDrawable();
                ring.setCornerRadius(dp(13));
                ring.setStroke(dp(3), Color.WHITE);
            }
            card.setForeground(ring);
            name.setTextColor(focused ? Color.WHITE : 0xFFAEAEB2);
            float scale = focused ? 1.09f : 1f;
            card.animate().cancel();
            if (animate && !reducedMotion) card.animate().scaleX(scale).scaleY(scale).setDuration(140)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f)).start();
            else {
                card.setScaleX(scale);
                card.setScaleY(scale);
            }
        }
    }

    private static final class Row extends RecyclerView.ViewHolder {
        Row(View view) { super(view); }
    }
}
