"""Exercise liquid controls and production fold transitions without a phone or pump."""
from pathlib import Path
import subprocess
import tempfile

src=Path(__file__).resolve().parents[1]/"android/app/src/main/java/ls/augment/com"
editor=(src/"FeatureEditorController.java").read_text(encoding="utf8")
kit=(src/"UiKit.java").read_text(encoding="utf8")
body=editor[editor.index("private void buildLiquidControl()"):editor.index("private void buildFanControl()")]
choice=editor[editor.index("private static final class Choice"):editor.index("private static final class PositionControl")]
fold=kit[kit.index("void sync(boolean expandOnEnable)"):kit.index("void show(boolean expanded)")]
java=r"""
package ls.augment.com;
import java.util.*;
class TestLiquidEditor {
 static class View {
  static final int VISIBLE=0,GONE=8;int visibility;boolean enabled=true;
  void setEnabled(boolean e){enabled=e;}boolean isEnabled(){return enabled;}
  void setVisibility(int v){visibility=v;}void setAlpha(float x){}
 }
 static class LinearLayout extends View {void addView(Object a,Object b){}}
 static class TextView extends View {String value;void setText(String v){value=v;}}
 static class Button extends TextView {java.util.function.Consumer<View> click;
  void setOnClickListener(java.util.function.Consumer<View> cb){click=cb;}}
 static class Switch extends View {
  java.util.function.BiConsumer<Switch,Boolean> cb;boolean checked;
  void setOnCheckedChangeListener(java.util.function.BiConsumer<Switch,Boolean> next){cb=next;}
  boolean isChecked(){return checked;}
  void toggle(){if(enabled){checked=!checked;cb.accept(this,checked);}}
 }
 static class AdapterView<T> {
  interface OnItemSelectedListener{
   void onNothingSelected(AdapterView<?> v);
   void onItemSelected(AdapterView<?> v,View view,int index,long id);
  }
 }
 static class ArrayAdapter<T>{T[] data;ArrayAdapter(Object o,int r,T[] data){this.data=data;}}
 static class Spinner extends View {
  String[] items;int index;AdapterView.OnItemSelectedListener listener;
  void setContentDescription(String d){}void setAdapter(ArrayAdapter<String> a){items=a.data;}
  int getCount(){return items.length;}int getSelectedItemPosition(){return index;}
  void setSelection(int i){if(i<0||i>=items.length)throw new AssertionError();index=i;}
  void setOnItemSelectedListener(AdapterView.OnItemSelectedListener l){listener=l;}
  void choose(int i){if(enabled){setSelection(i);listener.onItemSelected(null,null,i,0);}}
 }
 static class ConfigSchema {static String LIQUID_FIXED_ENABLED="on", LIQUID_FIXED_LEVEL="level";}
 static class BuildConfig {static int VERSION_CODE=100;}
 static class RuntimeEnvironment {static int bootCount(Object o){return 10;}}
 static class Config {
  String receipt="",level="3"; String diagnostic(String key){return receipt;}String get(String k){return level;}
 }
 static class UiKit {
  static class Fold {
   boolean wasEnabled,accessibleWhileOff,expanded;Switch control;Button arrow=new Button();
   void show(boolean v){expanded=v;}
   // FOLD
  }
  int muted;
  Button textButton(String text){return new Button();}
  Spinner choiceSpinner(String title){return new Spinner();}
  TextView text(String t,int px,int color,boolean bold){return new TextView();}
  Object featureTitle(String title,String help){return title;}
  Object margins(int a,int b,int c,int d){return null;}Object wrap(){return null;}
 }
 // CHOICE
 final UiKit ui=new UiKit();final Config config=new Config();boolean loading;
 int saves,checks;
 Map<String,Switch> switches=new HashMap<>();Map<String,Choice> choices=new HashMap<>();
 List<UiKit.Fold> folds=new ArrayList<>();
 TextView liquidNotice;Button liquidFallback;String liquidCapability;
 LinearLayout featureCard(String key,String t,String d){switches.put(key,new Switch());return new LinearLayout();}
 LinearLayout settingsBody(LinearLayout card,String key,int gap){
  check(gap==0);UiKit.Fold fold=new UiKit.Fold();fold.control=switches.get(key);folds.add(fold);return new LinearLayout();
 }
 void toast(String msg){}void markDirty(){saves++;for(UiKit.Fold fold:folds)fold.sync(true);}
 // BODY
 void check(boolean condition){if(!condition)throw new AssertionError("check "+checks);checks++;}
 void test(){
  buildLiquidControl();Switch control=switches.get("on");Choice level=choices.get("level");
  UiKit.Fold fold=folds.get(0);Spinner selector=level.selector;
  check(!control.enabled&&!fold.expanded&&!selector.enabled);
  config.receipt="100/10/no_pump";refreshLiquidAvailability();check(!control.enabled&&liquidNotice.value.contains("未检测"));
  config.receipt="100/10/standard_unknown_driver";refreshLiquidAvailability();check(control.enabled&&selector.getCount()==3);
  check(liquidNotice.value.contains("尚未适配")&&!liquidNotice.value.contains("重试"));
  config.receipt="100/10/standard_retrying";refreshLiquidAvailability();
  check(liquidNotice.value.contains("自动重试")&&selector.getCount()==3&&saves==0);
  control.toggle();check(control.checked&&fold.expanded&&selector.enabled);
  selector.choose(0);check(level.selected.equals("1")&&saves==2);
  config.receipt="100/10/maximum";refreshLiquidAvailability();check(selector.getCount()==4&&selector.index==0&&saves==2);
  selector.choose(3);check(level.selected.equals("4")&&saves==3);
  fold.show(false);refreshLiquidAvailability();check(!fold.expanded&&control.checked);
  control.toggle();check(!fold.expanded&&!control.checked&&!selector.enabled&&level.selected.equals("4"));
  control.toggle();check(fold.expanded&&selector.index==3);
  int dirty=saves;
  config.receipt="100/10/standard_retrying";refreshLiquidAvailability();
  check(level.selected.equals("4")&&liquidNotice.value.contains("暂不可用")&&saves==dirty);
  config.receipt="100/10/maximum";refreshLiquidAvailability();
  check(selector.getCount()==4&&selector.index==3&&liquidNotice.value.isEmpty()&&saves==dirty);
  config.receipt="100/10/standard_proof_unavailable";refreshLiquidAvailability();check(liquidNotice.value.contains("暂不可用"));
  check(liquidNotice.value.contains("Root")&&liquidNotice.value.contains("重启风扇"));
  control.toggle();check(!control.enabled&&liquidFallback.visibility==View.VISIBLE);
  liquidFallback.click.accept(liquidFallback);check(level.selected.equals("3")&&selector.getCount()==3&&control.enabled);
  config.receipt="100/9/maximum";refreshLiquidAvailability();check(!control.enabled&&!fold.expanded);
  int count=saves;for(int i=0;i<100;i++)refreshLiquidAvailability();check(count==saves);
  System.out.println("Offline liquid editor: "+checks+" checks passed");
 }
 public static void main(String[] args){new TestLiquidEditor().test();}
}"""
java=java.replace("// CHOICE",choice).replace("// BODY",body).replace("// FOLD",fold)
java=java.replace("android.widget.","").replace("android.R.layout.simple_spinner_dropdown_item","1")
with tempfile.TemporaryDirectory() as tmp:
    path=Path(tmp)/"TestLiquidEditor.java"
    path.write_text(java,encoding="utf8")
    subprocess.run(["javac","--release","17","-encoding","UTF-8","-d",tmp,path,src/"LiquidCoolingPolicy.java"],check=True)
    subprocess.run(["java","-cp",tmp,"ls.augment.com.TestLiquidEditor"],check=True,timeout=20)
