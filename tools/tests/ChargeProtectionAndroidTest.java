package ls.augment.com.hook;

import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.PermissionInfo;
import java.util.ArrayList;
import java.util.List;
import ls.augment.com.ChargeProtection;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

/** Android's permission resolver and simulated OEM service receipts. No charging hardware. */
@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE,sdk=36)
public class ChargeProtectionAndroidTest {
    static class Features {
        static boolean enabled=true;
        static boolean isSupportChargeProtection(){return enabled;}
    }
    static class WrongFlags { boolean isSupportChargeProtection(){return true;} }
    static class Manager {
        Object mService=new Object();
        NativeChargeProtection observer;
        List<String> calls=new ArrayList<>();
        int reject=-1;
        boolean sendCmd(int type,int command,int mode,String other){
            calls.add(type+"/"+command+"/"+mode);
            boolean ok=reject!=type;
            if(!ok)reject=-1;
            observer.observe(this,type,command,mode,ok);
            return ok;
        }
    }
    static class WrongManager {
        Object mService;
        void sendCmd(int type,int command,int mode,String other){}
    }
    static class Base {
        int mode=2,writes;
        boolean ignore,interfere,skipSecond;
        int getChargeProtection(){return mode;}
        void setChargeProtection(int value){writes++;if(!ignore)mode=value;}
    }
    static class Tool extends Base {
        static final String CHARGE_PROTECTION="charge_protection";
        static final int CHARGE_PROTECTION_OFF=0,CHARGE_PROTECTION_SMART=1,CHARGE_PROTECTION_THRESHOLD_80=2,
                ZTE_LDD_CMD_USER_SET=103,ZTE_LDD_CMD_TYPE_5=5,ZTE_LDD_CMD_TYPE_6=6,
                ZTE_LDD_CMD_CHARGE_PROTECTION_OFF=0,ZTE_LDD_CMD_CHARGE_PROTECTION_80=2;
        Manager mZteLddCmdManager=new Manager();
        static Tool active;
        static Tool getInstance(){return active;}
        void sendChargeProtectionOffCmdByUser(){dispatch(0);}
        void sendChargeProtectionThreshold80CmdByUser(){dispatch(2);}
        void dispatch(int value){
            mZteLddCmdManager.sendCmd(5,103,value,null);
            if(!skipSecond)mZteLddCmdManager.sendCmd(6,103,value,null);
            if(interfere)mode=1;
        }
    }
    static class Child extends Tool{}
    NativeChargeProtection nativeApi;
    Tool tool;
    Manager manager;
    @Before public void setUp()throws Exception{
        Features.enabled=true;
        Tool.active=tool=new Child();
        manager=tool.mZteLddCmdManager;
        nativeApi=new NativeChargeProtection(Tool.class,Features.class,Manager.class,Object.class);
        manager.observer=nativeApi;
    }
    @Test public void probeAndBothUserCommandsUseTheRightOrder()throws Exception{
        assertEquals(2,nativeApi.mode());
        assertEquals(0,tool.writes);
        assertTrue(manager.calls.isEmpty());
        assertEquals(ChargeProtection.OK,nativeApi.change(2));
        assertEquals(0,tool.mode);
        assertEquals(ChargeProtection.OK,nativeApi.change(0));
        assertEquals(2,tool.mode);
        assertEquals(List.of("5/103/0","6/103/0","5/103/2","6/103/2"),manager.calls);
        assertEquals(2,tool.writes);
    }
    @Test public void staleSmartUnknownAndMissingCapabilitiesDoNothing()throws Exception{
        for(int mode:new int[]{1,3,-1,0}){
            tool.mode=mode;
            assertEquals(ChargeProtection.STALE,nativeApi.change(2));
            if(mode!=0)assertEquals(ChargeProtection.STALE,nativeApi.change(mode));
        }
        Features.enabled=false;
        tool.mode=2;
        assertEquals(ChargeProtection.READ,nativeApi.mode());
        assertEquals(ChargeProtection.STALE,nativeApi.change(2));
        Features.enabled=true;
        manager.mService=null;
        assertThrows(IllegalStateException.class,()->nativeApi.change(2));
        assertEquals(0,tool.writes);
        assertTrue(manager.calls.isEmpty());
    }
    @Test public void rollbackIfEitherServiceRejects()throws Exception{
        for(int failed:new int[]{5,6}){
            manager.reject=failed;
            assertEquals(ChargeProtection.RESTORED,nativeApi.change(2));
            assertEquals(2,tool.mode);
            assertEquals(List.of("5/103/0","6/103/0","5/103/2","6/103/2"),manager.calls);
            manager.calls.clear();
        }
    }
    @Test public void neverOverwriteAConcurrentExternalChange()throws Exception{
        tool.interfere=true;
        assertEquals(ChargeProtection.UNCERTAIN,nativeApi.change(2));
        assertEquals(1,tool.mode);
        assertEquals(1,tool.writes);
        assertEquals(2,manager.calls.size());
    }
    @Test public void ignoredPreferenceDoesNotReachTheService()throws Exception{
        tool.ignore=true;
        assertEquals(ChargeProtection.UNCERTAIN,nativeApi.change(2));
        assertTrue(manager.calls.isEmpty());
    }
    @Test public void absentReceiptIsNeverSuccess()throws Exception{
        tool.skipSecond=true;
        nativeApi.observe(manager,6,103,0,true);
        assertEquals(ChargeProtection.UNCERTAIN,nativeApi.change(2));
        assertEquals(2,tool.mode);
    }
    @Test public void strictShapeValidation(){
        assertThrows(NoSuchMethodException.class,()->new NativeChargeProtection(Tool.class,WrongFlags.class,Manager.class,Object.class));
        assertThrows(NoSuchFieldException.class,()->new NativeChargeProtection(Tool.class,Features.class,WrongManager.class,Object.class));
        assertThrows(NoSuchFieldException.class,()->new NativeChargeProtection(Tool.class,Features.class,Manager.class,String.class));
        assertThrows(NoSuchMethodException.class,()->new NativeChargeProtection(Base.class,Features.class,Manager.class,Object.class));
    }
    @Test public void noExpiredOrFutureCommands(){
        assertFalse(ChargeProtection.fresh(1000,0));
        assertFalse(ChargeProtection.fresh(1000,1001));
        assertFalse(ChargeProtection.fresh(6000,1000));
        assertTrue(ChargeProtection.fresh(5999,1000));
        assertTrue(ChargeProtection.fresh(1000,1000));
    }
    @Test public void senderMustMatchUidPackageAndSignaturePermission()throws Exception{
        PackageManager pm=RuntimeEnvironment.getApplication().getPackageManager();
        PackageInfo app=new PackageInfo();
        app.packageName=ChargeProtection.MODULE;
        app.applicationInfo=new ApplicationInfo();
        app.applicationInfo.packageName=app.packageName;
        app.applicationInfo.uid=12345;
        PermissionInfo p=new PermissionInfo();
        p.name=ChargeProtection.PERMISSION;
        p.packageName=app.packageName;
        p.protectionLevel=PermissionInfo.PROTECTION_SIGNATURE;
        app.permissions=new PermissionInfo[]{p};
        Shadows.shadowOf(pm).installPackage(app);
        assertTrue(ChargeProtectionHook.authorized(pm,app.packageName,12345));
        assertFalse(ChargeProtectionHook.authorized(pm,"other",12345));
        assertFalse(ChargeProtectionHook.authorized(pm,app.packageName,12346));
        assertFalse(ChargeProtectionHook.authorized(pm,null,-1));
        p.protectionLevel=PermissionInfo.PROTECTION_NORMAL;
        Shadows.shadowOf(pm).installPackage(app);
        assertFalse(ChargeProtectionHook.authorized(pm,app.packageName,12345));
    }
}
