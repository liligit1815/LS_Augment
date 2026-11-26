"""Exercise actual fallback target binding and old OEM completion with source identity checks."""
import ast
import os
from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
SRC = ROOT / 'android/app/src/main/java/ls/augment/com/hook'
path = ROOT / 'tools/test-island-gesture-actions.py'
tree = ast.parse(path.read_text('utf-8'))
scope = {'__file__': str(path)}
exec(compile(ast.Module(body=[n for n in tree.body if not isinstance(n, ast.With)], type_ignores=[]), str(path), 'exec'), scope)
files = dict(scope['files'])

def member(source, marker):
    start = source.index(marker)
    end = source.index('{', start) + 1
    depth = 1
    while depth:
        depth += (source[end] == '{') - (source[end] == '}')
        end += 1
    return source[start:end]

files['android/content/Context.java'] = files['android/content/Context.java'].replace('public class Context{', '''public class Context{
 public android.os.PowerManager power=new android.os.PowerManager();public android.app.KeyguardManager keyguard=new android.app.KeyguardManager();
 public android.content.res.Resources resources=new android.content.res.Resources();public android.content.res.Resources getResources(){return resources;}
 public <T>T getSystemService(Class<T> type){return type.cast(type==android.os.PowerManager.class?power:keyguard);}''')
files['android/content/res/Resources.java'] = 'package android.content.res;public class Resources{public Configuration config=new Configuration();public Configuration getConfiguration(){return config;}}'
files['android/content/res/Configuration.java'] = 'package android.content.res;public class Configuration{public static final int ORIENTATION_LANDSCAPE=2;public int orientation=1;}'
files['android/os/PowerManager.java'] = 'package android.os;public class PowerManager{public boolean awake=true;public boolean isInteractive(){return awake;}}'
files['android/app/KeyguardManager.java'] = 'package android.app;public class KeyguardManager{public boolean locked;public boolean isKeyguardLocked(){return locked;}}'
files['com/zte/feature/dynamicisland/DynamicPermanentIsland.java'] = '''package com.zte.feature.dynamicisland;public class DynamicPermanentIsland extends android.view.View{
public android.view.ViewGroup panel=new android.view.ViewGroup();public android.view.ViewGroup getPanelIsland(){return panel;}}'''
for name in ('IslandGestureHostState', 'NativeIslandWake'):
    files[f'ls/augment/com/hook/{name}.java'] = (SRC / f'{name}.java').read_text('utf-8')
source = (SRC / 'NativeIslandHost.java').read_text('utf-8')
# Compile real target/owner methods. Rendering remains covered by separate host tests and the Android build.
files['ls/augment/com/hook/NativeIslandHost.java'] = '''package ls.augment.com.hook;
import android.view.*;import android.content.*;import static ls.augment.com.hook.SystemUiAdapter.*;
class NativeIslandHost{
 static NativeIslandHost active;Context context;Object manager,permanent;View phone=new View(),root=new View(),current;
 boolean acquired=true,nativeSelected;int hidden,changes;Runnable panelChanged=()->changes++;
 IslandGestureActions.Target gesture;Object gestureRevision;
 NativeIslandHost(Context c,Object engine,View view){context=c;manager=engine;permanent=engine;current=view;active=this;}
 boolean managesNativeScenes(){return nativeSelected;}
 void bind(android.service.notification.StatusBarNotification source,String scene){gestureSource(source,scene);}
 void hide(){gestureSource(null,null);IslandPanelInteraction.release(this);current=null;hidden++;}
 void report(String s){}static String cause(Exception e){return e.getClass().getSimpleName();}
''' + '\n'.join(member(source, marker) for marker in (
    'private boolean ownsSelected(', 'static IslandGestureActions.Target gestureTarget(',
    'static boolean ownsGestureSurface(', 'private void gestureSource(')) + '\n}'

files['ls/augment/com/hook/LegacyGestureTest.java'] = r'''package ls.augment.com.hook;
import android.view.*;import android.os.*;import android.app.*;import java.util.*;import ls.augment.com.*;import com.zte.feature.dynamicisland.*;
public class LegacyGestureTest{
 static int checks;static void check(boolean b,String reason){checks++;if(!b)throw new AssertionError(reason);}
 static class Old{
  public boolean mDynamicPanelShowing=true,mOnKeyguard,mAODVisibility,mIsDynamicIslandEnable=true,mPayJoyControlled,mIsExpanded,mChipVisibility;
  public int mCurRotation;public DynamicPermanentIsland selected=new DynamicPermanentIsland();
  public Animation mDynamicAnimation=new Animation();public int ends;public boolean keepAttached,keepShowing;
  public DynamicPermanentIsland getPermanentIsland(){return selected;}
  public void updateRooterVisibility(){}public void setAODVisibility(boolean value){mAODVisibility=value;}
  public void onPermanentIslandPanelCloseAnimationEnd(DynamicPermanentIsland island,boolean remove,boolean temporary){
   ends++;if(!keepShowing)mDynamicPanelShowing=false;if(!keepAttached)island.panel.detach();
  }
 }
 static class ChildOld extends Old{}
 static class New extends Old{public boolean mInteractive=true,mDynamicPanelClosing;public void onStartedWakingUp(){}}
 static class WrongClosing extends Old{public String mDynamicPanelClosing="false";}
 static class StaticClosing extends Old{public static boolean mDynamicPanelClosing;}
 static class WrongInteractive extends Old{public String mInteractive="true";}
 static class StaticKeyguard extends Old{public static boolean mOnKeyguard;}
 static class WrongOptional extends Old{public String mQsPanelExpanded="false";}
 static class MissingEnd{public boolean mDynamicPanelShowing=true;public DynamicPermanentIsland selected=new DynamicPermanentIsland();
  public Animation mDynamicAnimation=new Animation();public DynamicPermanentIsland getPermanentIsland(){return selected;}}
 static class StaticEnd extends MissingEnd{public static void onPermanentIslandPanelCloseAnimationEnd(DynamicPermanentIsland island,boolean remove,boolean temporary){}}
 static class Animation{public int closes;public void startPermanentPanelCloseAnimation(DynamicPermanentIsland island,boolean remove,boolean temporary){closes++;}}
 static class F extends GestureTest.F{
  Old old;NativeIslandHost host;
  F(){this(new ChildOld());}
  F(Old engine){super();DuoNotificationCards.target=null;old=engine;old.selected.panel.width=300;old.selected.panel.height=200;
   host=new NativeIslandHost(context,old,old.selected);host.bind(source,"notifications");mode(2);}
  void event(int action,float x,float y){GestureTest.module.call(old.selected.panel,"dispatchTouchEvent",new MotionEvent(action,x,y,SystemClock.now));}
  void finish(){GestureTest.module.call(old,"onPermanentIslandPanelCloseAnimationEnd",old.selected,false,false);Handler.advance(40);}
  void end(){super.end();IslandPanelInteraction.release(host);IslandGestureActions.release(host);host.acquired=false;NativeIslandHost.active=null;}
 }
 public static void main(String[] args){IslandPanelInteraction.install(GestureTest.module);IslandGestureActions.install(GestureTest.module,LegacyGestureTest.class.getClassLoader());
 F f=new F();check(NativeIslandHost.gestureTarget(f.old)==f.host.gesture,"old source target bound to selected owned surface");
 check(IslandGestureActions.capture(f.host.gesture,true)!=null,"old lifecycle verified without interactive field");
 f.up();check(f.old.mDynamicAnimation.closes==1&&f.listener.cancelled.isEmpty(),"old up invokes native close and waits");f.finish();
 check(f.listener.cancelled.equals(List.of("source")),"old callback and detached panel complete exact source");f.end();
 for(int variant=0;variant<14;variant++){
  f=new F();f.up();
  switch(variant){
   case 0:f.old.mDynamicPanelShowing=false;f.old.selected.panel.detach();Handler.advance(40);break;
   case 1:f.old.keepAttached=true;f.finish();break;
   case 2:f.old.keepShowing=true;f.finish();break;
   case 3:GestureTest.module.call(f.old,"onPermanentIslandPanelCloseAnimationEnd",new DynamicPermanentIsland(),false,false);break;
   case 4:f.old.selected=new DynamicPermanentIsland();f.finish();break;
   case 5:f.host.acquired=false;f.finish();break;
   case 6:f.context.power.awake=false;f.finish();break;
   case 7:f.context.keyguard.locked=true;f.finish();break;
   case 8:var replacement=GestureTest.note("replacement",2);f.listener.values=new android.service.notification.StatusBarNotification[]{f.source,replacement};f.host.bind(replacement,"notifications");f.finish();break;
   case 9:GestureTest.module.call(f.old,"onPermanentIslandPanelCloseAnimationEnd",f.old.selected,true,false);break;
   case 10:GestureTest.module.call(f.old,"onPermanentIslandPanelCloseAnimationEnd",f.old.selected,false,true);break;
   case 11:Handler.advance(1501);f.finish();break;
   case 12:f.host.nativeSelected=true;f.finish();break;
   case 13:ActivityManager.user=10;f.finish();break;
  }
  Handler.advance(1600);check(f.listener.cancelled.isEmpty(),"old completion refuses missing stale or forbidden state "+variant);f.end();
 }
 f=new F();f.up();f.host.bind(f.source,"notifications");f.finish();check(f.listener.cancelled.size()==1,"same source refresh keeps pending gesture");f.end();
 f=new F();f.up();GestureTest.module.call(f.old,"onPermanentIslandPanelCloseAnimationEnd",f.old.selected,false,false);
 check(IslandPanelInteraction.holds(f.host),"detached old panel retains accepted action before source expiry");int beforeChanges=f.host.changes;Handler.advance(40);Handler.advance(1);
 check(f.listener.cancelled.size()==1&&!IslandPanelInteraction.holds(f.host)&&f.host.changes>beforeChanges,"old action settlement resumes expiry arbitration");f.end();
 f=new F();f.mode(1);f.up();f.finish();check(f.host.hidden==1&&f.host.changes>0&&f.listener.cancelled.isEmpty(),"old hide retires card and schedules source arbitration");f.end();
 f=new F();f.source.notification.flags=Notification.FLAG_ONGOING_EVENT;f.host.bind(f.source,"downloads");check(IslandGestureActions.capture(f.host.gesture,true)==null,"old downloads retain persistent protection");f.end();
 for(Old engine:List.of(new WrongClosing(),new StaticClosing())){f=new F(engine);f.up();f.finish();Handler.advance(1600);check(f.listener.cancelled.isEmpty(),"malformed modern closing flag cannot opt into old completion");f.end();}
 for(MissingEnd engine:List.of(new MissingEnd(),new StaticEnd())){
  GestureTest.F basic=new GestureTest.F();basic.mode(2);ViewGroup panel=engine.selected.panel;panel.width=300;panel.height=200;
  IslandPanelInteraction.bind(basic.owner,engine,engine.selected,panel,false,null,()->basic.target);
  GestureTest.module.call(panel,"dispatchTouchEvent",new MotionEvent(0,150,140,SystemClock.now));Handler.advance(100);
  GestureTest.module.call(panel,"dispatchTouchEvent",new MotionEvent(1,150,50,SystemClock.now));
  check(engine.mDynamicAnimation.closes==1,"missing end capability preserves native collapse");
  engine.mDynamicPanelShowing=false;panel.detach();Handler.advance(40);
  check(basic.listener.cancelled.isEmpty(),"absent or static old callback cannot confirm cancellation");basic.end();
 }
 for(int variant=0;variant<13;variant++){
  f=new F();switch(variant){case 0:f.old.mOnKeyguard=true;break;case 1:f.old.mAODVisibility=true;break;case 2:f.old.mIsDynamicIslandEnable=false;break;
   case 3:f.old.mCurRotation=1;break;case 4:f.old.mCurRotation=3;break;case 5:f.old.mCurRotation=4;break;case 6:f.old.mPayJoyControlled=true;break;
   case 7:f.context.power=null;break;case 8:f.context.keyguard=null;break;case 9:f.context.resources.config.orientation=2;break;
   case 10:f.host.phone.attached=false;break;case 11:f.host.root.attached=false;break;case 12:f.host.phone.shown=false;break;}
  check(IslandGestureActions.capture(f.host.gesture,true)==null,"old lifecycle denies unsafe state "+variant);f.end();
 }
 f=new F();check(!IslandGestureHostState.allowed(f.context,f.old,false),"absent interactive requires verified old contract");f.end();
 f=new F();f.old.mIsExpanded=true;check(IslandGestureActions.capture(f.host.gesture,true)!=null,"old expanded state alone preserves native visible island");
 f.old.mChipVisibility=true;check(IslandGestureActions.capture(f.host.gesture,true)==null,"old combined chip state hides island and denies action");f.end();
 for(Old engine:List.of(new WrongInteractive(),new StaticKeyguard(),new WrongOptional())){
  f=new F(engine);check(f.host.gesture==null||IslandGestureActions.capture(f.host.gesture,true)==null,"shadowed malformed state refuses action");f.end();
 }
 f=new F(new New());check(IslandGestureActions.capture(f.host.gesture,true)!=null,"new fallback host uses actual interactive capability");
 ((New)f.old).mInteractive=false;check(IslandGestureActions.capture(f.host.gesture,true)==null,"new fallback cannot replace interactive with old route");f.end();
 f=new F();f.host.current=new DynamicPermanentIsland();check(NativeIslandHost.gestureTarget(f.old)==null,"selection identity required");f.end();
 // Reopening the same old panel must retire the pending previous presentation.
 f=new F();f.up();f.old.selected.panel.detach();f.old.selected.panel.attached=true;f.old.mDynamicPanelShowing=true;f.old.selected.panel.getViewTreeObserver().draw();
 IslandPanelInteraction.holds(f.host);f.finish();check(f.listener.cancelled.isEmpty(),"reopened old panel cannot complete previous gesture");f.end();
 // A fallback using the newer compact host participates in source binding and empty-queue recovery.
 GestureTest.F modern=new GestureTest.F();DuoNotificationCards.target=null;var island=new DynamicPermanentIsland();modern.manager.selected=island;
 NativeIslandHost host=new NativeIslandHost(modern.context,modern.manager,island);host.gesture=modern.target;
 FeatureSettings.values.put(IslandGestureConfig.COMPACT,"1");modern.touch(0,1);modern.touch(1,1);modern.manager.mDynamicIslandRoot.visibility=View.GONE;Handler.advance(40);
 check(modern.listener.cancelled.equals(List.of("source")),"compact source selection includes fallback owner");
 modern.manager.mSwipeHide=true;DuoNotificationCards.owned=null;GestureTest.module.call(modern.manager,"updateAddingIslandVisibility",island,0,true);
 check(!modern.manager.mSwipeHide,"fallback empty queue retires old hidden state");modern.end();NativeIslandHost.active=null;
 System.out.println("PASS legacy island gestures: "+checks+" checks (production fallback binding, lifecycle and native callback; offline only)");
 }
}
'''
jdk = Path(os.environ.get('JAVA_HOME', 'C:/Program Files/Android/openjdk/jdk-21.0.8')) / 'bin'
with tempfile.TemporaryDirectory(prefix='duo-legacy-gesture-') as tmp:
    root = Path(tmp)
    for name, text in files.items():
        target = root / name
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(text, 'utf-8')
    compile_cmd = [str(jdk / 'javac.exe'), '-encoding', 'UTF-8', '-d', tmp, *map(str, root.rglob('*.java'))]
    run_cmd = [str(jdk / 'java.exe'), '-cp', tmp, 'ls.augment.com.hook.LegacyGestureTest']
    subprocess.run(compile_cmd, check=True)
    subprocess.run(run_cmd, check=True)
    for name, old, new, expected in (
        ('IslandPanelInteraction', 'callbackCompletion&&completedSequence==sequence', 'callbackCompletion', 'old completion refuses missing stale or forbidden state 0'),
        ('IslandGestureHostState', '||keyguard.isKeyguardLocked()', '', 'old completion refuses missing stale or forbidden state 7'),
        ('NativeIslandHost', '&&java.util.Objects.equals(gestureRevision,revision)', '', 'old completion refuses missing stale or forbidden state 8'),
    ):
        target = root / f'ls/augment/com/hook/{name}.java'
        original = target.read_text('utf-8')
        assert old in original
        target.write_text(original.replace(old, new, 1), 'utf-8')
        subprocess.run(compile_cmd, check=True, capture_output=True)
        result = subprocess.run(run_cmd, text=True, capture_output=True)
        assert result.returncode and expected in result.stderr, result.stderr
        target.write_text(original, 'utf-8')
        print('PASS rejected legacy regression:', expected)
