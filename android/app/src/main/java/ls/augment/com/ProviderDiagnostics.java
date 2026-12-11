package ls.augment.com;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.os.Bundle;
import android.os.Process;
import java.util.Map;

/** Atomic quota check and in-memory publication; existing diagnostic readers keep their keys. */
final class ProviderDiagnostics {
    enum Result { ACCEPTED, INVALID, THROTTLED, FULL }
    private static final Object LOCK = new Object();
    private static final DiagnosticWritePolicy POLICY = new DiagnosticWritePolicy();
    private ProviderDiagnostics() { }

    static Bundle reply(Result recorded) {
        Bundle result = new Bundle();
        result.putBoolean("ok", recorded == Result.ACCEPTED);
        result.putString("reason", recorded.name().toLowerCase(java.util.Locale.ROOT));
        result.putBoolean("retryable", recorded == Result.THROTTLED || recorded == Result.FULL);
        if (recorded == Result.THROTTLED) result.putLong("retryAfterMs", DiagnosticWritePolicy.WINDOW_MS);
        return result;
    }

    static Result record(Context context, int callerUid, String key, String value) {
        return record(context, callerUid, -1, key, value, null);
    }
    static Result recordLocal(Context context,String key,String value) {
        Bundle evidence=new Bundle();evidence.putString("moduleVersion",BuildConfig.VERSION_NAME);
        evidence.putString("process",android.app.Application.getProcessName());
        evidence.putLong("observedAt",System.currentTimeMillis());evidence.putLong("observedElapsed",SystemClock.elapsedRealtime());
        return record(context,Process.myUid(),Process.myPid(),key,value,evidence);
    }
    static Result record(Context context, int callerUid, int callerPid, String key, String value, Bundle extras) {
        synchronized(LogHistory.LOCK){return recordLocked(context,callerUid,callerPid,key,value,extras);}
    }
    private static Result recordLocked(Context context,int callerUid,int callerPid,String key,String value,Bundle extras){
        if(extras!=null&&LogHistory.old(context,extras.getLong("observedAt",0)))return Result.ACCEPTED;
        if (!DiagnosticWritePolicy.validKey(key)
                || ConfigSchema.contains(key) || key.startsWith("ls_augment_tgk_fuse_")) return Result.INVALID;
        // Bound expensive normalization, preference snapshots and disk requests at the boundary.
        if (!POLICY.allowRequest(callerUid, SystemClock.elapsedRealtime())) return Result.THROTTLED;
        String normalized = DiagnosticWritePolicy.normalize(key, value);
        if (LiveDiagnosticValues.owns(key)) {
            if ((key.startsWith("ls_augment_atomic_") || CompetitiveKeyOptions.READY.equals(key)) && callerUid != Process.SYSTEM_UID) return Result.INVALID;
            return DiagnosticEvidenceStore.record(context,callerUid,callerPid,key,normalized,extras)?Result.ACCEPTED:Result.INVALID;
        }
        if (RuntimeEnvironment.LIFECYCLE.equals(key)) {
            if (callerUid != 1000) return Result.INVALID;
            RuntimeEnvironment.record(context, callerUid, normalized);
        }
        synchronized (LOCK) {
            SharedPreferences prefs = context.getSharedPreferences(AppConfig.DIAGNOSTICS, 0);
            Map<String, ?> stored = prefs.getAll();
            if (!DiagnosticWritePolicy.fits(stored, key, normalized)) return Result.FULL;
            DiagnosticEvidenceStore.record(context,callerUid,callerPid,key,normalized,extras);
            if (normalized.equals(stored.get(key))) return Result.ACCEPTED;
            prefs.edit().putString(key, normalized).apply();
            // Latest-value metrics stay out of the event log. Only error transitions
            // need a durable timestamp; successful recovery must not erase history.
            if (key.endsWith("_error") && !(key.equals("ls_augment_systemui_last_error")
                    && normalized.startsWith("grid_layout:"))) {
                if (!normalized.isEmpty()) AuditLog.write(context, "DIAGNOSTIC_ERROR", key + "=" + normalized);
                else if (stored.get(key) instanceof String && !((String) stored.get(key)).isEmpty())
                    AuditLog.write(context, "DIAGNOSTIC_RECOVERED", key);
            }
            return Result.ACCEPTED;
        }
    }
}
