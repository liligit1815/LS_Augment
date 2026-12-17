"""Framework doubles for the same media source action on ordinary and fullscreen hosts."""


def add_media_source_support(files):
    files['android/content/pm/PackageManager.java']='''package android.content.pm;public class PackageManager{
     public static class ApplicationInfo{public int uid=10001;}public ApplicationInfo getApplicationInfo(String p,int f){return new ApplicationInfo();}}'''
    files['android/app/KeyguardManager.java']='package android.app;public class KeyguardManager{public static boolean locked;public boolean isKeyguardLocked(){return locked;}}'
    files['android/os/PowerManager.java']='package android.os;public class PowerManager{public static boolean awake=true;public boolean isInteractive(){return awake;}}'
    files['android/os/Build.java']='package android.os;public class Build{public static class VERSION{public static int SDK_INT=36;}}'
    files['android/app/ActivityOptions.java']='''package android.app;public class ActivityOptions{public static final int MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS=3,MODE_BACKGROUND_ACTIVITY_START_ALLOWED=1;
     int mode;public static ActivityOptions makeBasic(){return new ActivityOptions();}public void setPendingIntentBackgroundActivityStartMode(int m){mode=m;}public Object toBundle(){return mode;}}'''
    files['android/app/PendingIntent.java']='''package android.app;public class PendingIntent{
     public static class CanceledException extends Exception {}
     public String pkg="tv.danmaku.bili";public int uid=10001,sends,mode;public boolean activity=true,canceled;
     public boolean isActivity(){return activity;}public String getCreatorPackage(){return pkg;}public int getCreatorUid(){return uid;}
     public void send(android.content.Context c,int code,Object i,Object callback,Object handler,Object permission,Object options)throws CanceledException{if(canceled)throw new CanceledException();mode=(Integer)options;sends++;}}'''
    files['android/media/session/MediaController.java']=files['android/media/session/MediaController.java'].replace('public String pkg;',
     'public android.app.PendingIntent intent=new android.app.PendingIntent(),alternate;public int intentReads;public android.app.PendingIntent getSessionActivity(){return alternate!=null&&++intentReads>1?alternate:intent;}public String pkg;')
    files['ls/augment/com/hook/HookTelemetry.java']='package ls.augment.com.hook;class HookTelemetry{static void event(String area,String code){}}'
