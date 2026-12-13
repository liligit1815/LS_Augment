package ls.augment.com;

import java.util.ArrayList;
import java.util.List;

/** One snapshot of the OEM preferences and the modes available at the current panel resolution. */
record RefreshRateState(String table, Selection selection, int width, int height,
                        List<Integer> choices, boolean legacy, String issue) {
    static final String TABLE = "all_refresh_rate";
    static final String MODE = "refresh_rate_mode";
    static final String LOCK = "lock_refresh_rate";

    // GlobalSettingFpsController.convertModeToValue uses fixed codes. all_refresh_rate is
    // a filtered list, not an index table. Android Display.Mode IDs are a third namespace.
    private static final List<Integer> HZ = List.of(0, 60, 90, 120, 144, 165);
    static final Selection AUTO = new Selection("0", null);

    record Selection(String mode, String lock) {
        boolean locked() { return "1".equals(lock); }
        boolean valid() { return validValue(MODE, mode) && validValue(LOCK, lock); }
        int hz() { return mode == null || !valid() ? -1 : HZ.get(Integer.parseInt(mode)); }
        String label() { return hz() < 0 ? "系统默认" : hz() == 0 ? "智能切换" : hz() + " Hz"; }
    }

    static boolean validValue(String key, String value) {
        if (MODE.equals(key)) return value == null || value.matches("[0-5]");
        return LOCK.equals(key) && (value == null || value.equals("0") || value.equals("1"));
    }

    static RefreshRateState unavailable(String reason) {
        return new RefreshRateState(null, new Selection(null, null), 0, 0, List.of(), false, reason);
    }

    static boolean matches(float actual, int target) {
        return Float.isFinite(actual) && Math.abs(actual - target) < 0.2f;
    }

    static RefreshRateState inspect(String table, Selection value, int width, int height, float[] supported) {
        if (!value.valid()) return unavailable("无法识别原厂刷新率档位或锁定值，已保留系统设置");
        if (width <= 0 || height <= 0 || supported.length == 0)
            return unavailable("无法读取内屏当前分辨率的显示模式");
        if (table == null) {
            // Older controllers have a lock but no published list. Never create a key
            // on evidence of a generic high-refresh Android display alone.
            if (value.lock() == null || supported.length < 2)
                return unavailable("系统未提供可核验的刷新率档位和锁定开关");
            if (value.hz() > 0 && (value.hz() == 165 || !contains(supported, value.hz())))
                return unavailable("缺少可核验的原厂档位表，无法锁定此档位");
            return new RefreshRateState(table, value, width, height, List.of(), true,
                    "系统未提供档位表，仅可操作原厂锁定开关");
        }
        String[] parts = table.split(",", -1);
        if (parts.length < 2 || parts.length > 9 || !"auto".equals(parts[0]))
            return unavailable("无法识别红魔刷新率档位表");
        List<Integer> choices = new ArrayList<>();
        int last = 0;
        for (int i = 1; i < parts.length; i++) {
            if (!parts[i].matches("[1-9][0-9]{1,2}")) return unavailable("原厂刷新率档位格式异常");
            int hz = Integer.parseInt(parts[i]);
            if (hz <= last) return unavailable("原厂刷新率档位重复或顺序异常");
            last = hz;
            if (HZ.contains(hz) && contains(supported, hz)) choices.add(hz);
        }
        if (choices.isEmpty()) return unavailable("原厂档位和内屏显示模式不匹配");
        return new RefreshRateState(table, value, width, height, List.copyOf(choices), false, "");
    }

    private static boolean contains(float[] supported, int hz) {
        for (float rate : supported) if (matches(rate, hz)) return true;
        return false;
    }

    boolean available() { return legacy || !choices.isEmpty(); }

    Selection lockAt(int hz) {
        if (!choices.contains(hz)) throw new IllegalArgumentException("Unsupported refresh rate");
        return new Selection(String.valueOf(HZ.indexOf(hz)), "1");
    }

    Selection toggle(boolean locked) {
        return new Selection(selection.mode(), locked ? "1" : "0");
    }

    boolean allows(Selection next) {
        if (!available() || next == null || !next.valid()) return false;
        if (next.equals(toggle(false))) return true;
        if (legacy) return next.equals(toggle(true));
        return AUTO.equals(next) || (next.locked() && choices.contains(next.hz()));
    }

    boolean canRestore(Selection original) {
        return available() && !legacy && original.valid()
                && (original.hz() <= 0 || choices.contains(original.hz()));
    }

    RefreshRateState withSelection(Selection newValue) {
        return new RefreshRateState(table, newValue, width, height, choices, legacy, issue);
    }
}
