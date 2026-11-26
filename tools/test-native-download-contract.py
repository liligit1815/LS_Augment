"""Run the actual provider capability resolver on old/inherited/missing and incompatible shapes."""
from pathlib import Path
import os,subprocess,tempfile
ROOT=Path(__file__).resolve().parents[1]
JDK=Path(os.environ.get('JAVA_HOME','C:/Program Files/Android/openjdk/jdk-21.0.8'))/'bin'
HARNESS=r'''package ls.augment.com.hook;
public class NativeDownloadContractTest{
static int count;static void ok(boolean b,String why){count++;if(!b)throw new AssertionError(why);}
static class Context{}static class Cursor{}static class ProviderBase{}static class ReceiverBase{}
static class Notifier{private Context mContext;private void updateWithLocked(Cursor c){}private static String buildNotificationTag(Cursor c){return "actual-group";}public void update(){}}
static class Child extends Notifier{}
static class ChangedField extends Notifier{private Object mContext;}
static class StaticContext extends Notifier{private static Context mContext;}
static class NoGrouping{Context mContext;void updateWithLocked(Cursor c){}void update(){}String buildNotificationTag(Cursor c){return "bad";}}
static class WrongArgument{Context mContext;void updateWithLocked(Object c){}void update(){}static String buildNotificationTag(Cursor c){return "bad";}}
static abstract class AbstractNotifier{Context mContext;abstract void updateWithLocked(Cursor c);void update(){}static String buildNotificationTag(Cursor c){return "bad";}}
static class Provider extends ProviderBase{public boolean onCreate(){return true;}}static class ProviderChild extends Provider{}
static class BadProvider extends ProviderBase{public void onCreate(){}}
static class Receiver extends ReceiverBase{}
static class Constants{private static final String ACTION_LIST="native.action.LIST";}
static class EmptyAction{static String ACTION_LIST="";}
static class Query{static String[] PROJECTION={"_id","status","visibility","notificationpackage","title"};}
static class ChangedProjection{static String[] PROJECTION={"_id","visibility","status","notificationpackage"};}
static class Impl{static int STATUS_PENDING=190,STATUS_RUNNING=192,STATUS_PAUSED_BY_APP=193,CONTROL_RUN=0,CONTROL_PAUSED=1;static String ALL_DOWNLOADS_CONTENT_URI="content://downloads/all_downloads";}
static class NewImpl extends Impl{}
static class DifferentPaused extends Impl{static int CONTROL_PAUSED=2;}
static class DifferentAuthority extends Impl{static String ALL_DOWNLOADS_CONTENT_URI="content://other/all_downloads";}
static NativeDownloadContract resolve(Class<?> n,Class<?> p,Class<?> r,Class<?> c,Class<?> q,Class<?> i)throws Exception{
return new NativeDownloadContract(n,p,r,c,q,i,Context.class,Cursor.class,String.class,ProviderBase.class,ReceiverBase.class,"content://downloads/all_downloads");}
static void rejects(Class<?> n,Class<?> p,Class<?> r,Class<?> c,Class<?> q,Class<?> i,String why)throws Exception{
try{resolve(n,p,r,c,q,i);throw new AssertionError(why);}catch(ReflectiveOperationException expected){count++;}}
public static void main(String[]args)throws Exception{
NativeDownloadContract direct=resolve(Notifier.class,Provider.class,Receiver.class,Constants.class,Query.class,Impl.class);
ok(direct.grouping.invoke(null,new Cursor()).equals("actual-group"),"native static grouping method resolved");
NativeDownloadContract inherited=resolve(Child.class,ProviderChild.class,Receiver.class,Constants.class,Query.class,NewImpl.class);
ok(inherited.update.getDeclaringClass()==Notifier.class&&inherited.created.getDeclaringClass()==Provider.class,"subclass uses inherited real implementations");
ok(inherited.context.getType()==Context.class,"inherited typed context");
Query.PROJECTION[4]="changed-after-probe";ok(direct.projection[4].equals("title"),"native projection snapshot is not a mutable shared array");
for(Class<?> bad:new Class<?>[]{ChangedField.class,StaticContext.class,NoGrouping.class,WrongArgument.class,AbstractNotifier.class,Object.class})rejects(bad,Provider.class,Receiver.class,Constants.class,Query.class,Impl.class,"invalid notifier capability "+bad);
rejects(Notifier.class,BadProvider.class,Receiver.class,Constants.class,Query.class,Impl.class,"wrong provider return type");
rejects(Notifier.class,Object.class,Receiver.class,Constants.class,Query.class,Impl.class,"non-provider target");
rejects(Notifier.class,Provider.class,Object.class,Constants.class,Query.class,Impl.class,"non-receiver target");
rejects(Notifier.class,Provider.class,Receiver.class,EmptyAction.class,Query.class,Impl.class,"missing native click action");
rejects(Notifier.class,Provider.class,Receiver.class,Constants.class,ChangedProjection.class,Impl.class,"grouping columns changed order");
rejects(Notifier.class,Provider.class,Receiver.class,Constants.class,Query.class,DifferentPaused.class,"changed control values cannot be guessed");
rejects(Notifier.class,Provider.class,Receiver.class,Constants.class,Query.class,DifferentAuthority.class,"foreign provider authority");
rejects(Notifier.class,Provider.class,Receiver.class,Constants.class,Query.class,Object.class,"missing provider constants");
System.out.println("PASS "+count);
}}
'''
with tempfile.TemporaryDirectory(prefix='duo-native-download-contract-') as temporary:
 out=Path(temporary);source=out/'NativeDownloadContractTest.java';source.write_text(HARNESS,encoding='utf-8')
 subprocess.run([str(JDK/'javac.exe'),'-encoding','UTF-8','--release','17','-d',str(out),str(ROOT/'android/app/src/main/java/ls/augment/com/hook/NativeDownloadContract.java'),str(source)],check=True)
 subprocess.run([str(JDK/'java.exe'),'-cp',str(out),'ls.augment.com.hook.NativeDownloadContractTest'],check=True)
