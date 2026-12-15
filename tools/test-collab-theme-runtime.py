"""Exercise OEM XML selection, priority, local file fallback and legacy paths with actual hooks."""
from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
parent = ROOT / 'tools/test-collab-runtime.py'
scope = {'__file__': str(parent)}
exec(parent.read_text(encoding='utf8').split('with tempfile.TemporaryDirectory')[0], scope)
files = scope['files']
files['com/zte/beautify/view/common/tools/Utilities.java'] = files['com/zte/beautify/view/common/tools/Utilities.java'].replace(
    'public static int featureCalls', '''public static String getThemeResourceBaseDir(String id){
        return (String)AugmentModule.dispatch(Utilities.class,"getThemeResourceBaseDir",new Class[]{String.class},new Object[]{id},()->"/system/etc/custom_config/themes/");
    }
    public static String getStringSystemProperties(int other){return "unrelated";}
    public static int featureCalls''')
files['com/zte/beautify/model/local/parser/XmlParseResource.java'] = '''package com.zte.beautify.model.local.parser;
import android.content.Context;import java.util.*;
class BaseParser {
 public Context mResourceContext;
 protected List<String> generatePriorityList(String key){return List.of("native");}
 public int generatePriorityList(int wrong){return wrong;}
}
public class XmlParseResource extends BaseParser {public XmlParseResource(Context c){mResourceContext=c;}}
'''
files['ls/augment/com/hook/TestCollabRuntime.java'] = '''package ls.augment.com.hook;
import com.zte.beautify.view.common.tools.Utilities;
import com.zte.beautify.model.local.parser.XmlParseResource;
import android.content.Context;
import android.content.res.*;
import java.nio.file.*;
import java.util.*;
import java.io.File;
import ls.augment.com.CollabOptions;
public class TestCollabRuntime{
 static int checks;
 static void check(boolean pass,String why){checks++;if(!pass)throw new AssertionError(why);}
 static class Parser implements XmlResourceParser{
  int pos;boolean closed;String[] ids;
  Parser(String[] values){ids=values;}
  public int next(){return pos++<ids.length?START_TAG:END_DOCUMENT;}
  public int getAttributeCount(){return 2;}
  public String getAttributeName(int i){return i==1?"id":"label";}
  public String getAttributeValue(int i){return i==1?ids[pos-1]:"default_theme_64";}
  public String getName(){return "theme";}
  public void close(){closed=true;}
 }
 static class Catalog extends Resources{
  String name="nx809j_w_ip_mc_cn";String[] ids={"default_theme_64","default_theme_61"};Parser last;
  public int getIdentifier(String n,String t,String p){
    return n.equals("theme_wallpaper_config_"+name)&&"xml".equals(t)&&CollabThemeResources.PACKAGE.equals(p)?123:0;}
  public String getResourceTypeName(int id){return "xml";}
  public XmlResourceParser getXml(int id){return last=new Parser(ids);}
 }
 static Object priority(AugmentModule m,Context resource,String key,Object result)throws Throwable{
  var parser=new XmlParseResource(resource);
  var method=XmlParseResource.class.getSuperclass().getDeclaredMethod("generatePriorityList",String.class);
  return m.hooks.get(method).intercept(new AugmentModule.Call(parser,new Object[]{key},()->result));
 }
 public static void main(String[] args)throws Throwable{
  Path root=Path.of(args[0]);File dir=root.toFile();Catalog catalog=new Catalog();
  String base=CollabThemeResources.DIRECTORY,id="default_theme_64",prefix=CollabThemeResources.CONFIG;
  check(CollabThemeResources.inspect(catalog,0,dir).feature==null,"no zmtp means native");
  check(catalog.last.closed,"XML parser closed");
  Path storage=Files.createDirectories(root.resolve("IP_MC_W_CN"));Path file=Files.createFile(storage.resolve(id+".zmtp"));
  check(!CollabThemeResources.inspect(catalog,0,dir).verified(),"empty package");
  Files.writeString(file,"asset");
  var choice=CollabThemeResources.inspect(catalog,0,dir);
  check(choice.verified()&&choice.feature.equals(catalog.name),"verified native XML and local package");
  catalog.ids=new String[]{"default_theme_63","../default_theme_64"};
  check(CollabThemeResources.inspect(catalog,0,dir).feature==null,"wrong ID or traversal rejected");
  catalog.ids=new String[]{id};catalog.name="nx809j_c_ip_mc_cn";
  var alternate=CollabThemeResources.inspect(catalog,0,dir);
  check(alternate.verified()&&alternate.feature.equals(catalog.name),"alternate XML");
  Files.move(storage,root.resolve("IP_MC_CN"));
  check(CollabThemeResources.inspect(catalog,0,dir).property.equals("IP_MC_CN"),"alternate package folder");
  check(CollabThemeResources.inspect(catalog,1,dir).feature==null,"missing Golden XML does not select another style");
  catalog.name="nx809j_w_saga";catalog.ids=new String[]{"default_theme_63"};
  Files.writeString(Files.createDirectories(root.resolve("IP_PB_CN")).resolve("default_theme_63.zmtp"),"gold");
  var gold=CollabThemeResources.inspect(catalog,1,dir);
  check(gold.verified()&&gold.property.equals("IP_PB_CN"),"Golden Saga distinct");
  check(choice.baseDirectory(id,base+"work/").equals(base+"work/")&&choice.baseDirectory("default_theme_63",base).equals(base),"OEM work and foreign packages untouched");
  check(choice.baseDirectory(id,base).equals(base+"IP_MC_W_CN/"),"native directory recovery for verified IDs only");
  List<String> list=List.of("color_override","theme_wallpaper_config_nx809j_w_ip_mc_cn","stock");
  Object result=choice.prioritize(list);
  check(result.equals(List.of(list.get(1),list.get(0),"stock"))&&list.get(0).equals("color_override"),"advance selected entry without editing native order");
  check(choice.prioritize(result)==result,"idempotent priority");
  List<?> malformed=List.of(1,"bad");
  check(choice.prioritize(malformed)==malformed,"unknown list stays native");
  var cache=(Map<Integer,CollabThemeResources.Selection>)OemHooks.field(CollabThemeResources.class,"CACHE");
  cache.put(0,choice);cache.put(1,gold);
  AugmentModule m=new AugmentModule();AugmentModule.active=m;
  ClassLoader loader=TestCollabRuntime.class.getClassLoader();
  check(CollabUnlockHook.install(m,loader,"com.zte.beautify")==4&&m.hooks.size()==4,"four exact adapters, inherited priority method");
  var target=new Context(){public String getPackageName(){return CollabThemeResources.PACKAGE;}};
  check(priority(m,target,prefix,list)==list,"disabled stays native");
  FeatureSettings.set(CollabOptions.THEME,true);FeatureSettings.values.put(CollabOptions.THEME_VARIANT,"0");
  check(priority(m,target,prefix,list).equals(result),"real parser hook");
  check(priority(m,target,"other",list)==list&&priority(m,new Context(),prefix,list)==list,"scope restricted to theme config and context");
  check(Utilities.getStringSystemProperties(3).equals("unrelated"),"overload untouched");
  check(Utilities.getThemeResourceBaseDir(id).equals(base+"IP_MC_W_CN/"),"verified base directory");
  check(Utilities.getThemeResourceFeature().equals(choice.feature),"feature selected");
  FeatureSettings.values.put(CollabOptions.THEME_VARIANT,"1");
  check(Utilities.getThemeResourceFeature().equals(gold.feature)&&Utilities.getThemeResourceBaseDir(id).equals(base),"switches selection without stale overrides");
  check(Utilities.getStringSystemProperties("persist.vendor.custom.variant.id").equals("IP_PB_CN"),"matching variant ID");
  check(m.errors.isEmpty(),"no registration failures");
  System.out.println("PASS OEM theme catalog and priority: "+checks+" checks");
 }
}'''
with tempfile.TemporaryDirectory(prefix='duo-theme-') as tmp:
    sources = []
    for name, source in files.items():
        path = Path(tmp) / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(source, encoding='utf-8')
        sources.append(str(path))
    subprocess.run(['javac', '-encoding', 'UTF-8', '-d', tmp, *sources], check=True)
    subprocess.run(['java', '-cp', tmp, 'ls.augment.com.hook.TestCollabRuntime', tmp], check=True)
