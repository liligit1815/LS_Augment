"""Execute presentation priorities, current-device reads and one-shot expansion against real production code."""
from pathlib import Path
import os,subprocess,tempfile
ROOT=Path(__file__).resolve().parents[1];SRC=ROOT/'android/app/src/main/java/ls/augment/com'
JDK=Path(os.environ.get('JAVA_HOME','C:/Program Files/Android/openjdk/jdk-21.0.8'))/'bin'
files={
'android/service/notification/StatusBarNotification.java':'package android.service.notification;public class StatusBarNotification{}',
'android/graphics/drawable/Drawable.java':'package android.graphics.drawable;public class Drawable{}',
'ls/augment/com/TestEnvironment.java':r'''package ls.augment.com;
import java.util.*;
public class TestEnvironment {
 static int checks;static void check(boolean value,String why){checks++;if(!value)throw new AssertionError(why);}
 static IslandEnvironmentRules put(IslandEnvironmentRules r,char kind,String scene,String pkg,String channel,int mode){
  String raw=r.updated(IslandEnvironmentRules.key(kind,0,scene,pkg,channel),mode);check(raw!=null,"valid rule");return IslandEnvironmentRules.parse(raw);}
 static int first(int... modes){for(int v:modes)if(v!=0)return v;return 0;}
 public static void main(String[] args){
  var all=new IslandEnvironmentRules.Environment("test.foreground",0,true,true,true);
  for(int code=0;code<4096;code++){
   int v=code;int[] m=new int[6];for(int i=0;i<m.length;i++){m[i]=v%4;v/=4;}
   var r=IslandEnvironmentRules.parse("");
   r=put(r,'A',"ongoing","test.source","",m[0]);r=put(r,'F',"*","test.foreground","",m[1]);
   r=put(r,'D',"*","","",m[2]);r=put(r,'U',"*","","",m[3]);r=put(r,'L',"*","","",m[4]);r=put(r,'S',"ongoing","","",m[5]);
   check(r.resolve(0,"ongoing","test.source","rate",0,all)==first(m),"complete rule priority");
   r=put(r,'C',"ongoing","test.source","rate",3);check(r.resolve(0,"ongoing","test.source","rate",0,all)==3,"channel wins every lower rule");
   check(r.resolve(10,"ongoing","test.source","rate",0,all)==0,"another user's rules never apply");
  }
  var r=put(IslandEnvironmentRules.parse(""),'F',"*","test.foreground","",1);r=put(r,'D',"*","","",2);
  check(r.resolve(0,"toast","test.source","",0,all)==1,"foreground first");r=put(r,'X',"*","test.source","",1);
  check(r.resolve(0,"toast","test.source","",0,all)==2,"source exclusion skips only foreground");
  check(r.resolve(0,"notifications","test.source","rate",3,all)==3,"existing ordinary source rule precedes environment");
  check(r.resolve(0,"ongoing","test.other","rate",0,new IslandEnvironmentRules.Environment("test.foreground",10,false,false,false))==0,"same package in different profile does not match");
  check(r.resolve(0,"music","test.source","",0,all)==0,"unmapped native scenes keep original behavior");
  for(String bad:new String[]{"1","0D|0|*||","4D|0|*||","1D|01|*||","1D|-1|*||","2X|0|*|test.source|","1C|0|toast|test.source|YQ","1A|0|notifications|test.source|","1C|0|ongoing|test.source|_w","1D|0|*||,1D|0|*||","1Q|0|*||"})check(IslandEnvironmentRules.parse(bad)==null,"invalid configuration "+bad);
  String channel="速率|测试,频道";String source="2"+IslandNoticeRules.app(0,"test.source")+",3"+IslandNoticeRules.channel(0,"test.source",channel);
  String merged=r.withSources("ongoing",source);check(merged!=null,"source rules merge");var next=IslandEnvironmentRules.parse(merged);
  check(IslandNoticeRules.normalize(next.sourceRules("ongoing")).equals(IslandNoticeRules.normalize(source)),"lossless source channel codec");
  check(next.mode(IslandEnvironmentRules.key('D',0,"*","",""))==2,"editing sources preserves environment");
  check(next.withSources("toast",source)==null,"Toast does not fabricate channels");
  check(next.withSources("notifications",source)==null,"ordinary source rules keep existing owner");
  r=IslandEnvironmentRules.parse("");for(int i=0;i<256;i++)r=put(r,'F',"*","test.app"+i,"",1);
  check(r.updated(IslandEnvironmentRules.key('F',0,"*","test.extra",""),1)==null,"capacity rejects incomplete state");
  var q=new IslandExpansionRequests();Object instance=new Object();
  q.observe("a",instance,1,3);check(q.take("a",instance,1),"new source may expand");check(!q.take("a",instance,1),"revision consumed once");
  q.observe("a",instance,1,3);check(!q.take("a",instance,1),"redraw does not rearm");
  q.observe("a",instance,2,3);check(!q.take("a",instance,1)&&q.take("a",instance,2),"old callback cannot consume new revision");
  q.observe("a",instance,3,1);q.observe("a",instance,3,3);check(!q.take("a",instance,3),"unsuppress does not replay old request");
  q.observe("a",instance,4,3);q.cancel();q.observe("a",instance,4,3);check(!q.take("a",instance,4),"hidden host cancels without rearming");
  q.observe("a",instance,5,3);q.observe("a",instance,5,2);check(!q.take("a",instance,5),"compact change cancels pending request");
  q.retain(Set.of());q.observe("a",instance,5,3);check(q.take("a",instance,5),"new activity after withdrawal can expand");
  var downloads=new IslandDownloadPolicy<String>();downloads.update("a","x",12345,1,true,false,1,100,"a");downloads.update("b","x",12345,2,true,false,2,100,"b");
  check(downloads.choose("a",e->!e.key.equals("a")).key.equals("b"),"hidden current download yields to eligible task");
  check(downloads.choose("b",e->false)==null&&downloads.size()==2,"environment suppression does not delete source state");
  System.out.println("PASS environment policy / lifecycle "+checks);
 }
}''',
'android/content/ComponentName.java':'package android.content;public record ComponentName(String pkg){public String getPackageName(){return pkg;}}',
'android/content/res/Configuration.java':'package android.content.res;public class Configuration{public static int ORIENTATION_LANDSCAPE=2;public int orientation=1;}',
'android/content/res/Resources.java':'package android.content.res;public class Resources{public Configuration config=new Configuration();public Configuration getConfiguration(){return config;}}',
'android/app/NotificationManager.java':'package android.app;public class NotificationManager{public static final int INTERRUPTION_FILTER_UNKNOWN=0,INTERRUPTION_FILTER_ALL=1;public int filter=1;public int getCurrentInterruptionFilter(){return filter;}}',
'android/content/Context.java':'package android.content;public class Context{public android.app.NotificationManager manager=new android.app.NotificationManager();public android.content.res.Resources resources=new android.content.res.Resources();public <T>T getSystemService(Class<T> type){return type.cast(manager);}public android.content.res.Resources getResources(){return resources;}}',
'android/view/Display.java':'package android.view;public class Display{public int id;public int getDisplayId(){return id;}}',
'android/view/WindowInsets.java':'package android.view;public class WindowInsets{public boolean bars=true;public boolean isVisible(int type){return bars;}public static class Type{public static int statusBars(){return 1;}}}',
'android/view/View.java':'package android.view;public class View{public Display display=new Display();public WindowInsets insets=new WindowInsets();public Display getDisplay(){return display;}public WindowInsets getRootWindowInsets(){return insets;}}',
'android/app/ActivityTaskManager.java':'''package android.app;import java.util.*;public class ActivityTaskManager{
 public static class Task{public Object topActivity=new android.content.ComponentName("test.foreground");public Object displayId=0,userId=0;}
 public static class Service{public Object tasks=List.of(new Task());public int calls;public Object getTasks(int n,boolean a,boolean b,int d){calls++;return tasks;}}
 public static Service service=new Service();public static Object getService(){return service;}}''',
'ls/augment/com/hook/SystemUiAdapter.java':'''package ls.augment.com.hook;import java.lang.reflect.*;class SystemUiAdapter{
 static Object field(Object target,String name){try{return target.getClass().getField(name).get(target);}catch(Exception e){return null;}}
 static Object call(Object target,String name,Object... args)throws Exception{for(Method m:target.getClass().getMethods())if(m.getName().equals(name)&&m.getParameterCount()==args.length)return m.invoke(target,args);throw new NoSuchMethodException(name);}}''',
'ls/augment/com/hook/FeatureSettings.java':'package ls.augment.com.hook;class FeatureSettings{static String raw="";static String text(android.content.Context c,String key,String fallback){return raw;}}',
'ls/augment/com/hook/FeatureRuntimeLog.java':'package ls.augment.com.hook;class FeatureRuntimeLog{static int failures;static void state(String a,String b,String c){failures++;}}',
'ls/augment/com/hook/TestPresentation.java':r'''package ls.augment.com.hook;import android.app.*;import ls.augment.com.*;
public class TestPresentation {
 static int checks;static void check(boolean v,String m){checks++;if(!v)throw new AssertionError(m);}
 public static void main(String[] args){
  var c=new android.content.Context();var root=new android.view.View();var service=ActivityTaskManager.service;
  check(IslandPresentation.mode(c,root,0,"ongoing","test.source","rate",2)==2&&service.calls==0,"no configured rules means no environment query");
  var r=IslandEnvironmentRules.parse("");r=IslandEnvironmentRules.parse(r.updated(IslandEnvironmentRules.key('F',0,"*","test.foreground",""),1));
  r=IslandEnvironmentRules.parse(r.updated(IslandEnvironmentRules.key('D',0,"*","",""),2));FeatureSettings.raw=r.updated(IslandEnvironmentRules.key('S',0,"ongoing","",""),3);
  check(IslandPresentation.mode(c,root,0,"ongoing","test.source","rate",0)==1,"actual focused task applies");
  var task=(ActivityTaskManager.Task)((java.util.List<?>)service.tasks).get(0);task.userId=10;
  check(IslandPresentation.mode(c,root,0,"ongoing","test.source","rate",0)==3,"foreign profile falls through");c.manager.filter=2;
  check(IslandPresentation.mode(c,root,0,"ongoing","test.source","rate",0)==2,"real interruption filter applies");
  c.manager.filter=0;check(IslandPresentation.mode(c,root,0,"ongoing","test.source","rate",0)==3,"unknown DND is not treated as enabled");
  task.userId=0;task.displayId=5;check(IslandPresentation.mode(c,root,0,"ongoing","test.source","rate",0)==3,"different display rejected");
  task.displayId="0";check(IslandPresentation.mode(c,root,0,"ongoing","test.source","rate",0)==3,"wrong native type retained as unknown");
  task.displayId=0;int calls=service.calls;
  check(IslandPresentation.mode(c,root,0,"notifications","test.source","rate",2)==2&&service.calls==calls,"source rule resolves before task query");
  r=IslandEnvironmentRules.parse("");r=IslandEnvironmentRules.parse(r.updated(IslandEnvironmentRules.key('U',0,"*","",""),1));FeatureSettings.raw=r.updated(IslandEnvironmentRules.key('L',0,"*","",""),2);
  c.resources.config.orientation=2;check(IslandPresentation.mode(c,root,0,"ongoing","test.source","rate",0)==2,"actual orientation");
  root.insets.bars=false;check(IslandPresentation.mode(c,root,0,"ongoing","test.source","rate",0)==1,"actual inset visibility outranks orientation");
  root.insets=null;check(IslandPresentation.mode(c,root,0,"ongoing","test.source","rate",0)==2,"missing inset does not invent fullscreen");
  FeatureSettings.raw="bad";check(IslandPresentation.mode(c,root,0,"ongoing","test.source","rate",0)==1,"invalid config leaves original source presentation");
  var session=new Object();var first=new IslandEvent("rate","ongoing",0,12345,session,100L,"Proxy","total 10 MiB","1 KiB/s",null,()->{},java.util.List.of());
  var repeated=new IslandEvent("rate","ongoing",0,12345,session,101L,"Proxy","total 10 MiB","1 KiB/s",null,()->{},java.util.List.of());
  check(!first.revision.equals(repeated.revision)&&first.presentation.equals(repeated.presentation),"action revision changes independently of visible content");
  var expansions=new IslandExpansionRequests();expansions.observe(first.key,first.instance,first.presentation,3);
  check(expansions.take(first.key,first.instance,first.presentation),"first actual source can expand");
  expansions.observe(repeated.key,repeated.instance,repeated.presentation,3);check(!expansions.take(repeated.key,repeated.instance,repeated.presentation),"unchanged repost cannot rearm expansion");
  var updated=new IslandEvent("rate","ongoing",0,12345,session,102L,"Proxy","total 11 MiB","2 KiB/s",null,null,java.util.List.of());
  expansions.observe(updated.key,updated.instance,updated.presentation,3);check(expansions.take(updated.key,updated.instance,updated.presentation),"real rate and cumulative changes rearm expansion");
  check(updated.source("test.proxy","rate").presentation.equals(updated.presentation),"attaching source identity retains display revision");
  var button=new IslandEvent("rate","ongoing",0,12345,session,103L,"Proxy","total 11 MiB","2 KiB/s",null,null,java.util.List.of(new IslandEvent.Action("Pause",()->{})));
  check(!button.presentation.equals(updated.presentation),"available visible source action changes the presentation");
  System.out.println("PASS actual presentation environment reads "+checks);
 }
}'''
}
for name in ['IslandEnvironmentRules','IslandExpansionRequests','IslandNoticeRules','IslandDownloadConfig','IslandDownloadPolicy','IslandNotificationProgress','hook/IslandPresentation','hook/IslandEvent']:
 files['ls/augment/com/'+name+'.java']=(SRC/(name+'.java')).read_text(encoding='utf-8')
with tempfile.TemporaryDirectory(prefix='duo-island-environment-') as folder:
 folder=Path(folder)
 for name,value in files.items():
  path=folder/name;path.parent.mkdir(parents=True,exist_ok=True);path.write_text(value,encoding='utf-8')
 subprocess.run([str(JDK/'javac.exe'),'-encoding','UTF-8','--release','17','-d',str(folder),*[str(p) for p in folder.rglob('*.java')]],check=True)
 for main in ['ls.augment.com.TestEnvironment','ls.augment.com.hook.TestPresentation']:
  subprocess.run([str(JDK/'java.exe'),'-cp',str(folder),main],check=True)
