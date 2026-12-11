package ls.augment.com.hook;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;
import ls.augment.com.NativeIslandMode;
import ls.augment.com.SystemUiOptions;

/** Remember only native settings temporarily enabled by this module, separately for each backend and user. */
final class NativeIslandSettingsHook {
    private static String mode=NativeIslandMode.UNKNOWN;
    private static Context observed;
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    private static final AtomicLong GENERATION=new AtomicLong();
    private static final ExecutorService WORKER=Executors.newSingleThreadExecutor(r->{
        Thread t=new Thread(r,"Duo-IslandSettings");t.setDaemon(true);return t;
    });
    static int install(AugmentModule module,ClassLoader loader){
        try{
            Class<?> app=Class.forName("com.zte.tools.AppTools",false,loader);
            Field flag;
            try{flag=app.getField("ZTE_FEATURE_LIVE_ISLAND_FULL_SCREEN");}
            catch(NoSuchFieldException missing){mode=NativeIslandMode.LEGACY;return 0;}
            if(flag.getType()!=boolean.class||!Modifier.isStatic(flag.getModifiers()))throw new NoSuchFieldException("fullscreen_flag_type");
            mode=flag.getBoolean(null)?NativeIslandMode.MODERN:NativeIslandMode.LEGACY;
        }catch(Throwable missing){mode=NativeIslandMode.UNKNOWN;module.logFeatureError("DUO_ISLAND_SETTINGS_CONTRACT",missing);}
        return 0;
    }
    static void attach(Context context){
        if(!NativeIslandMode.known(mode))return;
        FeatureSettings.diagnostic(context,NativeIslandMode.DIAGNOSTIC,NativeIslandMode.stamp(context,mode));
        if(FeatureSettings.hasVerifiedSnapshot(context) && !FeatureSettings.enabled(context,SystemUiOptions.ISLAND))synchronize(context,false);
        if(observed!=null)return;
        observed=context;
        context.getContentResolver().registerContentObserver(Settings.System.getUriFor(NativeIslandMode.key(mode)),false,
                new android.database.ContentObserver(MAIN){
            @Override public void onChange(boolean selfChange){
                if(!FeatureSettings.hasVerifiedSnapshot(context) || NativeIslandMode.enabled(context,mode)
                        || !FeatureSettings.enabled(context,SystemUiOptions.ISLAND))return;
                // The original settings page turned its switch off while Duo owned it.
                String marker=marker();
                if(Settings.System.getString(context.getContentResolver(),marker)!=null
                        && !Settings.System.putString(context.getContentResolver(),marker,null))return;
                long generation=GENERATION.incrementAndGet();
                WORKER.execute(()->publish(context,false,generation));
            }
        });
    }
    private static String marker(){return "ls_augment_restore_"+NativeIslandMode.key(mode);}
    static boolean nativeEnabled(Context context,boolean fallback){
        if(!NativeIslandMode.known(mode))return fallback;
        return Settings.System.getInt(context.getContentResolver(),NativeIslandMode.key(mode),fallback?1:0)==1;
    }
    static synchronized void synchronize(Context context,boolean enabled){
        if(!NativeIslandMode.known(mode)||!FeatureSettings.hasVerifiedSnapshot(context))return;
        GENERATION.incrementAndGet();
        android.content.ContentResolver resolver=context.getContentResolver();
        String key=NativeIslandMode.key(mode), marker=marker();
        try{
            String current=Settings.System.getString(resolver,key);
            String saved=Settings.System.getString(resolver,marker);
            boolean acquiring="pending:0".equals(saved) || "pending:absent".equals(saved);
            String original=acquiring?saved.substring("pending:".length()):saved;
            if(enabled){
                if(!acquiring){
                    if(saved!=null || "1".equals(current))return;
                    if(current!=null && !"0".equals(current))return;
                    original=current==null?"absent":"0";
                    if(!Settings.System.putString(resolver,marker,"pending:"+original))throw new IllegalStateException("save_original");
                }
                if(!"1".equals(current)){
                    if(current!=null && !"0".equals(current))return;
                    if(!Settings.System.putInt(resolver,key,1))throw new IllegalStateException("acquire");
                }
                if(!Settings.System.putString(resolver,marker,original))throw new IllegalStateException("confirm_acquire");
            }else if(saved!=null){
                if(!"0".equals(original) && !"absent".equals(original))return;
                if("1".equals(current) && !Settings.System.putString(resolver,key,"absent".equals(original)?null:"0"))
                    throw new IllegalStateException("restore");
                if(!Settings.System.putString(resolver,marker,null))throw new IllegalStateException("release");
            }
        }catch(RuntimeException failure){FeatureSettings.diagnostic(context,"ls_augment_native_island_selection_error","system_switch_"+failure);}
    }
    private static void publish(Context context,boolean enabled,long generation){
        publish(context,enabled,generation,0);
    }
    private static void publish(Context context,boolean enabled,long generation,int attempt){
        if(generation!=GENERATION.get()||NativeIslandMode.enabled(context,mode)!=enabled)return;
        boolean saved=false;
        try{
            Bundle args=new Bundle();args.putBoolean("enabled",enabled);args.putString("mode",mode);
            Bundle result=context.getContentResolver().call(Uri.parse("content://ls.augment.com.config"),"native_island_selection",null,args);
            if(result!=null&&result.getBoolean("ok")){saved=true;FeatureSettings.invalidateSnapshot();}
            else FeatureSettings.diagnostic(context,"ls_augment_native_island_selection_error","switch_publish_failed");
        }catch(RuntimeException failure){FeatureSettings.diagnostic(context,"ls_augment_native_island_selection_error",failure.getClass().getSimpleName());}
        if(!saved&&attempt<2)MAIN.postDelayed(()->{
            if(generation==GENERATION.get()&&NativeIslandMode.enabled(context,mode)==enabled)
                WORKER.execute(()->publish(context,enabled,generation,attempt+1));
        },500L*(attempt+1));
    }
    private NativeIslandSettingsHook(){}
}
