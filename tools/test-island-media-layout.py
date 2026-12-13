"""Execute the native media layout adapter with view doubles (not a rendered/device test)."""
from pathlib import Path
import os, subprocess, tempfile
ROOT=Path(__file__).resolve().parents[1]
SRC=ROOT/'android/app/src/main/java/ls/augment/com'
files={
'android/util/DisplayMetrics.java':'package android.util;public class DisplayMetrics{public float density=1;}',
'android/content/Context.java':'package android.content;public class Context{}',
'android/content/res/Resources.java':'package android.content.res;public class Resources{public android.util.DisplayMetrics getDisplayMetrics(){return new android.util.DisplayMetrics();}}',
'android/view/Gravity.java':'package android.view;public class Gravity{public static final int TOP=48,START=8388611,END=8388613,CENTER_HORIZONTAL=1;}',
'android/view/View.java':'''package android.view;public class View{
 public static final int VISIBLE=0;public int getVisibility(){return VISIBLE;}public View lyric;
 public View findViewWithTag(Object tag){return "duo_media_lyrics".equals(tag)?lyric:null;}
 public float alpha;public void setAlpha(float a){alpha=a;}
 public ViewGroup parent;public ViewGroup.LayoutParams params=new ViewGroup.LayoutParams(-1,-1);public int width=336,mw,mh,l,t,r,b;
 public Object listener=new Object();public static int requests;public ViewGroup getParent(){return parent;}
 public android.content.Context getContext(){return new android.content.Context();}public android.content.res.Resources getResources(){return new android.content.res.Resources();}
 public int getWidth(){return width;}public int getMeasuredWidth(){return mw;}public int getMeasuredHeight(){return mh;}
 public void measure(int w,int h){mw=w;mh=params.height<0?20:params.height;}public void requestLayout(){requests++;}
 public void post(Runnable r){r.run();}public ViewGroup.LayoutParams getLayoutParams(){return params;}public void setLayoutParams(ViewGroup.LayoutParams p){params=p;}
 public void setPadding(int a,int c,int d,int e){l=a;t=c;r=d;b=e;}public int getPaddingLeft(){return l;}public int getPaddingTop(){return t;}public int getPaddingRight(){return r;}public int getPaddingBottom(){return b;}
 public static class MeasureSpec{public static final int EXACTLY=1,UNSPECIFIED=0;public static int makeMeasureSpec(int s,int mode){return s;}}
}''',
'android/view/ViewGroup.java':'''package android.view;import java.util.*;public class ViewGroup extends View{
 public List<View> children=new ArrayList<>();public void addView(View v,LayoutParams p){addView(v,children.size(),p);}public void addView(View v,int i,LayoutParams p){children.add(i,v);v.parent=this;v.params=p;}
 public void removeView(View v){children.remove(v);v.parent=null;}public int indexOfChild(View v){return children.indexOf(v);}public int getChildCount(){return children.size();}
 public static class LayoutParams{public int width,height;public LayoutParams(int w,int h){width=w;height=h;}}
}''',
'android/widget/FrameLayout.java':'''package android.widget;public class FrameLayout extends android.view.ViewGroup{
 public static class LayoutParams extends android.view.ViewGroup.LayoutParams{public int gravity,topMargin,bottomMargin,start,end;
 public LayoutParams(int w,int h){super(w,h);}public LayoutParams(LayoutParams p){super(p.width,p.height);gravity=p.gravity;topMargin=p.topMargin;bottomMargin=p.bottomMargin;start=p.start;end=p.end;}
 public int getMarginStart(){return start;}public int getMarginEnd(){return end;}public void setMarginStart(int s){start=s;}public void setMarginEnd(int s){end=s;}}
}''',
'android/widget/LinearLayout.java':'''package android.widget;public class LinearLayout extends android.view.ViewGroup{
 public static final int HORIZONTAL=0,VERTICAL=1;public int orientation;public int getOrientation(){return orientation;}
 public void measure(int w,int h){mw=w;mh=0;for(var c:children){c.measure(w,0);mh+=c.getMeasuredHeight();}}
 public static class LayoutParams extends android.view.ViewGroup.LayoutParams{public float weight;public LayoutParams(int w,int h,float f){super(w,h);weight=f;}}
}''',
'android/widget/TextView.java':'''package android.widget;public class TextView extends android.view.View{public int max=202,lineHeight=20;public int getMaxWidth(){return max;}public void setMaxWidth(int m){max=m;}public void measure(int w,int h){mw=w;mh=lineHeight;}}''',
'android/widget/ImageView.java':'package android.widget;public class ImageView extends android.view.View{public Object artwork=new Object();}',
'android/widget/SeekBar.java':'package android.widget;public class SeekBar extends android.view.View{}',
'ls/augment/com/hook/Native12IslandStyle.java':'package ls.augment.com.hook;class Native12IslandStyle{static int dp(android.content.Context c,float f){return Math.round(f);}}',
'ls/augment/com/hook/FeatureRuntimeLog.java':'package ls.augment.com.hook;class FeatureRuntimeLog{static int errors;static void state(String a,String b,String c){errors++;}}',
'ls/augment/com/hook/SystemUiAdapter.java':'''package ls.augment.com.hook;class SystemUiAdapter{static Object field(Object o,String n){for(Class<?> c=o.getClass();c!=null;c=c.getSuperclass())try{var f=c.getDeclaredField(n);f.setAccessible(true);return f.get(o);}catch(Exception e){}return null;}}''',
'ls/augment/com/hook/TestMediaLayout.java':'''package ls.augment.com.hook;import android.view.*;import android.widget.*;
public class TestMediaLayout{
 static int checks,resizes;static void check(boolean b,String s){checks++;if(!b)throw new AssertionError(s);}
 static class Panel extends FrameLayout{
  public FrameLayout mDisplayImageContainer=new FrameLayout(),mMediaContainer=new FrameLayout();
  public LinearLayout mDisplayContainer=new LinearLayout(),mSeekBarGroup=new LinearLayout(),mControlGroup=new LinearLayout();
  public ImageView mPanelFavorite=new ImageView(),mPanelCast=new ImageView(),mPanelPrev=new ImageView(),mPanelPlayPause=new ImageView(),mPanelNext=new ImageView(),mDisplayFirstImage=new ImageView(),mDisplaySecondImage=new ImageView();
  public TextView mDisplayTitle=new TextView(),mDisplayText=new TextView(),mElapsedTime=new TextView(),mTotalTime=new TextView();
  public SeekBar mProgressSeekBar=new SeekBar();public View mMusicWaveView=new View();
  Panel(){setPadding(13,13,13,5);mDisplayContainer.orientation=LinearLayout.VERTICAL;
   for(View v:new View[]{mDisplayImageContainer,mDisplayContainer,mSeekBarGroup,mControlGroup,mPanelFavorite,mPanelCast,mMediaContainer,mMusicWaveView})addView(v,new FrameLayout.LayoutParams(100,48));
   mDisplayContainer.addView(mDisplayTitle,new LinearLayout.LayoutParams(-2,-2,0));mDisplayContainer.addView(mDisplayText,new LinearLayout.LayoutParams(-2,-2,0));
   mSeekBarGroup.addView(mElapsedTime,new LinearLayout.LayoutParams(-2,-2,0));mSeekBarGroup.addView(mProgressSeekBar,new LinearLayout.LayoutParams(0,30,1));mSeekBarGroup.addView(mTotalTime,new LinearLayout.LayoutParams(-2,-2,0));
   mDisplayImageContainer.addView(mDisplayFirstImage,new FrameLayout.LayoutParams(60,60));mDisplayImageContainer.addView(mDisplaySecondImage,new FrameLayout.LayoutParams(60,60));
   for(View v:new View[]{mPanelPrev,mPanelPlayPause,mPanelNext})mControlGroup.addView(v,new LinearLayout.LayoutParams(48,48,0));
  }
 }
 static class Child extends Panel{}
 static int top(View v){return ((FrameLayout.LayoutParams)v.getLayoutParams()).topMargin;}
 public static void main(String[]args){
  for(int width:new int[]{240,320,336,360})for(int fontHeight:new int[]{20,26,40,60}){
   Panel p=new Child();p.width=width;p.mDisplayTitle.lineHeight=fontHeight;p.mDisplayText.lineHeight=fontHeight;p.mElapsedTime.lineHeight=fontHeight;
   Object click=p.mPanelPlayPause.listener,seek=p.mProgressSeekBar.listener,art=p.mDisplayFirstImage.artwork;
   TextView lyric=new TextView();lyric.lineHeight=fontHeight*2;p.lyric=lyric;
   p.addView(lyric,new FrameLayout.LayoutParams(-1,-2));
   check(IslandMediaLayout.supportsLyrics(p),"fresh complete panel supports dedicated lyrics");
   IslandMediaLayout layout=new IslandMediaLayout();int before=resizes;layout.apply(p,()->resizes++);
   check(lyric.alpha==0 && IslandMediaLayout.supportsLyrics(p),"wait for layout and allow a session rebind after moving timestamps");
   check(top(lyric)>=fontHeight*2+8 && top(p.mSeekBarGroup)>=top(lyric)+lyric.lineHeight,
         "reserve full lyric block height above seek target");
   check(resizes==before+1,"first measured layout synchronizes backdrop");
   check(top(p.mSeekBarGroup)>=fontHeight*2+12,"track below large heading");
   check(top(p.mElapsedTime)>=top(p.mSeekBarGroup)+44,"timestamps below full-width seek target");
   check(top(p.mControlGroup)>=top(p.mElapsedTime)+fontHeight+8,"controls below time labels");
   check(p.mProgressSeekBar.getParent()==p.mSeekBarGroup&&p.mProgressSeekBar.getLayoutParams().height==44,"seek control and target retained");
   check(p.mElapsedTime.getParent()==p&&p.mTotalTime.getParent()==p,"actual time views reused");
   check(p.mPanelPlayPause.listener==click&&p.mProgressSeekBar.listener==seek&&p.mDisplayFirstImage.artwork==art,"listeners and artwork unchanged");
   int height=p.getLayoutParams().height;layout.apply(p,()->resizes++);check(resizes==before+1&&p.getLayoutParams().height==height,"repeated draw does not request resize loop");
   check(lyric.alpha==1,"dedicated rows exposed after geometry stabilizes");
   int lyricHeight=p.getLayoutParams().height;
   lyric.lineHeight=0;layout.apply(p,()->resizes++);
   check(lyric.alpha==0 && p.getLayoutParams().height<lyricHeight,"empty cue does not reserve a blank row");
   lyric.lineHeight=fontHeight;layout.apply(p,()->resizes++);layout.apply(p,()->resizes++);
   check(lyric.alpha==1,"lyrics reappear after empty cue");
   p.width=120;layout.apply(p,()->resizes++);
   check(lyric.alpha==0,"narrow panel cannot expose unpositioned rows");
   p.width=width;layout.apply(p,()->resizes++);layout.apply(p,()->resizes++);
   layout.clear();check(p.getLayoutParams().height==-1&&p.getPaddingTop()==13&&p.mDisplayTitle.getMaxWidth()==202&&lyric.alpha==0,"native geometry restored");
   check(p.mSeekBarGroup.children.get(0)==p.mElapsedTime&&p.mSeekBarGroup.children.get(1)==p.mProgressSeekBar&&p.mSeekBarGroup.children.get(2)==p.mTotalTime,"original time parents/order restored");
   check(p.mProgressSeekBar.getLayoutParams().height==30,"original seek dimensions restored");
  }
  Panel missing=new Panel();missing.mPanelCast=null;int before=resizes;new IslandMediaLayout().apply(missing,()->resizes++);
  check(resizes==before&&missing.getPaddingTop()==13&&missing.mElapsedTime.getParent()==missing.mSeekBarGroup,"missing control keeps native layout");
  Panel wrong=new Panel();wrong.mSeekBarGroup.orientation=LinearLayout.VERTICAL;new IslandMediaLayout().apply(wrong,()->resizes++);check(resizes==before,"incompatible seek group rejected");
  check(!IslandMediaLayout.supportsLyrics(wrong)&&!IslandMediaLayout.supportsLyrics(missing),"no lyric injection without verified structure");
  Panel unweighted=new Panel();((LinearLayout.LayoutParams)unweighted.mProgressSeekBar.getLayoutParams()).weight=0;
  check(!IslandMediaLayout.supportsLyrics(unweighted),"reject controls without a weighted seek bar");
  Panel detached=new Panel();FrameLayout host=new FrameLayout();host.addView(detached,new FrameLayout.LayoutParams(-1,-1));IslandMediaLayout l=new IslandMediaLayout();l.apply(detached,()->{});host.removeView(detached);l.clear();check(detached.getParent()==null,"clearing must not reattach a dismissed native panel");
  System.out.println("PASS native media layout adapter: "+checks+" checks; rendering remains device-pending");
 }
}'''
}
for name in ('IslandVisualSpec','IslandMediaGeometry'):
    files['ls/augment/com/'+name+'.java']=(SRC/(name+'.java')).read_text('utf-8')
files['ls/augment/com/hook/IslandMediaLayout.java']=(SRC/'hook/IslandMediaLayout.java').read_text('utf-8')
java=Path(os.environ.get('JAVA_HOME','C:/Program Files/Android/openjdk/jdk-21.0.8'))/'bin'
with tempfile.TemporaryDirectory(prefix='duo-media-layout-') as directory:
    p=Path(directory)
    for name,content in files.items():
        target=p/name;target.parent.mkdir(parents=True,exist_ok=True);target.write_text(content,'utf-8')
    subprocess.run([str(java/'javac'),'-encoding','UTF-8','-d',directory,*map(str,p.rglob('*.java'))],check=True)
    subprocess.run([str(java/'java'),'-cp',directory,'ls.augment.com.hook.TestMediaLayout'],check=True)
