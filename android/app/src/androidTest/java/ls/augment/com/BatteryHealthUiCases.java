package ls.augment.com;

import android.app.*;
import android.content.*;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.lang.reflect.Field;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.json.*;

/** Exercises production navigation, real on-device sampling and result retention without settings writes. */
final class BatteryHealthUiCases implements Application.ActivityLifecycleCallbacks {
    private static final String ROUTE="group/system_settings/battery",DIRECTORY="target-system_settings";
    private final Instrumentation test;private final Context context;private volatile Activity resumed;
    private final List<Activity> pages=new ArrayList<>();private final JSONArray layouts=new JSONArray(),screenshots=new JSONArray();
    private File directory;private int checks;
    private BatteryHealthUiCases(Instrumentation test){this.test=test;context=test.getTargetContext();}
    static JSONObject run(Instrumentation test)throws Exception{return new BatteryHealthUiCases(test).execute();}
    // Exercise the actual pages with the same deterministic data on hosts without an OEM gauge.
    static JSONObject layoutPreview(Instrumentation test)throws Exception{
        return new BatteryHealthUiCases(test).preview();
    }
    private JSONObject preview()throws Exception{
        Application app=(Application)context.getApplicationContext();
        app.registerActivityLifecycleCallbacks(this);
        AppConfig config=new AppConfig(context);
        Map<String,String> before=new LinkedHashMap<>(config.snapshot());
        try{
            directory=new File(context.getExternalFilesDir(null),"battery-game-layout");
            require(directory.isDirectory()||directory.mkdirs(),"Cannot create preview directory");
            verifySampler();
            String game="group/gaming/performance";
            for(String route:new String[]{game,ROUTE,"group/system_settings/display"}){
                String target=ModuleHierarchy.group(route).target;
                test.startActivitySync(new Intent(context,EnhancementSettingsActivity.class)
                        .putExtra("target",target).putExtra(ModuleNavigation.EXTRA_ROUTE,route)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
                Activity a=await(route,null);
                settle();
                String id=ModuleHierarchy.group(route).id;
                main(()->{
                    View path=tag(a,"page-path"),first=tag(a,"application-category:"+target+":"+id);
                    float density=a.getResources().getDisplayMetrics().density;
                    float gap=(top(first)-top(path)-path.getHeight())/density;
                    require(gap>=7.5&&gap<=12.5,"Navigation gap outside range: "+gap);
                    JSONObject layout=new JSONObject().put("page",id).put("gapDp",gap)
                            .put("fontScale",a.getResources().getConfiguration().fontScale)
                            .put("width",path.getRootView().getWidth()).put("height",path.getRootView().getHeight());
                    if(route.equals(game)){
                        View high=tag(a,"config:"+GameOptions.HIDE_AWAKENING_TIP);
                        View low=tag(a,"config:"+GameOptions.HIDE_POWER_SAVING_TIP);
                        require(high!=null&&low!=null,"Missing independent gear settings");
                        layout.put("lowAvailable",low!=null);
                        require(high.getWidth()==low.getWidth()&&Math.abs(high.getX()-low.getX())<1,"Switch alignment");
                        require(top(low)>top(high),"Energy switch order");
                    }
                    layouts.put(layout);
                    return null;
                });
                capture(id+"-top");
                if("display".equals(id))verifyRefresh(a);
                if(route.equals(ROUTE)){
                    main(()->{
                        BatteryHealthPanel.State s=state(a);
                        String raw=("~type|Battery\n~charge_full|6888000\n~charge_full_design|8000000\n~cycle_count|207\n"
                                +"~charge_counter|6639000\n~voltage_now|4312000\n~current_now|211000\n"
                                +"~capacity|100\n~temp|290\n~status|Charging\n").replace("~","/sys/class/power_supply/battery|");
                        s.sample=new BatteryHealthReader.Sample(raw,"模拟样本","",1700000000000L);
                        s.changed();
                        require("86.1%".contentEquals(((TextView)tag(a,"battery-health-percent")).getText()),"Capacity estimate");
                        require("6639 mAh".contentEquals(((TextView)tag(a,"battery-health-counter")).getText()),"Counter is independent");
                        require("96.4%".contentEquals(((TextView)tag(a,"battery-health-remaining")).getText()),"Remaining ratio");
                        require("100% · 仍在充电".contentEquals(((TextView)tag(a,"battery-health-status-value")).getText()),"Charging at 100");
                        require("4.312 V".contentEquals(((TextView)tag(a,"battery-health-voltage")).getText()),"Voltage unit");
                        require("211.0 mA".contentEquals(((TextView)tag(a,"battery-health-current")).getText()),"Current unit");
                        require("29.0 ℃".contentEquals(((TextView)tag(a,"battery-health-temperature")).getText()),"Temperature unit");
                        return null;
                    });
                    settle();
                    capture("battery-sample");
                }
                scrollBottom(a);
                capture(id+"-bottom");
                if(route.equals(ROUTE))verifyLimitControls(a);
            }
            require(before.equals(config.snapshot()),"Preview must not change settings");
            return new JSONObject().put("layouts",layouts).put("checks",checks).put("screenshots",screenshots);
        }finally{
            main(()->{for(Activity page:new ArrayList<>(pages))if(!page.isDestroyed())page.finish();return null;});
            app.unregisterActivityLifecycleCallbacks(this);
        }
    }
    /** Simulate only the probed capabilities. Exercise the production picker and cancel every change. */
    private void verifyRefresh(Activity page)throws Exception{
        Field panelField=EnhancementSettingsActivity.class.getDeclaredField("refreshRatePanel");
        panelField.setAccessible(true);
        RefreshRatePanel panel=main(()->(RefreshRatePanel)panelField.get(page));
        Field busy=RefreshRatePanel.class.getDeclaredField("busy");
        busy.setAccessible(true);
        long deadline=SystemClock.uptimeMillis()+15000;
        while(main(()->busy.getBoolean(panel))){
            require(SystemClock.uptimeMillis()<deadline,"Refresh probe timeout");
            SystemClock.sleep(40);
        }
        Display.Mode live=RefreshRateDevice.display(page).getMode();
        int hzNow=Math.round(live.getRefreshRate());
        RefreshRateState actual=RefreshRateState.inspect("auto,"+hzNow,RefreshRateState.AUTO,
                live.getPhysicalWidth(),live.getPhysicalHeight(),new float[]{live.getRefreshRate()});
        require(RefreshRateDevice.confirmActive(page,actual,hzNow),"Confirm current lit display mode");
        Spinner picker=main(()->{
            Display.Mode active=RefreshRateDevice.display(page).getMode();
            RefreshRateState sample=RefreshRateState.inspect("auto,60,90,120,144,165,185,200",
                    new RefreshRateState.Selection("4","1"),active.getPhysicalWidth(),active.getPhysicalHeight(),
                    new float[]{60,90,120,144,165,185,200}, RefreshRateState.LockPolicy.parse(0,null));
            java.lang.reflect.Method bind=RefreshRatePanel.class.getDeclaredMethod("bind",RefreshRateState.class);
            bind.setAccessible(true);
            bind.invoke(panel,sample);
            panel.onDisplayChanged(Display.DEFAULT_DISPLAY);
            Spinner s=(Spinner)tag(page,"refresh-rate-picker");
            require(s!=null&&s.getCount()==8,"Expected verified choices");
            if(!s.isShown())((ViewGroup)panel.view()).getChildAt(0).performClick();
            return s;
        });
        settle();
        capture("refresh-expanded");
        for(int hz:new int[]{165,185,200}){
            int index=main(()->{
                require(picker.isShown()&&picker.performClick(),"Picker must open");
                for(int i=0;i<picker.getCount();i++)if(("锁定 "+hz+" Hz").equals(picker.getItemAtPosition(i)))return i;
                throw new AssertionError("Missing "+hz+" Hz");
            });
            settle();
            View choice=main(()->{
                Field popup=picker.getClass().getDeclaredField("selectionDialog");
                popup.setAccessible(true);
                Dialog dialog=(Dialog)popup.get(picker);
                View item=dialog.getWindow().getDecorView().findViewWithTag("choice-option:"+index);
                require(item!=null,"Menu row exists");
                item.requestRectangleOnScreen(new android.graphics.Rect(0,0,item.getWidth(),item.getHeight()),true);
                return item;
            });
            capture("refresh-menu-"+hz);
            Dialog confirm=main(()->{
                require(fullyVisible(choice)&&choice.performClick(),"Choice reachable "+hz);
                Field field=RefreshRatePanel.class.getDeclaredField("confirm");
                field.setAccessible(true);
                Dialog d=(Dialog)field.get(panel);
                require(d!=null&&d.isShowing(),"High rate requires confirmation "+hz);
                return d;
            });
            capture("refresh-confirm-"+hz);
            main(()->{
                View accept=confirm.getWindow().getDecorView().findViewWithTag("glass-dialog-confirm");
                require(fullyVisible(accept),"Confirmation is visible");
                java.util.ArrayList<View> titles=new java.util.ArrayList<>();
                confirm.getWindow().getDecorView().findViewsWithText(titles,"锁定 "+hz+" Hz",View.FIND_VIEWS_WITH_TEXT);
                require(!titles.isEmpty()&&fullyVisible(titles.get(0)),"Check confirmation title "+hz);
                confirm.cancel();
                require(picker.getSelectedItemPosition()==4,"Cancel preserves the selected target");
                return null;
            });
        }
    }
    private static boolean fullyVisible(View view){
        android.graphics.Rect rect=new android.graphics.Rect();
        return view!=null&&view.getGlobalVisibleRect(rect)&&rect.height()>=view.getHeight()-1;
    }

    private void scrollBottom(Activity page)throws Exception{
        settle();
        main(()->{
            ScrollView scroll=(ScrollView)tag(page,"detail-scroll");
            scroll.scrollTo(0,scroll.getChildAt(0).getHeight());
            return null;
        });
        settle();
        require(main(()->!tag(page,"detail-scroll").canScrollVertically(1)),"Scroll reached the last row");
    }

    // Exercise Android's own shell and toybox with private, disposable inputs.
    private void verifySampler()throws Exception{
        java.nio.file.Path dir=java.nio.file.Files.createTempDirectory(context.getCacheDir().toPath(),"battery-reader-");
        try{
            java.nio.file.Path battery=java.nio.file.Files.createDirectories(dir.resolve("sys/class/power_supply/battery"));
            java.nio.file.Path qcom=java.nio.file.Files.createDirectories(dir.resolve("sys/class/qcom-battery"));
            writeFixture(battery.resolve("type"),"Battery\n");
            writeFixture(battery.resolve("charge_full"),"6888000\n");
            writeFixture(battery.resolve("charge_full_design"),"8000000\n");
            writeFixture(battery.resolve("charge_counter"),"6639000\n");
            writeFixture(battery.resolve("cycle_count"),"207\n");
            writeFixture(battery.resolve("status"),"Not charging\n");
            writeFixture(battery.resolve("charge_control_end_threshold"),"80\n");
            writeFixture(qcom.resolve("charge_control_en"),"1\n");
            writeFixture(battery.resolve("uevent"),"POWER_SUPPLY_CHARGE_FULL=6888000\nPOWER_SUPPLY_CYCLE_COUNT=207\nPOWER_SUPPLY_SERIAL_NUMBER=excluded\n");
            writeFixture(dir.resolve("mountinfo"),"");
            BatteryHealthData.Reading r=readFixture(dir);
            require(r.percent!=null&&r.percent==86.1&&r.counter==6639000&&r.cycles==207,"Android shell units");
            require("未充电".equals(r.status)&&"80% 停充".equals(r.threshold()),"Space in status and controller enable");
            writeFixture(battery.resolve("uevent"),"POWER_SUPPLY_CHARGE_FULL=6842000\n");
            require(readFixture(dir).percent==null,"Conflicting value suppressed");
            writeFixture(dir.resolve("mountinfo"),"101 1 0:10 / "+battery+"/cycle_count rw - tmpfs tmpfs rw\n");
            r=readFixture(dir);
            require(r.inconsistent&&r.cycles==null,"Overlay detected in mountinfo");
            List<BatteryHealthData.Reading> publicData=BatteryHealthData.parse(BatteryHealthReader.framework(context));
            require(!publicData.isEmpty()&&publicData.get(0).percent==null,"Public sample never extrapolates health");
        }finally{
            try(java.util.stream.Stream<java.nio.file.Path> files=java.nio.file.Files.walk(dir)){
                for(java.nio.file.Path sample:files.sorted(Comparator.reverseOrder()).toArray(java.nio.file.Path[]::new))
                    java.nio.file.Files.deleteIfExists(sample);
            }
        }
    }
    private void writeFixture(java.nio.file.Path file,String value)throws IOException{
        java.nio.file.Files.write(file,value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
    private BatteryHealthData.Reading readFixture(java.nio.file.Path dir)throws Exception{
        String script=BatteryHealthReader.COMMAND.replace("/sys/",dir+"/sys/").replace("/proc/self/mountinfo",dir+"/mountinfo");
        java.lang.Process child=new ProcessBuilder("/system/bin/sh","-c",script).redirectErrorStream(true).start();
        try{
            require(child.waitFor(5,java.util.concurrent.TimeUnit.SECONDS)&&child.exitValue()==0,"Sampler exits normally");
            String raw=new String(child.getInputStream().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8).replace(dir.toString(),"");
            require(!raw.contains("excluded")&&!raw.contains("SERIAL_NUMBER"),"Ignore unrelated event properties");
            BatteryHealthData.Reading result=BatteryHealthData.parse(raw).get(0);
            if(java.nio.file.Files.size(dir.resolve("mountinfo"))>0)require(raw.contains("|masked|1"),"Missing mount flag in "+raw);
            return result;
        }finally{child.destroy();}
    }
    private void verifyLimitControls(Activity page)throws Exception{
        // No OEM host is needed for the layout check. Never send an actual adjustment.
        if(main(()->tag(page,"charge-protection-action")!=null))return;
        ChargeProtectionPanel panel=main(()->{
            Field field=EnhancementSettingsActivity.class.getDeclaredField("ui");
            field.setAccessible(true);
            LinearLayout parent=(LinearLayout)tag(page,"battery-health-panel");
            ChargeProtectionPanel preview=new ChargeProtectionPanel((UiKit)field.get(page),parent);
            Bundle data=new Bundle();
            data.putInt(ChargeProtection.MODE,ChargeProtection.SMART);
            preview.render(ChargeProtection.READ,ChargeProtection.OK,data);
            View button=tag(page,"charge-protection-action");
            require(button.getVisibility()==View.GONE,"No operation in smart mode");
            data.putInt(ChargeProtection.MODE,ChargeProtection.OFF);
            preview.render(ChargeProtection.READ,ChargeProtection.OK,data);
            require("启用 80% 充电上限".contentEquals(((Button)button).getText()),"Restore is available");
            data.putInt(ChargeProtection.MODE,ChargeProtection.LIMIT_80);
            data.putInt(ChargeProtection.AUTO,1);
            data.putInt(ChargeProtection.THRESHOLD,85);
            preview.render(ChargeProtection.READ,ChargeProtection.OK,data);
            require(((TextView)tag(page,"charge-protection-status")).getText().toString().contains("85%"),"Separation setting is separate");
            return preview;
        });
        try{
            settle();
            scrollBottom(page);
            capture("charge-limit");
            Dialog dialog=main(()->{
                Button button=(Button)tag(page,"charge-protection-action");
                require(button.getHeight()>=47.5f*page.getResources().getDisplayMetrics().density,"Limit touch target");
                require(button.getFilterTouchesWhenObscured()&&button.performClick(),"Action opens protected confirmation");
                Field field=ChargeProtectionPanel.class.getDeclaredField("confirmation");
                field.setAccessible(true);
                return (Dialog)field.get(panel);
            });
            capture("charge-confirm");
            main(()->{
                View accept=dialog.getWindow().getDecorView().findViewWithTag("glass-dialog-confirm");
                require(dialog.isShowing()&&accept!=null&&accept.getFilterTouchesWhenObscured(),"Confirmation required");
                android.graphics.Rect rect=new android.graphics.Rect();
                require(accept.getGlobalVisibleRect(rect)&&rect.height()>=accept.getHeight()-1,"Confirmation button visible");
                dialog.cancel();
                return null;
            });
        }finally{main(()->{panel.close();return null;});}
    }
    private JSONObject execute()throws Exception{
        AppConfig config=new AppConfig(context);Map<String,String> before=new LinkedHashMap<>(config.snapshot());
        Application application=(Application)context.getApplicationContext();application.registerActivityLifecycleCallbacks(this);
        try{
            test.startActivitySync(new Intent(context,EnhancementSettingsActivity.class).putExtra("target","system_settings")
                    .putExtra(ModuleNavigation.EXTRA_ROUTE,DIRECTORY).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
            Activity menu=orient(await(DIRECTORY,null),false,DIRECTORY);
            directory=new File(context.getExternalFilesDir(null),"battery-health-ui-"+BuildConfig.VERSION_CODE+"-font"+context.getResources().getConfiguration().fontScale);
            require(directory.isDirectory()||directory.mkdirs(),"Evidence directory exists");
            main(()->{View link=tag(menu,"navigation:"+ROUTE);require(link!=null&&link.performClick(),"System settings opens health detection");return null;});
            Activity page=await(ROUTE,null);settle();layout(page,"initial");capture("01-initial");
            main(()->{require("开始检测".contentEquals(button(page).getText()),"Detection waits for an explicit action");require(button(page).performClick(),"Start button works");require(!button(page).isEnabled(),"Repeated clicks cannot queue duplicate reads");return null;});
            awaitSample(page);layout(page,"result");capture("02-result");
            BatteryHealthPanel.State state=state(page);require(state.sample!=null,"Actual sampler returned a result");
            long sampledAt=state.sample.at;
            List<BatteryHealthData.Reading> readings=BatteryHealthData.parse(state.sample.raw);
            require(!readings.isEmpty()&&readings.get(0).percent!=null,"Connected phone exposes a complete capacity pair");
            String expected=String.format(Locale.ROOT,"%.1f%%",readings.get(0).percent);
            require(expected.contentEquals(((TextView)tag(page,"battery-health-percent")).getText()),"Displayed estimate matches actual same-source capacities");
            main(()->{BatteryHealthReader.Sample saved=state.sample;
                state.sample=new BatteryHealthReader.Sample("/sys/class/power_supply/battery|type|Battery\n/system/ignored|capacity|100\n","fixture","",sampledAt);state.changed();
                require("无法计算".contentEquals(((TextView)tag(page,"battery-health-percent")).getText()),"Missing capacities never display false health");
                require("不可读取".contentEquals(((TextView)tag(page,"battery-health-cycles")).getText()),"Missing cycles never display zero");
                state.sample=saved;state.changed();return null;});
            main(()->{page.recreate();return null;});Activity recreated=await(ROUTE,page);settle();
            require(state(recreated)==state&&state(recreated).sample.at==sampledAt,"Recreation retains the result without repeating a read");
            Activity landscape=orient(recreated,true,ROUTE);layout(landscape,"landscape");capture("03-landscape");
            main(()->{((ScrollView)tag(landscape,"detail-scroll")).fullScroll(View.FOCUS_DOWN);return null;});settle();
            main(()->{android.graphics.Rect bounds=new android.graphics.Rect();View source=tag(landscape,"battery-health-source");
                require(source.getGlobalVisibleRect(bounds)&&bounds.height()>=source.getHeight()-1,"Landscape scroll reveals the complete data source");return null;});capture("03b-landscape-bottom");
            main(()->{((ScrollView)tag(landscape,"detail-scroll")).scrollTo(0,0);return null;});
            require(state(landscape).sample.at==sampledAt,"Rotation preserves detection time");
            Activity portrait=orient(landscape,false,ROUTE);layout(portrait,"portrait-restored");capture("04-portrait-restored");
            main(()->{require(button(portrait).performClick(),"Refresh button starts another measurement");return null;});awaitSample(portrait);
            require(state(portrait).sample.at>=sampledAt,"Refresh updates the sample");
            main(()->{require(tag(portrait,"breadcrumb:"+DIRECTORY).performClick(),"Breadcrumb returns to system settings");return null;});await(DIRECTORY,null);
            require(before.equals(config.snapshot()),"Detection and navigation preserve configuration");
            return new JSONObject().put("success",true).put("checks",checks).put("configurationUnchanged",true)
                    .put("estimatedHealth",readings.get(0).percent).put("fullMicroAh",readings.get(0).full)
                    .put("designMicroAh",readings.get(0).design).put("cycles",readings.get(0).cycles)
                    .put("layouts",layouts).put("screenshots",screenshots);
        }finally{
            main(()->{for(Activity page:new ArrayList<>(pages))if(!page.isDestroyed())page.finish();return null;});
            application.unregisterActivityLifecycleCallbacks(this);test.waitForIdleSync();require(before.equals(config.snapshot()),"Cleanup preserves configuration");
        }
    }
    private Activity orient(Activity page,boolean landscape,String route)throws Exception{
        int wanted=landscape?Configuration.ORIENTATION_LANDSCAPE:Configuration.ORIENTATION_PORTRAIT;
        if(page.getResources().getConfiguration().orientation==wanted)return page;
        main(()->{page.setRequestedOrientation(landscape?ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE:ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);return null;});
        Activity result=await(route,page);settle();require(result.getResources().getConfiguration().orientation==wanted,"Requested orientation is active");return result;
    }
    private void layout(Activity page,String label)throws Exception{settle();main(()->{
        View path=tag(page,"page-path"),first=tag(page,"application-category:system_settings:battery");float density=page.getResources().getDisplayMetrics().density;
        float gap=(top(first)-top(path)-path.getHeight())/density;require(gap>=7.5&&gap<=12.5,"Navigation gap is 8–12dp: "+gap);
        require(button(page).getHeight()/density>=47.5,"Detection action retains a 48dp touch target");
        layouts.put(new JSONObject().put("state",label).put("gapDp",gap).put("fontScale",page.getResources().getConfiguration().fontScale)
                .put("orientation",page.getResources().getConfiguration().orientation));return null;
    });}
    private void awaitSample(Activity page)throws Exception{long deadline=SystemClock.uptimeMillis()+20000;while(main(()->state(page).loading)){require(SystemClock.uptimeMillis()<deadline,"Detection completes within its deadline");SystemClock.sleep(40);}settle();}
    private Activity await(String route,Activity previous)throws Exception{long deadline=SystemClock.uptimeMillis()+25000;while(SystemClock.uptimeMillis()<deadline){Activity found=resumed;if(found!=null&&found!=previous&&route.equals(ModuleNavigation.route(found))&&main(found::hasWindowFocus))return found;SystemClock.sleep(40);}throw new AssertionError("Missing route "+route);}
    private static BatteryHealthPanel.State state(Activity page)throws Exception{Field field=EnhancementSettingsActivity.class.getDeclaredField("inputSession");field.setAccessible(true);Object session=field.get(page);field=session.getClass().getDeclaredField("batteryHealth");field.setAccessible(true);return (BatteryHealthPanel.State)field.get(session);}
    private static View tag(Activity page,String tag){return page.getWindow().getDecorView().findViewWithTag(tag);}
    private static Button button(Activity page){return (Button)tag(page,"battery-health-detect");}
    private static float top(View view){int[] xy=new int[2];view.getLocationInWindow(xy);return xy[1];}
    private void settle(){test.waitForIdleSync();SystemClock.sleep(250);}
    private void capture(String name)throws Exception{settle();android.graphics.Bitmap bitmap=test.getUiAutomation().takeScreenshot();require(bitmap!=null,"Screenshot available");File path=new File(directory,name+".png");try(FileOutputStream out=new FileOutputStream(path)){bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out);}finally{bitmap.recycle();}screenshots.put(path.getAbsolutePath());}
    private void require(boolean value,String message){checks++;if(!value)throw new AssertionError(message);}
    private interface Main<T>{T run()throws Exception;}
    private <T>T main(Main<T> action)throws Exception{AtomicReference<T> result=new AtomicReference<>();AtomicReference<Throwable> error=new AtomicReference<>();test.runOnMainSync(()->{try{result.set(action.run());}catch(Throwable problem){error.set(problem);}});if(error.get()!=null)throw new AssertionError("Battery UI action failed",error.get());return result.get();}
    public void onActivityCreated(Activity page,Bundle state){pages.add(page);page.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);}
    public void onActivityResumed(Activity page){resumed=page;}public void onActivityPaused(Activity page){if(resumed==page)resumed=null;}
    public void onActivityDestroyed(Activity page){if(resumed==page)resumed=null;}
    public void onActivityStarted(Activity page){}public void onActivityStopped(Activity page){}public void onActivitySaveInstanceState(Activity page,Bundle state){}
}
