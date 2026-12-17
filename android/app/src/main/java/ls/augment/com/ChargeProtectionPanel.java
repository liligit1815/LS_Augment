package ls.augment.com;

import android.app.BroadcastOptions;
import android.app.Dialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.os.UserHandle;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** A native phone preference, not an always-on Duo setting. Query on every return to the page. */
final class ChargeProtectionPanel {
    private final UiKit ui;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final TextView description;
    private final Button action;
    private int generation;
    private boolean busy,closed;
    private Dialog confirmation;

    static ChargeProtectionPanel add(UiKit ui,LinearLayout parent){
        if(!Process.myUserHandle().equals(UserHandle.getUserHandleForUid(0)))return null;
        try{
            ApplicationInfo info=ui.activity.getPackageManager().getApplicationInfo(ChargeProtection.HOST,0);
            if((info.flags&ApplicationInfo.FLAG_SYSTEM)==0||!info.enabled)return null;
        }catch(PackageManager.NameNotFoundException|SecurityException unavailable){return null;}
        return new ChargeProtectionPanel(ui,parent);
    }

    ChargeProtectionPanel(UiKit ui,LinearLayout parent){
        this.ui=ui;
        ui.addDetailSectionTitle(parent,"充电上限");
        LinearLayout card=ui.preferenceCard();
        description=ui.text("正在核对系统充电设置…",13,ui.muted,false);
        description.setTag("charge-protection-status");
        card.addView(description,ui.margins(0,8,0,12));
        action=ui.tonalButton("");
        action.setTag("charge-protection-action");
        action.setVisibility(View.GONE);
        action.setFilterTouchesWhenObscured(true);
        action.setMinimumHeight(ui.dp(48));
        card.addView(action,ui.margins(0,0,0,8));
        parent.addView(card,ui.wrap());
    }
    void refresh(){
        if(!busy&&!closed)request(ChargeProtection.READ);
    }
    void close(){
        closed=true;
        generation++;
        main.removeCallbacksAndMessages(null);
        if(confirmation!=null)confirmation.dismiss();
    }

    private void request(int expected){
        if(busy||closed)return;
        busy=true;
        int id=++generation;
        action.setVisibility(View.GONE);
        description.setText(expected==ChargeProtection.READ?"正在核对系统充电设置…":"正在核对原厂设置和电源服务回执…");
        Intent intent=new Intent(ChargeProtection.ACTION).setPackage(ChargeProtection.HOST)
                .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY|Intent.FLAG_RECEIVER_FOREGROUND)
                .putExtra(ChargeProtection.AT,SystemClock.elapsedRealtime()).putExtra(ChargeProtection.EXPECTED,expected);
        BroadcastReceiver receiver=new BroadcastReceiver(){
            @Override public void onReceive(Context context,Intent ignored){
                complete(id,expected,getResultCode(),getResultExtras(false));
            }
        };
        main.postDelayed(()->complete(id,expected,ChargeProtection.UNAVAILABLE,null),ChargeProtection.VALID_MS+1000);
        try{
            Bundle options=BroadcastOptions.makeBasic().setShareIdentityEnabled(true).toBundle();
            ui.activity.getApplicationContext().sendOrderedBroadcast(intent,null,options,receiver,main,
                    ChargeProtection.UNAVAILABLE,null,null);
        }catch(RuntimeException unavailable){
            complete(id,expected,ChargeProtection.UNAVAILABLE,null);
        }
    }

    private void complete(int id,int expected,int result,Bundle data){
        if(closed||id!=generation||!busy)return;
        busy=false;
        main.removeCallbacksAndMessages(null);
        render(expected,result,data);
    }

    void render(int expected,int result,Bundle data){
        action.setVisibility(View.GONE);
        action.setOnClickListener(null);
        boolean write=expected!=ChargeProtection.READ;
        int mode=data==null?ChargeProtection.READ:data.getInt(ChargeProtection.MODE,ChargeProtection.READ);
        if(result!=ChargeProtection.OK||write&&mode==expected){
            String message;
            if(result==ChargeProtection.RESTORED)message="电源服务未确认操作，已恢复原设置。";
            else if(result==ChargeProtection.STALE)message="系统设置已变化，本次未修改。";
            else if(write)message="无法确认设置结果，请在系统电量管理中核对充电保护。";
            else if(result==ChargeProtection.UNSUPPORTED)message="本机没有可识别的原厂充电上限，请使用系统电量管理。";
            else message="未连接电量管理。请确认模块作用域，打开系统电量管理后返回本页。";
            description.setText(message);
            if(result!=ChargeProtection.UNSUPPORTED)button("重新读取",this::refresh);
            return;
        }
        if(mode==ChargeProtection.SMART){
            description.setText("已开启智能充电保护。如需调整，请使用系统电量管理。");
            return;
        }
        if(!ChargeProtection.editable(mode)){
            description.setText("无法识别系统充电保护模式，请使用系统电量管理。");
            return;
        }
        boolean limited=mode==ChargeProtection.LIMIT_80;
        String message=limited?"已开启原厂 80% 充电上限。":"原厂 80% 充电上限已关闭。";
        if(write)message+="电源服务已接收设置。";
        if(data.getInt(ChargeProtection.SEPARATION,-1)==1)message+="当前已进入旁路充电。";
        if(data.getInt(ChargeProtection.AUTO,-1)==1){
            int threshold=data.getInt(ChargeProtection.THRESHOLD,-1);
            message+="自动旁路充电已开启"+(threshold>=20&&threshold<=100?"（"+threshold+"%）":"")+"。";
        }
        message+="实际充电仍由系统管理。";
        description.setText(message);
        button(limited?"解除 80% 充电上限":"启用 80% 充电上限",()->confirm(mode));
    }

    private void button(String label,Runnable click){
        action.setText(label);
        action.setOnClickListener(v->click.run());
        action.setVisibility(View.VISIBLE);
    }

    private void confirm(int expected){
        if(closed||busy||confirmation!=null&&confirmation.isShowing())return;
        boolean limited=expected==ChargeProtection.LIMIT_80;
        String title=limited?"解除 80% 充电上限？":"启用 80% 充电上限？";
        String message=limited?"系统将允许按原厂策略继续充电。此设置持续生效，可在此重新启用。旁路充电、温控和电池老化保护保持不变，无法恢复电芯损耗。"
                :"系统将按原厂策略把充电上限设为 80%，可在此解除。此设置在重启后仍生效。";
        confirmation=ui.glassDialog(title,message,limited?"解除上限":"启用上限",()->request(expected),"取消");
        View positive=confirmation.getWindow().getDecorView().findViewWithTag("glass-dialog-confirm");
        if(positive!=null)positive.setFilterTouchesWhenObscured(true);
    }
}
