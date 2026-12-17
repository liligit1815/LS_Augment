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
    private static final List<Integer> HZ = List.of(0, 60, 90, 120, 144, 165, 185);
    // On the verified controllers 7 means 240 Hz or is unassigned. Mode 0 with the
    // lock enabled resolves through the OEM override, auto limit, then panel maximum.
    private static final Selection LOCK_AUTO = new Selection("0", "1");
    static final Selection AUTO = new Selection("0", null);

    record Selection(String mode, String lock) {
        boolean locked() { return "1".equals(lock); }
        boolean valid() { return validValue(MODE, mode) && validValue(LOCK, lock); }
        int hz() { return mode == null || !valid() ? -1 : HZ.get(Integer.parseInt(mode)); }
        String label() { return hz() < 0 ? "系统默认" : hz() == 0 ? "智能切换" : hz() + " Hz"; }
    }

    static boolean validValue(String key, String value) {
        if (MODE.equals(key)) return value == null || value.matches("[0-6]");
        return LOCK.equals(key) && (value == null || value.equals("0") || value.equals("1"));
    }

    static RefreshRateState unavailable(String reason) {
        return new RefreshRateState(null, new Selection(null, null), 0, 0, List.of(), false, reason);
    }

    static boolean matches(float actual, int target) {
        return Float.isFinite(actual) && Math.abs(actual - target) < 0.2f;
    }

    record LockPolicy(int autoLimit, int modeSix) {
        // Unknown maximum must never be treated as the OEM's zero (panel maximum).
        static final LockPolicy UNKNOWN = new LockPolicy(-1, -1);

        static LockPolicy parse(int limit, String overrides) {
            if (limit < 0 || limit > 999) return UNKNOWN;
            int six = 185;
            if (overrides != null && !overrides.trim().isEmpty()) {
                java.util.Set<Integer> seen = new java.util.HashSet<>();
                for (String pair : overrides.split(",", -1)) {
                    String[] fields = pair.split(":", -1);
                    if (fields.length != 2 || !fields[0].trim().matches("[0-9]{1,3}")
                            || !fields[1].trim().matches("[1-9][0-9]{1,2}")) return UNKNOWN;
                    int code = Integer.parseInt(fields[0].trim());
                    int hz = Integer.parseInt(fields[1].trim());
                    if (!seen.add(code)) return UNKNOWN;
                    if (code == 0) limit = hz;
                    if (code == 6) six = hz;
                }
            }
            return new LockPolicy(limit, six);
        }
    }

    static RefreshRateState inspect(String table, Selection value, int width, int height, float[] supported) {
        return inspect(table, value, width, height, supported, LockPolicy.UNKNOWN);
    }

    static RefreshRateState inspect(String table, Selection value, int width, int height,
                                    float[] supported, LockPolicy policy) {
        if (!value.valid()) return unavailable("无法识别原厂刷新率档位或锁定值，已保留系统设置");
        if (width <= 0 || height <= 0 || supported.length == 0)
            return unavailable("无法读取内屏当前分辨率的显示模式");
        if (table == null) {
            // Older controllers have a lock but no published list. Never create a key
            // on evidence of a generic high-refresh Android display alone.
            if (value.lock() == null || supported.length < 2)
                return unavailable("系统未提供可核验的刷新率档位和锁定开关");
            if (value.hz() >= 165 || value.hz() > 0 && !contains(supported, value.hz())
                    || value.hz() <= 0 && hasHigher(supported, 165))
                return unavailable("缺少可核验的原厂档位表，无法锁定此档位");
            return new RefreshRateState(table, value, width, height, List.of(), true,
                    "系统未提供档位表，仅可操作原厂锁定开关");
        }
        String[] parts = table.split(",", -1);
        if (parts.length < 2 || parts.length > 9 || !"auto".equals(parts[0]))
            return unavailable("无法识别红魔刷新率档位表");
        List<Integer> choices = new ArrayList<>();
        int last = 0;
        String issue = "";
        for (int i = 1; i < parts.length; i++) {
            if (!parts[i].matches("[1-9][0-9]{1,2}")) return unavailable("原厂刷新率档位格式异常");
            int hz = Integer.parseInt(parts[i]);
            if (hz <= last) return unavailable("原厂刷新率档位重复或顺序异常");
            last = hz;
            if (!contains(supported, hz)) continue;
            if (hz == 185 && policy.modeSix() != 185) {
                issue = "无法核验原厂 185 Hz 锁定映射";
            } else if (hz == 200) {
                if (i == parts.length - 1 && !hasHigher(supported, 200)
                        && (policy.autoLimit() == 0 || policy.autoLimit() == 200)) {
                    choices.add(hz);
                } else {
                    issue = "未确认原厂最高档锁定为 200 Hz";
                }
            } else if (HZ.contains(hz)) choices.add(hz);
        }
        if (choices.isEmpty()) return unavailable(issue.isEmpty() ? "原厂档位和内屏显示模式不匹配" : issue);
        return new RefreshRateState(table, value, width, height, List.copyOf(choices), false, issue);
    }

    static boolean hasHigher(float[] supported, int hz) {
        for (float rate : supported)
            if (!Float.isFinite(rate) || rate <= 0 || rate > hz && !matches(rate, hz)) return true;
        return false;
    }

    private static boolean contains(float[] supported, int hz) {
        for (float rate : supported) if (matches(rate, hz)) return true;
        return false;
    }

    boolean available() { return legacy || !choices.isEmpty(); }

    Selection lockAt(int hz) {
        if (!choices.contains(hz)) throw new IllegalArgumentException("Unsupported refresh rate");
        return hz == 200 ? LOCK_AUTO : new Selection(String.valueOf(HZ.indexOf(hz)), "1");
    }

    int targetHz(Selection value) {
        return LOCK_AUTO.equals(value) && choices.contains(200) ? 200 : value.hz();
    }

    String label() {
        return targetHz(selection) == 200 ? "200 Hz" : selection.label();
    }

    Selection toggle(boolean locked) {
        if (!locked && targetHz(selection) == 200) return AUTO;
        return new Selection(selection.mode(), locked ? "1" : "0");
    }

    boolean allows(Selection next) {
        if (!available() || next == null || !next.valid()) return false;
        if (next.equals(toggle(false))) return true;
        if (legacy) return next.equals(toggle(true));
        return AUTO.equals(next) || (next.locked() && choices.contains(targetHz(next)));
    }

    boolean highAutoUnverified() {
        if (legacy || table == null || choices.contains(200)) return false;
        return Integer.parseInt(table.substring(table.lastIndexOf(',') + 1)) > 165;
    }

    boolean canRestore(Selection original) {
        return available() && !legacy && original.valid()
                && (original.hz() <= 0 || choices.contains(original.hz()));
    }

    RefreshRateState withSelection(Selection newValue) {
        return new RefreshRateState(table, newValue, width, height, choices, legacy, issue);
    }
}
