package ls.augment.com.step;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;
import java.util.*;

// Only host/business services are doubled. All layout and View input are Android.
class WorkspaceSideToolbar {
    final Context context;
    final Owner owner;
    final GameSpacePanelStyle style;
    final FrameLayout root,left,right;
    final LinearLayout leftHeader,rightHeader,leftContent,rightContent,toolRows,apps;
    final LevelControl brightness,volume;
    final GameSpacePanelStyle.LampDrawable leftLamp,rightLamp;
    final View leftHandle;
    final List<Cell> cells=new ArrayList<>();
    int width=1216,height=684,cellSize,iconSize,contentTop,toolCount;
    float progress=1;

    WorkspaceSideToolbar(Context c,GameSpacePanelStyle s){
        context=c;style=s;owner=new Owner(c);
        root=new FrameLayout(c);root.setBackgroundColor(Color.BLACK);
        leftLamp=style.new LampDrawable(height,false);rightLamp=style.new LampDrawable(height,true);
        left=wing(false);right=wing(true);leftHandle=new View(c);
        // PRODUCTION_WIRING
        brightness=new LevelControl(c);volume=new LevelControl(c);
        left.addView(brightness,new FrameLayout.LayoutParams(1,1));
        right.addView(volume,new FrameLayout.LayoutParams(1,1));
        layoutContent(owner.dp(4));refreshTools();
    }
    void refreshStates(){}
    boolean usable(){return true;}
    void setOpen(boolean open){}
    void runAction(Runnable action){action.run();}
    void layout(){
        root.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));
        root.layout(0,0,width,height);
    }
    ToolbarItem toolAt(int index){return (ToolbarItem)((ViewGroup)toolRows.getChildAt(index/2)).getChildAt(index%2);}
    static class Owner {
        final Context context;final Host host=new Host();final Actions tools=new Actions(this);
        final List<String> actions=new ArrayList<>();
        Owner(Context c){context=c;host.actions=actions;}
        int dp(float value){return Math.round(context.getResources().getDisplayMetrics().density*value);}
        void openRecent(int kind){actions.add("recent"+kind);}
        void checkAction(){}void note(RuntimeException error){throw error;}
    }
    static class Host {boolean toolbarAutoCollapse;List<String> actions;void close(String reason){actions.add("exit");}}
    static class Actions {
        final Owner owner;Actions(Owner o){owner=o;}
        List<WorkspaceActions.Tool> availableTools(View anchor){
            List<WorkspaceActions.Tool> tools=new ArrayList<>();
            for(String name:new String[]{"mainLeft","capture","record","swapTop","moveUp","wallpaper","workspace","landscape","edgeWindow"})
                tools.add(new WorkspaceActions.Tool(name,name,()->owner.actions.add(name)));
            return tools;
        }
    }
    final class Cell {
        final ToolbarItem view;final Object app=null;
        Cell(ToolbarItem view,String text,String name,Object app,StepGlyph glyph){this.view=view;}
    }
    // PRODUCTION_METHODS
}
class LevelControl extends View {LevelControl(Context c){super(c);}void sidebarGeometry(int w,int h,int s){}}
class StepRuntime {static void diagnostic(String key,String text){}}
class WorkspaceActions {
    static class Tool {final String label,glyph;final Runnable open;
        Tool(String l,String g,Runnable r){label=l;glyph=g;open=r;}}
}
class StepMaterial {
    static int dp(Context c,float n){return Math.round(c.getResources().getDisplayMetrics().density*n);}
    static int ink(Context c){return Color.WHITE;}
    static void feedback(View v){}
    static TextView label(Context c,String text,float sp,boolean bold){
        TextView v=new TextView(c);v.setText(text);v.setTextSize(sp);v.setGravity(Gravity.CENTER);
        v.setIncludeFontPadding(false);return v;
    }
}
class GameSpacePanelMotion {static float clamp(float p){return p;}static float lampLevel(float p,float phase){return phase;}}
