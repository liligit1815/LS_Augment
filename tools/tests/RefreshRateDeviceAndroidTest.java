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
        context = new ContextWrapper(RuntimeEnvironment.getApplication()) {
            @Override public android.content.pm.ApplicationInfo getApplicationInfo() {
                android.content.pm.ApplicationInfo info = new android.content.pm.ApplicationInfo(super.getApplicationInfo());
                info.sourceDir = "/data/app/duo/base.apk";
                return info;
            }
        };
        RootShell.policy = "DUO_RR_V1 0 185";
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

    private void highRates() {
        RootShell.result = HEADER + "all_refresh_rate=auto,60,120,144,165,185,200\nrefresh_rate_mode=0\nlock_refresh_rate=1\n";
        ShadowDisplayManager.setSupportedModes(Display.DEFAULT_DISPLAY, mode(0,60),mode(8,200.11f),
                mode(2,185),mode(7,165),mode(3,144),mode(1,120));
    }

    @Test public void nativePolicyAndShuffledPhysicalModesMustAgree() {
        highRates();
        RefreshRateState screen = RefreshRateDevice.read(context);
        assertEquals(List.of(60,120,144,165,185,200),screen.choices());
        assertEquals("6",screen.lockAt(185).mode());
        assertEquals(new RefreshRateState.Selection("0","1"),screen.lockAt(200));
        assertEquals("200 Hz",screen.label());
        assertEquals(2,RootShell.calls);
        assertFalse(screen.allows(new RefreshRateState.Selection("7","1")));
        RootShell.policy = "DUO_RR_V1 144 185";
        assertEquals(List.of(60,120,144,165,185),RefreshRateDevice.read(context).choices());
        RootShell.policy = "DUO_RR_V1 200 144";
        assertEquals(List.of(60,120,144,165,200),RefreshRateDevice.read(context).choices());
    }

    @Test public void otherResolutionMayRaiseAutoCeilingButNeverEnablesTheMode() {
        highRates();
        Display.Mode other = new Display.Mode(current.getModeId()+19,current.getPhysicalWidth()+100,
                current.getPhysicalHeight(),240);
        ShadowDisplayManager.setSupportedModes(Display.DEFAULT_DISPLAY,mode(0,60),mode(3,185),mode(4,200),other);
        assertEquals(List.of(60,185),RefreshRateDevice.read(context).choices());
        ShadowDisplayManager.setSupportedModes(Display.DEFAULT_DISPLAY,mode(0,60),mode(3,185),
                new Display.Mode(current.getModeId()+19,current.getPhysicalWidth()+100,current.getPhysicalHeight(),200));
        assertEquals(List.of(60,185),RefreshRateDevice.read(context).choices());
    }

    @Test public void missingBadOrAmbiguousProbeCannotEnableHighModes() {
        highRates();
        for(String reply:List.of("","DUO_RR_V1 0 185\nDUO_RR_V1 0 185","DUO_RR_V1 0 185;id",
                "DUO_RR_V1 0","DUO_RR_V1 99999 185","DUO_RR_V1 -1 185")) {
            RootShell.policy = reply;
            RefreshRateState verified = RefreshRateDevice.read(context);
            assertEquals(List.of(60,120,144,165),verified.choices());
            assertFalse(verified.issue().isEmpty());
        }
    }

    public static class Feature {
        public static int getInt(String key,int fallback) {
            assertEquals("ZTE_FEATURE_LOCKREFRESHRATE_AUTOMODE",key);
            assertEquals(0,fallback);
            return 144;
        }
        public static String get(String key,String fallback) {
            assertEquals("RR_NON_SMART_MODE_LOCKED_VALUE",key);
            return fallback;
        }
    }
    public static class SubFeature extends Feature {}
    public static class Missing {}
    public static class Wrong {
        public int getInt(String key,int fallback){return 0;}
        public static String get(String key,String fallback){return fallback;}
    }
    public static class WrongType {
        public static long getInt(String key,int fallback){return 0;}
        public static String get(String key,String fallback){return fallback;}
    }
    public static class Failed extends Feature {
        public static int getInt(String key,int fallback){throw new SecurityException();}
    }

    @Test public void methodsMustMatchTheNativeApi() {
        assertEquals(new RefreshRateState.LockPolicy(144,185),RefreshRatePolicyProbe.policy(Feature.class,""));
        assertEquals(new RefreshRateState.LockPolicy(200,144),RefreshRatePolicyProbe.policy(SubFeature.class,"0:200,6:144"));
        for(Class<?> invalid:List.of(Wrong.class,WrongType.class,Missing.class,Failed.class))
            assertEquals(RefreshRateState.LockPolicy.UNKNOWN,RefreshRatePolicyProbe.policy(invalid,""));
    }

    @Test public void confirmUsesTheActiveDisplayAndOriginalDimensions() {
        ShadowDisplayManager.setSupportedModes(Display.DEFAULT_DISPLAY,mode(0,60),mode(4,185),mode(7,200));
        Display screen = RefreshRateDevice.display(context);
        org.robolectric.shadows.ShadowDisplay shadow = org.robolectric.shadow.api.Shadow.extract(screen);
        shadow.setState(Display.STATE_ON);
        RefreshRateState probe = RefreshRateDevice.read(context);
        assertTrue(probe.issue(),probe.available());
        assertEquals(Display.STATE_ON,screen.getState());
        assertEquals(60,screen.getMode().getRefreshRate(),0.1);
        assertTrue(RefreshRateDevice.confirmActive(context,probe,60));
        RefreshRateState stale = RefreshRateState.inspect("auto,60,120",RefreshRateState.AUTO,
                current.getPhysicalWidth()+1,current.getPhysicalHeight(),new float[]{60,120});
        assertFalse(RefreshRateDevice.confirmActive(context,stale,Math.round(current.getRefreshRate())));
        assertFalse(RefreshRateDevice.confirmActive(context,probe,200));
        shadow.setState(Display.STATE_OFF);
        assertFalse(RefreshRateDevice.confirmActive(context,probe,60));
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
    static String policy;
    static String quote(String value){return "'"+value+"'";}
    static final class Capture {
        final String output;
        Capture(String output){this.output=output;}
        String text() { return output; }
        boolean reliable() { return reliable; }
    }
    static final class Result {
        final Capture capture;
        Result(String output){capture=new Capture(output);}
        boolean isSuccess() { return true; }
    }
    static Result run(String command, String stdin, long timeout, int cap) {
        calls++;
        if(command.startsWith("value=")){
            assertEquals("value=$(getprop zte_rr_mode_locked_value) && CLASSPATH='/data/app/duo/base.apk' "
                    +"exec /system/bin/app_process /system/bin ls.augment.com.RefreshRatePolicyProbe \"$value\"",command);
            assertNull(stdin);
            assertEquals(4096,cap);
            return new Result(policy);
        }
        assertEquals("id -u && am get-current-user && service check ZteScreenRefreshRate && settings --user 0 list system", command);
        assertNull(stdin);
        assertTrue(timeout > 0 && timeout <= 5 && cap <= 256 * 1024);
        return new Result(result);
    }
}
