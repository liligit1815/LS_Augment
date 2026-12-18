"""Replay GameAssist's entry, native eligibility check and positive callback against production hooks."""
from pathlib import Path
import os
import subprocess
import tempfile


ROOT = Path(__file__).resolve().parents[1]
HOOK = ROOT / 'android/app/src/main/java/ls/augment/com/hook'
EXTRAS = (HOOK / 'GameExtrasHook.java').read_text(encoding='utf-8')
# C0/F0 and p0/s0 ship with the same versionCode. Keep their field and method contracts separate.
ROUTES = [
    ('Named', 'setBiabloModeEnable', 'showBiabloModeDialog', 'canSetPerformanceMode', 'hideBiabloModeDialog', 'mContext'),
    ('Alert', 'C0', 'F0', 'Q', 'X', 'r'),
    ('Feedback', 'p0', 's0', 'Q', 'X', 'n'),
    ('September', 'j0', 'm0', 'canSetPerformanceMode', 'R', 'l'),
    ('November', 'k0', 'n0', 'canSetPerformanceMode', 'S', 'l'),
]

STUBS = {
    'Context.java': '''package android.content;
public class Context {
    public boolean title=true, message=true, layout=true;
    public Context getResources(){return this;}
    public int getIdentifier(String name,String type,String pkg){
        if(!pkg.equals("cn.nubia.gameassist"))return 0;
        if(type.equals("layout"))return name.equals("game_assist_biablo_mode_dialog")&&layout?1:0;
        if(!type.equals("string"))return 0;
        return (name.equals("biablo_mode_dialog_title")&&title ||
            name.equals("biablo_mode_dialog_content2")&&message)?1:0;
    }
}''',
    'GameOptions.java': '''package ls.augment.com;
public class GameOptions {public static final String HIDE_DIABLO_DIALOG="hide_diablo";}''',
    'XposedInterface.java': '''package io.github.libxposed.api;
public interface XposedInterface {
    interface Hooker {Object intercept(Chain chain) throws Throwable;}
    interface Chain {Object getThisObject();Object getArg(int n);
        Object proceed() throws Throwable;Object proceed(Object[] args) throws Throwable;}
}''',
}

CONTROLLER = """
    static class {name} extends Device {{
        private final Context {context}=resources;
        public boolean {gate}(boolean entering){{checks++;return allowed;}}
        private void {dismiss}(){{dismissed++;}}
        private void {prompt}(Runnable original){{shown++;}}
        public void {entry}(String pkg,boolean enter,boolean confirm){{
            if(enter&&!{gate}(true))return;
            if(enter&&confirm){{prompt(new {name}Action(this,pkg));return;}}
            changes++;
            this.pkg=pkg;
            on=enter;
        }}
        @Override Runnable positive(String pkg){{return new {name}Action(this,pkg);}}
    }}
    static class {name}Child extends {name} {{}}
    static final class {name}Action implements Runnable {{
        final {name} owner;
        final String game;
        {name}Action({name} owner,String game){{this.owner=owner;this.game=game;}}
        public void run(){{
            owner.callbacks++;
            if(owner.fail)throw new IllegalStateException("native action");
            owner.{entry}(game,true,false);
        }}
    }}
"""

JAVA = """package ls.augment.com.hook;
import android.content.Context;
import java.lang.reflect.*;
import java.util.*;
import ls.augment.com.GameOptions;
import io.github.libxposed.api.XposedInterface.Chain;
import io.github.libxposed.api.XposedInterface.Hooker;

class FeatureSettings {
    static boolean enabled,ready=true;
    static Context from(Object value){return value instanceof DiabloTest.OlderK || value instanceof DiabloTest.Legacy
            ? ((DiabloTest.Device)value).resources : null;}
    static boolean hasVerifiedSnapshot(Context c){return ready;}
    static boolean enabled(Context c,String key,boolean fallback){
        return c!=null&&ready&&"hide_diablo".equals(key)&&enabled;
    }
    static void diagnostic(Context c,String name,String value){}
}
class HookTelemetry {
    static final List<String> events=new ArrayList<>();
    static void event(String area,String code){
        if(!"DIABLO".equals(area))throw new AssertionError(area);
        events.add(code);
    }
}
public class DiabloTest {
    static int assertions;
    static void check(boolean ok,String why){assertions++;if(!ok)throw new AssertionError(why);}
    private interface Action {Object run(Chain chain)throws Throwable;}
    private final Map<String,Integer> registered=new HashMap<>();
    private final Map<Method,Hooker> hooks=new HashMap<>();
    private int total,missing;
    private final String PERFORMANCE;
    private final ClassLoader loader=getClass().getClassLoader();
    private final DiabloTest module=this;
    private Method installing;
    private final String reject;
    private DiabloTest prepareFeatureHook(Method method,String id,boolean before){
        if(method.getName().equals(reject))throw new IllegalStateException("registration refused");
        installing=method;
        return this;
    }
    private Hooker intercept(Hooker h){return h;}
    private void registerFeatureHook(Hooker hook){check(hooks.put(installing,hook)==null,"duplicate registration");}
    private void hit(String k,String m){}
    private void missing(String k,String m,Throwable e){missing++;}
    REGISTER
    DiabloTest(Class<?> type,String reject){
        PERFORMANCE=type.getName();this.reject=reject;
        INSTALL
    }

    static class Call implements Chain {
        final Object receiver;final Object[] args;final Method method;
        int calls;
        Call(Object o,Method m,Object[] args){receiver=o;method=m;this.args=args;}
        public Object getThisObject(){return receiver;}
        public Object getArg(int i){return args[i];}
        public Object proceed()throws Throwable{return proceed(args);}
        public Object proceed(Object[] values)throws Throwable{
            check(++calls==1,"OEM method executed more than once");
            return method.invoke(receiver,values);
        }
    }
    void send(Object device,String name,Object... args){
        Method m=hooks.keySet().stream().filter(t->t.getName().equals(name)).findFirst().orElseThrow();
        try{hooks.get(m).intercept(new Call(device,m,args));}catch(Throwable failure){throw new AssertionError(failure);}
    }
    static class Device {
        final Context resources=new Context();
        int checks,shown,changes,dismissed,callbacks;
        String pkg;
        boolean on,allowed=true,fail;
        DiabloTest host;String dialog;
        void prompt(Runnable r){host.send(this,dialog,r);}
        Runnable positive(String pkg){throw new AssertionError();}
    }
    FIXTURES

    static void matrix(Class<? extends Device> type,String entry,String prompt) throws Exception {
        DiabloTest host=new DiabloTest(type,"");
        check(host.hooks.size()==2&&host.missing==0,"incomplete "+entry);
        boolean layout=entry.equals("j0")||entry.equals("k0");
        for(int mask=0;mask<128;mask++){
            Device d=type.getDeclaredConstructor().newInstance();
            d.host=host;d.dialog=prompt;
            boolean enabled=FeatureSettings.enabled=(mask&1)!=0;
            boolean enter=(mask&2)!=0,confirm=(mask&4)!=0;
            d.allowed=(mask&8)!=0;
            d.resources.title=(mask&16)!=0;d.resources.message=(mask&32)!=0;d.resources.layout=(mask&64)!=0;
            boolean verified=entry.equals("setBiabloModeEnable")||
                (layout?d.resources.layout:d.resources.title&&d.resources.message);
            HookTelemetry.events.clear();
            host.send(d,entry,"example",enter,confirm);
            boolean eligible=!enter||d.allowed;
            boolean asks=enter&&confirm&&eligible&&!(enabled&&verified);
            check(d.checks==(enter?1:0),"eligibility "+entry+mask);
            check(d.shown==(asks?1:0),"visible "+entry+mask);
            check(d.changes==(eligible&&!asks?1:0),"native action "+entry+mask);
            check(d.callbacks==0&&d.dismissed==0,"duplicate continuation "+entry+mask);
            if(d.changes>0)check(d.on==enter&&"example".equals(d.pkg),"package and transition");
            check(HookTelemetry.events.contains("entry_"+entry)==(enter&&confirm&&enabled&&verified),"event "+entry);
            if(enter&&confirm&&!enabled&&type.getSuperclass()==Device.class)
                check(HookTelemetry.events.contains("confirmation_disabled"),"disabled flag");
        }

        // Reaching the prompt directly models an inlined or unhooked public entry.
        FeatureSettings.enabled=true;
        Device d=type.getDeclaredConstructor().newInstance();
        d.host=host;d.dialog=prompt;
        Device another=type.getDeclaredConstructor().newInstance();
        host.send(d,prompt,d.positive("game"));
        check(d.callbacks==1&&d.changes==1&&d.dismissed==1&&d.shown==0&&d.on,"positive "+prompt);
        check(d.checks==1&&"game".equals(d.pkg),"positive must re-enter OEM gate");
        d.allowed=false;
        host.send(d,prompt,d.positive("game"));
        check(d.callbacks==2&&d.changes==1&&d.checks==2,"gate still rejects");
        d.allowed=true;
        host.send(d,prompt,another.positive("other.game"));
        host.send(d,prompt,d.positive(""));
        host.send(d,prompt,(Runnable)()->{throw new AssertionError("foreign callback");});
        host.send(d,prompt,(Object)null);
        check(d.shown==4&&d.changes==1&&another.callbacks==0,"ownership");
        d.resources.layout=d.resources.title=false;
        host.send(d,prompt,d.positive("game"));
        check(d.shown==5&&d.callbacks==2,"missing resources");
        d.resources.layout=d.resources.title=true;
        FeatureSettings.enabled=false;
        host.send(d,prompt,d.positive("game"));
        check(d.shown==6&&d.callbacks==2,"disabled");
        FeatureSettings.enabled=true;
        FeatureSettings.ready=false;
        HookTelemetry.events.clear();
        host.send(d,entry,"game",true,true);
        check(d.shown==7&&d.changes==1,"unverified snapshot must not skip");
        if(type.getSuperclass()==Device.class)
            check(HookTelemetry.events.contains("confirmation_not_ready"),"distinguish startup from disabled");
        FeatureSettings.ready=true;
        d.fail=true;
        host.send(d,prompt,d.positive("game"));
        check(d.callbacks==3&&d.shown==7&&HookTelemetry.events.contains("callback_failed"),"never replay failure");
        d.fail=false;
        host.send(d,prompt,d.positive("game"));
        check(d.callbacks==4&&d.changes==2,"recovers after exception");

        DiabloTest missedEntry=new DiabloTest(type,entry);
        check(missedEntry.hooks.size()==1&&missedEntry.missing==1,"independent dialog registration");
        missedEntry.send(d,prompt,d.positive("game"));
        check(d.changes==3&&d.shown==7,"entry registration unavailable");
        DiabloTest missedDialog=new DiabloTest(type,prompt);
        check(missedDialog.hooks.size()==1&&missedDialog.missing==1,"independent entry registration");
        missedDialog.send(d,entry,"game",true,true);
        check(d.changes==4&&d.shown==7,"dialog registration unavailable");
    }

    static class Legacy extends Device {
        private void X(){dismissed++;}
        private void F0(Runnable r){shown++;}
    }
    static class Partial extends Legacy {public void C0(String p,boolean e,boolean c){}}
    static class StaticGate extends Legacy {
        Context r=resources;
        public void C0(String p,boolean e,boolean c){}
        public static boolean Q(boolean e){return true;}
    }
    static class WrongContext extends Legacy {
        Object r=resources;
        public void C0(String p,boolean e,boolean c){}
        public boolean Q(boolean e){return true;}
    }
    static class Unrecognized extends Legacy {public void Z1(String p,boolean e,boolean c){}}
    static class Unknown extends Device {
        public void k0(String p,boolean e,boolean c){}
        void n0(Runnable r){}
        public boolean canSetPerformanceMode(boolean e){return true;}
    }
    static class IncompleteP extends Legacy {
        Context n=resources;
        public boolean Q(boolean e){return true;}
        public void p0(String p,boolean e,boolean c){}
        // The inherited F0 is not s0. Do not mix two similar alert implementations.
    }
    static class WrongFieldP extends Legacy {
        private final Context r=resources;
        private final String n="wrong";
        public boolean Q(boolean e){return true;}
        private void s0(Runnable r){}
        public void p0(String p,boolean e,boolean c){}
    }
    static class WrongReturnP extends Legacy {
        private final Context n=resources;
        public boolean Q(boolean e){return true;}
        private boolean s0(Runnable r){return true;}
        public void p0(String p,boolean e,boolean c){}
    }
    static class NoDismissP extends Device {
        private final Context n=resources;
        public boolean Q(boolean e){return true;}
        private void s0(Runnable r){}
        public void p0(String p,boolean e,boolean c){}
    }
    static class IncompleteJ extends Device {
        private final Context l=resources;
        private void n0(Runnable r){}
        public boolean canSetPerformanceMode(boolean e){return true;}
        private void R(){}
        public void j0(String p,boolean e,boolean c){}
    }
    static class OlderK extends Device {
        private void n0(Runnable r){}
        public boolean canSetPerformanceMode(boolean e){return true;}
        public void k0(String p,boolean e,boolean c){if(e&&c)shown++;else changes++;}
    }
    static class Mixed extends OlderK {public void C0(String p,boolean e,boolean c){}}

    public static void main(String[] args)throws Exception {
        CASES
        for(Class<?> type:new Class<?>[]{Unknown.class,WrongContext.class,StaticGate.class,Partial.class,
                Unrecognized.class,IncompleteJ.class,IncompleteP.class,WrongFieldP.class,WrongReturnP.class,
                NoDismissP.class}){
            DiabloTest test=new DiabloTest(type,"");
            check(test.hooks.isEmpty()&&test.missing>0,"invalid "+type);
        }
        FeatureSettings.enabled=true;
        DiabloTest old=new DiabloTest(Mixed.class,"");
        Mixed mixed=new Mixed();
        old.send(mixed,"k0","game",true,true);
        check(mixed.changes==1&&mixed.shown==0&&old.hooks.size()==1,"inherited older entry and partial C0");
        Legacy legacy=new Legacy();
        DiabloTest callback=new DiabloTest(Legacy.class,"");
        Runnable action=()->legacy.callbacks++;
        legacy.resources.title=false;
        callback.send(legacy,"F0",action);
        legacy.resources.title=true;
        callback.send(legacy,"F0",action);
        check(legacy.callbacks==1&&legacy.dismissed==1&&legacy.shown==1,"legacy confirmation");
        callback.send(legacy,"F0",(Runnable)()->callback.send(legacy,"F0",action));
        check(legacy.callbacks==1&&legacy.shown==2,"no recursive callback");
        System.out.println("PASS GameAssist confirmation: "+assertions+" checks, 5 entry families, subclasses and callback fallback");
    }
}
"""


def fixture():
    controllers, calls = [], []
    for name, entry, prompt, gate, dismiss, context in ROUTES:
        controllers.append(CONTROLLER.format(name=name, entry=entry, prompt=prompt, gate=gate,
                                             dismiss=dismiss, context=context))
        for suffix in ('', 'Child'):
            calls.append(f'matrix({name}{suffix}.class,"{entry}","{prompt}");')
    register = EXTRAS[EXTRAS.index('    private void register('):EXTRAS.index('    private void missing(')]
    install = EXTRAS.split('    private void assist(){', 1)[1].split('        GamePerformanceMonitorHook.install(', 1)[0]
    return (JAVA.replace('FIXTURES', '\n'.join(controllers)).replace('CASES', '\n        '.join(calls))
            .replace('REGISTER', register).replace('INSTALL', install))


def main():
    jdk = Path(os.environ['JAVA_HOME']) / 'bin'
    with tempfile.TemporaryDirectory(prefix='duo-diablo-') as temp:
        folder = Path(temp)
        sources = [HOOK / name for name in ('GameDiabloConfirmation.java', 'HookCompatibility.java', 'TargetReflection.java')]
        for name, text in {**STUBS, 'DiabloTest.java': fixture()}.items():
            java = folder / name
            java.write_text(text, encoding='utf-8')
            sources.append(java)
        subprocess.run([jdk / 'javac', '-encoding', 'UTF-8', '-d', folder, *sources], check=True)
        subprocess.run([jdk / 'java', '-cp', folder, 'ls.augment.com.hook.DiabloTest'], check=True)


if __name__ == '__main__':
    main()
