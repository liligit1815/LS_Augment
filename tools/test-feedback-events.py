"""Build and unzip real feedback attachments in a temporary directory.

Reuses the host Android/POSIX doubles from the crash suite. No device, network,
Gradle build, installed application, personal log or actual crash is required.
"""
from pathlib import Path
import re
import runpy
import tempfile


CRASH = runpy.run_path(str(Path(__file__).with_name("test-app-crash-diagnostics.py")))
SRC = CRASH["SRC"]
member = CRASH["MEMBER"]
MAIN = "ls/augment/com/"


def source(name):
    return (SRC / (name + ".java")).read_text(encoding="utf-8")


def boundary_stubs():
    # Use the existing disk-backed POSIX fixture so AppCrashDiagnostics reads and
    # validates its own private file, including the owner and content checks.
    files = {key: value for key, value in CRASH["SOURCES"].items()
             if key.startswith("android/") or key == MAIN + "BuildConfig.java"}
    context = "android/content/Context.java"
    files[context] = files[context].rsplit("}", 1)[0] + """
        public java.io.File getCacheDir(){return new java.io.File(data,"cache");}
        public Context createDeviceProtectedStorageContext(){
            return new Context(new java.io.File(data,"device"));
        }
    }"""
    files.update({
        "android/os/Build.java": """package android.os; public class Build {
            public static String MODEL="fixture", DISPLAY="test-os";
            public static class VERSION { public static String RELEASE="16"; public static int SDK_INT=36; }
        }""",
        "android/util/AtomicFile.java": """package android.util; import java.io.*;
        public class AtomicFile {
            private final File file;
            public AtomicFile(File f){file=f;}
            public byte[] readFully() throws IOException {return java.nio.file.Files.readAllBytes(file.toPath());}
            public FileOutputStream startWrite() throws IOException {return new FileOutputStream(file);}
            public void finishWrite(FileOutputStream out) throws IOException {out.close();}
            public void failWrite(FileOutputStream out) throws IOException {out.close();}
        }""",
        "android/content/ContentValues.java": "package android.content; public class ContentValues {}",
        "android/net/Uri.java": """package android.net; public class Uri {
            public String getLastPathSegment(){throw new AssertionError();}
            public java.util.List<String> getPathSegments(){throw new AssertionError();}
        }""",
        "android/provider/OpenableColumns.java": """package android.provider; public interface OpenableColumns {
            String DISPLAY_NAME="_display_name", SIZE="_size";
        }""",
        "android/database/Cursor.java": "package android.database; public interface Cursor {}",
        "android/database/MatrixCursor.java": """package android.database; public class MatrixCursor implements Cursor {
            public MatrixCursor(String[] columns,int size){} public RowBuilder newRow(){throw new AssertionError();}
            public static class RowBuilder {public void add(Object value){throw new AssertionError();}}
        }""",
        "android/os/ParcelFileDescriptor.java": """package android.os; public class ParcelFileDescriptor {
            public static int MODE_READ_ONLY=1;
            public static ParcelFileDescriptor open(java.io.File file,int mode){throw new AssertionError();}
        }""",
        "android/content/ContentProvider.java": """package android.content; import android.net.Uri;
        public abstract class ContentProvider {
            public Context getContext(){throw new AssertionError();}
            public abstract boolean onCreate();
            public abstract String getType(Uri uri);
            public abstract android.os.ParcelFileDescriptor openFile(Uri uri,String mode) throws java.io.FileNotFoundException;
            public abstract android.database.Cursor query(Uri u,String[] p,String s,String[] a,String o);
            public abstract Uri insert(Uri u,ContentValues values);
            public abstract int delete(Uri u,String s,String[] a);
            public abstract int update(Uri u,ContentValues values,String s,String[] a);
        }""",
    })
    # Extract the production history marker and Android version methods without
    # bringing unrelated JSON, web forms or system cleanup services into the JVM.
    history = source("LogHistory")
    files[MAIN + "LogHistory.java"] = (
        "package ls.augment.com; import android.content.Context; import java.io.*; import java.nio.file.Files;"
        "final class LogHistory {static final Object LOCK=new Object();"
        + member(history, "private static File boundary(")
        + member(history, "static long cutoff(")
        + member(history, "static void mark(") + "}")
    form = source("FeedbackForm")
    files[MAIN + "FeedbackForm.java"] = (
        "package ls.augment.com; import android.os.Build; final class FeedbackForm {"
        + member(form, "static String androidVersion(")
        + member(form, "private static boolean available(") + "}")
    return files


TEST = r'''package ls.augment.com;
import android.content.Context;
import android.system.Os;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

public class TestFeedbackEvents {
    static int checks, archives;
    static final String ENV="environment.txt", APP="app_runtime.log",
            EVENTS="feature_events.log", CRASH="crash_trace.txt";
    static final String[] RAPID={/* RAPID_CODES */};
    static final String BUILD="2.0.0-alpha1-test20957";
    static Context context;
    static File log, fatal;
    static void check(boolean ok,String reason){
        checks++;
        if(!ok)throw new AssertionError(reason);
    }
    static void begin(Path root) throws Exception {
        FeedbackStages.clear();
        context=new Context(root.toFile());
        Files.createDirectories(context.getFilesDir().toPath());
        Files.createDirectories(context.getCacheDir().toPath());
        Files.createDirectories(context.createDeviceProtectedStorageContext().getFilesDir().toPath());
        log=new File(context.getFilesDir(),FeedbackEvents.FILE);
        fatal=new File(context.getFilesDir(),AppCrashDiagnostics.FILE_NAME);
    }
    static Map<String,String> unzip(String... expected) throws Exception {
        byte[] bytes=FeedbackLogProvider.snapshot(context);
        Map<String,String> entries=new LinkedHashMap<>();
        try(ZipInputStream zip=new ZipInputStream(new ByteArrayInputStream(bytes))){
            for(ZipEntry e;(e=zip.getNextEntry())!=null;){
                check(!e.isDirectory()&&!entries.containsKey(e.getName()),"duplicate or directory entry");
                String text=StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(zip.readAllBytes())).toString();
                check(!text.contains("PRIVATE_MARKER"),"private text in "+e.getName());
                entries.put(e.getName(),text);
            }
        }
        check(entries.keySet().equals(Set.of(expected)),"unexpected ZIP contents "+entries.keySet());
        check(entries.get(ENV).equals("型号 fixture\nAndroid 16 (API 36)\n系统 test-os\n红魔Duo "
                +BuildConfig.VERSION_NAME+"\n"),"environment metadata");
        archives++;
        return entries;
    }
    static void noEvidence() throws Exception {
        try{FeedbackLogProvider.snapshot(context);throw new AssertionError("empty snapshot exported");}
        catch(IOException expected){check(expected.getMessage().contains("暂无"),"no evidence");}
    }
    static void crash(long at) throws Exception {
        String record="APP_FATAL schema=1 build=20957 version=test wall="+at
                +" elapsed=120 pid=11 uid=10515 thread_role=other phase=app_activity phase_semantics=last_observed\n"
                +"exception[0]=java.lang.IllegalStateException\nEND_APP_FATAL\n";
        Os.replace(fatal.getPath(),record.getBytes(StandardCharsets.US_ASCII));
    }
    // Run the real FEEDBACK branch of DiagnosticStore, modelling one already
    // decoded JSON event without activating a Binder transaction or batch retry.
    record Field(String key,String text){
        String optString(String name){if(!key.equals(name))throw new AssertionError(name);return text;}
    }
    static class Batch {String terminalError;int nextEvent;}
    static Object appendUnconfirmed(Object result,String type){throw new AssertionError(type);}
    static Object receive(String line,String moduleVersion){
        String phase="",feature=FeedbackEvents.FEATURE;
        Field event=new Field("value",line), snapshot=new Field("moduleVersion",moduleVersion);
        long cutoff=LogHistory.cutoff(context);
        Batch batch=null;
        Object result=null;
        for(int i=0;i<1;i++){
            /* STORE_BRANCH */
        }
        return result;
    }
    static void stages() throws Exception {
        noEvidence();
        AppCrashDiagnostics.stage("app_activity");
        AppCrashDiagnostics.stage("app_activity");
        AppCrashDiagnostics.stage("app_UNKNOWN");
        AppCrashDiagnostics.stage("app_create\nPRIVATE_MARKER");
        FeedbackStages.recordRapid(null);
        FeedbackStages.recordRapid("rapid_unknown");
        FeedbackStages.recordRapid("rapid_fuse_save_ok\nPRIVATE_MARKER");
        FeedbackStages.recordRapid("app_create");
        String old=unzip(ENV,APP).get(APP);
        check(old.lines().count()==2&&old.endsWith(" ms  app_activity\n"),"legacy stage-only ZIP and deduplication");
        for(String code:RAPID){
            FeedbackStages.recordRapid(code);
            FeedbackStages.recordRapid(code);
        }
        String text=unzip(ENV,APP).get(APP);
        List<String> codes=text.lines().skip(2).map(s->s.replaceFirst("^[0-9]+ ms  ","")).toList();
        check(codes.equals(List.of(RAPID)),"all rapid labels, no unknown stages, no consecutive duplicates");
        for(int i=0;i<40;i++)FeedbackStages.recordRapid(RAPID[i%2]);
        String window=unzip(ENV,APP).get(APP);
        check(window.lines().count()==33&&!window.contains("app_activity"),"latest 32 stages only");
        FeedbackStages.clear();
        noEvidence();
        crash(System.currentTimeMillis()-100);
        String trace=unzip(ENV,CRASH).get(CRASH);
        check(trace.contains("java.lang.IllegalStateException")&&!trace.contains("uid="),"legacy crash only");
        Os.replace(fatal.getPath(),"PRIVATE_MARKER".getBytes(StandardCharsets.UTF_8));
        noEvidence();
    }
    static void sampling() throws Exception {
        long now=System.currentTimeMillis();
        String first=FeedbackEvents.sample("CLOCK","wake_deferred",100,now);
        check(first.equals(now+" CLOCK wake_deferred"),"sample format");
        check(FeedbackEvents.sample("CLOCK","wake_deferred",599,now)==null,"clock throttled");
        check(FeedbackEvents.sample("CLOCK","wake_refreshed",101,now)!=null,"independent code");
        check(FeedbackEvents.sample("CLOCK","wake_deferred",600,now)!=null,"clock 500ms boundary");
        for(String event:new String[]{"session_submitted","media_data_submitted","media_source_missing","media_source_rejected","media_send_failed","cards_unavailable"}){
            String sample=FeedbackEvents.sample("ISLAND",event,100,now);
            check(sample!=null&&FeedbackEvents.valid(sample,0,now),"island code must round trip");
            check(FeedbackEvents.sample("ISLAND",event,4999,now)==null,"island code throttled");
        }
        check(FeedbackEvents.sample("ISLAND","session_submitted private text",100,now)==null,"no media data in feedback");
        for(String event:new String[]{"entry_setBiabloModeEnable","entry_C0","entry_p0","entry_j0","entry_k0",
                "callback_ran","callback_unverified","callback_failed","confirmation_disabled",
                "confirmation_not_ready","confirmation_route_missing","confirmation_resources_missing"}){
            String sample=FeedbackEvents.sample("DIABLO",event,100,now);
            check(sample!=null&&FeedbackEvents.valid(sample,0,now),"game confirmation code must round trip");
            check(FeedbackEvents.sample("DIABLO",event,5099,now)==null,"game code throttled independently");
        }
        check(FeedbackEvents.sample("DIABLO","entry_j0 private.game",100,now)==null,"no game name in feedback");
        check(FeedbackEvents.sample("ISLAND","callback_ran",100,now)==null,"controller evidence is scoped");
        check(FeedbackEvents.sample("LYRICS","panel_vertical",100,now)!=null,"lyrics allowed");
        check(FeedbackEvents.sample("LYRICS","panel_vertical",5099,now)==null,"lyrics throttled");
        check(FeedbackEvents.sample("LYRICS","panel_vertical",5100,now)!=null,"lyrics 5s boundary");
        check(FeedbackEvents.sample("LYRICS","panel_vertical",1,now)!=null,"elapsed clock restarted");
        check(FeedbackEvents.sample("METRICS","temperature_celsius",1,now)!=null,"temperature format");
        check(FeedbackEvents.sample("METRICS","temperature_units_hidden",2,now)!=null,"hidden unit");
        check(FeedbackEvents.sample("METRICS","temperature_celsius 37.5",3,now)==null,"no sensor values");
        check(FeedbackEvents.sample("CLOCK","panel_vertical",1,now)==null,"wrong area");
        check(FeedbackEvents.sample("UNKNOWN","wake_deferred",1,now)==null,"unknown area");
        check(FeedbackEvents.sample("CLOCK","wake_deferred\nPRIVATE_MARKER",1,now)==null,"injected code");
        check(!FeedbackEvents.valid(first,now,now),"inclusive history cutoff");
        check(!FeedbackEvents.valid(first,0,now+3_600_000L),"exactly one hour expires");
        check(FeedbackEvents.valid(first,0,now+3_599_999L),"within one hour");
        check(!FeedbackEvents.valid(first,0,now-1),"future event invalid");
        receive(first,BUILD);
        String lyrics=FeedbackEvents.sample("LYRICS","panel_header_missing",100,now);
        receive(lyrics,"PRIVATE_MARKER");
        String feature=unzip(ENV,EVENTS).get(EVENTS);
        check(feature.lines().skip(1).findFirst().orElseThrow().matches("export_wall_ms=[0-9]+"),"wall time");
        check(feature.endsWith("event_wall_ms area code hook_build\n"+first+" 20957\n"+lyrics+" unknown\n"),
                "bounded build field and feature-only ZIP");
        AppCrashDiagnostics.stage("app_ready");
        crash(now);
        unzip(ENV,APP,EVENTS,CRASH);
    }
    static void filtering() throws Exception {
        long now=System.currentTimeMillis();
        String sample=now+" CLOCK visible_refresh";
        String[] rejected={now+" UNKNOWN visible_refresh",now+" CLOCK not_known",now+" LYRICS visible_refresh",
                now+" CLOCK visible_refresh PRIVATE_MARKER",sample+"\nPRIVATE_MARKER",sample+"\rPRIVATE_MARKER",
                "+"+sample,"0"+sample,"9223372036854775808 CLOCK visible_refresh",
                (now-3_600_100L)+" CLOCK visible_refresh",(now+60_000L)+" CLOCK visible_refresh"};
        for(String bad:rejected)receive(bad,BUILD);
        check(!log.exists(),"invalid receipt creates no log");
        for(String bad:rejected)BoundedLog.append(log,bad+" 20957",FeedbackEvents.MAX_BYTES,FeedbackEvents.MAX_BYTES/2);
        for(String suffix:new String[]{""," "," 12x"," 1234567890"," 20957 PRIVATE_MARKER"," "+"x".repeat(100)})
            BoundedLog.append(log,sample+suffix,FeedbackEvents.MAX_BYTES,FeedbackEvents.MAX_BYTES/2);
        Files.writeString(new File(context.getFilesDir(),"detail-SHOULDER.log").toPath(),"PRIVATE_MARKER");
        noEvidence();
        AppCrashDiagnostics.stage("app_ready");
        unzip(ENV,APP);
        receive(sample,BUILD);
        Files.writeString(log.toPath(),sample+" 777",StandardOpenOption.APPEND);
        String body=unzip(ENV,APP,EVENTS).get(EVENTS);
        check(body.lines().skip(3).toList().equals(List.of(sample+" 20957")),"revalidate stored rows, drop torn tail");
        Files.writeString(log.toPath(),sample+" 1\n"+"x".repeat(FeedbackEvents.MAX_BYTES)+"\n");
        unzip(ENV,APP);
        boolean rotated=BoundedLog.append(log,sample+" 2",FeedbackEvents.MAX_BYTES,FeedbackEvents.MAX_BYTES/2);
        check(rotated&&log.length()<=FeedbackEvents.MAX_BYTES,"rotation remains bounded");
        check(unzip(ENV,APP,EVENTS).get(EVENTS).lines().skip(3).toList().equals(List.of(sample+" 2")),
                "keep latest complete event");
    }
    static void clearHistory() throws Exception {
        long time=System.currentTimeMillis()-100;
        String event=time+" CLOCK source_hidden";
        receive(event,BUILD);
        AppCrashDiagnostics.stage("app_ready");
        crash(time);
        unzip(ENV,APP,EVENTS,CRASH);
        File dir=new File(context.getCacheDir(),"feedback");
        Files.createDirectories(dir.toPath());
        File expired=new File(dir,UUID.randomUUID()+".zip"), fresh=new File(dir,UUID.randomUUID()+".zip");
        Files.writeString(expired.toPath(),"old");
        Files.writeString(fresh.toPath(),"fresh");
        check(expired.setLastModified(time-90_000_000L),"backdate ZIP");
        FeedbackLogProvider.expire(context);
        check(!expired.exists()&&fresh.exists(),"expire only old attachments");
        long boundary=System.currentTimeMillis();
        LogHistory.mark(context,boundary);
        noEvidence(); // Files are still present, even if cleanup was interrupted.
        FeedbackStages.clear();
        FeedbackLogProvider.clear(context);
        LogCleanupFiles.clear(context.getFilesDir(),context.getCacheDir(),
                context.createDeviceProtectedStorageContext().getFilesDir());
        check(!log.exists()&&!fresh.exists()&&FeedbackStages.since(0).isEmpty(),"clear history and attachment cache");
        receive(event,BUILD);
        check(!log.exists(),"replayed old row rejected after clear");
        for(int i=0;i<100&&System.currentTimeMillis()<=boundary;i++)Thread.sleep(1);
        String next=System.currentTimeMillis()+" LYRICS bind_failed";
        receive(next,BUILD);
        check(unzip(ENV,EVENTS).get(EVENTS).endsWith(next+" 20957\n"),"new evidence after history clear");
    }
    public static void main(String[] args) throws Exception {
        Path root=Path.of(args[0]);
        begin(root.resolve("legacy")); stages();
        begin(root.resolve("sample")); sampling();
        begin(root.resolve("filter")); filtering();
        begin(root.resolve("cleanup")); clearHistory();
        System.out.println("PASS feedback attachments: "+checks+" checks, "+archives+" ZIPs, "+RAPID.length+" rapid codes");
    }
}
'''


def main():
    calls = re.findall(r'FeedbackStages\.recordRapid\(([^)]*)\)', source("FeatureEditorController"))
    codes = sorted(set(calls))
    if len(codes) < 14 or not all(re.fullmatch(r'"rapid_[a-z0-9_]{1,42}"', code) for code in codes):
        raise AssertionError("expected fixed rapid-fire stage literals")
    store = member(source("DiagnosticStore"), "if(FeedbackEvents.FEATURE.equals(feature))")
    files = boundary_stubs()
    files[MAIN + "TestFeedbackEvents.java"] = TEST.replace("/* STORE_BRANCH */", store).replace(
        "/* RAPID_CODES */", ",".join(codes))
    production = ["FeedbackLogProvider.java", "FeedbackEvents.java", "FeedbackStages.java",
                  "BoundedLog.java", "AppCrashDiagnostics.java", "ResetWriteFence.java",
                  "LogCleanupFiles.java", "OwnedFileCleaner.java"]
    with tempfile.TemporaryDirectory(prefix="duo-feedback-events-") as temporary:
        work = Path(temporary)
        CRASH["SUPPORT"]["compile_run"](work, files, production, "ls.augment.com.TestFeedbackEvents",
                                       arguments=[str(work / "fixtures")])


if __name__ == "__main__":
    main()
