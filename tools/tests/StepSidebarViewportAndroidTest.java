package ls.augment.com.step;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.*;
import android.os.*;
import android.view.*;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.*;
import java.io.*;
import java.util.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE,sdk=36)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class StepSidebarViewportAndroidTest {
    static class Fixture implements AutoCloseable {
        final org.robolectric.android.controller.ActivityController<Activity> activity;
        final WorkspaceSideToolbar toolbar;
        final WorkspaceSideToolbar.ToolbarScroll scroll;
        Fixture(float fontScale){
            activity=Robolectric.buildActivity(Activity.class).setup();
            Configuration config=new Configuration(activity.get().getResources().getConfiguration());
            config.densityDpi=520;config.fontScale=fontScale;
            config.uiMode=(config.uiMode&~Configuration.UI_MODE_NIGHT_MASK)|Configuration.UI_MODE_NIGHT_YES;
            Context c=new ContextThemeWrapper(activity.get().createConfigurationContext(config),android.R.style.Theme_Material_NoActionBar);
            GameSpacePanelStyle style=new GameSpacePanelStyle();
            String assets=System.getProperty("sidebar.root")+"/out/step-game-space-prototype-20261110/calibration/assets/";
            String[] names={"background-64v","light_off-ssV","balance_light-Kb1","balance_light_share-Hgh"};
            for(int i=0;i<4;i++)style.images[i]=BitmapFactory.decodeFile(assets+"game_assist_neon_lamp_"+names[i]+".png");
            toolbar=new WorkspaceSideToolbar(c,style);
            activity.get().setContentView(toolbar.root,new ViewGroup.LayoutParams(1216,684));
            toolbar.layout();scroll=(WorkspaceSideToolbar.ToolbarScroll)toolbar.leftContent.getChildAt(0);
        }
        void settle(){toolbar.layout();Shadows.shadowOf(Looper.getMainLooper()).idle();toolbar.layout();}
        void scroll(int y){scroll.scrollTo(0,y);toolbar.layout();}
        @Override public void close(){activity.pause().stop().destroy();}
    }
    static Rect bounds(ViewGroup root,View child){
        Rect r=new Rect();child.getDrawingRect(r);root.offsetDescendantRectToMyCoords(child,r);return r;
    }
    static void event(Fixture f,int action,float x,float y,long at){
        MotionEvent e=MotionEvent.obtain(at,at+16,action,x,y,0);
        f.toolbar.root.dispatchTouchEvent(e);e.recycle();
    }
    static void tap(Fixture f,float x,float y){
        long at=SystemClock.uptimeMillis();event(f,MotionEvent.ACTION_DOWN,x,y,at);
        event(f,MotionEvent.ACTION_UP,x,y,at);Shadows.shadowOf(Looper.getMainLooper()).idle();
    }
    static void tap(Fixture f,View view){Rect r=bounds(f.toolbar.root,view);tap(f,r.exactCenterX(),r.exactCenterY());}
    static void screenshot(Fixture f,String name)throws Exception{
        Bitmap b=Bitmap.createBitmap(1216,684,Bitmap.Config.ARGB_8888);f.toolbar.root.draw(new Canvas(b));
        File file=new File(System.getProperty("sidebar.output"),System.getProperty("sidebar.variant")+"-"+name+".png");
        try(FileOutputStream stream=new FileOutputStream(file)){b.compress(Bitmap.CompressFormat.PNG,100,stream);}b.recycle();
    }
    @Test public void recordedHalfRowLeavesNoExitOrRecordLabelUnderHeaderAndNoInvisibleAction()throws Exception{
        try(Fixture f=new Fixture(1)){
            WorkspaceSideToolbar t=f.toolbar;WorkspaceSideToolbar.ToolbarItem exit=t.toolAt(0),record=t.toolAt(3);
            f.scroll(0);assertEquals(View.VISIBLE,exit.caption.getVisibility());
            tap(f,exit.symbol);assertEquals(List.of("exit"),t.owner.actions);t.owner.actions.clear();
            screenshot(f,"initial");
            // Exactly the reported state: the icon ends at the viewport's top,
            // but its label would remain beneath the fixed header without the fix.
            f.scroll(exit.symbol.getBottom());
            assertEquals(View.INVISIBLE,exit.caption.getVisibility());
            assertFalse(exit.performClick());assertTrue(t.owner.actions.isEmpty());
            Rect body=bounds(t.root,f.scroll);tap(f,body.left+t.cellSize/2f,body.top+t.owner.dp(3));
            assertTrue("orphan label area has no hidden exit action: "+t.owner.actions,t.owner.actions.isEmpty());
            tap(f,((WorkspaceSideToolbar.ToolbarItem)t.leftHeader.getChildAt(0)).symbol);
            assertEquals(List.of("recent0"),t.owner.actions);t.owner.actions.clear();
            screenshot(f,"exit-clipped");
            View row=(View)record.getParent();f.scroll(row.getTop()+record.symbol.getBottom());
            assertEquals(View.INVISIBLE,record.caption.getVisibility());assertFalse(record.performClick());
            tap(f,((WorkspaceSideToolbar.ToolbarItem)t.leftHeader.getChildAt(1)).symbol);
            assertEquals(List.of("recent1"),t.owner.actions);t.owner.actions.clear();
            screenshot(f,"record-clipped");
            f.scroll(row.getTop());tap(f,record.symbol);assertEquals(List.of("record"),t.owner.actions);
            t.owner.actions.clear();tap(f,record.caption);assertEquals(List.of("record"),t.owner.actions);
        }
    }
    @Test public void everyScrollPixelKeepsCaptionAndClickBoundToVisibleIconAtBothFontSizes(){
        for(float font:new float[]{1f,1.5f})try(Fixture f=new Fixture(font)){
            WorkspaceSideToolbar t=f.toolbar;
            int maximum=t.toolRows.getHeight()-f.scroll.getHeight(),checks=0;
            for(int y=0;y<=maximum;y++){
                f.scroll.scrollTo(0,y);
                for(int i=0;i<t.toolCount;i++){
                    WorkspaceSideToolbar.ToolbarItem item=t.toolAt(i);View row=(View)item.getParent();
                    int top=t.toolRows.getTop()+row.getTop()+item.getTop()+item.symbol.getTop()-f.scroll.getScrollY();
                    boolean full=top>=0 && top+item.symbol.getHeight()<=f.scroll.getHeight();
                    assertEquals("font="+font+" y="+y+" item="+i,full,item.caption.getVisibility()==View.VISIBLE);
                    t.owner.actions.clear();assertEquals(full,item.performClick());assertEquals(full?1:0,t.owner.actions.size());checks++;
                }
            }
            System.out.println("Checked "+checks+" actual Android row/scroll/click states at font "+font);
            f.scroll(0);assertEquals(View.VISIBLE,t.toolAt(0).caption.getVisibility());
        }
    }
    @Test public void appLongPressAccessibilityAndDisabledStateUseSameLiveViewport(){
        try(Fixture f=new Fixture(1)){
            WorkspaceSideToolbar t=f.toolbar;List<String> actions=new ArrayList<>();
            WorkspaceSideToolbar.ToolbarItem first=null;
            for(int i=0;i<14;i++){
                final int id=i;
                WorkspaceSideToolbar.ToolbarItem item=t.new ToolbarItem(t.icon("add","应用"),"应用 "+i,"应用 "+i);
                item.setOnClickListener(v->actions.add("app"+id));
                item.setOnLongClickListener(v->{actions.add("edit"+id);return true;});
                t.addCell(t.apps,item,i);if(i==0)first=item;
            }
            t.layout();WorkspaceSideToolbar.ToolbarScroll s=(WorkspaceSideToolbar.ToolbarScroll)t.rightContent.getChildAt(0);
            assertTrue(first.performLongClick());assertEquals(List.of("edit0"),actions);actions.clear();
            s.scrollTo(0,first.symbol.getBottom());assertEquals(View.INVISIBLE,first.caption.getVisibility());
            assertFalse(first.performClick());assertFalse(first.performLongClick());assertFalse(first.performLongClick(10,10));
            assertFalse(first.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK,Bundle.EMPTY));
            assertTrue(actions.isEmpty());
            AccessibilityNodeInfo node=AccessibilityNodeInfo.obtain();first.onInitializeAccessibilityNodeInfo(node);
            assertFalse(node.isClickable());assertFalse(node.isLongClickable());node.recycle();
            s.scrollTo(0,0);assertTrue(first.performLongClick(10,10));actions.clear();
            first.setEnabled(false);assertEquals(View.VISIBLE,first.caption.getVisibility());
            assertFalse(first.performClick());assertFalse(first.performLongClick());assertTrue(actions.isEmpty());
            first.setEnabled(true);assertTrue(first.performClick());assertEquals(List.of("app0"),actions);
        }
    }
    @Test public void hiddenTailStillScrollsAndNeverDeliversOldPressedClick(){
        try(Fixture f=new Fixture(1)){
            WorkspaceSideToolbar t=f.toolbar;WorkspaceSideToolbar.ToolbarItem exit=t.toolAt(0);
            f.scroll(exit.symbol.getBottom());int before=f.scroll.getScrollY();Rect body=bounds(t.root,f.scroll);
            float x=body.left+t.cellSize/2f,y=body.top+t.owner.dp(3);long at=SystemClock.uptimeMillis();
            event(f,MotionEvent.ACTION_DOWN,x,y,at);
            event(f,MotionEvent.ACTION_MOVE,x,y+40,at+20);event(f,MotionEvent.ACTION_MOVE,x,y+100,at+40);
            event(f,MotionEvent.ACTION_CANCEL,x,y+100,at+60);
            assertTrue("native scroll still starts in hidden-label tail",f.scroll.getScrollY()<before);
            assertTrue(t.owner.actions.isEmpty());
            f.scroll(0);Rect icon=bounds(t.root,exit.symbol);
            event(f,MotionEvent.ACTION_DOWN,icon.centerX(),icon.centerY(),at+100);
            f.scroll(exit.symbol.getBottom());event(f,MotionEvent.ACTION_UP,icon.centerX(),icon.centerY(),at+120);
            Shadows.shadowOf(Looper.getMainLooper()).idle();assertTrue("queued click rechecks current viewport",t.owner.actions.isEmpty());
        }
    }
    @Test public void animationTranslationResizeRefreshAndDetachDoNotUseStaleVisibility(){
        try(Fixture f=new Fixture(1)){
            WorkspaceSideToolbar t=f.toolbar;WorkspaceSideToolbar.ToolbarItem old=t.toolAt(0);
            t.left.setTranslationX(-300);f.scroll(0);assertTrue(old.actionVisible());
            t.left.setTranslationX(0);f.scroll(old.symbol.getBottom());assertFalse(old.actionVisible());
            t.refreshTools();t.layout();assertEquals(View.INVISIBLE,t.toolAt(0).caption.getVisibility());assertFalse(old.performClick());
            t.layoutContent(t.owner.dp(20));t.layout();f.scroll(0);assertTrue(t.toolAt(0).actionVisible());
            FrameLayout.LayoutParams p=(FrameLayout.LayoutParams)t.leftContent.getLayoutParams();
            p.height=t.iconSize/2;t.leftContent.setLayoutParams(p);t.layout();
            assertEquals(View.INVISIBLE,t.toolAt(0).caption.getVisibility());assertFalse(t.toolAt(0).performClick());
        }
    }
    @Test public void nativeFlingUpdatesCaptionsBeforeEachRenderedFrame(){
        try(Fixture f=new Fixture(1)){
            WorkspaceSideToolbar t=f.toolbar;f.scroll(0);f.scroll.fling(1800);int changed=0,previous=0;
            for(int frame=0;frame<100;frame++){
                Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(16));
                f.scroll.computeScroll();
                if(f.scroll.getScrollY()!=previous)changed++;
                previous=f.scroll.getScrollY();
                for(int i=0;i<t.toolCount;i++){
                    WorkspaceSideToolbar.ToolbarItem item=t.toolAt(i);View row=(View)item.getParent();
                    int top=t.toolRows.getTop()+row.getTop()+item.getTop()+item.symbol.getTop()-previous;
                    boolean full=top>=0 && top+item.symbol.getHeight()<=f.scroll.getHeight();
                    assertEquals("fling frame "+frame+" item "+i,full,item.caption.getVisibility()==View.VISIBLE);
                }
            }
            assertTrue("native fling advances through multiple positions",changed>2);
            assertTrue("fling itself invokes no actions",t.owner.actions.isEmpty());
            f.scroll(0);assertEquals(View.VISIBLE,t.toolAt(0).caption.getVisibility());
        }
    }
}
