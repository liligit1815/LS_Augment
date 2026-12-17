package ls.augment.com.hook;

import android.app.Application;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.PermissionInfo;
import android.os.Bundle;
import android.os.Process;
import android.os.SystemClock;
import android.os.UserHandle;
import android.provider.Settings;
import java.lang.reflect.Method;
import ls.augment.com.BypassSettingsLease;
import ls.augment.com.ChargeProtection;

/** Only the owner user's signed Duo app can request a change in the OEM power process. */
final class ChargeProtectionHook extends BroadcastReceiver {
    private final AugmentModule module;
    private final NativeChargeProtection power;
    private long lastWrite;

    private ChargeProtectionHook(AugmentModule module,NativeChargeProtection power){
        this.module=module;
        this.power=power;
    }

    static void install(AugmentModule module,ClassLoader loader){
        try{
            Class<?> app=HookCompatibility.type(loader,ChargeProtection.HOST+".main.PowerSaveModeApp");
            if(!Application.class.isAssignableFrom(app))throw new ClassNotFoundException("PowerSaveModeApp is not an Application");
            Method create=HookCompatibility.method(app,void.class,false,new String[]{"onCreate"});
            module.registerFeatureHook(module.prepareFeatureHook(create,"charge_protection.app",false).intercept(chain->{
                Object result=chain.proceed();
                try{bind(module,loader,(Application)chain.getThisObject());}
                catch(ReflectiveOperationException|RuntimeException|LinkageError e){miss(module,e);}
                return result;
            }));
        }catch(ReflectiveOperationException|RuntimeException|LinkageError e){miss(module,e);}
    }

    private static void miss(AugmentModule module,Throwable e){
        module.logFeatureInfo("COMPATIBILITY_MISS charge_protection "+e);
    }
    private static void bind(AugmentModule module,ClassLoader loader,Application app)throws ReflectiveOperationException{
        if(!ChargeProtection.HOST.equals(app.getPackageName())||(app.getApplicationInfo().flags&ApplicationInfo.FLAG_SYSTEM)==0
                ||!Process.myUserHandle().equals(UserHandle.getUserHandleForUid(0)))return;
        for(String name:new String[]{"charge_protection_off","charge_protection_threshold_80"}){
            int id=app.getResources().getIdentifier(name,"string",app.getPackageName());
            if(id==0||app.getString(id).isEmpty())throw new NoSuchFieldException("string/"+name);
        }
        NativeChargeProtection power=new NativeChargeProtection(
                HookCompatibility.type(loader,ChargeProtection.HOST+".utils.ZteLddCmdTool"),
                HookCompatibility.type(loader,ChargeProtection.HOST+".main.FeatureConfig"),
                HookCompatibility.type(loader,"com.zte.ldd.cmd.ZteLddCmdManager"),
                HookCompatibility.type(loader,"com.zte.ldd.cmd.IZteLddCmdService"));
        module.registerFeatureHook(module.prepareFeatureHook(power.send,"charge_protection.receipt",false).intercept(chain->{
            Object result=chain.proceed();
            power.observe(chain.getThisObject(),chain.getArg(0),chain.getArg(1),chain.getArg(2),result);
            return result;
        }));
        app.registerReceiver(new ChargeProtectionHook(module,power),new IntentFilter(ChargeProtection.ACTION),
                ChargeProtection.PERMISSION,null,Context.RECEIVER_EXPORTED);
        module.logFeatureInfo("CHARGE_PROTECTION_READY native_user_preference");
    }

    static boolean authorized(PackageManager pm,String sender,int uid)throws PackageManager.NameNotFoundException{
        if(!ChargeProtection.MODULE.equals(sender)||uid<0||pm.getPackageUid(sender,0)!=uid)return false;
        PermissionInfo permission=pm.getPermissionInfo(ChargeProtection.PERMISSION,0);
        return sender.equals(permission.packageName)&&permission.getProtection()==PermissionInfo.PROTECTION_SIGNATURE;
    }

    @Override public void onReceive(Context context,Intent intent){
        if(!isOrderedBroadcast()||!ChargeProtection.ACTION.equals(intent.getAction())
                ||!ChargeProtection.HOST.equals(intent.getPackage()))return;
        boolean writing=false;
        try{
            if(!authorized(context.getPackageManager(),getSentFromPackage(),getSentFromUid()))return;
            long at=intent.getLongExtra(ChargeProtection.AT,0);
            if(!ChargeProtection.fresh(SystemClock.elapsedRealtime(),at))return;
            int expected=intent.getIntExtra(ChargeProtection.EXPECTED,ChargeProtection.READ);
            int result=ChargeProtection.OK;
            if(expected!=ChargeProtection.READ){
                if(!ChargeProtection.editable(expected)||at<=lastWrite)return;
                lastWrite=at;
                writing=true;
                result=power.change(expected);
            }
            int mode=power.mode();
            if(!ChargeProtection.editable(mode)&&mode!=ChargeProtection.SMART&&result==ChargeProtection.OK)
                result=writing?ChargeProtection.UNCERTAIN:ChargeProtection.UNSUPPORTED;
            Bundle data=new Bundle();
            data.putInt(ChargeProtection.MODE,mode);
            data.putInt(ChargeProtection.SEPARATION,setting(context,"charge_separation_switch"));
            data.putInt(ChargeProtection.AUTO,setting(context,BypassSettingsLease.AUTO));
            data.putInt(ChargeProtection.THRESHOLD,setting(context,BypassSettingsLease.THRESHOLD));
            setResult(result,null,data);
            if(writing)module.logFeatureInfo("CHARGE_PROTECTION_USER_REQUEST result="+result+" mode="+mode);
        }catch(PackageManager.NameNotFoundException|ReflectiveOperationException|RuntimeException|LinkageError e){
            setResult(writing?ChargeProtection.UNCERTAIN:ChargeProtection.UNAVAILABLE,null,null);
            miss(module,e);
        }
    }

    private static int setting(Context context,String key){
        try{return Settings.Global.getInt(context.getContentResolver(),key,-1);}
        catch(SecurityException unavailable){return -1;}
    }
}
