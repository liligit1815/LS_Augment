"""Run the real calendar permission gate, time-window selection and battery units on host fixtures."""
import os
import sqlite3
import subprocess
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SRC = ROOT / 'android/app/src/main/java/ls/augment/com'
JDK = Path(os.environ.get('JAVA_HOME','C:/Program Files/Android/openjdk/jdk-21.0.8')) / 'bin'
files = {
    'android.Manifest': 'public class Manifest{public static class permission{public static final String READ_CALENDAR="calendar";}}',
    'android.app.KeyguardManager': 'public class KeyguardManager{public boolean locked; public boolean isKeyguardLocked(){return locked;}}',
    'android.os.UserManager': 'public class UserManager{public boolean unlocked=true; public boolean isUserUnlocked(){return unlocked;}}',
    'android.os.Binder': 'public class Binder{public static int cleared;public static long clearCallingIdentity(){return ++cleared;}public static void restoreCallingIdentity(long id){cleared--;}}',
    'android.os.Process': 'public class Process{public static int myUid(){return 14000;}}',
    'android.os.Bundle': 'public class Bundle extends java.util.HashMap<String,Object>{public static final Bundle EMPTY=new Bundle();public void putLong(String k,long v){put(k,v);}public void putString(String k,String v){put(k,v);}}',
    'android.os.CancellationSignal': 'public class CancellationSignal{}',
    'android.net.Uri': 'public class Uri{public long start,end;public Builder buildUpon(){return new Builder();}public static class Builder{public Uri result=new Uri();public Uri build(){return result;}}}',
    'android.content.ContentUris': 'public class ContentUris{public static void appendId(android.net.Uri.Builder b,long v){if(b.result.start==0)b.result.start=v;else b.result.end=v;}}',
    'android.provider.CalendarContract': 'public class CalendarContract{public static class Instances{public static final android.net.Uri CONTENT_URI=new android.net.Uri();}}',
    'android.content.pm.ApplicationInfo': 'public class ApplicationInfo{public static final int FLAG_SYSTEM=1;public int uid=10002,flags=1;}',
    'android.content.pm.PackageManager': 'public class PackageManager{public static final int PERMISSION_GRANTED=0;public ApplicationInfo info=new ApplicationInfo();public ApplicationInfo getApplicationInfo(String p,int flags)throws NameNotFoundException{return info;}public static class NameNotFoundException extends Exception{}}',
    'android.database.Cursor': '''public class Cursor implements AutoCloseable{public String title="会议";public long begin;public int closes;public boolean present=true;public boolean moveToFirst(){return present;}public boolean isNull(int i){return title==null;}public String getString(int i){return title;}public long getLong(int i){return i==0?891:begin;}public void close(){closes++;}}''',
    'android.content.ContentResolver': '''public class ContentResolver{public String where,order;public long start,end;public String[] cols;public int calls;public android.database.Cursor cursor=new android.database.Cursor();
        public android.database.Cursor query(android.net.Uri u,String[] columns,String select,String[] a,String sort,android.os.CancellationSignal cancel){
            calls++;where=select;order=sort;cols=columns;start=u.start;end=u.end;cursor.begin=u.start+60000;return cursor;}}''',
    'android.content.Context': '''public class Context{
        public int permission;public final android.content.pm.PackageManager pm=new android.content.pm.PackageManager();
        public final android.app.KeyguardManager lock=new android.app.KeyguardManager();public final android.os.UserManager users=new android.os.UserManager();
        public final ContentResolver resolver=new ContentResolver();
        public int checkSelfPermission(String p){return permission;}public android.content.pm.PackageManager getPackageManager(){return pm;}
        public <T>T getSystemService(Class<T> c){return c.cast(c==android.os.UserManager.class?users:lock);}
        public ContentResolver getContentResolver(){return resolver;}}''',
    'ls.augment.com.AppConfig':'public class AppConfig{static boolean on=true;public AppConfig(android.content.Context c){}public boolean getBoolean(String k){return on;}}',
    'ls.augment.com.IslandSceneRegistry':'public class IslandSceneRegistry{public static String key(String x){return x;}}',
    'ls.augment.com.SystemUiOptions':'public class SystemUiOptions{public static final String PREFIX="settings_",ISLAND="island";}',
    'ls.augment.com.CalendarChargeCases': '''import android.content.Context;
    class CalendarChargeCases{
        static int checks;static void check(boolean yes,String why){checks++;if(!yes)throw new AssertionError(why);}
        public static void main(String[] args){
            Context c=new Context();String sys="com.android.systemui";int uid=c.pm.info.uid;
            check(IslandNextCalendar.forSystemUi(c,"other",uid).isEmpty(),"caller package");
            check(IslandNextCalendar.forSystemUi(c,sys,uid+1).isEmpty(),"caller UID");
            check(IslandNextCalendar.forSystemUi(c,sys,uid+100000).isEmpty(),"cross user");
            c.pm.info.flags=0;check(IslandNextCalendar.forSystemUi(c,sys,uid).isEmpty(),"system flag");c.pm.info.flags=1;
            c.lock.locked=true;check(IslandNextCalendar.forSystemUi(c,sys,uid).isEmpty(),"keyguard");check(IslandNextCalendar.query(c,null).isEmpty(),"direct system reader locked");c.lock.locked=false;
            c.users.unlocked=false;check(IslandNextCalendar.forSystemUi(c,sys,uid).isEmpty(),"locked user");c.users.unlocked=true;
            AppConfig.on=false;check(IslandNextCalendar.forSystemUi(c,sys,uid).isEmpty(),"disabled");AppConfig.on=true;
            c.permission=-1;check(IslandNextCalendar.forSystemUi(c,sys,uid).isEmpty(),"missing permission");c.permission=0;
            check(c.resolver.calls==0,"failed checks never reach calendar");var data=IslandNextCalendar.forSystemUi(c,sys,uid);
            check(data.size()==3&&data.get("id").equals(891L)&&data.get("title").equals("会议"),"next event fields");
            check(c.resolver.end-c.resolver.start==86400000L&&c.resolver.order.equals("begin ASC"),"next 24 hours");
            c.resolver.cursor.title=null;check(IslandNextCalendar.query(c,null).get("title").equals("未命名日程"),"untitled event");
            c.resolver.cursor.present=false;check(IslandNextCalendar.query(c,null).isEmpty(),"empty calendar");
            check(android.os.Binder.cleared==0&&c.resolver.cursor.closes==3,"identity and cursor lifecycle");
            System.out.println("WHERE="+c.resolver.where);
            var b=new IslandBatteryReading(1000,true,1,2,55,100,4000,1250000,285);
            check("5.00 W".equals(b.text(1,1000))&&"4.00 V".equals(b.text(2,1000))&&"1.250 A".equals(b.text(3,1000)),"milli/micro conversion");
            check("55%".equals(b.text(4,1000))&&"28.5°C".equals(b.text(5,1000)),"level and temperature");
            check(b.text(1,6001)==null&&b.text(4,900)==null,"stale and future");
            var zero=new IslandBatteryReading(1000,true,1,5,100,100,4200,0,300);check("0.00 W".equals(zero.text(1,1000)),"real zero");
            var signed=new IslandBatteryReading(1000,true,1,2,55,100,4100,-1000000,0);check("-4.10 W".equals(signed.text(1,1000)),"signed battery flow");
            check(IslandBatteryReading.unavailable(1000).text(1,1000)==null,"missing source");
            var lease=new IslandChargeLifetime(1000);check(!lease.shouldFinish(0,2,4000),"native timeout driven");
            check(!lease.nativeTimeout(2,2,2000)&&lease.nativeExpired(),"persistent defers OEM timeout");
            check(lease.remaining(1,2,2500)==500&&lease.shouldFinish(1,2,3000),"custom countdown from connection");
            lease.finish();check(lease.remaining(1,2,3500)<0,"release");
            System.out.println("PASS calendar identity and charging data: "+checks+" checks");
        }
    }'''
}
with tempfile.TemporaryDirectory(prefix='duo-calendar-charge-') as tmp:
    output=Path(tmp)
    for name, body in files.items():
        pkg, cls = name.rsplit('.',1)
        (output/(cls+'.java')).write_text('package '+pkg+';\n'+body, encoding='utf-8')
    classes = ['IslandNextCalendar','IslandBatteryReading','IslandChargeConfig','IslandChargeLifetime']
    subprocess.run([str(JDK/'javac'),'-encoding','UTF-8','-d',tmp,*map(str,output.glob('*.java')),*[str(SRC/(c+'.java')) for c in classes]],check=True)
    result = subprocess.check_output([str(JDK/'java'),'-cp',tmp,'ls.augment.com.CalendarChargeCases'],text=True)
    sql = next(row[6:] for row in result.splitlines() if row.startswith('WHERE='))
    with sqlite3.connect(':memory:') as db:
        db.execute('create table instances (visible, allDay, begin, eventStatus, selfAttendeeStatus)')
        db.executemany('insert into instances values (?,?,?,?,?)', [(1,0,4,None,None),(1,0,3,1,1),(0,0,4,1,1),(1,1,4,1,1),(1,0,4,2,1),(1,0,4,1,2),(1,0,1,1,1)])
        assert list(db.execute(f'select begin from instances where {sql} order by begin asc',(1,))) == [(3,),(4,)]
    print(result.splitlines()[-1])
    print('PASS calendar row filtering on SQLite')
