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
 static class Standard {
  private final Context r=FeatureSettings.context;
  int confirms,changes,checks;
  boolean allowed=true;
  private void F0(Runnable action){confirms++;}
  private void X(){}
  public boolean Q(boolean enabled){checks++;return allowed;}
  public void C0(String pkg,boolean enter,boolean confirm){
   if(enter&&!Q(true))return;
   if(enter&&confirm){F0(()->changes++);return;}
   changes++;
  }
 }
 static class CompactChild extends Standard {}
 static class Mixed extends Controller {public void C0(String p,boolean e,boolean c){} }
 static class Legacy {int dismiss,shown; private void X(){dismiss++;} private void F0(Runnable r){shown++;}}
 static class WrongContext { Object r;public void C0(String p,boolean e,boolean c){} private void F0(Runnable r){} private void X(){} public boolean Q(boolean b){return b;} }
 static class Partial { public void C0(String pkg,boolean enter,boolean confirm){} private void F0(Runnable action){} }
 static class Wrong { public void C0(String p,boolean e,boolean c){} private void F0(Runnable r){}
  private void X(){} public static boolean Q(boolean b){return true;} }

 static class Unknown {void k0(String p,boolean e,boolean c){}void n0(Runnable r){}boolean canSetPerformanceMode(boolean b){return b;}}
 static class Context {int resource=1;Context getResources(){return this;}int getIdentifier(String n,String t,String p){
  return p.equals("cn.nubia.gameassist")&&((n.equals("game_assist_biablo_mode_dialog")&&t.equals("layout"))||
    (t.equals("string")&&(n.equals("biablo_mode_dialog_title")||n.equals("biablo_mode_dialog_content2"))))?resource:0;}}
 static class FeatureSettings {static Context context=new Context();static Context from(Object owner){return context;}static void diagnostic(Context c,String k,String value){}}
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
  DiabloTest test=new DiabloTest();test.PERFORMANCE=Unknown.class.getName();test.installDiabloConfirmation();require(test.misses>=1 && test.hook==null);
  test.PERFORMANCE=Child.class.getName();test.installDiabloConfirmation();require(test.hook!=null);
  for(boolean enter:new boolean[]{true,false})for(boolean confirm:new boolean[]{true,false})
   for(boolean allowed:new boolean[]{true,false})for(int resource:new int[]{0,1}){
    Child c=new Child();c.allowed=allowed;FeatureSettings.context.resource=resource;
    Chain call=test.new Chain(c,new Object[]{"game",enter,confirm});test.hook.run(call);
    boolean prompted=allowed&&enter&&confirm&&resource==0;
    require(call.calls==1 && c.confirms==(prompted?1:0) && c.changes==(allowed&&!prompted?1:0));
   }
  for(Class<?> bad : new Class<?>[]{Partial.class,Wrong.class,WrongContext.class}){
   test=new DiabloTest();test.PERFORMANCE=bad.getName();test.installDiabloConfirmation();require(test.hook==null);
  }
  test=new DiabloTest();test.PERFORMANCE=CompactChild.class.getName();test.installDiabloConfirmation();
  require(test.hook!=null && "C0".equals(test.target.getName()));
  for(boolean enter:new boolean[]{true,false})for(boolean confirm:new boolean[]{true,false})
   for(boolean allowed:new boolean[]{true,false})for(int resource:new int[]{0,1}){
    CompactChild c=new CompactChild();c.allowed=allowed;FeatureSettings.context.resource=resource;
    Chain call=test.new Chain(c,new Object[]{"game",enter,confirm});test.hook.run(call);
    boolean prompted=allowed&&enter&&confirm&&resource==0;
    require(c.checks==(enter?1:0) && call.calls==1 && c.confirms==(prompted?1:0) && c.changes==((!enter||allowed&&!prompted)?1:0));
   }
  test=new DiabloTest();test.PERFORMANCE=Mixed.class.getName();test.installDiabloConfirmation();
  require(test.hook!=null&&"k0".equals(test.target.getName()));
  test=new DiabloTest();test.PERFORMANCE=Legacy.class.getName();test.installDiabloConfirmation();
  require(test.hook!=null&&"F0".equals(test.target.getName()));
  Legacy legacy=new Legacy();int[] runs={0};
  for(int resource:new int[]{0,1}){
   FeatureSettings.context.resource=resource;
   Chain call=test.new Chain(legacy,new Object[]{(Runnable)()->runs[0]++});test.hook.run(call);
   require(call.calls==1-resource&&legacy.dismiss==resource&&runs[0]==resource&&legacy.shown==1);
  }
  System.out.println("PASS two OEM entries, legacy fallback, mixed and incomplete controllers and 32 native gate combinations");
 }
}'''.replace('METHOD',method)
jdk=Path(os.environ['JAVA_HOME'])/'bin'
with tempfile.TemporaryDirectory(prefix='duo-diablo-') as temp:
    folder=Path(temp)
    java=folder/'DiabloTest.java'
    java.write_text(case,encoding='utf-8')
    subprocess.run([jdk/'javac','-encoding','UTF-8','-d',folder,java,source/'TargetReflection.java',source/'HookCompatibility.java'],check=True)
    subprocess.run([jdk/'java','-cp',folder,'ls.augment.com.hook.DiabloTest'],check=True)
