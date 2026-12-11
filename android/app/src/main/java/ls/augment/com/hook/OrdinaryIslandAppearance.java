package ls.augment.com.hook;

import android.content.Context;
import android.util.SparseIntArray;
import ls.augment.com.IslandSceneRegistry;

/** Inputs used by the ordinary OEM window, its animation, and its icon reservation. */
final class OrdinaryIslandAppearance {
    private final Context context;
    private final SparseIntArray roles=new SparseIntArray();
    private int width=100,height=100,panelWidth=100,panelHeight;
    OrdinaryIslandAppearance(Context context){
        this.context=context;
        add(1,"permanent_width","permanent_width_notch","permanent_width_water_drop","layout_permanent_change_width","min_width");
        add(2,"layout_height","layout_container_height","layout_container_height_status_bar");
        add(3,"panel_width","panel_width_2_0","window_width_large_panel","window_width","window_width_water_drop");
        add(4,"panel_height_full","panel_height_half","panel_height_normal");
        read();
    }
    private void add(int role,String... suffixes){
        for(String suffix:suffixes){
            int id=context.getResources().getIdentifier("dynamic_island_"+suffix,"dimen","com.android.systemui");
            if(id!=0)roles.put(id,role);
        }
    }
    boolean read(){
        int w=IslandAppearanceHost.percent(context,IslandSceneRegistry.COMPACT_WIDTH,75,160);
        int h=IslandAppearanceHost.percent(context,IslandSceneRegistry.COMPACT_HEIGHT,75,130);
        int pw=IslandAppearanceHost.percent(context,IslandSceneRegistry.PANEL_WIDTH,75,125);
        int ph=FeatureSettings.integer(context,IslandSceneRegistry.PANEL_HEIGHT,0,0,480);
        boolean changed=w!=width || h!=height || pw!=panelWidth || ph!=panelHeight;
        width=w;height=h;panelWidth=pw;panelHeight=ph;return changed;
    }
    int dimension(int id,int natural){
        int role=roles.get(id);
        if(natural<=0 || role==0)return natural;
        var metrics=context.getResources().getDisplayMetrics();
        return switch(role){
            case 1 -> width==100?natural:IslandAppearanceHost.scaled(natural,width,dp(80),metrics.widthPixels-dp(16));
            case 2 -> height==100?natural:IslandAppearanceHost.scaled(natural,height,dp(22),Math.max(natural,barHeight()));
            case 3 -> panelWidth==100?natural:IslandAppearanceHost.scaled(natural,panelWidth,dp(240),metrics.widthPixels-dp(16));
            case 4 -> panelHeight==0?natural:Math.max(natural,Math.min(dp(panelHeight),metrics.heightPixels));
            default -> natural;
        };
    }
    private int barHeight(){
        var res=context.getResources();
        int id=res.getIdentifier("status_bar_height","dimen","android");
        return id==0?0:res.getDimensionPixelSize(id);
    }
    private int dp(int value){return Native12IslandStyle.dp(context,value);}
}
