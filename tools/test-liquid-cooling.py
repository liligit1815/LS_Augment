"""Exercise the actual hook, controller reflection, activation and readback offline."""
from pathlib import Path
import subprocess
import tempfile

root = Path(__file__).resolve().parents[1]
src = root / "android/app/src/main/java/ls/augment/com"
fixtures = {
"android.content.Context": """
public class Context {
 public static volatile android.os.Bundle proof;
 public static volatile boolean unavailable;
 public static volatile int calls;
 public Context getContentResolver(){return this;}
 public android.os.Bundle call(android.net.Uri uri,String method,Object a,Object b){
  if(!"liquid_driver_proof".equals(method)||!ls.augment.com.LiquidCoolingPolicy.PROFILE_REQUEST.equals(a)||b!=null)
    throw new AssertionError(method);
  calls++;
  if(unavailable)throw new IllegalArgumentException("provider not ready");
  return proof;
 }
}""",
"android.os.Handler": """
public class Handler {
 static java.util.List<Runnable> tasks=new java.util.concurrent.CopyOnWriteArrayList<>();
 static final Thread owner=Thread.currentThread();
 static final java.util.Queue<Runnable> posted=new java.util.concurrent.ConcurrentLinkedQueue<>();
 public void post(Runnable task){if(Thread.currentThread()==owner)task.run();else posted.add(task);}
 public static void pump(){Runnable r;while((r=posted.poll())!=null)r.run();}
 public void postDelayed(Runnable task,int ms){tasks.add(task);}
 public void removeCallbacks(Runnable task){tasks.remove(task);}
 public Looper getLooper(){return Looper.myLooper();}
 public static void drain(){for(Runnable task:tasks)if(tasks.remove(task))task.run();}
}""",
"android.os.Looper": "public class Looper {static Looper one=new Looper();public static Looper myLooper(){return one;}}",
"android.os.Bundle": """public class Bundle {
 private final java.util.Map<String,Object> data=new java.util.HashMap<>();
 public boolean getBoolean(String key){return Boolean.TRUE.equals(data.get(key));}
 public String getString(String key){return (String)data.get(key);}
 public String getString(String key,String other){return (String)data.getOrDefault(key,other);}
 public void putString(String key,String value){data.put(key,value);}
 public void putBoolean(String key,boolean value){data.put(key,value);}
}""",
"ls.augment.com.ProbeCases": """public class ProbeCases {
 public static android.os.Bundle proof(String evidence,boolean profiles){
  return check(evidence,0,false,true,false,false,profiles);
 }
 public static android.os.Bundle check(String out,int exit,boolean timeout,boolean complete,
                                        boolean failed,boolean truncated,boolean profiles){
  RootShell.CapturedOutput capture=new RootShell.CapturedOutput(out.getBytes(java.nio.charset.StandardCharsets.UTF_8),
        complete,failed,truncated);
  return LiquidCoolingProbe.classify(new RootShell.Result(exit,out,timeout,capture),profiles);
 }
}""",
"android.net.Uri": "public class Uri {public static Uri parse(String path){return new Uri();}}",
"android.provider.Settings": """public class Settings {public static class Global {
 public static String BOOT_COUNT="boot";public static int getInt(Object c,String k,int d){return 10;}
}}""",
"ls.augment.com.BuildConfig": "public class BuildConfig {public static final int VERSION_CODE=100;}",
"ls.augment.com.ConfigSchema": """public class ConfigSchema {
 public static String LIQUID_FIXED_ENABLED="on",LIQUID_FIXED_LEVEL="level";
}""",
"ls.augment.com.ConfigSnapshot": """public class ConfigSnapshot extends java.util.HashMap<String,String>{}""",
"com.zte.cooling.common.util.NubiaFeature": """public class NubiaFeature {
 public static boolean supported=true; public static boolean isSupportLiquidCooling(){return supported;}
}""",
"com.zte.cooling.common.util.Utils": """
public class Utils {
 public static String enable="0",speed="80";
 public static boolean turbo;
 public static int writes;
 public static String readNodeValue(String p){return p.endsWith("enable")?enable:speed;}
 public static void setNodeValue(String p,String value){
  if(!p.equals("/proc/driver/micropump/speed"))throw new AssertionError(p);
  writes++; speed=value;
 }
}""",
"com.zte.liquidcooling.LiquidCoolingData": """public class LiquidCoolingData {
 public static final String FLOW_SPEED_LOW_VALUE="60",FLOW_SPEED_MID_VALUE="70",FLOW_SPEED_HIGH_VALUE="80";
 public static final String NODE_PATH_LIQUID_COOLING_MICROPUMP_ENABLE="/proc/driver/micropump/enable";
 public static final String NODE_PATH_LIQUID_COOLING_MICROPUMP_SPEED="/proc/driver/micropump/speed";
}""",
"com.zte.liquidcooling.bean.LiquidCoolingState": """public class LiquidCoolingState {
 public boolean isTurboModeEnable(){return com.zte.cooling.common.util.Utils.turbo;}
}""",
"com.zte.liquidcooling.policy.LiquidCoolingControllerIml": """
import com.zte.cooling.common.util.Utils;
import com.zte.liquidcooling.bean.LiquidCoolingState;
import ls.augment.com.hook.LiquidCases;
public class LiquidCoolingControllerIml {
 public android.content.Context mContext=new android.content.Context();
 public android.os.Handler mHandler=new android.os.Handler();
 public LiquidCoolingState mCurrentState=new LiquidCoolingState();
 public String mCurrentFlowSpeed="fast";
 public boolean mCurrentLiquidCoolingEnable,mLastLiquidCoolingEnable,mShutDown;
 public boolean mismatch;
 public void start(){}
 private void updateLiquidCoolingState(){}
 private String getCurrentFlowSpeedValue(String mode){
  if(Utils.turbo)return "90";
  return "low".equals(mode)?(mismatch?"40":"60"):"mid".equals(mode)?"70":"80";
 }
 public void setFlowSpeed(){
  String answer=LiquidCases.select(this,getCurrentFlowSpeedValue(mCurrentFlowSpeed));
  Utils.setNodeValue("/proc/driver/micropump/speed",answer);
 }
 public void enable(boolean on){
  mCurrentLiquidCoolingEnable=on;
  if(on)setFlowSpeed();
  mLastLiquidCoolingEnable=on;Utils.enable=on?"1":"0";
 }
}""",
"ls.augment.com.hook.LiquidCases": """
import android.content.Context;
import com.zte.cooling.common.util.*;
import com.zte.liquidcooling.policy.LiquidCoolingControllerIml;
import ls.augment.com.*;
import ls.augment.com.LiquidCoolingPolicy.Driver;
import android.os.Handler;
import java.util.*;
class FeatureSettings {
 static ConfigSnapshot config=new ConfigSnapshot(); static Runnable listener;
 static volatile String capability="",state="",proof="";
 static Context from(Object ignored){return new Context();}
 static void diagnostic(Context c,String key,String value){
  if(key.equals(LiquidCoolingPolicy.CAPABILITY))capability=LiquidCoolingPolicy.capability(value,100,10);
  else if(key.equals(LiquidCoolingPolicy.PROOF))proof=value;
  else state=value;
 }
 static boolean addSnapshotListener(Context c,Runnable r){listener=r;return true;}
 static void removeSnapshotListener(Runnable r){if(r==listener)listener=null;}
 static ConfigSnapshot verifiedSnapshot(Context c){return config;}
}
class AugmentModule {
 record Chain(Object getThisObject,Object answer){Object proceed(){return answer;}}
 interface Interceptor {Object run(Chain chain);}
 static Map<String,Interceptor> hooks=new HashMap<>();
 String id;
 void deoptimize(Object m){}
 AugmentModule prepareFeatureHook(Object m,String name,boolean before){id=name;return this;}
 Object intercept(Interceptor i){hooks.put(id,i);return i;}
 void registerFeatureHook(Object o){}
 void logFeatureInfo(String msg){}
 void logFeatureError(String msg,Throwable t){}
}
public class LiquidCases {
 static int checks;
 static void eq(Object actual,Object expected){
  checks++;if(!Objects.equals(actual,expected))throw new AssertionError(checks+" "+actual+" != "+expected);
 }
 static class Child extends LiquidCoolingControllerIml{}
 static class Shadow extends Child{public int mHandler;}
 static class Missing {}
 static class Bad {public int setFlowSpeed(){return 0;}}
 public static String select(Object c,String value){
  return (String)AugmentModule.hooks.get("liquid.flow_speed").run(new AugmentModule.Chain(c,value));
 }
 static void attach(Object c){AugmentModule.hooks.get("liquid.controller_start").run(new AugmentModule.Chain(c,null));}
 static void save(boolean on,int level){
  FeatureSettings.config.put("on",on?"1":"0");FeatureSettings.config.put("level",""+level);
  if(FeatureSettings.listener!=null)FeatureSettings.listener.run();
 }
 static void waitFor(String state)throws Exception{
  for(int n=0;n<500;n++){Handler.pump();if(state.equals(FeatureSettings.capability))break;Thread.sleep(5);}
  eq(FeatureSettings.capability,state);
 }
 public static void main(String[] args)throws Exception{
  String id="040000001400000003000000474e55003e3e001fa61202be18ba3b7379dd0cd2ca77de69";
  String sha="1c9899c6c5ced65fa84fc6d81cadbcf53b68c5f96cfc48f03c3bb2c8cae6e940";
  String id16="040000001400000003000000474e55007b54f81e2f849488acd670b94056b4804d0955b0";
  String sha16="d69c7064b850493998d0a203fc6f34c4455ae02e1d7939965dcb5e38aac92e2b";
  String id27="040000001400000003000000474e5500d99d5500dda8d94ef93884cb670a29555ca99b08";
  String sha27="9c9ca020eee497fb7c238fb3fe07a2f93a49e1751a392d6a22b21b4b4de819c4";
  String proof27=id27+"\\n"+sha27,proof29=id+"\\n"+sha;
  eq(LiquidCoolingPolicy.driver(proof29),Driver.STEPS_29);
  eq(LiquidCoolingPolicy.driver(id16+"\\n"+sha+"\\n"+sha16),Driver.STEPS_29);
  eq(LiquidCoolingPolicy.driver(proof27),Driver.STEPS_27);
  eq(LiquidCoolingPolicy.driver(id27+("\\n"+sha).repeat(5)+"\\n"+sha27),Driver.STEPS_27);
  eq(LiquidCoolingPolicy.driver(id27+("\\n"+sha27).repeat(7)),Driver.UNKNOWN);
  eq(LiquidCoolingPolicy.driver(id27+"\\r\\n"+sha+"\\r\\n"+sha27),Driver.STEPS_27);
  for(String badProof:List.of("",id+"\\n"+sha16,id27+"\\n"+sha16,id16+"\\n"+sha27,
        "unknown\\n"+sha,proof27+"\\nbad",id27+"\\n"+sha27.substring(1),id27))
    eq(LiquidCoolingPolicy.driver(badProof),Driver.UNKNOWN);
  eq(ProbeCases.proof(proof29,false).getBoolean("verified"),true);
  eq(ProbeCases.proof(proof29,false).getString("evidence"),null);
  eq(ProbeCases.proof(proof27,false).getBoolean("verified"),false);
  eq(ProbeCases.proof(proof27,true).getString("evidence"),proof27);
  eq(ProbeCases.proof(id27+"\\n"+sha,true).getString("state"),"unknown_driver");
  eq(ProbeCases.proof(id27,true).getString("state"),"proof_unavailable");
  eq(ProbeCases.check(proof27,0,true,true,false,false,true).getString("reason"),"root_timeout");
  for(int i=0;i<3;i++){
    eq(ProbeCases.check(proof27,21+i,false,true,false,false,true).getString("reason"),
       List.of("pump_nodes_unreadable","build_id_unreadable","module_unreadable").get(i));
    eq(ProbeCases.check(proof27,0,false,i!=0,i==1,i==2,true).getString("reason"),"incomplete_proof");
  }
  eq(LiquidCoolingPolicy.capability("100/9/maximum",100,10),"");
  eq(LiquidCoolingPolicy.capability("99/10/maximum",100,10),"");
  for(Driver d:Driver.values()){
   eq(LiquidCoolingPolicy.matches("70","68",d),d==Driver.STEPS_29);
   eq(LiquidCoolingPolicy.matches("70","70",d),true);
   eq(LiquidCoolingPolicy.matches("90","89",d),false);
   eq(LiquidCoolingPolicy.target(4,d),d.verified()?"90":"");
   eq(LiquidCoolingPolicy.target(5,d),"");
  }
  eq(FanMembers.method(Child.class,"start",void.class,false).getDeclaringClass(),LiquidCoolingControllerIml.class);
  try{FanMembers.field(Shadow.class,"mHandler",android.os.Handler.class);throw new AssertionError();}catch(NoSuchFieldException expected){checks++;}
  for(Class<?> invalid:List.of(Bad.class,Missing.class))try{
   FanMembers.method(invalid,"setFlowSpeed",void.class,false);throw new AssertionError();
  }catch(NoSuchMethodException expected){checks++;}
  var module=new AugmentModule();ClassLoader loader=LiquidCases.class.getClassLoader();
  NubiaFeature.supported=false;
  eq(LiquidCoolingHook.install(module,loader),0);eq(FeatureSettings.capability,"no_pump");eq(Utils.writes,0);
  NubiaFeature.supported=true;
  if(args[0].equals("reject")){
   eq(LiquidCoolingHook.install(module,loader),0);eq(FeatureSettings.capability,"contract_missing");
   eq(AugmentModule.hooks.isEmpty(),true);eq(Utils.writes,0);return;
  }
  eq(LiquidCoolingHook.install(module,loader),2);
  var bad=new Child();bad.mismatch=true;attach(bad);eq(FeatureSettings.capability,"mapping_unknown");
  Context.proof=ProbeCases.proof(id27+"\\n"+sha,true);
  var old=new LiquidCoolingControllerIml();attach(old);waitFor("standard_unknown_driver");
  Handler.drain();eq(Context.calls,1);
  save(true,4);eq(Utils.writes,0);old.enable(true);eq(Utils.speed,"80");
  save(true,1);eq(Utils.speed,"60");old.enable(false);int off=Utils.writes;
  save(true,3);save(false,3);eq(Utils.writes,off);eq(Utils.enable,"0");
  Context.proof=ProbeCases.proof(proof29,true);var c=new Child();attach(c);waitFor("maximum");
  save(true,4);eq(Utils.writes,off);c.enable(true);eq(Utils.speed,"90");
  android.os.Handler.drain();eq(FeatureSettings.state,"confirmed_speed=90");
  for(int i=1;i<=4;i++){save(true,i);eq(Utils.speed,""+(50+i*10));}
  c.mCurrentFlowSpeed="low";c.setFlowSpeed();eq(Utils.speed,"90");
  save(false,4);eq(Utils.speed,"60");eq(Utils.enable,"1");
  save(true,2);eq(Utils.speed,"70");Utils.speed="68";Handler.drain();eq(FeatureSettings.state,"confirmed_speed=68");
  if(args[0].equals("turbo")){
   Utils.turbo=true;c.setFlowSpeed();eq(Utils.speed,"90");
   save(true,3);eq(Utils.speed,"90");Utils.turbo=false;c.setFlowSpeed();eq(Utils.speed,"80");
  }else{
   eq(select(c,"90"),"90");eq(FeatureSettings.capability,"mapping_changed");
   c=new Child();c.mCurrentFlowSpeed="low";attach(c);waitFor("maximum");c.enable(true);
  }
  c.mShutDown=true;int stop=Utils.writes;save(true,1);eq(Utils.writes,stop);
  c.mShutDown=false;save(true,4);eq(Utils.speed,"90");
  Utils.speed="17";android.os.Handler.drain();eq(FeatureSettings.capability,"readback_mismatch");
  eq(Utils.speed,"60");c.setFlowSpeed();eq(Utils.speed,"60");
  c.enable(false);save(false,3);
  var fresh=new Child();fresh.mCurrentFlowSpeed="low";
  Context.unavailable=true;attach(fresh);waitFor("standard_retrying");
  eq(FeatureSettings.proof.contains("reason=provider_unavailable;nextRetryMs=3000"),true);
  Runnable listener=FeatureSettings.listener;
  save(true,4);fresh.enable(true);eq(Utils.speed,"60");
  Context.unavailable=false;Context.proof=ProbeCases.proof(proof27,true);
  Handler.drain();waitFor("maximum");eq(Utils.speed,"90");eq(FeatureSettings.listener,listener);
  Handler.drain();eq(FeatureSettings.state,"confirmed_speed=90");
  save(true,2);Handler.drain();eq(FeatureSettings.state,"confirmed_speed=70");
  save(true,3);save(true,2);Utils.speed="68";Handler.drain();
  eq(FeatureSettings.capability,"readback_mismatch");eq(Utils.speed,"60");eq(FeatureSettings.listener,null);
  fresh.enable(false);save(true,4);
  var restart=new Child();Context.proof=ProbeCases.check("",23,false,true,false,false,true);
  int calls=Context.calls;attach(restart);waitFor("standard_retrying");
  for(int ms:new int[]{3000,12000,45000,120000}){
   eq(FeatureSettings.proof.endsWith("reason=module_unreadable;nextRetryMs="+ms),true);
   FeatureSettings.capability="";Handler.drain();waitFor(ms==120000?"standard_proof_unavailable":"standard_retrying");
  }
  Handler.drain();eq(Context.calls-calls,5);restart.enable(true);eq(Utils.speed,"80");
  Context.proof=ProbeCases.proof(proof27,true);attach(restart);waitFor("maximum");eq(Utils.speed,"90");
  restart.enable(false);save(false,3);
  Context.proof=ProbeCases.proof(proof29,true);Context.proof.putString("evidence",proof27+"\\nbad");
  attach(new Child());waitFor("standard_retrying");
  eq(FeatureSettings.proof.contains("reason=invalid_evidence"),true);
  int before=Context.calls;Context.proof=ProbeCases.proof(proof27,true);attach(new Child());waitFor("maximum");
  Handler.drain();eq(Context.calls,before+1);
  var legacy=new Child();legacy.mCurrentFlowSpeed="low";Context.unavailable=true;
  attach(legacy);waitFor("standard_retrying");save(true,2);legacy.enable(true);eq(Utils.speed,"70");
  Context.unavailable=false;Context.proof=ProbeCases.proof(proof29,true);
  Utils.speed="68";Handler.drain();eq(Utils.speed,"60");
  waitFor("maximum");eq(Utils.speed,"70");Utils.speed="68";Handler.drain();
  eq(FeatureSettings.state,"confirmed_speed=68");legacy.enable(false);
  Utils.enable="";attach(new Child());eq(FeatureSettings.capability,"enable_unreadable");
  System.out.println("Liquid controller offline ("+args[0]+"): "+checks+" checks passed");
 }
}"""
}

with tempfile.TemporaryDirectory() as tmp:
    work=Path(tmp)
    sources=[src/"LiquidCoolingPolicy.java",src/"LiquidCoolingProbe.java",src/"RootShell.java",
             src/"hook/LiquidCoolingHook.java",src/"hook/FanMembers.java"]
    for name, body in fixtures.items():
        package, cls = name.rsplit(".",1)
        path = work/(cls+".java")
        path.write_text("package "+package+";\n"+body,encoding="utf8")
        sources.append(path)
    subprocess.run(["javac","-encoding","UTF-8","--release","17","-d",work,*sources],check=True)
    def exercise(kind):
        subprocess.run(["java","-cp",work,"ls.augment.com.hook.LiquidCases",kind],check=True,timeout=20)
    exercise("turbo")
    # Same three-speed resolver and state API, but no turbo flag. Recompile only the bean.
    flags = ("isCalling", "isGameSceneEnable", "isManualEnable", "isPCGame",
             "isQuickChargingEnable", "isRunningEnable", "isScreenUnlocked")
    legacy = "private String flowSpeed; public String getFlowSpeed(){return flowSpeed;}\n" + "".join(
        f"private boolean {name}; public boolean {name}(){{return {name};}}\n" for name in flags)
    def state(members, kind):
        path=work/"LiquidCoolingState.java"
        path.write_text("package com.zte.liquidcooling.bean; public class LiquidCoolingState {"
                        +members+"}", encoding="utf8")
        subprocess.run(["javac","--release","17","-d",work,path],check=True)
        exercise(kind)
    state(legacy,"legacy")
    state(legacy+"public int isTurboModeEnable(){return 1;}","reject")
    state(legacy+"private boolean boost;","reject")
    state(legacy.replace("boolean isPCGame()", "boolean other()"),"reject")
    state("", "reject")
    print("Unknown state and mismatched signatures retained native control")
