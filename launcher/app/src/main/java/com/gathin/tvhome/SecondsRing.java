package com.gathin.tvhome;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

/**
 * The clock screensaver's seconds: sixty marks in a circle. The marks of the seconds gone by in this minute are
 * lit and the current one is orange. Redrawn once a second, only between start() and stop().
 */
public final class SecondsRing extends View {

    private static final int DIM = 0x2EFFFFFF;
    private static final int LIT = 0xE6FFFFFF;
    private static final int NOW = 0xFFFF9F0A;
    /** A mark's length and width, as shares of the ring's radius. */
    private static final float LENGTH = 0.085f;
    private static final float WIDTH = 0.02f;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean running;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            invalidate();
            postDelayed(this, untilNext(System.currentTimeMillis()));
        }
    };

    public SecondsRing(Context context, AttributeSet attrs) {
        super(context, attrs);
        paint.setStrokeCap(Paint.Cap.ROUND);
    }

    void start() {
        removeCallbacks(tick);
        running = true;
        tick.run();
    }

    void stop() {
        running = false;
        removeCallbacks(tick);
    }

    /** Milliseconds from now to just after the next whole second. */
    static long untilNext(long now) {
        return 1000L - now % 1000L + 5L;
    }

    /** The colour of mark (0 at twelve o'clock, clockwise) in the given second of the minute. */
    static int color(int mark, int second) {
        return mark == second ? NOW : mark < second ? LIT : DIM;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int second = (int) (System.currentTimeMillis() / 1000L % 60L);
        float cx = getWidth() / 2f, cy = getHeight() / 2f, radius = Math.min(cx, cy);
        float width = radius * WIDTH, outer = radius - width, inner = outer - radius * LENGTH;
        paint.setStrokeWidth(width);
        for (int mark = 0; mark < 60; mark++) {
            double angle = Math.PI * mark / 30;
            float x = (float) Math.sin(angle), y = (float) -Math.cos(angle);
            paint.setColor(color(mark, second));
            canvas.drawLine(cx + x * inner, cy + y * inner, cx + x * outer, cy + y * outer, paint);
        }
    }
}
