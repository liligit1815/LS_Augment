"""Exercise the AI trigger integration with the production interceptors and simulated OEM objects."""
from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
HOOK = ROOT / 'android/app/src/main/java/ls/augment/com/hook'
source = (HOOK / 'AiTriggerSpeedHook.java').read_text('utf-8')

def member(signature):
    pos = source.index('private static ' + signature)
    end = source.index('{', pos) + 1
    depth = 1
    while depth:
        depth += (source[end] == '{') - (source[end] == '}')
        end += 1
    return source[pos:end]

production = '\n'.join(member(x) for x in (
    'Object interceptGameLabTemplateRecognize(', 'Object interceptGameLabCrop(',
    'Object interceptGameLabMatchThreshold(', 'boolean isRepeatedNonMatch(',
    'void rememberFrame(', 'final class TemplateRoute ', 'Method findGameLabCropMethod(',
    'Method findGameLabTemplateRecognizeMethod(', 'Object readField(', 'int intField(',
    'boolean writeField(', 'int matDimension(', 'Object interceptGameLabSchedule(',
    'Object interceptGameLabStartDetect(', 'boolean isGameLabBusy(',
    'void reschedulePolicyIntervals(', 'List<Integer> policyIdsStartingNow(',
    'Object interceptTriggerStart(', 'final class SceneFrame ', 'final class FrameRecognition ',
    'final class Config '))
assert 'if (recognize != null && crop != null)' in source
test = r'''
package ls.augment.com.hook;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import java.lang.reflect.*;
import org.opencv.core.Mat;
@SuppressWarnings("unchecked")
public class TestAiRecovery {
    static class SystemClock {static long time; static long uptimeMillis(){return time;}}
    static class AugmentModule {}
    static class Message {int what,arg1;}
    static class Handler {
        boolean queued,accept=true;int posts;
        boolean hasCallbacks(Runnable r){return queued;}
        boolean postDelayed(Runnable r,long delay){posts++;return queued=accept;}
        boolean hasMessages(int what){return queued;}
        Message obtainMessage(){return new Message();}
        boolean sendMessageDelayed(Message m,long delay){
            check(m.what==1042 && m.arg1==42,"policy mapping");posts++;return queued=accept;
        }
    }
    static class Toy {
        Handler mHandler=new Handler();
        Runnable mDetectRunnable=()->{};
        ThreadPoolExecutor mExecutor=(ThreadPoolExecutor)Executors.newFixedThreadPool(1);
    }
    static class Manager {
        Handler mIntervalHandler=new Handler();
        Map<Integer,Boolean> mIsPolicyRunning=new HashMap<>();
    }
    static class Policy {int policyId=42;}
    static class Base {Mat cutSceneImgBlock(Mat mat){return mat;}}
    static class Scene extends Base {
        int mSceneType=1,mX=120,mY=100,mEndX=155,mEndY=144; Mat mSceneTemplateSrc=new Mat();
        boolean recognizeTemplateScene(Mat m,long t,Consumer<Object> c){return true;}
    }
    static class Sub extends Scene {}
    static class OverrideCrop extends Scene {Mat cutSceneImgBlock(Mat mat){return mat;}}
    static class ReadOnly extends Scene {final int mX=33;}
    static class Static extends Scene {static int mY=33;}
    static class BadSignature {boolean recognizeTemplateScene(Mat m,int t,Consumer<Object> c){return true;}}
    static class WrongType extends Scene {String mEndX="invalid";}
    static final TemplateRoute route=new TemplateRoute(Scene.class,findGameLabCropMethod(Scene.class));
    static final String GAME_LAB_PACKAGE="g",PLUGIN_PACKAGE="p";
    static final int MIN_TEMPLATE_SCAN_MS=80,TEMPLATE_SEARCH_MARGIN_X=48,TEMPLATE_SEARCH_MARGIN_Y=80;
    static final float GAME_LAB_SOURCE_MATCH_THRESHOLD=0.93f;
    static final ThreadLocal<SceneFrame> LAST_SCENE_FRAME=new ThreadLocal<>();
    static final ThreadLocal<Object> VALIDATING_SCENE=new ThreadLocal<>();
    static final Map<Object,FrameRecognition> FRAME_CACHE=new WeakHashMap<>();
    static Config settings=new Config(true,true,180,25,180,400);
    static Config config(AugmentModule m,Object o){return settings;}
    static String hit="";static List<String> events=new ArrayList<>();
    static class HookTelemetry {static void event(String a,String code){events.add(code);}}
    static void hit(AugmentModule m,String s){hit=s;}
    static void traceStage(String s){}
    static void error(AugmentModule m,String a,String b,Throwable e){throw new AssertionError(e);}
    static void flushGameLabEventConsumer(AugmentModule m,Object o,int id){}
    static boolean foreground=true;
    static boolean hasMatchingForeground(SceneFrame f,Object template){return foreground;}
    static long frameDigest(Object f){return 42L;}
    static class Chain {
        Object o; boolean crop=true,empty; int vendorCalls,deliveries;
        Chain(Object owner){o=owner;}
        Object getThisObject(){return o;}
        Object getArg(int i){
            if(o instanceof Manager)return List.of(new Policy());
            return i==2?(Consumer<Object>) e->deliveries++:new Mat();
        }
        Object proceed(){vendorCalls++;if(o instanceof Manager m)m.mIsPolicyRunning.put(42,true);return true;}
        Object proceed(Object[] args)throws Throwable{
            vendorCalls++;
            if(crop)interceptGameLabCrop(null,new Chain(o){
                Object proceed(){
                    check(((Scene)o).mX<120,"crop enlarged only during native call");
                    return new Mat();
                }});
            check(((Scene)o).mX==120 && ((Scene)o).mEndY==144,"coordinates restored");
            if(!empty)((Consumer<Object>)args[2]).accept("synthetic");
            return true;
        }
    }
    // PRODUCTION
    static int checks;
    static void check(boolean ok,String reason){checks++;if(!ok)throw new AssertionError(reason);}
    static boolean recognize(Chain c)throws Throwable{
        events.clear();
        Object result=interceptGameLabTemplateRecognize(null,c,route);
        check(LAST_SCENE_FRAME.get()==null && VALIDATING_SCENE.get()==null,"clean thread state");
        return Boolean.TRUE.equals(result);
    }
    public static void main(String[] args)throws Throwable{
        for(Scene s:new Scene[]{new Scene(),new Sub()}){
            Chain ok=new Chain(s);check(recognize(ok)&&ok.deliveries==1,"inherited scene accepted");
        }
        check(findGameLabTemplateRecognizeMethod(Sub.class)!=null,"inherited recognition");
        check(findGameLabTemplateRecognizeMethod(BadSignature.class)==null,"wrong signature");
        check(findGameLabCropMethod(Object.class)==null,"missing crop");
        for(Object other:new Object[]{new Object(),new WrongType(),new Static(),new ReadOnly(),new OverrideCrop()}){
            Chain unknown=new Chain(other);
            check(recognize(unknown)&&unknown.vendorCalls==1 && events.contains("template_native"),"unknown native");
        }
        Chain missing=new Chain(new Sub());missing.crop=false;
        check(!recognize(missing)&&events.contains("missing_frame")&&missing.deliveries==0,"missing frame refused");
        SystemClock.time=720;check(!recognize(missing)&&missing.vendorCalls==1,"bounded repeated frame");
        SystemClock.time=721;missing.crop=true;
        check(recognize(missing)&&missing.deliveries==1,"fresh match recovers");
        foreground=false;Chain negative=new Chain(new Scene());
        check(!recognize(negative)&&negative.deliveries==0&&events.contains("reject_foreground"),"must validate");
        foreground=true;Chain empty=new Chain(new Sub());empty.empty=true;
        check(!recognize(empty)&&events.contains("reject_empty"),"empty event");
        Chain failed=new Chain(new Scene()){
            Object proceed(Object[] args)throws Throwable{
                return interceptGameLabCrop(null,new Chain(o){
                    Object proceed(){throw new IllegalStateException("vendor");}
                });
            }
        };
        try{recognize(failed);throw new AssertionError("expected native exception");}
        catch(IllegalStateException expected){check(((Scene)failed.o).mY==100 && LAST_SCENE_FRAME.get()==null &&
            VALIDATING_SCENE.get()==null,"exception restores crop and thread");}
        Chain unverified=new Chain(new Sub());
        interceptGameLabMatchThreshold(null,unverified);
        check(unverified.vendorCalls==1,"threshold untouched without verification");
        Toy toy=new Toy();Chain schedule=new Chain(toy);
        interceptGameLabSchedule(null,schedule);interceptGameLabSchedule(null,schedule);
        check(toy.mHandler.posts==1&&toy.mHandler.queued&&schedule.vendorCalls==0,"one live scan");
        toy.mHandler.queued=false;toy.mHandler.accept=false;hit="";
        interceptGameLabSchedule(null,schedule);
        check(schedule.vendorCalls==1 && hit.isEmpty() && events.contains("scan_rejected"),"fallback on rejected post");
        toy.mExecutor.getQueue().add(toy.mDetectRunnable);
        for(int i=0;i<100;i++)interceptGameLabStartDetect(null,schedule);
        check(schedule.vendorCalls==1,"busy does not accumulate work");
        toy.mExecutor.getQueue().clear();interceptGameLabStartDetect(null,schedule);
        check(schedule.vendorCalls==2,"resume after drain");toy.mExecutor.shutdownNow();
        for(boolean queued:new boolean[]{true,false})for(boolean accept:new boolean[]{true,false}){
            Manager manager=new Manager();Handler h=manager.mIntervalHandler;
            h.queued=queued;h.accept=accept;hit="";events.clear();
            Chain start=new Chain(manager);interceptTriggerStart(null,start);
            check(h.posts==(queued?0:1) && h.queued==(queued||accept),"preserve original or queue missing reset");
            check(hit.contains("policy_reschedule")==(!queued&&accept),"no false reschedule success");
            check(events.contains(queued?"policy_native":accept?"policy_queued":"policy_rejected"),"reset outcome");
            interceptTriggerStart(null,start);check(h.posts==(queued?0:1),"already running not rescheduled");
        }
        settings=Config.DISABLED;Chain disabled=new Chain(new Sub());
        check(recognize(disabled)&&disabled.vendorCalls==1&&events.isEmpty(),"disabled native path");
        System.out.println("PASS AI recovery: "+checks+" checks");
    }
}
'''
with tempfile.TemporaryDirectory() as folder:
    harness = Path(folder) / 'TestAiRecovery.java'
    matrix = Path(folder) / 'Mat.java'
    matrix.write_text("package org.opencv.core;public class Mat {public int cols(){return 800;}public int rows(){return 600;}}",encoding='utf-8')
    harness.write_text(test.replace('// PRODUCTION', production),encoding='utf-8')
    names = ['AiTriggerTimingPolicy','AiTemplatePixels','AiTemplateMatcher']
    subprocess.run(['javac','-encoding','UTF-8','--release','17','-d',folder,str(harness),str(matrix),
                    *[str(HOOK / (name+'.java')) for name in names],
                    *[str(ROOT/'tools'/('Test'+name+'.java')) for name in names]],check=True)
    for name in ['AiRecovery']+names:
        subprocess.run(['java','-cp',folder,'ls.augment.com.hook.Test'+name],check=True,timeout=30)
