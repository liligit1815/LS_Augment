package ls.augment.com;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import io.github.libxposed.service.XposedService;

/** App-private preferences are authoritative; the framework owns the boot-time copy. */
final class FrameworkConfigSync {
    private static final Object PUBLICATION = new Object();
    private static final AtomicBoolean QUEUED = new AtomicBoolean();
    private static final AtomicLong REQUESTS = new AtomicLong();
    private static final ScheduledExecutorService WORKER = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "LSA-FrameworkConfig"); t.setDaemon(true); return t;
    });
    private static volatile Context application;
    private static boolean initialized;
    private static volatile Publication published;
    // Guarded by PUBLICATION. RemotePreferences can expose a failed edit in memory.
    private static boolean unconfirmed;
    private static final int TRANSIENT_FAILURE = 2;
    private static final int[] RETRY_SECONDS = {1, 4, 16, 60};
    private FrameworkConfigSync() { }

    private static final class Publication {
        final XposedService service;
        final String snapshot;
        final Map<String, ?> runtime;
        Publication(XposedService service, String snapshot, Map<String, ?> runtime) {
            this.service = service; this.snapshot = snapshot; this.runtime = runtime;
        }
    }

    static boolean isPublished(ConfigSnapshot snapshot) {
        Publication current = published;
        return current != null && current.service == ModuleScopeService.service()
                && current.snapshot.equals(snapshot.serialize());
    }

    static synchronized void initialize(Context context) {
        application = context.getApplicationContext();
        if (initialized) return;
        initialized = true;
        ModuleScopeService.addListener(FrameworkConfigSync::request);
        request();
    }

    static void request() {
        if (application == null) return;
        long generation = REQUESTS.incrementAndGet();
        enqueue(generation, 0);
    }

    private static void enqueue(long generation, int attempt) {
        if (!QUEUED.compareAndSet(false, true)) return;
        WORKER.execute(() -> {
            long current = REQUESTS.get();
            int failures = current == generation ? attempt : 0;
            try {
                RootShell.Result result = publish(application);
                if (result.isSuccess()) LegacySettingsMigration.request(application);
                else if (result.exitCode == TRANSIENT_FAILURE && failures < RETRY_SECONDS.length) {
                    // A newer save/bind supersedes this one-shot retry. Disconnection waits
                    // for the service callback instead of starting a background heartbeat.
                    WORKER.schedule(() -> {
                        if (REQUESTS.get() == current) enqueue(current, failures + 1);
                    }, RETRY_SECONDS[failures], TimeUnit.SECONDS);
                }
            } finally {
                QUEUED.set(false);
                long latest = REQUESTS.get();
                if (latest != current) enqueue(latest, 0);
            }
        });
    }

    /** Worker-only. Reload under the publication lock so delayed saves cannot roll back state. */
    private static RootShell.Result publish(Context context) {
        return publish(context, false);
    }

    /** Called from the reset worker; no UI thread waits and no stale remote keys survive. */
    static RootShell.Result publishForReset(Context context, boolean replaceRemote) {
        return publish(context.getApplicationContext(), replaceRemote);
    }

    private static RootShell.Result publish(Context context, boolean replaceRemote) {
        synchronized (PUBLICATION) {
            XposedService service = ModuleScopeService.service();
            if (service == null) return new RootShell.Result(1, "等待 LSPosed 框架连接", false);
            try {
                if ((service.getFrameworkProperties() & XposedService.PROP_CAP_REMOTE) == 0)
                    return new RootShell.Result(1, "当前框架不支持启动配置同步", false);
                ConfigSnapshot snapshot = new AppConfig(context).configSnapshot();
                Map<String, ?> runtime = RuntimeStateStore.values(context);
                String serialized = snapshot.serialize();
                Publication previous = published;
                boolean known = previous != null && service == previous.service && !unconfirmed && !replaceRemote;
                if (known && serialized.equals(previous.snapshot) && runtime.equals(previous.runtime))
                    return new RootShell.Result(0, "框架配置已同步", false);
                SharedPreferences remote = service.getRemotePreferences(RemoteConfig.GROUP);
                // A restart/rebind may find an already current boot copy. Normal edits use
                // the last confirmed publication and never rewrite the unchanged section.
                Map<String, ?> stored = null;
                if (!known && !unconfirmed && !replaceRemote) {
                    try { stored = remote.getAll(); } catch (UnsupportedOperationException ignored) { }
                }
                boolean configChanged = known ? !serialized.equals(previous.snapshot)
                        : stored == null || !serialized.equals(stored.get(RemoteConfig.SNAPSHOT));
                boolean runtimeChanged = known ? !runtime.equals(previous.runtime)
                        : stored == null || !stored.entrySet().containsAll(runtime.entrySet());
                if (configChanged || runtimeChanged) {
                    SharedPreferences.Editor edit = remote.edit();
                    if (replaceRemote) edit.clear();
                    if (configChanged) edit.putString(RemoteConfig.SNAPSHOT, serialized);
                    if (runtimeChanged) edit.putString(RemoteConfig.HIDDEN, (String) runtime.get(RemoteConfig.HIDDEN))
                            .putString(RemoteConfig.TILE, (String) runtime.get(RemoteConfig.TILE))
                            .putLong(RemoteConfig.RUNTIME_REVISION, (Long) runtime.get(RemoteConfig.RUNTIME_REVISION));
                    unconfirmed = true;
                    published = null;
                    if (!edit.commit()) return new RootShell.Result(TRANSIENT_FAILURE, "框架配置同步失败", false);
                    unconfirmed = false;
                }
                published = new Publication(service, serialized, runtime);
                return new RootShell.Result(0, "框架配置已同步", false);
            } catch (RuntimeException unavailable) {
                return new RootShell.Result(TRANSIENT_FAILURE, "框架暂不可用，已保留本地配置", false);
            }
        }
    }
}
