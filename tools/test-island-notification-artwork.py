"""Production artwork loading, rule isolation and live notification identity under missing assets."""
import ast,os,subprocess,tempfile
from pathlib import Path
ROOT=Path(__file__).resolve().parents[1]
fixture=ROOT/'tools/test-island-ongoing-notifications.py'
tree=ast.parse(fixture.read_text('utf-8'));end=next(i for i,n in enumerate(tree.body) if isinstance(n,ast.With))
scope={'__file__':str(fixture)};exec(compile(ast.Module(body=tree.body[:end],type_ignores=[]),str(fixture),'exec'),scope)
files=dict(scope['files'])
files['ls/augment/com/hook/TestArtwork.java']=r'''package ls.augment.com.hook;
import java.util.*;import ls.augment.com.*;import android.content.*;import android.content.pm.*;import android.graphics.drawable.*;import android.service.notification.*;
public class TestArtwork {
 static int checks;static void check(boolean ok,String why){checks++;if(!ok)throw new AssertionError(why);}
 public static void main(String[] args){
  Context c=new Context();var n=TestOngoing.note("art",100);n.notification.largeIcon=new Icon();n.notification.smallIcon=new Icon();
  Drawable cover=n.notification.largeIcon.value,small=n.notification.smallIcon.value,app=PackageManager.icon,backup=new Drawable();
  check(IslandNotificationArtwork.choose(c,n.notification,n.pkg,"auto",backup)==cover,"automatic chooses actual source cover");
  check(IslandNotificationArtwork.choose(c,n.notification,n.pkg,"notif_small",backup)==small,"explicit notification small icon");
  check(IslandNotificationArtwork.choose(c,n.notification,n.pkg,"app_icon",backup)==app,"explicit source app identity");
  n.notification.largeIcon.value=null;
  check(IslandNotificationArtwork.choose(c,n.notification,n.pkg,"notif_large",backup)==small,"null cover continues to small icon");
  n.notification.largeIcon.fail=true;
  check(IslandNotificationArtwork.choose(c,n.notification,n.pkg,"notif_large",backup)==small,"cover permission error does not skip valid small icon");
  n.notification.smallIcon.value=null;
  check(IslandNotificationArtwork.choose(c,n.notification,n.pkg,"auto",backup)==app,"two missing assets use actual app icon");
  PackageManager.fail=true;
  check(IslandNotificationArtwork.choose(c,n.notification,n.pkg,"auto",backup)==backup,"all unavailable use independently supplied source fallback");
  check(IslandNotificationArtwork.choose(c,n.notification,n.pkg,"app_icon",null)==null,"no available source yields no fabricated icon");
  n.notification.largeIcon.fail=false;n.notification.largeIcon.value=cover;
  check(IslandNotificationArtwork.choose(c,n.notification,n.pkg,"app_icon",backup)==cover,"unavailable app can still use its notification artwork");
  PackageManager.fail=false;n.notification.smallIcon.value=small;
  var listener=new NotificationListenerService();listener.values=new StatusBarNotification[]{n};var source=new IslandOngoingNotifications(c);
  FeatureSettings.values.put(SystemUiOptions.ISLAND,"1");FeatureSettings.values.put(IslandOngoingConfig.ENABLED,"1");
  FeatureSettings.values.put(IslandOngoingConfig.CHANNELS,TestOngoing.channel(n));var first=source.snapshot(listener,0,true).values().iterator().next();
  check(first.icon==cover&&first.expandedIcon==cover,"automatic real source resolves both surfaces");
  String key=IslandContentRules.key(0,"ongoing",n.pkg,n.notification.channel);
  var rules=IslandContentRules.parse(IslandContentRules.parse("").updated(key,IslandContentRules.COMPACT_ICON,"app_icon"));
  FeatureSettings.values.put(IslandContentRules.KEY,rules.updated(key,IslandContentRules.PANEL_ICON,"notif_small"));
  var changed=source.snapshot(listener,0,true).values().iterator().next();
  check(changed.icon==app&&changed.expandedIcon==small,"actual ongoing collection honors independent source artwork rules");
  check(changed.instance==first.instance&&changed.revision.equals(first.revision)&&changed.presentation.equals(first.presentation),"artwork choice does not replace source identity or reopen content");
  changed.open.run();check(n.notification.contentIntent.sends==1,"original source entry still executes after artwork change");
  check(changed.source(n.pkg,n.notification.channel).content(changed.contentFields).progress(IslandNotificationProgress.NONE).expandedIcon==small,"event copies preserve separate panel artwork");
  FeatureSettings.values.put(IslandContentRules.KEY,"");var restored=source.snapshot(listener,0,true).values().iterator().next();
  check(restored.icon==cover&&restored.expandedIcon==cover&&restored.instance==first.instance,"clearing icon rule restores live source without creating new activity");
  FeatureSettings.values.put(IslandContentRules.KEY,"corrupt");
  check(IslandNotificationArtwork.resolve(c,n,"ongoing",true,backup)==cover,"malformed stored rules preserve source artwork");
  source.close();System.out.println("PASS source artwork and actual notification routing: "+checks+" checks");
 }
}'''
jdk=Path(os.environ.get('JAVA_HOME',r'C:/Program Files/Android/openjdk/jdk-21.0.8'))/'bin'
with tempfile.TemporaryDirectory(prefix='duo-artwork-') as tmp:
    folder=Path(tmp)
    for name,text in files.items():
        path=folder/name;path.parent.mkdir(parents=True,exist_ok=True);path.write_text(text,'utf-8')
    subprocess.run([str(jdk/'javac.exe'),'-encoding','UTF-8','-d',tmp,*map(str,folder.rglob('*.java'))],check=True)
    subprocess.run([str(jdk/'java.exe'),'-cp',tmp,'ls.augment.com.hook.TestArtwork'],check=True)
