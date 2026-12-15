"""Use real grid eligibility, bounds walker, VPN painter guard and capacity latch.
Synthetic Android Views, mock resource geometry, no device or injected changes."""
from pathlib import Path
import tempfile,subprocess
root=Path(__file__).resolve().parents[1]
hook=root/'android/app/src/main/java/ls/augment/com/hook'
def block(s,label):
 start=s.index(label);e=s.index('{',start)+1;d=1
 while d:
  d+=(s[e]=='{')-(s[e]=='}');e+=1
 return s[start:e]
def src(name):return (hook/(name+'.java')).read_text(encoding='utf8')
def run():
 p=root/'tools/test-statusbar-content-bounds.py'
 harness=p.read_text(encoding='utf8'); env={'__file__':str(p)}
 exec(harness[:harness.index('with tempfile.TemporaryDirectory')],env)
 files=env['SOURCES'];pkg='ls/augment/com/hook/'
 grid=src('StatusBarGridHook');v=src('VpnIconHook');layout=src('StatusBarIconLayoutHook')
 files['android/view/View.java']=files['android/view/View.java'].replace('public class View {','''public class View {
 public int layouts,delayed;public void postInvalidateDelayed(long delay){delayed++;}public int getPaddingRight(){return 0;}public void requestLayout(){layouts++;}
 public final ViewTreeObserver vto=new ViewTreeObserver();public ViewTreeObserver getViewTreeObserver(){return vto;}''')
 files['android/view/ViewTreeObserver.java']='''package android.view;
 public class ViewTreeObserver {public interface OnGlobalLayoutListener{void onGlobalLayout();}public boolean isAlive(){return true;}
 public OnGlobalLayoutListener listener;public void addOnGlobalLayoutListener(OnGlobalLayoutListener l){listener=l;}
 public void removeOnGlobalLayoutListener(OnGlobalLayoutListener l){if(listener==l)listener=null;}}'''
 files['android/content/res/Resources.java']=files['android/content/res/Resources.java'].replace('class Resources {','class Resources {public float density=1;public Resources getDisplayMetrics(){return this;}')
 files[pkg+'StatusBarAssetsHook.java']='''package ls.augment.com.hook;import android.view.View;
 class StatusBarAssetsHook {static boolean hiddenByPolicy(View v){return false;}static boolean isHidden(View v,String key){return false;}
 boolean current=false;static StatusBarAssetsHook layoutRendering(View v){return new StatusBarAssetsHook();}}'''
 files[pkg+'VpnIconHook.java']='''package ls.augment.com.hook;
 import android.view.*;import android.graphics.*;import android.widget.*;
 class VpnIconPainter{boolean isReady(){return true;}static float VIEWPORT_SIZE=18;static void inkBounds(RectF r){r.set(.95f,.95f,17.05f,17.05f);}}
 class VpnIconHook{
 static final VpnIconPainter painter=new VpnIconPainter();
 static boolean style;static boolean selected(View v){return style;}
 static Object field(View v,String name){try{return v.getClass().getField(name).get(v);}catch(Exception e){return null;}}
 '''+'\n'.join(block(v,k) for k in ['private static boolean isVpn(','private static boolean eligible(','static Rect contentBounds('])+'''
 static boolean paints(View v){return eligible(v);}
 }'''
 files[pkg+'StatusBarSlotFilter.java']=src('StatusBarSlotFilter')
 files[pkg+'OemHooks.java']='package ls.augment.com.hook;import java.lang.reflect.*;class OemHooks {'+block(src('OemHooks'),'static Method exactMethod(')+'}'
 files[pkg+'StatusBarNativeIconHook.java']='package ls.augment.com.hook;class StatusBarNativeIconHook {static boolean supportsCapacity(android.view.View v){return false;}}'
 orig=files[pkg+'StatusBarIconLayoutHook.java'].replace('static boolean systemContainer(android.view.ViewGroup g){return false;}static boolean nativeHidden(View child){return false;}','')
 files[pkg+'StatusBarIconLayoutHook.java']=orig.replace('class StatusBarIconLayoutHook {','''class StatusBarIconLayoutHook {
 static void slotFailure(View v,String missing){}
 static String semanticId(View v){return "vpn";}
 static Object field(Object v,String name){try{return v.getClass().getField(name).get(v);}catch(Exception e){throw new RuntimeException(e);}}
 static Object invoke(Object v,String name){try{return v.getClass().getMethod(name).invoke(v);}catch(Exception e){throw new RuntimeException(e);}}
 '''+block(layout,'static Method slotLayoutMethod(')+block(layout,'static boolean systemContainer(')+block(layout,'static boolean nativeHidden(')+block(layout,'static boolean eligible(')+'\n'+block(layout,'static boolean eligibleForPlacement(')+'\n').replace('import android.view.View;','import android.view.View;import android.view.ViewGroup;import java.lang.reflect.Method;')
 # Use the original grid loop up to and including its non-empty bounds test.
 start=grid.index('for(ViewGroup group:sources)for(int i=0;i<group.getChildCount();i++){',grid.index('int max=id.equals("notifications")'))
 end=grid.index('if(!showItem(id)',start)
 piece=grid[start:end]
 assert 'StatusBarIconLayoutHook.eligibleForPlacement(group,child)' in piece and 'Rect ink=iconBounds(child);' in piece
 a=layout.index('List<String> exclusions=excluded(parent,')
 z=layout.index('}));count++;',a)
 exclusion=layout[a:z]
 methods='\n'.join(block(grid,marker) for marker in ['void clearRejectedCapacity(','boolean holdRejectedCapacity(','final class PackingCapacityBlock','void resetNativeIconCapacity(','boolean syncNativeIconCapacity('])
 files[pkg+'TestStatusBarContentBounds.java']='''package ls.augment.com.hook;
 import android.graphics.*;import android.graphics.drawable.Drawable;import android.view.*;import android.widget.*;import java.util.*;
 public final class TestStatusBarContentBounds {
  public static class StatusIconContainer extends ViewGroup{public Set<String> mIgnoredSlots=new HashSet<>();}
  public static class Icon extends ImageView {
   public String mSlot="vpn";public float mIconAppearAmount;public int mVisibleState;public boolean nativeVisible=true,blocked;
   public String getSlot(){return mSlot;} public boolean isIconVisible(){return nativeVisible;} public boolean isIconBlocked(){return blocked;}
   public int getVisibleState(){return mVisibleState;}
  }
  static class Geometry {float alpha;Geometry(View v){alpha=v.getAlpha();}void mark(View v){}}
  Geometry own(View v){return new Geometry(v);}boolean isNativeNetwork(View v){return false;}boolean isConnectivity(View v){return false;}
  boolean usingConnectivityIcon(){return false;} Set<View> circleNative=new HashSet<>();
  static class Spec{boolean visible=false;Spec get(String key){return this;}} Spec spec=new Spec();
  static class RedMagicSystemUiHook{static boolean isCollapsedSignal(View v){return false;}static float stackedSignalRowHeight(View v){return 0;}
    static void prepareStackedGrid(View v,float scale){}}
  static class StatusBarWifiAssetSpacingHook{static void prepareGrid(View v,float scale){}}
  static class Item{int size=0;}
  Map<View,Rect> contentBounds=new IdentityHashMap<>();
  '''+block(grid,'Rect iconBounds(View view)')+'''
  int accepted(StatusIconContainer parent){
    List<ViewGroup> sources=List.of(parent);String id="system_icons";Set<View> retainedHints=null;int n=0;float size=24;Item item=new Item();
    '''+piece+'''
    }
    return n;
  }
  static class SystemClock {static long now;static long uptimeMillis(){return now;}}
  static class VendorContainer extends StatusIconContainer {}
  static class AccessBase {private final List<String> mIgnoredSlots=List.of("time");boolean mNeedsUnderflow=true;}
  static class AccessChild extends AccessBase {}
  static class AccessSet {Set<String> mIgnoredSlots=Set.of("time");boolean mNeedsUnderflow=true;}
  static class TypedSerials {List<Integer> mIgnoredSlots=new ArrayList<>();}
  static class RawSerials {List mIgnoredSlots=List.of(7);}
  static class Unrelated {Object mIgnoredSlots=List.of("vpn");}
  static class VendorParent extends ViewGroup {void onMeasure(int w,int h){} void calculateIconTranslations(){}}
  static class VendorChild extends VendorParent {int calculateIconTranslations(int overload){return 0;}}
  static class Unsupported extends ViewGroup {static void onMeasure(int w,int h){} int calculateIconTranslations(){return 1;}}
  static class Invalid {static int getVisibleState(){return 2;}long mVisibleState=2;String mIgnoredSlots="vpn";boolean mNeedsUnderflow=true;}
  static class FieldOnly {private int mVisibleState=2;}
  static class Throwing extends FieldOnly {int getVisibleState(){throw new IllegalStateException();}}
  static class Parent extends ViewGroup{Collection<?> mIgnoredSlots;boolean mNeedsUnderflow=true;}
  Parent parent=new Parent();String name="onMeasure";
  void slotFailure(Parent p,String missing){throw new AssertionError(missing);}
  List<String> excluded(Parent v,boolean measuring){return List.of("vpn");} // an actual exclusion has been requested
  boolean fitsOriginalBounds(Parent p){return true;}
  void applyNativeInsets(Parent p){}
  class Chain{Object proceed(){if(parent.mNeedsUnderflow==name.equals("calculateIconTranslations"))throw new AssertionError("underflow");
   return parent.mIgnoredSlots.contains("vpn");}}
  Chain chain=new Chain();
  Object exclusionDuringLayout(){
   '''+exclusion+'''
  }
  void exclusionProbe(){
    for(String m:List.of("onMeasure","calculateIconTranslations")){
      var method=StatusBarIconLayoutHook.slotLayoutMethod(VendorChild.class,m);
      if(method==null||method.getDeclaringClass()!=VendorParent.class||
         StatusBarIconLayoutHook.slotLayoutMethod(Unsupported.class,m)!=null||
         StatusBarIconLayoutHook.slotLayoutMethod(Object.class,m)!=null||
         StatusBarIconLayoutHook.slotLayoutMethod(ViewGroup.class,m)!=null)
          throw new AssertionError("wrong method signature or owner: "+m);
    }
    for(String type:List.of("List","Set"))for(String method:List.of("onMeasure","calculateIconTranslations")){
      name=method;Collection<?> before=type.equals("List")?new ArrayList<>(List.of("unrelated")):new HashSet<>(List.of("unrelated"));
      parent.mIgnoredSlots=before;
      boolean present=(Boolean)exclusionDuringLayout();
      System.out.println("host="+type+" method="+method+" requestedExclusionPresent="+present+" restored="+(before==parent.mIgnoredSlots));
      if(!present||before!=parent.mIgnoredSlots||before.size()!=1||!parent.mNeedsUnderflow)throw new AssertionError("collection contract");
    }
    AccessChild child=new AccessChild();List<String> original=((AccessBase)child).mIgnoredSlots;
    try(StatusBarSlotFilter outer=StatusBarSlotFilter.apply(child,List.of("vpn","vpn"))){
      outer.clearUnderflow();
      if(!outer.applied()||child.mNeedsUnderflow||!((AccessBase)child).mIgnoredSlots.equals(List.of("time","vpn")))throw new AssertionError("inherited");
      try(StatusBarSlotFilter inner=StatusBarSlotFilter.apply(child,List.of("alarm"))){
        inner.clearUnderflow();
        if(((AccessBase)child).mIgnoredSlots.size()!=3)throw new AssertionError("nested");
      }
      if(((AccessBase)child).mIgnoredSlots.size()!=2||child.mNeedsUnderflow)throw new AssertionError("nested restore");
      throw new IllegalArgumentException("OEM");
    }catch(IllegalArgumentException expected){}
    if(((AccessBase)child).mIgnoredSlots!=original||!child.mNeedsUnderflow)throw new AssertionError("restore");
    AccessSet set=new AccessSet();Set<String> old=set.mIgnoredSlots;
    try(StatusBarSlotFilter f=StatusBarSlotFilter.apply(set,List.of("vpn"))){
      if(!f.applied()||!set.mIgnoredSlots.equals(Set.of("time","vpn"))||old.size()!=1)throw new AssertionError("set");
    }
    if(set.mIgnoredSlots!=old)throw new AssertionError("restore set");
    Invalid wrong=new Invalid();
    for(Object invalid:List.of(wrong,new Object(),new TypedSerials(),new RawSerials(),new Unrelated()))try(StatusBarSlotFilter f=StatusBarSlotFilter.apply(invalid,List.of("vpn"))){
      f.clearUnderflow();if(f.applied()||f.failure()==null||!wrong.mNeedsUnderflow)throw new AssertionError("missing field");
    }
    if(StatusBarSlotFilter.visibleState(wrong)!=null||StatusBarSlotFilter.visibleState(new Object())!=null||
       StatusBarSlotFilter.visibleState(new FieldOnly())!=2||StatusBarSlotFilter.visibleState(new Throwing())!=2)throw new AssertionError("state capability");
  }
  ViewGroup root=new ViewGroup();StatusIconContainer container=new VendorContainer();
  PackingCapacityBlock packingCapacityBlock;String trialClockCapacity=null,input="fixed";Boolean nativeCapacityOwner;View nativeCapacityContainer;
  boolean owned;View findClass(ViewGroup v,String name){return container;}boolean ownsSystemIconCapacity(View v){return owned;}
  String nativeCapacityInputs(){return input;}String nativeCapacityInputs(String ignored){return input;}
  boolean nativeLayoutPending(View v){return false;}String nativeCapacityShape(){return "constant";}
  '''+methods+'''
  int simulate(boolean fluctuates){
    clearRejectedCapacity();resetNativeIconCapacity();container.layouts=0;owned=false;int blocked=0,attempts=0;
    for(int frame=0;frame<120;frame++){
      // Force the external packing algorithm to reject for each new input. Native geometry stays fixed.
      SystemClock.now+=17;input=fluctuates?"left-"+(frame%2):"fixed";
      if(root.vto.listener!=null)root.vto.listener.onGlobalLayout();
      if(!holdRejectedCapacity()){attempts++;packingCapacityBlock=new PackingCapacityBlock();}
      if(!syncNativeIconCapacity())blocked++;
    }
    System.out.println("model=constant_rejection input="+(fluctuates?"alternating":"fixed")+" attempts="+attempts+" notReady="+blocked+"/120 requestLayouts="+container.layouts);
    if(attempts>(fluctuates?8:1)||container.layouts!=attempts)throw new AssertionError("unbounded retry");
    return blocked;
  }
  public static void main(String[] args){
    TestStatusBarContentBounds t=new TestStatusBarContentBounds();Icon icon=new Icon();StatusIconContainer row=t.container;
    Drawable d=new Drawable();d.setBounds(0,0,24,24);icon.setImageDrawable(d);icon.layout(0,0,24,24);row.addView(icon);
    for(boolean style:new boolean[]{false,true})for(int state:new int[]{0,1,2}){
     VpnIconHook.style=style;icon.mVisibleState=state;icon.mIconAppearAmount=state==0?1:0;
     int count=t.accepted(row);boolean selective=StatusBarIconLayoutHook.eligibleForPlacement(row,icon);
     boolean ring=VpnIconHook.paints(icon);int width=StatusBarContentBounds.of(icon).width();
     System.out.println("style="+(style?"ring":"native")+" state="+state+" amount="+icon.mIconAppearAmount+" fullGridCount="+count+" selective="+selective+" ringDraw="+ring+" bounds="+width);
     if((StatusBarContentBounds.of(row).width()>0)!=(state!=2))throw new AssertionError("group bounds");
     if(count!=(state!=2?1:0)||selective!=(state!=2)||ring!=(state==0&&style)||width<=0)throw new AssertionError("eligibility mismatch");
    }
    icon.mVisibleState=0;icon.mIconAppearAmount=1;VpnIconHook.style=false;
    icon.blocked=true;if(t.accepted(row)!=0)throw new AssertionError("blocked");icon.blocked=false;
    row.mIgnoredSlots.add("vpn");if(t.accepted(row)!=0)throw new AssertionError("ignored");row.mIgnoredSlots.clear();
    icon.setAlpha(0);if(t.accepted(row)!=0)throw new AssertionError("alpha");icon.setAlpha(1);
    icon.nativeVisible=false;if(t.accepted(row)!=0)throw new AssertionError("data hidden");icon.nativeVisible=true;
    d.setBounds(0,0,0,0);if(t.accepted(row)!=0)throw new AssertionError("empty bounds");
    t.exclusionProbe();
    if(t.simulate(false)!=1||t.simulate(true)!=1)throw new AssertionError("capacity model");
    System.out.println("PASS grid/VPN probes and rejection controls; synthetic cases, no device trace");
  }
 }'''
 env['SOURCES']=files
 exec(harness[harness.index('with tempfile.TemporaryDirectory'):],env)
if __name__=='__main__': run()
