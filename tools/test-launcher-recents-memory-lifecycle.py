"""Execute the production Recents hook with Android/Xposed boundary doubles.

The fake view tree verifies lifecycle, visibility, ownership, and configuration
selection. It does not emulate Android typography, animation, or a physical phone.
"""
from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
SOURCES = {
    'ls/augment/com/LauncherOptions.java': 'package ls.augment.com;public class LauncherOptions {public static final int RECENTS_MEMORY_MAX_TOP_DP=2000;}',
    'android/graphics/Insets.java': 'package android.graphics;public class Insets {public int left,top,right,bottom;}',
    'android/graphics/Rect.java': 'package android.graphics;public class Rect {public int left,top,right,bottom;}',
    'android/graphics/Paint.java': '''package android.graphics;
public class Paint {
    public enum Style {FILL,STROKE}
    private int color;private Style style=Style.FILL;private float stroke;
    public int getColor(){return color;}public void setColor(int v){color=v;}
    public Style getStyle(){return style;}public void setStyle(Style v){style=v;}
    public float getStrokeWidth(){return stroke;}public void setStrokeWidth(float v){stroke=v;}
    public float size=12,forcedAdvance=Float.NaN;public int forcedInkLeft=0,forcedInkRight=-1;
    public float measureText(String text,int start,int end){return Float.isNaN(forcedAdvance)?(end-start)*size*.5f:forcedAdvance;}
    public void getTextBounds(String text,int start,int end,Rect out){out.left=forcedInkLeft;out.right=forcedInkRight<0?(int)Math.ceil(measureText(text,start,end)):forcedInkRight;out.top=0;out.bottom=(int)Math.ceil(size);}
}''',
    'android/graphics/Canvas.java': '''package android.graphics;
public class Canvas {
    public int color, fills, strokes;public float strokeWidth;
    public int save(){return 1;}public void restoreToCount(int v){}public void translate(float x,float y){}
    public void draw(Paint p){if(p.getStyle()==Paint.Style.STROKE){strokes++;color=p.getColor();strokeWidth=p.getStrokeWidth();}else fills++;}
}''',
    'ls/augment/com/hook/ContrastCanvas.java': '''package ls.augment.com.hook;
import java.awt.*;
import java.awt.image.BufferedImage;
/** Rasterize the hook's draw calls on a same-color host surface, using desktop glyph metrics. */
final class ContrastCanvas extends android.graphics.Canvas {
    final int background;
    final String[] lines;
    final BufferedImage bitmap;
    ContrastCanvas(String text,int background){
        this.background=background;
        lines=text.split("\\n");
        bitmap=new BufferedImage(300,lines.length*24,BufferedImage.TYPE_INT_RGB);
        Graphics2D g=bitmap.createGraphics();
        g.setColor(new Color(background));g.fillRect(0,0,bitmap.getWidth(),bitmap.getHeight());g.dispose();
    }
    @Override public void draw(android.graphics.Paint p){
        super.draw(p);
        Graphics2D g=bitmap.createGraphics();
        g.setFont(new Font(Font.DIALOG,Font.PLAIN,Math.round(p.size)));
        g.setColor(new Color(p.getColor()));
        for(int i=0;i<lines.length;i++){
            Shape glyphs=g.getFont().createGlyphVector(g.getFontRenderContext(),lines[i]).getOutline(2,18+i*24);
            if(p.getStyle()==android.graphics.Paint.Style.STROKE){g.setStroke(new BasicStroke(p.getStrokeWidth()));g.draw(glyphs);}
            else g.fill(glyphs);
        }
        g.dispose();
    }
    boolean allLinesVisible(){
        for(int i=0;i<lines.length;i++){
            int count=0;
            for(int y=i*24;y<(i+1)*24;y++)for(int x=0;x<bitmap.getWidth();x++)
                if(bitmap.getRGB(x,y)!=background)count++;
            if(count<25)return false;
        }
        return true;
    }
}''',
    'android/text/Layout.java': '''package android.text;
public class Layout {private final android.graphics.Paint paint;public Layout(android.graphics.Paint p){paint=p;}
    public android.graphics.Paint getPaint(){return paint;}
    public void draw(android.graphics.Canvas canvas){canvas.draw(paint);}
}''',
    'android/view/ViewTreeObserver.java': '''package android.view;
public class ViewTreeObserver {
    public interface OnPreDrawListener {boolean onPreDraw();}
    public final java.util.List<OnPreDrawListener> listeners=new java.util.ArrayList<>();
    public boolean isAlive(){return true;}
    public void addOnPreDrawListener(OnPreDrawListener l){listeners.add(l);}
    public void removeOnPreDrawListener(OnPreDrawListener l){listeners.remove(l);}
    public void frame(){for(OnPreDrawListener l:new java.util.ArrayList<>(listeners))l.onPreDraw();}
}''',
    'android/view/WindowInsets.java': 'package android.view;public class WindowInsets {public android.graphics.Insets safe=new android.graphics.Insets();public android.graphics.Insets getInsetsIgnoringVisibility(int type){return safe;}public static class Type {public static int systemBars(){return 1;}public static int displayCutout(){return 2;}}}',
    'android/os/Looper.java': 'package android.os; public class Looper { public static Looper getMainLooper(){return new Looper();} }',
    'android/os/SystemClock.java': 'package android.os; public class SystemClock { public static long now=10000; public static long elapsedRealtime(){return now;} }',
    'android/os/Handler.java': '''package android.os;
import java.util.*;
public class Handler {
    static final Map<Runnable,Long> queue=new LinkedHashMap<>(); public Handler(Looper l){}
    public boolean post(Runnable r){return postDelayed(r,0);}
    public boolean postDelayed(Runnable r,long delay){synchronized(queue){queue.put(r,SystemClock.now+delay);}return true;}
    public void removeCallbacks(Runnable r){synchronized(queue){queue.remove(r);}}
    public static void drain(){for(int n=0;n<100;n++){Runnable ready=null;synchronized(queue){for(Map.Entry<Runnable,Long> e:queue.entrySet())if(e.getValue()<=SystemClock.now){ready=e.getKey();break;}if(ready!=null)queue.remove(ready);}if(ready==null)return;ready.run();}throw new AssertionError("unbounded immediate callbacks");}
}''',
    'android/util/TypedValue.java': 'package android.util; public class TypedValue {public static final int COMPLEX_UNIT_SP=2;}',
    'android/util/DisplayMetrics.java': 'package android.util; public class DisplayMetrics {public int widthPixels,heightPixels;public float density=1,scaledDensity=1;}',
    'android/content/res/Configuration.java': '''package android.content.res;
public class Configuration {public static final int ORIENTATION_LANDSCAPE=2,UI_MODE_NIGHT_MASK=48,UI_MODE_NIGHT_YES=32; public int orientation=1,uiMode=16;}''',
    'android/content/res/ColorStateList.java': '''package android.content.res;
public class ColorStateList {public final int color;private ColorStateList(int c){color=c;}public int getDefaultColor(){return color;}public static ColorStateList valueOf(int c){return new ColorStateList(c);}}''',
    'android/content/res/TypedArray.java': '''package android.content.res;
public class TypedArray {public ColorStateList getColorStateList(int i){return ColorStateList.valueOf(0xccffffff);}public void recycle(){}}''',
    'android/content/res/Resources.java': '''package android.content.res;
import java.util.*;import android.util.DisplayMetrics;
public class Resources {public final Configuration config=new Configuration();public final DisplayMetrics metrics=new DisplayMetrics();public final Map<String,Integer> ids=new HashMap<>();public Configuration getConfiguration(){return config;}public DisplayMetrics getDisplayMetrics(){return metrics;}public int getIdentifier(String name,String type,String pkg){return ids.getOrDefault(name,0);}}''',
    'android/content/Context.java': '''package android.content;
import android.content.res.*;import android.app.ActivityManager;
public class Context {public static final String ACTIVITY_SERVICE="activity";public final Resources resources=new Resources();public final ActivityManager memory=new ActivityManager();public Object getContentResolver(){return this;}public Context getApplicationContext(){return this;}public Resources getResources(){return resources;}public String getPackageName(){return "com.android.launcher3";}public Object getSystemService(String name){return memory;}public TypedArray obtainStyledAttributes(int[] attrs){return new TypedArray();}}''',
    'android/app/ActivityManager.java': '''package android.app;
public class ActivityManager {public volatile int samples;public volatile Thread sampledThread;public static class MemoryInfo {public long totalMem,availMem;}public void getMemoryInfo(MemoryInfo out){sampledThread=Thread.currentThread();samples++;out.totalMem=8L*1024*1024*1024;out.availMem=3L*1024*1024*1024;}}''',
    'android/provider/Settings.java': 'package android.provider;public class Settings{public static class System{public static final String FONT_SCALE="font_scale";public static float scale=1;public static float getFloat(Object resolver,String key,float fallback){return scale;}}}',
    'android/view/Display.java': 'package android.view;public class Display{public static int physicalWidth,physicalHeight;final View root;public Display(View v){root=v.getRootView();}public void getRealMetrics(android.util.DisplayMetrics m){m.widthPixels=physicalWidth>0?physicalWidth:root.width;m.heightPixels=physicalHeight>0?physicalHeight:root.height;m.density=root.getResources().getDisplayMetrics().density;}}',
    'android/R.java': 'package android;public final class R {public static final class attr {public static final int textColorPrimary=1;}}',
    'android/graphics/Color.java': '''package android.graphics;public class Color {public static final int WHITE=0xffffffff,BLACK=0xff000000;public static int parseColor(String value){if(value==null||!value.matches("#[A-Fa-f0-9]{8}"))throw new IllegalArgumentException();return (int)Long.parseLong(value.substring(1),16);}}''',
    'android/view/Gravity.java': 'package android.view;public class Gravity {public static final int LEFT=3,CENTER_HORIZONTAL=1,END=8388613,TOP=48,CENTER_VERTICAL=16;}',
    'android/view/View.java': '''package android.view;
import android.content.Context;import android.content.res.Resources;
public class View {
    private final ViewTreeObserver tree=new ViewTreeObserver();
    public ViewTreeObserver getViewTreeObserver(){return getRootView().tree;}public void invalidate(){}
    public static final int VISIBLE=0,INVISIBLE=4,GONE=8,TEXT_DIRECTION_LOCALE=5,IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS=4;
    public final Context context;public ViewGroup parent;public int id,visibility=VISIBLE,windowVisibility=VISIBLE,width=1080,height=1920,accessibility,measuredHeight,measuredWidth;public float rotation;public boolean attached=true;public float alpha=1;public Object tag;public ViewGroup.LayoutParams params;
    public View(Context c){context=c;}public Context getContext(){return context;}public Resources getResources(){return context.getResources();}
    public Display getDisplay(){return new Display(this);}public ViewGroup getParent(){return parent;}public View getRootView(){return parent==null?this:parent.getRootView();}
    public boolean isAttachedToWindow(){return attached;}public boolean isShown(){return visibility==VISIBLE&&(parent==null||parent.isShown());}
    public int getWindowVisibility(){return windowVisibility;}public void setVisibility(int v){visibility=v;}public int getVisibility(){return visibility;}
    public void setAlpha(float v){alpha=v;}public float getAlpha(){return alpha;}public int getWidth(){return width;}public int getHeight(){return height;}
    public void setTag(Object v){tag=v;}public void setClickable(boolean v){}public void setFocusable(boolean v){}public int getImportantForAccessibility(){return accessibility;}public void setImportantForAccessibility(int v){accessibility=v;}
    public ViewGroup.LayoutParams getLayoutParams(){return params;}public void setLayoutParams(ViewGroup.LayoutParams p){params=p;}
    public void setPivotX(float v){}public void setPivotY(float v){}public void setRotation(float v){rotation=v;}public int getPaddingTop(){return 0;}public int getPaddingBottom(){return 0;}public WindowInsets insets;public WindowInsets getRootWindowInsets(){return insets;}public void getLocationInWindow(int[] out){out[0]=0;out[1]=0;}public int getMeasuredWidth(){return measuredWidth;}public int getPaddingLeft(){return 0;}public int getPaddingRight(){return 0;}public int getMeasuredHeight(){return measuredHeight;}
    public View findViewById(int value){return value!=0&&id==value?this:null;}
    public static class MeasureSpec {public static final int EXACTLY=0x40000000,AT_MOST=0x80000000,UNSPECIFIED=0;public static int makeMeasureSpec(int n,int mode){return n|mode;}}
}''',
    'android/view/ViewGroup.java': '''package android.view;
import android.content.Context;import java.util.*;
public class ViewGroup extends View {
    public final List<View> children=new ArrayList<>();public ViewGroup(Context c){super(c);}
    public static class LayoutParams {public static final int MATCH_PARENT=-1;public int width,height;public LayoutParams(int w,int h){width=w;height=h;}}
    public void addView(View v){children.add(v);v.parent=this;v.params=new android.widget.FrameLayout.LayoutParams(-2,-2);}
    public void removeView(View v){children.remove(v);v.parent=null;}
    public View findViewById(int id){View own=super.findViewById(id);if(own!=null)return own;for(View child:children){View result=child.findViewById(id);if(result!=null)return result;}return null;}
}''',
    'android/widget/FrameLayout.java': '''package android.widget;
import android.content.Context;import android.view.ViewGroup;
public class FrameLayout extends ViewGroup {public FrameLayout(Context c){super(c);}public static class LayoutParams extends ViewGroup.LayoutParams {public int gravity,topMargin,leftMargin;public LayoutParams(int w,int h){super(w,h);}}}''',
    'android/widget/TextView.java': '''package android.widget;
import android.content.Context;import android.content.res.ColorStateList;import android.view.View;import android.view.Gravity;
public class TextView extends View {
    protected void onDraw(android.graphics.Canvas canvas){paint.setColor(colors.color);canvas.draw(paint);}
    public int getCompoundPaddingLeft(){return getPaddingLeft();}public int getExtendedPaddingTop(){return getPaddingTop();}
    public android.text.Layout getLayout(){return new android.text.Layout(paint);}
    public CharSequence text="";public float size=12;public ColorStateList colors=ColorStateList.valueOf(0xccffffff);public int gravity,paddingLeft,paddingRight;public final android.graphics.Paint paint=new android.graphics.Paint();
    public TextView(Context c){super(c);}public void setGravity(int v){gravity=v;}public void setTextDirection(int v){}public void setIncludeFontPadding(boolean v){}
    public void setTextSize(int unit,float v){size=v;paint.size=v;}public void setText(CharSequence v){text=v;}public CharSequence getText(){return text;}public android.graphics.Paint getPaint(){return paint;}
    public void setTextColor(ColorStateList c){colors=c;}public ColorStateList getTextColors(){return colors;}public void setPadding(int a,int b,int c,int d){paddingLeft=a;paddingRight=c;}public void setPaddingRelative(int a,int b,int c,int d){setPadding(a,b,c,d);}public int getPaddingLeft(){return paddingLeft;}public int getPaddingRight(){return paddingRight;}
    public void measure(int w,int h){String[] lines=text.toString().split("\\n",-1);measuredHeight=Math.round(size*1.3f*lines.length);float advance=0;for(String line:lines)advance=Math.max(advance,paint.measureText(line,0,line.length()));int cap=w & 0x3fffffff;measuredWidth=(w & 0xc0000000)==MeasureSpec.EXACTLY?cap:Math.min(cap,(int)Math.ceil(advance)+paddingLeft+paddingRight);}
}''',
    'ls/augment/com/hook/FeatureSettings.java': '''package ls.augment.com.hook;
import java.util.*;import android.content.Context;
final class FeatureSettings {
    static final Map<String,String> values=new HashMap<>();static final List<Runnable> listeners=new ArrayList<>();static boolean verified=true;
    static boolean enabled(Context c,String k){return "1".equals(values.get(k));}static String text(Context c,String k,String fallback){return values.getOrDefault(k,fallback);}
    static int integer(Context c,String k,int fallback,int min,int max){return Math.max(min,Math.min(max,Integer.parseInt(text(c,k,""+fallback))));}
    static float decimal(Context c,String k,float fallback,float min,float max){return Math.max(min,Math.min(max,Float.parseFloat(text(c,k,""+fallback))));}
    static boolean hasVerifiedSnapshot(Context c){return verified;}static boolean addSnapshotListener(Context c,Runnable r){listeners.add(r);return true;}static void removeSnapshotListener(Runnable r){listeners.remove(r);}
    static final java.util.Map<String,String> diagnostics=new java.util.HashMap<>();
    static void diagnostic(android.content.Context c,String k,String v){diagnostics.put(k,v);}
    static void set(String k,String value){values.put("ls_augment_rm_recents_memory_"+k,value);for(Runnable listener:new ArrayList<>(listeners))listener.run();}
}''',
    'ls/augment/com/hook/AugmentModule.java': '''package ls.augment.com.hook;
import java.lang.reflect.*;import java.util.*;
public final class AugmentModule {
    interface Interceptor {Object intercept(Chain c)throws Throwable;}interface Chain {Object getThisObject();Object proceed()throws Throwable;}
    static class Registration {final Method method;final Interceptor interceptor;Registration(Method m,Interceptor i){method=m;interceptor=i;}}
    static class Builder {final Method method;Builder(Method m){method=m;}Registration intercept(Interceptor i){return new Registration(method,i);}}
    final Map<String,Registration> hooks=new LinkedHashMap<>();final List<Throwable> errors=new ArrayList<>();
    Builder prepareFeatureHook(Method m,String id,boolean before){return new Builder(m);}void registerFeatureHook(Registration r){hooks.put(r.method.getName(),r);}void logFeatureError(String name,Throwable error){errors.add(error);}
    void call(String name,Object owner,Object...args)throws Throwable {Registration r=hooks.get(name);if(r==null)throw new AssertionError("missing hook "+name);r.interceptor.intercept(new Chain(){public Object getThisObject(){return owner;}public Object proceed()throws Throwable {r.method.setAccessible(true);try{return r.method.invoke(owner,args);}catch(InvocationTargetException e){throw e.getCause();}}});}
}''',
    'com/android/quickstep/views/RecentsView.java': '''package com.android.quickstep.views;
import android.widget.FrameLayout;import android.content.Context;
public class RecentsView extends FrameLayout {
    public static class Orientation {public float getDegreesRotated(){return degrees;}public int degrees;}public final Orientation orientation=new Orientation();public Orientation getPagedOrientationHandler(){return orientation;}public void setLayoutRotation(int touch,int display){orientation.degrees=touch;originals++;}private boolean mOverviewStateEnabled;protected float mContentAlpha=1f;public int originals;
    public RecentsView(Context c){super(c);}protected void onAttachedToWindow(){attached=true;originals++;}protected void onDetachedFromWindow(){attached=false;originals++;}
    protected void onLayout(boolean b,int l,int t,int r,int bottom){originals++;}public void setOverviewStateEnabled(boolean value){mOverviewStateEnabled=value;originals++;}
    public void setContentAlpha(float value){mContentAlpha=value;originals++;}public void setVisibility(int v){super.setVisibility(v);originals++;}protected void onWindowVisibilityChanged(int v){windowVisibility=v;originals++;}
}''',
    'ls/augment/com/hook/TestLauncherRecentsMemoryLifecycle.java': '''package ls.augment.com.hook;
import android.content.Context;import android.os.Handler;import android.view.*;import android.widget.*;import com.android.quickstep.views.RecentsView;
public class TestLauncherRecentsMemoryLifecycle {
    static int checks;static void check(boolean ok,String why){checks++;if(!ok)throw new AssertionError(why);}
    static TextView label(FrameLayout host){for(View v:host.children)if("ls_augment_recents_memory".equals(v.tag))return (TextView)v;return null;}
    static void settle(FrameLayout host)throws Exception {for(int n=0;n<100;n++){Handler.drain();TextView t=label(host);if(t!=null&&t.visibility==View.VISIBLE)return;Thread.sleep(3);}throw new AssertionError("memory never became visible");}
    public static void main(String[] args)throws Throwable {
        AugmentModule module=new AugmentModule();LauncherRecentsMemoryHook.install(module,TestLauncherRecentsMemoryLifecycle.class.getClassLoader());
        check(module.hooks.size()==8,"all attested lifecycle methods registered");
        for(String variant:new String[]{"stock","260005","legacy-memory-container"}) {
            FeatureSettings.values.clear();Context context=new Context();FrameLayout host=new FrameLayout(context);RecentsView recents=new RecentsView(context);host.addView(recents);View task=new View(context);recents.addView(task);
            FrameLayout nativeMemory=null;
            if(variant.equals("legacy-memory-container")){context.resources.ids.put("recents_stack_memory_container",11);context.resources.ids.put("recents_stack_memory_available",12);nativeMemory=new FrameLayout(context);nativeMemory.id=11;nativeMemory.alpha=.7f;nativeMemory.accessibility=2;TextView nativeText=new TextView(context);nativeText.id=12;nativeText.setText("native original");nativeMemory.addView(nativeText);host.addView(nativeMemory);}
            int baseline=host.children.size();
            module.call("onAttachedToWindow",recents);module.call("setOverviewStateEnabled",recents,true);Handler.drain();
            check(label(host)==null,"module OFF creates no visible decoration "+variant);check(context.memory.samples==0,"OFF reads no RAM");
            if(nativeMemory!=null)check(nativeMemory.alpha==0f,"module OFF suppresses legacy memory independent of native switch");
            FeatureSettings.set("custom","1");settle(host);TextView text=label(host);
            check(FeatureSettings.diagnostics.get("ls_augment_rm_recents_memory_state").startsWith("visible;"),"visible diagnostic");check(text.text.toString().equals("3.00 GB 可用 | 8.00 GB"),"ON uses physical RAM "+variant);check(context.memory.sampledThread!=Thread.currentThread(),"RAM sampled off UI thread");
            check(recents.children.size()==1&&recents.children.get(0)==task,"pager task membership unchanged");check(host.children.size()==baseline+1,"exactly one sibling decoration");
            FeatureSettings.set("content","2");Handler.drain();check(text.text.toString().equals("可用 3.00 GB"),"snapshot updates existing text");
            for(int i=0;i<4;i++){context.resources.config.orientation=i%2==0?1:2;FeatureSettings.set("style",i<2?"0":"1");FeatureSettings.set(i<2?"simple_size":"detailed_size",""+(21+i));FeatureSettings.set(i%2==0?"portrait_height":"landscape_height",""+(111+i));FeatureSettings.set(i%2==0?"portrait_top":"landscape_top",""+(31+i));Handler.drain();check(text.size==21+i,"unified style font "+i);FrameLayout.LayoutParams p=(FrameLayout.LayoutParams)text.params;check(p.height==111+i&&p.topMargin==31+i,"orientation geometry "+i);}
            context.resources.config.orientation=1;FeatureSettings.set("landscape_top","50");FeatureSettings.set("landscape_left","16");FeatureSettings.set("portrait_top","36");
            module.call("setLayoutRotation",recents,90,0);Handler.drain();FrameLayout.LayoutParams rotated=(FrameLayout.LayoutParams)text.params;
            check(text.rotation==90&&rotated.leftMargin==1030&&rotated.topMargin==16,"portrait host follows landscape recents with transformed origin");
            check(rotated.height==114,"rotated recents uses landscape settings");
            module.call("setLayoutRotation",recents,270,0);Handler.drain();check(text.rotation==270&&rotated.leftMargin==50&&rotated.topMargin==1904,"reverse landscape anchor");
            module.call("setLayoutRotation",recents,-90,0);Handler.drain();check(text.rotation==270&&rotated.height==114,"negative angle retains landscape profile");
            module.call("setLayoutRotation",recents,450,0);Handler.drain();check(text.rotation==90&&rotated.height==114,"full-turn offset normalizes before selecting profile");
            context.resources.config.orientation=2;host.width=1920;host.height=1080;module.call("setLayoutRotation",recents,0,0);Handler.drain();check(text.rotation==0&&rotated.topMargin==50,"rotated Android window is not rotated twice");
            context.resources.config.orientation=1;host.width=1080;host.height=1920;module.call("setLayoutRotation",recents,0,0);Handler.drain();check(text.rotation==0&&rotated.topMargin==36,"return to portrait restores anchor and rotation");
            FeatureSettings.set("color_mode","1");context.resources.config.uiMode=16;module.call("onLayout",recents,false,0,0,1080,1920);Handler.drain();check(text.colors.color==0xff000000,"system light color");context.resources.config.uiMode=32;module.call("onLayout",recents,false,0,0,1080,1920);Handler.drain();check(text.colors.color==0xffffffff,"system dark color");
            FeatureSettings.set("color_mode","2");FeatureSettings.set("light_color","#FFFF00FF");FeatureSettings.set("dark_color","#FF00FF00");Handler.drain();check(text.colors.color==0xff00ff00,"custom dark color");context.resources.config.uiMode=16;module.call("onLayout",recents,false,0,0,1080,1920);Handler.drain();check(text.colors.color==0xffff00ff,"custom light color");FeatureSettings.set("light_color","invalid");Handler.drain();check(text.colors.color==0xff000000,"invalid color falls back");FeatureSettings.set("color_mode","0");Handler.drain();check(text.colors.color==0xccffffff,"native/theme color preserved");
            FeatureSettings.set("style","1");FeatureSettings.set("content","0");FeatureSettings.set("detailed_size","40");FeatureSettings.set("portrait_height","24");Handler.drain();check(((FrameLayout.LayoutParams)text.params).height==24&&text.size<40,"large multiline text shrinks within configured height");
            LauncherRecentsMemoryHook.MemoryLabel memoryLabel=(LauncherRecentsMemoryHook.MemoryLabel)text;
            android.graphics.Canvas stockCanvas=new android.graphics.Canvas();
            memoryLabel.onDraw(stockCanvas);
            check(stockCanvas.strokes==0 && stockCanvas.fills==1,"stock color keeps original draw");
            FeatureSettings.set("color_mode","1");FeatureSettings.set("detailed_size","12");FeatureSettings.set("portrait_height","65");Handler.drain();
            for(int night:new int[]{16,32}){
                context.resources.config.uiMode=night;
                module.call("onLayout",recents,false,0,0,1080,1920);Handler.drain();
                ContrastCanvas canvas=new ContrastCanvas(text.text.toString(),text.colors.color);
                text.paint.setColor(text.colors.color);
                canvas.draw(text.paint);
                check(!canvas.allLinesVisible(),"unoutlined matching foreground and background reproduce the report");
                canvas.fills=0;
                memoryLabel.onDraw(canvas);
                int expectedOutline=night==16?0xffffffff:0xff000000;
                check(canvas.strokes==1 && canvas.fills==1 && canvas.strokeWidth>0 && canvas.color==expectedOutline && canvas.lines.length==3 && canvas.allLinesVisible(),"three lines remain visible on a background identical to the fill");
            }
            host.setVisibility(View.INVISIBLE);host.getViewTreeObserver().frame();Handler.drain();
            check(text.visibility==View.GONE,"hidden ancestor stops the label");
            host.setVisibility(View.VISIBLE);host.getViewTreeObserver().frame();settle(host);
            check(text.visibility==View.VISIBLE,"ancestor-only re-entry wakes label without launcher callback");
            module.call("setContentAlpha",recents,.4f);Handler.drain();check(text.alpha==.4f,"decoration follows native content animation alpha");
            module.call("setOverviewStateEnabled",recents,false);check(text.visibility==View.GONE,"HOME hides immediately before queued callbacks");Handler.drain();check(text.visibility==View.GONE,"HOME cannot be reopened by pending update");
            module.call("setOverviewStateEnabled",recents,true);settle(host);module.call("onWindowVisibilityChanged",recents,View.INVISIBLE);check(text.visibility==View.GONE,"background window hides immediately");module.call("onWindowVisibilityChanged",recents,View.VISIBLE);settle(host);
            FeatureSettings.set("custom","0");check(text.visibility==View.GONE,"module OFF hides immediately");Handler.drain();if(nativeMemory!=null)check(nativeMemory.alpha==0f,"legacy native switch cannot bypass module OFF");
            FeatureSettings.set("custom","1");settle(host);check(label(host)==text,"ON reuses one decoration");check(recents.children.size()==1&&host.children.size()==baseline+1,"toggles never accumulate views");
            module.call("onDetachedFromWindow",recents);Handler.drain();check(host.children.size()==baseline,"detach removes only module decoration");check(FeatureSettings.listeners.isEmpty(),"detach unregisters settings listener");check(FeatureSettings.diagnostics.get("ls_augment_rm_recents_memory_state").startsWith("detached;"),"detached diagnostic");if(nativeMemory!=null)check(nativeMemory.alpha==.7f&&nativeMemory.accessibility==2,"detached legacy view returns original attributes");
            check(recents.originals>8,"native callbacks proceed");
            check(host.getViewTreeObserver().listeners.isEmpty(),"detaching releases the draw listener");
        }
        // A controlled glyph overhang reproduces the missing right half of a
        // last character. Values below are a boundary fixture, not measured
        // ROM font metrics. Exercise the real hook rather than copy its maths.
        FeatureSettings.values.clear();Context context=new Context();context.resources.metrics.density=3.25f;
        FrameLayout host=new FrameLayout(context);host.width=1216;host.height=2688;RecentsView recents=new RecentsView(context);host.addView(recents);
        FeatureSettings.set("custom","1");FeatureSettings.set("style","0");FeatureSettings.set("content","0");FeatureSettings.set("simple_size","12");FeatureSettings.set("portrait_left","200");
        module.call("onAttachedToWindow",recents);module.call("setOverviewStateEnabled",recents,true);settle(host);TextView text=label(host);
        text.paint.forcedAdvance=737f;text.paint.forcedInkLeft=-3;text.paint.forcedInkRight=749;
        module.call("onLayout",recents,false,0,0,1216,2688);Handler.drain();FrameLayout.LayoutParams p=(FrameLayout.LayoutParams)text.params;
        check(text.getPaddingLeft()+text.paint.forcedInkLeft>=0&&text.getPaddingLeft()+text.paint.forcedInkRight<=p.width-text.getPaddingRight()
                &&p.leftMargin+p.width<host.width&&text.size==12&&"200".equals(FeatureSettings.text(context,"ls_augment_rm_recents_memory_portrait_left","")),
                "full glyph ink fits both TextView and safe screen edge without shrinking or rewriting saved position");
        text.paint.forcedAdvance=Float.NaN;text.paint.forcedInkLeft=0;text.paint.forcedInkRight=-1;
        FeatureSettings.set("portrait_left","-1");FeatureSettings.set("style","1");FeatureSettings.set("content","6");
        for(int w:new int[]{1080,1216})for(String font:new String[]{"12","22"})for(String content:new String[]{"6","2","0","5"}){
            host.width=w;FeatureSettings.set("detailed_size",font);FeatureSettings.set("content",content);
            module.call("onLayout",recents,false,0,0,w,2688);Handler.drain();
            double visualCenter=p.leftMargin+text.getPaddingLeft()+(p.width-text.getPaddingLeft()-text.getPaddingRight())/2d;
            check(Math.abs(visualCenter-w/2d)<=.5,"portrait center survives text/font/window changes");
            ls.augment.com.LauncherMemoryGeometry measured=ls.augment.com.LauncherMemoryGeometry.parse(FeatureSettings.diagnostics.get(ls.augment.com.LauncherMemoryGeometry.KEY));
            check(measured!=null&&measured.mismatch(w,2688,3.25f,1f,false,1,Integer.parseInt(content),Float.parseFloat(font),65).isEmpty(),"launcher measurement matches actual content");
            check(Math.abs(measured.centerDp*3.25-p.leftMargin)<=3.25,"center tick uses measured left distance");
            check(measured.maximumDp>=measured.centerDp&&measured.centerDp>0,"center not endpoint");

            check(!text.text.toString().contains("("),"percentages contain no brackets");
            check((text.gravity&7)==(content.equals("6")?Gravity.CENTER_HORIZONTAL:Gravity.LEFT),"format alignment reset");
        }
        FeatureSettings.set("content","6");Handler.drain();check(text.text.toString().equals("剩余量  3.00 GB  38%\\n已用量  5.00 GB  62%\\n总量  8.00 GB"),"new option passes through real hook");
        FeatureSettings.set("portrait_left","25");Handler.drain();check(p.leftMargin==81,"manual dp offset restored after centering");
        FeatureSettings.set("portrait_left","-1");FeatureSettings.set("landscape_left","16");
        module.call("setLayoutRotation",recents,90,0);Handler.drain();check(p.topMargin==52,"portrait centering does not change landscape distance");
        module.call("setLayoutRotation",recents,0,0);Handler.drain();check(Math.abs(p.leftMargin+text.getPaddingLeft()+(p.width-text.getPaddingLeft()-text.getPaddingRight())/2d-host.width/2d)<=.5,"portrait center restored after rotation");
        FeatureSettings.set("portrait_top","2000");Handler.drain();
        ls.augment.com.LauncherMemoryGeometry portrait=ls.augment.com.LauncherMemoryGeometry.parse(FeatureSettings.diagnostics.get(ls.augment.com.LauncherMemoryGeometry.KEY));
        check(Math.abs(portrait.maximumTopDp*3.25-p.topMargin)<3.25,"portrait top bound matches actual clamp");
        FeatureSettings.set("landscape_top","2000");FeatureSettings.set("landscape_left","2000");
        module.call("setLayoutRotation",recents,90,0);Handler.drain();
        ls.augment.com.LauncherMemoryGeometry horizontal=ls.augment.com.LauncherMemoryGeometry.parse(FeatureSettings.diagnostics.get(ls.augment.com.LauncherMemoryGeometry.LANDSCAPE_KEY));
        check(horizontal!=null&&horizontal.landscape&&horizontal.heightDp==60,"landscape publishes independent measurement");
        check(Math.abs(horizontal.maximumDp*3.25-p.topMargin)<3.25,"landscape left bound matches actual clamp");
        check(Math.abs(horizontal.maximumTopDp*3.25-(host.width-p.leftMargin))<3.25,"landscape top bound matches actual clamp");
        android.view.Display.physicalWidth=1216;android.view.Display.physicalHeight=2688;
        host.width=1100;host.height=2400;module.call("setLayoutRotation",recents,0,0);Handler.drain();
        portrait=ls.augment.com.LauncherMemoryGeometry.parse(FeatureSettings.diagnostics.get(ls.augment.com.LauncherMemoryGeometry.KEY));
        check(portrait!=null&&portrait.displayWidth==1216&&portrait.displayHeight==2688,"host window dimensions are not display identity");
        check(Math.abs(portrait.maximumTopDp*3.25-p.topMargin)<3.25,"smaller host still uses its own actual top bound");
        module.call("onDetachedFromWindow",recents);Handler.drain();
        // An OEM host that already ends above navigation must not lose it twice.
        android.view.WindowInsets.nav=new android.graphics.Insets(0,0,0,78);
        Context insetContext=new Context();insetContext.resources.metrics.density=3.25f;
        insetContext.resources.ids.put("navigation_bar_height",78);
        FrameLayout insetHost=new FrameLayout(insetContext);insetHost.width=1216;insetHost.height=2610;
        RecentsView insetRecents=new RecentsView(insetContext);insetHost.addView(insetRecents);
        FeatureSettings.values.clear();FeatureSettings.set("custom","1");FeatureSettings.set("portrait_top","2000");
        module.call("onAttachedToWindow",insetRecents);module.call("setOverviewStateEnabled",insetRecents,true);settle(insetHost);
        FrameLayout.LayoutParams insetParams=(FrameLayout.LayoutParams)label(insetHost).params;
        check(insetHost.height-insetParams.topMargin-insetParams.height>=0&&insetHost.height-insetParams.topMargin-insetParams.height<3.25,"navigation inset is subtracted only once");
        module.call("onDetachedFromWindow",insetRecents);Handler.drain();
        if(!module.errors.isEmpty())throw new AssertionError("hook errors",module.errors.get(0));
        System.out.println("PASS LauncherRecentsMemory lifecycle "+checks+" checks; Android/Xposed boundary doubles, no device");
    }
}''',
}


# Android boundaries shared with the settings-entry test. The production sizing
# class itself is compiled in both harnesses; no duplicate range formula.
SOURCES['android/util/TypedValue.java']=SOURCES['android/util/TypedValue.java'].replace('COMPLEX_UNIT_SP=2','COMPLEX_UNIT_SP=2,COMPLEX_UNIT_PX=0')
SOURCES['android/content/res/Configuration.java']=SOURCES['android/content/res/Configuration.java'].replace('ORIENTATION_LANDSCAPE=2','ORIENTATION_PORTRAIT=1,ORIENTATION_LANDSCAPE=2').replace('public int orientation=1,uiMode=16;', 'public int orientation=1,uiMode=16,densityDpi=160;public Configuration(){}public Configuration(Configuration c){orientation=c.orientation;uiMode=c.uiMode;densityDpi=c.densityDpi;}')
SOURCES['android/content/res/Resources.java']=SOURCES['android/content/res/Resources.java'].replace('public int getIdentifier(', 'public int getDimensionPixelSize(int id){return id;}public int getInteger(int id){return id==900?0:2;}public boolean getBoolean(int id){return id!=0;}public int getIdentifier(')
SOURCES['android/content/Context.java']=SOURCES['android/content/Context.java'].replace('ACTIVITY_SERVICE="activity"','ACTIVITY_SERVICE="activity",WINDOW_SERVICE="window"').replace('public Object getSystemService(String name){return memory;}', 'public Context createConfigurationContext(Configuration c){return this;}public Context createDisplayContext(android.view.Display d){return this;}public Object getSystemService(String name){return WINDOW_SERVICE.equals(name)?new android.view.WindowManager():memory;}')
SOURCES['android/view/View.java']=SOURCES['android/view/View.java'].replace('public void getLocationInWindow(int[] out)', 'public void getLocationOnScreen(int[] out){out[0]=0;out[1]=0;}public void getLocationInWindow(int[] out)')
SOURCES['android/view/Display.java']=SOURCES['android/view/Display.java'].replace('public static int physicalWidth,physicalHeight;', 'public static int physicalWidth,physicalHeight,rotation;public static DisplayCutout cutout;public DisplayCutout getCutout(){return cutout;}public int getRotation(){return rotation;}')
SOURCES['android/view/DisplayCutout.java']='package android.view;public class DisplayCutout{public int left,top,right,bottom;public int getSafeInsetLeft(){return left;}public int getSafeInsetTop(){return top;}public int getSafeInsetRight(){return right;}public int getSafeInsetBottom(){return bottom;}}'
SOURCES['android/graphics/Typeface.java']='package android.graphics;public class Typeface{public static final Typeface DEFAULT=new Typeface();}'
SOURCES['android/graphics/Insets.java']='package android.graphics;public class Insets{public static final Insets NONE=new Insets(0,0,0,0);public final int left,top,right,bottom;public Insets(int a,int b,int c,int d){left=a;top=b;right=c;bottom=d;}}'
SOURCES['android/view/WindowInsets.java']='package android.view;public class WindowInsets{public static android.graphics.Insets nav=android.graphics.Insets.NONE;public android.graphics.Insets getInsetsIgnoringVisibility(int type){return nav;}public static class Type{public static int navigationBars(){return 1;}}}'
SOURCES['android/view/WindowManager.java']='package android.view;public class WindowManager{public WindowMetrics getMaximumWindowMetrics(){return new WindowMetrics();}public static class WindowMetrics{public WindowInsets getWindowInsets(){return new WindowInsets();}}}'
SOURCES['android/widget/TextView.java']=SOURCES['android/widget/TextView.java'].replace('public void setTextSize(int unit,float v){size=v;paint.size=v;}', 'public void setTypeface(android.graphics.Typeface t){}public void setTextScaleX(float v){}public void setLetterSpacing(float v){}public void setFontFeatureSettings(String v){}public void setLineSpacing(float a,float b){}public void setTextSize(int unit,float v){size=unit==0?v/getResources().metrics.density:v;paint.size=unit==0?v:v*getResources().metrics.density;}').replace('Math.round(size*1.3f*lines.length)', 'Math.round(paint.size*1.3f*lines.length)')

def main():
    with tempfile.TemporaryDirectory(prefix='lsa-recents-memory-') as directory:
        root = Path(directory)
        for name, text in SOURCES.items():
            path = root / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(text, encoding='utf-8')
        source_root = ROOT / 'android/app/src/main/java'
        files = list(root.rglob('*.java')) + [
            source_root / 'ls/augment/com/hook/LauncherRecentsMemoryHook.java',
            source_root / 'ls/augment/com/LauncherMemoryPresentation.java',
            source_root / 'ls/augment/com/LauncherMemoryLayout.java',
            source_root / 'ls/augment/com/LauncherMemoryGeometry.java',
            source_root / 'ls/augment/com/LauncherMemorySizing.java',
        ]
        subprocess.run(['javac', '-encoding', 'UTF-8', '-d', str(root / 'classes'), *map(str, files)], check=True)
        subprocess.run(['java', '-cp', str(root / 'classes'), 'ls.augment.com.hook.TestLauncherRecentsMemoryLifecycle'], check=True)


if __name__ == '__main__':
    main()
