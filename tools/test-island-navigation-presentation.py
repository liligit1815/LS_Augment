"""Execute route presentation using real shared units/freshness and Android boundary doubles."""
from pathlib import Path
import ast, os, subprocess, tempfile
ROOT=Path(__file__).resolve().parents[1]
tree=ast.parse((ROOT/'tools/test-atomic-workbench-amap-hook.py').read_text('utf-8'))
base=next(ast.literal_eval(n.value) for n in tree.body if isinstance(n,ast.Assign) and any(isinstance(t,ast.Name) and t.id=='SOURCES' for t in n.targets))
files={k:base[k] for k in ['android/os/Bundle.java','android/os/IBinder.java']}
files['android/app/Notification.java']='package android.app;public class Notification{public static final String EXTRA_TITLE="title",EXTRA_TEXT="text",EXTRA_BIG_TEXT="big";public android.os.Bundle extras=new android.os.Bundle();}'
for name in ['AtomicWorkbenchAmapData','AtomicWorkbenchNavigationCardData','hook/IslandNavigationPresentation']:
    files['ls/augment/com/'+name+'.java']=(ROOT/'android/app/src/main/java/ls/augment/com'/(name+'.java')).read_text('utf-8')
files['ls/augment/com/hook/TestNavigationPresentation.java']='''package ls.augment.com.hook;
import android.app.*;import android.os.*;import ls.augment.com.*;
public class TestNavigationPresentation{
 static int checks;static void check(boolean b,String s){checks++;if(!b)throw new AssertionError(s);}
 static Notification source(){Notification n=new Notification();n.extras.putString("title","高德地图");n.extras.putString("text","正在导航");
 n.extras.putLong(AtomicWorkbenchAmapData.SESSION,75);n.extras.putInt(AtomicWorkbenchAmapData.VERSION,1);n.extras.putString(AtomicWorkbenchAmapData.STATUS,"active");n.extras.putLong(AtomicWorkbenchAmapData.UPDATED,10000);n.extras.putString(AtomicWorkbenchAmapData.SOURCE,"structured");return n;}
 static IslandNavigationPresentation read(Notification n,long now){return IslandNavigationPresentation.read(AtomicWorkbenchAmapData.PACKAGE,n,now);}
 public static void main(String[] a){
 Notification n=source();Bundle m=new Bundle();m.putDouble("segmentRemainDist",248.5);m.putDouble("routeRemainDist",5432.75);m.putDouble("routeRemainTime",601);m.putDouble("speed",36.25);m.putInt("curManeuverID",3);m.putString("curRouteName","测试大道");m.putString("nextRouteName","下一条路");
 n.extras.putBundle(AtomicWorkbenchAmapData.NOTIFICATION_METRICS,m);var p=read(n,11000);
 check(p.title.contains("249")&&p.title.contains("右转"),"distance + maneuver missing: "+p.title);
 check(p.road.equals("进入 下一条路")&&p.trip.contains("当前道路 测试大道")&&p.trip.contains("5.4")&&p.trip.contains("11 分钟")&&p.trip.contains("36"),"real road/trip fields missing: "+p.detail);
 check(p.compact.equals("249 米后右转")&&p.glyph.equals("turn-right"),"compact uses maneuver and segment distance");
 m.putDouble("segmentRemainDist",375);m.putInt("curManeuverID",9);p=read(n,11000);
 check(p.title.equals("直行 375 米")&&p.compact.equals("直行 375 米")&&p.glyph.equals("turn-straight"),"straight instruction");
 m.putDouble("segmentRemainDist",288);m.putInt("curManeuverID",3);p=read(n,11000);
 check(p.title.equals("288 米后右转")&&p.compact.equals("288 米后右转")&&p.glyph.equals("turn-right"),"next turn replaces straight");
 var last=read(n,85000);check(last.compact.equals("上次 · 288 米后右转")&&last.road.equals("进入 下一条路")&&!last.detail.contains("剩余")&&!last.detail.contains("速度"),"expired step should retain only the labeled junction");
 n.extras.putString(AtomicWorkbenchAmapData.STATUS,"stale");n.extras.putBundle(AtomicWorkbenchAmapData.LAST_STEP,AtomicWorkbenchAmapData.lastStep(m));
 check(read(n,90000).compact.equals(last.compact)&&read(n,90000).road.equals(last.road),"a generic repost lost the last junction");
 n.extras.putString(AtomicWorkbenchAmapData.STATUS,"active");
 m.putString("nextRouteName","测试大道");check(read(n,11000).road.equals("当前道路 测试大道"),"same road is not an entry instruction");
 m.remove("segmentRemainDist");check(read(n,11000).compact.equals("右转"),"trip distance substituted for missing maneuver distance");
 check(p.expires==16001,"explicit expiry missing");check(read(n,16001).compact.equals("上次提示 · 右转"),"expired metrics retained");check(read(n,9999).compact.equals("等待高德导航指引"),"future data accepted");
 n.extras.putString(AtomicWorkbenchAmapData.STATUS,"ended");check(read(n,11000).detail.equals("正在导航"),"ended data retained");n.extras.putString(AtomicWorkbenchAmapData.STATUS,"active");
 check(IslandNavigationPresentation.read("com.baidu.BaiduMap",n,11000).title.equals("高德地图"),"foreign metadata consumed");
 m.putInt("curManeuverID",999);check(!read(n,11000).title.contains("转"),"invented maneuver");
 m.putDouble("speed",Double.NaN);check(!read(n,11000).detail.contains("NaN"),"non-finite speed shown");
 n=source();n.extras.putString(AtomicWorkbenchAmapData.SOURCE,"spoken");n.extras.putString(AtomicWorkbenchAmapData.CONTENT,"前方 300 米右转进入测试路");p=read(n,12000);check(p.title.contains("300 米")&&p.compact.contains("300 米")&&p.glyph.equals("turn-right")&&p.expires==55001,"real spoken guidance missing");
 check(read(n,85000).compact.equals("上次提示 · 右转")&&read(n,85000).glyph.equals("turn-right"),"75s stationary route lost its last turn");
 n.extras.putString(AtomicWorkbenchAmapData.STATUS,"stale");n.extras.putString(AtomicWorkbenchAmapData.LAST_GUIDANCE,"即将在道路尽头左转");
 check(read(n,120000).compact.equals("上次提示 · 左转"),"stale notification republish lost direction");
 n.extras.putString(AtomicWorkbenchAmapData.STATUS,"waiting");check(read(n,120000).compact.equals("等待高德导航指引"),"previous cue leaked across a reset");
 n=source();n.extras.putString(AtomicWorkbenchAmapData.TITLE,"您已偏航,一百米后左转,随后五十米右转");
 p=read(n,11000);check(p.glyph.equals("turn-left")&&p.compact.equals("一百米后左转")&&p.title.contains("随后五十米右转"),"maneuver/text mismatch");
 for(String hint:new String[]{"不要左转","请注意右转车辆","前方进入左转车道","前方300米，随后右转"}) {
 n.extras.putString(AtomicWorkbenchAmapData.TITLE,hint);check(!read(n,11000).glyph.startsWith("turn-"),"ambiguous advice shown as maneuver: "+hint);
 }
 n.extras.putString(AtomicWorkbenchAmapData.TITLE,"前方向右前方行驶");check(read(n,11000).glyph.equals("turn-slight-right"),"specific maneuver lost");
 n.extras.putString(AtomicWorkbenchAmapData.STATUS,"ended");check(!read(n,120000).title.contains("上次"),"ended session retained direction");
 System.out.println("PASS navigation presentation: "+checks+" checks");}}
'''
with tempfile.TemporaryDirectory(prefix='duo-nav-presentation-') as tmp:
    folder=Path(tmp)
    for name,code in files.items():
        path=folder/name;path.parent.mkdir(parents=True,exist_ok=True);path.write_text(code,'utf-8')
    java=Path(os.environ['JAVA_HOME'])/'bin'
    subprocess.run([str(java/'javac.exe'),'-encoding','UTF-8','-d',tmp,*map(str,folder.rglob('*.java'))],check=True)
    subprocess.run([str(java/'java.exe'),'-cp',tmp,'ls.augment.com.hook.TestNavigationPresentation'],check=True)
