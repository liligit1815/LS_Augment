package ls.augment.com;

public final class TestBatteryHealthData {
    static int checks;
    static void check(boolean value,String message){checks++;if(!value)throw new AssertionError(message);}
    static String node(String name,String type,String fields){String root="/sys/class/power_supply/"+name+"|";return root+"type|"+type+"\n"+fields.replace("@",root);}
    static BatteryHealthData.Reading read(String fields){return BatteryHealthData.parse(node("battery","Battery",fields)).get(0);}
    public static void main(String[] args) throws java.io.IOException {
        BatteryHealthData.Reading measured=read("@charge_full|6842000\n@charge_full_design|8000000\n@cycle_count|187\n");
        check(Math.abs(measured.percent-85.525)<.0001,"Physical fixture estimates 85.525 percent");
        check(measured.full==6842000&&measured.design==8000000&&measured.cycles==187,"Original units and cycles retained");
        check("mAh".equals(measured.unit),"Charge unit is mAh after presentation conversion");
        check(read("@capacity|100\n@charge_counter|8000000\n@health|Good\n").percent==null,"Charge level, current counter and Good do not imply 100 percent health");
        for(String value:new String[]{"0","-1","bad","8000","9223372036854775807","1000000001"})
            check(read("@charge_full|6842000\n@charge_full_design|"+value+"\n").percent==null,"Reject missing/invalid/wrong-unit design: "+value);
        check(read("@charge_full|16000000\n@charge_full_design|8000000\n").percent==null,"Reject implausible capacity ratio");
        check(read("@charge_full|8200000\n@charge_full_design|8000000\n").percent==102.5,"Never silently cap learned capacity to 100 percent");
        check(read("@charge_full|4000000\n@energy_full_design|8000000\n").percent==null,"Never mix charge and energy units");
        BatteryHealthData.Reading energy=read("@energy_full|26000000\n@energy_full_design|30000000\n@cycle_count|0\n");
        check(energy.percent!=null&&"mWh".equals(energy.unit)&&energy.cycles==0,"Energy-only interface and zero cycles remain valid");
        check(read("@cycle_count|-1\n").cycles==null,"Missing cycle count is unavailable, not zero");
        String partial=node("battery","Battery","@charge_full|6842000\n");
        String other=node("bms","BMS","@charge_full_design|8000000\n");
        var separate=BatteryHealthData.parse(partial+other);
        check(separate.size()==2&&separate.get(0).percent==null&&separate.get(1).percent==null,"Different nodes cannot supply a misleading combined ratio");
        check(BatteryHealthData.parse(node("usb","USB","@charge_full|7000000\n@charge_full_design|8000000\n")).isEmpty(),"Ignore charger interfaces");
        check(BatteryHealthData.parse("/data/battery|type|Battery\n").isEmpty(),"Reject paths outside the power supply interface");
        check(BatteryHealthData.parse(null).isEmpty()&&BatteryHealthData.parse("x".repeat(32769)).isEmpty(),"Empty and oversized samples stay bounded");
        String full="@charge_full|6888000\n@charge_full_design|8000000\n";
        var near=read(full+"@charge_counter|6639000\n@capacity|100\n@status|Charging\n@voltage_now|4312000\n@current_now|211000\n@temp|290\n@cycle_count|207\n");
        check(near.percent==86.1&&near.level==100&&near.cycles==207,"Reported level is independent of health");
        check(near.remainingPercent>96.38&&near.remainingPercent<96.39&&near.counter==6639000,"Remaining charge uses same-node charge, not design or displayed SOC");
        check(near.chargeStatus().contains("仍在充电")&&near.voltage==4312000&&near.current==211000&&near.temperature==290,"At 100 percent the charge state can still be Charging");
        var actual=read("@charge_full|7044000\n@charge_full_design|8000000\n@charge_counter|7042000\n@capacity|100\n@status|Full\n");
        check("已充满".equals(actual.chargeStatus())&&actual.remainingPercent<100&&actual.percent==88.05,"Full and remaining counter may differ");
        check(read("@current_now|-2550000\n@temp|-50\n").current==-2550000&&read("@temp|-50\n").temperature==-50,"Retain current direction and temperatures below zero");
        check(read("@current_now|-2147483648\n").current==null&&read("@temp|3600\n").temperature==null&&read("@voltage_now|4300\n").voltage==null,"Reject sentinels and mismatched units");
        check(read("@charge_counter|-1\n").counter==null&&read(full+"@charge_counter|0\n").remainingPercent==0,"Invalid counter and empty counter are distinct");
        check(read("@capacity|101\n@status|mystery\n").level==null&&read("@status|mystery\n").status==null,"Reject invalid SOC and unrecognized charging states");
        check(read("@energy_full|26000000\n@energy_full_design|30000000\n@charge_counter|4000000\n").remainingPercent==null,"Never compare charge against energy");
        check(read("@charge_full|4000000\n@charge_counter|3456000\n").remainingPercent==86.4,"Charge ratio does not require design capacity");
        check(read(full+"@event_charge_full|6800000\n").percent==null&&read(full+"@event_charge_full|6800000\n").inconsistent,"Conflicting kernel event removes affected capacity");
        check(read(full+"@event_charge_full|6888000\n@cycle_count|207\n@event_cycle_count|0\n").cycles==null,"Ignore overlaid cycle count when event differs");
        check(read(full+"@event_cycle_count|207\n").cycles==207,"Recover a missing stable field only from the same supply");
        check(read(full+"@cycle_count|0\n@masked|1\n").cycles==null&&read(full+"@masked|1\n").percent==null,"Reject a masked interface");
        check(read(full+"@charge_full|8000000\n").percent==null,"Conflicting duplicates do not silently win");
        check("未启用".equals(read("@control_enabled|0\n@charge_control_end_threshold|80\n").threshold()),"An inactive cached threshold does not indicate charge limitation");
        check("无法核实".equals(read("@charge_control_end_threshold|80\n").threshold()),"A cached threshold alone cannot establish enablement");
        check("70% 至 80%".equals(read("@control_enabled|1\n@charge_control_start_threshold|70\n@charge_control_end_threshold|80\n").threshold()),"Report valid enabled thresholds");
        check(read("@control_enabled|1\n@charge_control_start_threshold|85\n@charge_control_end_threshold|80\n").threshold().contains("未知"),"Reject reversed controller thresholds");
        var framework=BatteryHealthData.parse(("~type|Battery\n~charge_full|8000000\n~charge_full_design|8000000\n~capacity|97\n~cycle_count|35\n").replace("~",BatteryHealthData.FRAMEWORK+"|")).get(0);
        check(framework.percent==null&&framework.level==97&&framework.cycles==35,"Public fallback cannot invent capacity");
        check(BatteryHealthData.parse(node("..","Battery","")).isEmpty(),"Reject traversal");
        check(BatteryHealthData.parse(other+partial).get(0).source.equals(BatteryHealthData.BATTERY),"Primary battery before an auxiliary BMS");
        String route="group/system_settings/battery";
        check(ModuleHierarchy.path("group/system_settings/battery_health").equals(ModuleHierarchy.path(route)),"old health link resolves to combined battery page");
        check(ModuleHierarchy.path(route).equals(java.util.List.of("home","target-system_settings",route)),"Health detection stays at the third level");
        check(ModuleHierarchy.sections("system_settings").stream().anyMatch(section->section.route().equals(route)),"System settings exposes its navigation");
        check(ModuleHierarchy.summary(ModuleHierarchy.group(route)).contains("电池健康度检测"),"combined page exposes read-only battery measurement");
        var sources=java.nio.file.Path.of(System.getProperty("repo.root","."),"android/app/src/main/java/ls/augment/com");
        String panel=java.nio.file.Files.readString(sources.resolve("BatteryHealthPanel.java"));
        String reader=java.nio.file.Files.readString(sources.resolve("BatteryHealthReader.java"));
        check(panel.contains("detect.setOnClickListener(button->state.detect(worker,ui.activity.getApplicationContext()))")&&panel.contains("next=BatteryHealthReader.read(context)"),"detect action runs the health reader");
        check(!panel.contains("restartScope")&&!panel.contains("RootShell.")&&!panel.contains("AppConfig"),"measurement must not dispatch a restart or change settings");
        check(reader.contains("RootShell.run(COMMAND,null,8,32768)")&&!reader.contains("FileOutputStream")&&!reader.contains("killall")&&!reader.contains("am force-stop"),"health reader keeps its bounded read-only operation");
        System.out.println("Battery health: "+checks+" parsing, unit isolation, fallback and navigation checks passed");
    }
}
