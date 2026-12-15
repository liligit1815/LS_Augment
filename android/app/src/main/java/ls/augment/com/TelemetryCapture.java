package ls.augment.com;

import android.os.Bundle;
import android.os.SystemClock;
import java.util.LinkedHashMap;
import java.util.Map;
import org.json.JSONException;
import org.json.JSONObject;

/** Provider-process state. Full hook inventories only live inside an explicit export window. */
final class TelemetryCapture {
    private static long epoch = Math.max(1, System.nanoTime());
    private static final long WINDOW_MS = 8000;
    private static final int MAX_HOSTS = 64, MAX_CHARS = 2 * 1024 * 1024;
    private static long nextToken;
    private static Window active;
    private static JSONObject system;
    private static String systemSession = "";
    private static long systemSeen;
    private static int competitiveRoutes=-1,competitiveBuild;
    private static long competitiveWall,competitiveElapsed;
    // The system process samples its installed route capability during an existing configuration call.
    static synchronized void competitiveObservation(int uid,int pid,String session,Bundle capability){
        if(uid!=1000||system==null||system.optInt("pid")!=pid||systemSession.isEmpty()||!systemSession.equals(session))return;
        int routes=capability.getInt("competitiveRoutes",-1),build=capability.getInt("competitiveBuild",0);
        if(routes<0||build<=0)return;
        competitiveRoutes=routes;competitiveBuild=build;
        competitiveWall=System.currentTimeMillis();competitiveElapsed=SystemClock.elapsedRealtime();
    }
    static synchronized String competitiveValue(){
        return competitiveRoutes<0||system==null?"":competitiveBuild+";routes="+competitiveRoutes+";pid="+system.optInt("pid")+";at="+competitiveWall;
    }
    static synchronized Bundle competitiveReceipt(){
        if(competitiveRoutes<0||system==null)return null;
        int pid=system.optInt("pid");
        Bundle observation=new Bundle();
        observation.putString("value",competitiveValue());
        observation.putString("process","system_server");observation.putString("moduleVersion",system.optString("moduleVersion"));
        observation.putInt("pid",pid);observation.putLong("observedAt",competitiveWall);observation.putLong("observedElapsed",competitiveElapsed);
        return observation;
    }

    static final class Window {
        final long token = ++nextToken, deadline = SystemClock.elapsedRealtime() + WINDOW_MS;
        final Map<String,String> snapshots = new LinkedHashMap<>();
        int chars;
    }
    static synchronized long epoch() { return epoch; }

    static synchronized void decorate(Bundle reply, int uid, int pid, String session) {
        reply.putLong("telemetryEpoch", epoch);
        if (active != null && SystemClock.elapsedRealtime() < active.deadline)
            reply.putLong("telemetryCapture", active.token);
        // This is an actual call from the previously registered system process and module session.
        if (uid == 1000 && system != null && system.optInt("pid") == pid
                && !systemSession.isEmpty() && systemSession.equals(session))
            systemSeen = System.currentTimeMillis();
    }
    static synchronized void record(JSONObject snapshot, String session, long token) throws JSONException {
        int pid = snapshot.getInt("pid");
        String name = snapshot.optString("process");
        if (snapshot.optInt("sourceUid") == 1000 && ("system".equals(name) || "system_server".equals(name))) {
            JSONObject receipt = new JSONObject();
            for (String key : new String[]{"pid","process","package","moduleVersion","sourceUid","moduleLoaded",
                    "moduleLoadedElapsed","receivedBoot","receivedAt"}) {
                if (snapshot.has(key)) receipt.put(key,snapshot.get(key));
            }
            if (receipt.optString("moduleVersion").length() <= 100 && receipt.optString("package").length() <= 180) {
                if(system==null||system.optInt("pid")!=pid||!systemSession.equals(session))competitiveRoutes=-1;
                system = receipt;
                systemSession = session.length() <= 64 ? session : "";
                systemSeen = snapshot.optLong("receivedAt");
            }
        }
        Window w = active;
        if (w == null || SystemClock.elapsedRealtime() >= w.deadline || !snapshot.has("hooks")
                || !(token == w.token || session.isEmpty() && token == 0)) return;
        String key = "pid_" + pid;
        if (w.snapshots.containsKey(key) || w.snapshots.size() >= MAX_HOSTS) return;
        String text = snapshot.toString();
        if (text.length() <= MAX_CHARS - w.chars) {
            w.snapshots.put(key, text);
            w.chars += text.length();
        }
    }
    static synchronized String systemReceipt(String pid) throws JSONException {
        if (system == null || !pid.equals(system.optString("pid"))) return "";
        return system.put("receivedAt",systemSeen).toString();
    }
    // Concurrent exporters share a window. Waiting releases the monitor for Binder callers.
    static synchronized Window begin() {
        if (active == null || active.deadline <= SystemClock.elapsedRealtime()) active = new Window();
        return active;
    }
    static Map<String,String> collect(Runnable notifyHosts) {
        Window window = begin();
        // Publish the token before notifying. A host can answer immediately on another thread.
        notifyHosts.run();
        return finish(window);
    }
    static synchronized Map<String,String> finish(Window w) {
        while (active == w) {
            long left = w.deadline - SystemClock.elapsedRealtime();
            if (left <= 0) break;
            try { TelemetryCapture.class.wait(left); }
            catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); break; }
        }
        if (active == w) { active = null; TelemetryCapture.class.notifyAll(); }
        return new LinkedHashMap<>(w.snapshots);
    }
    static synchronized void clear() {
        if (active != null) active.snapshots.clear();
        active = null; competitiveRoutes=-1; system = null; systemSession = ""; systemSeen = 0;
        epoch++; TelemetryCapture.class.notifyAll();
    }
    private TelemetryCapture() {}
}
