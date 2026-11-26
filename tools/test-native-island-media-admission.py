"""Execute RedMagic admission hooks and recovery together against real-session framework doubles."""
import ast
import os
import subprocess
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SRC = ROOT / 'android/app/src/main/java/ls/augment/com/hook'

def dictionary(path, name):
    tree = ast.parse(path.read_text('utf-8'))
    return next(ast.literal_eval(n.value) for n in tree.body if isinstance(n, ast.Assign)
                and any(isinstance(t, ast.Name) and t.id == name for t in n.targets))

files = dictionary(ROOT / 'tools/test-native-island-music-recovery.py', 'files')
files['ls/augment/com/hook/AugmentModule.java'] = dictionary(ROOT / 'tools/test-native-island-takeover.py', 'files')['ls/augment/com/hook/AugmentModule.java']
files['android/media/MediaMetadata.java'] = '''package android.media;public class MediaMetadata{
 public String title="Video";public Description getDescription(){return new Description(title);}
 public record Description(String title){public CharSequence getTitle(){return title;}}}'''
files['android/media/session/MediaController.java'] = files['android/media/session/MediaController.java'].replace(
    'public String pkg;', 'public android.media.MediaMetadata metadata=new android.media.MediaMetadata();public android.media.MediaMetadata getMetadata(){return metadata;}public String pkg;')
files['android/media/session/MediaController.java'] = files['android/media/session/MediaController.java'].replace('public void registerCallback(Callback c){}','public boolean failRegister;public void registerCallback(Callback c){if(failRegister)throw new IllegalStateException("register unavailable");}')
files['android/content/Context.java']='''package android.content;public class Context{
 public <T>T getSystemService(Class<T> c){return c.cast(c==android.app.KeyguardManager.class?new android.app.KeyguardManager():new android.os.PowerManager());}
 public android.content.pm.PackageManager getPackageManager(){return new android.content.pm.PackageManager();}}'''
files['android/content/pm/PackageManager.java']='''package android.content.pm;public class PackageManager{
 public static class ApplicationInfo{public int uid=10001;}public ApplicationInfo getApplicationInfo(String p,int f){return new ApplicationInfo();}}'''
files['android/app/KeyguardManager.java']='package android.app;public class KeyguardManager{public static boolean locked;public boolean isKeyguardLocked(){return locked;}}'
files['android/os/PowerManager.java']='package android.os;public class PowerManager{public static boolean awake=true;public boolean isInteractive(){return awake;}}'
files['android/os/Build.java']='package android.os;public class Build{public static class VERSION{public static int SDK_INT=36;}}'
files['android/app/ActivityOptions.java']='''package android.app;public class ActivityOptions{public static final int MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS=3,MODE_BACKGROUND_ACTIVITY_START_ALLOWED=1;
 int mode;public static ActivityOptions makeBasic(){return new ActivityOptions();}public void setPendingIntentBackgroundActivityStartMode(int m){mode=m;}public Object toBundle(){return mode;}}'''
files['android/app/PendingIntent.java']='''package android.app;public class PendingIntent{
 public String pkg="tv.danmaku.bili";public int uid=10001,sends,mode;public boolean activity=true,canceled;
 public boolean isActivity(){return activity;}public String getCreatorPackage(){return pkg;}public int getCreatorUid(){return uid;}
 public void send(android.content.Context c,int code,Object i,Object callback,Object handler,Object permission,Object options){if(canceled)throw new IllegalStateException("canceled");mode=(Integer)options;sends++;}}'''
files['android/media/session/MediaController.java']=files['android/media/session/MediaController.java'].replace('public String pkg;',
 'public android.app.PendingIntent intent=new android.app.PendingIntent(),alternate;public int intentReads;public android.app.PendingIntent getSessionActivity(){return alternate!=null&&++intentReads>1?alternate:intent;}public String pkg;')
files['com/zte/feature/dynamicisland/DynamicIslandUtils.java'] = '''package com.zte.feature.dynamicisland;import java.util.*;
public class DynamicIslandUtils{
 public static String[] SUPPORT_PACKAGE_WHITELIST={"native.music"};
 public static List<String> MEDIA_ISLAND_LIST=new ArrayList<>(List.of("native.music"));
 public static List<String> MEDIA_ISLAND_EXCLUDE_LIST=new ArrayList<>();}'''
files['com/zte/feature/dynamicisland/DynamicPermanentIsland.java']='package com.zte.feature.dynamicisland;public class DynamicPermanentIsland{}'
files['com/zte/feature/dynamicisland/MediaIslandFullScreen.java']='''package com.zte.feature.dynamicisland;public class MediaIslandFullScreen extends DynamicPermanentIsland{
 public String mMediaPkg;public MediaPanelIslandFullScreen panel=new MediaPanelIslandFullScreen();public DynamicPermanentIsland getPanelIsland(){return panel;}}'''
files['com/zte/feature/dynamicisland/MediaPanelIslandFullScreen.java']='''package com.zte.feature.dynamicisland;
import java.util.*;import android.media.session.*;import ls.augment.com.hook.AugmentModule;
public class MediaPanelIslandFullScreen extends DynamicPermanentIsland{
 public MediaController mMediaController;public String mCurrentPlayPkg;public int refreshes,unregistered;
 public MediaController.Callback mSessionCallback=new MediaController.Callback();
 public void tryToUnregisterCallback(){unregistered++;if(mMediaController!=null)mMediaController.unregisterCallback(mSessionCallback);}
 public boolean failRefresh;public void refreshAfterRegisterCallback(){refreshes++;if(failRefresh)throw new IllegalStateException("native refresh unavailable");}
 public void handleMediaControllerList(List<MediaController> list){AugmentModule.run(this,"handleMediaControllerList",new Class<?>[]{List.class},new Object[]{list},a->{
  for(var c:list)if(DynamicIslandUtils.MEDIA_ISLAND_LIST.contains(c.getPackageName())){mMediaController=c;mCurrentPlayPkg=c.getPackageName();return null;}return null;});}
}'''
files['com/zte/feature/dynamicisland/PermanentIslandManager.java']='''package com.zte.feature.dynamicisland;
import java.util.*;import ls.augment.com.hook.AugmentModule;
public class PermanentIslandManager{public Map<String,Object> mAppIslandList=new HashMap<>();public MediaIslandFullScreen media=new MediaIslandFullScreen();public boolean locked,disabled,playing;
 public boolean mOnKeyguard,mAnimProcessing,mDynamicPanelClosing,mPriorityProcessing,disposable;public int originalLong,removals;public String removeReason;
 public void addMediaIslandFullScreen(){AugmentModule.run(this,"addMediaIslandFullScreen",new Class<?>[]{},new Object[]{},a->{mAppIslandList.put("media_island",media);return null;});}
 public void removeMediaIslandFullScreen(String reason){removals++;removeReason=reason;mAppIslandList.remove("media_island");}
 public DynamicPermanentIsland getPermanentIsland(){return (DynamicPermanentIsland)mAppIslandList.get("media_island");}public boolean isDisposableOpening(){return disposable;}
 public void onLongClick(){AugmentModule.run(this,"onLongClick",new Class<?>[]{},new Object[]{},a->{originalLong++;return null;});}
 public void updateMediaIslandState(boolean next,String top){AugmentModule.run(this,"updateMediaIslandState",new Class<?>[]{boolean.class,String.class},new Object[]{next,top},a->{
  if(next&&!playing&&!locked&&!disabled&&!DynamicIslandUtils.MEDIA_ISLAND_LIST.contains(top))addMediaIslandFullScreen();playing=next;return null;});}
}'''
files['com/zte/feature/dynamicisland/DynamicIslandManager.java'] = '''package com.zte.feature.dynamicisland;
import java.util.*;import android.media.session.*;import ls.augment.com.hook.AugmentModule;
public class DynamicIslandManager{
 public PermanentIslandManager permanent=new PermanentIslandManager();public MediaController mMediaController;public String mCurrentPlayPkg,mPkgName="launcher";
 public boolean mIsPlaying,denySupport,denyShow;public int binds,attempts;public MediaSessionManager mMediaSessionManager=new MediaSessionManager();
 public boolean isSupportMediaControl(String pkg){return (Boolean)AugmentModule.run(this,"isSupportMediaControl",new Class<?>[]{String.class},new Object[]{pkg},a->!denySupport&&Arrays.asList(DynamicIslandUtils.SUPPORT_PACKAGE_WHITELIST).contains(pkg));}
 public boolean shouldShowOnMediaIsland(String pkg){return (Boolean)AugmentModule.run(this,"shouldShowOnMediaIsland",new Class<?>[]{String.class},new Object[]{pkg},a->!denyShow&&DynamicIslandUtils.MEDIA_ISLAND_LIST.contains(pkg)&&!DynamicIslandUtils.MEDIA_ISLAND_EXCLUDE_LIST.contains(pkg));}
 public void handleMediaControllerList(List<MediaController> values){mCurrentPlayPkg=mMediaSessionManager.getMediaKeyEventSessionPackageName();if(!isSupportMediaControl(mCurrentPlayPkg))return;
  for(var c:values)if(c.getPackageName().equals(mCurrentPlayPkg)){binds++;mMediaController=c;refreshAfterRegisterCallback();return;}}
 public void refreshAfterRegisterCallback(){mIsPlaying=mMediaController.getPlaybackState()!=null&&mMediaController.getPlaybackState().getState()==3;permanent.media.mMediaPkg=mCurrentPlayPkg;permanent.updateMediaIslandState(mIsPlaying,mPkgName);}
 public void handleMediaIslandFullScreen(String top){attempts++;if(shouldShowOnMediaIsland(top))permanent.mAppIslandList.remove("media_island");
  if(mCurrentPlayPkg==null||!shouldShowOnMediaIsland(mCurrentPlayPkg)||DynamicIslandUtils.MEDIA_ISLAND_LIST.contains(top)||mCurrentPlayPkg.equals(top)||!mIsPlaying||permanent.locked||permanent.disabled)return;
  permanent.addMediaIslandFullScreen();}
}'''
magic = (SRC / 'MagicIslandScenes.java').read_text('utf-8')
def member(marker):
    start = magic.index(marker)
    end, depth = magic.index('{', start) + 1, 1
    while depth:
        depth += (magic[end] == '{') - (magic[end] == '}')
        end += 1
    return magic[start:end]
files['ls/augment/com/hook/MagicIslandScenes.java'] = ('package ls.augment.com.hook;import java.lang.reflect.*;class MagicIslandScenes{'
    + member('    static Method exact(') + member('    static Field typed(') + '}')
for name in ('NativeIslandMusicRecovery', 'NativeIslandMediaAdmission'):
    files[f'ls/augment/com/hook/{name}.java'] = (SRC / f'{name}.java').read_text('utf-8')
files['ls/augment/com/hook/TestMediaAdmission.java'] = '''package ls.augment.com.hook;
import java.util.*;import android.content.Context;import android.media.session.*;import android.os.Handler;import com.zte.feature.dynamicisland.*;
public class TestMediaAdmission{
 static int checks;static final String BILI="tv.danmaku.bili";public static class Child extends DynamicIslandManager{}
 static void check(boolean value,String message){checks++;if(!value)throw new AssertionError(message);}
 static MediaController add(DynamicIslandManager m,String pkg,int id){var c=new MediaController(pkg,id);m.mMediaSessionManager.pkg=pkg;m.mMediaSessionManager.token=c.token;m.mMediaSessionManager.values.add(c);return c;}
 static NativeIslandMusicRecovery start(DynamicIslandManager m)throws Exception{var r=new NativeIslandMusicRecovery(new Context(),m,m.permanent);r.start();Handler.drain();return r;}
 public static void main(String[] args)throws Exception{
  var module=new AugmentModule();var loader=TestMediaAdmission.class.getClassLoader();
  ClassLoader missing=new ClassLoader(loader){@Override protected Class<?> loadClass(String name,boolean resolve)throws ClassNotFoundException{
   if(name.equals("com.zte.feature.dynamicisland.DynamicIslandUtils"))throw new ClassNotFoundException(name);return super.loadClass(name,resolve);}};
  check(NativeIslandMediaAdmission.install(module,missing)==0,"missing native list contract preserves original path");
  check(NativeIslandMediaAdmission.install(module,loader)==6,"package gates, panel, foreground, source activity and scene selection paths hooked");
  var m=new DynamicIslandManager();var c=add(m,BILI,1);
  check(!m.isSupportMediaControl(BILI)&&!m.shouldShowOnMediaIsland(BILI),"unowned manager not globally modified");
  var r=start(m);check(m.binds==1&&m.mMediaController==c&&m.permanent.mAppIslandList.containsKey("media_island"),"real background video enters native fullscreen island");
  var panel=m.permanent.media.panel;check(panel.mMediaController==c&&panel.mCurrentPlayPkg.equals(BILI)&&panel.refreshes==1,"native expanded controls bind the same actual session");
  panel.handleMediaControllerList(List.of(c));check(panel.mMediaController==c&&panel.refreshes==1,"native direct-list rejection does not unbind or repeatedly register source");
  var unrelated=new MediaPanelIslandFullScreen();unrelated.handleMediaControllerList(List.of(c));check(unrelated.mMediaController==null,"unowned panel is untouched");
  var nativeController=new MediaController("native.music",77);panel.handleMediaControllerList(List.of(nativeController,c));
  check(panel.mMediaController==c&&panel.refreshes==2&&panel.unregistered==2,"native panel selecting another playing app is corrected to verified selected token");
  check(!Arrays.asList(DynamicIslandUtils.SUPPORT_PACKAGE_WHITELIST).contains(BILI)&&!DynamicIslandUtils.MEDIA_ISLAND_LIST.contains(BILI),"native lists never mutated");
  check(!m.isSupportMediaControl("other.app")&&!m.shouldShowOnMediaIsland("other.app"),"extension limited to current source package");
  var source=c.intent;
  check(NativeIslandMediaAdmission.openSource(m.permanent,m.permanent.media)&&source.sends==1,"real session activity opens exact selected source without launcher");
  check(!NativeIslandMediaAdmission.openSource(new PermanentIslandManager(),m.permanent.media),"foreign permanent manager cannot launch");
  check(!NativeIslandMediaAdmission.openSource(m.permanent,new MediaIslandFullScreen()),"replaced media card cannot launch");
  m.permanent.media.mMediaPkg="other.app";check(!NativeIslandMediaAdmission.openSource(m.permanent,m.permanent.media),"card package must agree");m.permanent.media.mMediaPkg=BILI;
  panel.mCurrentPlayPkg="other.app";check(!NativeIslandMediaAdmission.openSource(m.permanent,m.permanent.media),"panel package must agree");panel.mCurrentPlayPkg=BILI;
  for(int uid:new int[]{-1,10002,1010001}){source.uid=uid;check(!NativeIslandMediaAdmission.openSource(m.permanent,m.permanent.media),"foreign UID or user rejected");}source.uid=10001;
  source.pkg="other.app";check(!NativeIslandMediaAdmission.openSource(m.permanent,m.permanent.media),"foreign creator package rejected");source.pkg=BILI;
  source.activity=false;check(!NativeIslandMediaAdmission.openSource(m.permanent,m.permanent.media),"service/broadcast operation cannot replace source activity");source.activity=true;
  source.canceled=true;check(!NativeIslandMediaAdmission.openSource(m.permanent,m.permanent.media),"canceled entry preserves native fallback");source.canceled=false;
  c.intent=null;check(!NativeIslandMediaAdmission.openSource(m.permanent,m.permanent.media),"absent entry preserves native fallback");c.intent=source;
  c.alternate=new android.app.PendingIntent();check(!NativeIslandMediaAdmission.openSource(m.permanent,m.permanent.media),"changed source activity between snapshots is rejected");c.alternate=null;
  android.app.KeyguardManager.locked=true;check(!NativeIslandMediaAdmission.openSource(m.permanent,m.permanent.media),"locked source cannot launch");android.app.KeyguardManager.locked=false;
  android.os.PowerManager.awake=false;check(!NativeIslandMediaAdmission.openSource(m.permanent,m.permanent.media),"screen-off source cannot launch");android.os.PowerManager.awake=true;
  check(source.sends==1,"all rejected source actions had no effect");
  m.permanent.onLongClick();check(source.sends==2&&m.permanent.originalLong==0,"actual fullscreen long-press hook opens real session activity");
  for(String field:new String[]{"mOnKeyguard","mAnimProcessing","mDynamicPanelClosing","mPriorityProcessing","disposable"}){
   var f=PermanentIslandManager.class.getField(field);f.setBoolean(m.permanent,true);int original=m.permanent.originalLong;m.permanent.onLongClick();
   check(source.sends==2&&m.permanent.originalLong==original+1,"native transition policy retained: "+field);f.setBoolean(m.permanent,false);
  }
  source.canceled=true;int original=m.permanent.originalLong;m.permanent.onLongClick();check(source.sends==2&&m.permanent.originalLong==original+1,"canceled activity continues original long press");source.canceled=false;
  check(source.mode==android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS,"Android 16 explicit user-action background launch option");
  android.os.Build.VERSION.SDK_INT=35;check(NativeIslandMediaAdmission.openSource(m.permanent,m.permanent.media)&&source.mode==android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED,"older public launch option retained");android.os.Build.VERSION.SDK_INT=36;
  IslandSceneSelection.on=false;r.request();Handler.drain();
  check(m.permanent.mAppIslandList.isEmpty()&&m.permanent.removals==1&&"duo_scene_disabled".equals(m.permanent.removeReason)&&c.state.state==3,"disable withdraws through native method without stopping playback");
  m.permanent.addMediaIslandFullScreen();check(m.permanent.mAppIslandList.isEmpty(),"native metadata callback cannot re-add disabled scene");
  for(int user:new int[]{10,-1}){android.app.ActivityManager.user=user;m.permanent.addMediaIslandFullScreen();
   check(m.permanent.mAppIslandList.get("media_island")==m.permanent.media,"different or unknown user keeps native insertion");m.permanent.mAppIslandList.clear();}android.app.ActivityManager.user=0;
  m.permanent.mAppIslandList.put("media_island",new Object());r.request();Handler.drain();check(m.permanent.removals==1,"different card under same key is not removed");m.permanent.mAppIslandList.clear();
  IslandSceneSelection.on=true;r.request();Handler.drain();check(m.permanent.mAppIslandList.get("media_island")==m.permanent.media&&panel.mMediaController==c,"reenable restores same still-playing source and panel");
  check(m.isSupportMediaControl("native.music"),"original positive result preserved");
  int attempts=m.attempts;r.request();Handler.drain();check(m.binds==1&&m.attempts==attempts,"updates do not rebind or re-add existing card");
  m.mMediaSessionManager.token=new MediaSession.Token(999);check(!m.isSupportMediaControl(BILI),"media-key token switch revokes admission immediately");
  m.mMediaSessionManager.token=c.token;m.mMediaSessionManager.values.clear();check(!m.shouldShowOnMediaIsland(BILI),"removed live session cannot reuse cached grant");
  m.mMediaSessionManager.values.add(c);android.app.ActivityManager.user=10;check(!m.shouldShowOnMediaIsland(BILI),"other user never inherits extension");android.app.ActivityManager.user=0;
  c.metadata=null;check(!m.shouldShowOnMediaIsland(BILI),"missing actual metadata is not replaced with fake content");c.metadata=new android.media.MediaMetadata();
  c.metadata.title="";check(!m.shouldShowOnMediaIsland(BILI),"empty media title preserves native fallback");c.metadata.title="Video";
  DynamicIslandUtils.MEDIA_ISLAND_EXCLUDE_LIST.add(BILI);check(!m.shouldShowOnMediaIsland(BILI)&&!m.isSupportMediaControl(BILI),"explicit OEM exclusion wins");DynamicIslandUtils.MEDIA_ISLAND_EXCLUDE_LIST.clear();
  FeatureSettings.on=false;check(!m.shouldShowOnMediaIsland(BILI),"Duo disabled revokes admission");FeatureSettings.on=true;
  IslandSceneSelection.on=false;check(!m.shouldShowOnMediaIsland(BILI),"media scene disabled revokes admission");IslandSceneSelection.on=true;
  r.close();check(!m.shouldShowOnMediaIsland(BILI)&&c.callback==null&&panel.mMediaController==null,"host close removes grants, source and supplemental panel listeners");
  m=new Child();c=add(m,BILI,2);m.mPkgName=BILI;r=start(m);check(m.binds==1&&m.permanent.mAppIslandList.isEmpty(),"inherited contract still hides source foreground");
  m.mPkgName="launcher";r.request();Handler.drain();check(m.permanent.mAppIslandList.size()==1,"background transition uses actual native foreground gate");r.close();
  for(int i=0;i<2;i++){m=new DynamicIslandManager();add(m,BILI,3+i);m.permanent.locked=i==0;m.permanent.disabled=i==1;r=start(m);check(m.permanent.mAppIslandList.isEmpty(),"native privacy/scene policy retained "+i);r.close();}
  m=new DynamicIslandManager();c=add(m,BILI,5);c.metadata=null;r=start(m);check(m.binds==0&&c.callback!=null,"late media metadata is observed without guessing");
  c.metadata=new android.media.MediaMetadata();c.callback.onMetadataChanged(c.metadata);Handler.drain();check(m.binds==1&&m.permanent.mAppIslandList.size()==1,"metadata callback completes first playback admission");r.close();
  m=new DynamicIslandManager();c=add(m,BILI,6);c.state.state=2;r=start(m);check(m.binds==1&&m.permanent.mAppIslandList.isEmpty(),"paused real session binds without fake playing");
  c.state.state=3;c.callback.onPlaybackStateChanged(c.state);Handler.drain();check(m.permanent.mAppIslandList.size()==1,"actual resume reaches native card");r.close();
  m=new DynamicIslandManager();add(m,"native.music",7);m.denySupport=true;r=start(m);check(m.binds==0,"existing whitelist member policy denial cannot be overridden");r.close();
  m=new DynamicIslandManager();add(m,"native.music",8);m.denyShow=true;r=start(m);check(m.binds==0,"existing allowed member policy denial cannot be overridden");r.close();
  m=new DynamicIslandManager();add(m,BILI,9);m.mMediaSessionManager.changedDuringQuery=true;r=start(m);check(m.binds==0,"source race rejected");r.close();
  m=new DynamicIslandManager();c=add(m,BILI,10);m.mMediaSessionManager.values.add(c);r=start(m);check(m.binds==0,"ambiguous snapshot cannot grant admission");r.close();
  m=new DynamicIslandManager();add(m,BILI,11);r=start(m);((List)DynamicIslandUtils.MEDIA_ISLAND_LIST).add(42);
  check(!m.shouldShowOnMediaIsland(BILI),"changed list element contract falls back instead of pretending compatibility");DynamicIslandUtils.MEDIA_ISLAND_LIST.remove(Integer.valueOf(42));r.close();
  for(int failure=0;failure<2;failure++){
   m=new DynamicIslandManager();c=add(m,BILI,20+failure);panel=m.permanent.media.panel;
   panel.mMediaController=nativeController;panel.mCurrentPlayPkg="native.music";panel.failRefresh=failure==0;c.failRegister=failure==1;
   r=start(m);check(panel.mMediaController==nativeController&&panel.mCurrentPlayPkg.equals("native.music"),"failed panel bind restores native controller "+failure);
   r.close();check(panel.mMediaController==nativeController,"failed supplemental bind never claims or clears original native panel");
  }
  System.out.println("PASS RedMagic media admission/recovery: "+checks+" checks (production hooks, framework doubles)");
 }
}'''
jdk = Path(os.environ.get('JAVA_HOME', 'C:/Program Files/Android/openjdk/jdk-21.0.8')) / 'bin'
with tempfile.TemporaryDirectory(prefix='duo-media-admission-') as tmp:
    root = Path(tmp)
    for name, content in files.items():
        path = root / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(content, encoding='utf-8')
    subprocess.run([str(jdk / 'javac.exe'), '-encoding', 'UTF-8', '-d', tmp, *map(str, root.rglob('*.java'))], check=True)
    subprocess.run([str(jdk / 'java.exe'), '-cp', tmp, 'ls.augment.com.hook.TestMediaAdmission'], check=True)
