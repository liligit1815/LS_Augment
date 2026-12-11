"""Replay WM transition completion and orientation requests through the production callbacks."""
import os
import subprocess
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
STEP = ROOT / "android/app/src/main/java/ls/augment/com/step"
source = (STEP / "LocalLandscape.java").read_text(encoding="utf-8")


def block(marker):
    start = source.index(marker)
    end = source.index("{", start) + 1
    depth = 1
    while depth:
        depth += (source[end] == "{") - (source[end] == "}")
        end += 1
    return source[start:end]


display = """package com.android.server.wm;
import android.os.IBinder;
import ls.augment.com.step.RotationCases.App;
public class DisplayContent {
    public App mFixedRotationLaunchingApp;
    public class FixedRotationTransitionListener {
        public void onAppTransitionFinishedLocked(IBinder token) {
            if (mFixedRotationLaunchingApp != null) mFixedRotationLaunchingApp.getRequestedOrientation();
        }
    }
}
"""
harness = """package ls.augment.com.step;
import java.lang.reflect.Method;
import java.util.IdentityHashMap;
import android.os.IBinder;
import com.android.server.wm.DisplayContent;
class StepHooks {
    static StepHook listener;
    static void hookMethod(Method m, StepHook hook) { listener = hook; }
}
public class RotationCases {
    public static class WindowToken { public IBinder token = new IBinder() {}; }
    public static class App extends WindowToken {
        public boolean finishing, visible = true;
        public int request;
        public Object mFixedRotationTransformState = new Object();
        public boolean isVisibleRequested() { return visible; }
        public int getRequestedOrientation() { return request; }
        public Object getTask() { return this; }
        public int mTaskId = 3611;
    }
    static class Player extends App {}
    static class VendorDisplay extends DisplayContent {}
    static class Wm {
        static final DisplayContent display = new VendorDisplay();
        static final Object lock = new Object();
    }
    static class ActivityInfo { static final int SCREEN_ORIENTATION_REVERSE_LANDSCAPE = 8; }
    static final IdentityHashMap<Object,Token> tokens = new IdentityHashMap<>();
    static IBinder finishingTransition;
    static App main, sideApp, manualApp;
    static boolean active = true, changing;
    static int preservedLogs, missing, checks, lastRequest = -100;
    static Object main() { return main; }
    static boolean scene() { return active; }
    static boolean side(Object app) { return app == sideApp; }
    static boolean landscape(int r) { return r == 0 || r == 6 || r == 8 || r == 11; }
    static Object field(Object o, String n) { return StepMembers.getObjectField(o, n); }
    static Object call(Object o, String n) { return StepMembers.callMethod(o,n); }
    static void refresh(Object app, Integer req) { lastRequest = req == null ? ((App)app).request : req; }
    static void resetSurface(Object app, Token token) {}
    static void diagnostic(String stage,String detail) { preservedLogs++; }
    static void report(Object o,int code,String detail,int task) { missing++; }
    static void error(Throwable t) { throw new AssertionError(t); }
    static void expect(boolean ok,String message) { checks++; if (!ok) throw new AssertionError(message); }
    PRODUCTION
    static StepHook requestHook() { return REQUEST; }
    static StepHook.MethodHookParam event(Object receiver,Object... args) {
        return new StepHook.MethodHookParam(receiver,args);
    }
    static boolean skipsFinish(App app,Object... args) throws Throwable {
        var cleanup = event(app,args);
        finishing.beforeHookedMethod(cleanup);
        if (!cleanup.handled) app.mFixedRotationTransformState = null;
        finishing.afterHookedMethod(cleanup);
        return cleanup.handled;
    }
    public static void main(String[] args) throws Throwable {
        var loader = RotationCases.class.getClassLoader();
        installMainTransitionScope(loader,App.class,Object.class);
        expect(StepHooks.listener == null && missing == 1,"missing token field keeps native behavior");
        installMainTransitionScope(loader,App.class,WindowToken.class);
        var listener = StepHooks.listener;
        expect(listener != null,"verified native callback installed");
        var player = new Player(); main = player;
        var token = new Token(player.mFixedRotationTransformState,1);
        tokens.put(player,token);
        var callback = event(Wm.display.new FixedRotationTransitionListener(),player.token);
        synchronized (Wm.lock) {
            for (int i = 0; i < 36; i++) {
                player.request = i % 2 == 0 ? 6 : 0;
                listener.beforeHookedMethod(callback);
                expect(skipsFinish(player) && player.mFixedRotationTransformState == token.state,
                        "transition teardown must not destroy the playing activity's transform");
                listener.afterHookedMethod(callback);
                expect(finishingTransition == null,"callback scope released");
            }
            expect(preservedLogs == 1,"only one diagnostic per retained transform");
            listener.beforeHookedMethod(callback);
            var nested = event(new DisplayContent().new FixedRotationTransitionListener(),player.token);
            listener.beforeHookedMethod(nested);
            expect(!keepMainRotation(player,token),"other display keeps its native behavior");
            nested.error = new IllegalStateException();
            listener.afterHookedMethod(nested);
            expect(keepMainRotation(player,token),"outer callback restored after nested failure");
            var other = new App(); tokens.put(other,new Token(other.mFixedRotationTransformState,1));
            expect(!skipsFinish(other),"unrelated activity");
            player.request = 1; expect(!keepMainRotation(player,token),"portrait releases immediately");
            player.request = 8; expect(!keepMainRotation(player,token),"reverse landscape replaces forward transform");
            expect(keepMainRotation(player,new Token(token.state,3)),"reverse landscape kept in direction");
            player.request = 0; changing = true; expect(!keepMainRotation(player,token),"explicit release");
            changing = false; active = false; expect(!keepMainRotation(player,token),"workspace exit");
            active = true; player.finishing = true; expect(!keepMainRotation(player,token),"finishing player");
            player.finishing = false; player.visible = false; expect(!keepMainRotation(player,token),"hidden player");
            player.visible = true; main = null; expect(!keepMainRotation(player,token),"top or side window");
            main = player; Wm.display.mFixedRotationLaunchingApp = player;
            expect(!keepMainRotation(player,token),"display-owned rotation");
            Wm.display.mFixedRotationLaunchingApp = null;
            player.mFixedRotationTransformState = new Object(); expect(!skipsFinish(player),"foreign token");
            player.mFixedRotationTransformState = token.state;
            expect(!skipsFinish(player,(Runnable)() -> {}),"native rotation callback must run");
            listener.afterHookedMethod(callback);
            player.mFixedRotationTransformState = token.state;
            expect(!skipsFinish(player),"ordinary teardown outside transition listener");
            var request = requestHook();
            var raw = event(player,8); player.request = 1;
            request.beforeHookedMethod(raw); expect(lastRequest == -100,"wait for main request acceptance");
            request.afterHookedMethod(raw); expect(lastRequest == 1,"honor WM rejection or remapping");
            raw.error = new IllegalStateException(); lastRequest = -100;
            request.afterHookedMethod(raw); expect(lastRequest == -100,"failed request");
            main = null; raw.error = null;
            request.beforeHookedMethod(raw); request.afterHookedMethod(raw);
            expect(lastRequest == -100,"upper page uses its own orientation handler");
            sideApp = player; request.beforeHookedMethod(raw); expect(lastRequest == 8,"side path preserved");
        }
        System.out.println("PASS " + checks + " main-window transition and orientation checks");
    }
}
"""
harness = harness.replace("PRODUCTION", "\n".join(block(s) for s in (
    "static final class Token", "static Method exact(", "static void installMainTransitionScope(",
    "static boolean keepMainRotation(")) + "\nstatic " + block("StepHook finishing=new StepHook()") + ";")
harness = harness.replace("REQUEST", block("StepHooks.hookMethod(request,new StepHook()").split("request,", 1)[1])
java = Path(os.environ.get("JAVA_HOME", "C:/Program Files/Android/openjdk/jdk-21.0.8")) / "bin"
with tempfile.TemporaryDirectory(prefix="step-main-rotation-") as tmp:
    path = Path(tmp)
    files = []
    for name, content in (("DisplayContent.java", display), ("RotationCases.java", harness),
                          ("IBinder.java", "package android.os; public interface IBinder {}")):
        file = path / name
        file.write_text(content, encoding="utf-8")
        files.append(file)
    subprocess.run([java / "javac", "-encoding", "UTF-8", "-d", path, *files,
                    STEP / "StepHook.java", STEP / "StepMembers.java", STEP / "OwnershipBridge.java"], check=True)
    subprocess.run([java / "java", "-cp", path, "ls.augment.com.step.RotationCases"], check=True)
