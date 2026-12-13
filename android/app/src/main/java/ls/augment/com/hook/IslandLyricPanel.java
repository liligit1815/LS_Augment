package ls.augment.com.hook;

import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import java.util.function.Consumer;
import static ls.augment.com.hook.SystemUiAdapter.field;

/** Programmatic only. The native panel and its visibility callback are required at construction. */
@android.annotation.SuppressLint("ViewConstructor")
final class IslandLyricPanel extends LinearLayout {
    enum Mode { FULLSCREEN, ORDINARY, VERTICAL, COMPACT_ONLY }
    final Mode mode;
    private Consumer<Boolean> visibility;
    private View header, group, seek;
    private float ownedShift;
    private boolean reported;
    private final OnLayoutChangeListener bounds = (v,l,t,r,b,ol,ot,or,ob) -> {
        if (l != ol || t != ot || r != or || b != ob) position();
    };

    private IslandLyricPanel(View host, Mode mode, Consumer<Boolean> visibility) {
        super(host.getContext());
        this.mode = mode;
        this.visibility = visibility;
        setOrientation(VERTICAL);
    }

    static IslandLyricPanel attach(View host, boolean fullscreen, Consumer<Boolean> visibility) {
        Object header = field(host, "mDisplayContainer");
        Object title = field(host, "mDisplayTitle");
        if (!(header instanceof LinearLayout) && title instanceof TextView text) header = text.getParent();
        boolean vertical = header instanceof LinearLayout labels && labels.getOrientation() == VERTICAL;
        // Legacy panels may have a separate wrapping header in normal vertical flow.
        if (vertical && host instanceof LinearLayout stack && stack.getOrientation() == VERTICAL
                && (header == host || ((View) header).getParent() == host
                && ((View) header).getLayoutParams() instanceof LinearLayout.LayoutParams flow
                && flow.height == -2 && flow.weight == 0f)) {
            IslandLyricPanel rows = new IslandLyricPanel(host, Mode.VERTICAL, visibility);
            ((LinearLayout) header).addView(rows, new LinearLayout.LayoutParams(-1, -2));
            HookTelemetry.event("LYRICS", "panel_vertical");
            return rows;
        }
        if (!(host instanceof FrameLayout panel)) {
            HookTelemetry.event("LYRICS", "panel_layout_missing");
            return null;
        }
        if (vertical && fullscreen && IslandMediaLayout.supportsLyrics(panel)) {
            IslandLyricPanel rows = new IslandLyricPanel(panel, Mode.FULLSCREEN, visibility);
            rows.setTag("duo_media_lyrics");
            // Only the verified reflow can expose this block after reserving its height.
            rows.setAlpha(0f);
            panel.addView(rows, new FrameLayout.LayoutParams(-1, -2));
            HookTelemetry.event("LYRICS", "panel_fullscreen");
            return rows;
        }
        if (!vertical || !(header instanceof LinearLayout labels) || labels.getParent() != panel
                || !(labels.getLayoutParams() instanceof FrameLayout.LayoutParams lp)
                || !(title instanceof TextView name) || name.getParent() != labels
                || !(field(panel, "mDisplayText") instanceof TextView artist) || artist.getParent() != labels) {
            HookTelemetry.event("LYRICS", "panel_header_missing");
        } else if (field(panel, "mMediaProgress") instanceof SeekBar bar
                && bar.getParent() instanceof FrameLayout progress
                && (progress == panel || progress.getParent() == panel)) {
            IslandLyricPanel rows = new IslandLyricPanel(panel, Mode.ORDINARY, visibility);
            rows.header = labels;
            rows.group = progress;
            rows.seek = bar;
            rows.setAlpha(0f);
            int cap = name.getMaxWidth();
            int width = lp.width > 0 ? lp.width : cap > 0 && cap < Integer.MAX_VALUE ? cap : -2;
            FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(width, -2, Gravity.TOP | Gravity.START);
            p.setMarginStart(lp.getMarginStart());
            p.setMarginEnd(lp.getMarginEnd());
            panel.addView(rows, p);
            for (View v : new View[]{rows, labels, progress, bar}) v.addOnLayoutChangeListener(rows.bounds);
            HookTelemetry.event("LYRICS", "panel_ordinary");
            return rows;
        } else {
            HookTelemetry.event("LYRICS", "panel_seek_missing");
        }
        // No safe slot. Observe open/close without adding content to the native header.
        IslandLyricPanel observer = new IslandLyricPanel(panel, Mode.COMPACT_ONLY, visibility);
        panel.addView(observer, new FrameLayout.LayoutParams(0, 0));
        return observer;
    }

    @Override public void onVisibilityAggregated(boolean shown) {
        super.onVisibilityAggregated(shown);
        if (visibility != null) visibility.accept(shown);
    }

    // Ordinary firmware anchors its progress group independently of the title stack.
    // Use only free space above the whole seek target, including its touch padding.
    private void position() {
        if (header == null) return;
        if (!(getParent() instanceof FrameLayout panel) || (group != panel && group.getParent() != panel)
                || header.getParent() != panel || seek.getParent() != group
                || getHeight() <= 0 || header.getHeight() <= 0 || seek.getHeight() <= 0
                || group.getHeight() <= 0 || header.getTranslationY() != ownedShift) {
            hideRow();
            return;
        }
        int gap = Native12IslandStyle.dp(getContext(), 2);
        float limit = (group == panel ? 0f : group.getY()) + seek.getY() - gap;
        float top = header.getBottom() + gap;
        float shift = Math.min(0f, limit - getHeight() - top);
        if (header.getTop() + shift < panel.getPaddingTop() + gap
                || getLeft() < panel.getPaddingLeft() || getRight() > panel.getWidth() - panel.getPaddingRight()) {
            hideRow();
            if (!reported) {
                reported = true;
                HookTelemetry.event("LYRICS", "panel_space_insufficient");
            }
            return;
        }
        if (ownedShift != shift) header.setTranslationY(ownedShift = shift);
        setTranslationY(top + shift - getTop());
        setAlpha(1f);
    }

    private void hideRow() {
        setAlpha(0f);
        if (ownedShift != 0f && header.getTranslationY() == ownedShift) header.setTranslationY(0f);
        ownedShift = 0f;
    }

    void release() {
        visibility = null;
        if (header != null) {
            for (View v : new View[]{this, header, group, seek}) v.removeOnLayoutChangeListener(bounds);
            hideRow();
            header = group = seek = null;
        }
        if (getParent() instanceof ViewGroup owner) owner.removeView(this);
    }
}
