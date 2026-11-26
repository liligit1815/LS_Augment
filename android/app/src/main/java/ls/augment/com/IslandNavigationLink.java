package ls.augment.com;

import android.content.Context;
import android.os.Bundle;

/** Leases Amap's existing route feed to one eligible navigation notification on this display. */
public final class IslandNavigationLink implements AutoCloseable {
    private AtomicWorkbenchAmapLinkClient client;
    private String key;
    private long session, retryAt;

    public Bundle read(Context context, String sourceKey, long sourceSession, long now) {
        if (!sourceKey.equals(key) || session != sourceSession) {
            close();
            key = sourceKey;
            session = sourceSession;
        }
        if (client == null || client.isClosed() && now >= retryAt) {
            client = new AtomicWorkbenchAmapLinkClient(context, now);
            client.routeState(1, false);
            retryAt = now + 60000;
        }
        if (client.isClosed()) return null;
        client.touch();
        Bundle active = new Bundle();
        active.putBoolean("owner_user_current", true);
        active.putString("navigation_status", "active");
        Bundle state = client.merge(active);
        return state.containsKey(AtomicWorkbenchAmapData.METRICS) ? state : null;
    }

    public long nextCheck(long now) {
        return client != null && client.isClosed() ? Math.max(now + 1, retryAt)
                : now + AtomicWorkbenchAmapData.CONSUMER_MAX_AGE_MS / 3;
    }

    public void removed(String sourceKey) {
        if (sourceKey.equals(key)) close();
    }

    @Override public void close() {
        if (client != null) client.close();
        client = null;
        key = null;
        session = retryAt = 0;
    }
}
