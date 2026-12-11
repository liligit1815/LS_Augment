"""Run the Step redraw handoff against controlled WM draws, commits, timeouts and cancellation."""
import os
from pathlib import Path
import subprocess
import tempfile

step = Path(__file__).resolve().parents[1] / 'android/app/src/main/java/ls/augment/com/step'
zoom = (step / 'WorkspaceZoom.java').read_text(encoding='utf-8')
production = zoom[zoom.index('    static ValueAnimator motion;'):zoom.index('    static void start(')]
bounds = (step / 'WorkspaceMainBounds.java').read_text(encoding='utf-8')
resize = bounds[bounds.index('    static boolean handlesSizeChange'):bounds.index('    static final IdentityHashMap')]
material = (step / 'StepMaterial.java').read_text(encoding='utf-8')
slot = material[material.index('    static void slot('):material.index('    static TextView label(')]
case = '''import java.lang.reflect.Method;
import java.util.function.Consumer;
public class DrawHandoff {
 static class android {
  static class view {static class SurfaceControl {static class Transaction {Runnable commit;}}}
  static class content {static class pm {static class ActivityInfo {static int CONFIG_SCREEN_SIZE=1024,CONFIG_SCREEN_LAYOUT=256;int configChanges;}}}
 }
 static class IBinder {}
 static class ValueAnimator {void cancel(){}void removeAllUpdateListeners(){}void removeAllListeners(){}}
 static class ResultReceiver {int replies;String result;}
 static class Config {float density=2;Config getDisplayMetrics(){return this;}Config getResources(){return this;}}
 static class Handler {Runnable timer;void post(Runnable r){r.run();}void postDelayed(Runnable r,long ms){check(ms>0&&ms<1500);timer=r;}}
 static class Wm {static Config context=new Config();static Handler handler=new Handler();static Object display=new Object(),service=new Object(),lock=new Object();}
 static class Logical {int width(){return 1080;}int height(){return 2400;}}
 static class WorkspaceLayout {static WorkspaceLayout create(int w,int h,float d,boolean left,int c,int inset,boolean r){return new WorkspaceLayout();}}
 static class Window {Consumer<android.view.SurfaceControl.Transaction> callback;
  public void applyWithNextDraw(Consumer<android.view.SurfaceControl.Transaction> c){callback=c;}}
 static class Task {android.content.pm.ActivityInfo info=new android.content.pm.ActivityInfo();}
 static Object call(Object o,String name){
  if(name.equals("getFocusedRootTask"))return task;if(name.equals("topRunningActivity"))return ((Task)o).info;
  if(name.equals("findMainWindow"))return window;if(name.equals("requestTraversal"))return null;throw new IllegalArgumentException(name);}
 static Object field(Object o,String n){if(n.equals("info"))return o;throw new IllegalArgumentException(n);}
 static class WorkspaceMainBounds {static Method nextDraw;static WorkspaceLayout applied;static int uses;static void use(WorkspaceLayout l){uses++;applied=l;}
 RESIZE
 }
 static class SurfaceCommit {static void observe(android.view.SurfaceControl.Transaction t,java.util.concurrent.Executor executor,Runnable r){t.commit=()->executor.execute(r);}}
 static int checks;static boolean ending,sideLeft,mainReflow=true;static int layoutCount=3,layoutInset;
 static IBinder owner;static Object flip;static Logical logical=new Logical();static Window window;static Task task;
 static boolean interactive(Object c){return true;}static Object base(){return null;}static void diagnostic(String s,String m){}
 static void respond(ResultReceiver r,int code,Object b,String message){r.replies++;r.result=message;}
 static void check(boolean b){checks++;if(!b)throw new AssertionError("case "+checks);}
 PRODUCTION
 static class GradientDrawable {int[] colors={0xb0e2e3f4,0xf2271728};int[] getColors(){return colors.clone();}void setColors(int[] c){colors=c;}}
 static class Color {static final int TRANSPARENT=0;}
 static class Button {GradientDrawable fill;int color=-1;Object getContext(){return this;}void setPadding(int a,int b,int c,int d){}
  void setText(String s){}void setTextSize(int s){}void setTextColor(int c){}void setBackground(GradientDrawable d){fill=d;}void setBackgroundColor(int c){color=c;}}
 static int ink(Object c){return 0;}static GradientDrawable glass(Object c,boolean s,int r){return new GradientDrawable();}
 SLOT
 public static void main(String[] args)throws Exception {
  task=new Task();owner=new IBinder();window=new Window();
  WorkspaceMainBounds.nextDraw=Window.class.getMethod("applyWithNextDraw",Consumer.class);
  for(int flags:new int[]{0,256,1024,1280,1281}){
   task.info.configChanges=flags;check(WorkspaceMainBounds.handlesSizeChange(task)==((flags&1280)==1280));}
  check(!WorkspaceMainBounds.handlesSizeChange(null));check(!WorkspaceMainBounds.handlesSizeChange(new Object()));
  for(boolean enter:new boolean[]{true,false}){
   entered=!enter;ResultReceiver r=new ResultReceiver();prepare(enter,r);check(r.replies==0 && (WorkspaceMainBounds.applied!=null)==enter);
   android.view.SurfaceControl.Transaction tx=new android.view.SurfaceControl.Transaction();window.callback.accept(tx);
   check(r.replies==0);tx.commit.run();Wm.handler.timer.run();check(r.replies==1&&r.result.contains("已提交"));
  }
  entered=false;ResultReceiver timed=new ResultReceiver();prepare(true,timed);
  android.view.SurfaceControl.Transaction late=new android.view.SurfaceControl.Transaction();window.callback.accept(late);
  Wm.handler.timer.run();late.commit.run();check(timed.replies==1 && timed.result.contains("未确认"));
  for(boolean cancel:new boolean[]{true,false}){
   ResultReceiver r=new ResultReceiver();prepare(true,r);android.view.SurfaceControl.Transaction tx=new android.view.SurfaceControl.Transaction();window.callback.accept(tx);
   if(cancel)cancel();else owner=new IBinder();tx.commit.run();Wm.handler.timer.run();check(r.replies==0);
  }
  mainReflow=false;int uses=WorkspaceMainBounds.uses;ResultReceiver scaled=new ResultReceiver();prepare(true,scaled);
  android.view.SurfaceControl.Transaction frame=new android.view.SurfaceControl.Transaction();window.callback.accept(frame);frame.commit.run();
  check(scaled.replies==1 && WorkspaceMainBounds.uses==uses);mainReflow=true;
  window=null;ResultReceiver gone=new ResultReceiver();prepare(true,gone);Wm.handler.timer.run();check(gone.replies==1 && gone.result.contains("未确认"));
  Button empty=new Button();slot(empty,true);check(java.util.Arrays.equals(empty.fill.colors,new int[]{0xffe2e3f4,0xff271728}));
  Button occupied=new Button();slot(occupied,false);check(occupied.fill==null&&occupied.color==Color.TRANSPARENT);
  System.out.println("PASS "+checks+" Step configuration, redraw, cancellation and rail material checks");
 }
}'''.replace('RESIZE',resize).replace('PRODUCTION',production).replace('SLOT',slot)
jdk = Path(os.environ['JAVA_HOME']) / 'bin'
with tempfile.TemporaryDirectory(prefix='step-draw-handoff-') as temp:
    folder = Path(temp)
    java = folder / 'DrawHandoff.java'
    java.write_text(case,encoding='utf-8')
    subprocess.run([jdk/'javac','-encoding','UTF-8','-d',folder,java],check=True)
    subprocess.run([jdk/'java','-cp',folder,'DrawHandoff'],check=True)
