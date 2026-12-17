"""Exercise actual scene click/show hook wiring with the native close callback and no host singleton."""
from pathlib import Path
import importlib.util
import os
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / 'android/app/src/main/java/ls/augment/com/hook'
spec = importlib.util.spec_from_file_location('panel_fixture', ROOT / 'tools/test-island-panel-runtime.py')
fixture = importlib.util.module_from_spec(spec)
spec.loader.exec_module(fixture)
files = dict(fixture.FILES)
files['android/telecom/TelecomManager.java']='''package android.telecom;
public class TelecomManager {
 public boolean active,denyQuery,denyShow;public int queries,showAttempts,opens;
 public boolean isInCall(){queries++;if(denyQuery)throw new SecurityException();return active;}
 public void showInCallScreen(boolean dialpad){showAttempts++;if(denyShow)throw new SecurityException();opens++;}
}'''
files['android/Manifest.java']='package android;public class Manifest{public static class permission{public static final String READ_PHONE_STATE="android.permission.READ_PHONE_STATE";}}'
files['android/content/pm/PackageManager.java']='package android.content.pm;public class PackageManager{public static final int PERMISSION_GRANTED=0,PERMISSION_DENIED=-1;}'
files['android/content/Context.java']='''package android.content;
public class Context {
 public android.telecom.TelecomManager telecom=new android.telecom.TelecomManager();
 public Intent launched;public int launches,permission=android.content.pm.PackageManager.PERMISSION_GRANTED;
 public int checkSelfPermission(String name){if(!android.Manifest.permission.READ_PHONE_STATE.equals(name))throw new AssertionError(name);return permission;}
 public <T>T getSystemService(Class<T> t){return t.cast(telecom);}
 public void startActivity(Intent i){launched=i;launches++;}
}'''
files['android/content/Intent.java']='package android.content;public class Intent{}'
files['com/zte/feature/dynamicisland/DynamicPermanentIsland.java'] = '''package com.zte.feature.dynamicisland;
public class DynamicPermanentIsland extends android.view.View {
 public android.content.Intent createIntent(){return null;}public int mCurState=1;public android.view.View panel=new android.view.View();
 public android.view.View getPanelIsland(){return panel;}
 public static boolean visible(int state){return state==1;}
}'''
files['com/zte/feature/dynamicisland/PermanentIslandManager.java'] = '''package com.zte.feature.dynamicisland;
import android.view.*;import android.content.Intent;
public class PermanentIslandManager {
 public interface Callback {
  void onPermanentIslandPanelCloseAnimationStart();
  void onPermanentIslandPanelCloseAnimationEnd(DynamicPermanentIsland island,boolean remove,boolean disposable);
 }
 public static class Factory {public Callback mCallback;Factory(Callback c){mCallback=c;}}
 public static class Animation {public Factory mPermanentAnimation;public int closes;Animation(Callback c){mPermanentAnimation=new Factory(c);}
  public void startPermanentPanelCloseAnimation(DynamicPermanentIsland i,boolean r,boolean d){closes++;mPermanentAnimation.mCallback.onPermanentIslandPanelCloseAnimationStart();}}
 public View mDynamicIslandPanelRoot,mDynamicIslandRoot=new View();
 public ViewGroup mDynamicPermanentContainer=new ViewGroup();public View mDynamicPanelBg=new View();public DynamicPermanentIsland mCallIsland,mFlashlightIsland;
 public ViewGroup mDynamicPanelContainer=new ViewGroup();public Object mWindowManager=new Object(),mParams=new Object();
 public boolean mDynamicPanelShowing,mDynamicPanelClosing,mAnimProcessing,mPriorityProcessing,mOnKeyguard,throttled;
 public DynamicPermanentIsland selected=new DynamicPermanentIsland(),mTempIsland;
 public Animation mDynamicAnimation;public int opens,originalClicks,originalEnds,heights;
 public DynamicPermanentIsland getPermanentIsland(){return selected;}
 public int throttleChecks;public boolean forceNotClick(){throttleChecks++;return throttled;}
 public void onClick(){originalClicks++;}
 public void onLongClick(){showPermanentPanelIsland();}
 public void showPermanentPanelIsland(){if(mAnimProcessing||mPriorityProcessing||mDynamicPanelShowing)return;
  opens++;mDynamicPanelShowing=true;mDynamicPanelContainer.addView(selected.panel);}
 public void updateDynamicWindowHeightParams(boolean expanded){if(!expanded)heights++;}
 public void removePermanentIslandInner(DynamicPermanentIsland island){}
}
'''
# The real callback contract is implemented by the manager, including inherited fields/methods.
files['com/zte/feature/dynamicisland/SceneManager.java'] = '''package com.zte.feature.dynamicisland;
import android.view.View;import android.content.Intent;
public class SceneManager extends PermanentIslandManager implements PermanentIslandManager.Callback {
 public SceneManager(){mDynamicAnimation=new Animation(this);}
 public void onPermanentIslandPanelCloseAnimationStart(){mDynamicPanelClosing=true;}
 public void onPermanentIslandPanelCloseAnimationEnd(DynamicPermanentIsland island,boolean remove,boolean disposable){
  originalEnds++;mDynamicPanelShowing=false;mDynamicPanelClosing=false;
  mDynamicPanelContainer.removeAllViews();mDynamicIslandPanelRoot.setVisibility(View.GONE);
 }
 public void end(DynamicPermanentIsland island){mDynamicAnimation.mPermanentAnimation.mCallback.onPermanentIslandPanelCloseAnimationStart();
  mDynamicAnimation.mPermanentAnimation.mCallback.onPermanentIslandPanelCloseAnimationEnd(island,false,false);}
}
'''
files['ls/augment/com/hook/AugmentModule.java'] = '''package ls.augment.com.hook;
import java.lang.reflect.*;import java.util.*;
class AugmentModule {
 interface Interceptor {Object intercept(Chain chain)throws Throwable;}
 static class Chain {final Object owner;final Method method;Chain(Object o,Method m){owner=o;method=m;}
  Object getThisObject(){return owner;}List<Object> getArgs(){return List.of();}
  Object proceed()throws Throwable{return proceed(new Object[0]);}Object proceed(Object[] args)throws Throwable{try{return method.invoke(owner,args);}catch(InvocationTargetException e){throw e.getCause();}}}
 class Builder {final Method method;Interceptor handler;Builder(Method m){method=m;}
  Builder intercept(Interceptor i){handler=i;return this;}}
 final Map<Method,Interceptor> hooks=new HashMap<>();
 Builder prepareFeatureHook(Method m,String id,boolean b){return new Builder(m);}
 void registerFeatureHook(Builder b){hooks.put(b.method,b.handler);}
 void logFeatureError(String stage,Throwable error){throw new AssertionError(stage,error);}
 void run(Object owner,String method)throws Throwable{
  Method m=com.zte.feature.dynamicisland.PermanentIslandManager.class.getMethod(method);
  Interceptor i=hooks.get(m);Chain c=new Chain(owner,m);if(i==null)c.proceed(new Object[0]);else i.intercept(c);}
}'''
files['ls/augment/com/hook/FeatureRuntimeLog.java'] = '''package ls.augment.com.hook;
class FeatureRuntimeLog {static void event(String s,String d){}static String failure(Throwable e){return e.toString();}}'''
files['ls/augment/com/hook/NativeIslandMedia.java']='''package ls.augment.com.hook;
class NativeIslandMedia {
 boolean available=true;int submissions;
 enum OpenResult { HANDLED, OEM, EXPAND }
 OpenResult openSource(){if(!available)return OpenResult.OEM;submissions++;return OpenResult.HANDLED;}
}'''
files['ls/augment/com/hook/DuoNotificationCards.java']='package ls.augment.com.hook;class DuoNotificationCards{static Object selected;static int opens;static boolean expandOrdinarySelection(Object m){if(selected!=m)return false;opens++;return true;}}'
source = (SOURCE / 'NativeIslandScenes.java').read_text('utf-8')
methods = '\n'.join(fixture.method(source, marker) for marker in (
    'private static int installPanelClicks(', 'private NativeIslandMedia.OpenResult openMediaSource(', 'private boolean tryOpenCallScreen(', 'private boolean preparePanelExpansion(', 'private void closeOrdinaryPanel('))
methods += '\n'+source[source.index('    private static final java.util.regex.Pattern CALL_TIMER'):source.index('    private static void installCallText')]
files['ls/augment/com/hook/NativeIslandScenes.java'] = '''package ls.augment.com.hook;
import java.lang.reflect.*;import android.view.*;import android.Manifest;import android.content.Intent;import android.content.pm.PackageManager;import android.telecom.TelecomManager;import ls.augment.com.NativeIslandSceneOptions;import static ls.augment.com.hook.SystemUiAdapter.*;
class NativeIslandScenes {
 static final ThreadLocal<Boolean> sourceClick=ThreadLocal.withInitial(()->false);
 static final String OEM="com.zte.feature.dynamicisland.";static NativeIslandScenes selected;
 final android.content.Context context=new android.content.Context();final Object permanent;final Method visibleState;Object completed;boolean enabled=true,closed;int changed;String diagnostic;
 NativeIslandScenes(com.zte.feature.dynamicisland.PermanentIslandManager m)throws Exception{
  permanent=m;completed=m.selected;visibleState=m.selected.getClass().getMethod("visible",int.class);selected=this;}
 Object media; NativeIslandMedia mediaBridge=new NativeIslandMedia();
 boolean enhancing(String scene){return enabled&&scene.equals("media");}
 boolean usable(){return selected==this&&enabled&&!closed;}
 View completedPanel(Object island){return island==completed&&enabled?(View)field(island,"panel"):null;}
 void scheduleChanged(){if(!closed)changed++;}void report(String s){diagnostic=s;}
 void closePanel(){closeOrdinaryPanel();}static String reason(Throwable e){return e.toString();}
 static int install(AugmentModule m){return installPanelClicks(m,NativeIslandScenes.class.getClassLoader());}
 // METHODS
}
'''.replace('// METHODS', methods)
for name in ['IslandPanelGuard', 'NativeIslandPanelCompat', 'NativeIslandSceneContract']:
    files[f'ls/augment/com/hook/{name}.java'] = (SOURCE / f'{name}.java').read_text('utf-8')
files['ls/augment/com/NativeIslandSceneOptions.java'] = (SOURCE.parent / 'NativeIslandSceneOptions.java').read_text('utf-8')
files['ls/augment/com/EnhancementOption.java'] = 'package ls.augment.com;public class EnhancementOption {public static EnhancementOption internal(String k,String d,java.util.function.UnaryOperator<String> v){return new EnhancementOption();}public static EnhancementOption toggle(String...a){return new EnhancementOption();}}'
files['ls/augment/com/NativeFeatureGroups.java'] = 'package ls.augment.com;public class NativeFeatureGroups {public static class Feature {public Feature(String a,String b,String c,String[] d,String e,String f,Feature[] g){}}}'
for name in ['RecorderIsland','FlashlightIsland','CountDownIsland','MediaIsland','CallIsland','FaceDetectIsland','MeetingIsland','AIIsland','AIMemIsland']:
    files[f'com/zte/feature/dynamicisland/islands/{name}.java'] = f'package com.zte.feature.dynamicisland.islands;public class {name} extends com.zte.feature.dynamicisland.DynamicPermanentIsland {{}}'
files['com/zte/feature/dynamicisland/islands/ChildRecorder.java'] = 'package com.zte.feature.dynamicisland.islands;public class ChildRecorder extends RecorderIsland {}'
files['ls/augment/com/hook/TestNativePanelEntry.java'] = '''package ls.augment.com.hook;
import com.zte.feature.dynamicisland.*;import android.view.*;import android.content.Intent;import java.lang.reflect.*;
public class TestNativePanelEntry {
 static int checks;static void check(boolean value,String label){checks++;if(!value)throw new AssertionError(label);}
 static class Fixture {final SceneManager manager=new SceneManager();final NativeIslandScenes scenes;
  final AugmentModule module=new AugmentModule();Fixture()throws Exception{
   scenes=new NativeIslandScenes(manager);check(NativeIslandScenes.install(module)==3,"click, long press and show installed");}
  void click()throws Throwable{module.run(manager,"onClick");}
  void show()throws Throwable{module.run(manager,"showPermanentPanelIsland");}
  void end(){manager.end(manager.selected);}}
 static class StockCall extends com.zte.feature.dynamicisland.islands.CallIsland {
  final Intent source;int requests;
  StockCall(Intent source){this.source=source;}
  public Intent createIntent(){requests++;return source;}
 }
 static Fixture ordinaryCall(StockCall call)throws Exception{
  Fixture f=new Fixture();f.manager.mDynamicPanelBg=null;f.scenes.completed=null;
  f.manager.selected=call;f.manager.mCallIsland=call;f.scenes.context.telecom.active=true;return f;
 }
 static void checkCallFallback()throws Throwable{
  for(String failure:new String[]{"permission","query","show","no_call","no_service"}){
   StockCall call=new StockCall(new Intent());Fixture f=ordinaryCall(call);
   android.content.Context context=f.scenes.context;android.telecom.TelecomManager telecom=context.telecom;
   switch(failure){
    case "permission":context.permission=android.content.pm.PackageManager.PERMISSION_DENIED;break;
    case "query":telecom.denyQuery=true;break;
    case "show":telecom.denyShow=true;break;
    case "no_call":telecom.active=false;break;
    case "no_service":context.telecom=null;break;
   }
   f.click();
   check(context.launched==call.source&&context.launches==1&&call.requests==1,"exact native call source once: "+failure);
   check(f.manager.originalClicks==0&&f.manager.throttleChecks==1&&telecom.opens==0,"single guarded fallback: "+failure);
   int expectedQueries=failure.equals("permission")||failure.equals("no_service")?0:1;
   check(telecom.queries==expectedQueries&&telecom.showAttempts==(failure.equals("show")?1:0),"telecom attempts: "+failure);
   f.manager.throttled=true;f.click();f.manager.throttled=false;f.manager.mOnKeyguard=true;f.click();
   f.manager.mOnKeyguard=false;f.manager.selected.mCurState=0;f.click();
   check(call.requests==1&&context.launches==1&&telecom.queries==expectedQueries,"throttled, locked or hidden fallback: "+failure);
  }
  StockCall call=new StockCall(null);Fixture f=ordinaryCall(call);
  f.scenes.context.permission=android.content.pm.PackageManager.PERMISSION_DENIED;f.click();
  check(call.requests==1&&f.scenes.context.launches==0&&f.manager.originalClicks==0,"missing native source safely consumes click");
  call=new StockCall(new Intent());f=ordinaryCall(call);f.click();
  check(f.scenes.context.telecom.opens==1&&call.requests==0&&f.scenes.context.launches==0,"successful telecom route has no second launch");
  f=new Fixture();f.manager.mDynamicPanelBg=null;f.scenes.completed=null;
  Intent source=new Intent();
  f.manager.selected=new DynamicPermanentIsland(){public Intent createIntent(){return source;}};
  f.scenes.context.permission=android.content.pm.PackageManager.PERMISSION_DENIED;f.click();
  check(f.scenes.context.launches==0,"unknown unrelated scene does not get a source route");
  f.manager.mCallIsland=f.manager.selected;f.click();
  check(f.scenes.context.launched==source,"manager-identified call with different OEM class falls back to its own intent");
 }
 public static void main(String[] args)throws Throwable {
  checkCallFallback();
  for(boolean complete:new boolean[]{true,false}){
   Fixture player=new Fixture();
   player.scenes.media=player.manager.selected=new com.zte.feature.dynamicisland.islands.MediaIsland(){};
   player.scenes.completed=complete?player.scenes.media:null;
   player.module.run(player.manager,"onLongClick");
   check(player.scenes.mediaBridge.submissions==1&&player.manager.opens==0&&player.manager.originalClicks==0,
     "ordinary media long press must send its real session activity even if createIntent is null");
   if(complete){player.click();check(player.manager.opens==1&&player.scenes.mediaBridge.submissions==1,"tap must still expand");}
  }
  for(String block:new String[]{"locked","hidden","animating","closing","priority","other","off","closed","detached"}){
   Fixture player=new Fixture();
   player.scenes.media=player.manager.selected=new com.zte.feature.dynamicisland.islands.MediaIsland();
   player.scenes.completed=player.scenes.media;
   switch(block){
    case "locked":player.manager.mOnKeyguard=true;break;
    case "hidden":player.manager.selected.mCurState=0;break;
    case "animating":player.manager.mAnimProcessing=true;break;
    case "closing":player.manager.mDynamicPanelClosing=true;break;
    case "priority":player.manager.mPriorityProcessing=true;break;
    case "other":player.manager.selected=new com.zte.feature.dynamicisland.islands.MediaIsland();break;
    case "closed":player.scenes.closed=true;break;
    case "off":player.scenes.enabled=false;break;
    case "detached":player.manager.mDynamicPermanentContainer=null;break;
   }
   player.module.run(player.manager,"onLongClick");
   check(player.scenes.mediaBridge.submissions==0,"media long press must recheck "+block);
  }
  for(SceneManager unexpected:new SceneManager[]{
      new SceneManager(){public String mDynamicPermanentContainer="unknown";},
      new SceneManager(){public int mOnKeyguard=1;}}){
   AugmentModule hooks=new AugmentModule();NativeIslandScenes.install(hooks);
   NativeIslandScenes owner=new NativeIslandScenes(unexpected);
   owner.media=owner.completed=unexpected.selected=new com.zte.feature.dynamicisland.islands.MediaIsland();
   hooks.run(unexpected,"onLongClick");
   check(unexpected.opens==1&&owner.mediaBridge.submissions==0,"unknown field signature must retain OEM long press");
   check(owner.diagnostic!=null&&owner.diagnostic.contains("media_source_contract"),"missing field was not diagnosed");
  }
  Fixture launcher=new Fixture();
  launcher.scenes.media=launcher.manager.selected=new com.zte.feature.dynamicisland.islands.MediaIsland(){
   public Intent createIntent(){return new Intent();}
  };
  launcher.scenes.completed=null;launcher.scenes.mediaBridge.available=false;
  launcher.module.run(launcher.manager,"onLongClick");
  check(launcher.manager.originalClicks==1&&launcher.manager.opens==0,"verified native launcher must not depend on panel buttons");
  Fixture missing=new Fixture();
  missing.scenes.media=missing.manager.selected=new com.zte.feature.dynamicisland.islands.MediaIsland();
  missing.scenes.completed=missing.scenes.media;missing.scenes.mediaBridge.available=false;
  missing.module.run(missing.manager,"onLongClick");
  check(missing.manager.opens==1&&missing.scenes.mediaBridge.submissions==0,"unavailable source falls back to native panel");
  check("00:26".equals(NativeIslandScenes.callTimer("00:26 callState: 3")),"compact phone text leaked callState");
  check("1:02:59".equals(NativeIslandScenes.callTimer("1:02:59  callState: 12")),"hour-long call truncated");
  for(String label:new String[]{"00:26","00:26 来电","联系人 callState: 3","01:99 callState: 3","正在通话", ""})
   check(label.equals(NativeIslandScenes.callTimer(label)),"native label modified");
  check(NativeIslandScenes.callTimer(null)==null,"null timer changed");
  SceneManager raw=new SceneManager();raw.showPermanentPanelIsland();boolean crashed=false;
  try{raw.end(raw.selected);}catch(NullPointerException expected){crashed=true;}
  check(crashed,"reported null-root close reproduced without the fix");
  Fixture f=new Fixture();f.click();
  check(f.manager.opens==1&&f.manager.originalClicks==0,"enhanced click opens OEM panel");
  check(IslandPanelGuard.owns(f.manager,f.manager.selected),"scene route must register ownership without active host");
  check(Proxy.isProxyClass(f.manager.mDynamicAnimation.mPermanentAnimation.mCallback.getClass()),"bridge installed before native animation");
  f.end();check(f.manager.originalEnds==0&&f.manager.heights==1,"direct native callback closes safely without manager hook");
  check(!f.manager.mDynamicPanelShowing&&!f.manager.mDynamicPanelClosing&&f.manager.selected.panel.parent==null,"panel detached and close flags cleared");
  check(f.scenes.changed==1,"scene state refresh scheduled after close");
  f.click();f.click();check(f.manager.opens==2,"repeat click does not reopen an expanded panel");
  f.end();check(f.manager.heights==2&&f.scenes.changed==2,"second expansion has one close completion");
  f.show();f.end();check(f.manager.heights==3,"OEM show entry including long press is also protected");
  f=new Fixture();f.show();check(IslandPanelGuard.owns(f.manager,f.manager.selected),"show entry prepares before any click");f.end();
  f=new Fixture();f.click();DynamicPermanentIsland old=f.manager.selected;
  f.manager.selected=new DynamicPermanentIsland();f.manager.end(old);
  check(f.manager.mDynamicPanelShowing&&f.manager.heights==0,"late close does not collapse a replacement scene");
  f=new Fixture();f.click();f.scenes.closed=true;NativeIslandScenes.selected=null;f.end();
  check(f.manager.originalEnds==0&&f.manager.heights==1&&f.scenes.changed==0,"callback stays safe after scene host release");
  f=new Fixture();f.manager.mDynamicAnimation.mPermanentAnimation=null;f.click();
  check(f.manager.opens==0&&f.manager.originalClicks==1,"missing callback keeps original click behavior");
  check(f.scenes.diagnostic.contains("animation_callback_bridge"),"specific missing capability recorded");
  f.show();check(f.manager.opens==0,"missing bridge cannot open an enhanced panel through OEM show");
  f=new Fixture();f.scenes.completed=null;f.click();
  check(f.manager.originalClicks==1&&!IslandPanelGuard.owns(f.manager,f.manager.selected),"unmodified scene remains native");
  f.show();check(f.manager.opens==1&&!IslandPanelGuard.owns(f.manager,f.manager.selected),"unmodified native show remains native");
  f=new Fixture();f.scenes.enabled=false;f.click();check(f.manager.originalClicks==1,"disabled enhancement remains native");
  f=new Fixture();f.manager.mOnKeyguard=true;f.click();check(f.manager.originalClicks==1,"lock screen retains original click");
  f=new Fixture();f.manager.selected.mCurState=0;f.click();check(f.manager.originalClicks==1,"hidden scene retains original click");
  f=new Fixture();f.manager.throttled=true;f.click();check(f.manager.opens==0&&!IslandPanelGuard.owns(f.manager,f.manager.selected),"native throttle retained");
  f=new Fixture();f.manager.mAnimProcessing=true;f.click();check(f.manager.opens==0&&!IslandPanelGuard.owns(f.manager,f.manager.selected),"animation in progress does not acquire a new owner");
  f=new Fixture();SceneManager foreign=new SceneManager();f.module.run(foreign,"onClick");
  check(foreign.originalClicks==1&&!IslandPanelGuard.owns(foreign,foreign.selected),"other manager untouched");
  f=new Fixture();f.manager.mDynamicIslandPanelRoot=new View();f.click();f.end();
  check(f.manager.originalEnds==1&&f.manager.mDynamicIslandPanelRoot.visibility==View.GONE,"real fullscreen root retains native close");
  f=new Fixture();f.manager.mDynamicPanelBg=null;f.click();check(f.manager.opens==1 && f.manager.throttleChecks==1,"ordinary panel consumed native throttle twice");
  f=new Fixture();f.manager.mDynamicPanelBg=null;DuoNotificationCards.selected=f.manager;f.click();
  check(DuoNotificationCards.opens==1 && f.manager.throttleChecks==0,"owned notification lost its own click throttle");
  f=new Fixture();f.manager.mDynamicPermanentContainer=null;f.click();check(f.manager.originalClicks==0&&f.manager.opens==0,"detached compact container click deferred");
  f=new Fixture();f.manager.mDynamicPanelBg=null;f.scenes.completed=null;f.manager.mCallIsland=f.manager.selected;f.scenes.context.telecom.active=true;f.click();
  check(f.manager.originalClicks==0&&f.scenes.context.telecom.opens==1,"ordinary phone click with absent background returns to call");
  f.manager.throttled=true;f.click();f.manager.throttled=false;f.manager.mOnKeyguard=true;f.click();f.manager.mOnKeyguard=false;f.manager.selected.mCurState=0;f.click();
  check(f.scenes.context.telecom.opens==1,"throttled, locked or hidden call was opened");
  f=new Fixture();f.manager.mDynamicPanelBg=null;f.scenes.completed=null;
  f.manager.selected=new com.zte.feature.dynamicisland.islands.RecorderIsland(){public Intent createIntent(){return new Intent();}};f.click();
  check(f.scenes.context.launches==1 && f.manager.originalClicks==0,"known scene could not open its native source");
  f=new Fixture();f.click();old=f.manager.selected;IslandPanelGuard.withdrawing(f.manager,old);f.manager.selected=new DynamicPermanentIsland();
  f.manager.end(old);f.end();check(f.manager.originalEnds==0&&f.manager.heights==1 && !f.manager.mDynamicPanelShowing,"replacement after withdrawal reached null-root OEM callback");
  f=new Fixture();f.click();old=f.manager.selected;IslandPanelGuard.withdrawing(f.manager,old);f.manager.selected=new DynamicPermanentIsland();
  f.manager.selected.panel=null;f.manager.end(old);f.end();check(f.manager.originalEnds==0&&f.manager.heights==1,"detached replacement hit original null-root close");
  for(String name:new String[]{"RecorderIsland","FlashlightIsland","CountDownIsland","MediaIsland","CallIsland","FaceDetectIsland","MeetingIsland","AIIsland","AIMemIsland","ChildRecorder"}) {
   f=new Fixture();f.manager.selected=(DynamicPermanentIsland)Class.forName("com.zte.feature.dynamicisland.islands."+name).getConstructor().newInstance();
   f.scenes.completed=null;f.module.run(f.manager,"onLongClick");
   check(f.manager.opens==1&&IslandPanelGuard.owns(f.manager,f.manager.selected),"stock long press prepared: "+name);
   f.end();check(f.manager.originalEnds==0&&f.manager.heights==1,"stock ordinary close safe: "+name);
  }
  f=new Fixture();f.manager.selected=new com.zte.feature.dynamicisland.islands.RecorderIsland();f.scenes.completed=null;
  f.manager.selected.panel=null;f.click();check(f.manager.originalClicks==1&&!IslandPanelGuard.owns(f.manager,f.manager.selected),"stock scene without panel retains original click");
  f=new Fixture();f.click();f.scenes.completed=null;f.scenes.closePanel();f.scenes.closePanel();
  check(f.manager.mDynamicAnimation.closes==1,"disable/control-panel/sleep close cannot start duplicate native animations");
  f.end();check(!f.manager.mDynamicPanelShowing,"owned panel closes after enhancement is disabled");
  f=new Fixture();f.manager.showPermanentPanelIsland();f.scenes.closePanel();
  check(IslandPanelGuard.pending(f.manager,f.manager.selected),"forced close of a previously opened supplemented panel prepares its callback");f.end();
  f=new Fixture();f.scenes.completed=null;f.manager.showPermanentPanelIsland();f.scenes.closePanel();
  check(f.manager.mDynamicAnimation.closes==0,"unknown unowned panel retains its native lifecycle");
  System.out.println("PASS native scene panel entry: "+checks+" checks (no active host, no manager close hook, no device)");
 }
}'''
java = Path(os.environ.get('JAVA_HOME', 'C:/Program Files/Android/openjdk/jdk-21.0.8')) / 'bin'
suffix = '.exe' if os.name == 'nt' else ''
from island_panel_test_support import add_status_bar_support
add_status_bar_support(files)
with tempfile.TemporaryDirectory(prefix='duo-native-panel-entry-') as folder:
    folder = Path(folder)
    paths = []
    for name, data in files.items():
        path = folder / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(data, 'utf-8')
        paths.append(str(path))
    compile_cmd = [str(java / f'javac{suffix}'), '-encoding', 'UTF-8', '-d', str(folder), *paths]
    run_cmd = [str(java / f'java{suffix}'), '-cp', str(folder), 'ls.augment.com.hook.TestNativePanelEntry']
    subprocess.run(compile_cmd, check=True)
    subprocess.run(run_cmd, check=True)
    path = folder / 'ls/augment/com/hook/NativeIslandScenes.java'
    original = path.read_text('utf-8')
    for before, after, expected in [
        ('if (owner.preparePanelExpansion(owner.permanent)) {', 'if (true) {', 'scene route must register ownership'),
        ('if (owner != null && !owner.preparePanelExpansion(chain.getThisObject())) return null;', '', 'OEM show entry including long press is also protected'),
        ('context.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED',
         'false', 'exact native call source once: permission'),
        ('catch (SecurityException denied)', 'catch (IllegalArgumentException denied)', 'exact native call source once: query'),
    ]:
        assert before in original
        path.write_text(original.replace(before, after, 1), 'utf-8')
        subprocess.run(compile_cmd, check=True, capture_output=True)
        result = subprocess.run(run_cmd, capture_output=True, text=True)
        assert result.returncode and expected in result.stderr, result.stderr
        path.write_text(original, 'utf-8')
        print('PASS rejected regression:', expected)
