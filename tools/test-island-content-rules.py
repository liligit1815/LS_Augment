"""Actual text rules and Android presentation adapter; source identities/actions remain independent."""
import ast
import os
from pathlib import Path
import subprocess
import tempfile

ROOT=Path(__file__).resolve().parents[1]
fixture=ROOT/'tools/test-island-ongoing-notifications.py'
tree=ast.parse(fixture.read_text('utf-8'))
end=next(i for i,n in enumerate(tree.body) if isinstance(n,ast.With))
scope={'__file__':str(fixture)}
exec(compile(ast.Module(body=tree.body[:end],type_ignores=[]),str(fixture),'exec'),scope)
files=dict(scope['files'])
src=ROOT/'android/app/src/main/java/ls/augment/com'
files['ls/augment/com/hook/IslandContentPresentation.java']=(src/'hook/IslandContentPresentation.java').read_text('utf-8')
files['ls/augment/com/hook/TestIslandContent.java']=r'''package ls.augment.com.hook;
import java.util.*;import ls.augment.com.*;import android.content.*;import android.app.*;import android.service.notification.*;
public class TestIslandContent {
 static int checks;static void check(boolean ok,String why){checks++;if(!ok)throw new AssertionError(why);}
 static String expr(String expression,Map<String,String> vars){return IslandTextExpression.render(expression,vars,"ORIGINAL");}
 public static void main(String[] args){
  var vars=new HashMap<String,String>();vars.put("title","配置 A");vars.put("text","  ↑ 2 KiB/s ↓ 3 MiB/s  ");vars.put("subtext","↑ 1 GiB ↓ 2 GiB");
  check(expr("${text}",vars).contains("MiB/s"),"speed selects text");
  check(!expr("${subtext}",vars).contains("/s"),"total stays separate");
  check(expr("${trim(text)}",vars).equals("↑ 2 KiB/s ↓ 3 MiB/s"),"trim");
  check(expr("${regex(text, \"([0-9]+) KiB\", 1)}",vars).equals("2"),"regex capture");
  check(expr("${regex(text, \"[0-9]{1,2} MiB\")}",vars).equals("3 MiB"),"quoted regex brace");
  check(expr("${replace(title, \"(配置)\", \"$1名称\")}",vars).equals("配置名称 A"),"replacement group");
  check(expr("${replace(title, '配置', '名称,设置')}",vars).equals("名称,设置 A"),"quoted comma");
  check(expr("${default}",vars).equals("ORIGINAL"),"explicit source fallback");
  check(expr("${info}",vars).equals("ORIGINAL"),"missing value fallback");
  check(expr("${regex(text, \"missing\")}",vars).equals("ORIGINAL"),"no regex match fallback");
  check(expr("${unknown}",vars).equals("ORIGINAL"),"unknown variable fallback");
  for(String bad:new String[]{"${text", "${trim(unknown)}", "${replace(text, \"[\", \"x\")}","${regex(text, \"(x)\", 2)}",
   "${replace(text, \"(x)\", \"$9\")}","${trim(trim(text))}","x".repeat(321),"\u0000","\uD800"})check(!IslandTextExpression.error(bad).isEmpty(),"reject invalid "+bad);
  check(IslandTextExpression.error("🙂 ${text}\n${subtext}").isEmpty(),"unicode newline allowed");
  vars.put("text","a".repeat(6000)+"!");long begin=System.nanoTime();
  check(expr("${regex(text, \"(a+)+$\")}",vars).equals("ORIGINAL"),"catastrophic regex budget fallback");
  check(System.nanoTime()-begin<2_000_000_000L,"bounded regex returns promptly");
  vars.put("text","a".repeat(10000));check(expr("${replace(text, \"a\", \"abcdefghij\")}",vars).equals("ORIGINAL"),"bounded replacement output");
  check(expr("${text}${text}",vars).equals("ORIGINAL"),"bounded joined result");
  String scene=IslandContentRules.key(0,"ongoing","",""),app=IslandContentRules.key(0,"ongoing","test.source",""),channel=IslandContentRules.key(0,"ongoing","test.source","状态,|~🙂");
  var rules=IslandContentRules.parse("");check(rules!=null&&rules.keys().isEmpty(),"empty means unchanged");
  rules=IslandContentRules.parse(rules.updated(scene,0,"${text}"));rules=IslandContentRules.parse(rules.updated(app,1,"${title}"));
  rules=IslandContentRules.parse(rules.updated(channel,0,"${subtext}"));
  check(rules.resolve(0,"ongoing","test.source","状态,|~🙂",0).equals("${subtext}"),"channel compact override");
  check(rules.resolve(0,"ongoing","test.source","状态,|~🙂",1).equals("${title}"),"title independently inherits app");
  check(rules.resolve(0,"ongoing","another.source","other",0).equals("${text}"),"scene fallback");
  check(rules.resolve(10,"ongoing","test.source","状态,|~🙂",0).isEmpty(),"other user isolated");
  check(rules.resolve(0,"notifications","test.source","状态,|~🙂",0).isEmpty(),"other scene isolated");
  rules=IslandContentRules.parse(rules.updated(channel,0,""));check(rules.resolve(0,"ongoing","test.source","状态,|~🙂",0).equals("${text}"),"clear resumes inheritance");
  rules=IslandContentRules.parse(rules.updated(channel,0,"${default}"));check(rules.resolve(0,"ongoing","test.source","状态,|~🙂",0).equals("${default}"),"explicit default overrides parent");
  String raw=rules.updated(channel,2,"${text}\n${subtext}");check(raw.equals(IslandContentRules.normalize(raw)),"canonical codec roundtrip");
  var oldRules=IslandContentRules.parse(raw);check(oldRules.layout(0,"ongoing","test.source","状态,|~🙂").equals("auto"),"old text rules keep automatic layout");
  var withLayout=IslandContentRules.parse(oldRules.updated(scene,IslandContentRules.LAYOUT,"text_progress"));
  check(withLayout.resolve(0,"ongoing","test.source","状态,|~🙂",0).equals("${default}")&&withLayout.layout(0,"ongoing","test.source","状态,|~🙂").equals("text_progress"),"layout inherits independently of text");
  withLayout=IslandContentRules.parse(withLayout.updated(channel,IslandContentRules.LAYOUT,"auto"));
  check(withLayout.layout(0,"ongoing","test.source","状态,|~🙂").equals("auto"),"explicit automatic layout overrides parent");
  check(withLayout.updated(channel,IslandContentRules.LAYOUT,"${text}")==null,"text expression cannot be injected as a layout");
  for(String layout:IslandContentRules.LAYOUTS){String encoded=oldRules.updated(channel,IslandContentRules.LAYOUT,layout);check(encoded.equals(IslandContentRules.normalize(encoded)),"layout codec "+layout);}
  check(IslandContentRules.parse(channel+"~~~~unknown")==null,"unknown layout rejected");
  check(oldRules.updated(channel,IslandContentRules.LAYOUT,"").equals(raw),"clearing layout preserves legacy text encoding");
  var icons=IslandContentRules.parse(oldRules.updated(scene,IslandContentRules.COMPACT_ICON,"app_icon"));
  icons=IslandContentRules.parse(icons.updated(app,IslandContentRules.PANEL_ICON,"notif_large"));
  check(icons.icon(0,"ongoing","test.source","状态,|~🙂",false).equals("app_icon")&&icons.icon(0,"ongoing","test.source","状态,|~🙂",true).equals("notif_large"),"compact and panel icon independently inherit");
  check(icons.layout(0,"ongoing","test.source","状态,|~🙂").equals("auto")&&icons.resolve(0,"ongoing","test.source","状态,|~🙂",0).equals("${default}"),"artwork leaves text and layout rules intact");
  icons=IslandContentRules.parse(icons.updated(channel,IslandContentRules.COMPACT_ICON,"auto"));
  check(icons.icon(0,"ongoing","test.source","状态,|~🙂",false).equals("auto")&&icons.icon(0,"ongoing","test.source","状态,|~🙂",true).equals("notif_large"),"explicit auto overrides only one icon");
  check(icons.icon(10,"ongoing","test.source","状态,|~🙂",true).equals("auto"),"icon source profile isolated");
  for(int field:new int[]{IslandContentRules.COMPACT_ICON,IslandContentRules.PANEL_ICON}){
   for(String icon:IslandContentRules.ICONS){String encoded=oldRules.updated(channel,field,icon);check(encoded.equals(IslandContentRules.normalize(encoded)),"icon codec "+field+icon);}
   check(oldRules.updated(channel,field,"image_progress")==null&&oldRules.updated(channel,field,"${text}")==null,"reject layout/expression as icon");
   check(IslandContentRules.parse(oldRules.updated(channel,field,"app_icon")).updated(channel,field,"").equals(raw),"clearing last icon restores old text encoding");
  }
  check(IslandContentRules.parse(channel+"~~~~auto~unknown")==null&&IslandContentRules.parse(channel+"~~~~auto~~unknown")==null,"reject unknown persisted compact/panel icon");
  check(oldRules.updated(channel,IslandContentRules.PANEL_ICON+1,"auto")==null,"unknown future field cannot mutate current rules");
  check(!IslandNotificationProgress.of(null,null,null).present,"missing progress stays missing");
  check(IslandNotificationProgress.of(0,100,false).text().equals("0%"),"real zero preserved");
  check(IslandNotificationProgress.of(Integer.MAX_VALUE,Integer.MAX_VALUE,false).percent==100,"large progress does not overflow");
  check(IslandNotificationProgress.of(1,3,false).percent==33,"fractional progress uses bounded integer percent");
  check(IslandNotificationProgress.of(null,null,true).indeterminate&&IslandNotificationProgress.of(null,null,true).text().isEmpty(),"indeterminate has no invented percent");
  for(Object[] invalid:new Object[][]{{-1,100,false},{101,100,false},{0,0,false},{"1",100,false},{1L,100,false},{1,100,"false"}})
    check(!IslandNotificationProgress.of(invalid[0],invalid[1],invalid[2]).present,"malformed progress rejected");
  check(IslandContentRules.parse(raw+","+raw)==null,"duplicate keys rejected");
  check(IslandContentRules.parse(raw+",")==null,"empty row rejected");
  check(IslandContentRules.parse("x".repeat(32769))==null,"config byte budget");
  for(String k:new String[]{IslandContentRules.key(-1,"ongoing","test.source",""),IslandContentRules.key(0,null,"test.source",""),IslandContentRules.key(0,"navigation","test.source",""),IslandContentRules.key(0,"ongoing","","channel")})check(k.isEmpty(),"invalid scope rejected");
  try{rules.keys().clear();throw new AssertionError("mutable keys");}catch(UnsupportedOperationException expected){checks++;}
  StatusBarNotification note=TestOngoing.note("instance",100);var context=new Context();
  Map<String,String> fields=IslandContentPresentation.fields(note,"Source App");
  check(fields.get("text").contains("/s")&&!fields.get("subtext").contains("/s"),"actual Android fields remain separate");
  var action=new IslandEvent.Action("source action",()->{});Object instance=new Object(),revision=new Object();
  var event=new IslandEvent("key","ongoing",0,note.getUid(),instance,revision,"title","detail","compact",null,()->{},List.of(action),64).source(note.getPackageName(),note.getNotification().getChannelId()).content(fields);
  String target=IslandContentRules.key(0,"ongoing",note.getPackageName(),note.getNotification().getChannelId());
  FeatureSettings.values.put(IslandContentRules.KEY,IslandContentRules.parse("").updated(target,0,"${text}"));
  var formatted=IslandContentPresentation.event(context,event);
  check(formatted.compact.equals(fields.get("text"))&&formatted.title.equals("title")&&formatted.detail.equals("detail"),"adapter alters selected field only");
  check(event.revision==revision&&event.instance==instance&&event.actions.get(0)==action&&event.title.equals("title"),"action and source revision untouched");
  fields.put("text","mutated");check(!event.contentFields.get("text").equals("mutated"),"immutable field snapshot");
  FeatureSettings.values.put(IslandContentRules.KEY,"");check(IslandContentPresentation.event(context,event).compact.equals("compact"),"clearing config restores existing event");
  FeatureSettings.values.put(IslandContentRules.KEY,"malformed");check(IslandContentPresentation.event(context,event).compact.equals("compact"),"invalid persisted config preserves native text");
  System.out.println("PASS content expressions/rules/Android adapter: "+checks+" checks");
 }
}'''
jdk=Path(os.environ.get('JAVA_HOME',r'C:/Program Files/Android/openjdk/jdk-21.0.8'))/'bin'
with tempfile.TemporaryDirectory(prefix='duo-island-content-') as tmp:
    folder=Path(tmp)
    for name,text in files.items():
        path=folder/name;path.parent.mkdir(parents=True,exist_ok=True);path.write_text(text,'utf-8')
    subprocess.run([str(jdk/'javac.exe'),'-encoding','UTF-8','-d',tmp,*map(str,folder.rglob('*.java'))],check=True)
    subprocess.run([str(jdk/'java.exe'),'-cp',tmp,'ls.augment.com.hook.TestIslandContent'],check=True)
