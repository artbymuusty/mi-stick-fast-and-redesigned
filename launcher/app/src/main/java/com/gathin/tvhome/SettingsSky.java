package com.gathin.tvhome;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/**
 * The night behind All settings: the lit edge of a planet at the top end. Painted once into a small bitmap that
 * covers only the lit part (about half a megabyte), so moving the focus costs no gradient on a slow TV GPU.
 */
final class SettingsSky extends Drawable {
    private static final int NIGHT = 0xFF02050D;
    /** The page is laid out 960 wide; the lit part of it, in the same units. */
    private static final int WIDTH = 960, LEFT = 500, BOTTOM = 290;
    private static final int[] LIGHT = {0x006F9FFF, 0x006F9FFF, 0xFF6F9FFF, 0xFF2458CC, 0xFF15409F, 0xFF0C2766, 0x000C2766};
    private static final float[] REACH = {0, 553.5f, 563.3f, 573, 600, 660, 780};

    private final Paint smooth = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Rect place = new Rect();
    private Bitmap light;

    @Override
    public void draw(Canvas canvas) {
        canvas.drawColor(NIGHT);
        if (light == null) light = paint();
        Rect all = getBounds();
        float scale = all.width() / (float) WIDTH;
        place.set(all.left + Math.round(LEFT * scale), all.top, all.right, all.top + Math.round(BOTTOM * scale));
        canvas.drawBitmap(light, null, place, smooth);
    }

    private static Bitmap paint() {
        Bitmap out = Bitmap.createBitmap(WIDTH - LEFT, BOTTOM, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        canvas.translate(-LEFT, 0);
        float full = REACH[REACH.length - 1];
        float[] stops = new float[REACH.length];
        for (int i = 0; i < stops.length; i++) stops[i] = REACH[i] / full;
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        paint.setShader(new RadialGradient(547, 637, full, LIGHT, stops, Shader.TileMode.CLAMP));
        canvas.drawRect(LEFT, 0, WIDTH, BOTTOM, paint);
        // Fades in from the start side, so the title and the sections stand on plain night.
        paint.setShader(new LinearGradient(562, 284, 869, 339, 0x00FFFFFF, 0x9EFFFFFF, Shader.TileMode.CLAMP));
        paint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
        canvas.drawRect(LEFT, 0, WIDTH, BOTTOM, paint);
        out.prepareToDraw();
        return out;
    }

    /** The same picture for a right-to-left page. */
    Drawable mirrored() {
        SettingsSky sky = this;
        return new Drawable() {
            @Override
            public void draw(Canvas canvas) {
                Rect all = getBounds();
                sky.setBounds(all);
                Matrix flip = new Matrix();
                flip.setScale(-1, 1, all.exactCenterX(), 0);
                canvas.save();
                canvas.concat(flip);
                sky.draw(canvas);
                canvas.restore();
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
                return PixelFormat.OPAQUE;
            }
        };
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
        return PixelFormat.OPAQUE;
    }
}
