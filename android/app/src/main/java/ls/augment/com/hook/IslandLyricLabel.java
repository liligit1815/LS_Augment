package ls.augment.com.hook;

import android.content.Context;
import android.text.Spannable;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.widget.TextView;
import ls.augment.com.IslandVisualSpec;

/** Only the music island owns these labels. OEM touch and focus handlers stay on their hosts. */
final class IslandLyricLabel extends TextView {
    private final ForegroundColorSpan accent = new ForegroundColorSpan(IslandVisualSpec.MUSIC);
    Runnable visibilityChanged;
    private boolean visible, allowMarquee, scrolling;

    public IslandLyricLabel(Context context) { super(context); }

    @Override public void onVisibilityAggregated(boolean shown) {
        super.onVisibilityAggregated(shown);
        if (visible == shown) return;
        visible = shown;
        syncMarquee();
        if (visibilityChanged != null) visibilityChanged.run();
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        if (w != oldW) syncMarquee();
    }

    boolean visibleToUser() { return visible; }

    void marquee(boolean enabled) {
        allowMarquee = enabled;
        syncMarquee();
    }

    private void syncMarquee() {
        int available = getWidth() - getCompoundPaddingLeft() - getCompoundPaddingRight();
        boolean next = allowMarquee && visible && available > 0
                && getPaint().measureText(getText(), 0, length()) > available;
        if (scrolling == next) return;
        scrolling = next;
        if (next) setMarqueeRepeatLimit(-1);
        setEllipsize(next ? TextUtils.TruncateAt.MARQUEE : TextUtils.TruncateAt.END);
        setSelected(next);
    }

    void highlight(IslandLyricTimeline.Word word) {
        CharSequence current = getText();
        if (!(current instanceof Spannable) && word == null) return;
        if (!(current instanceof Spannable)) setText(current, BufferType.SPANNABLE);
        Spannable text = (Spannable) getText();
        int start = text.getSpanStart(accent);
        if (word == null) {
            if (start >= 0) text.removeSpan(accent);
        } else if (start != word.textStart() || text.getSpanEnd(accent) != word.textEnd()) {
            text.setSpan(accent, word.textStart(), word.textEnd(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
    }
}
