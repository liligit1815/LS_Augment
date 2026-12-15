"""Production list processing with legacy predicates still active beside OperatorConfig."""
from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
parent = ROOT / 'tools/test-modern-fingerprint-runtime.py'
scope = {'__file__': str(parent)}
exec(parent.read_text(encoding='utf-8').split('with tempfile.TemporaryDirectory')[0], scope)
files = scope['files']
files['com/zte/fingerprint/theme/normal/ForceMatrixTen.java'] = '''package com.zte.fingerprint.theme.normal;
public class ForceMatrixTen {public String fingerprintStyleFlag="16";}'''
files['com/zte/fingerprint/theme/Legacy.java'] = '''package com.zte.fingerprint.theme;
import android.content.Context;
import java.util.*;
import ls.augment.com.hook.AugmentModule;
import com.zte.fingerprint.theme.normal.*;
public class Legacy {
 public static class Derived extends WutheringWaves {}
 public static class Foreign {public String fingerprintStyleFlag="16";}
 public static boolean isCustomizeForWutheringWaves(){return (Boolean)AugmentModule.dispatch(Legacy.class,"isCustomizeForWutheringWaves",new Class[]{},new Object[]{},()->false);}
 public static boolean isCustomizeForFighting(){return (Boolean)AugmentModule.dispatch(Legacy.class,"isCustomizeForFighting",new Class[]{},new Object[]{},()->false);}
 public static int isCustomizeForChisa(){return 0;}
 public boolean isCustomizeForLTY(){return false;}
 public static int mode;
 public static List<Object> nativeList;
 public static List<Object> getAllFpAnim(Context c){
  return (List<Object>)AugmentModule.dispatch(Legacy.class,"getAllFpAnim",new Class[]{Context.class},new Object[]{c},()->{
   Object first=switch(mode){case 1->new Derived();case 2->new Foreign();default->new ForceMatrixTen();};
   nativeList=List.of("base",first,new FlameCipher());return nativeList;});
 }
}'''
files['com/zte/fingerprint/theme/FingerprintAnimProcess.java'] = '''package com.zte.fingerprint.theme;
public class FingerprintAnimProcess extends Legacy{
 public static java.util.List<?> getAllFpAnim(String wrong){throw new AssertionError();}
}'''
files['com/fingerprint/sensorservice/utils/Utils.java'] = '''package com.fingerprint.sensorservice.utils;
import ls.augment.com.hook.AugmentModule;
public class Utils {
 public static boolean isCustomizeForFighting(){return (Boolean)AugmentModule.dispatch(Utils.class,"isCustomizeForFighting",new Class[]{},new Object[]{},()->false);}
 public static boolean isCustomizeForWutheringWaves(){return (Boolean)AugmentModule.dispatch(Utils.class,"isCustomizeForWutheringWaves",new Class[]{},new Object[]{},()->false);}
}'''
files['ls/augment/com/hook/TestModernFingerprint.java'] = '''package ls.augment.com.hook;
import android.content.Context;
import java.util.*;
import ls.augment.com.*;
import com.zte.fingerprint.theme.*;
import com.zte.fingerprint.theme.normal.*;
import com.fingerprint.sensorservice.utils.Utils;
public class TestModernFingerprint {
 static int checks;
 static void check(boolean ok,String what){checks++;if(!ok)throw new AssertionError(what);}
 public static void main(String[] args)throws Throwable{
  ClassLoader loader=TestModernFingerprint.class.getClassLoader();AugmentModule m=new AugmentModule();AugmentModule.active=m;
  CollabUnlockHook.install(m,loader,"com.zte.fingerprints");
  CollabUnlockHook.install(m,loader,"com.fingerprint.sensorservice");
  Context context=FeatureSettings.current;
  check(Legacy.getAllFpAnim(context)==Legacy.nativeList&&!Legacy.isCustomizeForWutheringWaves(),"native identity when disabled");
  for(String key:new String[]{CollabOptions.FP_CHISA,CollabOptions.FP_CHUN,CollabOptions.FP_FIGHTING,CollabOptions.FP_LTY,CollabOptions.FP_GOLD})FeatureSettings.set(key,true);
  check(FingerprintAnimProcess.isCustomizeForWutheringWaves()&&Legacy.isCustomizeForFighting(),"inherited legacy settings predicates");
  check(Utils.isCustomizeForWutheringWaves()&&Utils.isCustomizeForFighting(),"legacy service predicates");
  check(!m.hooks.containsKey(Legacy.class.getDeclaredMethod("isCustomizeForLTY"))&&!m.hooks.containsKey(Legacy.class.getDeclaredMethod("isCustomizeForChisa")),"wrong static or return type");
  check(!m.hooks.containsKey(FingerprintAnimProcess.class.getDeclaredMethod("getAllFpAnim",String.class)),"wrong list signature");
  for(int mode=0;mode<3;mode++){
   Legacy.mode=mode;
   List<Object> items=FingerprintAnimProcess.getAllFpAnim(context);
   check(Legacy.nativeList.size()==3,"unmodifiable native list remains intact");
   check(items.stream().filter(i->i instanceof WutheringWaves).count()==(mode==2?0:1),"replaced known matrix, retained subclass, protected unknown");
   check(items.stream().filter(i->"16".equals(OemHooks.field(i,"fingerprintStyleFlag"))).count()==1,"one shared 16");
   check(items.stream().filter(i->i instanceof Chisa).count()==1&&items.stream().filter(i->i instanceof LTYIPAnimation).count()==1,"missing native entries restored");
   check(items.stream().filter(i->i instanceof FightingVictoriousBuddha).count()==1,"Fighting backfilled");
   check(items.stream().filter(i->i instanceof FlameCipher).count()==2,"native 20 and independent golden");
   check(FeatureSettings.diagnostics.get("ls_augment_collab_fingerprint_list_runtime").equals(mode==2?"native_list_incomplete:WutheringWaves":"native_list_ready"),"accurate per-style diagnosis");
  }
  Legacy.mode=0;FightingVictoriousBuddha.invalid=true;
  var bad=Legacy.getAllFpAnim(context);
  check(bad.stream().noneMatch(x->x instanceof FightingVictoriousBuddha)&&bad.stream().anyMatch(x->x instanceof WutheringWaves),"bad artwork skips one style");
  check(FeatureSettings.diagnostics.get("ls_augment_collab_fingerprint_list_runtime").equals("native_list_incomplete:FightingVictoriousBuddha"),"no false complete for missing Fighting");
  check(FeatureSettings.diagnostics.get("ls_augment_collab_fingerprint_capabilities_runtime").contains("invalid_fingerprintDrawableId"),"precise resource diagnosis");
  Chisa.missing=true;
  check(Legacy.getAllFpAnim(context).stream().noneMatch(x->x instanceof Chisa),"creator returning null");
  check(FeatureSettings.diagnostics.get("ls_augment_collab_fingerprint_list_runtime").contains("FightingVictoriousBuddha,Chisa"),"both unavailable reported");
  check(m.errors.isEmpty(),"safe registration");
  System.out.println("PASS mixed fingerprint capabilities: "+checks+" checks");
 }
}'''
with tempfile.TemporaryDirectory(prefix='duo-fp-mixed-') as tmp:
    sources = []
    for name, source in files.items():
        path = Path(tmp) / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(source, encoding='utf-8')
        sources.append(str(path))
    subprocess.run(['javac', '-encoding', 'UTF-8', '-d', tmp, *sources], check=True)
    subprocess.run(['java', '-cp', tmp, 'ls.augment.com.hook.TestModernFingerprint'], check=True)
