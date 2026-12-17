package ls.augment.com;

import android.app.Activity;
import android.app.Dialog;
import android.database.ContentObserver;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Display;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.util.Locale;
import java.util.concurrent.ExecutorService;

import ls.augment.com.RefreshRateState.Selection;

/** Inline editor for the display page. Only explicit choices write, never binding or resuming. */
final class RefreshRatePanel implements DisplayManager.DisplayListener {
    private final Activity activity;
    private final UiKit ui;
    private final ExecutorService worker;
    private final DisplayManager displays;
    private final LinearLayout section, content;
    private final TextView summary;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable reload = this::read;
    private final ContentObserver observer = new ContentObserver(main) {
        @Override public void onChange(boolean selfChange) { scheduleRead(); }
    };
    private RefreshRateState state;
    private Dialog confirm;
    private boolean active, busy, dirty, writing;
    private int session;
    private long generation;

    RefreshRatePanel(Activity activity, UiKit ui, ExecutorService worker) {
        this.activity = activity;
        this.ui = ui;
        this.worker = worker;
        displays = activity.getSystemService(DisplayManager.class);
        summary = ui.text("正在读取内屏模式…", 13, ui.muted, false);
        summary.setTag("refresh-rate-summary");
        content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        section = ui.parameterSection("刷新率管理", FeatureHelp.forDeviceSetting(RefreshRateState.LOCK),
                summary, content, false);
        section.setTag("native-feature:refresh_rate");
    }

    View view() { return section; }

    void start() {
        if (active) return;
        active = true;
        try {
            if (displays != null) displays.registerDisplayListener(this, main);
            for (String key : new String[]{RefreshRateState.MODE, RefreshRateState.LOCK, RefreshRateState.TABLE})
                activity.getContentResolver().registerContentObserver(Settings.System.getUriFor(key), false, observer);
        } catch (RuntimeException missing) {
            StartupDiagnostics.record("REFRESH_RATE_OBSERVER_UNAVAILABLE", "", missing);
        }
        read();
    }

    void stop() {
        if (!active) return;
        active = false;
        session++;
        main.removeCallbacks(reload);
        if (confirm != null) confirm.dismiss();
        confirm = null;
        try { activity.getContentResolver().unregisterContentObserver(observer); }
        catch (RuntimeException missing) { StartupDiagnostics.record("REFRESH_RATE_OBSERVER_STOP", "", missing); }
        if (displays != null) displays.unregisterDisplayListener(this);
        busy = dirty = writing = false;
        state = null;
    }

    @Override public void onDisplayAdded(int id) { if (id == Display.DEFAULT_DISPLAY) scheduleRead(); }
    @Override public void onDisplayRemoved(int id) { if (id == Display.DEFAULT_DISPLAY) scheduleRead(); }
    @Override public void onDisplayChanged(int id) {
        if (active && id == Display.DEFAULT_DISPLAY) showSummary();
    }

    private void scheduleRead() {
        if (!active) return;
        if (busy) { dirty = true; return; }
        main.removeCallbacks(reload);
        main.postDelayed(reload, 180);
    }

    private void read() {
        if (!active || busy) return;
        int token = session;
        busy = true;
        worker.execute(() -> {
            RefreshRateState current = ModuleSystemSettings.refreshRate(activity);
            main.post(() -> {
                if (!active || session != token) return;
                busy = false;
                if (!current.equals(state) || ResetWriteFence.stale(generation)) bind(current);
                showSummary();
                if (dirty) { dirty = false; scheduleRead(); }
            });
        });
    }

    private void showSummary() {
        if (state == null || writing) return;
        String current = "当前模式未知";
        float hz = 0;
        try {
            Display display = RefreshRateDevice.display(activity);
            if (display != null && display.isValid()) {
                Display.Mode mode = display.getMode();
                if (state.available() && (mode.getPhysicalWidth() != state.width()
                        || mode.getPhysicalHeight() != state.height())) scheduleRead();
                hz = mode.getRefreshRate();
                if (display.getState() != Display.STATE_ON) current = "内屏未亮";
                else if (Float.isFinite(hz) && hz > 0) current = "当前 " + (RefreshRateState.matches(hz, Math.round(hz))
                        ? String.valueOf(Math.round(hz)) : String.format(Locale.ROOT, "%.1f", hz)) + " Hz";
            }
        } catch (RuntimeException ignored) { }
        Selection value = state.selection();
        int target = state.targetHz(value);
        String saved = state.label();
        if (value.locked() && target > 0)
            saved = (RefreshRateState.matches(hz, target) ? "锁定 " : "锁定目标 ") + saved;
        else if (value.locked()) saved += " · 原厂锁定开启";
        else if (target > 0) saved += "（未锁定）";
        String label = state.available() ? saved + "　·　" + current : state.issue();
        if (!label.contentEquals(summary.getText())) summary.setText(label);
    }

    private void bind(RefreshRateState current) {
        state = current;
        generation = ResetWriteFence.generation();
        if (confirm != null) confirm.dismiss();
        confirm = null;
        content.removeAllViews();
        if (current.legacy()) StartupDiagnostics.record("REFRESH_RATE_LOCK_ONLY", current.issue(), null);
        if (current.available() && !current.legacy() && !current.issue().isEmpty())
            StartupDiagnostics.record("REFRESH_RATE_MAPPING_UNAVAILABLE", current.issue(), null);
        if (!current.available()) {
            StartupDiagnostics.record("REFRESH_RATE_UNAVAILABLE", current.issue(), null);
            Button retry = ui.button("重新检测");
            retry.setOnClickListener(v -> read());
            content.addView(retry, ui.wrap());
            return;
        }
        Spinner picker = current.legacy() ? null : addPicker(current);
        Switch toggle = new Switch(activity);
        toggle.setTag("device-setting:" + RefreshRateState.LOCK);
        toggle.setChecked(current.selection().locked());
        int selected = current.targetHz(current.selection());
        String hint = selected == 200 ? "使用原厂最高档锁定，关闭后恢复智能切换。"
                : "开启后锁定所选档位。关闭只解除锁定，保留当前档位。";
        content.addView(ui.featureRow("锁定刷新率", hint, toggle), ui.wrap());
        toggle.setOnCheckedChangeListener((v, checked) -> {
            // The widget follows the read-back, including cancel, stale and rejected choices.
            toggle.setChecked(current.selection().locked());
            if (!ready(current)) return;
            if (checked && picker != null && !current.choices().contains(selected))
                picker.performClick();
            else choose(current, current.toggle(checked));
        });
        String note = current.issue();
        if (!current.legacy() && selected > 0 && !current.choices().contains(selected))
            note = "已存档位在当前分辨率下不可用，请重新选择或恢复智能切换。";
        if (!note.isEmpty()) content.addView(ui.text(note, 12, ui.muted, false), ui.margins(8, 4, 4, 4));
    }

    private Spinner addPicker(RefreshRateState current) {
        LinearLayout row = new LinearLayout(activity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(ui.dp(8), 0, 0, 0);
        row.addView(ui.featureTitle("屏幕档位", ""), new LinearLayout.LayoutParams(0, -2, 1));
        String[] names = new String[current.choices().size() + 1];
        names[0] = "智能切换";
        for (int i = 1; i < names.length; i++) names[i] = "锁定 " + current.choices().get(i - 1) + " Hz";
        Selection selection = current.selection();
        int selected = current.choices().indexOf(current.targetHz(selection)) + 1;
        if (selection.locked() && selected > 0 || !selection.locked() && selection.hz() == 0)
            names[selected] += " · 当前";
        Spinner picker = ui.actionChoiceSpinner("选择刷新率", index -> {
            if (ready(current)) choose(current, index == 0 ? RefreshRateState.AUTO
                    : current.lockAt(current.choices().get(index - 1)));
        });
        picker.setContentDescription("选择刷新率");
        picker.setTag("refresh-rate-picker");
        picker.setAdapter(new ArrayAdapter<>(activity, android.R.layout.simple_spinner_item, names) {
            @Override public View getView(int position, View convert, ViewGroup parent) {
                return ui.text(current.label(), 14, ui.accent, false);
            }
        });
        picker.setSelection(selected);
        row.addView(picker, new LinearLayout.LayoutParams(-2, -2));
        row.setOnClickListener(v -> picker.performClick());
        content.addView(row, ui.wrap());
        return picker;
    }

    private boolean ready(RefreshRateState expected) {
        if (!active || activity.isFinishing() || activity.isDestroyed() || !content.isShown()) return false;
        if (state != expected || ResetWriteFence.stale(generation) || busy) {
            Toast.makeText(activity, "刷新率状态正在更新，请重新选择", Toast.LENGTH_SHORT).show();
            scheduleRead();
            return false;
        }
        return true;
    }

    private void choose(RefreshRateState expected, Selection next) {
        if (next.equals(expected.selection())) return;
        int target = expected.targetHz(next);
        if (target >= 165 && next.locked()) {
            String notice = target == 200 ? "使用原厂最高档锁定，关闭后恢复智能切换。" : "";
            confirm = ui.glassDialog("锁定 " + target + " Hz",
                    notice + "系统报告的档位不能证明屏幕实际刷新速度。使用超频时序可能增加发热、闪屏或黑屏风险。如有异常，请恢复智能切换。",
                    "确认锁定", () -> { if (ready(expected)) apply(expected, next); }, "取消");
        } else apply(expected, next);
    }

    private void apply(RefreshRateState expected, Selection next) {
        int token = session;
        long fence = generation;
        busy = writing = true;
        main.removeCallbacks(reload);
        Switch toggle = content.findViewWithTag("device-setting:" + RefreshRateState.LOCK);
        Spinner picker = content.findViewWithTag("refresh-rate-picker");
        if (toggle != null) toggle.setEnabled(false);
        if (picker != null) picker.setEnabled(false);
        summary.setText("正在应用并核对系统设置…");
        worker.execute(() -> {
            ModuleSystemSettings.WriteResult result = ModuleSystemSettings.setRefreshRate(activity, fence, expected, next);
            RefreshRateState actual = ModuleSystemSettings.refreshRate(activity);
            main.post(() -> {
                if (!active || session != token) return;
                busy = dirty = writing = false;
                bind(actual);
                showSummary();
                if (!result.success || !actual.selection().equals(next)) {
                    String message = result.success ? "系统已更改刷新率，请核对当前状态" : result.message;
                    Toast.makeText(activity, message, Toast.LENGTH_LONG).show();
                    StartupDiagnostics.record("REFRESH_RATE_WRITE_FAILED", message, null);
                }
                main.postDelayed(reload, 1400);
            });
        });
    }
}
