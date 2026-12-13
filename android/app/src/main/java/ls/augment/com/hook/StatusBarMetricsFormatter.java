package ls.augment.com.hook;

import java.util.Locale;

/** Unit normalization and compact status-bar text formatting. */
public final class StatusBarMetricsFormatter {
    private StatusBarMetricsFormatter() { }

    /** Align to the next wall-clock boundary, skipping elapsed ticks after slow I/O. */
    static long nextDelay(long nowMillis, int seconds) {
        long interval = seconds >= 1 && seconds <= 5 ? seconds * 1000L : 1000L;
        return interval - Math.floorMod(nowMillis, interval);
    }

    /** Only decorate an available value. Prefixes are independent of the unit setting. */
    public static String withUnit(String kind, String number, boolean hideUnits) {
        if (hideUnits || "—".equals(number)) return number;
        return number + switch (kind) {
            case "cpu", "gpu", "battery_temp" -> "°C";
            case "current" -> "mA";
            case "power" -> "W";
            default -> "";
        };
    }

    /** Fixed decimal precision shared by telemetry and the editor preview. */
    public static String number(double value, int decimals) {
        if (!Double.isFinite(value)) return "—";
        int safeDecimals = Math.max(0, Math.min(3, decimals));
        // Avoid showing a negative zero when a small discharging current rounds to zero.
        if (Math.abs(value) < 0.5d / Math.pow(10, safeDecimals)) value = 0d;
        return String.format(Locale.ROOT, "%." + safeDecimals + "f", value);
    }

    static String rate(long bytesPerSecond) {
        long safe = Math.max(0L, bytesPerSecond);
        if (safe < 1024L) return safe + " B/s";
        double kib = safe / 1024.0d;
        if (kib < 1024.0d) return String.format(Locale.ROOT, "%.1f K/s", kib);
        return String.format(Locale.ROOT, "%.1f M/s", kib / 1024.0d);
    }

    static double temperatureCelsius(long raw) {
        long absolute = Math.abs(raw);
        if (absolute >= 10000L) return raw / 1000.0d;
        if (absolute >= 1000L) return raw / 100.0d;
        if (absolute >= 200L) return raw / 10.0d;
        return raw;
    }

    static double currentMilliAmp(long raw) {
        return Math.abs(raw) >= 10000L ? raw / 1000.0d : raw;
    }

    static double voltageVolt(long raw) {
        long absolute = Math.abs(raw);
        if (absolute >= 100000L) return raw / 1_000_000.0d;
        if (absolute >= 1000L) return raw / 1000.0d;
        return raw;
    }

    static double powerWatt(long currentRaw, long voltageRaw) {
        return Math.abs(currentMilliAmp(currentRaw) * voltageVolt(voltageRaw) / 1000.0d);
    }
}
