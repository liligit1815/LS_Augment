"""Execute production Toast capture, policy and native token cleanup against timed framework doubles."""
import ast
import os
import subprocess
import tempfile
from pathlib import Path

ROOT=Path(__file__).resolve().parents[1]
SRC=ROOT/'android/app/src/main/java/ls/augment/com'
tree=ast.parse((ROOT/'tools/test-native-island-takeover.py').read_text('utf-8'))
base=next(ast.literal_eval(n.value) for n in tree.body if isinstance(n,ast.Assign) and any(isinstance(t,ast.Name) and t.id=='files' for t in n.targets))
files={'ls/augment/com/hook/AugmentModule.java':base['ls/augment/com/hook/AugmentModule.java']}
files.update({
 'android/service/notification/StatusBarNotification.java':'package android.service.notification;public class StatusBarNotification{}',
 'android/os/SystemClock.java':'package android.os;public class SystemClock{public static long now=10000;public static long elapsedRealtime(){return now;}}',
 'android/os/Looper.java':'package android.os;public class Looper{public static Looper getMainLooper(){return new Looper();}}',
 'android/os/Handler.java':'''package android.os;import java.util.*;public class Handler{
 record Job(Runnable run,long at){}static final List<Job> jobs=new ArrayList<>();public Handler(Looper l){}
 public void post(Runnable r){postDelayed(r,0);}public void postDelayed(Runnable r,long ms){jobs.add(new Job(r,SystemClock.now+ms));}
 public void removeCallbacks(Runnable r){jobs.removeIf(j->j.run==r);}
 public static void drain(){int n=0;while(true){Job next=jobs.stream().filter(j->j.at<=SystemClock.now).findFirst().orElse(null);if(next==null)return;jobs.remove(next);if(++n>300)throw new AssertionError("loop");next.run.run();}}
 public static void advance(long ms){SystemClock.now+=ms;drain();}}''',
 'android/os/IBinder.java':'package android.os;public interface IBinder{}',
 'android/os/UserHandle.java':'package android.os;public record UserHandle(int id){public static UserHandle getUserHandleForUid(int uid){return new UserHandle(uid/100000);}}',
 'android/graphics/drawable/Drawable.java':'package android.graphics.drawable;public class Drawable{}',
 'android/view/Display.java':'package android.view;public class Display{public int id;public int getDisplayId(){return id;}}',
 'android/view/View.java':'package android.view;public class View{public Display display=new Display();public Display getDisplay(){return display;}}',
 'android/content/pm/ApplicationInfo.java':'package android.content.pm;public record ApplicationInfo(String pkg){}',
 'android/content/pm/PackageManager.java':'''package android.content.pm;public class PackageManager{
 public String[] names={"test.toast"};public String[] getPackagesForUid(int uid){return names;}
 public ApplicationInfo getApplicationInfo(String pkg,int flags){return new ApplicationInfo(pkg);}
 public CharSequence getApplicationLabel(ApplicationInfo info){return "Toast source";}
 public android.graphics.drawable.Drawable getApplicationIcon(ApplicationInfo info){return new android.graphics.drawable.Drawable();}}''',
 'android/content/Context.java':'''package android.content;import android.os.*;public class Context{
 public android.content.pm.PackageManager pm=new android.content.pm.PackageManager();public android.content.pm.PackageManager getPackageManager(){return pm;}
 public Context createContextAsUser(UserHandle u,int f){return this;}}''',
 'android/app/ITransientNotificationCallback.java':'package android.app;public interface ITransientNotificationCallback{}',
 'android/widget/ToastPresenter.java':'''package android.widget;import android.os.*;public class ToastPresenter{
 public String pkg;public IBinder token;public ToastPresenter(String p,IBinder t){pkg=p;token=t;}
 public String getPackageName(){return pkg;}public IBinder getToken(){return token;}}''',
 'ls/augment/com/NativeIslandSceneOptions.java':'package ls.augment.com;public class NativeIslandSceneOptions{public static String key(String scene){return "scene_"+scene;}}',
 'ls/augment/com/SystemUiOptions.java':'package ls.augment.com;public class SystemUiOptions{public static final String PREFIX="test_";}',
 'ls/augment/com/hook/FeatureSettings.java':'package ls.augment.com.hook;public class FeatureSettings{static String raw="";static String text(android.content.Context c,String k,String fallback){return raw;}}',
 'ls/augment/com/hook/IslandSceneSelection.java':'package ls.augment.com.hook;public class IslandSceneSelection{static boolean on=true;static boolean enabled(android.content.Context c,String scene){return on;}}',
 'ls/augment/com/hook/FeatureRuntimeLog.java':'package ls.augment.com.hook;public class FeatureRuntimeLog{static void state(String a,String b,String c){}}',
 'com/android/systemui/toast/ToastUI.java':'''package com.android.systemui.toast;
 import android.os.*;import android.app.*;import android.widget.*;import ls.augment.com.hook.AugmentModule;
 public class ToastUI{public ToastPresenter mPresenter;public boolean queued,failHide;public int shows,hides,callbacks,finishTokens;
 public void showToast(int uid,String pkg,IBinder token,CharSequence text,IBinder window,int duration,ITransientNotificationCallback callback,int display){
 AugmentModule.run(this,"showToast",new Class<?>[]{int.class,String.class,IBinder.class,CharSequence.class,IBinder.class,int.class,ITransientNotificationCallback.class,int.class},
 new Object[]{uid,pkg,token,text,window,duration,callback,display},a->{shows++;if(!queued)mPresenter=new ToastPresenter(pkg,token);return null;});}
 public void hideToast(String pkg,IBinder token){AugmentModule.run(this,"hideToast",new Class<?>[]{String.class,IBinder.class},new Object[]{pkg,token},a->{
 if(failHide)throw new IllegalStateException("native hide failed");if(mPresenter!=null&&mPresenter.token==token&&mPresenter.pkg.equals(pkg)){hides++;callbacks++;finishTokens++;mPresenter=null;}return null;});}}
''',
})
magic=(SRC/'hook/MagicIslandScenes.java').read_text('utf-8')
start=magic.index('    static Method exact(');end=magic.index('{',start)+1;depth=1
while depth:
 depth+=(magic[end]=='{')-(magic[end]=='}');end+=1
files['ls/augment/com/hook/MagicIslandScenes.java']='package ls.augment.com.hook;import java.lang.reflect.*;class MagicIslandScenes{'+magic[start:end]+'}'
files['ls/augment/com/hook/IslandPresentation.java']='package ls.augment.com.hook;class IslandPresentation{static int value;static int mode(android.content.Context c,android.view.View root,int user,String scene,String pkg,String channel,int source){return value;}}'
for name in ('IslandToastRules','IslandDownloadConfig','IslandNoticeRules','IslandEnvironmentRules','IslandNotificationProgress','hook/IslandToastEvents','hook/IslandEvent'):
 files['ls/augment/com/'+name+'.java']=(SRC/(name+'.java')).read_text('utf-8')
files['ls/augment/com/TestToastRules.java']=r'''package ls.augment.com;import java.util.*;
public class TestToastRules{
 public static int run(){int count=0;
  for(String bad:new String[]{";","0|test.toast|1|0|0|0|0||","0|test.toast|1|21|0|0|0||","0|test.toast|4|5|0|0|0||","-1|test.toast|1|5|0|0|0||","01|test.toast|1|5|0|0|0||","0|test.toast|1|5|2|0|0||","0|test.toast|1|5|0|0|0|bad==|","0|test.toast|1|5|0|0|0|_w|"}){count++;if(IslandToastRules.parse(bad)!=null)throw new AssertionError("invalid "+bad);}
  var rules=IslandToastRules.parse("");String raw=rules.updated(0,"test.toast",new IslandToastRules.Rule(2,20,true,true,false,"成功\nOK","失败"));
  count++;if(raw==null||!raw.equals(IslandToastRules.normalize(raw)))throw new AssertionError("round trip");
  var rule=IslandToastRules.parse(raw).rule(0,"test.toast");
  count++;if(!rule.accepts("操作成功")||!rule.accepts("ok now")||rule.accepts("成功但失败")||rule.accepts("none"))throw new AssertionError("keywords");
  count++;if(IslandToastRules.parse(raw).rule(10,"test.toast")!=null)throw new AssertionError("user");
  count++;if(IslandToastRules.parse(raw+";"+raw)!=null)throw new AssertionError("duplicate");
  count++;if(!IslandToastRules.parse(raw).updated(0,"test.toast",null).isEmpty())throw new AssertionError("remove");
  count++;if(!IslandToastRules.keywords(" OK \r\n\nOK\n done ").equals("OK\ndone"))throw new AssertionError("normalize");
  for(String bad:new String[]{"x".repeat(129),"a\u0000b",String.join("\n",java.util.stream.IntStream.range(0,33).mapToObj(i->"a"+i).toList())}){count++;if(IslandToastRules.keywords(bad)!=null)throw new AssertionError("bounded keywords");}
  rule=new IslandToastRules.Rule(1,5,true,false,false,"","");count++;if(!rule.accepts("all"))throw new AssertionError("empty rules pass");
  rule=new IslandToastRules.Rule(1,5,false,false,false,"","a.b");count++;if(!rule.accepts("axb")||rule.accepts("a.b"))throw new AssertionError("literal matching");
  rules=IslandToastRules.parse("");for(int i=0;i<64;i++)rules=IslandToastRules.parse(rules.updated(0,"test.app"+i,IslandToastRules.Rule.defaults()));
  count++;if(rules.updated(0,"test.app64",IslandToastRules.Rule.defaults())!=null)throw new AssertionError("bounded applications");
  return count;
 }
}'''
files['ls/augment/com/hook/TestToast.java']=r'''package ls.augment.com.hook;
import java.util.*;import android.os.*;import android.content.*;import android.view.*;import android.widget.*;import com.android.systemui.toast.*;import ls.augment.com.*;
public class TestToast{
 static int checks,changes,expands,user;static boolean allowed=true;static Context context=new Context();static View root=new View();static IslandToastEvents events;
 static class Token implements IBinder{}public static class Child extends ToastUI{}
 static void check(boolean value,String why){checks++;if(!value)throw new AssertionError(why);}
 static void rule(int mode,int seconds,boolean first,boolean update){FeatureSettings.raw="0|test.toast|"+mode+"|"+seconds+"|0|"+(first?1:0)+"|"+(update?1:0)+"||";events.snapshot(user,true);}
 static void reset(){if(events!=null)events.close();allowed=true;user=0;IslandSceneSelection.on=true;IslandPresentation.value=0;FeatureSettings.raw="";root=new View();context=new Context();
 events=new IslandToastEvents(context,root,()->changes++,()->allowed,()->user);events.start();}
 static Token show(ToastUI host,String text){Token token=new Token();host.showToast(12345,"test.toast",token,text,new Token(),0,null,0);Handler.drain();return token;}
 static IslandEvent only(){var values=events.snapshot(user,true);check(values.size()==1,"one actual toast event");return values.values().iterator().next();}
 static void drawn(IslandEvent event){events.presented(event,true,()->expands++);Handler.drain();}
 public static void main(String[] args)throws Exception{
  checks+=TestToastRules.run();var module=new AugmentModule();var loader=TestToast.class.getClassLoader();
  ClassLoader missing=new ClassLoader(loader){@Override protected Class<?> loadClass(String n,boolean r)throws ClassNotFoundException{if(n.equals("android.widget.ToastPresenter"))throw new ClassNotFoundException(n);return super.loadClass(n,r);}};
  check(IslandToastEvents.install(module,missing)==0,"missing capability keeps native path");check(IslandToastEvents.install(module,loader)==2,"exact capture and native end hooks");
  reset();var host=new ToastUI();show(host,"default");check(host.shows==1&&events.snapshot(0,true).isEmpty(),"no selected app keeps native");
  rule(1,5,false,false);var token=show(host," Actual message ");var first=only();check(first.detail.equals("Actual message")&&first.compact.equals("Actual message")&&first.title.equals("Toast source")&&first.icon!=null,"source text identity and image");
  check(first.open==null&&first.actions.isEmpty(),"no invented business actions");drawn(first);check(host.hides==0,"copy retains original");
  host.hideToast("test.toast",token);Handler.drain();check(only()==first,"native toast end does not erase configured island duration");
  Handler.advance(4999);check(only()==first,"before configured expiry");Handler.advance(1);check(events.snapshot(0,true).isEmpty(),"deadline withdraws");
  reset();rule(2,5,true,true);host=new Child();token=show(host,"first");first=only();check(host.hides==0,"no replacement before confirmed frame");
  events.presented(first,false,()->expands++);Handler.drain();check(host.hides==1&&host.callbacks==1&&host.finishTokens==1&&expands==0,"original cleanup intact while expansion waits");
  drawn(first);drawn(first);check(expands==1,"first expansion consumed once");
  Handler.advance(200);show(host,"second");var second=only();check(second.instance==first.instance&&second.revision!=first.revision,"different text updates same active source");drawn(first);check(host.hides==1,"old frame cannot hide newer toast");drawn(second);check(host.hides==2&&expands==2,"update expansion and replacement");
  Handler.advance(100);show(host,"second");check(only()==second,"duplicate does not create a revision");drawn(second);check(host.hides==3&&expands==2,"duplicate may hide matching source without re-expansion");
  Handler.advance(4900);check(events.snapshot(0,true).isEmpty(),"dedupe does not extend expiry");show(host,"third");check(only().instance!=second.instance,"new lifecycle after expiry");
  reset();rule(2,5,false,false);host=new ToastUI();show(host,"unshown");Handler.advance(5000);check(host.hides==0&&events.snapshot(0,true).isEmpty(),"unshown island cannot replace native");
  reset();rule(2,5,false,false);host=new ToastUI();host.queued=true;token=show(host,"queued");first=only();host.mPresenter=new ToastPresenter("another.app",new Token());drawn(first);check(host.hides==0,"different package and token not hidden");
  host.mPresenter=new ToastPresenter("test.toast",new Token());Handler.advance(50);check(host.hides==0,"same package new token not hidden");host.mPresenter=new ToastPresenter("test.toast",token);Handler.advance(50);check(host.hides==1,"queued source hidden only after exact presenter appears");
  reset();rule(2,5,false,false);host=new ToastUI();token=show(host,"cancel");first=only();host.hideToast("test.toast",token);Handler.drain();drawn(first);check(host.hides==1,"native cancellation cancels replacement request");
  reset();rule(2,5,false,false);host=new ToastUI();show(host,"update policy");first=only();rule(1,5,false,false);drawn(first);check(host.hides==0&&events.snapshot(0,true).isEmpty(),"configuration changes invalidate old frame and content");
  reset();rule(2,5,false,false);host=new ToastUI();show(host,"lock");first=only();allowed=false;drawn(first);check(host.hides==0&&events.snapshot(0,false).isEmpty(),"lock/environment failure keeps native");allowed=true;check(events.snapshot(0,true).isEmpty(),"unlock never replays old toast");
  reset();rule(2,5,true,false);host=new ToastUI();show(host,"user");first=only();user=10;int before=expands;drawn(first);check(host.hides==0&&events.snapshot(10,true).isEmpty()&&expands==before,"user switch clears old toast before replacement and expansion");
  reset();rule(2,5,true,false);host=new ToastUI();show(host,"display");first=only();root.display.id=1;before=expands;drawn(first);Handler.advance(50);check(host.hides==0&&events.snapshot(0,true).isEmpty()&&expands==before,"display move cannot hide or expand another display's Toast");
  reset();rule(2,5,false,false);host=new ToastUI();show(host,"disable");first=only();IslandSceneSelection.on=false;drawn(first);check(host.hides==0&&events.snapshot(0,true).isEmpty(),"scene disabled retains native");
  reset();rule(1,5,false,false);host=new ToastUI();
  for(int i=0;i<7;i++){int uid=i==0?1012345:12345,display=i==1?1:0;String pkg=i==2?"ls.augment.com":i==3?"wrong.app":"test.toast";String text=i==4?" ":i==5?"x".repeat(16385):"ignored";IBinder id=i==6?null:new Token();
   host.showToast(uid,pkg,id,text,new Token(),0,null,display);Handler.drain();check(events.snapshot(0,true).isEmpty(),"reject invalid identity/input "+i);}
  context.pm.names=new String[]{"wrong.uid"};show(host,"uid");check(events.snapshot(0,true).isEmpty(),"source package must belong to UID");
  reset();rule(1,5,false,false);FeatureSettings.raw="0|test.toast|1|5|1|0|0|T0s|RkFJTA";host=new ToastUI();show(host,"unmatched");check(events.snapshot(0,true).isEmpty()&&host.hides==1,"whitelist mismatch ends original explicitly");show(host,"OK but fail");check(host.hides==2&&events.snapshot(0,true).isEmpty(),"blacklist wins");show(host,"ok good");drawn(only());check(host.hides==2,"passing copied toast retains original");
  reset();rule(3,5,false,false);host=new ToastUI();show(host,"pass");check(host.hides==0&&events.snapshot(0,true).isEmpty(),"filter-only without words passes original");
  FeatureSettings.raw="0|test.toast|3|5|0|0|0||YmFk";show(host,"bad");check(host.hides==1&&events.snapshot(0,true).isEmpty(),"filter-only excludes text without a fake island");
  reset();rule(2,5,false,false);host=new ToastUI();host.failHide=true;show(host,"failure");drawn(only());check(host.mPresenter!=null&&host.hides==0,"native failure remains original and does not crash");
  reset();rule(2,5,false,false);host=new ToastUI();show(host,"close");first=only();events.close();drawn(first);check(host.hides==0,"closed host cannot hide native");
  reset();rule(2,5,true,true);IslandPresentation.value=1;host=new ToastUI();show(host,"suppressed");check(host.hides==0&&events.snapshot(0,true).isEmpty(),"environment off retains actual original Toast");
  reset();rule(2,5,true,true);IslandPresentation.value=2;host=new ToastUI();before=expands;show(host,"compact");drawn(only());check(expands==before&&host.hides==1,"compact preserves replacement without automatic expansion");
  reset();rule(1,5,false,false);IslandPresentation.value=3;host=new ToastUI();before=expands;show(host,"expanded");drawn(only());check(expands==before+1,"explicit environment expands with source defaults off");
  reset();rule(2,5,true,true);host=new ToastUI();show(host,"pending then suppressed");first=only();IslandPresentation.value=1;drawn(first);Handler.advance(50);check(host.hides==0&&events.snapshot(0,true).isEmpty(),"environment change cancels pending native replacement");
  IslandPresentation.value=0;check(events.snapshot(0,true).isEmpty(),"environment recovery never replays discarded Toast");
  System.out.println("PASS Toast rules, source identity and lifecycle: "+checks+" checks");
 }
}'''
with tempfile.TemporaryDirectory(prefix='duo-toast-') as temp:
 folder=Path(temp)
 for name,content in files.items():
  path=folder/name;path.parent.mkdir(parents=True,exist_ok=True);path.write_text(content,'utf-8')
 jdk=Path(os.environ.get('JAVA_HOME','C:/Program Files/Android/openjdk/jdk-21.0.8'))/'bin'
 subprocess.run([jdk/'javac','-encoding','UTF-8','-d',folder,*folder.rglob('*.java')],check=True)
 subprocess.run([jdk/'java','-cp',folder,'ls.augment.com.hook.TestToast'],check=True)
