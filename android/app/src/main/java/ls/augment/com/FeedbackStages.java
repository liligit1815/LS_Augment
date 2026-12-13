package ls.augment.com;

import android.os.Process;
import android.os.SystemClock;
import java.util.ArrayDeque;

/** Process-local window for fixed application stages and rapid-fire recovery steps. */
final class FeedbackStages {
    private record Entry(String phase, long wall, long elapsed) {}
    private static final ArrayDeque<Entry> recent = new ArrayDeque<>(32);

    static void recordRapid(String code) {
        if (code == null) return;
        switch (code) {
            case "rapid_action_click", "rapid_fuse_session_only", "rapid_fuse_diagnostic_only",
                    "rapid_fuse_dialog", "rapid_fuse_cancel", "rapid_fuse_confirm",
                    "rapid_fuse_save_failed", "rapid_fuse_save_ok", "rapid_fuse_reset_failed",
                    "rapid_fuse_reset_ok", "rapid_fuse_retest", "rapid_fuse_retest_deferred",
                    "rapid_preflight_fused", "rapid_preflight_save_failed" -> record(code);
        }
    }

    // AppCrashDiagnostics.stage validates application stage names before recording.
    static synchronized void record(String phase) {
        Entry last = recent.peekLast();
        if (last != null && last.phase.equals(phase)) return;
        if (recent.size() == 32) recent.removeFirst();
        recent.addLast(new Entry(phase, System.currentTimeMillis(),
                SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime()));
    }

    static synchronized String since(long cutoff) {
        StringBuilder log = new StringBuilder();
        for (Entry entry : recent) {
            if (entry.wall > cutoff) log.append(entry.elapsed).append(" ms  ").append(entry.phase).append('\n');
        }
        return log.toString();
    }

    static synchronized void clear() { recent.clear(); }
}
