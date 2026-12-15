"""Exercise the production clock scheduler against visibility and power transitions."""
from pathlib import Path
import os
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
source = (ROOT / 'android/app/src/main/java/ls/augment/com/hook/SystemUiHook.java').read_text(encoding='utf-8')

def method(marker):
    start = source.index(marker)
    end = source.index('{', start) + 1
    depth = 1
    while depth:
        depth += (source[end] == '{') - (source[end] == '}')
        end += 1
    return source[start:end]

methods = '\n'.join(method(marker) for marker in (
    'void setSecondTicker(', 'boolean canRun()', 'void cancelScheduled()',
    'void onClockEvent(', 'void deferRefresh()', 'void clearDeferredRefresh()',
    'void refreshVisibleClock(', 'final class WakeCheck implements', '@Override public void onGlobalLayout()',
    '@Override public boolean onPreDraw()', 'void schedule()', '@Override public void run()'))
harness = r'''
import android.content.Intent;
import java.util.*;
public class TestClockSchedule {
 static int checks,renders,refreshes;
 static void check(boolean value,String why){checks++;if(!value)throw new AssertionError(why);}
 static class HookTelemetry{
  static final List<String> events=new ArrayList<>();
  static void event(String category,String code){check(category.equals("CLOCK"),"clock category");events.add(code);}
 }
 static class StatusBarGridHook{
  static int snapshots;static void reportClockPresentation(Clock clock){snapshots++;}
  static View clockRoot(Clock clock){return clock.root;}
  static void invalidateLayout(Clock clock){}
  static void recoverClock(Clock clock,boolean first){if(first)clock.trials++;clock.repairs++;}
  static String clockIssue(Clock clock){return clock.issue;}
 }
 static class View {static final int VISIBLE=0;}
 static class Context {final android.os.PowerManager power=new android.os.PowerManager();
  <T> T getSystemService(Class<T> type){return type.cast(power);}}
 static class Clock extends android.view.ViewTreeObserver {
  Runnable verify;int repairs,trials;String issue;View root=new View();
  void invalidate(){}
  void sample(boolean drawFrame){
   check(verify!=null&&listener!=null,"expected a single active verifier");
   if(drawFrame)listener.onDraw();Runnable r=verify;verify=null;r.run();
  }
  void settle(){for(int i=0;i<5&&verify!=null;i++)sample(true);
   check(verify==null&&listener==null,"bounded verifier releases all resources");
  }
  final State owner;State draw;
  Clock(State owner){this.owner=owner;}
  Clock getViewTreeObserver(){return this;}
  void addOnPreDrawListener(State s){check(draw==null,"only one wake listener");draw=s;}
  void removeOnPreDrawListener(State s){check(draw==s,"remove the current listener");draw=null;}
  void preDraw(){if(draw!=null)check(draw.onPreDraw(),"never cancel native drawing");}
  boolean attached=true,shown=true;int visibility;final Context context=new Context();
  int delayed,frames,removed;long delay;Runnable pending;
  boolean isAttachedToWindow(){return attached;}boolean isShown(){return shown;}
  int getWindowVisibility(){return visibility;}Context getContext(){return context;}
  void removeCallbacks(Runnable r){removed++;if(pending==r)pending=null;if(verify==r)verify=null;}
  void postOnAnimationDelayed(Runnable r,long d){
   if(r==owner){frames++;pending=r;delay=d;}
   else{check(verify==null&&d>0,"one delayed verifier at a time");verify=r;}
  }
  void postDelayed(Runnable r,long d){delayed++;pending=r;delay=d;}
 }
 static class FeatureSettings {
  static boolean high=true;static int interval=16;
  static boolean enabled(Context c,String k){return high;}
  static int integer(Context c,String k,int fallback,int min,int max){return Math.max(min,Math.min(max,interval));}
 }
 static void renderClock(State s,boolean style){renders++;check(!style,"ticks do not reapply view geometry");s.setSecondTicker(true,s.milliseconds);}
 static void updateClock(Clock c,boolean nativeText){check(!nativeText,"refresh is not a native text update");refreshes++;
  State s=c.owner;if(!s.nativeFallback)s.setSecondTicker(s.ticking,s.milliseconds);}
 interface VisibilityObserver{void onGlobalLayout();boolean onPreDraw();}
 static class State implements Runnable,VisibilityObserver {
  final Clock clock=new Clock(this);boolean ticking,scheduled,milliseconds,listening=true,nativeFallback,refreshPending,wakePending,screenOff;
  final WakeCheck wakeCheck=new WakeCheck();
  /* METHODS */
 }
 static void wake(boolean seconds,boolean milliseconds,boolean drawOnly){
  State s=new State();Clock c=s.clock;s.setSecondTicker(seconds,milliseconds);
  HookTelemetry.events.clear();int before=refreshes,snapshots=StatusBarGridHook.snapshots;
  s.onClockEvent(Intent.ACTION_SCREEN_OFF);check(!s.scheduled&&c.pending==null&&c.draw==null,"OFF cancels even before power state catches up");
  c.shown=false;s.onGlobalLayout();s.onClockEvent(Intent.ACTION_TIME_CHANGED);
  c.shown=true;s.onGlobalLayout();check(c.draw==null&&c.pending==null&&refreshes==before,"late layouts and time changes cannot rearm a sleeping clock");
  if(drawOnly)c.visibility=8;else c.shown=false;
  s.onClockEvent(Intent.ACTION_SCREEN_ON);s.onClockEvent(Intent.ACTION_SCREEN_ON);
  for(int i=0;i<12;i++){s.onGlobalLayout();c.preDraw();}
  check(refreshes==before&&c.pending==null&&c.draw!=null,"wait without ticking or forcing a hidden clock visible");
  check(HookTelemetry.events.equals(drawOnly?List.of("wake_deferred"):List.of("wake_deferred","source_hidden")),"deduplicate hidden wake diagnostics");
  c.visibility=0;c.shown=true;int posts=c.delayed+c.frames;
  if(drawOnly)c.preDraw();else s.onGlobalLayout();
  check(refreshes==before+1&&c.draw==null&&!s.refreshPending,"refresh once at the first visible layout or draw");
  for(int i=0;i<120;i++){s.onGlobalLayout();c.preDraw();}
  check(refreshes==before+1&&c.delayed+c.frames==posts+(seconds?1:0),"no recurring refresh for minutes, one successor for seconds");
  check(!HookTelemetry.events.contains("visible_refresh"),"visibility before drawing is not proof of success");c.settle();
  check(StatusBarGridHook.snapshots==snapshots+1&&Collections.frequency(HookTelemetry.events,"visible_refresh")==1,"one snapshot and recovery event per wake");
 }
 static void verifyWake(){
  for(String problem:List.of("text_clipped","text_unmeasured","source_alpha_low","text_transparent","split_hidden","split_alpha_low")){
   State s=new State();Clock c=s.clock;HookTelemetry.events.clear();c.issue=problem;
   s.onClockEvent(Intent.ACTION_SCREEN_ON);c.sample(true);
   check(c.repairs==1&&!HookTelemetry.events.contains("wake_refreshed"),"first bad frame triggers repair");
   c.issue=null;c.settle();
   check(HookTelemetry.events.contains("wake_repaired")&&HookTelemetry.events.contains("wake_refreshed"),"confirmed repair");
   HookTelemetry.events.clear();s.onClockEvent(Intent.ACTION_SCREEN_ON);c.sample(true);c.issue=problem;c.settle();
   check(c.repairs==3&&c.trials==2&&HookTelemetry.events.contains("wake_unconfirmed")&&!HookTelemetry.events.contains("wake_refreshed"),"late fade is not success, at most 2 repairs");
  }
  State s=new State();Clock c=s.clock;HookTelemetry.events.clear();s.onClockEvent(Intent.ACTION_SCREEN_ON);
  for(int i=0;i<5;i++)c.sample(false);
  check(!HookTelemetry.events.contains("wake_refreshed")&&c.listener==null,"no draw, no success");
  s.onClockEvent(Intent.ACTION_SCREEN_ON);c.root=new View();c.sample(true);
  check(c.listener==null&&c.verify==null&&!HookTelemetry.events.contains("wake_refreshed"),"root replaced");
  s.onClockEvent(Intent.ACTION_SCREEN_ON);c.attached=false;c.sample(true);
  check(c.listener==null&&c.verify==null,"detach releases verifier");c.attached=true;
  s.onClockEvent(Intent.ACTION_SCREEN_ON);s.onClockEvent(Intent.ACTION_SCREEN_OFF);
  check(c.listener==null&&c.verify==null,"screen off cancels verifier");
  s.onClockEvent(Intent.ACTION_SCREEN_ON);c.shown=false;c.sample(true);
  check(c.listener==null&&c.verify==null&&s.refreshPending,"defer again across hidden window without polling");
  c.shown=true;c.preDraw();c.settle();check(HookTelemetry.events.contains("visible_refresh"),"later visible frame recovers");
  HookTelemetry.events.clear();c.root=null;s.onClockEvent(Intent.ACTION_SCREEN_ON);
  check(c.verify==null&&HookTelemetry.events.isEmpty(),"wrong clock or user-hidden content");
 }
 public static void main(String[] args){
  verifyWake();
  State state=new State();state.setSecondTicker(true,true);
  check(state.clock.frames==1&&state.clock.delayed==0,"millisecond refresh is posted to the display animation queue");
  check(state.clock.delay>0&&state.clock.delay<=16,"refresh interval clamps to the configured minimum");
  state.schedule();check(state.clock.frames==1,"only one frame request can be pending");
  state.clock.context.power.interactive=false;state.cancelScheduled();state.schedule();
  check(state.clock.pending==null&&!state.scheduled,"screen off cancels all recurring jobs");
  int before=renders;state.run();check(renders==before&&state.clock.pending==null,"screen off cannot render or requeue");
  state.clock.context.power.interactive=true;state.schedule();
  check(state.clock.pending!=null,"screen on resumes an enabled clock");
  state.clock.shown=false;state.cancelScheduled();state.schedule();
  check(state.clock.pending==null,"hidden clocks do not poll");
  state.clock.shown=true;state.clock.attached=false;state.schedule();
  check(state.clock.pending==null,"detached clocks do not schedule");
  state.clock.attached=true;state.clock.visibility=8;state.schedule();
  check(state.clock.pending==null,"invisible window does not schedule");
  state.clock.visibility=0;state.setSecondTicker(true,false);
  check(state.clock.delayed==1&&state.clock.delay>0&&state.clock.delay<=1000,"plain seconds use a wall-time aligned tick");
  state.setSecondTicker(false,false);check(state.clock.pending==null&&!state.ticking,"turning custom refresh off releases jobs");
  FeatureSettings.high=false;state.setSecondTicker(true,true);
  check(state.clock.delayed==2,"millisecond text alone does not override the disabled high-frequency preference");
  FeatureSettings.high=true;FeatureSettings.interval=250;state.cancelScheduled();state.schedule();
  check(state.clock.frames==3&&state.clock.delay<=250,"slower configured refresh still aligns to a frame");
  state.clock.pending=null;state.run();
  check(renders==before+1&&state.clock.pending!=null&&state.scheduled,"each rendered tick queues exactly one successor");
  for(boolean drawOnly:new boolean[]{false,true}){wake(false,false,drawOnly);wake(true,false,drawOnly);wake(true,true,drawOnly);}
  State awake=new State();HookTelemetry.events.clear();awake.onClockEvent(Intent.ACTION_SCREEN_ON);
  check(HookTelemetry.events.isEmpty(),"no success at registration");awake.clock.settle();
  check(HookTelemetry.events.equals(List.of("wake_refreshed"))&&awake.clock.draw==null,"healthy wake confirmed");
  awake.nativeFallback=true;awake.onClockEvent(Intent.ACTION_SCREEN_ON);
  awake.clock.settle();
  check(HookTelemetry.events.contains("native_fallback")&&Collections.frequency(HookTelemetry.events,"wake_refreshed")==1&&awake.clock.pending==null,"preserve native fallback");
  awake.nativeFallback=false;awake.clock.shown=false;awake.onClockEvent(Intent.ACTION_SCREEN_ON);
  awake.onClockEvent(Intent.ACTION_SCREEN_OFF);check(!awake.refreshPending&&!awake.wakePending&&awake.clock.draw==null,"OFF drops stale wake");
  awake.clock.shown=true;awake.onClockEvent(Intent.ACTION_SCREEN_ON);awake.clock.shown=false;
  HookTelemetry.events.clear();before=refreshes;awake.onClockEvent(Intent.ACTION_TIME_CHANGED);
  awake.clock.shown=true;awake.clock.preDraw();check(refreshes==before+1&&HookTelemetry.events.isEmpty(),"deferred time change has no wake telemetry");
  awake.clock.shown=false;awake.onGlobalLayout();awake.clock.shown=true;awake.onGlobalLayout();
  check(refreshes==before+2&&awake.clock.draw==null,"visibility alone restores a minute clock");
  System.out.println("PASS clock scheduling lifecycle: "+checks+" checks");
 }
}
'''.replace('/* METHODS */', methods)
java_home = Path(os.environ.get('JAVA_HOME', 'C:/Program Files/Android/openjdk/jdk-21.0.8'))
with tempfile.TemporaryDirectory(prefix='duo-clock-scheduler-') as tmp:
    out = Path(tmp)
    power = out / 'android/os/PowerManager.java'
    power.parent.mkdir(parents=True)
    power.write_text('package android.os;public class PowerManager{public boolean interactive=true;public boolean isInteractive(){return interactive;}}', encoding='utf-8')
    intent = out / 'android/content/Intent.java'
    intent.parent.mkdir(parents=True)
    intent.write_text('package android.content;public class Intent{public static final String ACTION_SCREEN_OFF="off",ACTION_SCREEN_ON="on",ACTION_TIME_CHANGED="time";}', encoding='utf-8')
    observer = out / 'android/view/ViewTreeObserver.java'
    observer.parent.mkdir(parents=True)
    observer.write_text('''package android.view;public class ViewTreeObserver {
      public interface OnDrawListener {void onDraw();}
      public OnDrawListener listener;
      public boolean isAlive(){return true;}
      public void addOnDrawListener(OnDrawListener l){if(listener!=null)throw new AssertionError("duplicate");listener=l;}
      public void removeOnDrawListener(OnDrawListener l){if(l!=listener)throw new AssertionError("foreign listener");listener=null;}
    }''',encoding='utf-8')
    test = out / 'TestClockSchedule.java'
    test.write_text(harness, encoding='utf-8')
    binary = lambda name: str(java_home / 'bin' / (name + ('.exe' if os.name == 'nt' else '')))
    subprocess.run([binary('javac'), '-encoding', 'UTF-8', '-d', tmp, str(power), str(intent), str(observer), str(test)], check=True)
    subprocess.run([binary('java'), '-cp', tmp, 'TestClockSchedule'], check=True)
