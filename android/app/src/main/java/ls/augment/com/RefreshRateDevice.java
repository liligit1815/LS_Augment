package ls.augment.com;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.view.Display;
import java.util.Arrays;

/** Read-only. Mutations go through ModuleSystemSettings and its durable reset journal. */
final class RefreshRateDevice {
    private RefreshRateDevice() {}

    static Display display(Context context) {
        DisplayManager manager = context.getSystemService(DisplayManager.class);
        return manager == null ? null : manager.getDisplay(Display.DEFAULT_DISPLAY);
    }

    static RefreshRateState read(Context context) {
        // The verified ZTE controller reads the system user's settings even when another
        // profile is visible. Do not change user 0 from a work profile or secondary user.
        if (android.os.Process.myUid() / 100000 != 0)
            return RefreshRateState.unavailable("请在手机主用户中管理刷新率");
        RootShell.Result result = RootShell.run("id -u && am get-current-user && "
                + "service check ZteScreenRefreshRate && settings --user 0 list system", null, 5, 256 * 1024);
        if (!result.isSuccess() || result.capture == null || !result.capture.reliable())
            return RefreshRateState.unavailable("无法核验刷新率设置，请检查红魔 Duo 的 Root 授权");
        try {
            Display display = display(context);
            if (display == null || !display.isValid()) return RefreshRateState.unavailable("内屏暂不可用");
            Display.Mode current = display.getMode();
            int width = current.getPhysicalWidth(), height = current.getPhysicalHeight();
            Display.Mode[] modes = display.getSupportedModes();
            float[] rates = new float[modes.length];
            int count = 0;
            boolean higher = false, extended = false;
            for (Display.Mode mode : modes) {
                if (mode == null) continue;
                float rate = mode.getRefreshRate();
                if (!Float.isFinite(rate) || rate <= 0 || rate > 200 && !RefreshRateState.matches(rate, 200))
                    higher = true;
                if (mode.getPhysicalWidth() == width && mode.getPhysicalHeight() == height) {
                    rates[count++] = rate;
                    if (RefreshRateState.matches(rate, 185) || RefreshRateState.matches(rate, 200))
                        extended = true;
                }
            }
            return parse(result.capture.text(), width, height, Arrays.copyOf(rates, count),
                    extended ? context : null, higher);
        } catch (RuntimeException missing) {
            return RefreshRateState.unavailable("无法读取内屏显示模式");
        }
    }

    static RefreshRateState parse(String output, int width, int height, float[] rates) {
        return parse(output, width, height, rates, null, false);
    }

    private static RefreshRateState parse(String output, int width, int height, float[] rates,
                                          Context probeContext, boolean higher) {
        String[] lines = output.split("\\r?\\n");
        if (lines.length < 3 || !"0".equals(lines[0])) return RefreshRateState.unavailable("红魔 Duo 未获得 Root 权限");
        if (!"0".equals(lines[1])) return RefreshRateState.unavailable("请切换至手机主用户再操作");
        if (!"Service ZteScreenRefreshRate: found".equals(lines[2]))
            return RefreshRateState.unavailable("未检测到红魔刷新率服务");
        String[] keys = {RefreshRateState.TABLE, RefreshRateState.MODE, RefreshRateState.LOCK};
        String[] values = new String[keys.length];
        for (int i = 3; i < lines.length; i++) {
            for (int k = 0; k < keys.length; k++) {
                if (!lines[i].startsWith(keys[k] + "=")) continue;
                if (values[k] != null) return RefreshRateState.unavailable("系统返回了重复的刷新率设置");
                values[k] = lines[i].substring(keys[k].length() + 1);
            }
        }
        RefreshRateState.LockPolicy policy = RefreshRateState.LockPolicy.UNKNOWN;
        if (probeContext != null && values[0] != null) {
            policy = readPolicy(probeContext);
            // The OEM global maximum may include another resolution's higher rate.
            if (higher) policy = new RefreshRateState.LockPolicy(-1, policy.modeSix());
        }
        return RefreshRateState.inspect(values[0], new RefreshRateState.Selection(values[1], values[2]),
                width, height, rates, policy);
    }

    private static RefreshRateState.LockPolicy readPolicy(Context context) {
        try {
            String apk = context.getApplicationInfo().sourceDir;
            if (apk == null || !apk.startsWith("/") || !apk.endsWith(".apk")) return RefreshRateState.LockPolicy.UNKNOWN;
            String command = "value=$(getprop zte_rr_mode_locked_value) && CLASSPATH=" + RootShell.quote(apk)
                    + " exec /system/bin/app_process /system/bin ls.augment.com.RefreshRatePolicyProbe \"$value\"";
            RootShell.Result result = RootShell.run(command, null, 5, 4096);
            if (result.isSuccess() && result.capture != null && result.capture.reliable())
                return RefreshRatePolicyProbe.decode(result.capture.text());
        } catch (RuntimeException unavailable) {
            // The old choices do not require this probe.
        }
        return RefreshRateState.LockPolicy.UNKNOWN;
    }

    // Settings can accept a mode number that the active controller ignores. Require two
    // consecutive active-mode samples on the same lit internal display before reporting success.
    static boolean confirmActive(Context context, RefreshRateState expected, int hz) {
        int matches = 0;
        for (int i = 0; i < 16; i++) {
            try {
                Display display = display(context);
                if (display == null || !display.isValid() || display.getState() != Display.STATE_ON) return false;
                Display.Mode active = display.getMode();
                if (active.getPhysicalWidth() != expected.width() || active.getPhysicalHeight() != expected.height())
                    return false;
                matches = RefreshRateState.matches(active.getRefreshRate(), hz) ? matches + 1 : 0;
                if (matches == 2) return true;
                Thread.sleep(100);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return false;
            } catch (RuntimeException missing) {
                return false;
            }
        }
        return false;
    }
}
