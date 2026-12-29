package com.gathin.tvhome;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * A short message at the foot of the page it belongs to, in the launcher's own look instead of Android's toast. It
 * never takes the focus. Without a page of ours on the screen (the key service) it is still a toast.
 */
final class Notice {
    private static final int SHORT_MS = 2600, LONG_MS = 5000, FADE_MS = 160;

    private Notice() {
    }

    static void show(Context from, int text, boolean longer) {
        show(from, from.getText(text), longer);
    }

    static void show(Context from, CharSequence text, boolean longer) {
        Activity page = page(from);
        if (page == null) Toast.makeText(from, text, longer ? Toast.LENGTH_LONG : Toast.LENGTH_SHORT).show();
        else over(page.getWindow().getDecorView(), text, longer ? LONG_MS : SHORT_MS);
    }

    /** Over the window a view stands in, for a popup that covers the activity. */
    static void over(View page, int text) {
        over(page, page.getContext().getText(text), LONG_MS);
    }

    /** Stays until hide(): the keys of a mode that is on. */
    static void stay(Activity page, int text) {
        over(page.getWindow().getDecorView(), page.getText(text), 0);
    }

    static void hide(Activity page) {
        View shown = page.getWindow().getDecorView().findViewById(R.id.notice);
        if (shown != null) leave(shown);
    }

    private static void over(View page, CharSequence text, int forMs) {
        if (!(page.getRootView() instanceof FrameLayout)) return;
        FrameLayout root = (FrameLayout) page.getRootView();
        TextView notice = root.findViewById(R.id.notice);
        if (notice == null) {
            notice = view(root);
            root.addView(notice);
            notice.setAlpha(0f);
        }
        notice.setText(text);
        TextView shown = notice;
        shown.animate().cancel();
        shown.animate().alpha(1f).setDuration(FADE_MS).withEndAction(null).start();
        if (shown.getTag() instanceof Runnable) shown.removeCallbacks((Runnable) shown.getTag());
        Runnable leave = () -> leave(shown);
        shown.setTag(leave);
        if (forMs > 0) shown.postDelayed(leave, forMs);
    }

    private static void leave(View notice) {
        notice.animate().cancel();
        notice.animate().alpha(0f).setDuration(FADE_MS).withEndAction(() -> {
            if (notice.getParent() instanceof ViewGroup) ((ViewGroup) notice.getParent()).removeView(notice);
        }).start();
    }

    private static TextView view(FrameLayout root) {
        Context context = root.getContext();
        float dp = context.getResources().getDisplayMetrics().density;
        TextView notice = new TextView(context);
        notice.setId(R.id.notice);
        notice.setBackgroundResource(R.drawable.notice_bg);
        notice.setTextColor(0xFFFFFFFF);
        notice.setTextSize(15);
        notice.setTypeface(UiFont.get(context, R.string.font_medium));
        notice.setLetterSpacing(-0.01f);
        notice.setGravity(Gravity.CENTER);
        notice.setMaxLines(2);
        notice.setMinHeight(Math.round(38 * dp));
        notice.setPadding(Math.round(20 * dp), Math.round(7 * dp), Math.round(20 * dp), Math.round(7 * dp));
        notice.setElevation(20 * dp);
        notice.setOutlineProvider(null);   // on top of the page, without a shadow
        notice.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        FrameLayout.LayoutParams place = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        int side = Math.round(48 * dp);
        // Clear of the pills under the last row of tiles, which end 61dp above the foot.
        place.setMargins(side, 0, side, Math.round(14 * dp));
        notice.setLayoutParams(place);
        return notice;
    }

    private static Activity page(Context from) {
        Context at = from;
        while (at instanceof ContextWrapper) {
            if (at instanceof Activity) return (Activity) at;
            at = ((ContextWrapper) at).getBaseContext();
        }
        return null;
    }
}
