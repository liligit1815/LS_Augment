"""Exercise actual callback counts, aggregation, source actions and snapshot reconciliation."""
import ast
import subprocess
import tempfile
from pathlib import Path

ROOT=Path(__file__).resolve().parents[1]
fixture=ROOT/'tools/test-island-ongoing-notifications.py'
tree=ast.parse(fixture.read_text('utf-8'))
scope={'__file__':str(fixture)}
exec(compile(ast.Module(body=tree.body[:-1],type_ignores=[]),str(fixture),'exec'),scope)
files=dict(scope['files'])
files['ls/augment/com/hook/TestCounts.java']=r'''package ls.augment.com.hook;
import java.util.*;import android.app.*;import android.service.notification.*;import ls.augment.com.*;
public class TestCounts {
 static int checks;
 static void check(boolean ok,String why){checks++;if(!ok)throw new AssertionError(why);}
 static StatusBarNotification note(String key,long time,String channel){
  var s=new StatusBarNotification(key,time,0);s.pkg="com.example.messages";s.notification.flags=0;s.notification.channel=channel;
  s.notification.extras.clear();s.notification.extras.put("title",key);s.notification.extras.put("text","Text "+time);s.notification.contentIntent=new PendingIntent();return s;
 }
 static String channel(StatusBarNotification s){return IslandDownloadConfig.channel(s.user,s.pkg,s.notification.channel);}
 static IslandEvent one(Map<String,IslandEvent> events){check(events.size()==1,"one channel activity");return events.values().iterator().next();}
 public static void main(String[] args){
  var c=new android.content.Context();var owner=new IslandNotificationActivities(c,true);var listener=new NotificationListenerService();
  var a=note("A",1,"messages");var b=note("B",2,"messages");
  FeatureSettings.values.put(SystemUiOptions.ISLAND,"1");FeatureSettings.values.put(IslandCountConfig.ENABLED,"1");
  owner.snapshot(listener,0,true);FeatureSettings.values.put(IslandCountConfig.CHANNELS,channel(a));
  owner.posted(a);listener.values=new StatusBarNotification[]{a};var first=one(owner.snapshot(listener,0,true));
  check(first.compact.equals("1 次")&&first.detail.contains("1 条通知"),"actual post starts count, not unread messages");
  for(int i=0;i<5;i++)check(one(owner.snapshot(listener,0,true)).compact.equals("1 次"),"layout/snapshot must never increment posts");
  var update=note("A",3,"messages");owner.posted(update);listener.values=new StatusBarNotification[]{update};var second=one(owner.snapshot(listener,0,true));
  check(second.compact.equals("2 次")&&second.instance==first.instance,"same-key update increments with stable channel activity");
  first.open.run();check(a.notification.contentIntent.sends==0,"outdated representative action rejected");
  owner.posted(b);listener.values=new StatusBarNotification[]{update,b};var aggregate=one(owner.snapshot(listener,0,true));
  check(aggregate.compact.equals("3 次")&&aggregate.detail.contains("2 条通知")&&aggregate.detail.contains("Text 2"),"latest callback is representative; count aggregates posts, not current keys");
  aggregate.open.run();check(b.notification.contentIntent.sends==1,"representative uses original source PendingIntent");
  owner.removed(a);check(one(owner.snapshot(listener,0,true)).compact.equals("3 次"),"old removal cannot erase updated key");
  owner.removed(update);listener.values=new StatusBarNotification[]{b};var after=one(owner.snapshot(listener,0,true));
  check(after.compact.equals("1 次")&&after.instance==first.instance,"withdrawal deducts all posts of that active key");
  check(owner.snapshot(listener,0,false).isEmpty(),"screen/lock environment conceals count content");
  check(one(owner.snapshot(listener,0,true)).compact.equals("1 次"),"hiding does not invent counts or reset live totals");
  listener.ranking.rank.interruption=false;check(owner.snapshot(listener,0,true).isEmpty(),"DND cannot expose latest text or count");
  listener.ranking.rank.interruption=true;
  FeatureSettings.values.put(IslandNoticeBlacklist.KEY,"0|com.example.messages");
  check(owner.snapshot(listener,0,true).isEmpty(),"ordinary blacklist applies to count template");FeatureSettings.values.remove(IslandNoticeBlacklist.KEY);
  check(one(owner.snapshot(listener,0,true)).compact.equals("1 次"),"restoration seeds only current source after filtered history");
  var other=note("C",5,"other");FeatureSettings.values.put(IslandCountConfig.CHANNELS,channel(a)+","+channel(other));
  owner.posted(other);listener.values=new StatusBarNotification[]{b,other};
  check(owner.snapshot(listener,0,true).size()==2,"channels remain independent");
  owner.close();owner=new IslandNotificationActivities(c,true);
  var restarted=owner.snapshot(listener,0,true);check(restarted.size()==2&&restarted.values().stream().allMatch(e->e.compact.equals("1 次")),"restart restores active keys without fabricating historical update counts");
  owner.removed(b);owner.removed(other);check(owner.snapshot(listener,0,true).isEmpty(),"stale snapshot cannot resurrect removed activity");
  var again=note("B",8,"messages");owner.posted(again);listener.values=new StatusBarNotification[]{again};var replacement=one(owner.snapshot(listener,0,true));
  check(replacement.compact.equals("1 次"),"repost begins a new source count");
  owner.posted(b);check(one(owner.snapshot(listener,0,true)).compact.equals("1 次"),"out-of-order old callback does not increment current source");
  var progress=note("progress",9,"messages");progress.notification.extras.put("max",100);owner.posted(progress);listener.values=new StatusBarNotification[]{progress};
  check(owner.snapshot(listener,0,true).isEmpty(),"progress source retains independent task semantics");
  var media=note("media",10,"messages");media.notification.extras.put("template","android.app.Notification$MediaStyle");owner.posted(media);listener.values=new StatusBarNotification[]{media};
  check(owner.snapshot(listener,0,true).isEmpty(),"media style never becomes ordinary count");
  listener.values=new StatusBarNotification[]{again};owner.snapshot(listener,0,true);
  FeatureSettings.values.put(IslandOngoingConfig.ENABLED,"1");FeatureSettings.values.put(IslandOngoingConfig.CHANNELS,channel(again));again.notification.flags=2;
  var ongoing=new IslandOngoingNotifications(c);check(ongoing.snapshot(listener,0,true).isEmpty(),"selected count channel does not generate a duplicate ongoing island");
  FeatureSettings.values.put(IslandCountConfig.CHANNELS,"");check(owner.snapshot(listener,0,true).isEmpty(),"deselect withdraws count");
  check(ongoing.snapshot(listener,0,true).size()==1,"deselected count restores configured ongoing source");
  FeatureSettings.values.put(IslandCountConfig.CHANNELS,channel(again));
  var capacity=new StatusBarNotification[257];for(int i=0;i<capacity.length;i++)capacity[i]=note("capacity"+i,100+i,"messages");listener.values=capacity;
  check(owner.snapshot(listener,0,true).isEmpty(),"capacity fallback never displays a partial total as the full count");
  listener.values=new StatusBarNotification[]{again};check(one(owner.snapshot(listener,0,true)).compact.equals("1 次"),"after capacity fallback only observable active history is recovered");
  var fields=note("fields",800,"messages");fields.notification.extras.clear();fields.notification.extras.put("titleBig","Expanded heading");fields.notification.extras.put("lines",new CharSequence[]{"Line A","Line B"});
  var text=IslandNotificationText.read(fields.pkg,fields.notification);check(text.hasContent()&&text.title.equals("Expanded heading")&&text.compact().equals("Line B")&&text.detail().contains("Line A"),"big title and InboxStyle lines survive without ordinary text");
  fields.notification.extras.put("lines",Integer.valueOf(5));fields.notification.extras.put("text","Retained body");text=IslandNotificationText.read(fields.pkg,fields.notification);
  check(text.compact().equals("Retained body")&&text.title.equals("Expanded heading"),"malformed independent field does not discard valid standard text");
  fields.notification.extras.put("template","custom.Style");check(IslandNotificationText.media(fields.notification)==false,"different unknown style is not guessed as media");
  fields.notification.extras.put("template","android.app.Notification$DecoratedMediaCustomViewStyle");check(IslandNotificationText.media(fields.notification),"decorated standard media style retains the real media path");
  fields.notification.extras.put("template","android.app.Notification$MediaStyle");check(IslandNotificationText.media(fields.notification),"media marker diverts without requiring a token value");
  var malformed=note("malformed",900,"messages");malformed.notification.extras=new android.os.Bundle(){@Override public boolean getBoolean(String key,boolean fallback){throw new IllegalStateException("bad parcel");}};
  owner.posted(malformed);check(!owner.selected(malformed),"malformed posted payload preserves native behavior without escaping the main callback");
  owner.close();check(owner.snapshot(listener,0,true).isEmpty(),"closed source cannot reappear");
  System.out.println("PASS notification post-count source: "+checks+" checks (production, framework doubles)");
 }
}'''
with tempfile.TemporaryDirectory(prefix='duo-counts-') as tmp:
    root=Path(tmp)
    for name,content in files.items():
        path=root/name;path.parent.mkdir(parents=True,exist_ok=True);path.write_text(content,'utf-8')
    subprocess.run([str(scope['jdk']/'javac.exe'),'-encoding','UTF-8','-d',tmp,*map(str,root.rglob('*.java'))],check=True)
    subprocess.run([str(scope['jdk']/'java.exe'),'-cp',tmp,'ls.augment.com.hook.TestCounts'],check=True)
