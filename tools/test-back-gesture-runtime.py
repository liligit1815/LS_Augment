"""Execute the production gesture interceptor with OEM-shaped views and nested/failed draws."""
from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
SRC = ROOT / 'android/app/src/main/java/ls/augment/com'
files = {
 'android/animation/Animator.java': 'package android.animation;public class Animator{public interface AnimatorListener{}}',
 'ls/augment/com/GestureArtwork.java': 'package ls.augment.com;import android.graphics.Bitmap;import android.view.View;public class GestureArtwork{public Bitmap image;public int starts,stops;public GestureArtwork(Bitmap b){image=b;}public Bitmap frame(){return image;}public void start(View v){starts++;}public void stop(){stops++;}public static byte[] read(java.io.InputStream in){return new byte[0];}public static GestureArtwork decode(byte[] b,boolean square,boolean mirror){return new GestureArtwork(new Bitmap());}}',

 'android/content/Context.java': 'package android.content; public class Context {public Context getApplicationContext(){return this;} public ContentResolver getContentResolver(){return new ContentResolver();}}',
 'android/content/ContentResolver.java': 'package android.content; public class ContentResolver {public java.io.InputStream openInputStream(android.net.Uri u){return null;}}',
 'android/content/res/Resources.java': 'package android.content.res; public class Resources {public android.util.DisplayMetrics getDisplayMetrics(){return new android.util.DisplayMetrics();}}',
 'android/util/DisplayMetrics.java': 'package android.util;public class DisplayMetrics {public float density=1;}',
 'android/net/Uri.java': 'package android.net;public class Uri {public static Uri parse(String s){return new Uri();}}',
 'android/os/Looper.java': 'package android.os;public class Looper {public static Looper getMainLooper(){return new Looper();}}',
 'android/os/Handler.java': 'package android.os;public class Handler {public Handler(Looper l){}public static java.util.Queue<Runnable> posted=new java.util.concurrent.ConcurrentLinkedQueue<>();public boolean post(Runnable r){posted.add(r);return true;}public static java.util.List<Runnable> delayed=new java.util.ArrayList<>();public boolean postDelayed(Runnable r,long d){delayed.add(r);return true;}public static void drain(){Runnable r;while((r=posted.poll())!=null)r.run();}}',
 'android/os/Process.java': 'package android.os;public class Process {public static int myPid(){return 1234;}public static long getStartElapsedRealtime(){return 100;}}',
 'android/os/SystemClock.java': 'package android.os;public class SystemClock {public static long elapsedRealtime(){return 10000;}}',
 'android/graphics/Bitmap.java': '''package android.graphics;public class Bitmap {public enum Config{ARGB_8888} public boolean recycled;
 private final int width,height;public Bitmap(){this(24,24);}public Bitmap(int w,int h){width=w;height=h;}
 public boolean isRecycled(){return recycled;}public void recycle(){recycled=true;}public int getWidth(){return width;}public int getHeight(){return height;}
 public static Bitmap createBitmap(int w,int h,Config c){return new Bitmap(w,h);}}''',
 'android/graphics/BitmapFactory.java': '''package android.graphics;public class BitmapFactory {public static class Options {public boolean inJustDecodeBounds;public int outWidth=24,outHeight=24,inSampleSize;public Bitmap.Config inPreferredConfig;}
 public static Bitmap decodeByteArray(byte[] b,int a,int n,Options o){return new Bitmap();}}''',
 'android/graphics/Paint.java': 'package android.graphics;public class Paint {public static final int ANTI_ALIAS_FLAG=1,FILTER_BITMAP_FLAG=2;public Paint(){}public Paint(int flags){}private int alpha=180;public int getAlpha(){return alpha;}public void setAlpha(int a){alpha=a;}public enum Align{CENTER}public void setTextAlign(Align a){}public void setTextSize(float s){}public void setColor(int c){}}',
 'android/graphics/RectF.java': 'package android.graphics;public class RectF {public float left,top,right,bottom;public void set(float l,float t,float r,float b){left=l;top=t;right=r;bottom=b;}public float width(){return right-left;}public float height(){return bottom-top;}public boolean isEmpty(){return left>=right||top>=bottom;}public float centerX(){return (left+right)/2;}public float centerY(){return (top+bottom)/2;}}',
 'android/graphics/Path.java': 'package android.graphics;public class Path {public RectF bounds=new RectF();public void computeBounds(RectF r,boolean exact){r.set(bounds.left,bounds.top,bounds.right,bounds.bottom);}public void reset(){}public void close(){}public void moveTo(float x,float y){}public void cubicTo(float a,float b,float c,float d,float e,float f){}}',
 'android/graphics/Rect.java': 'package android.graphics;public class Rect {public int left,top,right,bottom;public void set(int l,int t,int r,int b){left=l;top=t;right=r;bottom=b;}}',
 'android/graphics/Canvas.java': '''package android.graphics;public class Canvas {public int saves,visiblePaths,bitmapCalls;public boolean clipped,mirrored,failBitmap;public Bitmap seen;public float left,right,top,bottom;public int alpha;
 public Canvas(){}public Canvas(Bitmap b){}public void scale(float a,float b,float c,float d){if(a<0)mirrored=true;}public void drawBitmap(Bitmap b,float x,float y,Paint p){}
 public void drawText(String text,float x,float y,Paint paint){}
 public int save(){return ++saves;}public void restoreToCount(int c){saves=c-1;clipped=false;}public void clipRect(int a,int b,int c,int d){clipped=true;}
 public void drawPath(Path p,Paint paint){if(!clipped)visiblePaths++;}
 public void drawBitmap(Bitmap b,Rect src,RectF dst,Paint p){if(failBitmap)throw new IllegalStateException("bitmap draw failed");if(src!=null)throw new AssertionError("cropped bitmap");bitmapCalls++;seen=b;left=dst.left;right=dst.right;top=dst.top;bottom=dst.bottom;alpha=p.getAlpha();}}
 ''',
 'android/view/View.java': '''package android.view;public class View {public View(){}public View(android.content.Context c){}public android.content.Context getContext(){return new android.content.Context();}
 public void setBackground(Object d){}public void invalidate(){}public boolean isAttachedToWindow(){return true;}
 protected void onAttachedToWindow(){}protected void onDetachedFromWindow(){}protected void onDraw(android.graphics.Canvas c){}
 public android.content.res.Resources getResources(){return new android.content.res.Resources();}public int getWidth(){return 200;}public int getHeight(){return 400;}}''',
 'io/github/libxposed/api/XposedInterface.java': 'package io.github.libxposed.api;public interface XposedInterface {interface HookHandle {void unhook();}}',
 'ls/augment/com/ConfigSnapshot.java': '''package ls.augment.com;import java.util.*;public class ConfigSnapshot {
 public long revision=1;public final Map<String,String> values=new HashMap<>();public String get(String k){return values.getOrDefault(k,k.endsWith("asset")?"":k.endsWith("scale_percent")?"100":"0");}public static ConfigSnapshot safeDefaults(){return new ConfigSnapshot();}}''',
 'ls/augment/com/ConfigSchema.java': 'package ls.augment.com;public class ConfigSchema{public static final String SYSTEMUI_MASTER="ls_augment_systemui_enabled";}',
 'ls/augment/com/BuildConfig.java': 'package ls.augment.com;public class BuildConfig{public static final int VERSION_CODE=20454;}',
 'ls/augment/com/UiKit.java': 'package ls.augment.com;class UiKit{int text,accentContainer;int dp(int value){return value;}Object round(int c,int r){return null;}}',
 'ls/augment/com/PreviewFixture.java': '''package ls.augment.com;
 import android.graphics.*;
 public class PreviewFixture {
   public static Canvas draw(int side,Bitmap icon,Bitmap mask,int inset){
     ConfigSnapshot config=new ConfigSnapshot();
     config.values.put(BackGestureIconPolicy.key(side,"mode"),"1");
     config.values.put(BackGestureIconPolicy.key(side,"asset"),"a".repeat(64));
     config.values.put(BackGestureIconPolicy.key(side,"scale_percent"),"520");
     config.values.put(BackGestureIconPolicy.key(side,"background_scale_percent"),"300");
     config.values.put(BackGestureIconPolicy.key(side,"inset_dp"),String.valueOf(inset));
     BackGesturePreview preview=new BackGesturePreview(new android.content.Context(),side,new UiKit());
     preview.update(icon==null?null:new GestureArtwork(icon),mask==null?null:new GestureArtwork(mask),new BackGestureIconPolicy.Side(config::get,side));
     Canvas canvas=new Canvas();preview.onDraw(canvas);return canvas;
   }
 }''',
 'ls/augment/com/hook/FeatureSettings.java': '''package ls.augment.com.hook;class FeatureSettings {
 static ls.augment.com.ConfigSnapshot current=ls.augment.com.ConfigSnapshot.safeDefaults();static final java.util.Map<String,String> diagnostics=new java.util.HashMap<>();
 static ls.augment.com.ConfigSnapshot snapshot(android.content.Context c){return current;}
 static void addSnapshotListener(android.content.Context c,Runnable r){}static void diagnostic(android.content.Context c,String k,String v){diagnostics.put(k,v);}}''',
 'ls/augment/com/hook/AugmentModule.java': '''package ls.augment.com.hook;import java.lang.reflect.*;import java.util.*;import io.github.libxposed.api.XposedInterface.HookHandle;
 public class AugmentModule {public static AugmentModule active;public int failAt=-1,built,removed;final Map<Method,Interceptor> hooks=new HashMap<>();
 interface Interceptor {Object run(Chain c)throws Throwable;}static class Chain {Object target;Method method;Object[] args;
 Chain(Object t,Method m,Object[] a){target=t;method=m;args=a;}Object getThisObject(){return target;}Object getArg(int i){return args[i];}
 Object proceed()throws Throwable {try{return method.invoke(target,args);}catch(InvocationTargetException e){throw e.getCause();}}}
 class Builder {Method method;Builder(Method m){method=m;}HookHandle intercept(Interceptor i){if(++built==failAt)throw new IllegalStateException("partial install");hooks.put(method,i);return ()->{hooks.remove(method);removed++;};}}
 Builder prepareFeatureHook(Method m,String id,boolean before){return new Builder(m);}void registerFeatureHook(HookHandle h){}public void deoptimize(Method m){}
 void logFeatureInfo(String s){}void logFeatureError(String s,Throwable e){}
 public static Object call(Object target,Class<?> type,String name,Class<?>[] parameters,Object... args)throws Throwable {
 Method m=type.getDeclaredMethod(name,parameters);Interceptor i=active.hooks.get(m);Chain c=new Chain(target,m,args);return i==null?c.proceed():i.run(c);}}
 ''',
 'com/zte/feature/fullscreen_gesture/GestureIcon.java': '''package com.zte.feature.fullscreen_gesture;import android.graphics.Bitmap;
 public class GestureIcon {public static Bitmap mBack=new Bitmap(),mSide=new Bitmap();public static boolean gesture=true;
 public static Bitmap getIcon(boolean hover){return gesture&&!hover?mBack:mSide;}}''',
 'com/zte/feature/fullscreen_gesture/SeaWaveView.java': '''package com.zte.feature.fullscreen_gesture;
 import android.graphics.*;import android.content.Context;import ls.augment.com.hook.AugmentModule;
 public class SeaWaveView extends android.view.View {public int mPosition,calls,seenAlpha,seenLeft,nativeLeft=20;public boolean mIsHover,fail,draw=true,nest;
 public Rect mIconRect=new Rect();public Paint mIconPaint=new Paint();public Bitmap seen;public SeaWaveView nested;
 public Path mPath=new Path(),mLinePath=new Path();public Paint mWavePaint=new Paint(),mLinePaint=new Paint();public float mScale=1;public boolean waveFail;public int waveCalls;
 public void drawWave(Canvas canvas){waveCalls++;mPath.bounds.set(mPosition==0?0:176,50,mPosition==0?24:200,350);mLinePath.bounds=mPath.bounds;canvas.drawPath(mPath,mWavePaint);canvas.drawPath(mLinePath,mLinePaint);if(waveFail)throw new IllegalStateException("OEM wave failed");}
 public void init(Context c){}public void onActionDown(float a,float b,float c){}public void onActionUp(float a,android.animation.Animator.AnimatorListener b){}public void updateIconRect(){mIconRect.set(nativeLeft,40,nativeLeft+24,64);}
 public void onDraw(Canvas c){try{drawIcon(c);}catch(Throwable e){throw new AssertionError(e);}}
 public void drawIcon(Canvas canvas)throws Throwable {calls++;if(!draw)return;updateIconRect();
 if(nest)AugmentModule.call(nested,SeaWaveView.class,"drawIcon",new Class[]{Canvas.class},canvas);
 seen=(Bitmap)AugmentModule.call(null,GestureIcon.class,"getIcon",new Class[]{boolean.class},mIsHover);seenAlpha=mIconPaint.getAlpha();seenLeft=mIconRect.left;
 if(fail)throw new IllegalStateException("OEM draw failed");}}
 ''',
 'ls/augment/com/hook/TestBackGestureRuntime.java': '''package ls.augment.com.hook;
 import java.lang.reflect.*;import java.util.*;import android.graphics.*;import com.zte.feature.fullscreen_gesture.*;import ls.augment.com.*;
 public class TestBackGestureRuntime {
 static int checks;static void check(boolean b,String m){checks++;if(!b)throw new AssertionError(m);}
 static void set(String name,Object v)throws Exception{Field f=BackGestureIconHook.class.getDeclaredField(name);f.setAccessible(true);f.set(null,v);}
 static Object state(boolean enabled,Bitmap left,Bitmap right)throws Exception {return state(enabled,left,right,100,10,100);}
 static Object state(boolean enabled,Bitmap left,Bitmap right,int iconScale,int inset,int maskScale)throws Exception {
 ConfigSnapshot s=new ConfigSnapshot();s.values.put(BackGestureIconPolicy.ENABLED,enabled?"1":"0");
 for(int side=0;side<2;side++){s.values.put(BackGestureIconPolicy.key(side,"mode"),"1");s.values.put(BackGestureIconPolicy.key(side,"asset"),(side==0?"a":"b").repeat(64));
 s.values.put(BackGestureIconPolicy.key(side,"background_asset"),"c".repeat(64));
 s.values.put(BackGestureIconPolicy.key(side,"opacity_percent"),"50");s.values.put(BackGestureIconPolicy.key(side,"inset_dp"),String.valueOf(inset));s.values.put(BackGestureIconPolicy.key(side,"scale_percent"),String.valueOf(iconScale));s.values.put(BackGestureIconPolicy.key(side,"background_scale_percent"),String.valueOf(maskScale));}
 Class<?> type=Class.forName("ls.augment.com.hook.BackGestureIconHook$State");Constructor<?> constructor=type.getDeclaredConstructor(ConfigSnapshot.class);constructor.setAccessible(true);Object result=constructor.newInstance(s);
 Field images=type.getDeclaredField("images");images.setAccessible(true);GestureArtwork[] a=(GestureArtwork[])images.get(result);a[0]=left==null?null:new GestureArtwork(left);a[1]=right==null?null:new GestureArtwork(right);return result;}
 static void down(SeaWaveView view)throws Throwable{AugmentModule.call(view,SeaWaveView.class,"onActionDown",new Class[]{float.class,float.class,float.class},1f,1f,1f);}
 static void draw(SeaWaveView view)throws Throwable{AugmentModule.call(view,SeaWaveView.class,"drawIcon",new Class[]{Canvas.class},new Canvas());}
 static Object get(String name)throws Exception{Field f=BackGestureIconHook.class.getDeclaredField(name);f.setAccessible(true);return f.get(null);}
 static void refresh(ConfigSnapshot s)throws Exception{FeatureSettings.current=s;Method m=BackGestureIconHook.class.getDeclaredMethod("refresh");m.setAccessible(true);m.invoke(null);}
 static BackGestureRuntimeObservation ack(){return BackGestureRuntimeObservation.parse(FeatureSettings.diagnostics.get(BackGestureRuntimeObservation.KEY));}
 static ConfigSnapshot snapshot(long revision,boolean enabled){ConfigSnapshot s=new ConfigSnapshot();s.revision=revision;s.values.put(BackGestureIconPolicy.ENABLED,enabled?"1":"0");s.values.put(ConfigSchema.SYSTEMUI_MASTER,"1");return s;}
 static void workerIdle()throws Exception{((java.util.concurrent.ExecutorService)get("WORKER")).submit(()->{}).get(2,java.util.concurrent.TimeUnit.SECONDS);}
 static void observations()throws Exception {
 android.os.Handler.posted.clear();android.os.Handler.delayed.clear();set("signature","");
 ConfigSnapshot off=snapshot(100,false);refresh(off);BackGestureRuntimeObservation disabled=ack();
 check(disabled!=null&&disabled.phase.equals("disabled")&&disabled.revision==100&&disabled.loadedMask==0,"disabled publishes a fresh exact runtime observation");
 check(disabled.pid==1234&&disabled.build==20454&&disabled.elapsed==10000&&disabled.processStarted==100,"observation identifies loaded process/build/elapsed");
 ConfigSnapshot off2=snapshot(101,false);refresh(off2);check(ack().revision==101&&ack().generation==disabled.generation,"same parameters acknowledge a new revision without resource reload");
 ConfigSnapshot on=snapshot(102,true);String empty="e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";
 on.values.put(BackGestureIconPolicy.key(0,"mode"),"1");on.values.put(BackGestureIconPolicy.key(0,"asset"),empty);on.values.put(BackGestureIconPolicy.key(0,"background_asset"),empty);
 refresh(on);check(ack().phase.equals("loading")&&ack().loadedMask==0,"loading does not reuse disabled readiness");
 workerIdle();android.os.Handler.drain();BackGestureRuntimeObservation loaded=ack();
 check(loaded.phase.equals("ready")&&loaded.requiredMask==3&&loaded.loadedMask==3,"ready commits the actual icon and wave mask");
 ConfigSnapshot geometry=snapshot(103,true);geometry.values.putAll(on.values);geometry.values.put(BackGestureIconPolicy.key(0,"inset_dp"),"31");refresh(geometry);
 check(ack().phase.equals("loading")&&ack().generation>loaded.generation&&!ack().signature.equals(loaded.signature),"geometry-only edit gets a distinct generation/signature");
 workerIdle();
 // A newer FeatureSettings snapshot may precede its queued main-thread refresh callback.
 ConfigSnapshot future=snapshot(104,false);FeatureSettings.current=future;android.os.Handler.drain();
 check(ack()!=null&&ack().revision==104&&ack().phase.equals("loading")&&ack().loadedMask==0,"a completed old decode cannot acknowledge new parameters before their listener runs");
 refresh(future);check(ack().phase.equals("disabled"),"new disabled listener produces disabled ACK");
 // A completed-but-not-committed old worker must not overwrite a newer disabled generation.
 on.revision=105;refresh(on);workerIdle();ConfigSnapshot newer=snapshot(106,false);refresh(newer);long generation=ack().generation;android.os.Handler.drain();
 check(ack().revision==106&&ack().generation==generation&&ack().phase.equals("disabled"),"late worker commit cannot overwrite newer disabled readiness");
 ConfigSnapshot bad=snapshot(107,true);bad.values.put(BackGestureIconPolicy.key(1,"mode"),"1");bad.values.put(BackGestureIconPolicy.key(1,"asset"),"f".repeat(64));
 refresh(bad);workerIdle();android.os.Handler.drain();check(ack().phase.equals("fallback")&&ack().requiredMask==4&&ack().loadedMask==0,"decode failure is fallback, not ready");
 check(!android.os.Handler.delayed.isEmpty(),"resource failure retains its retry");
 refresh(snapshot(108,false));long disabledGeneration=ack().generation;for(Runnable r:new ArrayList<>(android.os.Handler.delayed))r.run();android.os.Handler.delayed.clear();
 check(ack().revision==108&&ack().phase.equals("disabled")&&ack().generation==disabledGeneration,"late retry cannot resurrect an old resource request");
 // Master participates in the full ACK fingerprint without changing the existing resource-reuse contract.
 ConfigSnapshot master=snapshot(109,false);master.values.put(ConfigSchema.SYSTEMUI_MASTER,"0");String before=ack().signature;refresh(master);
 check(ack().revision==109&&!ack().signature.equals(before)&&ack().generation==disabledGeneration,"master-only edit has a fresh full signature without unnecessary decoding");
 ((java.util.concurrent.ExecutorService)get("WORKER")).shutdownNow();
 }
 public static void main(String[] args)throws Throwable {
 try {
 if(args.length>0){
   AugmentModule legacy=new AugmentModule();AugmentModule.active=legacy;
   check(BackGestureIconHook.install(legacy,TestBackGestureRuntime.class.getClassLoader())==5,"missing optional wave method preserves icon hooks");
   Bitmap icon=new Bitmap();Object config=state(true,icon,null,520,-28,300);
   set("requested",config);set("ready",config);SeaWaveView edge=new SeaWaveView(){};down(edge);draw(edge);
   check(edge.seen==icon&&edge.seenLeft==-28,"legacy subclass still applies signed icon offset");
   Canvas nativeWave=new Canvas();AugmentModule.call(edge,SeaWaveView.class,"drawLegacyWave",new Class[]{Canvas.class},nativeWave);
   check(nativeWave.visiblePaths==2&&nativeWave.bitmapCalls==0,"unknown wave signature keeps native drawing");
   System.out.println("PASS legacy wave fallback: "+checks+" checks");return;
 }
 AugmentModule bad=new AugmentModule();bad.failAt=3;AugmentModule.active=bad;
 check(BackGestureIconHook.install(bad,TestBackGestureRuntime.class.getClassLoader())==0&&bad.hooks.isEmpty()&&bad.removed==2,"partial install rollback");
 AugmentModule module=new AugmentModule();AugmentModule.active=module;check(BackGestureIconHook.install(module,TestBackGestureRuntime.class.getClassLoader())==6,"all hooks installed");
 Bitmap a=new Bitmap(),b=new Bitmap();Object settings=state(true,a,b);set("requested",settings);set("ready",settings);
 SeaWaveView left=new SeaWaveView(),right=new SeaWaveView(){};right.mPosition=1;
 for(int i=0;i<5;i++){down(left);draw(left);down(right);draw(right);check(left.seen==a&&right.seen==b,"independent sides");}
 check(left.seenAlpha==90&&right.seenAlpha==90&&left.seenLeft==30&&right.seenLeft==10,"native alpha and inward offsets");
 check(left.mIconPaint.getAlpha()==180&&left.mIconRect.left==20,"paint and rect restored after draw");
 right.nativeLeft=156;
 for(int inset:new int[]{0,-1,-28,-110}){
   Object offset=state(true,a,b,520,inset,300);set("requested",offset);set("ready",offset);
   down(left);draw(left);down(right);draw(right);
   check(left.seenLeft==inset&&right.seenLeft==75-inset,"signed inset moves enlarged icon on both edges: "+inset);
   check(left.mIconRect.left==20&&right.mIconRect.left==156,"OEM bounds restored after outward clipping");
   check(PreviewFixture.draw(0,a,null,inset).left==inset&&PreviewFixture.draw(1,b,null,inset).left==75-inset,
         "preview uses the same signed offset as SystemUI");
 }
 Object inward=state(true,a,b,520,40,300);set("requested",inward);set("ready",inward);
 down(left);draw(left);down(right);draw(right);
 check(left.seenLeft==10&&right.seenLeft==66,"existing positive offsets retain OEM-centered placement at large scales");
 right.nativeLeft=20;set("requested",settings);set("ready",settings);down(left);down(right);
 check(GestureIcon.mBack!=a&&GestureIcon.mBack!=b,"OEM static bitmap never overwritten");
 check(AugmentModule.call(null,GestureIcon.class,"getIcon",new Class[]{boolean.class},false)==GestureIcon.mBack,"unscoped getIcon stays native");
 left.mIsHover=true;draw(left);check(left.seen==GestureIcon.mSide&&left.seenAlpha==180&&left.seenLeft==20,"hover preserved");left.mIsHover=false;
 GestureIcon.gesture=false;draw(left);check(left.seen==GestureIcon.mSide&&left.seenLeft==20,"other navigation action preserved");GestureIcon.gesture=true;
 SeaWaveView bottom=new SeaWaveView();bottom.mPosition=2;draw(bottom);check(bottom.seen==GestureIcon.mBack,"bottom bypass");
 left.nest=true;left.nested=bottom;draw(left);check(bottom.seen==GestureIcon.mBack&&left.seen==a,"nested bypass shadows and restores outer context");left.nest=false;
 int before=left.calls;left.fail=true;try{draw(left);throw new AssertionError("missing exception");}catch(IllegalStateException expected){}
 check(left.calls==before+1&&left.mIconPaint.getAlpha()==180&&left.mIconRect.left==20,"failure restores without repeating original");left.fail=false;
 check(AugmentModule.call(null,GestureIcon.class,"getIcon",new Class[]{boolean.class},false)==GestureIcon.mBack,"failure removes thread context");
 Bitmap next=new Bitmap();Object changed=state(true,next,b);set("ready",changed);set("requested",changed);draw(left);check(left.seen==a,"freeze current gesture");down(left);draw(left);check(left.seen==next,"apply on next gesture");
 set("requested",state(false,next,b));draw(left);check(left.seen==GestureIcon.mBack,"master off bypasses even captured session");
 Object missing=state(true,null,b);set("ready",missing);set("requested",missing);down(left);draw(left);down(right);draw(right);check(left.seen==GestureIcon.mBack&&right.seen==b,"missing left does not break right");
 left.draw=false;Bitmap previous=left.seen;draw(left);check(left.seen==previous,"OEM visibility guard not bypassed");
 // Background pair uses original path computation once, with reversible clipping.
 Object skin=state(true,a,b,520,-110,300);Field bg=skin.getClass().getDeclaredField("backgrounds");bg.setAccessible(true);Bitmap wave=new Bitmap(348,3432);((GestureArtwork[])bg.get(skin))[0]=new GestureArtwork(wave);((GestureArtwork[])bg.get(skin))[1]=new GestureArtwork(wave);
 set("requested",skin);set("ready",skin);down(left);down(right);
 Canvas lc=new Canvas(),rc=new Canvas();
 AugmentModule.call(left,SeaWaveView.class,"drawWave",new Class[]{Canvas.class},lc);AugmentModule.call(right,SeaWaveView.class,"drawWave",new Class[]{Canvas.class},rc);
 check(lc.seen==wave&&rc.seen==wave&&lc.visiblePaths==0&&rc.visiblePaths==0,"skin replaces pixels without native wave underneath");
 check(lc.left==0&&rc.right==200&&!lc.mirrored&&rc.mirrored,"background follows native bounds and mirrors only on right");
 for(int side=0;side<2;side++){
   Canvas preview=PreviewFixture.draw(side,null,wave,-110);
   check(Math.abs((preview.right-preview.left)-468f*348/3432)<0.01&&preview.bottom-preview.top==468,
         "preview preserves the tall original in its 28 by 156 dp slot at 300%");
   check((side==0?preview.left==0:preview.right==200)&&preview.mirrored==(side==1),"preview anchors and mirrors on physical edge");
 }
 for(Canvas c:new Canvas[]{lc,rc}){
   float width=c.right-c.left,height=c.bottom-c.top;
   check(Math.abs(width-72)<0.01&&Math.abs(height-width*3432/348)<0.01,"300% mask fits by width with original proportions");
   check(Math.abs((c.top+c.bottom)/2-200)<0.01,"mask remains centered on moving wave");
 }
 Bitmap thin=new Bitmap(10,300);
 ((GestureArtwork[])bg.get(skin))[0]=new GestureArtwork(thin);
 Canvas heightFit=new Canvas();AugmentModule.call(left,SeaWaveView.class,"drawWave",new Class[]{Canvas.class},heightFit);
 check(heightFit.left==0&&heightFit.right==30&&heightFit.top==-250&&heightFit.bottom==650,"height-limited mask uses one factor and stays at edge");
 ((GestureArtwork[])bg.get(skin))[0]=new GestureArtwork(wave);
 check(lc.saves==0&&!lc.clipped&&left.waveCalls==2,"native wave executes once per draw and canvas restored");
 left.mScale=.5f;Canvas fade=new Canvas();AugmentModule.call(left,SeaWaveView.class,"drawWave",new Class[]{Canvas.class},fade);check(fade.alpha==128,"background follows gesture progress");left.mScale=1;
 // The same gesture must keep its skin when OEM hover opens the shortcut sidebar.
 left.draw=true;
 for(SeaWaveView edge:new SeaWaveView[]{left,right}){
 edge.mIsHover=true;Canvas hover=new Canvas();int hoverBefore=edge.waveCalls;
 AugmentModule.call(edge,SeaWaveView.class,"drawWave",new Class[]{Canvas.class},hover);draw(edge);
 check(hover.seen==wave&&hover.visiblePaths==0,"long swipe keeps custom background on both edges");
 check(edge.seen==GestureIcon.mSide&&edge.seenAlpha==180&&edge.seenLeft==20,"long swipe keeps OEM shortcut affordance");
 check(edge.mIsHover&&edge.waveCalls==hoverBefore+1&&hover.saves==0&&!hover.clipped,"hover state and native wave execution preserved");
 check(hover.mirrored==(edge==right),"hover background keeps physical edge mirroring");
 edge.mIsHover=false;Canvas returned=new Canvas();AugmentModule.call(edge,SeaWaveView.class,"drawWave",new Class[]{Canvas.class},returned);draw(edge);
 check(returned.seen==wave&&edge.seen==(edge==left?a:b),"retreat from hover resumes custom return icon without losing skin");
 }
 GestureIcon.gesture=false;Canvas other=new Canvas();AugmentModule.call(left,SeaWaveView.class,"drawWave",new Class[]{Canvas.class},other);check(other.visiblePaths==2&&other.bitmapCalls==0,"non-return background stays native");GestureIcon.gesture=true;
 Canvas bottomWave=new Canvas();AugmentModule.call(bottom,SeaWaveView.class,"drawWave",new Class[]{Canvas.class},bottomWave);check(bottomWave.visiblePaths==2,"bottom wave unaffected");
 left.waveFail=true;Canvas failed=new Canvas();int waveBefore=left.waveCalls;
 try{AugmentModule.call(left,SeaWaveView.class,"drawWave",new Class[]{Canvas.class},failed);throw new AssertionError("missing wave exception");}catch(IllegalStateException expected){}
 check(left.waveCalls==waveBefore+1&&failed.saves==0&&!failed.clipped,"OEM failure restores clip without replay");left.waveFail=false;
 Canvas unavailable=new Canvas();unavailable.failBitmap=true;AugmentModule.call(left,SeaWaveView.class,"drawWave",new Class[]{Canvas.class},unavailable);
 check(unavailable.visiblePaths==2&&unavailable.saves==0,"bitmap error draws preserved native paths");
 set("requested",state(false,a,b));Canvas off=new Canvas();AugmentModule.call(left,SeaWaveView.class,"drawWave",new Class[]{Canvas.class},off);check(off.bitmapCalls==0&&off.visiblePaths==2,"master off restores wave too");
 left.mIsHover=true;Canvas hoverOff=new Canvas();AugmentModule.call(left,SeaWaveView.class,"drawWave",new Class[]{Canvas.class},hoverOff);draw(left);
 check(hoverOff.bitmapCalls==0&&hoverOff.visiblePaths==2&&left.seen==GestureIcon.mSide,"disabled hover restores native pixels and shortcut icon");
 Object unavailableHover=state(true,a,b);set("requested",unavailableHover);set("ready",unavailableHover);down(left);
 Canvas missingHover=new Canvas();AugmentModule.call(left,SeaWaveView.class,"drawWave",new Class[]{Canvas.class},missingHover);draw(left);
 check(missingHover.bitmapCalls==0&&missingHover.visiblePaths==2&&left.seen==GestureIcon.mSide,"missing hover artwork falls back to OEM shortcut wave");
 left.mIsHover=false;
 Object backgroundOnly=state(true,null,null);((GestureArtwork[])bg.get(backgroundOnly))[0]=new GestureArtwork(wave);
 set("requested",backgroundOnly);set("ready",backgroundOnly);down(left);Canvas solo=new Canvas();
 AugmentModule.call(left,SeaWaveView.class,"drawWave",new Class[]{Canvas.class},solo);
 check(solo.seen==wave&&solo.visiblePaths==0,"background works without a custom icon");
 java.lang.reflect.Field artField=backgroundOnly.getClass().getDeclaredField("backgrounds");artField.setAccessible(true);
 GestureArtwork art=((GestureArtwork[])artField.get(backgroundOnly))[0];int stopped=art.stops;
 AugmentModule.call(left,SeaWaveView.class,"onActionUp",new Class[]{float.class,android.animation.Animator.AnimatorListener.class},1f,null);
 down(left);int afterNew=art.stops;for(Runnable callback:new java.util.ArrayList<>(android.os.Handler.delayed))callback.run();android.os.Handler.delayed.clear();
 check(art.stops==afterNew,"stale up timer cannot stop the next gesture");
 AugmentModule.call(left,SeaWaveView.class,"onActionUp",new Class[]{float.class,android.animation.Animator.AnimatorListener.class},1f,null);
 for(Runnable callback:new java.util.ArrayList<>(android.os.Handler.delayed))callback.run();android.os.Handler.delayed.clear();
 check(art.stops>afterNew,"current up stops animated resources after exit");
 observations();
 System.out.println("PASS production back gesture interceptors and current-generation observations: "+checks+" checks");
 }finally{((java.util.concurrent.ExecutorService)get("WORKER")).shutdownNow();}
 }
 }''',
}
def run(overrides=None, expect_assertion=False, legacy_wave=False):
    inputs=dict(files)
    if legacy_wave:
        wave='com/zte/feature/fullscreen_gesture/SeaWaveView.java'
        inputs[wave]=inputs[wave].replace('void drawWave(Canvas canvas)', 'void drawLegacyWave(Canvas canvas)')
    # The drawing regression keeps its original scope. The real diagnostic adapter is
    # exercised separately by test-back-gesture-probe.py; it must not replace draw hooks here.
    inputs['ls/augment/com/hook/BackGestureProbeHook.java']='''package ls.augment.com.hook;
final class BackGestureProbeHook{static void install(AugmentModule m,ClassLoader l){}static void attach(android.content.Context c){}static void iconReturned(boolean custom){}}'''
    for name in ('BackGestureIconPolicy.java', 'BackGestureMask.java', 'BackGesturePreview.java',
                 'BackGestureRuntimeObservation.java', 'hook/BackGestureIconHook.java'):
        inputs['ls/augment/com/' + name] = (overrides or {}).get(name, (SRC / name).read_text(encoding='utf-8'))
    with tempfile.TemporaryDirectory(prefix='lsa-gesture-') as temp:
        sources=[]
        for name, source in inputs.items():
            path=Path(temp)/name
            path.parent.mkdir(parents=True,exist_ok=True)
            path.write_text(source,encoding='utf-8')
            sources.append(str(path))
        subprocess.run(['javac','-encoding','UTF-8','-d',temp,*sources],check=True)
        args=['legacy'] if legacy_wave else []
        result=subprocess.run(['java','-cp',temp,'ls.augment.com.hook.TestBackGestureRuntime',*args],capture_output=True,text=True,encoding='utf-8',timeout=20)
        if expect_assertion:
            assert result.returncode and 'AssertionError' in result.stderr, result.stdout+result.stderr
            return result.stderr.splitlines()[0]
        print(result.stdout,end='')
        if result.returncode:
            print(result.stderr)
            result.check_returncode()

if __name__ == '__main__':
    run()
    run(legacy_wave=True)
