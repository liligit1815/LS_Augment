package ls.augment.com.hook;

import android.graphics.Rect;
import android.view.Display;
import android.view.View;

/** Main-thread gate for optional SystemUI timers. A mounted shade can already be offscreen. */
final class VisibleUiRefresh {
    private static final Rect CLIP = new Rect();

    static boolean visible(View view) {
        if (view == null || !view.isAttachedToWindow() || !view.isShown()
                || view.getWindowVisibility() != View.VISIBLE) return false;
        for (View v = view; v != null; v = v.getParent() instanceof View ? (View) v.getParent() : null) {
            if (v.getAlpha() <= 0f) return false;
        }
        if (!view.getGlobalVisibleRect(CLIP)) return false;
        Display display = view.getDisplay();
        if (display == null) return true;
        int state = display.getState();
        return state == Display.STATE_ON || state == Display.STATE_VR || state == Display.STATE_UNKNOWN;
    }

    private VisibleUiRefresh() { }
}
