package ls.augment.com;

import android.app.NotificationManager;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Binder;
import android.os.Process;

import java.util.LinkedHashMap;

/** Read-only feature configuration bridge for statically scoped Hook processes. */
public final class LSConfigProvider extends ContentProvider {
    private static final String FAN_CHANNEL = "ls_augment_fan_control";
    private static final int FAN_NOTIFICATION_ID = 2044;
    private static final Object RAPID_ROUTE_LOCK = new Object();
    private static final Object AUTOMATION_LOCK = new Object();
    private static volatile android.os.IBinder captureSurfaceController;
    private static volatile android.os.IBinder audioGainReadController;
    private static long audioGainDiscoveryAt=-1000;
    @Override
    public boolean onCreate() {
        if (getContext() != null) RecentsCardRadiusStore.onProviderCreated(getContext());
        removeLegacyFanNotification();
        // Rediscover the live SystemUI endpoint if this provider process was reclaimed.
        if(getContext()!=null)try{getContext().sendBroadcast(new Intent("ls.augment.com.CAPTURE_SURFACE_REDISCOVER").setPackage("com.android.systemui"));}catch(RuntimeException ignored) { }
        if(getContext()!=null)try{getContext().sendBroadcast(new Intent(AudioGainState.REDISCOVER).setPackage("android"));}catch(RuntimeException ignored){}
        if(getContext()!=null)try{getContext().sendBroadcast(new Intent(NativeIslandCardProtocol.REDISCOVER).setPackage("com.android.systemui"));}catch(RuntimeException ignored){}
        return true;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        Bundle result = new Bundle();
        if (getContext() == null) return result;
        if(IslandNextCalendar.METHOD.equals(method))return IslandNextCalendar.forSystemUi(getContext(),getCallingPackage(),Binder.getCallingUid());
        if (NativeIslandCardProtocol.METHOD.equals(method)) {
            int uid=Binder.getCallingUid();String caller=getCallingPackage();String[] packages=getContext().getPackageManager().getPackagesForUid(uid);
            long identity=Binder.clearCallingIdentity();
            try{return NativeIslandCardEndpoint.call(getContext(),arg,extras,uid,caller,packages);}
            finally{Binder.restoreCallingIdentity(identity);}
        }
        if(NativeIslandRecoveryStore.METHOD.equals(method)){
            int uid=Binder.getCallingUid();String caller=getCallingPackage();String[] packages=getContext().getPackageManager().getPackagesForUid(uid);
            long identity=Binder.clearCallingIdentity();
            try{return NativeIslandRecoveryStore.call(getContext(),arg,extras,uid,caller,packages);}
            finally{Binder.restoreCallingIdentity(identity);}
        }
        if (NativeIslandControl.METHOD.equals(method)) {
            int uid=Binder.getCallingUid();
            String caller=getCallingPackage();
            String[] packages=getContext().getPackageManager().getPackagesForUid(uid);
            long identity=Binder.clearCallingIdentity();
            try{return NativeIslandControl.call(getContext(),arg,extras,uid,caller,packages);}
            finally{Binder.restoreCallingIdentity(identity);}
        }
        if ("signal_style_read".equals(method)||"signal_style_select".equals(method)) {
            int uid=Binder.getCallingUid();
            String caller=getCallingPackage();
            String[] packages=getContext().getPackageManager().getPackagesForUid(uid);
            long identity=Binder.clearCallingIdentity();
            try{return SignalStyleControl.call(getContext(),method,arg,extras,uid,caller,packages);}
            finally{Binder.restoreCallingIdentity(identity);}
        }
        if ("competitive_key_shell".equals(method)) {
            int uid=Binder.getCallingUid();
            String caller=getCallingPackage();
            String[] packages=getContext().getPackageManager().getPackagesForUid(uid);
            if(arg!=null||uid!=Process.SYSTEM_UID||!"android".equals(caller)
                    ||packages==null||!java.util.Arrays.asList(packages).contains("android"))return result;
            long identity=Binder.clearCallingIdentity();
            try{return CompetitiveKeyControl.executeShell(getContext(),extras);}
            finally{Binder.restoreCallingIdentity(identity);}
        }
        if ("launcher_reset_read".equals(method)||"launcher_reset_ack".equals(method)||"launcher_reset_pages_clear".equals(method)) {
            if(arg!=null)return result;
            int uid=Binder.getCallingUid(),pid=Binder.getCallingPid();
            String caller=getCallingPackage();
            String[] packages=getContext().getPackageManager().getPackagesForUid(uid);
            long identity=Binder.clearCallingIdentity();
            try{return LauncherResetRuntime.call(getContext(),method,uid,pid,caller,packages,extras);}
            finally{Binder.restoreCallingIdentity(identity);}
        }
        if ("launcher_owned_read".equals(method)||"launcher_owned_write".equals(method)||"launcher_owned_import".equals(method)) {
            if(arg!=null)return result;
            int uid=Binder.getCallingUid(),pid=Binder.getCallingPid();
            String caller=getCallingPackage();
            String[] packages=getContext().getPackageManager().getPackagesForUid(uid);
            long identity=Binder.clearCallingIdentity();
            try{return LauncherOwnedStateStore.call(getContext(),method,uid,pid,caller,packages,extras);}
            finally{Binder.restoreCallingIdentity(identity);}
        }
        if ("health_ledger".equals(method)) {
            int uid=Binder.getCallingUid(),pid=Binder.getCallingPid();
            String caller=getCallingPackage();
            if(arg!=null||extras==null||uid/100000!=Process.myUid()/100000||!"com.mi.health".equals(caller))return result;
            try { if(getContext().getPackageManager().getApplicationInfo("com.mi.health",0).uid!=uid)return result; }
            catch(android.content.pm.PackageManager.NameNotFoundException absent){return result;}
            long identity=Binder.clearCallingIdentity();
            try{return HealthLedgerStore.call(getContext(),extras,uid,pid);}
            finally{Binder.restoreCallingIdentity(identity);}
        }
        if (ComboMotionPrivateCache.CALL.equals(method)) {
            if(arg!=null)return result;
            int uid=Binder.getCallingUid();
            String caller=getCallingPackage();
            String[] packages=getContext().getPackageManager().getPackagesForUid(uid);
            long identity=Binder.clearCallingIdentity();
            try{return ComboMotionPrivateCache.prepare(getContext(),uid,caller,packages,extras);}
            finally{Binder.restoreCallingIdentity(identity);}
        }
        if ("statusbar_inventory_publish".equals(method)) {
            if(Binder.getCallingUid()/100000!=Process.myUid()/100000)
                return StatusBarInventoryBridge.rejected("caller_user_mismatch",-1,-1,-1,-1,-1);
            String[] callers=getContext().getPackageManager().getPackagesForUid(Binder.getCallingUid());
            if(callers==null||!java.util.Arrays.asList(callers).contains("com.android.systemui"))
                return StatusBarInventoryBridge.rejected("caller_not_systemui",-1,-1,-1,-1,-1);
            result=StatusBarInventoryBridge.publishDetailed(extras==null?null:extras.getString("payload"));
            if(result.getBoolean("ok",false))getContext().getContentResolver().notifyChange(Uri.parse("content://ls.augment.com.config/statusbar-inventory"),null);
            return result;
        }
        if ("statusbar_inventory_get".equals(method)) {
            return Binder.getCallingUid()==Process.myUid()?StatusBarInventoryBridge.read():result;
        }
        if ("recovery_refresh".equals(method)) {
            // The user-run emergency Root script can request verification, never change config.
            if (Binder.getCallingUid() != Process.ROOT_UID) return result;
            long identity = Binder.clearCallingIdentity();
            try { result.putBoolean("ok", BootJobService.scheduleHiddenRefresh(getContext())); return result; }
            finally { Binder.restoreCallingIdentity(identity); }
        }
        if (!allowedCaller()) {
            if (StartupDiagnostics.CALL.equals(method)) result.putString("reason", "CALLER_DENIED");
            return result;
        }
        if (StartupDiagnostics.CALL.equals(method)) return StartupDiagnosticStore.record(getContext(), extras);
        if ("extra_dim_ownership".equals(method)) {
            int uid=Binder.getCallingUid();
            String caller=getCallingPackage();
            String[] packages=getContext().getPackageManager().getPackagesForUid(uid);
            if(arg!=null || extras!=null || uid!=Process.SYSTEM_UID || !"android".equals(caller)
                    || packages==null || !java.util.Arrays.asList(packages).contains("android"))return result;
            long identity=Binder.clearCallingIdentity();
            try{return ModuleSystemSettings.extraDimOwnership(getContext());}
            finally{Binder.restoreCallingIdentity(identity);}
        }
        if ("gfrc_recovery_read".equals(method) || "gfrc_recovery_write".equals(method)) {
            if(arg!=null)return result;
            int uid=Binder.getCallingUid(),pid=Binder.getCallingPid();
            String caller=getCallingPackage();
            String[] packages=getContext().getPackageManager().getPackagesForUid(uid);
            long identity=Binder.clearCallingIdentity();
            try{return GfrcRecoveryStore.call(getContext(),method,uid,pid,caller,packages,extras);}
            finally{Binder.restoreCallingIdentity(identity);}
        }
        if(AudioGainState.REGISTER.equals(method)||AudioGainState.GET.equals(method)){
            result.putString("state","invalid_argument");if(arg!=null)return result;
            int uid=Binder.getCallingUid();String caller=getCallingPackage();String[] packages=getContext().getPackageManager().getPackagesForUid(uid);
            boolean registering=AudioGainState.REGISTER.equals(method);String required=registering?"android":"com.android.systemui";result.putString("state","caller_identity");
            if(uid/100000!=Process.myUid()/100000||!required.equals(caller)||packages==null||!java.util.Arrays.asList(packages).contains(required))return result;
            if(registering){if(uid!=Process.SYSTEM_UID)return result;}
            else try{if(uid!=getContext().getPackageManager().getApplicationInfo("com.android.systemui",0).uid)return result;}
            catch(android.content.pm.PackageManager.NameNotFoundException unavailable){return result;}
            if(registering){
                result.putString("state","registration_contract");if(extras==null||extras.size()!=2||extras.getInt("version",-1)!=BuildConfig.VERSION_CODE)return result;
                android.os.IBinder endpoint=extras.getBinder("controller");result.putString("state","dead_registration_endpoint");
                if(endpoint==null||!endpoint.isBinderAlive())return result;
                if(endpoint==audioGainReadController){result.putBoolean("ok",true);result.putString("state","registered");return result;}
                try{endpoint.linkToDeath(()->{if(audioGainReadController==endpoint)audioGainReadController=null;},0);audioGainReadController=endpoint;result.putBoolean("ok",true);result.putString("state","registered");}catch(android.os.RemoteException ignored){result.putString("state","registration_died");}
            }else{
                result.putString("state","get_contract");if(extras!=null)return result;
                android.os.IBinder endpoint=audioGainReadController;result.putString("state","missing_endpoint");
                if(endpoint!=null&&endpoint.isBinderAlive()){result.putBinder("controller",endpoint);result.putInt("version",BuildConfig.VERSION_CODE);result.putString("state","ready");}
                else synchronized(LSConfigProvider.class){long now=android.os.SystemClock.elapsedRealtime();if(now-audioGainDiscoveryAt>=1000){audioGainDiscoveryAt=now;
                    long identity=Binder.clearCallingIdentity();try{getContext().sendBroadcast(new Intent(AudioGainState.REDISCOVER).setPackage("android"));}finally{Binder.restoreCallingIdentity(identity);}}}
            }
            return result;
        }
        if ("extra_dim_read".equals(method) || "extra_dim_select".equals(method)) {
            int caller=Binder.getCallingUid();
            if(arg!=null || !BrightnessRange.allowedCaller(caller,Process.myUid(),getCallingPackage(),
                    getContext().getPackageManager().getPackagesForUid(caller))
                    || caller!=Process.myUid() && !"com.android.systemui".equals(getCallingPackage()))return result;
            long identity=Binder.clearCallingIdentity();
            try{return ExtraDimControl.call(getContext(),method,extras);}
            finally{Binder.restoreCallingIdentity(identity);}
        }
        if ("brightness_read".equals(method) || "brightness_select".equals(method) || "brightness_observe".equals(method)) {
            int caller = Binder.getCallingUid();
            if (arg != null || !BrightnessRange.allowedCaller(caller,Process.myUid(),getCallingPackage(),
                    getContext().getPackageManager().getPackagesForUid(caller))) return result;
            long identity = Binder.clearCallingIdentity();
            try { return FullBrightnessControl.get(getContext()).call(method,extras); }
            finally { Binder.restoreCallingIdentity(identity); }
        }
        if (PowerModePolicy.CALL.equals(method)) {
            int caller = Binder.getCallingUid();
            if (!PowerModePolicy.allowedCaller(caller, Process.myUid(), getCallingPackage(),
                    getContext().getPackageManager().getPackagesForUid(caller))
                    || PowerModePolicy.command(arg) == null || extras != null) return result;
            long identity = Binder.clearCallingIdentity();
            try {
                if (!new AppConfig(getContext()).getBoolean(SystemUiOptions.POWER_MODES)) return result;
                return PowerModeControl.reboot(arg);
            } finally { Binder.restoreCallingIdentity(identity); }
        }
        if ("fan_driver_proof".equals(method) || "liquid_driver_proof".equals(method)) {
            boolean liquid="liquid_driver_proof".equals(method);
            boolean profiles=liquid&&LiquidCoolingPolicy.PROFILE_REQUEST.equals(arg);
            int uid=Binder.getCallingUid();
            String[] packages=getContext().getPackageManager().getPackagesForUid(uid);
            if((arg!=null&&!profiles) || extras!=null || uid/100000!=Process.myUid()/100000
                    || !"cn.nubia.fan".equals(getCallingPackage()) || packages==null
                    || !java.util.Arrays.asList(packages).contains("cn.nubia.fan"))return result;
            long identity=Binder.clearCallingIdentity();
            try{return liquid?LiquidCoolingProbe.read(profiles):FanDriverProbe.read();}finally{Binder.restoreCallingIdentity(identity);}
        }
        if ("fan_tile_read".equals(method) || "fan_tile_select".equals(method)) {
            int caller = Binder.getCallingUid();
            String[] packages = getContext().getPackageManager().getPackagesForUid(caller);
            if (!FanTilePolicy.allowedCaller(caller, Process.myUid(), getCallingPackage(), packages)) return result;
            long identity = Binder.clearCallingIdentity();
            try { return FanTileControl.call(getContext(), method, arg, extras); }
            finally { Binder.restoreCallingIdentity(identity); }
        }
        if ("runtime_snapshot".equals(method)) {
            Bundle runtime = RuntimeStateStore.snapshot(getContext());
            TelemetryCapture.decorate(runtime,Binder.getCallingUid(),Binder.getCallingPid(),arg);
            if(extras!=null)TelemetryCapture.competitiveObservation(Binder.getCallingUid(),Binder.getCallingPid(),arg,extras);
            LiveDiagnosticValues.decorate(runtime);
            return runtime;
        }
        if ("crash_fuse".equals(method)) {
            if (Binder.getCallingUid() != Process.SYSTEM_UID) return result;
            long identity = Binder.clearCallingIdentity();
            try { return CrashFuseStore.refresh(getContext(), extras); }
            finally { Binder.restoreCallingIdentity(identity); }
        }
        if (ShoulderQuickSwitchPolicy.CALL.equals(method)) return setShoulderCandidate(arg, extras);
        if ("capture_surface_register".equals(method)||"capture_surface_get".equals(method)) {
            int uid=Binder.getCallingUid();String[] packages=getContext().getPackageManager().getPackagesForUid(uid);
            boolean register="capture_surface_register".equals(method);
            String required=register?"com.android.systemui":"com.android.ztescreenshot";
            if(uid/100000!=Process.myUid()/100000||!required.equals(getCallingPackage())
                    ||packages==null||!java.util.Arrays.asList(packages).contains(required))return result;
            if(register) {
                android.os.IBinder binder=extras==null?null:extras.getBinder("controller");
                if(binder!=null&&binder.isBinderAlive())captureSurfaceController=binder;
            } else if(captureSurfaceController!=null&&captureSurfaceController.isBinderAlive())result.putBinder("controller",captureSurfaceController);
            return result;
        }
        if ("ota_url_set".equals(method)) {
            int uid=Binder.getCallingUid();String[] packages=getContext().getPackageManager().getPackagesForUid(uid);
            String url=extras==null?null:extras.getString("url");
            if(uid/100000!=Process.myUid()/100000||!"com.zte.zdm".equals(getCallingPackage())
                    ||packages==null||!java.util.Arrays.asList(packages).contains("com.zte.zdm")
                    ||!OtaBufferPolicy.validUrl(url)||!new AppConfig(getContext()).getBoolean(SystemOptions.key("ota_capture_url")))return result;
            boolean saved=OtaCapturedLinks.record(getContext().getSharedPreferences(OtaCapturedLinks.PREFS,0),url,System.currentTimeMillis());
            result.putBoolean("ok",saved);return result;
        }
        if ("ota_url_get".equals(method)) {
            if(Binder.getCallingUid()!=Process.myUid())return result;
            android.content.SharedPreferences capture=getContext().getSharedPreferences("ota_capture",0);
            result.putString("url",capture.getString("url",""));result.putLong("time",capture.getLong("time",0));return result;
        }
        if ("telemetry".equals(method)) return DiagnosticStore.record(getContext(),extras);
        if ("debug_export_logs".equals(method) && BuildConfig.DEBUG && (Binder.getCallingUid()==Process.myUid()||Binder.getCallingUid()==Process.ROOT_UID)) {
            long identity=Binder.clearCallingIdentity();
            java.io.File staging=null;
            try {
                long boundary=LogHistory.cutoff(getContext());
                staging=LogExportCache.acquire(getContext().getCacheDir(),"duo-log-"+java.util.UUID.randomUUID()+".txt",System.currentTimeMillis());
                DiagnosticExport.write(getContext(),staging,()->false);
                synchronized(LogHistory.LOCK){
                    if(boundary!=LogHistory.cutoff(getContext()))throw new IllegalStateException("日志已清空，请重新导出");
                    java.io.File file=new java.io.File(getContext().getFilesDir(),"last-diagnostic-export.txt");
                    java.nio.file.Files.move(staging.toPath(),file.toPath(),java.nio.file.StandardCopyOption.ATOMIC_MOVE,java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    result.putString("path",file.getPath());
                }
            } catch(Exception e){result.putString("error",e.toString());}
            finally {LogExportCache.release(staging);Binder.restoreCallingIdentity(identity);}
            return result;
        }
        if ("hardware_telemetry".equals(method)) {
            int uid=Binder.getCallingUid();
            String[] packages=getContext().getPackageManager().getPackagesForUid(uid);
            if(uid!=Process.myUid()&&uid!=Process.ROOT_UID&&(packages==null
                    ||(!java.util.Arrays.asList(packages).contains("com.android.systemui")
                    &&!java.util.Arrays.asList(packages).contains("cn.nubia.gameassist"))))return result;
            long identity=Binder.clearCallingIdentity();
            try{return HardwareTelemetry.read("statusbar".equals(arg));}finally{Binder.restoreCallingIdentity(identity);}
        }
        if ("fan_measurement".equals(method) && extras != null) {
            int caller = Binder.getCallingUid();
            String[] packages = getContext().getPackageManager().getPackagesForUid(caller);
            boolean fanCaller = packages != null
                    && java.util.Arrays.asList(packages).contains("cn.nubia.fan");
            if (!fanCaller) return result;
            String request = extras.getString("request", "");
            FanCalibrationData data = FanCalibrationData.parse(extras.getString("value", ""));
            AppConfig config = new AppConfig(getContext());
            if (!FanCalibrationData.validRequest(request, System.currentTimeMillis())
                    || !request.equals(config.get(ConfigSchema.FAN_CALIBRATION_REQUEST))
                    || data == null || !data.currentFor(FanHardwareIdentity.current())) return result;
            long identity = Binder.clearCallingIdentity();
            try {
                LinkedHashMap<String, String> updates = new LinkedHashMap<>();
                updates.put(ConfigSchema.FAN_MEASUREMENT, data.serialize());
                updates.put(ConfigSchema.FAN_CALIBRATION_REQUEST, "");
                AppConfig.SaveResult saved = config.save(updates);
                result.putBoolean("ok", saved.success);
                result.putString("message", saved.message);
                return result;
            } finally { Binder.restoreCallingIdentity(identity); }
        }
        if ("automation_execute".equals(method)||"automation_query".equals(method)) {
            // A scoped app is not allowed to trigger hidden-app operations.
            if (Binder.getCallingUid() != Process.SYSTEM_UID || extras == null) return result;
            String request = extras.getString("requestId", "");
            String screenEpoch=extras.getString("screenEpoch",request);
            if (!request.matches("[0-9]+:[0-9]+") || request.length() > 80
                    ||!request.startsWith(Binder.getCallingPid()+":")||!screenEpoch.matches("[0-9]+:[0-9]+")
                    ||screenEpoch.length()>80||!screenEpoch.startsWith(Binder.getCallingPid()+":")) return result;
            synchronized (AUTOMATION_LOCK) {
                AutomationDiagnosticState.State state=automationState();
                if("automation_query".equals(method)||state.containsRequest(request))
                    return automationReply(request,state.outcomeFor(request),state.messageFor(request));
                String unresolved=state.pendingRequestForEpoch(screenEpoch);
                if(unresolved!=null) {
                    Bundle unknown=automationReply(request,"UNKNOWN","本次息屏已有结果未确认的请求，仅允许查询原请求");
                    unknown.putString("pendingRequestId",unresolved);return unknown;
                }
                String previousSuccess=state.successForEpoch(screenEpoch);
                if(previousSuccess!=null)return automationReply(request,"SUCCEEDED",previousSuccess);
                long identity = Binder.clearCallingIdentity();
                try {
                    if(!state.reserve(request,screenEpoch,System.currentTimeMillis()))
                        return automationReply(request,"NOT_STARTED","请求状态未能持久保存，未执行隐藏操作");
                    if(!saveAutomationState(state,true,null,Process.myUid(),Process.myPid())) {
                        state.notStarted(request,"请求状态持久保存失败，未执行隐藏操作",System.currentTimeMillis());
                        saveAutomationState(state,false,null,Process.myUid(),Process.myPid());
                        return automationReply(request,"NOT_STARTED",state.executionMessage);
                    }
                    try {
                        RootHideManager.OperationResult operation=new RootHideManager(getContext()).runScreenOffAutomation();
                        state.complete(request,operation.success,operation.message,System.currentTimeMillis());
                        boolean saved=saveAutomationState(state,true,null,Process.myUid(),Process.myPid());
                        if(operation.success)getContext().getSharedPreferences(AppConfig.DIAGNOSTICS,0).edit()
                                .putString(AppConfig.AUTOMATION_LAST_EVENT,"screen_off;result="+operation.message
                                        +";ts="+System.currentTimeMillis()).apply();
                        return automationReply(request,saved?state.outcome:"UNKNOWN",
                                saved?operation.message:"执行结果持久记录未确认，仅允许查询本次请求");
                    }catch(RuntimeException|Error failure) {
                        state.uncertain(request,"execution_interrupted:"+failure,System.currentTimeMillis());
                        saveAutomationState(state,true,null,Process.myUid(),Process.myPid());
                        throw failure;
                    }
                } finally { Binder.restoreCallingIdentity(identity); }
            }
        }
        if ("rapid_route".equals(method)) {
            return recordRapidRoute(extras);
        }
        if ("snapshot".equals(method)) {
            ConfigSnapshot snapshot = new AppConfig(getContext()).configSnapshot();
            result.putBoolean("ok", true);
            result.putInt("sourceBuild", BuildConfig.VERSION_CODE);
            result.putInt("schemaVersion", snapshot.schemaVersion);
            result.putLong("revision", snapshot.revision);
            result.putLong("updatedAt", snapshot.updatedAt);
            result.putString("scope", snapshot.scope);
            result.putString("checksum", snapshot.checksum);
            result.putString("snapshot", snapshot.serialize());
            return result;
        }
        // Compatibility-only per-key read. New Hook code consumes only the
        // complete snapshot above and never combines this with Global values.
        if ("get".equals(method) && arg != null && ConfigSchema.isRuntimeKey(arg)) {
            result.putString("value", new AppConfig(getContext()).configSnapshot().get(arg));
            return result;
        }
        // Debug builds expose an app-UID/Root-only bridge for ADB integration
        // tests. Release builds and ordinary external UIDs cannot mutate
        // configuration through the exported read-only provider.
        if ("debug_set".equals(method) && BuildConfig.DEBUG
                && (Binder.getCallingUid() == Process.myUid()
                || Binder.getCallingUid() == Process.ROOT_UID)
                && arg != null && ConfigSchema.contains(arg) && extras != null) {
            LinkedHashMap<String, String> update = new LinkedHashMap<>();
            String value = extras.getString("value", "");
            if (extras.containsKey("encodedValue")) {
                try {
                    String encoded = extras.getString("encodedValue", "");
                    if (encoded.length() > 131072) return result;
                    value = new String(java.util.Base64.getDecoder().decode(encoded),
                            java.nio.charset.StandardCharsets.UTF_8);
                } catch (IllegalArgumentException ignored) { return result; }
            }
            update.put(arg, value);
            AppConfig.SaveResult saved = new AppConfig(getContext()).save(update);
            result.putBoolean("ok", saved.success);
            result.putString("message", saved.message);
            return result;
        }
        if ("recents_radius_publish".equals(method)) {
            if (arg != null) return result;
            int uid = Binder.getCallingUid(), pid = Binder.getCallingPid();
            String caller;
            try { caller = getCallingPackage(); }
            catch (SecurityException invalidCaller) { return result; }
            long identity = Binder.clearCallingIdentity();
            try { return RecentsCardRadiusStore.publish(getContext(), uid, pid, caller, extras); }
            finally { Binder.restoreCallingIdentity(identity); }
        }
        if ("diagnostic".equals(method)) {
            if(AutomationDiagnosticState.OWNER_KEY.equals(arg)) {
                if(Binder.getCallingUid()!=Process.SYSTEM_UID||extras==null)return result;
                AutomationDiagnosticState.Update update=AutomationDiagnosticState.Update.parse(extras.getString("value",""));
                if(update==null||!update.session.startsWith(Binder.getCallingPid()+":"))return result;
                synchronized(AUTOMATION_LOCK) {
                    AutomationDiagnosticState.State state=automationState();
                    if(!state.apply(update,RuntimeEnvironment.bootCount(getContext()))) {result.putBoolean("ok",true);return result;}
                    result.putBoolean("ok",saveAutomationState(state,false,extras,Binder.getCallingUid(),Binder.getCallingPid()));
                }
                return result;
            }
            ProviderDiagnostics.Result recorded = ProviderDiagnostics.record(getContext(), Binder.getCallingUid(), Binder.getCallingPid(),
                    arg, extras == null ? "" : extras.getString("value", ""),extras);
            return ProviderDiagnostics.reply(recorded);
        }
        if ("diagnostic_get".equals(method) && arg != null && arg.startsWith("ls_augment_")) {
            result.putString("value", AppConfig.diagnosticValue(getContext(),arg));
        }
        return result;
    }

    private AutomationDiagnosticState.State automationState() {
        return AutomationDiagnosticState.State.read(getContext().getSharedPreferences(AppConfig.DIAGNOSTICS,0).getAll());
    }
    private static Bundle automationReply(String request,String outcome,String message) {
        Bundle result=new Bundle();result.putInt("protocol",AutomationDiagnosticState.PROTOCOL);
        result.putString("requestId",request);result.putString("outcome",outcome);
        result.putBoolean("ok","SUCCEEDED".equals(outcome));result.putString("message",message);return result;
    }
    /** One atomic projection; only execution results generated here can clear execution failures. */
    private boolean saveAutomationState(AutomationDiagnosticState.State state,boolean durable,Bundle ownerEvidence,int uid,int pid) {
        android.content.SharedPreferences prefs=getContext().getSharedPreferences(AppConfig.DIAGNOSTICS,0);
        java.util.Map<String,?> previous=prefs.getAll();
        java.util.Map<String,String> values=state.values();values.put(AutomationDiagnosticState.LAST_ERROR,state.error());
        android.content.SharedPreferences.Editor edit=prefs.edit();
        for(java.util.Map.Entry<String,String> entry:values.entrySet())edit.putString(entry.getKey(),entry.getValue());
        if(durable) {if(!edit.commit())return false;} else edit.apply();
        Bundle local=new Bundle();local.putString("moduleVersion",BuildConfig.VERSION_NAME);
        local.putString("process",android.app.Application.getProcessName());
        local.putLong("observedAt",System.currentTimeMillis());local.putLong("observedElapsed",android.os.SystemClock.elapsedRealtime());
        for(java.util.Map.Entry<String,String> entry:values.entrySet()) {
            String key=entry.getKey(),value=entry.getValue();
            if(key.endsWith("legacy_unknown_error")||key.endsWith("request_ledger"))continue;
            boolean changed=!value.equals(previous.get(key));
            boolean ownerField=key.contains("bridge_")||key.endsWith("runtime_state")||key.contains("owner_");
            if(key.equals(AutomationDiagnosticState.LAST_ERROR))ownerField="CONFIG_BRIDGE".equals(state.errorSource())
                    ||"EXECUTION_TRANSPORT".equals(state.errorSource());
            if(changed||(ownerField&&ownerEvidence!=null)) {
                if(!(key.equals(AutomationDiagnosticState.LAST_ERROR)&&"LEGACY_UNKNOWN".equals(state.errorSource())))
                    DiagnosticEvidenceStore.record(getContext(),ownerField&&ownerEvidence!=null?uid:Process.myUid(),
                            ownerField&&ownerEvidence!=null?pid:Process.myPid(),key,value,
                            ownerField&&ownerEvidence!=null?ownerEvidence:local);
                if(changed&&key.endsWith("_error")) {
                    if(!value.isEmpty())AuditLog.write(getContext(),"DIAGNOSTIC_ERROR",key+"="+value);
                    else if(previous.get(key) instanceof String&&!((String)previous.get(key)).isEmpty())
                        AuditLog.write(getContext(),"DIAGNOSTIC_RECOVERED",key);
                }
            }
        }
        return true;
    }

    private Bundle setShoulderCandidate(String arg, Bundle extras) {
        Bundle result = new Bundle();
        result.putBoolean("ok", false);
        int callerUid = Binder.getCallingUid();
        try {
            String[] packages = getContext().getPackageManager().getPackagesForUid(callerUid);
            if (!ShoulderQuickSwitchPolicy.canWriteForUser(callerUid, Process.myUid(), getCallingPackage(), packages)
                    || !HookTargetRegistry.contains(ShoulderQuickSwitchPolicy.GAME_SPACE)) return result;
            if (arg != null || extras == null || extras.size() != 4
                    || !(extras.get("gamePackage") instanceof String)
                    || !(extras.get("tableId") instanceof Integer)
                    || !(extras.get("caseId") instanceof Long)
                    || !(extras.get("checked") instanceof Boolean)) return result;
            // Android allocates 100000 UIDs per user. Never accept a caller-supplied userId.
            ShoulderQuickSwitchPolicy.CaseRef ref = new ShoulderQuickSwitchPolicy.CaseRef(
                    callerUid / 100000, extras.getString("gamePackage"),
                    extras.getInt("tableId"), extras.getLong("caseId"));
            long identity = Binder.clearCallingIdentity();
            try {
                AppConfig config = new AppConfig(getContext());
                AppConfig.SaveResult saved = config.setShoulderCandidate(ref, extras.getBoolean("checked"));
                result.putBoolean("ok", saved.success);
                result.putString("message", saved.message);
                if (saved.success) {
                    ConfigSnapshot snapshot = config.configSnapshot();
                    result.putString("value", snapshot.get(ShoulderQuickSwitchPolicy.KEY));
                    result.putLong("revision", snapshot.revision);
                }
            } finally { Binder.restoreCallingIdentity(identity); }
        } catch (RuntimeException invalid) {
            result.putString("message", "肩键候选未保存：请求无效");
        }
        return result;
    }

    private boolean allowedCaller() {
        try {
            if (getContext() == null) return false;
            int uid = Binder.getCallingUid();
            if (uid == Process.myUid()) return true;
            // system_server has Linux UID 1000; its modern libxposed scope is
            // the pseudo-package "system", not an Android package name.
            if (uid == Process.SYSTEM_UID) return true;
            if (BuildConfig.DEBUG && uid == Process.ROOT_UID) return true;
            String[] packages = getContext().getPackageManager().getPackagesForUid(uid);
            if (packages == null) return false;
            for (String packageName : packages) {
                if ("ls.augment.com".equals(packageName)
                        || HookTargetRegistry.contains(packageName)) return true;
            }
            return false;
        } catch (Throwable ignored) { return false; }
    }

    private Bundle recordRapidRoute(Bundle extras) {
        Bundle result = new Bundle();
        if (extras == null || getContext() == null) return result;
        String[] callers = getContext().getPackageManager().getPackagesForUid(Binder.getCallingUid());
        boolean vendor = false;
        if (callers != null) for (String caller : callers) {
            vendor |= "cn.nubia.gamelauncher".equals(caller) || "cn.nubia.gameassist".equals(caller);
        }
        if (!vendor) return result;
        synchronized (RAPID_ROUTE_LOCK) {
            RapidFireCompatibility.Session session = RapidFireCompatibility.Session.parse(
                    new AppConfig(getContext()).configSnapshot().get(AppConfig.TGK_RAPID_FIRE_TEST_SESSION));
            if (session == null || !session.active(System.currentTimeMillis())
                    || !session.id.equals(extras.getString("sessionId"))
                    || !session.state.name().equals(extras.getString("phase"))) return result;
            String phase = session.state.name();
            RapidFireRouteEvidence fresh = RapidFireRouteEvidence.start(session.id, phase);
            if (fresh == null) return result;
            String key = RapidFireRouteEvidence.DIAGNOSTIC_PREFIX
                    + (session.state == RapidFireCompatibility.State.WAIT_LEFT ? "left" : "right");
            android.content.SharedPreferences diagnostics = getContext().getSharedPreferences(AppConfig.DIAGNOSTICS, 0);
            RapidFireRouteEvidence evidence = RapidFireRouteEvidence.parse(diagnostics.getString(key, ""));
            if (evidence == null || !evidence.matches(session.id, phase)) evidence = fresh;
            evidence.record(extras.getInt("upper", -1), extras.getInt("system", -1));
            diagnostics.edit().putString(key, evidence.serialize()).apply();
            result.putBoolean("ok", true);
        }
        return result;
    }

    private void removeLegacyFanNotification() {
        if (getContext() == null) return;
        try {
            NotificationManager manager = getContext().getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.cancel(FAN_NOTIFICATION_ID);
                manager.deleteNotificationChannel(FAN_CHANNEL);
            }
        } catch (RuntimeException ignored) {
            // Removing an old notice must not affect configuration or fan control.
        }
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection,
            String[] selectionArgs, String sortOrder) { return null; }
    @Override public android.os.ParcelFileDescriptor openFile(Uri uri,String mode) throws java.io.FileNotFoundException {
        if(getContext()==null||!"r".equals(mode)||!allowedCaller())throw new java.io.FileNotFoundException("read only");
        int uid=Binder.getCallingUid();String[] packages=getContext().getPackageManager().getPackagesForUid(uid);
        java.util.List<String> path=uri.getPathSegments();
        if(!path.isEmpty()&&"combo-motion".equals(path.get(0))) {
            String caller=getCallingPackage();
            long identity=Binder.clearCallingIdentity();
            try{return ComboMotionPrivateCache.open(getContext(),uid,caller,packages,uri,mode);}
            finally{Binder.restoreCallingIdentity(identity);}
        }
        if(path.size()==2&&"statusbar-icon".equals(path.get(0))) {
            if(uid/100000!=Process.myUid()/100000)throw new java.io.FileNotFoundException("same user only");
            if(uid!=Process.myUid()&&(packages==null||!java.util.Arrays.asList(packages).contains("com.android.systemui")))
                throw new java.io.FileNotFoundException("systemui reader only");
            String hash=path.get(1);
            if(!hash.matches("[0-9a-f]{64}")||(uid!=Process.myUid()&&!StatusBarAssetReferences.statusbarIcons(new AppConfig(getContext()).snapshot()).contains(hash)))
                throw new java.io.FileNotFoundException("unconfigured statusbar icon");
            return android.os.ParcelFileDescriptor.open(StatusBarAssetStore.file(getContext(),hash),android.os.ParcelFileDescriptor.MODE_READ_ONLY);
        }
        if(path.size()==2&&"gesture-icon".equals(path.get(0))) {
            if(uid!=Process.myUid()&&(packages==null||!java.util.Arrays.asList(packages).contains("com.android.systemui")))
                throw new java.io.FileNotFoundException("systemui reader only");
            String hash=path.get(1);
            if(!BackGestureIconPolicy.validAsset(hash))throw new java.io.FileNotFoundException("invalid gesture icon");
            AppConfig config=new AppConfig(getContext());
            if(!hash.equals(config.get(BackGestureIconPolicy.key(0,"asset")))
                    &&!hash.equals(config.get(BackGestureIconPolicy.key(1,"asset")))
                    &&!hash.equals(config.get(BackGestureIconPolicy.key(0,"background_asset")))
                    &&!hash.equals(config.get(BackGestureIconPolicy.key(1,"background_asset"))))
                throw new java.io.FileNotFoundException("unconfigured gesture icon");
            return android.os.ParcelFileDescriptor.open(LauncherIconStore.file(getContext(),hash),android.os.ParcelFileDescriptor.MODE_READ_ONLY);
        }
        if(path.size()==2&&"font".equals(path.get(0))) {
            if(uid/100000!=Process.myUid()/100000)throw new java.io.FileNotFoundException("same user only");
            if(uid!=Process.myUid()&&(packages==null||!java.util.Arrays.asList(packages).contains("com.android.systemui")))
                throw new java.io.FileNotFoundException("font reader only");
            String hash=path.get(1),reference="font:"+hash;
            if(!ManagedFont.reference(reference))throw new java.io.FileNotFoundException("invalid font");
            AppConfig config=new AppConfig(getContext());boolean used=uid==Process.myUid()
                    ||StatusBarAssetReferences.fonts(config.snapshot()).contains(hash);
            if(!used)throw new java.io.FileNotFoundException("unconfigured font");
            return android.os.ParcelFileDescriptor.open(ManagedFont.file(getContext(),hash),android.os.ParcelFileDescriptor.MODE_READ_ONLY);
        }
        if(uid!=Process.myUid()&&!(BuildConfig.DEBUG&&uid==0)
                &&(packages==null||!java.util.Arrays.asList(packages).contains("com.zte.mifavor.launcher")))throw new java.io.FileNotFoundException("launcher only");
        if(path.size()!=2||!"icon".equals(path.get(0)))throw new java.io.FileNotFoundException("unknown icon path");
        String hash=path.get(1);AppConfig iconConfig=new AppConfig(getContext());LauncherOverrides values=LauncherOverrides.parse(iconConfig.get(ConfigSchema.LAUNCHER_OVERRIDES));
        boolean used=hash.matches("[0-9a-f]{64}")&&hash.equals(iconConfig.get(LauncherOptions.CLEANUP_ICON));
        if(values!=null)for(LauncherOverrides.Entry e:values.entries())if(e.icon.equals(hash))used=true;
        if(!used)throw new java.io.FileNotFoundException("unconfigured icon");
        return android.os.ParcelFileDescriptor.open(LauncherIconStore.file(getContext(),hash),android.os.ParcelFileDescriptor.MODE_READ_ONLY);
    }
    @Override public String getType(Uri uri) { return null; }
    @Override public Uri insert(Uri uri, ContentValues values) { return null; }
    @Override public int delete(Uri uri, String selection, String[] selectionArgs) { return 0; }
    @Override public int update(Uri uri, ContentValues values, String selection,
            String[] selectionArgs) { return 0; }
}
