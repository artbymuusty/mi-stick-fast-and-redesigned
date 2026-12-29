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
import java.util.function.Supplier;

/**
 * Every installed app on a full page of banner cards: first what is on Home, in Home's order, then the rest. Edit, at
 * the top end, marks each card with a tick (on Home) or a cross, and OK changes it. No backdrop capture or blur.
 */
final class AppLibraryDialog {
    /**
     * The catalogue, the labels and the icons load here, off the UI thread: each label and icon opens the app's
     * resources, and on a TCL G09 that froze Home for 60-140 ms (2 to 4 janky frames) every time the library opened.
     */
    private static final ExecutorService LOADER = Executors.newSingleThreadExecutor();
    /** Labels kept between openings (LOADER thread only), until the app is updated. */
    private static final Map<String, Known> KNOWN = new HashMap<>();

    private static final android.view.animation.Interpolator GLIDE = new android.view.animation.DecelerateInterpolator(1.8f);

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
    /** The packages on Home, in the order of their tiles. */
    private final Supplier<List<String>> home;
    /** app_labels: the names given to apps, which their tiles carry too. */
    private final Map<String, String> names;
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
    /** How many apps lead the list as on Home; the rest are not. While editing it is one list. */
    private int first;
    /** While editing: the packages that are to stand on Home, else null. The cards keep their places meanwhile. */
    private Set<String> chosen;
    /** Something was changed while editing, and Home still has to follow. */
    private boolean homeBehind;
    private TextView edit;
    /** How far the page is scrolled now, and where it is going: always the top of a line, see top(). */
    private int scrolled, aim;
    private static final int COLUMNS = 6;
    /** The heights the page is built from, in dp: a section's name, a row of cards, and what a row may reach down to. */
    private static final int NAME = 39, ROW = 118, FOOT = 22;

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

    AppLibraryDialog(Activity activity, boolean animations, boolean reducedMotion, boolean selectionMode, boolean okOpens, Supplier<List<String>> home, Map<String, String> names, Runnable changed, Runnable dismissed, Set<String> excludedApps) {
        this.activity = activity;
        this.animations = animations;
        this.rtl = activity.getResources().getBoolean(R.bool.rtl_app_grid);
        this.reducedMotion = reducedMotion;
        this.selectionMode = selectionMode;
        this.okOpens = okOpens && !selectionMode;
        this.home = home;
        this.names = names;
        this.changed = changed;
        this.dismissed = dismissed;
        this.excludedApps = excludedApps;
        density = activity.getResources().getDisplayMetrics().density;
        panel = new LinearLayout(activity);
        panel.setLayoutDirection(rtl ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundColor(Color.BLACK);
        popup = new PopupWindow(panel, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, true) {
            /** Back comes here before any card sees it: it puts the ticks away first, and closes only then. */
            @Override public void dismiss() {
                if (chosen != null) stopEditing();
                else super.dismiss();
            }
        };
        popup.setClippingEnabled(false);
        popup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        popup.setOutsideTouchable(true);
        popup.setAnimationStyle(0);
        popup.setOnDismissListener(() -> {
            closed = true;
            dismissActions();
            stopHighlight();
            icons.clear();
            bringHome();
            dismissed.run();
        });
    }

    private boolean onHome(String pkg) {
        return chosen != null ? chosen.contains(pkg) : home.get().contains(pkg);
    }

    /** Rebuilds the tiles once after editing, not at every tick: that takes a moment on a slow stick. */
    private void bringHome() {
        if (!homeBehind) return;
        homeBehind = false;
        changed.run();
    }

    void close() {
        dismissActions();
        chosen = null;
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
            Map<String, String> shown = new HashMap<>();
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
                shown.put(pkg, names.getOrDefault(pkg, known.label));
            }
            KNOWN.keySet().retainAll(unique.keySet());
            main.post(() -> {
                if (closed || !loads.isLatest(load)) return;
                tvPackages.clear();
                tvPackages.addAll(tv);
                installTimes.clear();
                installTimes.putAll(installed);
                labels.clear();
                labels.putAll(shown);
                fill(new ArrayList<>(unique.values()));
                if (loads.takeReveal()) reveal();
            });
        });
    }

    private void fill(List<ResolveInfo> catalogue) {
        catalogTime = System.currentTimeMillis();
        if (chosen != null) {
            // An app came or went while editing: the others keep their places.
            Map<String, Integer> before = new HashMap<>();
            for (int i = 0; i < apps.size(); i++) before.put(apps.get(i).activityInfo.packageName, i);
            catalogue.sort((a, b) -> Integer.compare(
                    before.getOrDefault(a.activityInfo.packageName, Integer.MAX_VALUE),
                    before.getOrDefault(b.activityInfo.packageName, Integer.MAX_VALUE)));
            apps = catalogue;
            first = apps.size();
            showCatalog();
            return;
        }
        apps = catalogue;
        Map<String, Integer> places = new HashMap<>();
        for (String pkg : home.get()) places.putIfAbsent(pkg, places.size());
        Collator collator = Collator.getInstance();
        // On Home first, as its tiles stand there. Of the others, newly installed ones lead.
        apps.sort((a, b) -> {
            String pa = a.activityInfo.packageName, pb = b.activityInfo.packageName;
            int placeA = places.getOrDefault(pa, Integer.MAX_VALUE), placeB = places.getOrDefault(pb, Integer.MAX_VALUE);
            if (placeA != placeB) return Integer.compare(placeA, placeB);
            boolean newA = LibraryApps.recent(installTimes.getOrDefault(pa, 0L), catalogTime);
            boolean newB = LibraryApps.recent(installTimes.getOrDefault(pb, 0L), catalogTime);
            if (newA != newB) return newA ? -1 : 1;
            int byLabel = collator.compare(label(a), label(b));
            return byLabel != 0 ? byLabel : pa.compareTo(pb);
        });
        first = 0;
        for (ResolveInfo app : apps) if (places.containsKey(app.activityInfo.packageName)) first++;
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
        return activity.getString(chosen != null ? R.string.library_hint_ticks
                : home || okOpens ? R.string.library_hint_edit : R.string.library_hint_add);
    }

    private void showCatalog() {
        stopHighlight();
        panel.removeAllViews();
        FrameLayout header = new FrameLayout(activity);
        header.setClipChildren(false);
        TextView title = text(activity.getString(R.string.app_library), 34, Color.WHITE);
        title.setTypeface(UiFont.get(activity, R.string.font_display_bold));
        title.setLetterSpacing(-0.02f);
        title.setSingleLine(true);
        header.addView(title, line(39, 41));
        instructions = text(hint(true), 15, 0xFF98989F);
        instructions.setTypeface(UiFont.get(activity, R.string.font_regular));
        instructions.setTextSize(15.75f);
        instructions.setSingleLine(true);
        instructions.setEllipsize(TextUtils.TruncateAt.END);
        header.addView(instructions, line(86, 21));
        edit = null;
        if (!selectionMode && !apps.isEmpty()) header.addView(editPill());
        panel.addView(header, new LinearLayout.LayoutParams(-1, dp(117)));
        panel.setFocusableInTouchMode(apps.isEmpty());
        if (apps.isEmpty()) {
            instructions.setText(R.string.library_empty);
            panel.requestFocus();
            return;
        }
        cells.clear();
        if (chosen != null) {
            cells.add(activity.getString(R.string.library_every_app));
            cells.addAll(apps);
        } else {
            if (first > 0) {
                cells.add(activity.getString(R.string.library_on_home));
                cells.addAll(apps.subList(0, first));
            }
            if (first < apps.size()) {
                cells.add(activity.getString(R.string.library_not_on_home));
                cells.addAll(apps.subList(first, apps.size()));
            }
        }
        RecyclerView list = new RecyclerView(activity);
        list.setLayoutDirection(rtl ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        catalog = list;
        GridLayoutManager grid = new GridLayoutManager(activity, COLUMNS) {
            @Override protected boolean isLayoutRTL() { return rtl; }
            /** A row more on each side, so the row a key press goes to is already there to take the focus. */
            @Override protected void calculateExtraLayoutSpace(@NonNull RecyclerView.State state, @NonNull int[] extra) {
                extra[0] = extra[1] = dp(170);
            }
            /** Taking the focus does not scroll: focusApp() does, to the top of a line. */
            @Override public boolean requestChildRectangleOnScreen(@NonNull RecyclerView parent, @NonNull View child,
                    @NonNull Rect rect, boolean immediate, boolean focusedChildVisible) { return false; }
        };
        grid.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
            @Override public int getSpanSize(int position) { return cells.get(position) instanceof String ? COLUMNS : 1; }
        });
        list.setLayoutManager(grid);
        list.setItemAnimator(null);
        list.setOverScrollMode(View.OVER_SCROLL_NEVER);
        list.setClipToPadding(false);
        // Room under the last row, so the page can always stop at the top of a line.
        list.setPadding(dp(48), 0, dp(48), dp(FOOT + ROW + NAME));
        list.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override public void onScrolled(@NonNull RecyclerView view, int dx, int dy) {
                if (catalog == view) scrolled += dy;
            }
        });
        list.setAdapter(new Catalog());
        FrameLayout page = new FrameLayout(activity);
        page.addView(list, new FrameLayout.LayoutParams(-1, -1));
        // A line that only peeks in at the foot goes dark instead of standing there cut in half.
        View foot = new View(activity);
        foot.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x00000000, Color.BLACK, Color.BLACK}));
        page.addView(foot, new FrameLayout.LayoutParams(-1, dp(38), Gravity.BOTTOM));
        panel.addView(page, new LinearLayout.LayoutParams(-1, 0, 1));
        scrolled = 0;
        int position = Math.min(selectedPosition, apps.size() - 1);
        for (int i = 0; i < apps.size(); i++) {
            if (apps.get(i).activityInfo.packageName.equals(selectedPackage)) { position = i; break; }
        }
        int start = position;
        list.post(() -> {
            if (catalog != list) return;
            focusApp(start, false);
        });
    }

    private FrameLayout.LayoutParams line(int top, int height) {
        FrameLayout.LayoutParams place = new FrameLayout.LayoutParams(-1, dp(height));
        place.setMargins(dp(56), dp(top), dp(56), 0);
        return place;
    }

    /** Edit, or Done while the ticks are up; above the cards, where Up from the first row leads. */
    private View editPill() {
        edit = (TextView) activity.getLayoutInflater().inflate(R.layout.pill_library_edit, panel, false);
        edit.setText(chosen != null ? R.string.edit_home_done : R.string.edit_home);
        edit.setActivated(chosen != null);
        FrameLayout.LayoutParams place = new FrameLayout.LayoutParams(-2, dp(42), Gravity.TOP | Gravity.END);
        place.setMargins(dp(56), dp(40), dp(56), 0);
        edit.setLayoutParams(place);
        edit.setOnFocusChangeListener((v, focused) -> {
            float scale = focused ? 1.07f : 1f;
            v.animate().cancel();
            if (animations && !reducedMotion) v.animate().scaleX(scale).scaleY(scale).setDuration(140).start();
            else {
                v.setScaleX(scale);
                v.setScaleY(scale);
            }
        });
        edit.setOnClickListener(v -> {
            if (chosen == null) startEditing();
            else stopEditing();
        });
        edit.setOnKeyListener((v, key, event) -> {
            if (key != KeyEvent.KEYCODE_DPAD_UP && key != KeyEvent.KEYCODE_DPAD_DOWN
                    && key != KeyEvent.KEYCODE_DPAD_LEFT && key != KeyEvent.KEYCODE_DPAD_RIGHT) return false;
            if (key == KeyEvent.KEYCODE_DPAD_DOWN && event.getAction() == KeyEvent.ACTION_DOWN)
                focusApp(selectedPosition, animations);
            return true;
        });
        return edit;
    }

    private void startEditing() {
        chosen = new HashSet<>(home.get());
        first = apps.size();
        selectedPosition = 0;
        selectedPackage = null;
        aim = 0;
        showCatalog();
    }

    /** Home follows now, and the page is sorted by it again; the focus stays on the app it was on. */
    private void stopEditing() {
        chosen = null;
        bringHome();
        fill(new ArrayList<>(apps));
    }

    private void tick(ResolveInfo app, View cell) {
        String pkg = app.activityInfo.packageName;
        boolean add = !chosen.contains(pkg);
        if (!LibraryApps.save(activity, pkg, add)) {
            Notice.over(panel, R.string.library_save_failed);
            return;
        }
        homeBehind = true;
        if (add) chosen.add(pkg);
        else chosen.remove(pkg);
        mark(cell, add);
    }

    /** The tick or cross while editing; what is not on Home stands back until it has the focus. */
    private void mark(View cell, boolean onHome) {
        View mark = cell.findViewById(R.id.dot);
        boolean editing = chosen != null;
        mark.setVisibility(editing || selectionMode && onHome ? View.VISIBLE : View.GONE);
        mark.setActivated(onHome);
        cell.findViewById(R.id.icon).setAlpha(editing && !onHome && !cell.hasFocus() ? 0.4f : 1f);
        TextView name = cell.findViewById(R.id.title);
        cell.setContentDescription(!editing ? null : name.getText() + ", "
                + activity.getString(onHome ? R.string.library_on_home : R.string.library_not_on_home));
    }

    private int cellOf(int app) {
        return app < first ? app + 1 : app + (first > 0 ? 2 : 1);
    }

    /** The lines of the page from the top, names and rows, as their upper edges; the last entry is the end. */
    private int[] tops() {
        return tops(first, apps.size(), COLUMNS, dp(NAME), dp(ROW));
    }

    static int[] tops(int first, int total, int columns, int name, int row) {
        int ahead = (first + columns - 1) / columns, after = (total - first + columns - 1) / columns;
        int[] tops = new int[(ahead > 0 ? ahead + 1 : 0) + (after > 0 ? after + 1 : 0) + 1];
        int at = 0;
        for (int rows : new int[]{ahead, after}) {
            for (int i = 0; rows > 0 && i <= rows; i++) {
                tops[at + 1] = tops[at] + (i == 0 ? name : row);
                at++;
            }
        }
        return tops;
    }

    /** The line an app stands in. */
    private int lineOf(int app) {
        return line(app, first, COLUMNS);
    }

    static int line(int app, int first, int columns) {
        if (app < first) return 1 + app / columns;
        return (first > 0 ? (first + columns - 1) / columns + 1 : 0) + 1 + (app - first) / columns;
    }

    /**
     * Where the page has to stand for a line to be in view, from where it stands now: always the top of some line, so
     * no name or card is ever left cut in half under the title. A section's first row brings its name along.
     */
    static int top(int[] tops, int line, int now, int view) {
        int lead = line == 1 || tops[line] - tops[line - 1] < tops[line + 1] - tops[line] ? line - 1 : line;
        if (tops[lead] < now) return tops[lead];
        for (int i = 0; i < line; i++) {
            if (tops[i] >= now && tops[line + 1] - tops[i] <= view) return tops[i];
        }
        return tops[line];
    }

    private void focusApp(int app) {
        focusApp(app, animations);
    }

    /** Focus on an app's card, with the page scrolled only as far as it takes to show it. */
    private void focusApp(int app, boolean glide) {
        RecyclerView list = catalog;
        if (list == null || app < 0 || app >= apps.size()) return;
        selectedPosition = app;
        aim = top(tops(), lineOf(app), aim, list.getHeight() - dp(FOOT));
        int by = aim - scrolled;
        RecyclerView.ViewHolder there = list.findViewHolderForAdapterPosition(cellOf(app));
        if (there != null && glide && !reducedMotion) list.smoothScrollBy(0, by, GLIDE, 200);
        else {
            list.stopScroll();
            list.scrollBy(0, by);
            there = list.findViewHolderForAdapterPosition(cellOf(app));
        }
        if (there != null) there.itemView.requestFocus();
    }

    /** The app a key goes to from another, or -1 at an edge: rows do not wrap, sections follow each other. */
    static int step(int app, int key, int first, int total, int columns) {
        boolean second = app >= first;
        int start = second ? first : 0, end = second ? total : first;
        int column = (app - start) % columns;
        switch (key) {
            case KeyEvent.KEYCODE_DPAD_LEFT: return column > 0 ? app - 1 : -1;
            case KeyEvent.KEYCODE_DPAD_RIGHT: return column < columns - 1 && app + 1 < end ? app + 1 : -1;
            case KeyEvent.KEYCODE_DPAD_UP:
                if (app - columns >= start) return app - columns;
                if (!second || first == 0) return -1;
                return Math.min((first - 1) / columns * columns + column, first - 1);
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (app + columns < end) return app + columns;
                if ((app - start) / columns < (end - 1 - start) / columns) return end - 1;
                return second || first >= total ? -1 : Math.min(first + column, total - 1);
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
            Notice.over(panel, R.string.library_save_failed);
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
            Notice.show(activity, activity.getString(R.string.cant_open, label(app)), false);
        }
    }

    private void showActions(ResolveInfo app, View anchor) {
        dismissActions();
        selectedPackage = app.activityInfo.packageName;
        String pkg = selectedPackage;
        View menuPanel = activity.getLayoutInflater().inflate(R.layout.popup_inputs, panel, false);
        LinearLayout rows = menuPanel.findViewById(R.id.rows);
        PopupWindow menu = new PopupWindow(menuPanel, dp(225), ViewGroup.LayoutParams.WRAP_CONTENT, true);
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
        boolean home = onHome(pkg);
        addAction(rows, home ? R.string.library_remove_shortcut : R.string.library_add_home,
                () -> changeHome(app, !home));
        Intent info = SystemSettings.appInfo(activity, pkg);
        if (info != null) addAction(rows, R.string.library_app_info, () -> {
            close();
            try {
                activity.startActivity(info);
            } catch (ActivityNotFoundException | SecurityException e) {
                Notice.show(activity, activity.getString(R.string.cant_open, label(app)), false);
            }
        });
        int menuWidth = dp(225);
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
        TextView name = row.findViewById(R.id.title);
        name.setText(label);
        ((LinearLayout.LayoutParams) name.getLayoutParams()).setMarginStart(dp(2));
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
                name.setGravity(Gravity.CENTER_VERTICAL | (rtl ? Gravity.RIGHT : Gravity.LEFT));
                name.setPadding(dp(8), dp(3), dp(8), 0);
                name.setLayoutParams(new RecyclerView.LayoutParams(-1, dp(NAME)));
                return new Row(name);
            }
            LinearLayout cell = new LinearLayout(activity);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setLayoutParams(new RecyclerView.LayoutParams(-1, dp(ROW)));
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
            check.setBackgroundResource(R.drawable.library_mark);
            FrameLayout.LayoutParams badge = new FrameLayout.LayoutParams(dp(21), dp(21), Gravity.TOP | Gravity.END);
            badge.setMargins(dp(6), dp(6), dp(6), 0);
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
            boolean home = onHome(pkg);
            // A blue dot before the name marks an app installed in the last days, as on a phone's home screen.
            SpannableStringBuilder shown = new SpannableStringBuilder(label(app));
            if (!home && LibraryApps.recent(installTimes.getOrDefault(pkg, 0L), catalogTime)) {
                shown.insert(0, "● ");
                shown.setSpan(new ForegroundColorSpan(0xFF0A84FF), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                shown.setSpan(new RelativeSizeSpan(0.7f), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            name.setText(shown);
            mark(holder.itemView, home);
            show(card, name, holder.itemView.hasFocus(), false);
            holder.itemView.setOnClickListener(v -> {
                if (chosen != null) {
                    tick(app, v);
                    return;
                }
                boolean onHomeNow = onHome(pkg);
                if (LibraryApps.okOpens(selectionMode, okOpens, onHomeNow)) open(app);
                else changeHome(app, !onHomeNow);
            });
            holder.itemView.setOnLongClickListener(selectionMode ? null : v -> {
                if (chosen == null) showActions(app, card);
                return true;
            });
            holder.itemView.setOnFocusChangeListener((v, focused) -> {
                show(card, name, focused, animations);
                v.setZ(focused ? 1f : 0f);
                mark(v, onHome(pkg));
                if (!focused) return;
                selectedPackage = pkg;
                instructions.setText(hint(onHome(pkg)));
                selectedPosition = apps.indexOf(app);
            });
            holder.itemView.setOnKeyListener((v, key, event) -> {
                if (key != KeyEvent.KEYCODE_DPAD_UP && key != KeyEvent.KEYCODE_DPAD_DOWN
                        && key != KeyEvent.KEYCODE_DPAD_LEFT && key != KeyEvent.KEYCODE_DPAD_RIGHT) return false;
                if (event.getAction() != KeyEvent.ACTION_DOWN) return true;
                int way = !rtl ? key : key == KeyEvent.KEYCODE_DPAD_LEFT ? KeyEvent.KEYCODE_DPAD_RIGHT
                        : key == KeyEvent.KEYCODE_DPAD_RIGHT ? KeyEvent.KEYCODE_DPAD_LEFT : key;
                int to = step(apps.indexOf(app), way, first, apps.size(), COLUMNS);
                if (to >= 0) focusApp(to);
                else if (way == KeyEvent.KEYCODE_DPAD_UP && edit != null) edit.requestFocus();
                return true;
            });
        }
        @Override public int getItemCount() { return cells.size(); }

        /** The focused card grows inside a white ring and its name turns white. */
        private void show(View card, TextView name, boolean focused, boolean animate) {
            // At rest a hairline, so a black or see-through banner still ends somewhere on the black page.
            GradientDrawable ring = new GradientDrawable();
            ring.setCornerRadius(dp(13));
            ring.setStroke(focused ? dp(3) : Math.max(1, dp(1)), focused ? Color.WHITE : 0x24FFFFFF);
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
