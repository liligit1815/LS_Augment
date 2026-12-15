package ls.augment.com;

import android.os.Bundle;
import android.os.SystemClock;
import java.util.LinkedHashMap;
import java.util.Map;

/** Timestamped observations expire with the provider. Values and their evidence move together. */
final class LiveDiagnosticValues {
    private static final String HOME = "ls_augment_atomic_home_readiness_";
    private static final int MAX_DISPLAYS = 16;
    private static final long REFRESH_MS = 15000, REQUEST_MS = 8000;
    private static final LinkedHashMap<String,Entry> entries = new LinkedHashMap<>();
    private static volatile Runnable notifier;
    static void setNotifier(Runnable value) { notifier = value; }
    private static final class Entry {
        final String value, evidence;
        final long received = SystemClock.elapsedRealtime();
        Entry(String value, String evidence) { this.value=value; this.evidence=evidence; }
    }
    private static final class Request {
        long token, deadline;
        boolean request(String key) {
            long now = SystemClock.elapsedRealtime();
            Entry e = entries.get(key);
            if ((e == null || now - e.received >= REFRESH_MS) && now >= deadline) {
                token++; deadline=now+REQUEST_MS;
                return true;
            }
            return false;
        }
    }
    private static final Request lift = new Request(), gesture = new Request(), competitive = new Request();
    static boolean owns(String key) {
        return CompetitiveKeyOptions.READY.equals(key) || LiftArcOptions.STATUS.equals(key) || AtomicWorkbenchConfig.READY.equals(key) || homeKey(key);
    }
    private static boolean homeKey(String key) {
        if (key==null || !key.startsWith(HOME)) return false;
        int start=HOME.length();
        if(key.length()<=start || key.length()>start+10 || key.charAt(start)=='0')return false;
        for(int i=start;i<key.length();i++)if(key.charAt(i)<'0'||key.charAt(i)>'9')return false;
        return true;
    }
    static synchronized void put(String key,String value,String evidence) {
        long now=SystemClock.elapsedRealtime();
        entries.entrySet().removeIf(e->e.getKey().startsWith(HOME) && now-e.getValue().received>15000);
        entries.remove(key);
        if (key.startsWith(HOME)) {
            int displays=0; String oldest=null;
            for (String k:entries.keySet()) if (k.startsWith(HOME)) { if (oldest==null) oldest=k; displays++; }
            if (displays >= MAX_DISPLAYS) entries.remove(oldest);
        }
        entries.put(key,new Entry(value,evidence));
    }
    static String read(String key) {
        boolean requested = false;
        String value;
        synchronized (LiveDiagnosticValues.class) {
            if (LiftArcOptions.STATUS.equals(key)) requested = lift.request(key);
            if (AtomicWorkbenchConfig.READY.equals(key)) requested = gesture.request(key);
            if (CompetitiveKeyOptions.READY.equals(key)) requested = competitive.request(key);
            Entry entry=entries.get(key);
            if (entry!=null && key.startsWith(HOME) && SystemClock.elapsedRealtime()-entry.received>15000) {
                entries.remove(key);
                return "";
            }
            value=entry==null?"":entry.value;
        }
        Runnable signal = notifier;
        if (requested && signal != null) signal.run();
        return value;
    }
    static synchronized String evidence(String key) {
        Entry entry=entries.get(key); return entry==null?"{}":entry.evidence;
    }
    static synchronized void decorate(Bundle reply) {
        long now=SystemClock.elapsedRealtime();
        if(now<lift.deadline)reply.putLong("liftObservation",lift.token);
        if(now<gesture.deadline)reply.putLong("gestureObservation",gesture.token);
    }
    static synchronized void requestForExport() {
        lift.request(LiftArcOptions.STATUS); gesture.request(AtomicWorkbenchConfig.READY);
    }
    static synchronized void copyTo(Map<String,Object> values) {
        for(Map.Entry<String,Entry> e:entries.entrySet())values.put(e.getKey(),e.getValue().value);
    }
    static synchronized void clear() { entries.clear(); lift.deadline=gesture.deadline=competitive.deadline=0; }
    private LiveDiagnosticValues() {}
}
