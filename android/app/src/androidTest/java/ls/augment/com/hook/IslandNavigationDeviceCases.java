package ls.augment.com.hook;

import android.app.Instrumentation;
import android.app.Notification;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.FutureTask;
import ls.augment.com.AtomicWorkbenchAmapData;
import ls.augment.com.GlassIcon;
import org.json.JSONObject;

/** Synthetic route inputs rendered with the production panel on Android. */
public final class IslandNavigationDeviceCases {
    private static final class Host extends FrameLayout {
        final List<View> mViewList = new ArrayList<>();
        final TextView mDisplayText, mDisplaySecondText;
        final ImageView mDisplayIcon;
        Host(Context context) {
            super(context);
            mDisplayText = new TextView(context);
            mDisplayText.setTextSize(16);
            mDisplaySecondText = new TextView(context);
            mDisplaySecondText.setTextSize(12);
            mDisplayIcon = new ImageView(context);
        }
    }

    public static JSONObject run(Instrumentation runner, boolean observeSilence) throws Exception {
        Notification notice = new Notification();
        notice.extras.putCharSequence(Notification.EXTRA_TITLE, "高德地图");
        notice.extras.putInt(AtomicWorkbenchAmapData.VERSION, AtomicWorkbenchAmapData.CONTRACT);
        notice.extras.putLong(AtomicWorkbenchAmapData.SESSION, 1L);
        long start = SystemClock.elapsedRealtime();
        notice.extras.putLong(AtomicWorkbenchAmapData.UPDATED, start);
        notice.extras.putString(AtomicWorkbenchAmapData.STATUS, "active");
        notice.extras.putString(AtomicWorkbenchAmapData.SOURCE, "spoken");
        notice.extras.putString(AtomicWorkbenchAmapData.TITLE, "一百米后左转，随后五十米右转");
        IslandNavigationPresentation fresh = IslandNavigationPresentation.read(AtomicWorkbenchAmapData.PACKAGE, notice, start);
        if (observeSilence) SystemClock.sleep(75000L);
        long observed = SystemClock.elapsedRealtime() - start;
        IslandNavigationPresentation previous = IslandNavigationPresentation.read(AtomicWorkbenchAmapData.PACKAGE, notice,
                start + (observeSilence ? observed : 75000L));
        FutureTask<JSONObject> test = new FutureTask<>(() -> render(runner.getTargetContext(), fresh, previous));
        runner.runOnMainSync(test);
        return test.get().put("observedSilenceMs", observeSilence ? observed : 0L);
    }

    private static JSONObject render(Context context, IslandNavigationPresentation fresh,
            IslandNavigationPresentation previous) throws Exception {
        require(fresh.compact.equals("一百米后左转") && fresh.glyph.equals("turn-left"), "first spoken maneuver");
        require(previous.compact.equals("上次提示 · 左转") && previous.glyph.equals(fresh.glyph), "expired guidance");

        Bundle metrics = new Bundle();
        metrics.putInt("curManeuverID", 3);
        metrics.putDouble("segmentRemainDist", 288);
        metrics.putString("nextRouteName", "测试辅路");
        IslandNavigationPresentation right = IslandNavigationPresentation.fromMetrics(metrics, 7001L);
        require(right.title.equals("288 米后右转") && right.glyph.equals("turn-right"), "structured maneuver");
        Notification repost = new Notification();
        repost.extras.putInt(AtomicWorkbenchAmapData.VERSION, AtomicWorkbenchAmapData.CONTRACT);
        repost.extras.putLong(AtomicWorkbenchAmapData.SESSION, 2L);
        repost.extras.putString(AtomicWorkbenchAmapData.STATUS, "stale");
        repost.extras.putBundle(AtomicWorkbenchAmapData.LAST_STEP, AtomicWorkbenchAmapData.lastStep(metrics));
        IslandNavigationPresentation lastStep = IslandNavigationPresentation.read(AtomicWorkbenchAmapData.PACKAGE, repost, 85000L);
        require(lastStep.compact.equals("上次 · 288 米后右转") && lastStep.road.equals(right.road), "last junction");
        Bitmap left = drawArrow(fresh.glyph, false);
        require(!left.sameAs(drawArrow(right.glyph, false)), "left/right artwork must differ");
        require(left.sameAs(drawArrow(fresh.glyph, true)), "OEM app icon tint changed navigation contrast");
        TextView label = new TextView(context);
        DuoCompactText compact = new DuoCompactText(label);
        compact.navigation(true);
        compact.bind(fresh.compact, "");
        require(label.getEllipsize() == android.text.TextUtils.TruncateAt.MIDDLE && !label.isSelected()
                && compact.naturalWidth() > label.getPaint().measureText(fresh.compact), "fixed navigation label");
        compact.navigation(false);
        require(label.getEllipsize() == android.text.TextUtils.TruncateAt.MARQUEE && label.isSelected(),
                "ordinary compact label");
        Host host = new Host(context);
        DuoDownloadPanel panel = new DuoDownloadPanel(host);
        int width = Math.round(340 * context.getResources().getDisplayMetrics().density);
        File captures = new File(context.getExternalCacheDir(), "navigation-panel-regression");
        if (!captures.isDirectory() && !captures.mkdirs()) throw new IllegalStateException("capture directory");
        for (IslandNavigationPresentation data : List.of(right, fresh, previous, lastStep)) {
            GlassIcon icon = GlassIcon.islandDirection(data.glyph);
            IslandEvent event = new IslandEvent("route", "navigation", 0, 1, 1L, data.title, data.title,
                    data.detail, data.compact, icon, () -> {}, List.of())
                    .source(AtomicWorkbenchAmapData.PACKAGE, "route").content(Map.of("road", data.road, "trip", data.trip));
            panel.bindEvent(event, ignored -> {});
            int height = panel.desiredHeight(width);
            host.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
            host.layout(0, 0, width, height);
            Rect arrow = bounds(host, host, icon);
            Rect title = bounds(host, host, data.title);
            require(arrow != null && title != null && arrow.right <= title.left && title.right <= width, "arrow/title bounds");
            if (!data.road.isEmpty()) {
                Rect road = bounds(host, host, data.road);
                require(road != null && road.top >= title.bottom && road.bottom <= height, "road bounds");
            }
            Bitmap capture = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(capture);
            canvas.drawColor(Color.BLACK);
            host.draw(canvas);
            String sample = data == right ? "structured" : data == fresh ? "spoken"
                    : data == lastStep ? "previous-step" : "previous";
            try (FileOutputStream output = new FileOutputStream(new File(captures, sample + ".png"))) {
                require(capture.compress(Bitmap.CompressFormat.PNG, 100, output), "capture encoding");
            }
            capture.recycle();
        }
        return new JSONObject().put("fresh", fresh.compact).put("at75Seconds", previous.compact)
                .put("structured", right.title).put("lastStep", lastStep.compact).put("road", right.road).put("panelWidthPx", width);
    }

    private static Bitmap drawArrow(String glyph, boolean tint) {
        Bitmap result = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);
        GlassIcon icon = GlassIcon.islandDirection(glyph);
        if (tint) icon.setColorFilter(new android.graphics.PorterDuffColorFilter(
                Color.DKGRAY, android.graphics.PorterDuff.Mode.SRC_IN));
        icon.setBounds(0, 0, 64, 64);
        icon.draw(new Canvas(result));
        return result;
    }

    private static Rect bounds(ViewGroup root, View view, Object expected) {
        if (view.getVisibility() != View.VISIBLE) return null;
        if ((view instanceof TextView && expected.equals(((TextView) view).getText().toString()))
                || (view instanceof ImageView && expected == ((ImageView) view).getDrawable())) {
            Rect rect = new Rect(0, 0, view.getWidth(), view.getHeight());
            root.offsetDescendantRectToMyCoords(view, rect);
            return rect.isEmpty() ? null : rect;
        }
        if (view instanceof ViewGroup) {
            ViewGroup parent = (ViewGroup) view;
            for (int i = 0; i < parent.getChildCount(); i++) {
                Rect rect = bounds(root, parent.getChildAt(i), expected);
                if (rect != null) return rect;
            }
        }
        return null;
    }

    private static void require(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
    }
}
