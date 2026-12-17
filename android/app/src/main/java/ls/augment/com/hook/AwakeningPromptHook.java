package ls.augment.com.hook;

import android.content.Context;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import ls.augment.com.GameOptions;

/** Filter each OEM gear notification independently before it enters the toast queue. */
final class AwakeningPromptHook {
    private AwakeningPromptHook(){}
    static int install(AugmentModule module,ClassLoader loader){
        try{
            Class<?> type=Class.forName("cn.zte.gamefloat.gamekeys.entity.PerformanceModeChangeToast",false,loader);
            Field context=HookCompatibility.field(type,Context.class,false,"mContext");
            HookCompatibility.field(type,java.util.Queue.class,false,"queue");
            HookCompatibility.inheritedMethod(type,void.class,false,new String[]{"showToast"});
            Method enqueue=HookCompatibility.inheritedMethod(type,void.class,false,new String[]{"setType"},String.class);
            module.registerFeatureHook(module.prepareFeatureHook(enqueue,"game.performance.change_toast",true).intercept(chain->{
                if(!type.isInstance(chain.getThisObject()))return chain.proceed();
                Object mode=chain.getArg(0);
                String key;
                if("high".equals(mode))key=GameOptions.HIDE_AWAKENING_TIP;
                else if("low".equals(mode))key=GameOptions.HIDE_POWER_SAVING_TIP;
                else return chain.proceed();
                Context c=(Context)context.get(chain.getThisObject());
                if(c==null||!FeatureSettings.enabled(c,key))return chain.proceed();
                //noinspection DiscouragedApi
                int resource=c.getResources().getIdentifier("performance_mode_"+mode+"_toast","string",c.getPackageName());
                if(resource==0){
                    FeatureSettings.diagnostic(c,key+"_runtime","native_fallback:missing_"+mode+"_toast_resource");
                    return chain.proceed();
                }
                FeatureSettings.diagnostic(c,key+"_runtime",mode+"_toast_not_enqueued;mode_switch_unchanged");
                return null;
            }));
            module.logFeatureInfo("AWAKENING_PROMPT_READY high_low_toast_queue;device_validation=pending");return 1;
        }catch(ReflectiveOperationException|RuntimeException|LinkageError e){
            module.logFeatureInfo("AWAKENING_PROMPT_UNAVAILABLE "+e);return 0;
        }
    }
}
