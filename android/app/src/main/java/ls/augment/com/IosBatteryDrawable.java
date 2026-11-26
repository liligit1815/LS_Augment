package ls.augment.com;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;

/** One correctly indexed frame, preserving the supplied transparency and state colors. */
public final class IosBatteryDrawable extends Drawable {
    private final IosBatteryAssets.Sheet sheet;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint digits = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect frame = new Rect();
    private final int width, height;
    private int batteryLevel;
    private String fraction = "";
    private float baseline;
    public IosBatteryDrawable(IosBatteryAssets.Sheet sheet, int level, float density) {
        this.sheet = sheet;
        width = Math.round(sheet.bitmap.getWidth() * density / 3f);
        height = Math.round(IosBatteryPolicy.FRAME_HEIGHT * density / 3f);
        digits.setTypeface(Typeface.DEFAULT_BOLD);
        digits.setTextAlign(Paint.Align.CENTER);
        digits.setStrokeJoin(Paint.Join.ROUND);
        digits.setStrokeWidth(2.6f);
        updateLevel(level);
    }
    public void updateLevel(int level) {
        if (batteryLevel == level && !frame.isEmpty()) return;
        batteryLevel = level;
        int top = IosBatteryPolicy.frame(level, sheet.frames) * IosBatteryPolicy.FRAME_HEIGHT;
        frame.set(0, top, sheet.bitmap.getWidth(), top + IosBatteryPolicy.FRAME_HEIGHT);
        setLevel(Math.max(0, Math.min(100, level))); invalidateSelf();
    }
    /** Only fractional readings need glyphs. The integer sheets already contain their numbers. */
    public void setFraction(String text) {
        if (fraction.equals(text)) return;
        fraction = text;
        if (!text.isEmpty()) {
            // The supplied 60px frames include transparent margins and a terminal on the right.
            digits.setTextSize(32f);
            float available = frame.width() * .68f;
            float measured = digits.measureText(text);
            if (measured > available) digits.setTextSize(32f * available / measured);
            baseline = frame.height() * .5f - (digits.ascent() + digits.descent()) * .5f;
        }
        invalidateSelf();
    }
    @Override public void draw(Canvas canvas) {
        Rect bounds = getBounds();
        canvas.drawBitmap(sheet.bitmap, frame, bounds, paint);
        if (fraction.isEmpty() || bounds.isEmpty()) return;
        int save = canvas.save();
        canvas.translate(bounds.left, bounds.top);
        canvas.scale((float) bounds.width() / frame.width(), (float) bounds.height() / frame.height());
        float center = frame.width() * .47f;
        digits.setStyle(Paint.Style.STROKE);
        digits.setColor(Color.BLACK);
        digits.setAlpha(paint.getAlpha());
        canvas.drawText(fraction, center, baseline, digits);
        digits.setStyle(Paint.Style.FILL);
        digits.setColor(Color.WHITE);
        digits.setAlpha(paint.getAlpha());
        canvas.drawText(fraction, center, baseline, digits);
        canvas.restoreToCount(save);
    }
    @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); invalidateSelf(); }
    @Override public int getAlpha() { return paint.getAlpha(); }
    @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); invalidateSelf(); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    @Override public int getIntrinsicWidth() { return width; }
    @Override public int getIntrinsicHeight() { return height; }
}
