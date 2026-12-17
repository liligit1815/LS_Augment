package ls.augment.com;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import ls.augment.com.RefreshRateState.LockPolicy;

/** One-shot phone-side policy reader. No settings, properties or display requests are changed here. */
public final class RefreshRatePolicyProbe {
    private static final String PREFIX = "DUO_RR_V1 ";
    private RefreshRatePolicyProbe() {}

    // Both verified boot frameworks mark these two public Feature methods as non-SDK.
    // Use the same private app_process transport as BootEvidenceCapture, never the UI VM.
    public static void main(String[] args) {
        if (android.os.Process.myUid() != 0 || args.length != 1) return;
        try {
            LockPolicy result = policy(Class.forName("com.zte.feature.Feature"), args[0]);
            if (!LockPolicy.UNKNOWN.equals(result))
                System.out.println(PREFIX + result.autoLimit() + " " + result.modeSix());
        } catch (ClassNotFoundException | RuntimeException | LinkageError ignored) {
            // An empty reply cannot grant an extended mode.
        }
    }

    static LockPolicy decode(String output) {
        LockPolicy result = null;
        for (String line : output.split("\\r?\\n")) {
            if (!line.startsWith(PREFIX)) continue;
            if (result != null) return LockPolicy.UNKNOWN;
            String[] values = line.substring(PREFIX.length()).split(" ", -1);
            if (values.length != 2 || !values[0].matches("0|[1-9][0-9]{1,2}")
                    || !values[1].matches("[1-9][0-9]{1,2}")) return LockPolicy.UNKNOWN;
            result = new LockPolicy(Integer.parseInt(values[0]), Integer.parseInt(values[1]));
        }
        return result != null ? result : LockPolicy.UNKNOWN;
    }

    static LockPolicy policy(Class<?> feature, String property) {
        try {
            Method limit = feature.getMethod("getInt", String.class, int.class);
            Method map = feature.getMethod("get", String.class, String.class);
            if (!Modifier.isStatic(limit.getModifiers()) || limit.getReturnType() != int.class
                    || !Modifier.isStatic(map.getModifiers()) || map.getReturnType() != String.class)
                return LockPolicy.UNKNOWN;
            int auto = (int)limit.invoke(null, "ZTE_FEATURE_LOCKREFRESHRATE_AUTOMODE", 0);
            String overrides = (String)map.invoke(null, "RR_NON_SMART_MODE_LOCKED_VALUE",
                    property.isEmpty() ? null : property);
            return LockPolicy.parse(auto, overrides);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError missing) {
            return LockPolicy.UNKNOWN;
        }
    }
}
