package ls.augment.com;

import android.os.Process;
import android.os.SystemClock;
import java.util.ArrayDeque;

/** Only the fixed phase names accepted by AppCrashDiagnostics enter this process-local window. */
final class FeedbackStages {
    private record Entry(String phase, long wall, long elapsed) {}
    private static final ArrayDeque<Entry> recent = new ArrayDeque<>(32);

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
