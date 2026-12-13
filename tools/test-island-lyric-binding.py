"""Exercise the island binding with deterministic media, view, handler and lookup doubles."""
import argparse
import os
from pathlib import Path
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
SRC = ROOT / "android/app/src/main/java/ls/augment/com"
STUBS = {
    "android.annotation.SuppressLint": "public @interface SuppressLint {String[] value();}",
    "android.content.Context": "public class Context {}",
    "android.os.Looper": "public class Looper {public static Looper getMainLooper(){return null;}}",
    "android.os.SystemClock": "public class SystemClock {public static long now=100; public static long elapsedRealtime(){return now;}}",
    "android.os.Bundle": "public class Bundle extends java.util.HashMap<String,String>{public String getString(String k){return get(k);}}",
    "android.os.Handler": """public class Handler {
      public static final java.util.concurrent.BlockingQueue<Runnable> ready=new java.util.concurrent.LinkedBlockingQueue<>();
      public static Runnable timer; public static long delay;
      public Handler(Looper l){} public void post(Runnable r){ready.add(r);}
      public void removeCallbacks(Runnable r){ready.removeIf(item->item==r);if(timer==r)timer=null;}
      public void postDelayed(Runnable r,long ms){timer=r;delay=ms;}
    }""",
    "android.media.MediaDescription": "public class MediaDescription{public android.os.Bundle extras=new android.os.Bundle(); public android.os.Bundle getExtras(){return extras;}}",
    "android.media.MediaMetadata": """public class MediaMetadata extends java.util.HashMap<String,String>{
      public static final String METADATA_KEY_MEDIA_ID="id",METADATA_KEY_TITLE="name",METADATA_KEY_DISPLAY_TITLE="display",
          METADATA_KEY_ALBUM="album",METADATA_KEY_ARTIST="artist",METADATA_KEY_DURATION="duration";
      public MediaDescription description=new MediaDescription();public MediaDescription getDescription(){return description;}
      public CharSequence getText(String k){return get(k);}public long getLong(String k){return 10000;}
    }""",
    "android.media.session.PlaybackState": """public record PlaybackState(int getState,long getPosition,long getLastPositionUpdateTime,float getPlaybackSpeed){
      public static final int STATE_PLAYING=3;}""",
    "android.media.session.MediaController": """import android.media.MediaMetadata;public class MediaController {
      public Callback cb;public MediaMetadata data=new MediaMetadata(); public PlaybackState state;
      public Object getSessionToken(){return this;}public String getPackageName(){return "same.player";}
      public MediaMetadata getMetadata(){return data;}public PlaybackState getPlaybackState(){return state;}
      public void registerCallback(Callback c,android.os.Handler h){cb=c;}public void unregisterCallback(Callback c){cb=null;}
      public static class Callback{public void onSessionDestroyed(){}public void onPlaybackStateChanged(PlaybackState s){}public void onMetadataChanged(MediaMetadata m){}}
    }""",
    "android.text.style.ForegroundColorSpan": "public record ForegroundColorSpan(int color) {}",
    "android.text.Spannable": """public interface Spannable extends CharSequence {int SPAN_EXCLUSIVE_EXCLUSIVE=33;
      int getSpanStart(Object o); int getSpanEnd(Object o);void removeSpan(Object o);void setSpan(Object o,int start,int end,int flags);}""",
    "android.text.SpannableString": """public class SpannableString implements Spannable {
      public final String text;public Object span;public int start=-1,end=-1; public SpannableString(CharSequence s){text=s.toString();}
      public String toString(){return text;}public char charAt(int i){return text.charAt(i);}
      public int length(){return text.length();}public CharSequence subSequence(int a,int b){return text.subSequence(a,b);}
      public int getSpanStart(Object o){return o==span?start:-1;}public int getSpanEnd(Object o){return o==span?end:-1;}
      public void removeSpan(Object o){if(span==o){span=null;start=end=-1;}}
      public void setSpan(Object o,int a,int b,int flags){if(a<0||b>length()||a>=b)throw new AssertionError("span bounds");span=o;start=a;end=b;}
    }""",
    "android.text.TextUtils": """public class TextUtils {public enum TruncateAt {END,MARQUEE}
      public static boolean equals(CharSequence a,CharSequence b){return a.toString().contentEquals(b);}}""",
    "android.view.Gravity": "public class Gravity{public static final int CENTER_VERTICAL=16,TOP=48,START=8388611;}",
    "android.view.View": """public class View{
      public static final int VISIBLE=0,INVISIBLE=4,GONE=8; public int visibility; public ViewGroup parent; public Object tag;
      public int l,t,h;public Object params;public float translationY,alpha=1;public boolean shown;
      public Object getLayoutParams(){return params;}public boolean isShown(){return shown;}
      public int getHeight(){return h;}public int getTop(){return t;}public int getLeft(){return l;}
      public int getBottom(){return t+h;}public int getRight(){return l+width;}public float getY(){return t+translationY;}
      public float getTranslationY(){return translationY;}public void setTranslationY(float y){translationY=y;}
      public void setAlpha(float a){alpha=a;}public float getAlpha(){return alpha;}
      public int getPaddingLeft(){return 0;}public int getPaddingRight(){return 0;}public int getPaddingTop(){return 0;}
      public interface OnLayoutChangeListener {void onLayoutChange(View v,int l,int t,int r,int b,int ol,int ot,int or,int ob);}
      public java.util.List<OnLayoutChangeListener> bounds=new java.util.ArrayList<>();
      public void addOnLayoutChangeListener(OnLayoutChangeListener fn){bounds.add(fn);}
      public void removeOnLayoutChangeListener(OnLayoutChangeListener fn){bounds.remove(fn);}
      public void layout(int left,int top,int right,int bottom){
        int ol=l, ot=t, or=getRight(),ob=getBottom();l=left;t=top;width=right-left;h=bottom-top;
        for(var cb:bounds)cb.onLayoutChange(this,l,t,right,bottom,ol,ot,or,ob);}
      public android.content.Context getContext(){return new android.content.Context();}
      public void setTag(Object t){tag=t;}public Object getParent(){return parent;}
      public void setVisibility(int v){visibility=v;}public int getVisibility(){return visibility;}
      public boolean isAttachedToWindow(){return true;} public void onVisibilityAggregated(boolean shown){}
      public int width=1;public int getWidth(){return width;} protected void onSizeChanged(int w,int h,int o,int p){}
      public void resize(int w){int old=width;width=w;onSizeChanged(w,10,old,10);}public boolean selected;
      public void setSelected(boolean b){selected=b;}
      public interface OnAttachStateChangeListener {void onViewAttachedToWindow(View v);void onViewDetachedFromWindow(View v);}
      public java.util.List<OnAttachStateChangeListener> attachments=new java.util.ArrayList<>();
      public void addOnAttachStateChangeListener(OnAttachStateChangeListener fn){attachments.add(fn);}
      public void removeOnAttachStateChangeListener(OnAttachStateChangeListener fn){attachments.remove(fn);}
    }""",
    "android.view.ViewGroup": """public class ViewGroup extends View{public java.util.List<View> children=new java.util.ArrayList<>();
      public void addView(View v,Object p){children.add(v);v.parent=this;v.params=p;}public void removeView(View v){children.remove(v);v.parent=null;}}""",
    "android.widget.FrameLayout": """public class FrameLayout extends android.view.ViewGroup {
      public static class LayoutParams {public int width; public LayoutParams(int w,int h,int... g){width=w;}
        public void setMarginStart(int n){}public void setMarginEnd(int n){}
        public int getMarginStart(){return 0;}public int getMarginEnd(){return 0;}}
    }""",
    "android.widget.LinearLayout": """public class LinearLayout extends android.view.ViewGroup {public static final int VERTICAL=1;
      public LinearLayout(android.content.Context c){}public int getOrientation(){return VERTICAL;}public void setOrientation(int n){}
      public static class LayoutParams{public int height;public float weight;public LayoutParams(int w,int h){height=h;}}}""",
    "android.widget.SeekBar": "public class SeekBar extends android.view.View {}",
    "android.widget.TextView": """public class TextView extends android.view.View{
      public int getMaxWidth(){return 227;}
      public CharSequence text="";public TextView(android.content.Context c){}
      public CharSequence getText(){return text;} public void setText(CharSequence s){text=s;}
      public enum BufferType{SPANNABLE}public void setText(CharSequence s,BufferType type){text=new android.text.SpannableString(s);}
      int maxLines=1;public void setMaxLines(int n){maxLines=n;}public int getMaxLines(){return maxLines;}
      public int getCompoundPaddingLeft(){return 0;}public int getCompoundPaddingRight(){return 0;}public int length(){return text.length();}
      public void setMarqueeRepeatLimit(int n){}
      public void setSingleLine(boolean b){maxLines=b?1:Integer.MAX_VALUE;}public void setTextColor(int c){}public void setTextSize(int n){}
      public android.text.TextUtils.TruncateAt ellipsize;public void setEllipsize(android.text.TextUtils.TruncateAt t){ellipsize=t;}public Paint getPaint(){return new Paint();}
      public static class Paint {public float measureText(String s){return s.length();}public float measureText(CharSequence s,int a,int b){return b-a;}}
    }""",
    "ls.augment.com.IslandSceneRegistry": 'public class IslandSceneRegistry{public static final String LYRIC_SOURCE="source",LYRIC_INFO="info",LYRIC_HIGHLIGHT="highlight",LYRIC_SCROLL="scroll",LYRIC_SECONDARY="secondary";}',
    "ls.augment.com.IslandVisualSpec": "public class IslandVisualSpec {public static final int PRIMARY=-1,SECONDARY=-2,MUSIC=-3,TITLE=16,DETAIL=12;}",
    "ls.augment.com.hook.HookTelemetry": """class HookTelemetry{
      static java.util.List<String> events=new java.util.ArrayList<>();
      static void event(String key,String code){if(!key.equals("LYRICS")||!code.matches("[a-z0-9_]{1,48}"))throw new AssertionError(code);events.add(code);}
    }""",
    "ls.augment.com.hook.SystemUiAdapter": """class SystemUiAdapter{
      static Object field(Object o,String k){try{return o.getClass().getField(k).get(o);}catch(Exception e){return null;}}
      static Object call(Object o,String k){return field(o,k);}
    }""",
    "ls.augment.com.hook.FeatureRuntimeLog": "class FeatureRuntimeLog{static void state(String a,String b,String c){throw new AssertionError(c);}}",
    "ls.augment.com.hook.FeatureSettings": """class FeatureSettings{
      static boolean info,highlight,scroll,secondary;static int choice;static IslandLyricListener listener;interface IslandLyricListener extends Runnable{}
      static void watchIslandLyrics(IslandLyricListener l){listener=l;}static void removeSnapshotListener(Runnable l){if(listener==l)listener=null;}
      static int integer(android.content.Context c,String k,int a,int b,int d){return choice;}
      static boolean enabled(android.content.Context c,String k){return switch(k){case "highlight"->highlight;case "scroll"->scroll;case "secondary"->secondary;default->info;};}
    }""",
    "ls.augment.com.hook.IslandCompactWidth": """class IslandCompactWidth{IslandCompactWidth(Object c,Object m,Object a){}
      void restore(){}void apply(float f,boolean b){}}""",
    "ls.augment.com.hook.Native12IslandStyle": "class Native12IslandStyle{static int dp(Object c,int n){return n;}}",
    "ls.augment.com.hook.IslandMediaLayout": """class IslandMediaLayout{
      static boolean supportsLyrics(Object o){return Boolean.TRUE.equals(SystemUiAdapter.field(o,"reflow"));}
    }""",
    "ls.augment.com.step.PlayerLyrics": "class PlayerLyrics{static int source(String p){return 0;}}",
    "ls.augment.com.step.LyricSources": """class LyricSources{static String lookup(int s,String t,String a,long d,String p,String id){return "[00:00]online "+id;}}""",
    "ls.augment.com.step.LyricLookup": """public class LyricLookup{
      public static volatile int provider;public static volatile String owner;
      static class Result {String text;}static Result run(String k,int p,int s,boolean a,boolean b,java.util.function.IntFunction<String> f){
        provider=p;owner=k;Result r=new Result();r.text=f.apply(p);return r;}
    }""",
}


def json_jar():
    configured = os.getenv("JSON_JAR")
    if configured:
        return Path(configured)
    for base in (Path(os.environ.get("GRADLE_USER_HOME", Path.home()/".gradle")),
                 Path.home()/".gradle", ROOT/"audit-output/release-test20497/dependencies"):
        for pattern in ("caches/modules-2/files-2.1/org.json/json/*/*/json-*.jar", "json-20240303.jar"):
            for jar in base.glob(pattern):
                if not jar.name.endswith(("-sources.jar", "-javadoc.jar")):
                    return jar
    raise SystemExit("Set JSON_JAR to a JVM org.json JAR for this offline test.")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--app-classes", type=Path, help="also test snapshots against the Gradle-compiled app classes")
    args = parser.parse_args()
    jar = json_jar()
    with tempfile.TemporaryDirectory(prefix="duo-lyric-binding-") as tmp:
        out = Path(tmp)
        for name, body in STUBS.items():
            package, _, short = name.rpartition(".")
            path = out / package.replace(".", "/") / (short + ".java")
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text("package " + package + ";\n" + body, encoding="utf-8")
        sources = list(out.rglob("*.java"))
        sources += [SRC/(name+".java") for name in ("hook/IslandMediaLyrics", "hook/IslandLyricTimeline",
                    "hook/IslandLyricInfo", "hook/IslandLyricClock", "hook/IslandLyricLabel", "hook/IslandLyricPanel",
                    "step/SongLines", "step/IslandLyricsSource")]
        sources.append(ROOT/"tools/fixtures/island-lyrics/IslandLyricBindingCases.java")
        subprocess.run([shutil.which("javac") or "javac", "-encoding", "UTF-8", "-cp", str(jar),
                        "-d", str(out), *map(str, sources)], check=True)
        subprocess.run([shutil.which("java") or "java", "-ea", "-cp", os.pathsep.join(map(str,(out, jar))),
                        "ls.augment.com.hook.IslandLyricBindingCases"], check=True)
        if args.app_classes:
            cp = os.pathsep.join(map(str, (args.app_classes, jar)))
            subprocess.run([shutil.which("java") or "java", "-cp", cp,
                            str(ROOT/"tools/fixtures/island-lyrics/IslandLyricSnapshotCases.java")], check=True)


if __name__ == "__main__":
    main()
