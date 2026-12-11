package ls.augment.com.hook;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Path;
import android.view.View;
import android.view.ViewGroup;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import ls.augment.com.IslandSceneRegistry;
import static ls.augment.com.hook.SystemUiAdapter.field;

/** Geometry belongs to the native island manager. Only its dedicated backdrop is transformed. */
final class IslandAppearanceHost {
    private static final String OEM = "com.zte.feature.dynamicisland.";
    private static IslandAppearanceHost owner;
    private static Method publishWidth;
    private static final ThreadLocal<Boolean> measuring = new ThreadLocal<>();
    final Object manager;
    final View bar, compact, disposable, background;
    private final View touchContainer;
    final ViewGroup panel;
    private int widthPercent = 100, heightPercent = 100, panelPercent = 100, minHeight;
    private boolean transparent, panelTransparent;
    private int savedWidth, appliedWidth, savedMin, appliedMin;
    private final View.OnLayoutChangeListener layout = (v,l,t,r,b,ol,ot,or,ob) -> {
        if (r-l != or-ol || b-t != ob-ot) schedule();
    };
    private final Runnable relayout = this::applyPanel;
    private boolean queued;
    private boolean widthCheckQueued;
    private final Runnable checkWidth = this::checkCompactWidth;
    private final View.OnLayoutChangeListener compactLayout = (v,l,t,r,b,ol,ot,or,ob) -> {
        if (r-l != or-ol) scheduleWidthCheck();
    };

    static int install(AugmentModule module, ClassLoader loader) {
        int count = 0;
        try {
            Class<?> type = Class.forName(OEM+"PermanentIslandManager", false, loader);
            Class<?> card = Class.forName(OEM+"DynamicPermanentIsland", false, loader);
            Method width = MagicIslandScenes.exact(type,"getIslandWidth",int.class,int.class,boolean.class);
            Method update = MagicIslandScenes.exact(type,"updateIslandWidth",void.class,card);
            MagicIslandScenes.exact(type,"updateNotificationContainerWidthFullScreen",void.class,card,int.class);
            MagicIslandScenes.exact(type,"updateSystemContainerWidth",void.class,boolean.class,card,int.class);
            module.deoptimize(width);
            module.registerFeatureHook(module.prepareFeatureHook(width,"island.appearance.width",false).intercept(chain -> {
                Object natural = chain.proceed();
                IslandAppearanceHost h = owner;
                if (h == null || h.manager != chain.getThisObject() || h.widthPercent == 100 || measuring.get() != null) return natural;
                return h.width((Integer)natural,(Boolean)chain.getArg(1));
            }));
            publishWidth = update;
            count++;
        } catch (Exception | LinkageError e) { module.logFeatureError("ISLAND_APPEARANCE_WIDTH",e); }
        for (boolean expanded : new boolean[]{false,true}) try {
            Class<?> type = Class.forName(OEM+(expanded?"DynamicIslandBackground":"StickyAnimationView"),false,loader);
            Method draw = MagicIslandScenes.exact(type,"onDraw",void.class,Canvas.class);
            MagicIslandScenes.exact(type,"drawBlackFill",void.class,Canvas.class,Path.class);
            MagicIslandScenes.exact(type,"drawBlackPath",void.class,Canvas.class,Path.class);
            Field glass = MagicIslandScenes.typed(type,"mGlassVisual",boolean.class);
            Field center = MagicIslandScenes.typed(type,expanded?"mOriginalX":"mCentralY",float.class);
            Field extent = MagicIslandScenes.typed(type,expanded?"mWidth":"mBigCircleRadius",expanded?float.class:int.class);
            module.registerFeatureHook(module.prepareFeatureHook(draw,"island.appearance.draw."+type.getSimpleName(),false).intercept(chain -> {
                IslandAppearanceHost h = owner;
                Object target = chain.getThisObject();
                if (h == null || (expanded ? target != h.background : target != h.compact && target != h.disposable)) return chain.proceed();
                boolean hide = expanded ? h.panelTransparent : h.transparent;
                if (!hide && (expanded ? h.appliedWidth == 0 : h.heightPercent == 100)) return chain.proceed();
                Canvas canvas = (Canvas)chain.getArg(0);
                boolean previous = glass.getBoolean(target);
                int checkpoint = canvas.save();
                try {
                    glass.setBoolean(target,false);
                    if (hide) canvas.clipRect(0,0,0,0);
                    else if (expanded) {
                        float base = extent.getFloat(target);
                        if (base > 0) canvas.scale(h.appliedWidth/base,1,center.getFloat(target),0);
                    } else {
                        float y = center.getFloat(target);
                        int radius = extent.getInt(target);
                        int barHeight = h.bar.getHeight();
                        if (radius > 0 && barHeight > y && y > 0) {
                            float scale = Math.min(h.heightPercent/100f, Math.min(y,barHeight-y)/radius);
                            if (scale > 0) canvas.scale(1,scale,0,y);
                        }
                    }
                    return chain.proceed();
                } finally { canvas.restoreToCount(checkpoint); glass.setBoolean(target,previous); }
            }));
            count++;
        } catch (Exception | LinkageError e) { module.logFeatureError("ISLAND_APPEARANCE_DRAW_"+expanded,e); }
        try {
            Class<?> type = Class.forName(OEM+"DynamicIslandBackground",false,loader);
            Method height = MagicIslandScenes.exact(type,"setBackgroundHeight",void.class,int.class);
            module.registerFeatureHook(module.prepareFeatureHook(height,"island.appearance.panel.height",false).intercept(chain -> {
                IslandAppearanceHost h = owner;
                if (h == null || h.background != chain.getThisObject() || h.appliedMin == 0) return chain.proceed();
                return chain.proceed(new Object[]{Math.max((Integer)chain.getArg(0),h.appliedMin)});
            }));
            count++;
        } catch (Exception | LinkageError e) { module.logFeatureError("ISLAND_APPEARANCE_PANEL_HEIGHT",e); }
        return count;
    }

    static int naturalWidth(Method clamp,Object manager,int target,boolean single) throws Exception {
        if (owner == null || owner.widthPercent == 100) return (Integer)clamp.invoke(manager,target,single);
        measuring.set(true);
        try { return (Integer)clamp.invoke(manager,target,single); }
        finally { measuring.remove(); }
    }

    IslandAppearanceHost(Object manager, View bar) throws ReflectiveOperationException {
        this.manager=manager;
        this.bar=bar;
        compact=view(manager,"mStickyAnimationView");
        touchContainer=view(manager,"mDynamicIslandContainer");
        disposable=view(manager,"mDisposableBackground");
        background=view(manager,"mDynamicPanelBg");
        View container=view(manager,"mDynamicPanelContainer");
        if (compact==null || background==null || !(container instanceof ViewGroup))
            throw new NoSuchFieldException("fullscreen island backdrop/container");
        panel=(ViewGroup)container;
        owner=this;
        bar.addOnLayoutChangeListener(layout);
        panel.addOnLayoutChangeListener(layout);
        if (touchContainer!=null) touchContainer.addOnLayoutChangeListener(compactLayout);
        configure();
    }
    private static View view(Object obj,String name) { Object value=field(obj,name);return value instanceof View?(View)value:null; }
    private int dp(int value){return Native12IslandStyle.dp(bar.getContext(),value);}
    static int percent(Context c,String key,int low,int high){return FeatureSettings.integer(c,key,100,low,high);}
    static int scaled(int natural,int percent,int low,int high){
        if (natural<=0 || high<=0) return natural;
        return Math.min(high,Math.max(Math.min(low,high),Math.round(natural*(percent/100f))));
    }
    private int width(int natural,boolean single) {
        int screen=bar.getWidth();
        if (screen<=0 || natural<=0) return natural;
        int one=single?singleLimit:dualLimit;
        if (minimum<=0 || one<minimum) return natural;
        return scaled(natural,widthPercent,minimum,Math.min(one,screen-dp(16)));
    }
    private int minimum,singleLimit,dualLimit;
    private int dimension(String name){
        var res=bar.getResources();
        int id=res.getIdentifier("dynamic_island_"+name,"dimen","com.android.systemui");
        return id==0?0:res.getDimensionPixelSize(id);
    }
    void configure() {
        Context c=bar.getContext();
        int before=widthPercent;
        widthPercent=percent(c,IslandSceneRegistry.COMPACT_WIDTH,75,160);
        int oldMin=minimum,oldMax=singleLimit,oldDual=dualLimit;
        if (widthPercent!=100){
            minimum=dimension("min_width");singleLimit=dimension("max_width");dualLimit=dimension("max_width_multi");
        }
        int previousHeight=heightPercent;
        heightPercent=percent(c,IslandSceneRegistry.COMPACT_HEIGHT,75,130);
        panelPercent=percent(c,IslandSceneRegistry.PANEL_WIDTH,75,125);
        minHeight=FeatureSettings.integer(c,IslandSceneRegistry.PANEL_HEIGHT,0,0,480);
        boolean oldCompact=transparent,oldPanel=panelTransparent;
        transparent=FeatureSettings.enabled(c,IslandSceneRegistry.COMPACT_STYLE);
        panelTransparent=FeatureSettings.enabled(c,IslandSceneRegistry.PANEL_STYLE);
        if (before!=widthPercent || widthPercent!=100 && (oldMin!=minimum || oldMax!=singleLimit || oldDual!=dualLimit)) republish();
        applyPanel();
        if (previousHeight!=heightPercent || oldCompact!=transparent) {
            compact.invalidate();
            if (disposable!=null) disposable.invalidate();
        }
        if (oldPanel!=panelTransparent) background.invalidate();
    }
    private void republish(){
        if (publishWidth == null) return;
        try {
            Object current=SystemUiAdapter.call(manager,"getPermanentIsland");
            if (current!=null) publishWidth.invoke(manager,current);
        } catch (ReflectiveOperationException | RuntimeException e){FeatureRuntimeLog.state("ISLAND_APPEARANCE","native","width_refresh_unavailable");}
    }
    static void panelClosed(Object manager) {
        IslandAppearanceHost host=owner;
        if (host!=null && host.manager==manager) host.scheduleWidthCheck();
    }
    private void scheduleWidthCheck() {
        if (widthCheckQueued || owner!=this || widthPercent==100 || touchContainer==null || publishWidth==null) return;
        widthCheckQueued=true;
        bar.postOnAnimation(checkWidth);
    }
    private void checkCompactWidth() {
        widthCheckQueued=false;
        if (owner!=this || widthPercent==100 || panel.getChildCount()!=0 || !touchContainer.isShown()) return;
        // Some native close animations restore only the touch container to the unscaled width.
        // Publish through the manager again after layout so both the hit area and icon reservation agree.
        Object backdropWidth=field(compact,"mDynamicIslandWidth");
        ViewGroup.LayoutParams params=touchContainer.getLayoutParams();
        if (backdropWidth instanceof Integer target && target>0 && params!=null && params.width>0 && params.width!=target)
            republish();
    }
    private void schedule(){
        if (queued || owner!=this || (panelPercent==100 && minHeight==0 && appliedWidth==0 && appliedMin==0)) return;
        queued=true;panel.post(relayout);
    }
    private void applyPanel(){
        queued=false;
        ViewGroup.LayoutParams lp=panel.getLayoutParams();
        if (lp==null) return;
        if (appliedWidth==0 || lp.width!=appliedWidth) savedWidth=lp.width;
        int max=bar.getWidth()-dp(16);
        int wanted=panelPercent==100 || savedWidth<=0 || max<=0?0:scaled(savedWidth,panelPercent,dp(240),max);
        int finalWidth=wanted==0?savedWidth:wanted;
        int oldWidth=appliedWidth;
        if (finalWidth!=lp.width){lp.width=finalWidth;panel.setLayoutParams(lp);}
        appliedWidth=wanted;
        if (oldWidth!=appliedWidth) background.invalidate();
        if (appliedMin==0 || panel.getMinimumHeight()!=appliedMin) savedMin=panel.getMinimumHeight();
        View root=panel.getRootView();
        int available=root.getHeight()-panel.getTop();
        int target=minHeight==0||available<=0?0:Math.max(savedMin,Math.min(dp(minHeight),available));
        int finalMin=target==0?savedMin:target;
        if (finalMin!=panel.getMinimumHeight()) panel.setMinimumHeight(finalMin);
        if (appliedMin!=target){
            appliedMin=target;
            if (panel.getChildCount()>0) try { SystemUiAdapter.call(manager,"updatePanelHeight",panel.getChildAt(0)); }
            catch (ReflectiveOperationException | RuntimeException e){FeatureRuntimeLog.state("ISLAND_APPEARANCE","native","panel_height_refresh_unavailable");}
        }
    }
    void close(){
        owner=null;
        bar.removeOnLayoutChangeListener(layout);panel.removeOnLayoutChangeListener(layout);panel.removeCallbacks(relayout);
        if (touchContainer!=null) touchContainer.removeOnLayoutChangeListener(compactLayout);
        bar.removeCallbacks(checkWidth);
        boolean customWidth=widthPercent!=100;
        widthPercent=panelPercent=heightPercent=100; minHeight=0;
        applyPanel();
        if(customWidth) republish();
        compact.invalidate();background.invalidate();if(disposable!=null) disposable.invalidate();
    }
}
