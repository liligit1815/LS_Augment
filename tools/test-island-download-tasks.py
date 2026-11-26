"""Exercise the production request-identity and download-control policy, including stale/foreign tasks."""
from pathlib import Path
import os,subprocess,tempfile,sqlite3
ROOT=Path(__file__).resolve().parents[1]
JDK=Path(os.environ.get('JAVA_HOME','C:/Program Files/Android/openjdk/jdk-21.0.8'))/'bin'
HARNESS=r'''import java.util.*;import ls.augment.com.IslandDownloadTasks;import ls.augment.com.IslandDownloadTasks.Task;
public class DownloadTasksTest{
static int checks;static void ok(boolean value,String why){checks++;if(!value)throw new AssertionError(why);}
static Task row(long id,int uid,String owner,String hash,int state,int control,long bytes,long total){return new Task(id,uid,owner,hash,"name",state,control,bytes,total);}
static Task row(long id,int state,int control){return row(id,12345,"com.example.source","a".repeat(64),state,control,32,100);}
public static void main(String[] args)throws Exception{
Task a=row(1,192,0),b=row(2,192,0);List<Task> pair=List.of(a,b);
ok(IslandDownloadTasks.ready(pair,List.of(b,a),0,false),"reordering same real requests is allowed");
ok(!IslandDownloadTasks.ready(pair,List.of(a),0,false),"missing target cannot fall back to another task");
ok(!IslandDownloadTasks.ready(List.of(a),pair,0,false),"new group member invalidates old group button");
ok(!IslandDownloadTasks.ready(List.of(a),List.of(b),0,false),"equal count is not equal task identity");
ok(!IslandDownloadTasks.valid(List.of(a,a),0),"duplicate task identity rejected");
ok(!IslandDownloadTasks.sameRequests(List.of(a,a),List.of(a,b)),"duplicate expected task cannot replace another target");
ok(!IslandDownloadTasks.sameRequests(pair,List.of(a,a)),"duplicate current task cannot hide missing request");
ok(!IslandDownloadTasks.ready(List.of(a),List.of(row(1,112345,"com.example.source","a".repeat(64),192,0,32,100)),0,false),"cross-user mismatch");
ok(!IslandDownloadTasks.ready(List.of(a),List.of(row(1,12346,"com.example.source","a".repeat(64),192,0,32,100)),0,false),"changed UID");
ok(!IslandDownloadTasks.ready(List.of(a),List.of(row(1,12345,"com.other.source","a".repeat(64),192,0,32,100)),0,false),"changed owner");
ok(!IslandDownloadTasks.ready(List.of(a),List.of(row(1,12345,"com.example.source","b".repeat(64),192,0,32,100)),0,false),"changed URI hash");
for(int status:new int[]{193,194,195,196,198,199,200,400,490})ok(!IslandDownloadTasks.ready(List.of(a),List.of(row(1,status,0)),0,false),"only actually runnable tasks may pause: "+status);
ok(IslandDownloadTasks.ready(List.of(a),List.of(row(1,190,0)),0,false),"pending original task may pause");
ok(!IslandDownloadTasks.ready(List.of(a),List.of(row(1,192,1)),0,false),"control-state mismatch rejects repeated pause");
for(int status:new int[]{190,192,194,195,196,200,400,490})ok(!IslandDownloadTasks.ready(List.of(a),List.of(row(1,status,1)),0,true),"resume not permitted for other paused/terminal states: "+status);
ok(IslandDownloadTasks.ready(List.of(a),List.of(row(1,193,1)),0,true),"explicitly controlled pause can resume");
ok(!IslandDownloadTasks.ready(List.of(a),List.of(row(1,193,0)),0,true),"native certificate pause not owned without control flag");
ok(IslandDownloadTasks.sameRequests(List.of(a),List.of(new Task(1,12345,"com.example.source","a".repeat(64),"new title",192,0,62,100))),"progress/title updates keep request identity");
ok(IslandDownloadTasks.percent(pair)==32,"aggregate genuine byte counters");
ok(IslandDownloadTasks.percent(List.of(row(1,12345,"com.test","a".repeat(64),193,1,100,100)))==100,"paused at complete bytes is represented honestly");
for(long[] bytes:new long[][]{{-1,100},{1,-1},{1,0},{101,100}})ok(IslandDownloadTasks.percent(List.of(row(1,12345,"com.test","a".repeat(64),192,0,bytes[0],bytes[1])))==-1,"unknown/invalid progress never invented");
ok(IslandDownloadTasks.percent(List.of(row(1,12345,"com.test","a".repeat(64),192,0,Long.MAX_VALUE/2,Long.MAX_VALUE),row(2,12345,"com.test","a".repeat(64),192,0,Long.MAX_VALUE/2,Long.MAX_VALUE)))==49,"large aggregate counters retain exact floor without overflow or floating rounding");
ok(!IslandDownloadTasks.valid(List.of(),0)&&!IslandDownloadTasks.valid(null,0),"no empty all-tasks mode");
List<Task> many=new ArrayList<>();for(int i=1;i<=64;i++)many.add(row(i,192,0));ok(IslandDownloadTasks.valid(many,0),"64 real tasks bounded");many.add(row(65,192,0));ok(!IslandDownloadTasks.valid(many,0),"over-limit group not partially actionable");
for(String hash:new String[]{"","x".repeat(64),"a".repeat(63),"a".repeat(65)})ok(!IslandDownloadTasks.valid(List.of(row(1,12345,"com.test",hash,192,0,1,100)),0),"malformed saved identity rejected");
for(String owner:new String[]{"","*","com.test;other"})ok(!IslandDownloadTasks.valid(List.of(row(1,12345,owner,"a".repeat(64),192,0,1,100)),0),"invalid owner rejected");
System.out.println("PASS "+checks);
if(args.length>0)java.nio.file.Files.writeString(java.nio.file.Path.of(args[0]),IslandDownloadTasks.condition(true)+"\n"+IslandDownloadTasks.condition(false));
}}
'''
with tempfile.TemporaryDirectory(prefix='duo-download-tasks-') as temporary:
 out=Path(temporary);harness=out/'DownloadTasksTest.java';harness.write_text(HARNESS,encoding='utf-8')
 subprocess.run([str(JDK/'javac.exe'),'-encoding','UTF-8','--release','17','-d',str(out),str(ROOT/'android/app/src/main/java/ls/augment/com/IslandDownloadTasks.java'),str(harness)],check=True)
 conditions=out/'conditions.txt'
 subprocess.run([str(JDK/'java.exe'),'-cp',str(out),'DownloadTasksTest',str(conditions)],check=True)
 running,paused=conditions.read_text().splitlines()
 database=sqlite3.connect(':memory:')
 database.execute('create table downloads(_id integer,uid integer,notificationpackage text,uri text,deleted integer,control integer,status integer)')
 checks=0
 for current_control in [None,0,1,2]:
  for current_status in [190,192,193,200]:
   for identity_changed in [False,True]:
    database.execute('delete from downloads')
    database.execute('insert into downloads values(1,12345,?,?,0,?,?)',('com.other.source' if identity_changed else 'com.example.source','https://test.invalid/1',current_control,current_status))
    for condition,control,status in [(running,0,192),(paused,1,193)]:
     matched=database.execute('select count(*) from downloads where '+condition,('1','12345','com.example.source','https://test.invalid/1',str(control),str(status))).fetchone()[0]
     expected=not identity_changed and current_status==status and (current_control in (None,0) if control==0 else current_control==1)
     assert matched==int(expected),(current_control,current_status,identity_changed,control,matched)
     checks+=1
 print('PASS actual control predicate SQLite cases:',checks)
 # Native DownloadProvider schedules by re-querying the selection after its update.
 # A state transition selection must fail then; the guarded idempotent follow-up must match.
 database.execute('delete from downloads')
 database.execute('insert into downloads values(1,12345,?,?,0,1,193)',('com.example.source','https://test.invalid/1'))
 old=('1','12345','com.example.source','https://test.invalid/1','1','193')
 new=('1','12345','com.example.source','https://test.invalid/1','0','190')
 assert database.execute('update downloads set control=0,status=190 where '+paused,old).rowcount==1
 assert database.execute('select count(*) from downloads where '+paused,old).fetchone()[0]==0
 assert database.execute('update downloads set control=0,status=190 where '+running,new).rowcount==1
 assert database.execute('select count(*) from downloads where '+running,new).fetchone()[0]==1
 for status,owner in [(192,'com.example.source'),(200,'com.example.source'),(190,'com.other.source')]:
  database.execute('update downloads set status=?,notificationpackage=?',(status,owner))
  assert database.execute('update downloads set control=0,status=190 where '+running,new).rowcount==0
 print('PASS native post-update scheduling and stale follow-up cases:',7)
