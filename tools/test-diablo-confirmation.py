"""Run the GameAssist confirmation hook against both a verified and a mismatched controller."""
import os
from pathlib import Path
import subprocess
import tempfile

source = Path(__file__).resolve().parents[1] / 'android/app/src/main/java/ls/augment/com/hook'
hook = (source / 'GameExtrasHook.java').read_text(encoding='utf-8')
method = hook[hook.index('    private void installDiabloConfirmation()'):hook.index('    private void assist()')]
case = '''package ls.augment.com.hook;
import java.lang.reflect.*;
public class DiabloTest {
 static class Controller {private void n0(Runnable r){r.run();}boolean canSetPerformanceMode(boolean on){return allowed;}
  boolean allowed=true;int confirms,changes;void k0(String pkg,boolean enter,boolean confirm){
   if(!canSetPerformanceMode(enter))return;
   if(enter&&confirm){confirms++;return;}changes++;
  }}
 static class Child extends Controller {}
 static class Unknown {void k0(String p,boolean e,boolean c){}void n0(Runnable r){}boolean canSetPerformanceMode(boolean b){return b;}}
 static class Context {int resource=1;Context getResources(){return this;}int getIdentifier(String n,String t,String p){
  return n.equals("game_assist_biablo_mode_dialog")&&t.equals("layout")&&p.equals("cn.nubia.gameassist")?resource:0;}}
 static class FeatureSettings {static Context context=new Context();static Context from(Object owner){return context;}}
 static class GameOptions {static final String HIDE_DIABLO_DIALOG="dialog";}
 interface Action {Object run(Chain chain)throws Throwable;}
 ClassLoader loader=getClass().getClassLoader();String PERFORMANCE;Action hook;Method target;int misses;
 void register(String feature,Method m,Action action){target=m;hook=action;}void missing(String key,String target,Throwable error){misses++;}
 class Chain {Object owner;Object[] args;int calls;Chain(Object o,Object[] a){owner=o;args=a;}Object getThisObject(){return owner;}
  Object getArg(int n){return args[n];}Object proceed()throws Exception{return proceed(args);}
  Object proceed(Object[] a)throws Exception{calls++;return target.invoke(owner,a);}}
 METHOD
 static void require(boolean condition){if(!condition)throw new AssertionError();}
 public static void main(String[] args)throws Throwable {
  DiabloTest test=new DiabloTest();test.PERFORMANCE=Unknown.class.getName();test.installDiabloConfirmation();require(test.misses==1 && test.hook==null);
  test.PERFORMANCE=Child.class.getName();test.installDiabloConfirmation();require(test.hook!=null);
  for(boolean enter:new boolean[]{true,false})for(boolean confirm:new boolean[]{true,false})
   for(boolean allowed:new boolean[]{true,false})for(int resource:new int[]{0,1}){
    Child c=new Child();c.allowed=allowed;FeatureSettings.context.resource=resource;
    Chain call=test.new Chain(c,new Object[]{"game",enter,confirm});test.hook.run(call);
    boolean prompted=allowed&&enter&&confirm&&resource==0;
    require(call.calls==1 && c.confirms==(prompted?1:0) && c.changes==(allowed&&!prompted?1:0));
   }
  System.out.println("PASS GameAssist confirmation route, inherited capability, mismatched controller and 16 native gate combinations");
 }
}'''.replace('METHOD',method)
jdk=Path(os.environ['JAVA_HOME'])/'bin'
with tempfile.TemporaryDirectory(prefix='duo-diablo-') as temp:
    folder=Path(temp)
    java=folder/'DiabloTest.java'
    java.write_text(case,encoding='utf-8')
    subprocess.run([jdk/'javac','-encoding','UTF-8','-d',folder,java,source/'TargetReflection.java'],check=True)
    subprocess.run([jdk/'java','-cp',folder,'ls.augment.com.hook.DiabloTest'],check=True)
