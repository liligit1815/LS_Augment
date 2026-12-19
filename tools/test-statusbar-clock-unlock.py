"""Drive the production grid's receiver through power and visibility transitions."""
from pathlib import Path
import subprocess
import tempfile

grid = (Path(__file__).resolve().parents[1] /
        "android/app/src/main/java/ls/augment/com/hook/StatusBarGridHook.java").read_text(encoding="utf8")


def member(signature):
    first = grid.index(signature)
    end = grid.index("{", first) + 1
    depth = 1
    while depth:
        depth += (grid[end] == "{") - (grid[end] == "}")
        end += 1
    return grid[first:end]


harness = r"""
import java.util.*;
public class Unlock {
    static int checks;
    static void check(boolean ok,String why){checks++;if(!ok)throw new AssertionError(why);}
    static class android {
        static class app {static class KeyguardManager {boolean locked;boolean isKeyguardLocked(){return locked;}}}
        static class content {
            record Intent(String getAction) {
                static final String ACTION_SCREEN_ON="on", ACTION_SCREEN_OFF="off", ACTION_USER_PRESENT="present";
            }
            static class IntentFilter extends HashSet<String>{void addAction(String name){add(name);}}
            static abstract class BroadcastReceiver {public abstract void onReceive(Context c,Intent i);}
        }
    }
    static class PowerManager {boolean interactive=true;boolean isInteractive(){return interactive;}}
    static class Context {
        static final int RECEIVER_NOT_EXPORTED=4;
        PowerManager power=new PowerManager();
        android.app.KeyguardManager lock=new android.app.KeyguardManager();
        <T> T getSystemService(Class<T> type){return type.cast(type==PowerManager.class?power:lock);}
        android.content.BroadcastReceiver receiver;
        android.content.IntentFilter actions;
        void registerReceiver(android.content.BroadcastReceiver r,android.content.IntentFilter a,int flags){
            check(receiver==null&&flags==RECEIVER_NOT_EXPORTED,"single unexported listener");
            receiver=r;actions=a;
        }
        void unregisterReceiver(Object r){check(receiver==r,"listener mismatch");receiver=null;}
        void send(String action){
            if(receiver!=null&&actions.contains(action))receiver.onReceive(this,new android.content.Intent(action));
        }
    }
    static class Queue {
        Runnable next;
        void postDelayed(Runnable r,int delay){
            check(next==null&&delay>0,"checks must be coalesced and delayed");next=r;
        }
        void removeCallbacks(Runnable r){if(next==r)next=null;}
        void tick(){Runnable r=next;next=null;if(r!=null)r.run();}
        void drain(){for(int n=0;n<5;n++)tick();check(next==null,"no continuous polling");}
    }
    static class FeatureSettings {
        static String SYSTEMUI_LAST_ERROR="error";
        static void diagnosticError(Context c,String name,String key,Throwable e){throw new AssertionError(e);}
    }
    static class HookTelemetry {static int events;static void event(String area,String code){events++;}}
    static class SystemUiAdapter {static Object field(TextView v,String key){return v.flags.get(key);}}
    static class View {
        static final int VISIBLE=0;
        View parent;
        float alpha=1,transition=1;
        boolean shown=true;
        int width=197;
        float getAlpha(){return alpha;} void setAlpha(float a){alpha=a;}
        float getTransitionAlpha(){return transition;}
        boolean isShown(){return shown&&(parent==null||parent.isShown());}
        int getWidth(){return width;} int getHeight(){return 67;}
        int getVisibility(){return shown?VISIBLE:8;} int getWindowVisibility(){return VISIBLE;}
        boolean isAttachedToWindow(){return true;} Object getParent(){return parent;}
        void requestLayout(){}void invalidate(){}
    }
    static class TextView extends View {
        Map<String,Object> flags=new HashMap<>();
        int chars=5;int length(){return chars;}
    }
    static class Geometry {float alpha,lastAlpha;boolean applied=true;}
    static class Edit {boolean owns=true;boolean item(String id){return owns;}}
    final View root=new View(),area=new View(),icons=new View(),alphaAnchor=new View(),overlay=new View();
    final TextView clock=new TextView();
    TextView current=clock,clockAlphaAnchor;
    final TextView[] clockLines={new TextView(),new TextView()};
    final Geometry original=new Geometry();
    final Map<View,Geometry> geometry=new IdentityHashMap<>();
    final Queue main=new Queue();
    final Context context=new Context();
    final Edit editPolicy=new Edit();
    boolean active=true,attached=true,layoutDirty,packingSuspended,hidden,keyguard;
    boolean showItem(String id){return !hidden;}
    boolean isKeyguard(View v){return keyguard;}
    View findView(View v,String... names){return current;}
    final ClockWake wake=new ClockWake();
    // IMPLEMENTATION
    Unlock(){
        area.parent=icons.parent=root;clock.parent=area;alphaAnchor.parent=icons;
        geometry.put(clock,original);
        for(TextView row:clockLines){row.alpha=0;geometry.put(row,new Geometry());}
    }
    void setup(){
        wake.start();wake.start();wake.remember(clock);
        context.send("off");clock.alpha=0;
        wake.remember(clock);context.send("on");
    }
    void present(){context.send("present");main.drain();}
    static void blocked(java.util.function.Consumer<Unlock> change,String reason){
        Unlock u=new Unlock();u.setup();change.accept(u);
        float baseline=u.original.alpha;
        u.present();
        check(!u.layoutDirty&&u.clock.alpha==0&&u.original.alpha==baseline,reason);
    }
    public static void main(String[] args){
        Unlock u=new Unlock();u.setup();u.main.tick();
        check(u.clock.alpha==0,"never reveal on first frame");
        u.main.drain();
        check(u.clock.alpha==1&&u.original.alpha==1&&u.original.lastAlpha==1&&u.layoutDirty,"native wake without custom text ticker");
        u=new Unlock();u.setup();u.context.lock.locked=true;u.main.drain();
        check(u.clock.alpha==0,"locked");u.context.lock.locked=false;u.present();
        check(u.clock.alpha==1,"late unlock beyond screen-on budget");
        u=new Unlock();u.setup();u.clockAlphaAnchor=u.clock;u.present();
        check(u.clock.alpha==0&&u.original.lastAlpha==0&&u.original.alpha==1,"split source stays suppressed");
        for(TextView row:u.clockLines)check(row.alpha==1,"split row restored");
        u=new Unlock();u.setup();u.geometry.clear();u.present();
        check(u.clock.alpha==1,"zero native box dropped from selective packing");
        u=new Unlock();u.setup();u.clock.alpha=.5f;u.present();
        check(u.clock.alpha==.5f&&!u.layoutDirty,"ongoing OEM fade");
        u=new Unlock();u.clock.alpha=0;u.setup();u.present();
        check(!u.layoutDirty,"no positive baseline");
        u=new Unlock();u.keyguard=true;u.setup();check(u.context.receiver==null,"keyguard surface");
        u=new Unlock();u.hidden=true;u.setup();check(u.context.receiver==null,"hidden on enable");
        blocked(x->x.hidden=true,"hidden by configuration");
        blocked(x->x.clock.flags.put("mClockVisibleByPolicy",false),"hidden by policy");
        blocked(x->x.clock.flags.put("mClockVisibleByUser",false),"hidden by user");
        blocked(x->x.context.power.interactive=false,"AOD");
        blocked(x->x.context.lock=null,"missing keyguard capability");
        blocked(x->x.context.power=null,"missing power capability");
        blocked(x->x.current=new TextView(),"replacement instance");
        blocked(x->x.clock.transition=0,"clock transition");
        blocked(x->x.area.transition=.3f,"clock parent fade");
        blocked(x->x.icons.alpha=0,"icon region hidden");
        blocked(x->x.alphaAnchor.parent=new View(),"detached icon region");
        blocked(x->x.clock.shown=false,"hidden source");
        blocked(x->x.clock.width=0,"no box");
        blocked(x->x.clock.chars=0,"no content");
        blocked(x->x.original.alpha=.4f,"native dimmed baseline");
        blocked(x->x.original.applied=false,"released placement");
        blocked(x->{x.geometry.clear();x.editPolicy.owns=false;},"unmanaged clock");
        blocked(x->x.packingSuspended=true,"packing fallback");
        blocked(x->x.active=false,"module disabled");
        blocked(x->x.attached=false,"detached");
        u=new Unlock();u.setup();u.main.tick();u.context.send("off");
        check(u.main.next==null,"screen off cancels pending callbacks");
        u.context.send("on");u.wake.stop();u.wake.stop();
        check(u.context.receiver==null&&u.main.next==null,"stop is idempotent");
        System.out.println("Clock unlock: "+checks+" checks passed");
    }
}
"""
production = "\n".join(member(key) for key in (
    "private static float overlayAlpha(", "private static boolean visibleFrame(",
    "float clockRowAlpha(", "void syncClockRowAlpha(", "final class ClockWake extends"))
with tempfile.TemporaryDirectory() as tmp:
    source = Path(tmp) / "Unlock.java"
    source.write_text(harness.replace("// IMPLEMENTATION", production), encoding="utf8")
    subprocess.run(["javac", "-encoding", "UTF-8", "--release", "17", "-d", tmp, source], check=True)
    subprocess.run(["java", "-cp", tmp, "Unlock"], timeout=15, check=True)
