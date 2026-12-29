package com.gathin.tvhome;

import android.app.Activity;
import android.app.Dialog;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.function.IntConsumer;

/** One choice out of a list, on a sheet like the settings panel instead of Android's dialog. Back leaves it as it was. */
final class ChoiceSheet {
    private ChoiceSheet() {
    }

    /** checked: the row that is set now, or -1. picked runs once the sheet is gone. */
    static void show(Activity on, int title, int about, String[] labels, int checked, IntConsumer picked) {
        Dialog sheet = new Dialog(on, android.R.style.Theme_Translucent_NoTitleBar_Fullscreen);
        sheet.setContentView(R.layout.dialog_choice);
        sheet.getWindow().setWindowAnimations(0);
        boolean rtl = on.getResources().getBoolean(R.bool.rtl_menu_bar);
        View scrim = sheet.findViewById(R.id.scrim), panel = sheet.findViewById(R.id.panel);
        scrim.setLayoutDirection(rtl ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        scrim.setOnClickListener(v -> sheet.dismiss());
        ((TextView) sheet.findViewById(R.id.title)).setText(title);
        ((TextView) sheet.findViewById(R.id.rowHint)).setText(about);
        LinearLayout group = new LinearLayout(on);
        group.setOrientation(LinearLayout.VERTICAL);
        group.setBackgroundResource(R.drawable.pane_glass);
        ((LinearLayout) sheet.findViewById(R.id.rows)).addView(group);
        View start = null;
        for (int i = 0; i < labels.length; i++) {
            int choice = i;
            if (i > 0) group.addView(AllSettingsActivity.divider(on, 14));
            View row = on.getLayoutInflater().inflate(R.layout.item_pane_row, group, false);
            row.findViewById(R.id.icon).setVisibility(View.GONE);
            row.findViewById(R.id.status).setVisibility(View.GONE);
            TextView name = row.findViewById(R.id.title);
            name.setText(labels[i]);
            ((LinearLayout.LayoutParams) name.getLayoutParams()).setMarginStart(0);
            if (i == checked) {
                ImageView mark = row.findViewById(R.id.arrow);
                mark.setImageResource(R.drawable.ic_line_check);
                mark.getLayoutParams().width = mark.getLayoutParams().height =
                        Math.round(19 * on.getResources().getDisplayMetrics().density);
                mark.setVisibility(View.VISIBLE);
            }
            row.setFocusable(true);
            row.setOnFocusChangeListener((v, focused) -> AllSettingsActivity.dividers(v, focused));
            row.setOnClickListener(v -> {
                sheet.dismiss();
                picked.accept(choice);
            });
            group.addView(row);
            if (start == null || i == checked) start = row;
        }
        sheet.show();
        if (start != null) start.requestFocus();
        slideIn(on, panel, rtl);
    }

    /** In from the end edge, unless the animations are off. */
    static void slideIn(Activity on, View panel, boolean rtl) {
        if (!on.getSharedPreferences(Config.SETTINGS_NAME, Activity.MODE_PRIVATE).getBoolean("animations", true)) return;
        panel.setAlpha(0f);
        panel.setTranslationX((rtl ? -28 : 28) * on.getResources().getDisplayMetrics().density);
        panel.animate().alpha(1f).translationX(0f).setDuration(170)
                .setInterpolator(new DecelerateInterpolator(1.8f)).withLayer();
    }
}
