package ls.augment.com.hook;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

import ls.augment.com.BuildConfig;
import ls.augment.com.ConfigSchema;
import ls.augment.com.ConfigSnapshot;
import ls.augment.com.LiquidCoolingPolicy;

/** Only changes the return value consumed by the OEM's own flow-speed setter. */
final class LiquidCoolingHook {
    private static final String OEM="com.zte.liquidcooling.";
    private final Method start, update, setter, resolve, read, turbo;
    private final Field context, handler, state, current, last, shutdown, mode;
    private volatile Session owner;

    static int install(AugmentModule module,ClassLoader loader){
        Context app=FeatureSettings.from(null);
        try{
            Class<?> feature=Class.forName("com.zte.cooling.common.util.NubiaFeature",false,loader);
            Method supported=FanMembers.method(feature,"isSupportLiquidCooling",boolean.class,true);
            if(!Boolean.TRUE.equals(supported.invoke(null))){
                report(app,"no_pump");
                module.logFeatureInfo("COMPATIBILITY_MISS liquid:micropump_enable_absent");
                return 0;
            }
            LiquidCoolingHook hook=new LiquidCoolingHook(loader);
            // Both firmware revisions can inline the private speed resolver.
            module.deoptimize(hook.setter);
            module.deoptimize(hook.update);
            module.registerFeatureHook(module.prepareFeatureHook(hook.resolve,"liquid.flow_speed",false)
                    .intercept(chain->{
                        Object original=chain.proceed();
                        Session session=hook.owner;
                        if(session==null||chain.getThisObject()!=session.controller||!(original instanceof String))return original;
                        return session.select((String)original);
                    }));
            module.registerFeatureHook(module.prepareFeatureHook(hook.start,"liquid.controller_start",false)
                    .intercept(chain->{
                        Object result=chain.proceed();
                        try{hook.attach(chain.getThisObject());}
                        catch(Throwable error){
                            report(FeatureSettings.from(chain.getThisObject()),"controller_missing");
                            module.logFeatureError("LIQUID_ATTACH",error);
                        }
                        return result;
                    }));
            report(app,"waiting");
            return 2;
        }catch(Throwable missing){
            report(app,"contract_missing");
            module.logFeatureError("LIQUID_CONTRACT",missing);
            return 0;
        }
    }

    private LiquidCoolingHook(ClassLoader loader)throws ReflectiveOperationException{
        Class<?> type=Class.forName(OEM+"policy.LiquidCoolingControllerIml",false,loader);
        Class<?> data=Class.forName(OEM+"LiquidCoolingData",false,loader);
        Class<?> bean=Class.forName(OEM+"bean.LiquidCoolingState",false,loader);
        Class<?> utils=Class.forName("com.zte.cooling.common.util.Utils",false,loader);
        constant(data,"NODE_PATH_LIQUID_COOLING_MICROPUMP_ENABLE",LiquidCoolingPolicy.ENABLE);
        constant(data,"NODE_PATH_LIQUID_COOLING_MICROPUMP_SPEED",LiquidCoolingPolicy.SPEED);
        start=FanMembers.method(type,"start",void.class,false);
        update=FanMembers.method(type,"updateLiquidCoolingState",void.class,false);
        setter=FanMembers.method(type,"setFlowSpeed",void.class,false);
        resolve=FanMembers.method(type,"getCurrentFlowSpeedValue",String.class,false,String.class);
        read=FanMembers.method(utils,"readNodeValue",String.class,true,String.class);
        FanMembers.method(utils,"setNodeValue",void.class,true,String.class,String.class);
        turbo=FanMembers.method(bean,"isTurboModeEnable",boolean.class,false);
        context=FanMembers.field(type,"mContext",Context.class);
        handler=FanMembers.field(type,"mHandler",Handler.class);
        state=FanMembers.field(type,"mCurrentState",bean);
        current=FanMembers.field(type,"mCurrentLiquidCoolingEnable",boolean.class);
        last=FanMembers.field(type,"mLastLiquidCoolingEnable",boolean.class);
        shutdown=FanMembers.field(type,"mShutDown",boolean.class);
        mode=FanMembers.field(type,"mCurrentFlowSpeed",String.class);
    }

    private static void constant(Class<?> data,String name,String expected)throws ReflectiveOperationException{
        Field f=data.getField(name);
        if(f.getType()!=String.class||!Modifier.isStatic(f.getModifiers())||!expected.equals(f.get(null)))
            throw new NoSuchFieldException(name+":unexpected_path");
    }

    private static void report(Context app,String status){
        if(app==null)return;
        try{
            int boot=Settings.Global.getInt(app.getContentResolver(),Settings.Global.BOOT_COUNT,-1);
            FeatureSettings.diagnostic(app,LiquidCoolingPolicy.CAPABILITY,
                    LiquidCoolingPolicy.receipt(BuildConfig.VERSION_CODE,boot,status));
        }catch(RuntimeException unavailable){ /* No receipt means no new activation in the editor. */ }
    }

    private synchronized void attach(Object controller)throws ReflectiveOperationException{
        Session previous=owner;
        if(previous!=null&&previous.controller==controller)return;
        Session session=new Session(controller);
        owner=session;
        if(previous!=null)FeatureSettings.removeSnapshotListener(previous.listener);
        session.queue.post(session::initialize);
    }

    /** Owned by the original controller's Handler. Never start, stop or poll the pump. */
    private final class Session {
        final Object controller;
        final Context app;
        final Handler queue;
        final Runnable listener;
        final Runnable verify=this::checkReadback;
        boolean ready, maximum, validating, failed;
        String requested="", applied="";

        Session(Object controller)throws ReflectiveOperationException{
            this.controller=controller;
            app=(Context)context.get(controller);
            queue=(Handler)handler.get(controller);
            listener=()->queue.post(this::sync);
        }

        String node(String path)throws ReflectiveOperationException{
            String value=(String)read.invoke(null,path);
            return value==null?"":value.trim();
        }

        boolean nativeTurbo()throws ReflectiveOperationException{
            return Boolean.TRUE.equals(turbo.invoke(state.get(controller)));
        }

        void initialize(){
            if(owner!=this)return;
            try{
                String enabled=node(LiquidCoolingPolicy.ENABLE);
                if(!"0".equals(enabled)&&!"1".equals(enabled)){fail("enable_unreadable");return;}
                if(!node(LiquidCoolingPolicy.SPEED).matches("[0-9]{1,2}")){fail("speed_unreadable");return;}
                // Test the unmodified resolver. Tablet and paired speed/frequency
                // implementations do not have this three-level phone mapping.
                validating=true;
                try{
                    for(String name:new String[]{"low","mid","fast"})
                        if(!LiquidCoolingPolicy.nativeSpeed(name).equals(resolve.invoke(controller,name))){
                            fail("mapping_unknown");return;
                        }
                }finally{validating=false;}
                report(app,"checking");
                new Thread(this::probeMaximum,"LS-liquid-proof").start();
            }catch(Throwable unavailable){fail("initialization_failed");}
        }

        void probeMaximum(){
            String result="proof_unavailable";
            try{
                Bundle proof=app.getContentResolver().call(Uri.parse("content://ls.augment.com.config"),
                        "liquid_driver_proof",null,null);
                if(proof!=null)result=proof.getBoolean("verified")?"verified":
                        proof.getString("state","proof_unavailable");
            }catch(RuntimeException ignored){}
            String status=result;
            queue.post(()->{
                if(owner!=this||failed)return;
                maximum="verified".equals(status);
                if(!FeatureSettings.addSnapshotListener(app,listener)){fail("listener_missing");return;}
                ready=true;
                report(app,maximum?"maximum":"standard_"+status);
                sync();
            });
        }

        String desired(){
            ConfigSnapshot snapshot=FeatureSettings.verifiedSnapshot(app);
            if(!ready||failed||snapshot==null||!"1".equals(snapshot.get(ConfigSchema.LIQUID_FIXED_ENABLED)))return "";
            String level=snapshot.get(ConfigSchema.LIQUID_FIXED_LEVEL);
            return level!=null&&level.length()==1?LiquidCoolingPolicy.target(level.charAt(0)-'0',maximum):"";
        }

        boolean running()throws ReflectiveOperationException{
            return current.getBoolean(controller)&&last.getBoolean(controller)&&!shutdown.getBoolean(controller)
                    &&!nativeTurbo()&&"1".equals(node(LiquidCoolingPolicy.ENABLE));
        }

        void sync(){
            if(owner!=this||failed)return;
            try{
                String next=desired();
                if(next.equals(requested)&&(applied.isEmpty()||applied.equals(next)))return;
                requested=next;
                queue.removeCallbacks(verify);
                // While off the next native start writes its own current speed.
                if(running()){
                    setter.invoke(controller);
                    if(next.isEmpty())FeatureSettings.diagnostic(app,LiquidCoolingPolicy.STATE,"native_control");
                }else applied="";
            }catch(Throwable error){fail("refresh_failed");}
        }

        String select(String original){
            if(!ready||validating||failed||Looper.myLooper()!=queue.getLooper())return original;
            try{
                queue.removeCallbacks(verify);
                applied="";
                if(!current.getBoolean(controller)||shutdown.getBoolean(controller)||nativeTurbo())return original;
                String nativeMode=(String)mode.get(controller);
                if(nativeMode==null||nativeMode.isEmpty())nativeMode="fast";
                if(!original.equals(LiquidCoolingPolicy.nativeSpeed(nativeMode))){
                    fail("mapping_changed");return original;
                }
                String speed=desired();
                if(speed.isEmpty())return original;
                applied=speed;
                queue.postDelayed(verify,450);
                return speed;
            }catch(Throwable error){fail("resolution_failed");return original;}
        }

        void checkReadback(){
            if(owner!=this||failed||applied.isEmpty())return;
            try{
                if(!running())return;
                String observed=node(LiquidCoolingPolicy.SPEED);
                if(LiquidCoolingPolicy.matches(applied,observed,maximum)){
                    FeatureSettings.diagnostic(app,LiquidCoolingPolicy.STATE,"confirmed_speed="+observed);
                    return;
                }
                fail("readback_mismatch");
            }catch(Throwable error){fail("readback_unavailable");}
        }

        void fail(String reason){
            if(owner!=this||failed)return;
            failed=true;
            queue.removeCallbacks(verify);
            FeatureSettings.removeSnapshotListener(listener);
            // Once disarmed, a single native setter call has the original mapping.
            if(!applied.isEmpty())try{if(running())setter.invoke(controller);}
            catch(Throwable unavailable){reason+="_restore_failed";}
            report(app,reason);
        }
    }
}
