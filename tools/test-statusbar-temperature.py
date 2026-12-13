"""Run production temperature sampling, display and preview against synthetic sensor inputs."""
from pathlib import Path
import tempfile
import subprocess

src=Path(__file__).resolve().parents[1]/"android/app/src/main/java/ls/augment/com"
grid=(src/"hook/StatusBarGridHook.java").read_text(encoding="utf8")
preview=(src/"StatusBarEditorController.java").read_text(encoding="utf8")

def block(s,marker):
    p=s.index(marker)
    i=s.index('{',p)+1
    depth=1
    while depth:
        depth+=(s[i]=='{')-(s[i]=='}')
        i+=1
    return s[p:i]

start=grid.index('if(thermal){',grid.index('void sample(Map<String,String> values,int tickEpoch)'))
sample=grid[start:grid.index('if(!thermal&&itemEnabled("network"))',start)]
test=r'''
package ls.augment.com.hook;
import java.util.*;
class Temperatures {
    static int checks;
    static boolean hide,custom,missing;
    static final String CPU="cpu",GPU="gpu",BATTERY="battery_temp";
    static List<String> events=new ArrayList<>();
    static class HookTelemetry {static void event(String area,String code){events.add(code);}}
    static class Bundle {
        double getDouble(String id,double fallback){return missing?fallback:("cpu".equals(id)?37.25:36.125);}
    }
    static class Uri {static String parse(String uri){return uri;}}
    static class Context {
        Context getContentResolver(){return this;}
        Bundle call(String uri,String name,String unused,String extra){return new Bundle();}
    }
    Context context=new Context();
    static class FeatureSettings {
        static boolean enabled(Context c,String key){
            return key.endsWith("hide_units")?hide:key.endsWith("custom")&&custom;
        }
        static String text(Context c,String key,String fallback){return "tag°:";}
    }
    static class ConfigSchema {static boolean truthy(String value){return "1".equals(value);}}
    static class SystemUiOptions {static final String PREFIX="x_";}
    Map<String,String> config=new HashMap<>(),draft=new HashMap<>();
    boolean itemEnabled(String id){return true;}
    Long readLong(String path){
        if(path.endsWith("/temp"))return missing?null:310L;
        return path.endsWith("/current_now")?-5000L:4000000L;
    }
    String read(String path){return "";}
    String temperature(String k){return temperatureLabel(k)+"—";}
    String metricNumber(String k,double value){return StatusBarMetricsFormatter.number(value,0);}
    int number(String key){return 0;}
    String precisionKey(String key){return key;}
    int lastTemperatureState=-1;
    // METHODS
    Map<String,String> sample(){
        Map<String,String> values=new LinkedHashMap<>();
        values.putAll(sample(true));values.putAll(sample(false));
        return values;
    }
    int[] state={-1,-1};
    Map<String,String> sample(boolean thermal){
        Map<String,String> values=new LinkedHashMap<>();
        lastTemperatureState=state[thermal?1:0];
        // SAMPLE
        state[thermal?1:0]=lastTemperatureState;
        return values;
    }
    static void expect(Object actual,Object wanted){
        checks++;if(!wanted.equals(actual))throw new AssertionError(actual+" != "+wanted);
    }
    public static void main(String[] args){
        Temperatures t=new Temperatures();
        expect(String.join(" ",t.sample().values()),"C:37°C G:36°C B:31°C I:-5mA P:0W");
        expect(t.metricPreview(CPU),"C:37°C");
        expect(t.metricPreview(GPU),"G:36°C");
        expect(t.metricPreview(BATTERY),"B:34°C");
        expect(events,List.of("temperature_celsius","temperature_celsius"));
        for(int i=0;i<100;i++)t.sample();
        expect(events.size(),2);
        hide=true;t.draft.put("x_metrics_hide_units","1");
        expect(String.join(" ",t.sample().values()),"C:37 G:36 B:31 I:-5 P:0");
        expect(t.metricPreview(CPU),"C:37");
        custom=true;t.config.put("x_metrics_custom","1");t.config.put("x_metric_prefix_cpu","tag°:");
        expect(t.metricPreview(CPU),"tag°:37");
        expect(t.sample().get(CPU),"tag°:37");
        missing=true;
        expect(t.sample().get(GPU),"tag°:—");expect(t.sample().get(BATTERY),"tag°:—");
        missing=false;t.sample();
        expect(events,List.of("temperature_celsius","temperature_celsius","temperature_units_hidden","temperature_units_hidden",
                "temperature_unavailable","temperature_unavailable","temperature_recovered","temperature_recovered"));
        System.out.println("PASS status bar measurement output and editor: "+checks+" checks");
    }
}
'''
methods='\n'.join([block(grid,'void temperatureState('),block(grid,'String temperatureLabel('),
                   block(preview,'private String metricPreview(')])
with tempfile.TemporaryDirectory() as folder:
    harness=Path(folder)/"Temperatures.java"
    harness.write_text(test.replace('// METHODS',methods).replace('// SAMPLE',sample),encoding='utf8')
    subprocess.run(['javac','-encoding','UTF-8','--release','17','-d',folder,str(harness),
                    str(src/"hook/StatusBarMetricsFormatter.java")],check=True)
    subprocess.run(['java','-cp',folder,'ls.augment.com.hook.Temperatures'],check=True,timeout=25)
