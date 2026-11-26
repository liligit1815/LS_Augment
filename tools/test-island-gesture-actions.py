"""Run real gesture hooks, source checks and panel dispatch with deterministic Android doubles."""
import ast,os,subprocess,tempfile
from pathlib import Path

ROOT=Path(__file__).resolve().parents[1]
SRC=ROOT/'android/app/src/main/java/ls/augment/com'
def definitions(name):
    path=ROOT/'tools'/name
    tree=ast.parse(path.read_text('utf-8'))
    scope={'__file__':str(path)}
    exec(compile(ast.Module(body=[n for n in tree.body if not isinstance(n,ast.With)],type_ignores=[]),str(path),'exec'),scope)
    return scope
ongoing=definitions('test-island-ongoing-notifications.py')['files']
panels=definitions('test-island-panel-interaction.py')['FILES']
files=dict(ongoing)
for name,value in panels.items():
    if name.startswith(('android/view/','android/widget/','android/webkit/','android/graphics/Matrix','android/os/Handler','android/os/SystemClock','android/os/Looper')) or name.endswith(('/SystemUiAdapter.java','/NativeIslandSceneContract.java','/IslandMessageControls.java','/IslandPanelInteraction.java')):
        files[name]=value
for name in list(files):
    if name.rsplit('/',1)[-1].startswith('Test'):del files[name]
files['android/view/View.java']=files['android/view/View.java'].replace('VISIBLE=0;','VISIBLE=0,GONE=8;').replace('public int getVisibility(){','public void setVisibility(int value){visibility=value;}public int getVisibility(){')
files['android/view/ViewGroup.java']=files['android/view/ViewGroup.java'].replace('dispatchTouchEvent(MotionEvent e){','dispatchTouchEvent(MotionEvent e){if(this instanceof com.zte.feature.dynamicisland.DynamicPermanentContainer||this instanceof com.zte.feature.dynamicisland.DynamicDisposableContainer)return (Boolean)ls.augment.com.hook.AugmentModule.instance.call(this,"onTouchEvent",e);')
files['android/app/Notification.java']=files['android/app/Notification.java'].replace('FLAG_ONGOING_EVENT=2,','FLAG_NO_CLEAR=32,FLAG_ONGOING_EVENT=2,')
files['android/service/notification/NotificationListenerService.java']=files['android/service/notification/NotificationListenerService.java'].replace('public boolean fail;', 'public boolean fail;public java.util.List<String> cancelled=new java.util.ArrayList<>();public void cancelNotification(String key){cancelled.add(key);}')
files['ls/augment/com/SystemUiOptions.java']=files['ls/augment/com/SystemUiOptions.java'].replace('public static final String ISLAND=', 'public static final String PREFIX="test_";public static final String ISLAND=')
files['ls/augment/com/hook/FeatureSettings.java']=files['ls/augment/com/hook/FeatureSettings.java'].replace('static boolean enabled', 'static Object generation=new Object();static Object snapshot(android.content.Context c){return generation;}static int integer(android.content.Context c,String k,int d,int min,int max){try{return Math.max(min,Math.min(max,Integer.parseInt(values.get(k))));}catch(Exception e){return d;}}static boolean enabled')
files['ls/augment/com/hook/DynamicIslandHook.java']='''package ls.augment.com.hook;class DynamicIslandHook{
static android.service.notification.NotificationListenerService listener;static android.service.notification.NotificationListenerService notificationSource(){return listener;}}'''
files['ls/augment/com/hook/DuoNotificationCards.java']='''package ls.augment.com.hook;class DuoNotificationCards{
static Object owned;static boolean ownsSurface(Object manager,Object view){return owned==view;}static IslandGestureActions.Target target;static IslandGestureActions.Target gestureTarget(Object manager){return target;}}'''
files['ls/augment/com/hook/NativeIslandHost.java']='''package ls.augment.com.hook;class NativeIslandHost{
static boolean ownsGestureSurface(Object manager,Object view){return false;}
static IslandGestureActions.Target gestureTarget(Object manager){return null;}}'''
files['ls/augment/com/hook/AugmentModule.java']='''package ls.augment.com.hook;import java.lang.reflect.*;import java.util.*;import android.view.*;
public class AugmentModule{
public static AugmentModule instance;public AugmentModule(){instance=this;}
interface Interceptor{Object run(Chain c)throws Throwable;}static class Builder{Method method;Interceptor callback;Builder(Method m){method=m;}Builder intercept(Interceptor c){callback=c;return this;}}
static class Chain{Object target;Method method;Object[] args;List<Interceptor> callbacks;int next;Chain(Object t,Method m,Object[] a,List<Interceptor> c,int n){target=t;method=m;args=a;callbacks=c;next=n;}
Object getThisObject(){return target;}List<Object> getArgs(){return Arrays.asList(args);}Object proceed()throws Throwable{return proceed(args);}
Object proceed(Object[] values)throws Throwable{if(next<callbacks.size())return callbacks.get(next).run(new Chain(target,method,values,callbacks,next+1));try{method.setAccessible(true);return method.invoke(target,values);}catch(InvocationTargetException e){throw e.getCause();}}}
Map<Method,List<Interceptor>> hooks=new HashMap<>();Builder prepareFeatureHook(Method m,String n,boolean b){return new Builder(m);}void registerFeatureHook(Builder b){hooks.computeIfAbsent(b.method,k->new ArrayList<>()).add(b.callback);}
public Object call(Object target,String name,Object...args){try{Method method=null;for(Class<?> c=target.getClass();c!=null&&method==null;c=c.getSuperclass())for(Method m:c.getDeclaredMethods())if(m.getName().equals(name)&&m.getParameterCount()==args.length){method=m;break;}
if(method==null)throw new NoSuchMethodException(name);Chain chain=new Chain(target,method,args,hooks.getOrDefault(method,List.of()),0);return chain.proceed();}catch(Throwable e){throw new RuntimeException(e);}}}
'''
files['com/zte/feature/dynamicisland/DynamicPermanentContainer.java']='''package com.zte.feature.dynamicisland;import android.view.*;import ls.augment.com.hook.AugmentModule;
public class DynamicPermanentContainer extends ViewGroup{
public interface ManagerCallback{void onSwipe(boolean left);}public ManagerCallback mCallback;
public boolean onTouchEvent(MotionEvent e){if(e.getActionMasked()==MotionEvent.ACTION_UP)AugmentModule.instance.call(mCallback,"onSwipe",true);return true;}}
'''
files['com/zte/feature/dynamicisland/PermanentIslandManager.java']='''package com.zte.feature.dynamicisland;import android.view.*;
public class PermanentIslandManager implements DynamicPermanentContainer.ManagerCallback,DynamicDisposableContainer.ManagerCallback{
public boolean mSwipeHide,mAnimProcessing,mDynamicPanelShowing=true,mDynamicPanelClosing,switchOnly;
public View mDynamicIslandRoot=new View(),mDynamicIslandPanelRoot=new View();public Object selected=new Object(),mTempIsland;
public int closes,mPanelGen;public boolean disposableOpening;public boolean isDisposableOpening(){return disposableOpening;}public void onSwipe(boolean left){if(!switchOnly&&!disposableOpening)mSwipeHide=true;}
public Object getPermanentIsland(){return selected;}public void hidePanelIsland(boolean remove){closes++;mDynamicPanelClosing=true;}
public ViewGroup mDynamicPermanentContainer=new ViewGroup();public View mDynamicIslandTouchHelper=new View();public android.os.Handler mHandler=new android.os.Handler(android.os.Looper.getMainLooper());public Runnable mIslandHideRunnable=()->mDynamicIslandRoot.visibility=View.GONE;
public void updateAddingIslandVisibility(DynamicPermanentIsland next,int count,boolean launcher){mDynamicPermanentContainer.children.add(next);selected=next;}
}
'''
files['com/zte/feature/dynamicisland/DynamicPermanentIsland.java']='package com.zte.feature.dynamicisland;public class DynamicPermanentIsland extends android.view.View{}'
files['com/zte/feature/dynamicisland/DynamicDisposableContainer.java']=files['com/zte/feature/dynamicisland/DynamicPermanentContainer.java'].replace('DynamicPermanentContainer','DynamicDisposableContainer')
for name in ('IslandGestureConfig',):files[f'ls/augment/com/{name}.java']=(SRC/f'{name}.java').read_text('utf-8')
for name in ('IslandGestureActions',):files[f'ls/augment/com/hook/{name}.java']=(SRC/'hook'/f'{name}.java').read_text('utf-8')
files['ls/augment/com/hook/GestureTest.java']=r'''package ls.augment.com.hook;
import android.app.*;import android.os.*;import android.view.*;import android.service.notification.*;import java.util.*;import ls.augment.com.*;import com.zte.feature.dynamicisland.*;
public class GestureTest{
static int checks;static AugmentModule module=new AugmentModule();static void check(boolean ok,String why){checks++;if(!ok)throw new AssertionError(why);}
static class ChildManager extends PermanentIslandManager{}
static StatusBarNotification note(String key,long time){var n=new StatusBarNotification(key,time,0);n.notification.flags=0;n.notification.extras.clear();n.notification.extras.put("title","Title");n.notification.extras.put("text","Body");return n;}
static class F{
android.content.Context context=new android.content.Context();Object owner=new Object();StatusBarNotification source=note("source",1);
NotificationListenerService listener=new NotificationListenerService();ChildManager manager=new ChildManager();DynamicPermanentContainer container=new DynamicPermanentContainer();ViewGroup panel=new ViewGroup();
IslandGestureActions.Target target;boolean current=true,done,retained=true;int hidden;
F(){Handler.reset();FeatureSettings.values.clear();FeatureSettings.values.put(SystemUiOptions.ISLAND,"1");for(String scene:List.of("notifications","ongoing","downloads","notification_count"))FeatureSettings.values.put("scene_"+scene,"1");
FeatureSettings.values.put(IslandGestureConfig.EXPANDED,"0");FeatureSettings.values.put(IslandGestureConfig.COMPACT,"0");FeatureSettings.values.put(IslandGestureConfig.PROTECT,"1");
ActivityManager.user=0;DynamicIslandHook.listener=listener;listener.values=new StatusBarNotification[]{source};container.mCallback=manager;panel.width=300;panel.height=200;target("notifications");IslandGestureActions.configure(context);}
void target(String scene){target=new IslandGestureActions.Target(owner,context,source,scene,()->current,()->hidden++);DuoNotificationCards.target=target;}
void mode(int value){FeatureSettings.values.put(IslandGestureConfig.EXPANDED,""+value);}
IslandGestureActions.Capture capture(){return IslandGestureActions.capture(target,true);}
void waitFor(IslandGestureActions.Capture c){IslandGestureActions.completeWhen(c,()->done,()->retained);}
void touch(int action,int pointers){MotionEvent e=new MotionEvent(action,150,100,SystemClock.now);e.pointers=pointers;module.call(container,"dispatchTouchEvent",e);}
void end(){IslandPanelInteraction.release(owner);IslandGestureActions.release(owner);current=false;}
void bind(){IslandPanelInteraction.bind(owner,manager,manager.selected,panel,false,null,()->target);}
void event(int action,float x,float y){module.call(panel,"dispatchTouchEvent",new MotionEvent(action,x,y,SystemClock.now));}
void up(){event(0,150,140);Handler.advance(90);event(2,150,80);Handler.advance(60);event(1,150,50);}
void closed(){manager.mDynamicPanelShowing=false;manager.mDynamicPanelClosing=false;Handler.advance(40);}
}
public static void main(String[] args){int hooks=IslandGestureActions.install(module,GestureTest.class.getClassLoader());
if(args.length>0){check(hooks==Integer.parseInt(args[0]),"missing native capability must preserve available routes only");System.out.println("PASS native capability fallback: "+hooks+" hooks");return;}
check(hooks==6,"both native containers completion and empty queue lifecycle must be installed");IslandPanelInteraction.install(module);
F f=new F();check(f.capture()==null,"default has no destructive action");f.mode(2);var capture=f.capture();check(capture!=null,"ordinary source can opt in");f.waitFor(capture);Handler.advance(100);check(f.listener.cancelled.isEmpty(),"accepted gesture alone is not completion");f.done=true;Handler.advance(40);check(f.listener.cancelled.equals(List.of("source")),"confirmed completion cancels exact source once");Handler.advance(3000);check(f.listener.cancelled.size()==1,"completion is one shot");f.end();
for(int variant=0;variant<14;variant++){
 f=new F();f.mode(2);f.waitFor(f.capture());
 switch(variant){case 0:f.current=false;break;case 1:f.retained=false;break;case 2:f.mode(1);break;case 3:FeatureSettings.values.put(SystemUiOptions.ISLAND,"0");break;
 case 4:ActivityManager.user=10;break;case 5:f.listener.values=new StatusBarNotification[0];break;
 case 6:f.listener.values=new StatusBarNotification[]{note("source",2)};break;case 7:f.source.notification.extras.put("text","replacement at same timestamp");break;
 case 8:f.listener.ranking.rank.suspended=true;break;case 9:f.listener.ranking.rank.interruption=false;break;case 10:f.listener.fail=true;break;
 case 11:FeatureSettings.values.put("scene_notifications","0");break;case 12:IslandGestureActions.release(f.owner);break;case 13:FeatureSettings.generation=new Object();break;}
 f.done=true;Handler.advance(50);check(f.listener.cancelled.isEmpty(),"stale or forbidden action discarded "+variant);f.end();
}
f=new F();f.mode(2);f.waitFor(f.capture());check(IslandPanelInteraction.holds(f.owner),"pending user action retains source through presentation expiry");Handler.advance(1501);check(!IslandPanelInteraction.holds(f.owner),"timed out action no longer retains expired presentation");f.done=true;Handler.advance(50);check(f.listener.cancelled.isEmpty(),"timeout never substitutes for completion");f.end();
f=new F();f.source.notification.flags=Notification.FLAG_ONGOING_EVENT;f.target("ongoing");f.mode(1);check(f.capture()==null,"persistent protection includes hide");f.mode(2);check(f.capture()==null,"persistent protection includes cancel");FeatureSettings.values.put(IslandGestureConfig.PROTECT,"0");check(f.capture()!=null,"explicit opt out can request allowed ongoing dismissal");f.source.notification.flags|=Notification.FLAG_NO_CLEAR;f.target("ongoing");check(f.capture()==null,"system no-clear is not bypassed");f.end();
f=new F();f.mode(1);f.waitFor(f.capture());f.done=true;Handler.advance(40);check(f.hidden==1&&f.listener.cancelled.isEmpty()&&IslandGestureActions.hidden(f.context,f.source),"hide only removes presentation");
check(!IslandGestureActions.hidden(f.context,note("source",2)),"new source revision can display again");f.end();
for(int reason=0;reason<5;reason++){f=new F();f.mode(2);if(reason==0)f.source.notification.flags=Notification.FLAG_GROUP_SUMMARY;if(reason==1)f.source.notification.visibility=Notification.VISIBILITY_SECRET;
if(reason==2)f.source.notification.category=Notification.CATEGORY_CALL;if(reason==3)f.source.notification.category=Notification.CATEGORY_NAVIGATION;if(reason==4)f.source.notification.extras.put(Notification.EXTRA_MEDIA_SESSION,"token");f.target("notifications");check(f.capture()==null,"special source not relabelled as dismissible "+reason);f.end();}
f=new F();f.mode(2);f.target("notification_count");f.listener.values=new StatusBarNotification[]{f.source,note("peer",1)};f.waitFor(f.capture());f.done=true;Handler.advance(40);check(f.listener.cancelled.equals(List.of("source")),"count card cancels only displayed source, never whole group");f.end();
for(int variant=0;variant<7;variant++){
 f=new F();FeatureSettings.values.put(IslandGestureConfig.COMPACT,"1");
 if(variant==0){module.call(f.manager,"onSwipe",true);}else{
 f.touch(0,1);if(variant==2)f.current=false;if(variant==3)f.touch(3,1);if(variant==4)f.touch(5,2);if(variant==5)f.manager.switchOnly=true;if(variant==6)DuoNotificationCards.target=new IslandGestureActions.Target(new Object(),f.context,f.source,"notifications",()->true,()->{});f.touch(1,1);}
 f.manager.mDynamicIslandRoot.visibility=View.GONE;Handler.advance(40);
 check(f.listener.cancelled.size()==(variant==1?1:0),"native swipe needs matching DOWN, current source and hidden completion "+variant);f.end();
}
f=new F();FeatureSettings.values.put(IslandGestureConfig.COMPACT,"1");f.touch(0,1);f.touch(1,1);Handler.advance(100);check(f.listener.cancelled.isEmpty(),"compact animation must actually hide root");f.manager.mSwipeHide=false;f.manager.mDynamicIslandRoot.visibility=View.GONE;Handler.advance(40);check(f.listener.cancelled.isEmpty(),"restored island invalidates pending compact cancellation");f.end();
f=new F();FeatureSettings.values.put(IslandGestureConfig.COMPACT,"1");module.call(f.container,"onTouchEvent",new MotionEvent(0,150,100,SystemClock.now));module.call(f.container,"onTouchEvent",new MotionEvent(1,50,100,SystemClock.now));f.manager.mDynamicIslandRoot.visibility=View.GONE;Handler.advance(40);check(f.listener.cancelled.equals(List.of("source")),"direct OEM touch forwarding retains source capture");f.end();
for(int variant=0;variant<5;variant++){
 f=new F();FeatureSettings.values.put(IslandGestureConfig.COMPACT,"1");DynamicDisposableContainer overlay=new DynamicDisposableContainer();overlay.mCallback=f.manager;String entry=variant==1?"onTouchEvent":"dispatchTouchEvent";
 if(variant==2)f.manager.disposableOpening=true;module.call(overlay,entry,new MotionEvent(0,150,100,SystemClock.now));f.manager.disposableOpening=false;
 if(variant==3)module.call(overlay,entry,new MotionEvent(3,150,100,SystemClock.now));
 if(variant==4){MotionEvent multi=new MotionEvent(5,150,100,SystemClock.now);multi.pointers=2;module.call(overlay,entry,multi);}
 module.call(overlay,entry,new MotionEvent(1,50,100,SystemClock.now));f.manager.mDynamicIslandRoot.visibility=View.GONE;Handler.advance(40);
 check(f.listener.cancelled.size()==(variant<2?1:0),"disposable touch route protects opening cancelled and multiple pointers "+variant);f.end();
}
f=new F();f.bind();f.up();check(f.manager.closes==1&&f.panel.cancels==1&&f.panel.ups==0,"default upward gesture collapses via OEM and cancels recipient");f.closed();check(f.listener.cancelled.isEmpty(),"default up never cancels source");f.end();
f=new F();f.mode(2);f.bind();f.up();check(f.manager.closes==1&&f.listener.cancelled.isEmpty(),"panel swipe waits for OEM finish");f.closed();check(f.listener.cancelled.equals(List.of("source")),"panel up completes exact source action");f.end();
f=new F();f.mode(2);f.bind();f.event(0,150,140);f.source.notification.extras.put("text","updated while touching");f.target("notifications");Handler.advance(80);f.event(1,150,50);f.closed();check(f.listener.cancelled.isEmpty(),"expanded action binds source at DOWN rather than UP");f.end();
f=new F();f.mode(2);f.bind();f.up();f.manager.mPanelGen++;f.closed();check(f.listener.cancelled.isEmpty(),"new panel generation cannot complete old swipe");f.end();
f=new F();f.mode(2);f.bind();f.up();f.manager.mTempIsland=new Object();f.closed();check(f.listener.cancelled.isEmpty(),"another temporary island cannot complete old swipe");f.end();
f=new F();f.mode(2);f.bind();f.up();f.manager.selected=new Object();f.closed();check(f.listener.cancelled.isEmpty(),"another selected island cannot complete old swipe");f.end();
f=new F();f.mode(2);final int[] settlements={0};IslandPanelInteraction.bind(f.owner,f.manager,f.manager.selected,f.panel,false,()->settlements[0]++,()->DuoNotificationCards.target);f.up();
f.manager.mDynamicPanelShowing=false;f.manager.mDynamicPanelClosing=false;check(IslandPanelInteraction.holds(f.owner),"closed panel retains accepted action until actual source operation");int beforeSettlement=settlements[0];Handler.advance(40);Handler.advance(1);
check(!IslandPanelInteraction.holds(f.owner)&&settlements[0]>beforeSettlement,"action settlement reschedules expiry without retaining panel");f.end();
for(int variant=0;variant<6;variant++){
 f=new F();f.mode(2);if(variant==0||variant==1){View v=new View();v.width=300;v.height=200;if(variant==0)v.scrollable=true;else v.clickable=true;f.panel.children.add(v);}f.bind();
 f.event(0,150,140);Handler.advance(90);
 if(variant==2){MotionEvent e=new MotionEvent(5,150,140,SystemClock.now);e.pointers=2;module.call(f.panel,"dispatchTouchEvent",e);}
 if(variant==3)f.event(3,150,140);if(variant==4)Handler.advance(1000);
 f.event(1,variant==5?250:150,50);check(f.manager.closes==0,"scroll/control/multi/cancel/long/diagonal preserve native gesture "+variant);f.closed();check(f.listener.cancelled.isEmpty(),"non-up never runs extra action "+variant);f.end();
}
f=new F();f.mode(2);f.bind();f.event(0,150,100);Handler.advance(40);f.event(1,150,100);f.closed();check(f.listener.cancelled.isEmpty(),"blank tap collapse never cancels notification");f.end();
f=new F();f.mode(2);IslandPanelInteraction.bind(f.owner,f.manager,f.manager.selected,f.panel,true,null,()->DuoNotificationCards.target);Handler.advance(8000);f.closed();check(f.listener.cancelled.isEmpty(),"idle collapse never cancels notification");f.end();
for(int variant=0;variant<4;variant++){
 f=new F();var next=new DynamicPermanentIsland();DuoNotificationCards.owned=variant==1?null:next;f.manager.mSwipeHide=true;
 if(variant==2)f.manager.mDynamicPermanentContainer.children.add(new View());f.manager.mHandler.postDelayed(f.manager.mIslandHideRunnable,100);
 module.call(f.manager,"updateAddingIslandVisibility",next,variant==3?1:0,true);Handler.advance(150);
 check(f.manager.mSwipeHide==(variant!=0),"empty queue reset is limited to new owned zero-to-one transition "+variant);
 check((f.manager.mDynamicIslandTouchHelper.visibility==View.GONE)==(variant==0),"native touch helper reset is scoped "+variant);
 check((f.manager.mDynamicIslandRoot.visibility==View.GONE)==(variant!=0),"old delayed hide removed only for empty new owned transition "+variant);
 f.end();DuoNotificationCards.owned=null;
}
System.out.println("PASS island gesture actions: "+checks+" checks (production hooks, source revision and panel dispatch; no device acceptance)");
}}
'''
jdk=Path(os.environ.get('JAVA_HOME','C:/Program Files/Android/openjdk/jdk-21.0.8'))/'bin'
with tempfile.TemporaryDirectory(prefix='duo-gesture-actions-') as tmp:
    root=Path(tmp)
    for name,source in files.items():
        path=root/name;path.parent.mkdir(parents=True,exist_ok=True);path.write_text(source,'utf-8')
    compile_cmd=[str(jdk/'javac.exe'),'-encoding','UTF-8','-d',tmp,*map(str,root.rglob('*.java'))]
    run_cmd=[str(jdk/'java.exe'),'-cp',tmp,'ls.augment.com.hook.GestureTest']
    subprocess.run(compile_cmd,check=True);subprocess.run(run_cmd,check=True)
    for name,old,new,expected in [
        ('IslandGestureActions','if(!capture.valid())return;','', 'stale or forbidden action discarded 4'),
        ('IslandGestureActions','Capture capture=compactStarts.remove(manager);','Capture capture=capture(DuoNotificationCards.gestureTarget(manager),false);','native swipe needs matching DOWN'),
        ('IslandGestureActions','if(!completed.getAsBoolean())','if(false)','accepted gesture alone is not completion'),
        ('IslandGestureActions','hidden.setBoolean(manager,false);','','empty queue reset is limited to new owned zero-to-one transition 0'),
        ('IslandPanelInteraction','return IslandGestureActions.holds(owner);','return false;','pending user action retains source through presentation expiry'),
    ]:
        path=root/f'ls/augment/com/hook/{name}.java';original=path.read_text('utf-8');assert old in original
        path.write_text(original.replace(old,new,1),'utf-8');subprocess.run(compile_cmd,check=True,capture_output=True)
        result=subprocess.run(run_cmd,capture_output=True,text=True);assert result.returncode and expected in result.stderr,result.stderr
        path.write_text(original,'utf-8');print('PASS rejected gesture regression:',expected)
    container=root/'com/zte/feature/dynamicisland/DynamicPermanentContainer.java'
    original_container=container.read_text('utf-8')
    container.write_text(original_container.replace('public ManagerCallback mCallback;','public Object mCallback;'),'utf-8')
    subprocess.run(compile_cmd,check=True,capture_output=True);subprocess.run(run_cmd+['4'],check=True)
    container.write_text(original_container,'utf-8')
    disposable=root/'com/zte/feature/dynamicisland/DynamicDisposableContainer.java'
    original_disposable=disposable.read_text('utf-8');disposable.write_text(original_disposable.replace('public ManagerCallback mCallback;','public Object mCallback;'),'utf-8')
    subprocess.run(compile_cmd,check=True,capture_output=True);subprocess.run(run_cmd+['4'],check=True)
    container.write_text(original_container.replace('public ManagerCallback mCallback;','public Object mCallback;'),'utf-8')
    subprocess.run(compile_cmd,check=True,capture_output=True);subprocess.run(run_cmd+['0'],check=True)
    container.write_text(original_container,'utf-8');disposable.write_text(original_disposable,'utf-8')
    manager=root/'com/zte/feature/dynamicisland/PermanentIslandManager.java'
    original_manager=manager.read_text('utf-8')
    manager.write_text(original_manager.replace('public View mDynamicIslandTouchHelper','public static View mDynamicIslandTouchHelper'),'utf-8')
    subprocess.run(compile_cmd,check=True,capture_output=True);subprocess.run(run_cmd+['5'],check=True)
    manager.write_text(original_manager.replace('public boolean mSwipeHide','public static boolean mSwipeHide'),'utf-8')
    subprocess.run(compile_cmd,check=True,capture_output=True);subprocess.run(run_cmd+['0'],check=True)
