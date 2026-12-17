package ls.augment.com;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.FileObserver;
import android.os.SystemClock;
import android.system.Os;
import java.io.File;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/** Device-only observation of names and counters. Never exports preference values. */
final class ResourceTelemetryDeviceCases {
    private ResourceTelemetryDeviceCases() {}
    static JSONObject observe(Context context,int seconds) throws Exception {
        File prefsDir=new File(context.getDataDir(),"shared_prefs"), legacy=new File(prefsDir,"hook-processes.xml");
        JSONObject result=new JSONObject().put("legacyBefore",legacy.lastModified());
        if(seconds>0) observeWrites(context,prefsDir,result,Math.min(180,seconds));
        LiveDiagnosticValues.requestForExport();
        JSONArray hosts=new JSONArray();
        for(String raw:TelemetryCapture.collect(() -> RuntimeStateStore.requestEvidence(context, true)).values()){
            JSONObject snapshot=new JSONObject(raw);
            JSONArray hooks=snapshot.optJSONArray("hooks");
            hosts.put(new JSONObject().put("process",snapshot.optString("process"))
                    .put("pid",snapshot.optInt("pid")).put("version",snapshot.optString("moduleVersion"))
                    .put("receivedAt",snapshot.optLong("receivedAt")).put("hooks",hooks==null?0:hooks.length()));
        }
        result.put("hosts",hosts).put("legacyAfter",legacy.lastModified());
        JSONArray files=new JSONArray();
        for(File directory:new File[]{prefsDir,context.getFilesDir()}){
            File[] entries=directory.listFiles();
            if(entries!=null)for(File file:entries)if(file.isFile()&&!Files.isSymbolicLink(file.toPath())){
                files.put(new JSONObject().put("name",file.getName()).put("size",file.length())
                        .put("inode",Os.stat(file.getPath()).st_ino).put("modified",file.lastModified()));
            }
        }
        return result.put("competitiveReady",AppConfig.diagnosticValue(context,CompetitiveKeyOptions.READY)).put("files",files).put("liftAvailable",!LiveDiagnosticValues.read(LiftArcOptions.STATUS).isEmpty())
                .put("gestureAvailable",!LiveDiagnosticValues.read(AtomicWorkbenchConfig.READY).isEmpty());
    }
    static JSONObject verifyExport(Context context)throws Exception {
        File file=LogExportCache.acquire(context.getCacheDir(),"duo-log-"+java.util.UUID.randomUUID()+".txt",System.currentTimeMillis());
        try{
            DiagnosticExport.write(context,file,()->false);
            boolean finished=false;int hosts=0;
            try(java.io.BufferedReader reader=Files.newBufferedReader(file.toPath())){
                for(String line;(line=reader.readLine())!=null;){
                    if(line.startsWith("freshCaptureProcesses="))hosts=Integer.parseInt(line.substring(line.indexOf('=')+1,line.indexOf(';')));
                    if(line.startsWith("collectionFinished="))finished=true;
                }
            }
            if(!finished||hosts==0)throw new AssertionError("Incomplete live report");
            return new JSONObject().put("bytes",file.length()).put("collectedProcesses",hosts).put("finished",true);
        }finally{LogExportCache.release(file);}
    }
    private static void observeWrites(Context context,File directory,JSONObject result,int seconds)throws Exception {
        SharedPreferences values=context.getSharedPreferences(AppConfig.DIAGNOSTICS,0);
        SharedPreferences evidence=context.getSharedPreferences(DiagnosticEvidenceStore.STORE,0);
        Map<String,Integer> counts=new LinkedHashMap<>();
        SharedPreferences.OnSharedPreferenceChangeListener listener=(store,key)->{
            synchronized(counts){counts.merge((store==values?"value/":"evidence/")+key,1,Integer::sum);}
        };
        FileObserver observer=new FileObserver(directory,FileObserver.CLOSE_WRITE){
            @Override public void onEvent(int event,String name){
                synchronized(counts){counts.merge("file/"+name,1,Integer::sum);}
            }
        };
        values.registerOnSharedPreferenceChangeListener(listener);evidence.registerOnSharedPreferenceChangeListener(listener);
        observer.startWatching();
        try {SystemClock.sleep(seconds*1000L);}
        finally {
            observer.stopWatching();
            values.unregisterOnSharedPreferenceChangeListener(listener);evidence.unregisterOnSharedPreferenceChangeListener(listener);
        }
        synchronized(counts){result.put("changes",new JSONObject(counts));}
    }
}
