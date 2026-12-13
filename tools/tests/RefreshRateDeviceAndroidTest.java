package ls.augment.com;

import android.content.Context;
import android.content.ContextWrapper;
import android.view.Display;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDisplayManager;
import org.robolectric.shadows.ShadowProcess;

import static org.junit.Assert.*;

/** Exercises the real DisplayManager path. Only the phone shell is replaced. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, manifest = Config.NONE)
public class RefreshRateDeviceAndroidTest {
    private Context context;
    private Display.Mode current;
    private static final String HEADER = "0\n0\nService ZteScreenRefreshRate: found\n";

    @Before public void setUp() {
        ShadowProcess.setUid(10234);
        context = new ContextWrapper(RuntimeEnvironment.getApplication());
        current = RefreshRateDevice.display(context).getMode();
        RootShell.result = HEADER + "all_refresh_rate=auto,60,90,120,144,165\nrefresh_rate_mode=1\n";
        RootShell.calls = 0;
        RootShell.reliable = true;
    }

    private Display.Mode mode(int offset, float hz) {
        return new Display.Mode(current.getModeId() + offset, current.getPhysicalWidth(),
                current.getPhysicalHeight(), hz);
    }

    @Test public void activeResolutionFiltersTheAdvertisedList() {
        Display.Mode other = new Display.Mode(current.getModeId() + 9,
                current.getPhysicalWidth() + 10, current.getPhysicalHeight(), 165);
        ShadowDisplayManager.setSupportedModes(Display.DEFAULT_DISPLAY, mode(0, 60), other,
                mode(3, 120), mode(2, 119.99f));
        RefreshRateState stock = RefreshRateDevice.read(context);
        assertEquals(List.of(60, 120), stock.choices());
        assertFalse(stock.allows(new RefreshRateState.Selection("5", "1")));
        ShadowDisplayManager.setSupportedModes(Display.DEFAULT_DISPLAY, mode(0, 60),
                mode(7, 165.11f), mode(2, 120));
        RefreshRateState patched = RefreshRateDevice.read(context);
        assertEquals(List.of(60, 120, 165), patched.choices());
        assertEquals("5", patched.lockAt(165).mode());
        assertFalse(stock.equals(patched));
    }

    @Test public void externalDisplayCannotUnlockAnInternalMode() {
        ShadowDisplayManager.setSupportedModes(Display.DEFAULT_DISPLAY, mode(0, 60), mode(1, 144));
        int external = ShadowDisplayManager.addDisplay("w720dp-h1280dp");
        try {
            ShadowDisplayManager.setSupportedModes(external, mode(0, 60), mode(7, 165));
            assertEquals(List.of(60,144), RefreshRateDevice.read(context).choices());
        } finally {
            ShadowDisplayManager.removeDisplay(external);
        }
    }

    @Test public void legacyLockOnlyOnRecognisedService() {
        ShadowDisplayManager.setSupportedModes(Display.DEFAULT_DISPLAY, mode(0, 60), mode(1, 120));
        RootShell.result = HEADER + "refresh_rate_mode=3\nlock_refresh_rate=0\n";
        RefreshRateState old = RefreshRateDevice.read(context);
        assertTrue(old.legacy());
        assertTrue(old.allows(old.toggle(true)));
        assertTrue(old.choices().isEmpty());
        RootShell.result = RootShell.result.replace(": found", ": not found");
        assertFalse(RefreshRateDevice.read(context).available());
    }

    @Test public void secondaryUserCannotProbeOwnerSettings() {
        ShadowProcess.setUid(1010234);
        assertFalse(RefreshRateDevice.read(context).available());
        assertEquals(0, RootShell.calls);
    }

    @Test public void missingOrDeniedDisplayServiceIsReadOnly() {
        for (boolean deny : new boolean[]{false,true}) {
            Context wrapped = new ContextWrapper(context) {
                @Override public Object getSystemService(String name) {
                    if (!DISPLAY_SERVICE.equals(name)) return super.getSystemService(name);
                    if (deny) throw new SecurityException("display unavailable");
                    return null;
                }
            };
            assertFalse(RefreshRateDevice.read(wrapped).available());
        }
    }

    @Test public void incompleteOrDeniedShellOutputIsReadOnly() {
        RootShell.reliable = false;
        assertFalse(RefreshRateDevice.read(context).available());
        RootShell.reliable = true;
        RootShell.result = "2000\n0\nService ZteScreenRefreshRate: found\nall_refresh_rate=auto,60\n";
        assertFalse(RefreshRateDevice.read(context).available());
    }
}

/** Isolated test port. A settings mutation, an unexpected query or a subprocess fails the test. */
final class RootShell {
    static int calls;
    static String result;
    static boolean reliable;
    static final class Capture {
        String text() { return result; }
        boolean reliable() { return reliable; }
    }
    static final class Result {
        final Capture capture = new Capture();
        boolean isSuccess() { return true; }
    }
    static Result run(String command, String stdin, long timeout, int cap) {
        calls++;
        assertEquals("id -u && am get-current-user && service check ZteScreenRefreshRate && settings --user 0 list system", command);
        assertNull(stdin);
        assertTrue(timeout > 0 && timeout <= 5 && cap <= 256 * 1024);
        return new Result();
    }
}
