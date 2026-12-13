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
            for (Display.Mode mode : modes) {
                if (mode != null && mode.getPhysicalWidth() == width && mode.getPhysicalHeight() == height)
                    rates[count++] = mode.getRefreshRate();
            }
            return parse(result.capture.text(), width, height, Arrays.copyOf(rates, count));
        } catch (RuntimeException missing) {
            return RefreshRateState.unavailable("无法读取内屏显示模式");
        }
    }

    static RefreshRateState parse(String output, int width, int height, float[] rates) {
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
        return RefreshRateState.inspect(values[0], new RefreshRateState.Selection(values[1], values[2]),
                width, height, rates);
    }
}
