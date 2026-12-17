package ls.augment.com;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** One bounded, read-only sample. Never write charging policy or merge different supplies. */
final class BatteryHealthReader {
    private static final String CONTROL="/sys/class/qcom-battery/charge_control_en";
    static final String COMMAND="n=0; for d in /sys/class/power_supply/*; do "
            +"[ -r \"$d/type\" ] || continue; IFS= read -r t < \"$d/type\" || continue; "
            +"case \"$t\" in Battery|BMS) ;; *) continue;; esac; "
            +"n=$((n+1)); [ \"$n\" -le 32 ] || break; "
            +"printf '%s|type|%s\\n' \"$d\" \"$t\"; p=$(readlink -f \"$d\" 2>/dev/null) || p=$d; "
            +"if [ -n \"$p\" ] && [ -r /proc/self/mountinfo ] && "
            +"grep -Fq -e \" $d \" -e \" $d/\" -e \" $p \" -e \" $p/\" /proc/self/mountinfo; then "
            +"printf '%s|masked|1\\n' \"$d\"; continue; fi; "
            +"for f in "+String.join(" ",BatteryHealthData.FIELDS)+"; do "
            +"[ \"$f\" = type ] && continue; "
            +"if [ -r \"$d/$f\" ] && IFS= read -r v < \"$d/$f\"; then "
            +"printf '%s|%s|%s\\n' \"$d\" \"$f\" \"$v\"; fi; done; "
            +"if [ -r \"$d/uevent\" ]; then while IFS='=' read -r k v; do case \"$k\" in "
            +eventCases()+"esac; done < \"$d/uevent\"; fi; "
            +"if [ \"$d\" = "+BatteryHealthData.BATTERY+" ] && [ -r "+CONTROL+" ] && IFS= read -r v < "+CONTROL+"; then "
            +"printf '%s|control_enabled|%s\\n' \"$d\" \"$v\"; fi; done; exit 0";

    private static String eventCases(){
        StringBuilder script=new StringBuilder();
        for(String field:BatteryHealthData.STABLE)script.append("POWER_SUPPLY_").append(field.toUpperCase(Locale.ROOT))
                .append(") printf '%s|event_").append(field).append("|%s\\n' \"$d\" \"$v\";; ");
        return script.toString();
    }

    static final class Sample {
        final String raw,access,note;final long at;
        Sample(String raw,String access,String note,long at){this.raw=raw;this.access=access;this.note=note;this.at=at;}
    }

    static Sample read(Context context){
        String direct=readDirect();
        List<BatteryHealthData.Reading> readings=BatteryHealthData.parse(direct);
        if(!readings.isEmpty()&&readings.stream().allMatch(item->item.percent!=null||item.inconsistent))
            return finish(direct,"系统接口","");
        RootShell.Result root=RootShell.run(COMMAND,null,8,32768);
        boolean complete=root.isSuccess()&&(root.capture==null||root.capture.reliable());
        String note=complete?"":"部分电池数据需要 Root 读取，请在授权后重试。";
        if(root.timedOut)note="电池接口读取超时，请重试。";
        if(!complete)StartupDiagnostics.record("BATTERY_HEALTH_UNAVAILABLE","root_read:"+root.publicError(),null);
        if(complete&&!BatteryHealthData.parse(root.output).isEmpty())
            return finish(root.output,"系统接口（Root 读取）","");
        if(!readings.isEmpty())return finish(direct,"系统接口",note);
        if(complete)note="系统未提供可读取的电池容量接口。";
        return finish(framework(context),"Android 电池服务",note);
    }

    private static Sample finish(String raw,String access,String note){
        List<BatteryHealthData.Reading> readings=BatteryHealthData.parse(raw);
        if(readings.isEmpty())StartupDiagnostics.record("BATTERY_HEALTH_UNAVAILABLE","missing:battery_power_supply",null);
        for(BatteryHealthData.Reading reading:readings){
            String missing=(reading.full==null?"full_capacity;":"")+(reading.design==null?"design_capacity;":"")
                    +(reading.cycles==null?"cycle_count;":"")+(reading.percent==null&&reading.full!=null&&reading.design!=null?"capacity_ratio;":"")
                    +(reading.inconsistent?"inconsistent_source;":"");
            StartupDiagnostics.record(missing.isEmpty()?"BATTERY_HEALTH_READ":"BATTERY_HEALTH_UNAVAILABLE",
                    "source="+reading.source+";full="+reading.full+";design="+reading.design+";unit="+("mAh".equals(reading.unit)?"uAh":"uWh")+";cycles="+reading.cycles+";missing="+missing,null);
        }
        return new Sample(raw,access,note,System.currentTimeMillis());
    }

    private static String readDirect(){
        StringBuilder text=new StringBuilder();
        File[] nodes;
        try{nodes=new File("/sys/class/power_supply").listFiles();}catch(SecurityException unavailable){return "";}
        if(nodes==null)return "";
        Set<String> mounts=mounts();
        int count=0;
        for(File node:nodes){
            if(!node.getName().matches("[A-Za-z0-9_.:-]{1,100}"))continue;
            String type=value(new File(node,"type"));
            if(!"Battery".equals(type)&&!"BMS".equals(type))continue;
            if(++count>32)break;
            String path=node.getPath();
            append(text,path,"type",type);
            try{
                String real=node.getCanonicalPath();
                if(mounts.stream().anyMatch(m->m.equals(real)||m.startsWith(real+"/")||m.equals(path)||m.startsWith(path+"/"))){
                    append(text,path,"masked","1");
                    continue;
                }
            }catch(IOException|SecurityException unavailable){/* The event comparison is independent. */}
            for(String field:BatteryHealthData.FIELDS)if(!"type".equals(field))
                append(text,path,field,value(new File(node,field)));
            try(BufferedReader input=reader(new File(node,"uevent"))){
                for(int i=0;i<160;i++){
                    String line=input.readLine();
                    if(line==null)break;
                    for(String field:BatteryHealthData.STABLE){
                        String key="POWER_SUPPLY_"+field.toUpperCase(Locale.ROOT)+"=";
                        if(line.startsWith(key))append(text,path,"event_"+field,line.substring(key.length()));
                    }
                }
            }catch(IOException|SecurityException unavailable){/* The per-property files may still work. */}
            if(BatteryHealthData.BATTERY.equals(path))append(text,path,"control_enabled",value(new File(CONTROL)));
        }
        return text.toString();
    }

    private static BufferedReader reader(File file)throws IOException{
        return new BufferedReader(new InputStreamReader(new FileInputStream(file),StandardCharsets.UTF_8));
    }
    private static Set<String> mounts(){
        Set<String> paths=new HashSet<>();
        try(BufferedReader input=reader(new File("/proc/self/mountinfo"))){
            for(int i=0;i<8192;i++){
                String line=input.readLine();
                if(line==null)break;
                String[] parts=line.split(" ",6);
                if(parts.length>=5&&parts[4].startsWith("/sys/"))paths.add(parts[4]);
            }
        }catch(IOException|SecurityException unavailable){/* Not exposed in every process. */}
        return paths;
    }
    private static String value(File file){
        try(FileInputStream stream=new FileInputStream(file)){
            byte[] bytes=stream.readNBytes(129);
            return bytes.length>128?null:new String(bytes,StandardCharsets.UTF_8).trim();
        }catch(IOException|SecurityException unavailable){return null;}
    }
    private static void append(StringBuilder text,String source,String key,String value){
        if(value!=null&&!value.isEmpty()&&value.length()<=128&&value.indexOf('\n')<0&&value.indexOf('|')<0)
            text.append(source).append('|').append(key).append('|').append(value).append('\n');
    }

    // Public values remain useful without sysfs access. No full/design pair is inferred from SOC.
    static String framework(Context context){
        StringBuilder text=new StringBuilder();
        String source=BatteryHealthData.FRAMEWORK;
        try{
            Intent event=context.registerReceiver(null,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if(event!=null){
                int level=event.getIntExtra(BatteryManager.EXTRA_LEVEL,-1),scale=event.getIntExtra(BatteryManager.EXTRA_SCALE,-1);
                if(level>=0&&level<=scale&&scale>0)append(text,source,"capacity",String.valueOf(Math.round(level*100d/scale)));
                int status=event.getIntExtra(BatteryManager.EXTRA_STATUS,-1);
                if(status==BatteryManager.BATTERY_STATUS_FULL)append(text,source,"status","Full");
                if(status==BatteryManager.BATTERY_STATUS_CHARGING)append(text,source,"status","Charging");
                if(status==BatteryManager.BATTERY_STATUS_DISCHARGING)append(text,source,"status","Discharging");
                if(status==BatteryManager.BATTERY_STATUS_NOT_CHARGING)append(text,source,"status","Not charging");
                int mv=event.getIntExtra(BatteryManager.EXTRA_VOLTAGE,-1);
                if(mv>0)append(text,source,"voltage_now",String.valueOf(mv*1000L));
                if(event.hasExtra(BatteryManager.EXTRA_TEMPERATURE))
                    append(text,source,"temp",String.valueOf(event.getIntExtra(BatteryManager.EXTRA_TEMPERATURE,Integer.MIN_VALUE)));
                if(event.hasExtra(BatteryManager.EXTRA_CYCLE_COUNT))
                    append(text,source,"cycle_count",String.valueOf(event.getIntExtra(BatteryManager.EXTRA_CYCLE_COUNT,-1)));
            }
            BatteryManager service=context.getSystemService(BatteryManager.class);
            if(service!=null){
                int counter=service.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER);
                int current=service.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
                if(counter>=0)append(text,source,"charge_counter",String.valueOf(counter));
                if(current!=Integer.MIN_VALUE)append(text,source,"current_now",String.valueOf(current));
            }
        }catch(RuntimeException unavailable){/* Keep any valid fields already collected. */}
        if(text.length()>0)append(text,source,"type","Battery");
        return text.toString();
    }
    private BatteryHealthReader(){}
}
