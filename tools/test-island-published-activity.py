"""Exercise a published Android notification through create, update, authenticated actions and cancellation."""
import ast
from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
fixture = ROOT / 'tools/test-island-ongoing-notifications.py'
tree = ast.parse(fixture.read_text('utf-8'))
scope = {'__file__': str(fixture)}
exec(compile(ast.Module(body=tree.body[:-1], type_ignores=[]), str(fixture), 'exec'), scope)
files = dict(scope['files'])
files.pop('ls/augment/com/hook/TestOngoing.java')
bundle = 'android/os/Bundle.java'
files[bundle] = files[bundle].replace('public int getInt(String k,int d)', '''
    public Bundle getBundle(String k){return (Bundle)get(k);}
    public int getInt(String k){return getInt(k,0);}
    public int getInt(String k,int d)''')
files['android/app/PendingIntent.java'] = '''package android.app;
public class PendingIntent{
    public int uid=12345,sends;public String pkg="com.example.publisher";
    public int getCreatorUid(){return uid;}public String getCreatorPackage(){return pkg;}
    public static class CanceledException extends Exception{}
    public void send(android.content.Context c,int i,Object data,Object cb,Object h,Object perm,android.os.Bundle b)throws CanceledException{sends++;}
}'''
source = 'ls/augment/com/hook/IslandPublishedActivity.java'
files[source] = (ROOT / 'android/app/src/main/java' / source).read_text('utf-8')
files['ls/augment/com/hook/PublishedCases.java'] = r'''package ls.augment.com.hook;
import android.app.*;import android.os.Bundle;import android.content.Context;import android.service.notification.*;import java.util.*;import ls.augment.com.*;
class PublishedCases{
    static final Context ctx=new Context();static final NotificationListenerService listener=new NotificationListenerService();
    static int checks;
    static void check(boolean yes,String reason){checks++;if(!yes)throw new AssertionError(reason);}
    static Map<String,IslandEvent> snapshot(){var out=new LinkedHashMap<String,IslandEvent>();IslandPublishedActivity.collect(ctx,listener,0,out);return out;}
    static IslandEvent card(){var cards=snapshot();check(cards.size()==1,"one activity");return cards.values().iterator().next();}
    public static void main(String[] args){
        var s=new StatusBarNotification("android-owned-key",100,0);s.pkg="com.example.publisher";listener.values=new StatusBarNotification[]{s};
        var n=s.getNotification();var bundle=new Bundle();n.extras.clear();n.extras.put("title","配送");n.extras.put("text","已发出");
        n.extras.put(IslandPublishedActivity.EXTRA,bundle);bundle.put("template","delivery");bundle.put("stage","已取件");
        bundle.put("route","目的地");bundle.put("eta","12:35");bundle.put("metric","剩余 5 分钟");
        FeatureSettings.values.put(SystemUiOptions.ISLAND,"1");FeatureSettings.values.put(NativeIslandSceneOptions.key("published_activity"),"1");
        check(snapshot().isEmpty(),"version required");bundle.put("version",1);bundle.put("template","unknown");check(snapshot().isEmpty(),"template whitelist");
        bundle.put("template","delivery");n.flags=0;check(snapshot().isEmpty(),"ongoing required");n.flags=2;
        n.category=Notification.CATEGORY_CALL;check(snapshot().isEmpty(),"native call retains owner");
        n.category=Notification.CATEGORY_NAVIGATION;s.pkg="com.autonavi.minimap";check(snapshot().isEmpty(),"native map retains owner");
        n.category=null;s.pkg="com.example.publisher";
        n.contentIntent=new PendingIntent();var good=new PendingIntent();var foreign=new PendingIntent();foreign.uid++;
        n.actions=new Notification.Action[]{new Notification.Action("详情",good),new Notification.Action("其它",foreign)};
        var first=card();check(first.actions.size()==1&&first.detail.contains("预计到达 12:35")&&first.compact.equals("剩余 5 分钟"),"owned action and concrete fields");
        first.actions.get(0).run.run();check(good.sends==1&&foreign.sends==0,"deliver to source");
        bundle.put("metric","剩余 1 分钟");first.actions.get(0).run.run();check(good.sends==1,"stale revision cannot deliver");
        var next=card();check(next.key.equals(first.key)&&!next.revision.equals(first.revision)&&next.contentFields.get("emphasis").equals("剩余 1 分钟"),"update same activity");
        listener.ranking.rank.suspended=true;next.open.run();check(snapshot().isEmpty()&&n.contentIntent.sends==0,"suspended source");listener.ranking.rank.suspended=false;
        bundle.remove("metric");bundle.put("template","arrival");check(card().compact.equals("预计到达 12:35"),"arrival promotes ETA");
        bundle.put("template","delivery");check(card().compact.equals("已取件"),"delivery promotes stage");
        bundle.put("template","progress");check(card().progress.indeterminate,"unknown total");
        n.extras.put("max",100);n.extras.put("progress",42);check(card().progress.percent==42&&card().compact.equals("42%"),"actual progress");
        n.visibility=Notification.VISIBILITY_SECRET;check(snapshot().isEmpty(),"private source");n.visibility=0;
        s.user=10;check(snapshot().isEmpty(),"other user");s.user=0;
        listener.values=new StatusBarNotification[0];next.open.run();check(snapshot().isEmpty()&&n.contentIntent.sends==0,"withdrawn source and button");
        System.out.println("PASS published activity lifecycle: "+checks+" checks");
    }
}'''
with tempfile.TemporaryDirectory(prefix='duo-published-') as temp:
    output = Path(temp)
    for name, content in files.items():
        path = output / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(content, encoding='utf-8')
    subprocess.run([str(scope['jdk'] / 'javac.exe'), '-encoding', 'UTF-8', '-d', temp, *map(str, output.rglob('*.java'))], check=True)
    subprocess.run([str(scope['jdk'] / 'java.exe'), '-cp', temp, 'ls.augment.com.hook.PublishedCases'], check=True)
