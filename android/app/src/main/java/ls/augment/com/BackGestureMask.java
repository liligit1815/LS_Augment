package ls.augment.com;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;

/** Fit a whole mask frame against the physical gesture edge, using the caller's scratch rect. */
public final class BackGestureMask {
    private BackGestureMask() { }

    public static void draw(Canvas canvas, Bitmap frame, RectF slot, float sizeFactor, int side, Paint paint) {
        float scale = sizeFactor * Math.min(slot.width() / frame.getWidth(), slot.height() / frame.getHeight());
        float width = frame.getWidth() * scale;
        float height = frame.getHeight() * scale;
        float left = side == 0 ? slot.left : slot.right - width;
        float centerY = slot.centerY();
        slot.set(left, centerY - height / 2, left + width, centerY + height / 2);

        int save = canvas.save();
        try {
            if (side == 1) canvas.scale(-1, 1, slot.centerX(), centerY);
            canvas.drawBitmap(frame, null, slot, paint);
        } finally {
            canvas.restoreToCount(save);
        }
    }
}
