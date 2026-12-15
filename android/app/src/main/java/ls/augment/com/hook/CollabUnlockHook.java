package ls.augment.com.hook;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import java.io.File;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import ls.augment.com.CollabOptions;
import ls.augment.com.CollabPolicy;
import static ls.augment.com.hook.OemHooks.*;

/** Uses native, device-owned collaboration resources. No global property or resource mutation. */
public final class CollabUnlockHook {
    private static final String THEME_UTIL="com.zte.beautify.view.common.tools.Utilities";
    private static final String THEME_RESOURCE_UTIL="com.zte.beautify.model.local.utils.ResourceUtils";
    private static final String THEME_PARSER="com.zte.beautify.model.local.parser.XmlParseResource";
    private static final String FP_PROCESS="com.zte.fingerprint.theme.FingerprintAnimProcess";
    private static final String FP_SERVICE_UTIL="com.fingerprint.sensorservice.utils.Utils";
    private static final String FP_SETTINGS_CONFIG="com.zte.fingerprint.config.OperatorConfig";
    private static final String FP_SERVICE_CONFIG="com.fingerprint.sensorservice.config.OperatorConfig";
    private static final Set<java.lang.reflect.Method> DEOPTIMIZED=ConcurrentHashMap.newKeySet();
    private static final String CHARGE="com.zte.feature.charging.ChargeUtils";
    private static final ThreadLocal<Boolean> NATIVE_FINGERPRINT=ThreadLocal.withInitial(()->false);
    // Keep the independent GOLDEN SAGA item separate from native flags 16 and 20.
    private static final ThreadLocal<Boolean> MATRIX_FINGERPRINT=ThreadLocal.withInitial(()->false);
    private static final Set<Boolean> FP_RETRY_SCHEDULED=Collections.synchronizedSet(new HashSet<>());
    private static final Set<String> LOGGED=Collections.synchronizedSet(new HashSet<>());
    private static final ConcurrentHashMap<String,String> DIAGNOSTIC_STATE=new ConcurrentHashMap<>();
    private static final CollabChargingFrame.Reporter CHARGING_REPORTER=new CollabChargingFrame.Reporter();
    private CollabUnlockHook() { }

    public static int install(AugmentModule module,ClassLoader loader,String pkg){
        if("com.zte.beautify".equals(pkg))return theme(module,loader);
        if("com.zte.fingerprints".equals(pkg))return fingerprintWithRetry(module,loader,false);
        if("com.fingerprint.sensorservice".equals(pkg))return fingerprintWithRetry(module,loader,true);
        if("com.android.systemui".equals(pkg))return charging(module,loader);
        return 0;
    }

    private static int theme(AugmentModule module,ClassLoader loader){
        int count=0;
        Method getter=exactMethod(loader,THEME_UTIL,"getThemeResourceFeature",true);
        Method property=exactMethod(loader,THEME_UTIL,"getStringSystemProperties",true,String.class);
        Method directory=exactMethod(loader,THEME_UTIL,"getThemeResourceBaseDir",true,String.class);
        Method priority=exactMethod(loader,THEME_PARSER,"generatePriorityList",false,String.class);
        if(getter!=null&&getter.getReturnType()==String.class)
            count+=methods(module,loader,getter.getDeclaringClass().getName(),getter.getName(),String.class,0,CollabOptions.THEME,chain->{
                CollabThemeResources.Selection choice=themeChoice(module,context(chain.getThisObject(),chain.getArgs()));
                return choice==null||choice.feature==null?chain.proceed():choice.feature;
            },getter.getParameterTypes());
        else module.logFeatureInfo("THEME_UNAVAILABLE getThemeResourceFeature():String");
        if(property!=null&&property.getReturnType()==String.class)
            count+=methods(module,loader,property.getDeclaringClass().getName(),property.getName(),String.class,1,CollabOptions.THEME,chain->{
                if(!"persist.vendor.custom.variant.id".equals(chain.getArg(0)))return chain.proceed();
                CollabThemeResources.Selection choice=themeChoice(module,context(chain.getThisObject(),chain.getArgs()));
                return choice==null||choice.property==null?chain.proceed():choice.property;
            },property.getParameterTypes());
        else module.logFeatureInfo("THEME_UNAVAILABLE getStringSystemProperties(String):String");
        if(priority!=null&&(priority.getReturnType()==List.class||priority.getReturnType()==ArrayList.class))
            count+=methods(module,loader,priority.getDeclaringClass().getName(),priority.getName(),priority.getReturnType(),1,CollabOptions.THEME,chain->{
                Object result=chain.proceed();
                if(!CollabThemeResources.CONFIG.equals(chain.getArg(0)))return result;
                Object resource=field(chain.getThisObject(),"mResourceContext");
                Context c=context(chain.getThisObject(),chain.getArgs());
                if(!(resource instanceof Context)||!CollabThemeResources.PACKAGE.equals(((Context)resource).getPackageName())){
                    report(module,c,"theme_priority","native_preserved:resource_context_unavailable");
                    return result;
                }
                CollabThemeResources.Selection choice=themeChoice(module,(Context)resource);
                if(choice==null||!choice.verified())return result;
                Object sorted=choice.prioritize(result);
                boolean first=sorted instanceof List&&!((List<?>)sorted).isEmpty()
                        &&(CollabThemeResources.CONFIG+"_"+choice.feature).equals(((List<?>)sorted).get(0));
                report(module,c,"theme_priority",first?"first:"+choice.feature:"native_preserved:priority_list_unknown");
                return sorted;
            },priority.getParameterTypes());
        else module.logFeatureInfo("THEME_UNAVAILABLE generatePriorityList(String):List");
        if(directory!=null&&directory.getReturnType()==String.class)
            count+=methods(module,loader,directory.getDeclaringClass().getName(),directory.getName(),String.class,1,CollabOptions.THEME,chain->{
                Object original=chain.proceed();
                if(!(original instanceof String)||!(chain.getArg(0) instanceof String))return original;
                Context c=context(chain.getThisObject(),chain.getArgs());
                CollabThemeResources.Selection choice=themeChoice(module,c);
                String id=(String)chain.getArg(0);
                if(choice==null||!choice.localIds.contains(id))return original;
                String selected=choice.baseDirectory(id,(String)original);
                report(module,c,"theme_package",id+(selected.equals(CollabThemeResources.DIRECTORY+choice.property+"/")
                        ?":local_path_selected":":native_path_retained"));
                return selected;
            },directory.getParameterTypes());
        else module.logFeatureInfo("THEME_UNAVAILABLE getThemeResourceBaseDir(String):String");
        // The parser and resource getters are small enough for ART to have inlined the selectors.
        for(String name:new String[]{"getThemeResourceFlag","getColorPhoneFlag","getVaiantFlag"})
            deoptimizeThemeMethod(module,exactMethod(loader,THEME_RESOURCE_UTIL,name,true,String.class));
        deoptimizeThemeMethod(module,exactMethod(loader,THEME_PARSER,"getXmlResourceParser",false,String.class,String.class));
        deoptimizeThemeMethod(module,priority);
        deoptimizeThemeMethod(module,directory);
        return count;
    }
    private static void deoptimizeThemeMethod(AugmentModule module,Method method){
        if(method==null||!DEOPTIMIZED.add(method))return;
        try{if(!module.deoptimize(method))DEOPTIMIZED.remove(method);}
        catch(RuntimeException|LinkageError missing){DEOPTIMIZED.remove(method);module.logFeatureError("THEME_DEOPT "+method.getName(),missing);}
    }
    private static CollabThemeResources.Selection themeChoice(AugmentModule module,Context c){
        if(c==null)return null;
        int index=FeatureSettings.integer(c,CollabOptions.THEME_VARIANT,0,0,7);
        index=CollabPolicy.resolveThemeVariant(index,android.os.Build.DEVICE,android.os.Build.MODEL);
        if(index<0){report(module,c,"theme","unsupported_device");return null;}
        CollabThemeResources.Selection choice=CollabThemeResources.resolve(c,index);
        report(module,c,"theme",choice.status);
        return choice;
    }

    private static int fingerprintWithRetry(AugmentModule module,ClassLoader loader,boolean service){
        int count=fingerprint(module,loader,service);
        // Some ROMs install the application loader after PackageReady. Retry against the
        // real context loader without globally hooking ClassLoader or unrelated methods.
        if(android.os.Looper.getMainLooper()!=null&&FP_RETRY_SCHEDULED.add(service)){
            android.os.Handler handler=new android.os.Handler(android.os.Looper.getMainLooper());
            handler.postDelayed(new Runnable(){int attempts;public void run(){
                Context c=FeatureSettings.from(null);
                ClassLoader actual=c==null?loader:c.getClassLoader();
                int installed=fingerprint(module,actual,service);
                reportFingerprintInstall(module,c,actual,service,installed);
                if((installed==0||c==null)&&++attempts<3)handler.postDelayed(this,2000);
            }},1000);
        }
        return count;
    }
    private static void reportFingerprintInstall(AugmentModule module,Context c,ClassLoader loader,boolean service,int count){
        List<String> candidates=new ArrayList<>();
        boolean present=false;
        for(String owner:fingerprintOwners(service))try{
            Class<?> type=Class.forName(owner,false,loader);
            present=true;
            for(Class<?> at=type;at!=null&&at!=Object.class;at=at.getSuperclass())
                for(Method method:at.getDeclaredMethods())
                    if(method.getName().startsWith("isCustomizeFor")||method.getName().equals("getAllFpAnim"))
                        candidates.add(at.getSimpleName()+"."+method.getName()+"/"+method.getParameterCount());
        }catch(ClassNotFoundException|RuntimeException|LinkageError unavailable){
            candidates.add(owner+":"+unavailable.getClass().getSimpleName());
        }
        Collections.sort(candidates);
        String state="registered="+count+";"+(present?"class_present":"class_unavailable")+";methods="+String.join("|",candidates);
        report(module,c,service?"fingerprint_service_install":"fingerprint_settings_install",state);
    }
    private static String[] fingerprintOwners(boolean service){
        return service?new String[]{FP_SERVICE_CONFIG,FP_SERVICE_UTIL}:new String[]{FP_SETTINGS_CONFIG,FP_PROCESS};
    }
    private static Method predicate(ClassLoader loader,String owner,String name){
        Method method=exactMethod(loader,owner,name,true);
        return method!=null&&method.getReturnType()==boolean.class?method:null;
    }
    private static int fingerprint(AugmentModule module,ClassLoader loader,boolean service){
        int count=0;
        String[] owners=fingerprintOwners(service);
        String[] gold={"isCustomizeForCN_IP_PB","isCustomizeForGENPBUS","isCustomizeForGENPBEU","isCustomizeForTTYE"};
        boolean independent=false;
        for(String name:gold)if(predicate(loader,owners[0],name)!=null)independent=true;
        // Partial migrations leave some callers in the old owner. Resolve each method independently.
        Set<Method> installed=new HashSet<>();
        for(String owner:owners){
            for(String name:gold)
                count+=fingerprintGate(module,loader,owner,name,CollabOptions.FP_GOLD,independent,installed);
            count+=fingerprintGate(module,loader,owner,"isCustomizeForWutheringWaves",CollabOptions.FP_CHUN,independent,installed);
            count+=fingerprintGate(module,loader,owner,"isCustomizeForFighting",CollabOptions.FP_FIGHTING,independent,installed);
            for(String name:new String[]{"isCustomizeForChisa","isCustomizeForWutheringWaves809J"})
                count+=fingerprintGate(module,loader,owner,name,CollabOptions.FP_CHISA,independent,installed);
            count+=fingerprintGate(module,loader,owner,"isCustomizeForLTY",CollabOptions.FP_LTY,independent,installed);
        }
        final boolean separateGold=independent;
        if(separateGold)count+=fingerprintMatrixScopes(module,loader,service);
        if(!service){
            for(int argc:new int[]{1,6}){
                Method listMethod=fingerprintListMethod(loader,argc);
                if(listMethod==null)continue;
                count+=methods(module,loader,listMethod.getDeclaringClass().getName(),"getAllFpAnim",listMethod.getReturnType(),argc,"",chain->{
                    Context c=context(chain.getThisObject(),chain.getArgs());
                    if(c==null||NATIVE_FINGERPRINT.get()||!fingerprintEnabled(c))return chain.proceed();
                    Object result;
                    try{result=chain.proceed();}
                    catch(Throwable missing){
                        if(missing instanceof VirtualMachineError||missing instanceof ThreadDeath)throw missing;
                        report(module,c,"fingerprint_list","native_style_failed:"+missing.getClass().getSimpleName());
                        boolean previous=NATIVE_FINGERPRINT.get();NATIVE_FINGERPRINT.set(true);
                        try{return chain.proceed();}finally{NATIVE_FINGERPRINT.set(previous);}
                    }
                    if(!(result instanceof List)){
                        report(module,c,"fingerprint_list","native_list_unavailable");
                        return result;
                    }
                    ArrayList<Object> items=new ArrayList<>((List<?>)result);
                    List<String> missingStyles=new ArrayList<>(),details=new ArrayList<>();
                    boolean goldOn=FeatureSettings.enabled(c,CollabOptions.FP_GOLD);
                    if(FeatureSettings.enabled(c,CollabOptions.FP_CHUN)){
                        if(separateGold||!goldOn)ensureStyle(c,loader,items,"WutheringWaves","16",missingStyles,details);
                        else{missingStyles.add("WutheringWaves");details.add("WutheringWaves:legacy_gold_owns_16");}
                    }
                    if(FeatureSettings.enabled(c,CollabOptions.FP_FIGHTING))
                        ensureStyle(c,loader,items,"FightingVictoriousBuddha","17",missingStyles,details);
                    if(separateGold&&goldOn&&!GoldFingerprintHook.append(c,loader,items)){
                        missingStyles.add("GoldenSaga");details.add("GoldenSaga:missing_native_art_or_factory");
                    }
                    if(FeatureSettings.enabled(c,CollabOptions.FP_CHISA))
                        ensureStyle(c,loader,items,"Chisa","21",missingStyles,details);
                    if(FeatureSettings.enabled(c,CollabOptions.FP_LTY))
                        ensureStyle(c,loader,items,"LTYIPAnimation","19",missingStyles,details);
                    report(module,c,"fingerprint_capabilities",details.isEmpty()?"native_items_valid":String.join(",",details));
                    for(Object item:items){
                        String label=fingerprintLabel(c,item);
                        if(label!=null)set(item,label,"fingerprintAnimName");
                    }
                    // Keep list completeness separate from boolean selector qualifications;
                    // subsequent renderer checks must not erase a missing-style diagnosis.
                    report(module,c,"fingerprint_list",missingStyles.isEmpty()?"native_list_ready":"native_list_incomplete:"+String.join(",",missingStyles));
                    return items;
                },listMethod.getParameterTypes());
            }
        }
        if(count>0)deoptimizeFingerprintCallers(module,loader,service);
        // The service gates select the OEM renderer's existing frame arrays for flags 16/20.
        // No guessed bitmap paths, drawable IDs, or persistent animation selections are written.
        return count;
    }
    private static void ensureStyle(Context c,ClassLoader loader,List<Object> items,String name,String flag,
                                    List<String> missing,List<String> details){
        String issue=FingerprintCandidates.ensure(c,loader,items,name,flag);
        if(issue!=null){missing.add(name);details.add(name+":"+issue);}
    }
    private static int fingerprintMatrixScopes(AugmentModule module,ClassLoader loader,boolean service){
        if(service){
            int count=matrixScope(module,loader,"com.fingerprint.sensorservice.view.FloatWindowAnimalView",
                    "setAuthAnimalBackground",new Class<?>[]{String.class},0);
            return count+matrixScope(module,loader,"com.fingerprint.sensorservice.view.FloatWindowSensorView",
                    "setSensorViewIconForRedMagic",new Class<?>[]{boolean.class,int.class,String.class},2);
        }
        int count=matrixScope(module,loader,FP_PROCESS,"createForceMatrixAnimation",
                new Class<?>[]{Context.class,boolean.class},-1);
        count+=methods(module,loader,"com.zte.fingerprint.theme.FingerprintAnimStyle","getName",String.class,1,"",chain->{
            Context c=context(chain.getThisObject(),chain.getArgs());
            String label=fingerprintLabel(c,chain.getThisObject());
            return label==null?chain.proceed():label;
        },new Class<?>[]{Context.class});
        return count;
    }
    private static int matrixScope(AugmentModule module,ClassLoader loader,String owner,String method,Class<?>[] args,int flagIndex){
        Method target=exactMethod(loader,owner,method,flagIndex<0,args);
        boolean compatible=target!=null&&(flagIndex<0
                ?target.getReturnType().getName().equals("com.zte.fingerprint.theme.FingerprintAnimStyle")
                :target.getReturnType()==void.class);
        if(!compatible){
            module.logFeatureInfo("FP_MATRIX_UNAVAILABLE "+owner+"."+method+";native_preserved=true");
            return 0;
        }
        return methods(module,loader,target.getDeclaringClass().getName(),method,target.getReturnType(),args.length,"",chain->{
            boolean previous=MATRIX_FINGERPRINT.get();
            MATRIX_FINGERPRINT.set(flagIndex<0||"16".equals(chain.getArg(flagIndex)));
            try{return chain.proceed();}finally{MATRIX_FINGERPRINT.set(previous);}
        },args);
    }
    private static String fingerprintLabel(Context c,Object item){
        if(item==null||NATIVE_FINGERPRINT.get())return null;
        if(FingerprintCandidates.is(item,"WutheringWaves")&&FeatureSettings.enabled(c,CollabOptions.FP_CHUN))return "椿 · 鸣潮";
        if(GoldFingerprintHook.FLAG.equals(field(item,"fingerprintStyleFlag")))return GoldFingerprintHook.NAME;
        return null;
    }
    private static Method fingerprintListMethod(ClassLoader loader,int argc){
        try{
            Class<?>[] parameters=argc==1?new Class<?>[]{Context.class}:new Class<?>[]{Context.class,
                    Class.forName("com.zte.fingerprint.model.PhoneInfo",false,loader),boolean.class,String.class,boolean.class,boolean.class};
            Method method=exactMethod(loader,FP_PROCESS,"getAllFpAnim",true,parameters);
            if(method==null)return null;
            Class<?> result=method.getReturnType();
            return result==ArrayList.class||result==List.class?method:null;
        }catch(ReflectiveOperationException|LinkageError absent){return null;}
    }
    private static void deoptimizeFingerprintCallers(AugmentModule module,ClassLoader loader,boolean service){
        // These are the direct callers (and their list/playback entry points) in the supplied
        // Android 16 APKs. Re-evaluate the tiny static gates even when ART has inlined them.
        String[][] targets=service?new String[][]{
                {"com.fingerprint.sensorservice.view.FloatWindowAnimalView","setAuthAnimalBackground"},
                {"com.fingerprint.sensorservice.view.FloatWindowSensorView","setSensorViewIconForRedMagic","updateSensorViewIconForStyle"},
                {"com.fingerprint.sensorservice.view.FloatWindowManager","setAnimalByStyle"}
        }:new String[][]{
                {FP_PROCESS,"getAllFpAnim","createAllFpAnim","createAnimationInstances","createForceMatrixAnimation","addRedMagicAnimations","addNonRedMagicAnimations"},
                {"com.zte.fingerprint.theme.normal.FlameCipher","createAnimation"},
                {"com.zte.fingerprint.theme.FingerprintAnimStyle","playAnimation"},
                {"com.zte.fingerprint.theme.StyleFlag","getAnimStyleName"}
        };
        for(String[] target:targets)try{
            for(java.lang.reflect.Method method:Class.forName(target[0],false,loader).getDeclaredMethods())
                for(int i=1;i<target.length;i++)if(method.getName().equals(target[i])&&!DEOPTIMIZED.contains(method)){
                    if(module.deoptimize(method))DEOPTIMIZED.add(method);
                }
        }catch(ClassNotFoundException absent){/* Optional on older ROMs. */}
        catch(LinkageError|RuntimeException unavailable){module.logFeatureError("FP_DEOPT "+target[0],unavailable);}
    }
    private static int fingerprintGate(AugmentModule module,ClassLoader loader,String type,String name,String key,
                                       boolean separateGold,Set<Method> installed){
        Method method=predicate(loader,type,name);
        if(method==null||!installed.add(method))return 0;
        return methods(module,loader,method.getDeclaringClass().getName(),name,boolean.class,0,"",chain->{
            if(NATIVE_FINGERPRINT.get())return chain.proceed();
            Context c=context(chain.getThisObject(),chain.getArgs());
            if(c==null)return chain.proceed();
            if(separateGold&&key.equals(CollabOptions.FP_GOLD)){
                if(GoldFingerprintHook.scoped())return true;
                // On a native GOLDEN SAGA variant, TTYE wins before WutheringWaves unless
                // it is suppressed for this matrix call only. Never change normal flame (20).
                if(MATRIX_FINGERPRINT.get()&&FeatureSettings.enabled(c,CollabOptions.FP_CHUN))return false;
                return chain.proceed();
            }
            if(!FeatureSettings.enabled(c,key))return chain.proceed();
            if(!separateGold&&key.equals(CollabOptions.FP_CHUN)
                    &&"gold".equals(CollabPolicy.fingerprintBranch(true,FeatureSettings.enabled(c,CollabOptions.FP_GOLD))))return false;
            report(module,c,"fingerprint",type.startsWith("com.fingerprint.sensorservice.")?"native_renderer_qualified":"native_selector_qualified");
            return true;
        });
    }
    private static boolean fingerprintEnabled(Context c){return FeatureSettings.enabled(c,CollabOptions.FP_CHISA)||FeatureSettings.enabled(c,CollabOptions.FP_CHUN)
            ||FeatureSettings.enabled(c,CollabOptions.FP_FIGHTING)||FeatureSettings.enabled(c,CollabOptions.FP_GOLD)||FeatureSettings.enabled(c,CollabOptions.FP_LTY);}

    private static int charging(AugmentModule module,ClassLoader loader){
        // Do not force isRedmagicConfigCustom: each frame is replaced only after a successful decode.
        // Keeping this native predicate untouched guarantees the original drawable path on failure.
        int count=0;
        for(int argc:new int[]{7,8})count+=methods(module,loader,CHARGE,"getChargeBitmapByIndex",Bitmap.class,argc,CollabOptions.CHARGING,chain->{
            List<Object> args=chain.getArgs();Context c=context(chain.getThisObject(),args);
            if(!(args.get(0) instanceof Integer)||!(args.get(1) instanceof Resources)||!(args.get(5) instanceof Boolean)||!(args.get(6) instanceof Integer))return chain.proceed();
            // The 8-argument OEM overload also draws layered middle/bottom animations; leave them intact.
            if(args.size()==8&&args.get(7)!=null)return chain.proceed();
            int index=(Integer)args.get(0),style=FeatureSettings.integer(c,CollabOptions.CHARGING_STYLE,0,0,1);
            String filename=CollabPolicy.chargeFilename(index,(Boolean)args.get(5),(Integer)args.get(6),style);
            if(filename==null)return chain.proceed();
            File file=new File(CollabPolicy.CHARGE_DIRECTORY,filename);
            BitmapFactory.Options options=args.get(4) instanceof BitmapFactory.Options?(BitmapFactory.Options)args.get(4):null;
            // A bounds-only request deliberately returns no bitmap; it is not a broken frame.
            if(options!=null&&options.inJustDecodeBounds)return chain.proceed();
            CollabChargingFrame.Result<Bitmap> result=decodeFrame(file,options);
            reportCharging(module,c,result,style,(Boolean)args.get(5),(Integer)args.get(6));
            return result.bitmap==null?chain.proceed():result.bitmap;
        });
        return count;
    }
    private static CollabChargingFrame.Result<Bitmap> decodeFrame(File file,BitmapFactory.Options options){
        return CollabChargingFrame.load(file,new CollabChargingFrame.Decoder<Bitmap>(){
            public CollabChargingFrame.Bounds bounds(java.io.InputStream input){
                BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;
                BitmapFactory.decodeStream(input,null,bounds);
                return new CollabChargingFrame.Bounds(bounds.outWidth,bounds.outHeight);
            }
            public Bitmap decode(java.io.InputStream input){return BitmapFactory.decodeStream(input,null,options);}
        });
    }
    private static void reportCharging(AugmentModule module,Context context,CollabChargingFrame.Result<Bitmap> result,int style,boolean fast,int plug){
        if(context==null||!CHARGING_REPORTER.publish(result.reason,android.os.SystemClock.elapsedRealtime()))return;
        String value=result.diagnostic(style,fast,plug);
        FeatureSettings.diagnostic(context,"ls_augment_collab_charging_runtime",value);
        // A later good frame must not erase the representative failure in a partial sequence.
        if(result.reason!=CollabChargingFrame.Reason.READY)
            FeatureSettings.diagnostic(context,"ls_augment_collab_charging_last_failure",value);
        module.logFeatureInfo("COLLAB charging "+value);
    }
    private static void report(AugmentModule module,Context context,String feature,String value){
        // Persist state changes independently of one-time log deduplication. Missing
        // frame names share one state so an absent sequence cannot flood the provider.
        String category=value.startsWith("missing_or_invalid_frame:")?"missing_or_invalid_frame":value;
        if(context!=null&&!category.equals(DIAGNOSTIC_STATE.put(feature,category)))
            FeatureSettings.diagnostic(context,"ls_augment_collab_"+feature+"_runtime",category);
        String key=feature+":"+category;
        if(LOGGED.size()<128&&LOGGED.add(key))module.logFeatureInfo("COLLAB "+feature+" "+value);
    }
}
