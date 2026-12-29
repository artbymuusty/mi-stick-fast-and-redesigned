package com.gathin.tvhome;

import android.view.KeyEvent;

/** Where the remote's arrows lead inside an open section of All settings: cards side by side, rows under them. */
final class SettingsFocus {
    private SettingsFocus() {
    }

    /** Back to the list of sections. */
    static final int SECTIONS = -1;

    /**
     * The next stop from stop at, of count; the first cards of them are the cards. lastCard is the card the focus
     * left for the rows, where Up returns.
     */
    static int next(int key, int at, int cards, int count, int lastCard) {
        boolean card = at < cards;
        switch (key) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                return card && at > 0 ? at - 1 : SECTIONS;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                return card && at < cards - 1 ? at + 1 : at;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                return card ? (cards < count ? cards : at) : Math.min(count - 1, at + 1);
            case KeyEvent.KEYCODE_DPAD_UP:
                if (card) return at;
                return at > cards ? at - 1 : cards == 0 ? at : Math.max(0, Math.min(cards - 1, lastCard));
            default:
                return at;
        }
    }

    /** The choice after current, round to the first again; the first when current is none of them. */
    static <T> T after(T[] choices, T current) {
        for (int i = 0; i < choices.length; i++) {
            if (choices[i].equals(current)) return choices[(i + 1) % choices.length];
        }
        return choices[0];
    }
}
