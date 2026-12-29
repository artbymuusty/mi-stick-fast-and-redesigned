package com.gathin.tvhome;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;

import java.util.HashSet;
import java.util.Set;

/**
 * stock_home_redirect for InputKeyService, and what the settings pages need to know after a firmware update: such an
 * update can turn the stock launcher back on, take Home away from this one or switch the remote's helper off. The
 * helper hears only about windows of the stock launcher and the Assistant; while the stock launcher is disabled
 * there are none, so watching costs nothing.
 */
final class StockHomeWatch {
    /** More returns than this within WINDOW_MS means the firmware insists; then it wins, rather than a flickering TV. */
    static final int MOST = 6;
    static final long WINDOW_MS = 20_000L;

    private final AccessibilityService service;
    private final String stock;
    private final Set<String> screens = new HashSet<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable back = this::openHome;
    private long onPurposeUntil, windowStart;
    private int returns;

    private StockHomeWatch(AccessibilityService service, String stock) {
        this.service = service;
        this.stock = stock;
    }

    /** Null when stock_home_redirect is empty or that launcher is not on this TV. */
    static StockHomeWatch start(AccessibilityService service, Config config) {
        if (config.stockHomeRedirect.isEmpty()) return null;
        StockHomeWatch watch = new StockHomeWatch(service, config.stockHomeRedirect);
        for (String category : HomeKeyService.STOCK_HOME_CATEGORIES) {
            Intent home = new Intent(Intent.ACTION_MAIN).addCategory(category).setPackage(watch.stock);
            for (ResolveInfo ri : service.getPackageManager()
                    .queryIntentActivities(home, PackageManager.MATCH_DISABLED_COMPONENTS)) {
                watch.screens.add(ri.activityInfo.name);
            }
        }
        AccessibilityServiceInfo info = service.getServiceInfo();
        if (watch.screens.isEmpty() || info == null) return null;
        info.eventTypes |= AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED;
        info.packageNames = new String[]{watch.stock, HomeKeyService.ASSISTANT_PACKAGE};
        // setServiceInfo() drops the flag the XML asked for, and the remote's app keys with it.
        if (config.keyFilter) info.flags |= AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS;
        service.setServiceInfo(info);
        return watch;
    }

    void onEvent(AccessibilityEvent event) {
        CharSequence pkg = event.getPackageName(), cls = event.getClassName();
        if (event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || pkg == null || cls == null) return;
        long now = SystemClock.elapsedRealtime();
        if (stock.contentEquals(pkg) && (screens.contains(cls.toString()) || isProfileChooser(cls.toString()))) {
            handler.removeCallbacks(back);
            // Voice search shows its results in the stock launcher's home screen: that one stays.
            if (HomeKeyService.deepLinked(now, onPurposeUntil)) return;
            if (now - windowStart > WINDOW_MS) {
                windowStart = now;
                returns = 0;
            }
            if (mayReturn(++returns)) handler.postDelayed(back, HomeKeyService.STOCK_HOME_DELAY_MS);
        } else if (HomeKeyService.opensStockHome(pkg.toString(), cls.toString(), stock)) {
            onPurposeUntil = now + HomeKeyService.DEEP_LINK_WINDOW_MS;
            handler.removeCallbacks(back);
        }
    }

    /** Google TV's "who is watching" page: just turned back on, its home screen opens this one over itself first. */
    static boolean isProfileChooser(String cls) {
        return cls.endsWith(".profile.chooser.ProfileChooserActivity");
    }

    static boolean mayReturn(int returns) {
        return returns <= MOST;
    }

    void stop() {
        handler.removeCallbacks(back);
    }

    /** As an app while Android's Home is still the stock launcher, for the reason HomeKeyService.stockHomeStays gives. */
    private void openHome() {
        Intent open = isHome(service) ? new Intent(Intent.ACTION_MAIN).setPackage(service.getPackageName())
                : new Intent(service, MainActivity.class);
        service.startActivity(open.addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
    }

    /** Whether the Home button comes here. */
    static boolean isHome(Context context) {
        ResolveInfo home = context.getPackageManager().resolveActivity(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY);
        return home != null && context.getPackageName().equals(home.activityInfo.packageName);
    }

    /** The remote's helper, whichever of the two is on; null when an update or a person turned it off. */
    static AccessibilityService helper() {
        return InputKeyService.running != null ? InputKeyService.running : HomeKeyService.running;
    }
}
