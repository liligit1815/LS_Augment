"""Exercise production continuous-notification data, identity, source actions and withdrawal."""
import ast
import os
import subprocess
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SRC = ROOT / 'android/app/src/main/java/ls/augment/com'
tree = ast.parse((ROOT / 'tools/test-island-download-runtime.py').read_text('utf-8'))
files = next(ast.literal_eval(n.value) for n in tree.body if isinstance(n, ast.Assign)
             and any(isinstance(t, ast.Name) and t.id == 'FILES' for t in n.targets))
files.update({
    'ls/augment/com/hook/IslandMessageAvatar.java':'package ls.augment.com.hook;class IslandMessageAvatar{static android.graphics.drawable.Drawable load(android.content.Context c,android.service.notification.StatusBarNotification s){return null;}}',
    'android/content/Context.java': '''package android.content;public class Context{
      public android.content.pm.PackageManager getPackageManager(){return new android.content.pm.PackageManager();}}''',
    'android/content/pm/PackageManager.java': '''package android.content.pm;public class PackageManager{
      public Object getApplicationInfo(String p,int f){return p;}public CharSequence getApplicationLabel(Object o){return "App";}
      public static android.graphics.drawable.Drawable icon=new android.graphics.drawable.Drawable();public static boolean fail;
      public android.graphics.drawable.Drawable getApplicationIcon(String p){if(fail)throw new SecurityException();return icon;}}''',
    'android/graphics/drawable/Drawable.java': 'package android.graphics.drawable;public class Drawable{}',
    'android/graphics/drawable/Icon.java': '''package android.graphics.drawable;public class Icon{
      public Drawable value=new Drawable();public boolean fail;
      public Drawable loadDrawable(android.content.Context c){if(fail)throw new SecurityException();return value;}}''',
    'android/os/Build.java': 'package android.os;public class Build{public static class VERSION{public static int SDK_INT=36;}}',
    'android/os/Bundle.java': '''package android.os;import java.util.*;public class Bundle extends HashMap<String,Object>{
      public int getInt(String k,int d){Object v=get(k);return v instanceof Integer?(int)v:d;}
      public boolean getBoolean(String k,boolean d){Object v=get(k);return v instanceof Boolean?(boolean)v:d;}
      public String getString(String k,String d){Object v=get(k);return v instanceof String?(String)v:d;}
      public CharSequence getCharSequence(String k){Object v=get(k);return v instanceof CharSequence?(CharSequence)v:null;}
      public CharSequence[] getCharSequenceArray(String k){return (CharSequence[])get(k);}}''',
    'android/app/ActivityManager.java': 'package android.app;public class ActivityManager{public static int user;public static int getCurrentUser(){return user;}}',
    'android/app/ActivityOptions.java': '''package android.app;public class ActivityOptions{
      public static final int MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS=3,MODE_BACKGROUND_ACTIVITY_START_ALLOWED=1;
      public static ActivityOptions makeBasic(){return new ActivityOptions();}public void setPendingIntentBackgroundActivityStartMode(int m){}
      public android.os.Bundle toBundle(){return new android.os.Bundle();}}''',
    'android/app/PendingIntent.java': '''package android.app;public class PendingIntent{public int sends;
      public void send(android.content.Context c,int code,Object intent,Object done,Object h,Object p,android.os.Bundle b){sends++;}}''',
    'android/app/Notification.java': '''package android.app;public class Notification{
      public static final int FLAG_ONGOING_EVENT=2,FLAG_GROUP_SUMMARY=512,FLAG_ONLY_ALERT_ONCE=8,VISIBILITY_SECRET=-1;
      public static final String EXTRA_MEDIA_SESSION="media",EXTRA_TEMPLATE="template",EXTRA_PROGRESS="progress",EXTRA_PROGRESS_MAX="max",
        EXTRA_PROGRESS_INDETERMINATE="indeterminate",EXTRA_TITLE="title",EXTRA_TITLE_BIG="titleBig",EXTRA_TEXT="text",
        EXTRA_SUB_TEXT="subtext",EXTRA_BIG_TEXT="bigtext",EXTRA_INFO_TEXT="info",EXTRA_TEXT_LINES="lines";
      public static final String CATEGORY_TRANSPORT="transport",CATEGORY_NAVIGATION="navigation",CATEGORY_CALL="call",CATEGORY_ALARM="alarm";
      public int flags=2,visibility;public String channel="clash_status_channel",category;
      public android.os.Bundle extras=new android.os.Bundle();public Action[] actions;public PendingIntent contentIntent,fullScreenIntent;
      public Object contentView,bigContentView,headsUpContentView;public String getChannelId(){return channel;}
      public android.graphics.drawable.Icon largeIcon,smallIcon;public android.graphics.drawable.Icon getLargeIcon(){return largeIcon;}public android.graphics.drawable.Icon getSmallIcon(){return smallIcon;}
      public static class Action{public CharSequence title;public PendingIntent actionIntent;public Object[] remote,data;public boolean auth;
        public Action(String t,PendingIntent p){title=t;actionIntent=p;}public Object[] getRemoteInputs(){return remote;}
        public Object[] getDataOnlyRemoteInputs(){return data;}public boolean isAuthenticationRequired(){return auth;}}}''',
    'android/service/notification/NotificationListenerService.java': '''package android.service.notification;public class NotificationListenerService{
      public StatusBarNotification[] values=new StatusBarNotification[0];public RankingMap ranking=new RankingMap();public boolean fail;
      public StatusBarNotification[] getActiveNotifications(){if(fail)throw new SecurityException();return values;}
      public StatusBarNotification[] getActiveNotifications(String[] keys){return java.util.Arrays.stream(getActiveNotifications()).filter(n->java.util.Arrays.asList(keys).contains(n.key)).toArray(StatusBarNotification[]::new);}
      public RankingMap getCurrentRanking(){return ranking;}
      public static class Ranking{public int importance=2,effects;public boolean suspended,interruption=true;public int getImportance(){return importance;}
        public boolean isSuspended(){return suspended;}public boolean matchesInterruptionFilter(){return interruption;}public int getSuppressedVisualEffects(){return effects;}
        public android.app.NotificationChannel getChannel(){return new android.app.NotificationChannel();}}
      public static class RankingMap{public Ranking rank=new Ranking();public boolean found=true;public boolean getRanking(String k,Ranking out){
        out.importance=rank.importance;out.effects=rank.effects;out.suspended=rank.suspended;out.interruption=rank.interruption;return found;}}}''',
    'ls/augment/com/SystemUiOptions.java': 'package ls.augment.com;public class SystemUiOptions{public static final String ISLAND="island";}',
    'ls/augment/com/NativeIslandSceneOptions.java': 'package ls.augment.com;public class NativeIslandSceneOptions{public static String key(String s){return "scene_"+s;}}',
    'ls/augment/com/hook/IslandSceneSelection.java': '''package ls.augment.com.hook;class IslandSceneSelection{
      static boolean enabled(android.content.Context c,String s){return FeatureSettings.enabled(c,ls.augment.com.SystemUiOptions.ISLAND)
        &&FeatureSettings.enabled(c,ls.augment.com.NativeIslandSceneOptions.key(s));}}''',
    'ls/augment/com/hook/FeatureRuntimeLog.java': 'package ls.augment.com.hook;class FeatureRuntimeLog{static void event(String a,String b){}static void state(String s,String v,String d){}}',
})
HARNESS = r'''package ls.augment.com.hook;
import java.util.*;import android.app.*;import android.service.notification.*;import ls.augment.com.*;
public class TestOngoing {
 static int checks;static void check(boolean ok,String why){checks++;if(!ok)throw new AssertionError(why);}
 static StatusBarNotification note(String key,long time){var s=new StatusBarNotification(key,time,0);s.pkg="com.github.metacubex.clash.meta";
  s.notification.extras.clear();s.notification.extras.put("title","Profile");s.notification.extras.put("text","↑ 2 KiB/s  ↓ 1.5 MiB/s");
  s.notification.extras.put("subtext","↑ 10 MiB  ↓ 2 GiB");s.notification.contentIntent=new PendingIntent();s.notification.flags|=8;return s;}
 static String channel(StatusBarNotification s){return IslandDownloadConfig.channel(s.user,s.pkg,s.notification.channel);}
 static IslandEvent one(Map<String,IslandEvent> m){check(m.size()==1,"one source activity");return m.values().iterator().next();}
 public static void main(String[] args){
  var context=new android.content.Context();var source=new IslandOngoingNotifications(context);var listener=new NotificationListenerService();
  var s=note("proxy",100);listener.values=new StatusBarNotification[]{s};
  FeatureSettings.values.put(SystemUiOptions.ISLAND,"1");FeatureSettings.values.put(IslandOngoingConfig.ENABLED,"1");
  check(source.snapshot(listener,0,true).isEmpty(),"empty selection cannot admit every ongoing service");
  String discovery=FeatureSettings.diagnostics.get(IslandOngoingConfig.DISCOVERED);
  check(discovery.contains(channel(s))&&!discovery.contains("Profile")&&!discovery.contains("KiB"),"only channel metadata is persisted");
  FeatureSettings.values.put(IslandOngoingConfig.CHANNELS,channel(s));var first=one(source.snapshot(listener,0,true));
  check(first.compact.contains("/s")&&!first.compact.contains("GiB"),"LOW ongoing only-alert-once displays real speed before totals");
  check(first.contentFields.get("emphasis").equals(first.compact)&&first.contentFields.get("rate_detail").contains("累计流量：")&&!first.contentFields.get("rate_detail").contains(first.compact),"rate and totals render in independent rows");
  check(first.title.equals("Profile")&&first.detail.contains("实时速率：")&&first.detail.contains("累计流量：")&&first.detailLines>2,"expanded preserves independent fields");
  check(first.actions.isEmpty(),"no fabricated stop/connection action");first.open.run();check(s.notification.contentIntent.sends==1,"current original source opens");
  var next=note("proxy",101);next.notification.contentIntent=s.notification.contentIntent;next.notification.extras.put("text","↑ 0 Bytes/s  ↓ 0 Bytes/s");
  listener.values=new StatusBarNotification[]{next};source.posted(next);var changed=one(source.snapshot(listener,0,true));
  check(first.instance==changed.instance&&!first.revision.equals(changed.revision)&&first.key.equals(changed.key),"live updates retain one activity identity");
  first.open.run();check(s.notification.contentIntent.sends==1,"stale revision cannot dispatch old control");changed.open.run();check(s.notification.contentIntent.sends==2,"new revision preserves actual launch action");
  var stop=new PendingIntent();next.notification.actions=new Notification.Action[]{new Notification.Action("Stop",stop),new Notification.Action("Reply",new PendingIntent()),new Notification.Action("Unlock",new PendingIntent())};
  next.notification.actions[1].remote=new Object[]{new Object()};next.notification.actions[2].auth=true;
  changed=one(source.snapshot(listener,0,true));check(changed.actions.size()==1,"reply and authentication controls retain native path");
  changed.actions.get(0).run.run();check(stop.sends==1,"source-provided action executes");
  FeatureSettings.values.put(IslandOngoingConfig.CHANNELS,"");changed.actions.get(0).run.run();check(stop.sends==1,"deselected channel immediately revokes action");
  FeatureSettings.values.put(IslandOngoingConfig.CHANNELS,channel(next));
  source.removed(s);check(one(source.snapshot(listener,0,true)).instance==changed.instance,"older removal cannot remove newer update");
  source.removed(next);check(source.snapshot(listener,0,true).isEmpty(),"removal tombstone rejects stale service snapshot");
  source.posted(next);var recreated=one(source.snapshot(listener,0,true));check(recreated.instance!=changed.instance,"actual repost creates new activity even at same timestamp");
  changed.actions.get(0).run.run();check(stop.sends==1,"retired activity cannot control reused key");
  listener.ranking.rank.effects=1;recreated.open.run();check(s.notification.contentIntent.sends==2,"new privacy restriction invalidates existing action");
  check(source.snapshot(listener,0,true).isEmpty(),"suppressed status bar produces no island");listener.ranking.rank.effects=0;
  check(source.snapshot(listener,0,false).isEmpty(),"hidden or locked environment retains no content on screen");
  check(one(source.snapshot(listener,0,true)).instance==recreated.instance,"visibility changes do not create a new source activity");
  for(int i=0;i<13;i++){
   var bad=note("bad",200+i);switch(i){case 0:bad.user=10;break;case 1:bad.uid=1012345;break;case 2:bad.notification.visibility=-1;break;
    case 3:bad.notification.flags=0;break;case 4:bad.notification.flags|=512;break;case 5:bad.notification.extras.put("media",new Object());break;
    case 6:bad.notification.extras.put("template","android.app.Notification$MediaStyle");break;case 7:bad.notification.category="navigation";break;
    case 8:bad.notification.extras.put("max",100);break;case 9:bad.notification.contentView=new Object();break;
    case 10:bad.notification.fullScreenIntent=new PendingIntent();break;case 11:bad.notification.category="call";break;case 12:bad.notification.extras.put("indeterminate",true);bad.pkg=IslandDownloadConfig.PROVIDER_PACKAGE;}
   listener.values=new StatusBarNotification[]{bad};check(source.snapshot(listener,0,true).isEmpty(),"foreign/private/special source excluded "+i);
  }
  s=note("static",300);s.notification.extras.put("text","正在运行");s.notification.extras.remove("subtext");listener.values=new StatusBarNotification[]{s};
  var plain=one(source.snapshot(listener,0,true));check(plain.compact.equals("正在运行")&&!plain.detail.contains("速率"),"static source has no invented traffic");
  s.notification.extras.put("progress",25);s.notification.extras.put("max",100);var task=one(source.snapshot(listener,0,true));
  check(task.progress.percent==25&&task.contentFields.get("progress").equals("25%"),"selected ongoing work keeps actual progress and formatter value");
  s.notification.extras.put("progress",259);s.notification.extras.put("max",1000);var fractional=one(source.snapshot(listener,0,true));
  check(task.presentation.equals(fractional.presentation)&&!task.revision.equals(fractional.revision),"raw source revisions do not pretend the same displayed percentage is new content");s.notification.extras.put("max",100);
  s.notification.extras.put("progress",50);var taskUpdate=one(source.snapshot(listener,0,true));
  check(task.instance==taskUpdate.instance&&!task.presentation.equals(taskUpdate.presentation)&&!task.revision.equals(taskUpdate.revision),"same timestamp progress refresh changes display and action revision");
  FeatureSettings.values.put(IslandDownloadConfig.ENABLED,"1");FeatureSettings.values.put(IslandDownloadConfig.CHANNELS,channel(s));
  check(source.snapshot(listener,0,true).isEmpty(),"selected transfer owner prevents duplicate ongoing island");
  FeatureSettings.values.put(IslandDownloadConfig.ENABLED,"0");check(one(source.snapshot(listener,0,true)).progress.percent==50,"ongoing owner resumes when transfer is disabled");
  FeatureSettings.values.put(IslandCountConfig.ENABLED,"1");FeatureSettings.values.put(IslandCountConfig.CHANNELS,channel(s));
  check(one(source.snapshot(listener,0,true)).progress.percent==50,"count selection cannot hide progress it does not own");FeatureSettings.values.put(IslandCountConfig.ENABLED,"0");
  s.notification.extras.put("indeterminate",true);check(one(source.snapshot(listener,0,true)).progress.indeterminate,"selected indeterminate work is represented without a false percentage");
  s.notification.extras.remove("indeterminate");s.notification.extras.remove("progress");s.notification.extras.remove("max");
  check(!one(source.snapshot(listener,0,true)).progress.present,"removing source progress clears the visual data");
  s.notification.extras.put("bigtext","Full details");s.notification.extras.put("info","Info");s.notification.extras.put("lines",new CharSequence[]{"Line A","Line B"});
  plain=one(source.snapshot(listener,0,true));check(plain.detail.contains("Full details")&&plain.detail.contains("Info")&&plain.detail.contains("Line B"),"expanded text fields survive independently");
  var unknown=new IslandNotificationContent("custom.proxy","clash_status_channel","Name","↑ 1 KiB/s ↓ 2 KiB/s","arbitrary note",null,null,null);
  check(!unknown.proxyRates&&!unknown.detail().contains("累计流量"),"unknown provider not mislabeled by app-like text");
  for(int i=0;i<4;i++){listener.ranking=new NotificationListenerService.RankingMap();if(i==0)listener.ranking.found=false;if(i==1)listener.ranking.rank.importance=1;
    if(i==2)listener.ranking.rank.suspended=true;if(i==3)listener.ranking.rank.interruption=false;check(source.snapshot(listener,0,true).isEmpty(),"ranking gate "+i);}
  listener.ranking=new NotificationListenerService.RankingMap();listener.values=new StatusBarNotification[40];for(int i=0;i<40;i++)listener.values[i]=note("bulk"+i,400+i);
  check(source.snapshot(listener,0,true).size()==32,"source memory and card count bounded");
  listener.values=new StatusBarNotification[]{note("replacement",500)};check(source.snapshot(listener,0,true).size()==1,"full previous snapshot cannot starve replacement");
  listener.fail=true;check(source.snapshot(listener,0,true).isEmpty(),"lost listener capability clears source");listener.fail=false;
  check(source.snapshot(listener,10,true).isEmpty(),"user switch clears previous user data");
  FeatureSettings.values.put(SystemUiOptions.ISLAND,"0");check(source.snapshot(listener,0,true).isEmpty(),"master disables source");source.close();
  FeatureSettings.values.put(SystemUiOptions.ISLAND,"1");check(source.snapshot(listener,0,true).isEmpty(),"closed owner cannot republish an activity");
  System.out.println("PASS ongoing notifications: "+checks+" checks (production source, framework doubles)");
 }
}'''
for name in ('IslandDownloadConfig', 'IslandDownloadPolicy', 'IslandOngoingConfig', 'IslandNotificationContent','IslandCountConfig','IslandNoticeRules','IslandNoticeBlacklist','AppPackageSet','IslandContentRules','IslandTextExpression','IslandNotificationProgress'):
    files[f'ls/augment/com/{name}.java'] = (SRC / f'{name}.java').read_text('utf-8')
for name in ('IslandDownloadSource', 'IslandEvent', 'IslandOngoingNotifications','IslandNotificationText','IslandNotificationActivities','IslandContentPresentation','IslandNotificationArtwork'):
    files[f'ls/augment/com/hook/{name}.java'] = (SRC / 'hook' / f'{name}.java').read_text('utf-8')
files['ls/augment/com/hook/TestOngoing.java'] = HARNESS
jdk = Path(os.environ.get('JAVA_HOME', 'C:/Program Files/Android/openjdk/jdk-21.0.8')) / 'bin'
from island_notification_template_test_support import add_templates
add_templates(files)
with tempfile.TemporaryDirectory(prefix='duo-ongoing-') as tmp:
    root = Path(tmp)
    for name, content in files.items():
        path = root / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(content, encoding='utf-8')
    subprocess.run([str(jdk / 'javac.exe'), '-encoding', 'UTF-8', '-d', tmp, *map(str, root.rglob('*.java'))], check=True)
    subprocess.run([str(jdk / 'java.exe'), '-cp', tmp, 'ls.augment.com.hook.TestOngoing'], check=True)
