"""Run production tick/lifecycle logic and sensor cache with a deterministic clock."""
from pathlib import Path
import subprocess
import tempfile

src=Path(__file__).resolve().parents[1]/"android/app/src/main/java/ls/augment/com"
grid=(src/"hook/StatusBarGridHook.java").read_text(encoding="utf8")
thermal=(src/"HardwareTelemetry.java").read_text(encoding="utf8")

def member(text, signature):
    start=text.index(signature)
    end=text.index("{",start)+1
    depth=1
    while depth:
        depth+=(text[end]=="{")-(text[end]=="}")
        end+=1
    return text[start:end]

# Use the real run/reset/close methods and policy. Only I/O, Handler and clocks are faked.
tick=grid[grid.index("final class MetricsTick implements Runnable"):grid.index("void temperatureState(")]
tick+=member(grid[grid.index("final class MetricsTick implements Runnable"):],"public void run()")
tick=tick.replace("android.os.Process.THREAD_PRIORITY_BACKGROUND","10")
cache=thermal[thermal.index("final class HardwareTelemetry"):]
test=r"""
package ls.augment.com.hook;
import java.util.*;
class Timing {
 static int checks,seconds=1,cost,reads;
 static long wall=10137;
 static void check(boolean b,String msg){checks++;if(!b)throw new AssertionError(msg);}
 static class SystemClock {static long elapsedRealtime(){return wall;}}
 static class HandlerThread {
  boolean closed;
  HandlerThread(String name,int priority){} void start(){} Object getLooper(){return this;}
  void quitSafely(){closed=true;}
 }
 static class Handler {
  Handler(Object l){} long due; Runnable pending;
  void removeCallbacksAndMessages(Object token){pending=null;}
  void removeCallbacks(Runnable r){if(pending==r)pending=null;}
  void post(Runnable r){r.run();}
  void postDelayed(Runnable r,long ms){check(pending==null,"duplicate tick");pending=r;due=wall+ms;}
  void fire(long late){wall=due+late;Runnable r=pending;pending=null;r.run();}
 }
 static class PowerManager {boolean awake=true; boolean isInteractive(){return awake;}}
 static class Context {
  static String POWER_SERVICE="power";PowerManager power=new PowerManager();
  Object getSystemService(String id){return power;}
 }
 static class ConfigSchema {static String STATUSBAR_METRICS_SECONDS="interval";}
 static class FeatureSettings {static int integer(Context c,String k,int fallback,int min,int max){return seconds;}}
 static class HookTelemetry {static void event(String a,String b){}}
 final Context context=new Context();long metricsGeneration;
 // TICK
 int count;
 void sample(Map<String,String> values,int e){count++;wall+=cost;values.put("a","b");}
 void publish(Map<String,String> values,int e){}
 }
 static class Bundle {
  Bundle(){} Bundle(Bundle copy){}
  void putLong(String s,long n){}void putDouble(String s,double n){}
 }
 static class RootShell {
  static class Result {boolean isSuccess(){return true;}String output="";}
  static Result run(String cmd,Object o,int s,int budget){reads++;wall+=125;return new Result();}
 }
 static class ThermalTelemetry {static double[] parse(String s){return new double[]{37,38};}}
 // CACHE
 public static void main(String[] args){
  for(int interval=1;interval<=5;interval++){
   seconds=interval;wall=10137;cost=57;
   Timing state=new Timing();MetricsTick tick=state.new MetricsTick(false);
   tick.start(true);
   for(int i=0;i<100;i++){
    long next=tick.handler.due;
    check(next%(interval*1000)==0&&next>wall&&next-wall<=interval*1000,"alignment");
    tick.handler.fire(i%35);
    check(tick.handler.due==next+interval*1000,"drift at "+i);
   }
   cost=2300;tick.handler.fire(5);
   check(tick.handler.due>wall&&tick.handler.due%(interval*1000)==0,"skip missed ticks");
   int previous=tick.count;tick.previousRx=123;tick.previousTime=123;
   tick.reset(true);check(tick.handler.pending==null&&tick.previousRx<0&&tick.previousTime==0,"sleep reset");
   cost=12;tick.reset(false);check(tick.count==previous+1,"wake refresh");
   wall+=12001;tick.reset(false);check(tick.handler.due%(interval*1000)==0,"clock change");
   state.metricsGeneration++;tick.handler.fire(0);
   check(tick.handler.pending==null&&tick.count==previous+2,"obsolete session");
   tick.close();check(tick.thread.closed,"thread cleanup");
   MetricsTick fallback=state.new MetricsTick(true);state.context.power.awake=false;
   fallback.start(false);check(fallback.count==0&&fallback.handler.pending!=null,"receiver unavailable");
   state.context.power.awake=true;fallback.handler.fire(0);check(fallback.count==1,"wake via fallback");
  }
  wall=20001;HardwareTelemetry.read(true);HardwareTelemetry.read(true);
  check(reads==1,"coalesce phone and keyguard");
  wall=21001;HardwareTelemetry.read(true);check(reads==2,"fresh on next second despite 125ms work");
  wall=22001;HardwareTelemetry.read(false);check(reads==2,"unchanged game cache");
  wall=24001;HardwareTelemetry.read(false);check(reads==3,"game sensor renewal");
  System.out.println("Metrics timer, lifecycle and provider: "+checks+" checks passed");
 }
}
"""
with tempfile.TemporaryDirectory() as tmp:
    path=Path(tmp)/"Timing.java"
    test=test.replace("// TICK",tick).replace("// CACHE","static "+cache)
    path.write_text(test.replace("System.currentTimeMillis()","wall"),encoding="utf8")
    subprocess.run(["javac","--release","17","-encoding","UTF-8","-d",tmp,path,
                    src/"hook/StatusBarMetricsFormatter.java"],check=True)
    subprocess.run(["java","-cp",tmp,"ls.augment.com.hook.Timing"],check=True,timeout=20)
