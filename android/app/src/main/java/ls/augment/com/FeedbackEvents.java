package ls.augment.com;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/** The automatic feedback channel accepts state transitions, never free-form hook traces. */
public final class FeedbackEvents {
    public static final String FEATURE = "FEEDBACK";
    static final String FILE = "detail-FEEDBACK.log";
    static final int MAX_BYTES = 64 * 1024;
    static final long HISTORY_MS = 60 * 60 * 1000L;
    private static final Map<String, Set<String>> EVENTS = Map.of(
            "METRICS", Set.of("temperature_celsius", "temperature_units_hidden",
                    "temperature_unavailable", "temperature_recovered", "thermal_read_failed",
                    "metrics_read_failed", "thermal_read_slow", "metrics_read_slow", "metrics_ui_delayed"),
            "CLOCK", Set.of("wake_refreshed", "wake_deferred", "visible_refresh", "native_fallback",
                    "source_hidden", "source_empty", "source_alpha_low", "split_hidden",
                    "split_alpha_low", "split_alpha_restored", "text_transparent", "text_unmeasured",
                    "text_clipped", "draw_pending", "wake_unconfirmed", "wake_repaired", "unlock_alpha_restored"),
            "DIABLO", Set.of("entry_setBiabloModeEnable", "entry_C0", "entry_p0", "entry_j0", "entry_k0",
                    "callback_ran", "callback_unverified", "callback_failed", "confirmation_disabled",
                    "confirmation_not_ready", "confirmation_route_missing", "confirmation_resources_missing"),
            "ISLAND", Set.of("session_submitted", "media_data_submitted", "media_source_missing",
                    "media_source_rejected", "media_send_failed", "cards_unavailable"),
            "LYRICS", Set.of("panel_fullscreen", "panel_ordinary", "panel_vertical",
                    "panel_header_missing", "panel_seek_missing", "panel_space_insufficient",
                    "panel_layout_missing", "bind_failed"),
            "AI", Set.of("template_unsupported", "template_native", "crop_unavailable",
                    "crop_write_failed", "scan_native", "scan_queued", "scan_rejected",
                    "scan_busy", "scan_started", "match", "no_match", "missing_frame",
                    "wrong_frame", "reject_foreground", "reject_empty", "reject_consumer",
                    "delivered", "policy_queued", "policy_rejected", "policy_native",
                    "touch_dispatched", "touch_failed", "template_enabled", "template_disabled"));
    private static final Map<String, Long> last = new HashMap<>();

    private static boolean known(String area, String code) {
        Set<String> codes = area == null ? null : EVENTS.get(area);
        return codes != null && code != null && codes.contains(code);
    }

    /** Bound hot-path work by the fixed vocabulary. A noisy stage cannot suppress a different one. */
    public static synchronized String sample(String area, String code, long elapsed, long wall) {
        if (!known(area, code)) return null;
        long interval = switch (code) {
            case "scan_queued", "scan_started", "no_match", "template_native" -> 60_000L;
            default -> "CLOCK".equals(area) ? 500L : 5_000L;
        };
        Long previous = last.get(code);
        if (previous != null && elapsed >= previous && elapsed - previous < interval) return null;
        last.put(code, elapsed);
        return wall + " " + area + " " + code;
    }

    /** Revalidate on receipt and again on export. No arbitrary text from a host is forwarded. */
    static boolean valid(String value, long cutoff, long now) {
        if (value == null || value.length() > 80) return false;
        String[] fields = value.split(" ", -1);
        if (fields.length != 3 || !known(fields[1], fields[2])) return false;
        try {
            long at = Long.parseLong(fields[0]);
            return at > cutoff && at <= now && at > now - HISTORY_MS
                    && Long.toString(at).equals(fields[0]);
        } catch (NumberFormatException invalid) { return false; }
    }

    private FeedbackEvents() {}
}
