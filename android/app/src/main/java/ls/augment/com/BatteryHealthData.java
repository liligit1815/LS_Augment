package ls.augment.com;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Linux power_supply uses µAh, µWh, µA, µV and tenths of a degree Celsius.
 * See https://docs.kernel.org/power/power_supply_class.html . */
final class BatteryHealthData {
    static final String[] FIELDS={"type","charge_full","charge_full_design","energy_full","energy_full_design",
            "cycle_count","charge_counter","capacity","status","temp","voltage_now","current_now",
            "charge_control_start_threshold","charge_control_end_threshold"};
    static final String FRAMEWORK="android.os.BatteryManager";
    static final String BATTERY="/sys/class/power_supply/battery";
    static final class Reading {
        final String source,unit,reason,status;
        final Long full,design,cycles,counter,level,temperature,voltage,current,control,start,end;
        final Double percent,remainingPercent;
        final boolean inconsistent;

        Reading(String source,Map<String,String> fields){
            this.source=source;
            // A separate file can be overmounted. A mismatch with the same supply's
            // uevent invalidates that field, never the entire device's other readings.
            boolean masked="1".equals(fields.get("masked"));
            boolean conflict=false;
            for(String key:STABLE){
                String file=fields.get(key),event=fields.get("event_"+key);
                if(file!=null&&event!=null&&!file.equals(event)){
                    fields.remove(key);
                    conflict=true;
                }else if(file==null&&event!=null)fields.put(key,event);
            }
            inconsistent=masked||conflict;
            if(masked)fields.clear();
            if(FRAMEWORK.equals(source))for(String field:STABLE)if(!field.equals("cycle_count"))fields.remove(field);
            Long charge=capacity(fields.get("charge_full")),chargeDesign=capacity(fields.get("charge_full_design"));
            Long energy=capacity(fields.get("energy_full")),energyDesign=capacity(fields.get("energy_full_design"));
            boolean useEnergy=(charge==null||chargeDesign==null)&&energy!=null&&energyDesign!=null;
            full=useEnergy?energy:charge;
            design=useEnergy?energyDesign:chargeDesign;
            unit=useEnergy?"mWh":"mAh";
            cycles=number(fields.get("cycle_count"),0,100000);
            percent=ratio(full,design);
            level=number(fields.get("capacity"),0,100);
            counter=number(fields.get("charge_counter"),0,1000000000);
            // A remaining-charge counter is not an independent battery health estimate.
            remainingPercent=ratio(counter,charge);
            voltage=number(fields.get("voltage_now"),1000000,30000000);
            current=number(fields.get("current_now"),-100000000,100000000);
            temperature=number(fields.get("temp"),-500,1200);
            status=status(fields.get("status"));
            control=BATTERY.equals(source)?number(fields.get("control_enabled"),0,1):null;
            start=number(fields.get("charge_control_start_threshold"),0,99);
            end=number(fields.get("charge_control_end_threshold"),1,100);
            if(masked)reason="检测到电池接口被覆盖，本次读数无法核验。";
            else if(conflict)reason="同一接口的文件与内核事件读数不一致，已忽略冲突项，请重新检测。";
            else if(percent==null)reason=full==null||design==null?"缺少同一接口的满充和设计容量，无法估算健康度。":"容量比例异常，无法估算健康度。";
            else reason="";
        }

        String chargeStatus(){
            if("充电中".equals(status)&&Long.valueOf(100).equals(level))return "100% · 仍在充电";
            return status;
        }

        String threshold(){
            if(control==null)return "无法核实";
            if(control==0)return "未启用";
            if(end==null||start!=null&&start>=end)return "已启用，阈值未知";
            return start==null?end+"% 停充":start+"% 至 "+end+"%";
        }
    }
    static final String[] STABLE={"charge_full","charge_full_design","energy_full","energy_full_design","cycle_count"};

    static List<Reading> parse(String raw){
        Map<String,Map<String,String>> nodes=new LinkedHashMap<>();
        if(raw==null||raw.length()>32768)return new ArrayList<>();
        for(String line:raw.split("\\r?\\n")){
            String[] parts=line.trim().split("\\|",-1);
            if(parts.length!=3||!FRAMEWORK.equals(parts[0])&&!parts[0].matches("/sys/class/power_supply/[A-Za-z0-9_.:-]{1,100}")
                    ||parts[0].endsWith("/.")||parts[0].endsWith("/..")
                    ||!known(parts[1])||parts[2].length()>128)continue;
            if(!nodes.containsKey(parts[0])&&nodes.size()>=32)continue;
            Map<String,String> node=nodes.computeIfAbsent(parts[0],key->new LinkedHashMap<>());
            String prior=node.putIfAbsent(parts[1],parts[2]);
            if(prior!=null&&!prior.equals(parts[2]))node.put("masked","1");
        }
        List<Reading> result=new ArrayList<>();
        for(Map.Entry<String,Map<String,String>> node:nodes.entrySet()){
            String type=node.getValue().get("type");
            if("Battery".equalsIgnoreCase(type)||"BMS".equalsIgnoreCase(type))result.add(new Reading(node.getKey(),node.getValue()));
        }
        result.sort(Comparator.comparingInt(r->BATTERY.equals(r.source)?0:1));
        return result;
    }
    private static boolean known(String name){
        return Arrays.asList(FIELDS).contains(name)||"masked".equals(name)||"control_enabled".equals(name)
                ||name.startsWith("event_")&&Arrays.asList(STABLE).contains(name.substring(6));
    }
    private static Double ratio(Long value,Long total){
        if(value==null||total==null)return null;
        double ratio=value*100d/total;
        return ratio<=150?ratio:null;
    }
    private static String status(String value){
        if(value==null)return null;
        switch(value){
            case "Full":return "已充满";
            case "Charging":return "充电中";
            case "Discharging":return "放电中";
            case "Not charging":return "未充电";
            default:return null;
        }
    }
    private static Long capacity(String value){return number(value,100000,1000000000);}
    private static Long number(String value,long min,long max){
        if(value==null||!value.matches("-?[0-9]{1,12}"))return null;
        long result=Long.parseLong(value);
        return result>=min&&result<=max?result:null;
    }
    private BatteryHealthData(){}
}
