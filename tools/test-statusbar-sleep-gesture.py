"""Replay physical and forwarded touch streams through the status bar sleep recognizer."""
import os
from pathlib import Path
import subprocess
import tempfile

root = Path(__file__).resolve().parents[1]
source = (root / "android/app/src/main/java/ls/augment/com/hook/RedMagicLegacyUiHook.java").read_text("utf-8")
start = source.index("    private static final class TapState")
end = source.index("\n    }", start) + len("\n    }")
recognizer = source[start:end]
fixture = """
public class SleepGestureCases {
    record MotionEvent(int getActionMasked,long getDownTime,long getEventTime,float getX,float getY) {
        static final int ACTION_DOWN=0,ACTION_UP=1,ACTION_MOVE=2,ACTION_CANCEL=3,ACTION_POINTER_DOWN=5;
    }
    RECOGNIZER
    static TapState state;
    static int checks;
    static void check(boolean pass){checks++;if(!pass)throw new AssertionError("case "+checks);}
    static boolean event(int type,long down,long at,float x,boolean island){
        return state.accept(new MotionEvent(type,down,at,x,10),12,island);
    }
    static boolean tap(long time,boolean island){
        check(!event(0,time,time,25,island));
        return event(1,time,time+20,25,island);
    }
    public static void main(String[] args){
        state=new TapState();check(!tap(100,false));check(tap(200,false));
        state=new TapState();check(!tap(100,false));check(!event(1,100,120,25,false));
        check(!tap(100,false));check(!tap(200,true));check(!tap(300,false));check(tap(400,false));
        state=new TapState();check(!tap(100,true));check(!tap(200,true));
        state=new TapState();check(!tap(100,false));check(!event(0,200,200,25,false));
        check(!event(1,200,220,25,true));check(!tap(300,false));
        for(int action:new int[]{2,3,5}){
            state=new TapState();check(!tap(100,false));check(!event(0,200,200,25,false));
            check(!event(action,200,205,60,false));check(!event(1,200,220,25,false));
            check(!tap(300,false));
        }
        state=new TapState();check(!event(1,100,130,25,false));check(!tap(180,false));check(!tap(600,false));
        System.out.println("PASS "+checks+" sleep gesture checks");
    }
}
""".replace("RECOGNIZER", recognizer)
jdk = Path(os.environ.get("JAVA_HOME", "C:/Program Files/Android/openjdk/jdk-21.0.8")) / "bin"
with tempfile.TemporaryDirectory() as folder:
    path = Path(folder) / "SleepGestureCases.java"
    path.write_text(fixture, encoding="utf-8")
    subprocess.run([jdk / "javac", "-encoding", "UTF-8", path], check=True)
    subprocess.run([jdk / "java", "-cp", folder, "SleepGestureCases"], check=True)
