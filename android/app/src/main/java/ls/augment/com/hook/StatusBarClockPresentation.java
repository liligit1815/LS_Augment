package ls.augment.com.hook;

import android.graphics.Rect;
import android.graphics.RectF;
import android.text.Layout;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

/** Inspect only a handful of wake frames. No bitmap capture or text leaves the process. */
final class StatusBarClockPresentation {
    private StatusBarClockPresentation() {}

    static String inspect(TextView source, TextView[] split) {
        String text = source.getText().toString();
        if (text.isEmpty()) return "source_empty";
        if (split == null) return issue(source, false);
        // Suppressing the source is intentional. Check every requested nonempty line.
        String[] lines = text.split("\n", -1);
        boolean any = false;
        for (int i = 0; i < lines.length; i++) {
            if (lines[i].isEmpty()) continue;
            TextView row = i < split.length ? split[i] : null;
            if (row == null || !lines[i].contentEquals(row.getText())) return "split_hidden";
            String problem = issue(row, true);
            if (problem != null) return problem;
            any = true;
        }
        return any ? null : "source_empty";
    }

    private static String issue(TextView view, boolean split) {
        if (!view.isAttachedToWindow() || !view.isShown() || view.getWindowVisibility() != View.VISIBLE)
            return split ? "split_hidden" : "source_hidden";
        float alpha = 1f;
        for (View at = view; at != null; at = at.getParent() instanceof View ? (View) at.getParent() : null)
            alpha *= at.getAlpha() * at.getTransitionAlpha();
        if (alpha < .01f) return split ? "split_alpha_low" : "source_alpha_low";
        if ((view.getCurrentTextColor() >>> 24) == 0) return "text_transparent";
        Layout layout = view.getLayout();
        if (layout == null || view.getWidth() <= 0 || view.getHeight() <= 0 || layout.getLineCount() == 0)
            return "text_unmeasured";
        Rect visible = new Rect();
        if (!view.getGlobalVisibleRect(visible) || visible.isEmpty()) return "text_clipped";
        int left = view.getTotalPaddingLeft() - view.getScrollX();
        int top = view.getTotalPaddingTop() - view.getScrollY();
        RectF ink = new RectF();
        for (int i = 0; i < layout.getLineCount(); i++) {
            ink.union(left + layout.getLineLeft(i), top + layout.getLineTop(i),
                    left + layout.getLineRight(i), top + layout.getLineBottom(i));
        }
        if (ink.isEmpty() || !ink.intersect(0, 0, view.getWidth(), view.getHeight())) return "text_clipped";
        // getGlobalVisibleRect alone ignores explicit RenderNode clips and text scrolled off-screen.
        Rect clip = new Rect();
        for (View at = view; ; ) {
            if (at.getClipBounds(clip) && !ink.intersect(clip.left, clip.top, clip.right, clip.bottom))
                return "text_clipped";
            if (!(at.getParent() instanceof ViewGroup)) break;
            ViewGroup parent = (ViewGroup) at.getParent();
            at.getMatrix().mapRect(ink);
            ink.offset(at.getLeft() - parent.getScrollX(), at.getTop() - parent.getScrollY());
            if (parent.getClipChildren() && !ink.intersect(0, 0, parent.getWidth(), parent.getHeight()))
                return "text_clipped";
            at = parent;
        }
        return ink.isEmpty() ? "text_clipped" : null;
    }
}
