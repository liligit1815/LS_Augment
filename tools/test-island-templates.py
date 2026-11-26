"""Exercise template inheritance and actual count/ongoing/download ownership changes."""
import ast,os,subprocess,tempfile
from pathlib import Path
ROOT=Path(__file__).resolve().parents[1]
fixture=ROOT/'tools/test-island-ongoing-notifications.py';tree=ast.parse(fixture.read_text('utf-8'))
scope={'__file__':str(fixture)}
exec(compile(ast.Module(body=tree.body[:-1],type_ignores=[]),str(fixture),'exec'),scope)
files=dict(scope['files'])
files['ls/augment/com/hook/TestTemplates.java']=r'''package ls.augment.com.hook;
import java.util.*;import android.app.*;import android.service.notification.*;import ls.augment.com.*;
public class TestTemplates {
 static int checks;static void check(boolean ok,String why){checks++;if(!ok)throw new AssertionError(why);}
 static final android.content.Context c=new android.content.Context();
 static void rule(String key,int value){var before=IslandTemplateRules.parse(FeatureSettings.values.getOrDefault(IslandTemplateRules.KEY,""));String next=before.updated(key,value);check(next!=null,"valid rule edit");FeatureSettings.values.put(IslandTemplateRules.KEY,next);}
 static StatusBarNotification note(String key,long time,String channel,boolean ongoing){
  var s=new StatusBarNotification(key,time,25);s.pkg="com.example.messages";s.notification.channel=channel;
  s.notification.flags=ongoing?2:0;s.notification.extras.put("title",key);s.notification.extras.put("text","Original content");s.notification.contentIntent=new PendingIntent();return s;
 }
 static IslandEvent one(Map<String,IslandEvent> events){check(events.size()==1,"exactly one owner");return events.values().iterator().next();}
 public static void main(String[] args){
  String global=IslandTemplateRules.key(0,"",""),app=IslandTemplateRules.key(0,"com.example.messages",""),channel=IslandTemplateRules.key(0,"com.example.messages","updates");
  var empty=IslandTemplateRules.parse("");check(empty.resolve(0,"com.example.messages","updates")==1,"empty preserves legacy paths");
  var globalRules=IslandTemplateRules.parse(empty.updated(global,4));check(globalRules.resolve(0,"com.other.app","x")==4,"global template");
  var appRules=IslandTemplateRules.parse(globalRules.updated(app,2));check(appRules.resolve(0,"com.example.messages","x")==2,"app overrides default");
  var channelRules=IslandTemplateRules.parse(appRules.updated(channel,3));check(channelRules.resolve(0,"com.example.messages","updates")==3,"channel overrides app");
  check(channelRules.resolve(10,"com.example.messages","updates")==1,"Android users isolated");
  check(IslandTemplateRules.parse(channelRules.updated(channel,1)).resolve(0,"com.example.messages","updates")==1,"explicit auto bypasses parent selection");
  check(IslandTemplateRules.parse(channelRules.updated(channel,0)).resolve(0,"com.example.messages","updates")==2,"clear channel restores app");
  String unusual=IslandTemplateRules.key(10,"com.example.messages","下载,|/~ ☃");check(IslandTemplateRules.parts(unusual)[2].equals("下载,|/~ ☃"),"channel encoding round trip");
  for(String bad:new String[]{"0"+app,"5"+app,"2"+app+",2"+app,"2"+app+",","20|com.example.messages|%%%","20|bad|","2-1||","221475||","200||","20||YQ"})
   check(IslandTemplateRules.parse(bad)==null,"malformed template rejected: "+bad);
  check(IslandTemplateRules.normalize(channelRules.updated(global,0)).equals(channelRules.updated(global,0)),"canonical config stable");
  var capacity=empty;for(int i=0;i<128;i++)capacity=IslandTemplateRules.parse(capacity.updated(IslandTemplateRules.key(0,"com.app.p"+i,""),2));
  check(capacity.updated(IslandTemplateRules.key(0,"com.app.more",""),2)==null,"bounded config rejects overflow");
  FeatureSettings.values.put(SystemUiOptions.ISLAND,"1");FeatureSettings.values.put(IslandOngoingConfig.ENABLED,"1");FeatureSettings.values.put(IslandCountConfig.ENABLED,"1");FeatureSettings.values.put(IslandDownloadConfig.ENABLED,"1");
  var listener=new NotificationListenerService();var ongoing=new IslandOngoingNotifications(c);var counts=new IslandNotificationActivities(c,true);var downloads=new IslandDownloadSource(c);downloads.user(0);
  var a=note("A",1,"updates",true);listener.values=new StatusBarNotification[]{a};
  check(ongoing.snapshot(listener,0,true).isEmpty()&&counts.snapshot(listener,0,true).isEmpty(),"legacy empty channels do not admit");
  rule(app,2);IslandEvent original=one(ongoing.snapshot(listener,0,true));check(original.progress.percent==25,"text keeps actual progress and ongoing lifecycle");
  check(!downloads.posted(a,listener.ranking)&&!IslandNotificationTemplates.notice(c,a),"text has one ongoing owner");
  rule(channel,4);ongoing.snapshot(listener,0,true);counts.posted(a);
  var counted=one(counts.snapshot(listener,0,true));check(counted.compact.equals("1 次")&&ongoing.snapshot(listener,0,true).isEmpty(),"explicit count owns real progress notification");
  a.time=2;counts.posted(a);check(one(counts.snapshot(listener,0,true)).compact.equals("2 次"),"real callback increments count");
  counts.snapshot(listener,0,true);check(one(counts.snapshot(listener,0,true)).compact.equals("2 次"),"snapshot and rebuild do not increment");
  PendingIntent intent=a.notification.contentIntent;counted=one(counts.snapshot(listener,0,true));counted.open.run();check(intent.sends==1,"count source action executes current source");
  rule(channel,2);counted.open.run();check(intent.sends==1,"template switch invalidates old count action before refresh");
  check(counts.snapshot(listener,0,true).isEmpty()&&one(ongoing.snapshot(listener,0,true)).progress.percent==25,"channel text replaces count");
  original=one(ongoing.snapshot(listener,0,true));rule(channel,3);original.open.run();check(intent.sends==1,"template switch invalidates stale ongoing action");
  check(downloads.posted(a,listener.ranking)&&downloads.activities.size()==1&&ongoing.snapshot(listener,0,true).isEmpty(),"explicit progress enters real download owner without legacy channel");
  var entry=downloads.activities.get(a.key);check(downloads.current(entry,intent)&&downloads.canPrepareHeadsUp(a,listener.ranking.rank),"progress retains actual current action and handoff");
  rule(channel,2);check(!downloads.current(entry,intent),"template switch invalidates stale transfer action");downloads.configure();check(downloads.activities.size()==0,"configuration retracts previous transfer owner");
  rule(channel,1);check(ongoing.snapshot(listener,0,true).isEmpty()&&counts.snapshot(listener,0,true).isEmpty()&&!downloads.posted(a,listener.ranking),"explicit auto restores empty legacy admission");
  FeatureSettings.values.put(IslandOngoingConfig.CHANNELS,IslandDownloadConfig.channel(0,a.pkg,a.notification.channel));check(ongoing.snapshot(listener,0,true).size()==1,"legacy exact channel still works through auto");
  rule(channel,0);check(one(ongoing.snapshot(listener,0,true)).progress.percent==25,"inherit restores app text");
  rule(app,3);a.notification.extras.remove("max");a.notification.extras.remove("progress");check(!downloads.posted(a,listener.ranking)&&ongoing.snapshot(listener,0,true).size()==1,"missing progress falls back to actual ongoing text");
  a.notification.flags=0;check(IslandNotificationTemplates.notice(c,a)&&ongoing.snapshot(listener,0,true).isEmpty(),"non-ongoing text uses bounded ordinary path");
  a.notification.extras.put("max",100);a.notification.extras.put("progress",40);check(IslandNotificationTemplates.notice(c,a),"non-ongoing progress stays a real ordinary reminder");
  rule(app,4);check(!IslandNotificationTemplates.notice(c,a)&&counts.selected(a),"count ownership suppresses duplicate ordinary reminder");
  FeatureSettings.values.put(IslandCountConfig.ENABLED,"0");check(!counts.selected(a)&&counts.snapshot(listener,0,true).isEmpty()&&!IslandNotificationTemplates.notice(c,a),"template does not silently enable its scene or route elsewhere");FeatureSettings.values.put(IslandCountConfig.ENABLED,"1");
  FeatureSettings.values.put(IslandNoticeBlacklist.KEY,"0|"+a.pkg);check(counts.snapshot(listener,0,true).isEmpty(),"ordinary blacklist still protects count template");FeatureSettings.values.remove(IslandNoticeBlacklist.KEY);
  listener.ranking.rank.interruption=false;check(counts.snapshot(listener,0,true).isEmpty(),"DND is not overridden by templates");listener.ranking.rank.interruption=true;
  var b=note("B",3,"other",false);listener.values=new StatusBarNotification[]{a,b};counts.posted(b);check(counts.snapshot(listener,0,true).size()==2,"app template produces independent channel scopes");
  rule(channel,1);check(counts.snapshot(listener,0,true).size()==1,"channel override does not erase other channel");
  listener.values=new StatusBarNotification[0];check(counts.snapshot(listener,0,true).isEmpty(),"source withdrawal clears template activity");
  rule(global,4);for(String pkg:new String[]{"com.android.providers.downloads","com.android.ztescreenshot","com.android.systemui"}){
   var nativeSource=note("native",4,"updates",true);nativeSource.pkg=pkg;check(IslandNotificationTemplates.mode(c,nativeSource)==1,"native business owner preserved: "+pkg);
  }
  for(String category:new String[]{Notification.CATEGORY_CALL,Notification.CATEGORY_TRANSPORT,Notification.CATEGORY_ALARM,Notification.CATEGORY_NAVIGATION}){
   b.notification.category=category;check(IslandNotificationTemplates.mode(c,b)==1,"dedicated category preserved");
  }b.notification.category=null;b.notification.extras.put("template","android.app.Notification$MediaStyle");check(IslandNotificationTemplates.mode(c,b)==1,"media style cannot become count");b.notification.extras.remove("template");
  b.notification.contentView=new Object();check(IslandNotificationTemplates.mode(c,b)==1,"custom controls retain native path");b.notification.contentView=null;
  FeatureSettings.values.put(IslandTemplateRules.KEY,"broken");check(!IslandNotificationTemplates.notice(c,b)&&!IslandNotificationTemplates.selected(c,b,"notification_count",true),"corrupt rule preserves original notification without generic takeover");
  System.out.println("PASS template config and production source ownership: "+checks+" checks");
 }
}'''
with tempfile.TemporaryDirectory(prefix='duo-templates-') as tmp:
    folder=Path(tmp)
    for name,source in files.items():
        p=folder/name;p.parent.mkdir(parents=True,exist_ok=True);p.write_text(source,encoding='utf-8')
    j=Path(os.environ['JAVA_HOME'])/'bin'
    subprocess.run([str(j/'javac.exe'),'-encoding','UTF-8','-d',tmp,*map(str,folder.rglob('*.java'))],check=True)
    subprocess.run([str(j/'java.exe'),'-cp',tmp,'ls.augment.com.hook.TestTemplates'],check=True)
