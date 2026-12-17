package ls.augment.com.hook;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Map;
import java.util.WeakHashMap;
import ls.augment.com.GameOptions;
import ls.augment.com.GamePerformanceMonitorConfig;
import io.github.libxposed.api.XposedInterface.Chain;

/** Customizes the OEM monitor in GameAssist; OEM collectors and window ownership stay intact. */
final class GamePerformanceMonitorHook {
    private static final String TYPE="cn.nubia.gameassist.dessert.policy.performancemonitor.PerformanceMonitorFloatingWindow";
    private final AugmentModule module;
    private final Access access;
    private final Map<Object,State> states=new WeakHashMap<>();
    private boolean listening;
    private final Runnable configurationChanged=()->{
        for(Object owner:new ArrayList<>(states.keySet()))try{refresh(owner,true);}catch(Throwable error){error(error);}
    };

    private GamePerformanceMonitorHook(AugmentModule module,ClassLoader loader)throws ReflectiveOperationException{
        this.module=module;access=Access.resolve(loader);
    }

    static void install(AugmentModule module,ClassLoader loader){
        FloatingPositionLock.install(module);
        try{
            GamePerformanceMonitorHook hooks=new GamePerformanceMonitorHook(module,loader);
            hooks.install();
            module.logFeatureInfo("GAME_MONITOR_REGISTERED route="+hooks.access.route+";items=9;background_only=true");
        }catch(Throwable error){module.logFeatureError("GAME_MONITOR_ROUTE_UNAVAILABLE",error);}
    }

    private void install(){
        hook(access.init,chain->{
            Object owner=chain.getThisObject();State old=states.remove(owner);
            if(old!=null)old.telemetry.dispose();
            if(old!=null&&old.applied&&old.originalWidth>0&&access.fullWidth.getInt(owner)==old.appliedWidth)
                access.fullWidth.setInt(owner,old.originalWidth);
            Object result=chain.proceed();
            try{refresh(owner,false);}catch(Throwable error){error(error);}
            return result;
        });
        hook(access.dimensions,chain->{
            Object owner=chain.getThisObject();
            try{refresh(owner,false);}catch(Throwable error){error(error);}
            State state=states.get(owner);
            // initSize reads the OEM full width. Give it the retained native value,
            // then accept its result even if a new native width equals our last custom width.
            if(state!=null&&state.applied&&state.originalWidth>0&&access.fullWidth.getInt(owner)==state.appliedWidth)
                access.fullWidth.setInt(owner,state.originalWidth);
            Object result=chain.proceed();
            try{refresh(owner,access.added.getBoolean(owner),true);}catch(Throwable error){error(error);}
            return result;
        });
        for(Method method:new Method[]{access.params,access.showMode,access.add})hook(method,chain->{
            Object owner=chain.getThisObject();
            try{refresh(owner,false);}catch(Throwable error){error(error);}
            Object result=chain.proceed();
            try{refresh(owner,false);}catch(Throwable error){error(error);}
            return result;
        });
        hook(access.backgroundAlpha,chain->{
            if(enabled(chain.getThisObject()))return chain.proceed(new Object[]{opacity(chain.getThisObject())});
            return chain.proceed();
        });
        hook(access.hitIndex,chain->{
            State state=states.get(chain.getThisObject());
            if(state!=null)restoreNativeItems(chain.getThisObject(),state);
            if(state==null||!state.applied)return chain.proceed();
            return hitIndex(state,((Number)chain.getArg(0)).floatValue());
        });
        hook(access.click,chain->{
            if(FloatingPositionLock.cancelling())return null;
            Object owner=chain.getThisObject();State state=states.get(owner);
            if(state==null||!state.applied)return chain.proceed();
            // The stock animation divides by (full width - selected width). A single
            // selected item has no collapse transition; it must never enter that path.
            if(state.count==1)return null;
            try{click(owner,state,((Number)chain.getArg(0)).floatValue());}
            catch(Throwable error){error(error);}
            return null;
        });
    }

    private void hook(Method method,Action action){
        module.registerFeatureHook(module.prepareFeatureHook(method,"game.monitor."+method.getName(),true)
                .intercept(chain->action.run(chain)));
    }

    private boolean enabled(Object owner)throws IllegalAccessException{
        return FeatureSettings.enabled((Context)access.context.get(owner),GameOptions.PERFORMANCE_MONITOR,false);
    }

    private float opacity(Object owner)throws IllegalAccessException{
        return 1f-FeatureSettings.integer((Context)access.context.get(owner),GameOptions.MONITOR_TRANSPARENCY,50,0,100)/100f;
    }

    private void refresh(Object owner,boolean live)throws ReflectiveOperationException{
        refresh(owner,live,false);
    }

    private void refresh(Object owner,boolean live,boolean nativeSizing)throws ReflectiveOperationException{
        ViewGroup content=(ViewGroup)access.content.get(owner);
        if(content==null)return;
        Context context=content.getContext();
        if(!listening)listening=FeatureSettings.addSnapshotListener(context,configurationChanged);
        State state=states.get(owner);
        if(state==null||state.content!=content){
            if(content.getChildCount()!=5)return;
            if(state!=null)state.telemetry.dispose();
            state=new State(content,(View)access.background.get(owner),(View)access.shortBackground.get(owner));
            states.put(owner,state);
        }
        restoreNativeItems(owner,state);
        FloatingPositionLock.monitor((View)access.activeRoot.get(owner));
        // Both native roots exist before addOpenOrShortenWindow chooses one.
        // Register them before WindowManager.addView so a recreated pinned window
        // receives its saved coordinates on the first frame.
        FloatingPositionLock.monitor(content.getRootView());
        View shortBackground=(View)access.shortBackground.get(owner);
        if(shortBackground!=null)FloatingPositionLock.monitor(shortBackground.getRootView());
        int nativeWidth=access.fullWidth.getInt(owner);
        // Never promote a width written by this hook into the native baseline.
        // Zero/wrap-content values can precede sizing; wait for a real OEM width.
        if(nativeWidth>0&&(nativeSizing||!state.applied||nativeWidth!=state.appliedWidth)
                &&(nativeSizing||nativeWidth!=state.originalWidth||!state.sizingReady))state.capture(nativeWidth);
        boolean requested=enabled(owner);
        String selected=GamePerformanceMonitorConfig.normalizeItems(FeatureSettings.text(context,GameOptions.MONITOR_ITEMS,GamePerformanceMonitorConfig.DEFAULT_ITEMS));
        if(selected==null)selected=GamePerformanceMonitorConfig.DEFAULT_ITEMS;
        if(state.originalWidth<=0){
            if(requested)report(owner,state,requested,selected,nativeWidth,nativeWidth,
                    nativeWidth>0?state.sizingPhase:"pending_native_size");
            return;
        }
        String[] items=GamePerformanceMonitorConfig.items();
        int customWidth=state.originalWidth;
        for(int i=0;i<5;i++)if(!GamePerformanceMonitorConfig.selected(selected,items[i]))customWidth-=state.widths[i];
        for(int i=5;i<9;i++)if(GamePerformanceMonitorConfig.selected(selected,items[i]))customWidth+=state.widths[i];
        boolean on=requested&&state.sizingReady&&customWidth>1;
        state.attachExtras(on);
        android.util.DisplayMetrics metrics=context.getResources().getDisplayMetrics();
        GamePerformanceMonitorConfig.Geometry geometry=new GamePerformanceMonitorConfig.Geometry(metrics.widthPixels,state.originalWidth,
                metrics.density,metrics.scaledDensity,state.widths,state.cellWidths);
        if(state.sizingReady)FeatureSettings.diagnostic(context,GamePerformanceMonitorConfig.GEOMETRY,geometry.encode());
        int savedMargin=FeatureSettings.integer(context,GameOptions.MONITOR_MARGIN,0,-GamePerformanceMonitorConfig.MARGIN_STORAGE_LIMIT,GamePerformanceMonitorConfig.MARGIN_STORAGE_LIMIT);
        int marginDp=on?geometry.clamp(selected,savedMargin):0;
        int gap=Math.round(marginDp*metrics.density),selectedCount=0;
        for(String item:items)if(GamePerformanceMonitorConfig.selected(selected,item))selectedCount++;
        customWidth+=Math.max(0,selectedCount-1)*gap;
        if(!on&&!state.applied){
            if(requested)report(owner,state,requested,selected,nativeWidth,nativeWidth,
                    state.sizingReady?"invalid_selected_width":state.sizingPhase);
            return;
        }
        int width=state.fit(on,selected,on?customWidth:state.originalWidth,gap);
        boolean changed=state.applied!=on||!selected.equals(state.selection)||state.appliedWidth!=width||state.marginDp!=marginDp;
        state.marginDp=marginDp;
        state.selection=selected;state.count=0;
        for(int i=0;i<9;i++){
            View item=state.cells[i];
            state.selected[i]=on?GamePerformanceMonitorConfig.selected(selected,items[i]):i<5;
            if(state.selected[i])state.count++;
            item.setVisibility(!state.selected[i]?View.GONE:state.visibility[i]);
            // Only our instant mode transition runs while customized, so reused OEM
            // items cannot retain the stock animation's hidden alpha/translation.
            if(changed){item.setAlpha(1f);item.setTranslationX(0f);}
        }
        state.applied=on;
        state.telemetry.configure(on,selected);
        state.appliedWidth=width;
        access.fullWidth.setInt(owner,width);
        boolean shortened=access.shortened.getBoolean(owner);
        int selectedIndex=access.selectedIndex.getInt(owner);
        boolean reopen=shortened&&(!on||selectedIndex<0||selectedIndex>=5||!state.selected[selectedIndex]);
        WindowManager.LayoutParams params=(WindowManager.LayoutParams)access.layoutParams.get(owner);
        int shortWidth=access.shortWidth.getInt(owner);
        if(shortened&&!reopen&&(shortWidth<=0||shortWidth<state.cellWidths[selectedIndex])){
            shortWidth=itemWidth(state,selectedIndex);
            if(shortWidth>0)access.shortWidth.setInt(owner,shortWidth);else reopen=true;
        }
        if(reopen){
            shortened=false;access.shortened.setBoolean(owner,false);access.selectedIndex.setInt(owner,-1);
            // Recover the original full-list anchor before replacing a single-item
            // window, including when customization is switched off while collapsed.
            if(params!=null&&selectedIndex>=0&&selectedIndex<5){
                params.x-=content.getLeft()+content.getChildAt(selectedIndex).getLeft();
                access.pointX.setInt(owner,params.x);access.saveX.invoke(owner,params.x);
            }
        }
        int activeWidth=shortened?shortWidth:width;
        changed|=access.currentWidth.getInt(owner)!=activeWidth||params!=null&&params.width!=activeWidth;
        access.currentWidth.setInt(owner,activeWidth);
        if(params!=null)params.width=activeWidth;
        access.rectangle.invoke(state.background,0f,(float)width);
        if(shortened)access.rectangle.invoke(state.shortBackground,0f,(float)activeWidth);
        state.background.setAlpha(on?opacity(owner):state.backgroundAlpha);
        state.shortBackground.setAlpha(on?opacity(owner):state.shortBackgroundAlpha);
        if(reopen&&live&&access.added.getBoolean(owner))access.showMode.invoke(owner,false);
        if(live&&changed&&access.added.getBoolean(owner)){
            View root=(View)access.activeRoot.get(owner);
            // Reuse OEM positioning and window update logic.
            access.clamp.invoke(owner);
            Object manager=access.windowManager.get(owner);
            access.updateWindow.invoke(manager,root,params);
            root.requestLayout();
        }
        report(owner,state,requested,selected,nativeWidth,activeWidth,on?"applied":requested?state.sizingPhase:"restored");
    }

    private void report(Object owner,State state,boolean requested,String selected,int nativeWidth,int width,String phase)throws IllegalAccessException{
        FeatureSettings.diagnostic(state.content.getContext(),GameOptions.PERFORMANCE_MONITOR+"_state",
                "enabled="+requested+";items="+selected+";width="+width+";background_alpha="+state.background.getAlpha()
                +";text_alpha="+(state.applied?"1":"native")+";state="+(state.applied?"APPLIED":requested?"WAITING_FOR_SIZE":"RESTORED")
                +";phase="+phase+";applied="+state.applied+";nativeFullWidth="+nativeWidth+";originalWidth="+state.originalWidth
                +";itemMarginDp="+state.marginDp
                +";appliedWidth="+state.appliedWidth+";shortened="+access.shortened.getBoolean(owner)+";shortWidth="+access.shortWidth.getInt(owner));
    }

    private int hitIndex(State state,float x){
        int closest=0;float bestEdge=Float.POSITIVE_INFINITY,bestCenter=Float.POSITIVE_INFINITY;
        for(int i=0;i<9;i++)if(state.selected[i]){
            View item=state.cells[i];
            float left=state.content.getLeft()+item.getLeft();
            float right=left+(item.getWidth()>0?item.getWidth():state.cellWidths[i]);
            float edge=Math.max(0f,Math.max(left-x,x-right));
            float center=Math.abs(x-(left+right)/2f);
            // Negative spacing and OEM layout offsets can overlap cell bounds.
            // Prefer the closest visible cell centre within that overlap.
            if(edge<bestEdge||(edge==bestEdge&&center<bestCenter)){
                closest=i;bestEdge=edge;bestCenter=center;
            }
        }
        return closest;
    }

    private void restoreNativeItems(Object owner,State state)throws IllegalAccessException{
        // OEM initFloatLayout counts every child, including GONE sensor cells.
        // Its five-item hit/animation/compact-root contract must stay five items.
        @SuppressWarnings("unchecked") ArrayList<View> items=(ArrayList<View>)access.nativeItems.get(owner);
        if(items==null)return;
        boolean same=items.size()==5;
        for(int i=0;same&&i<5;i++)same=items.get(i)==state.cells[i];
        if(!same){items.clear();for(int i=0;i<5;i++)items.add(state.cells[i]);}
        access.nativeCount.setInt(owner,5);
    }

    private void click(Object owner,State state,float x)throws ReflectiveOperationException{
        boolean shortened=access.shortened.getBoolean(owner);
        WindowManager.LayoutParams params=(WindowManager.LayoutParams)access.layoutParams.get(owner);
        if(params==null)return;
        if(shortened){
            int previous=access.selectedIndex.getInt(owner);
            if(previous>=0&&previous<5)params.x-=state.content.getLeft()+state.content.getChildAt(previous).getLeft();
            access.shortened.setBoolean(owner,false);access.selectedIndex.setInt(owner,-1);
            params.width=access.fullWidth.getInt(owner);
        }else{
            int index=hitIndex(state,x);View item=state.content.getChildAt(index);
            // OEM compact roots contain only the five native views. Keep additional
            // sensor cells expanded instead of requesting a nonexistent compact view.
            if(index>=5)return;
            int width=itemWidth(state,index);
            if(width<=0)return;
            params.x+=state.content.getLeft()+item.getLeft();
            access.selectedIndex.setInt(owner,index);access.shortened.setBoolean(owner,true);
            access.shortWidth.setInt(owner,width);params.width=width;
        }
        access.pointX.setInt(owner,params.x);
        access.currentWidth.setInt(owner,params.width);
        access.saveX.invoke(owner,params.x);
        access.showMode.invoke(owner,!shortened);
        refresh(owner,true);
        access.fade.invoke(owner,true);
    }

    private static int itemWidth(State state,int index){
        View item=state.content.getChildAt(index);
        return Math.max(item.getWidth(),state.cellWidths[index]);
    }

    private void error(Throwable error){
        FeatureSettings.diagnosticError(FeatureSettings.from(null),GameOptions.PERFORMANCE_MONITOR+"_error","monitor",error);
    }

    private static final class State{
        final ViewGroup content;final View background,shortBackground;
        final View[] cells=new View[9];boolean extrasAttached=true;
        int originalWidth,appliedWidth;final int[] widths=new int[9],cellWidths=new int[9],visibility=new int[9];
        final boolean[] selected=new boolean[9];final float backgroundAlpha,shortBackgroundAlpha;
        final MonitorTelemetry telemetry;
        final int[] nativeCellWidths=new int[9],nativeLeft=new int[9],nativeRight=new int[9];final float[] nativeWeights=new float[9];int marginDp;
        String selection="",sizingPhase="pending_cell_sizes";boolean applied,sizingReady,cellsShrunk;int count;
        State(ViewGroup content,View background,View shortBackground){
            this.content=content;this.background=background;this.shortBackground=shortBackground;
            backgroundAlpha=background.getAlpha();shortBackgroundAlpha=shortBackground.getAlpha();
            for(int i=0;i<5;i++)visibility[i]=content.getChildAt(i).getVisibility();
            telemetry=new MonitorTelemetry(content);
            for(int i=0;i<9;i++)cells[i]=content.getChildAt(i);
            for(int i=5;i<9;i++){visibility[i]=View.VISIBLE;widths[i]=cellWidths[i]=content.getChildAt(i).getLayoutParams().width;}
            for(int i=0;i<9;i++){ViewGroup.LayoutParams p=content.getChildAt(i).getLayoutParams();nativeCellWidths[i]=p.width;
                if(p instanceof ViewGroup.MarginLayoutParams){nativeLeft[i]=((ViewGroup.MarginLayoutParams)p).leftMargin;nativeRight[i]=((ViewGroup.MarginLayoutParams)p).rightMargin;}
                if(p instanceof android.widget.LinearLayout.LayoutParams)nativeWeights[i]=((android.widget.LinearLayout.LayoutParams)p).weight;}
            attachExtras(false);
        }
        void attachExtras(boolean attach){
            if(extrasAttached==attach)return;
            for(int i=5;i<9;i++)if(attach)content.addView(cells[i]);else content.removeView(cells[i]);
            extrasAttached=attach;
        }
        int fit(boolean on,String selection,int wanted,int gap){
            int maximum=content.getContext().getResources().getDisplayMetrics().widthPixels;
            boolean shrink=on&&maximum>0&&wanted>maximum;
            int chrome=originalWidth;for(int i=0;i<5;i++)chrome-=widths[i];
            int cells=0,margins=0;String[] items=GamePerformanceMonitorConfig.items();
            int count=0;for(int i=0;i<9;i++)if(GamePerformanceMonitorConfig.selected(selection,items[i])){cells+=cellWidths[i];margins+=widths[i]-cellWidths[i];count++;}
            margins+=on?Math.max(0,count-1)*gap:0;
            boolean first=true;
            for(int i=0;i<9;i++){
                View item=this.cells[i];ViewGroup.LayoutParams p=item.getLayoutParams();
                boolean selected=on&&GamePerformanceMonitorConfig.selected(selection,items[i]);
                if(p instanceof ViewGroup.MarginLayoutParams){ViewGroup.MarginLayoutParams m=(ViewGroup.MarginLayoutParams)p;
                    int left=nativeLeft[i]+(selected&&!first?gap:0);
                    if(m.leftMargin!=left||m.rightMargin!=nativeRight[i]){m.leftMargin=left;m.rightMargin=nativeRight[i];item.setLayoutParams(p);}}
                if(selected)first=false;
            }
            float ratio=shrink&&cells>0?Math.max(1,maximum-chrome-margins)/(float)cells:1f;
            if(shrink||cellsShrunk)for(int i=0;i<9;i++){
                View item=this.cells[i];ViewGroup.LayoutParams p=item.getLayoutParams();
                int width=shrink?Math.max(1,(int)(cellWidths[i]*ratio)):nativeCellWidths[i];
                float weight=shrink?0:nativeWeights[i];boolean changed=p.width!=width;p.width=width;
                if(p instanceof android.widget.LinearLayout.LayoutParams){android.widget.LinearLayout.LayoutParams linear=(android.widget.LinearLayout.LayoutParams)p;changed|=linear.weight!=weight;linear.weight=weight;}
                if(changed)item.setLayoutParams(p);
            }
            cellsShrunk=shrink;
            return shrink?maximum:wanted;
        }
        void capture(int width){
            sizingReady=false;sizingPhase="pending_cell_sizes";
            // The OEM cells use wrap_content + weight. Measure the original five
            // cells at each valid native size, including those currently hidden by us.
            int[] currentVisibility=new int[5];
            int[] currentLeft=new int[5],currentRight=new int[5];
            int[] currentWidths=new int[5];float[] currentWeights=new float[5];
            for(int i=0;i<5;i++){ViewGroup.LayoutParams p=content.getChildAt(i).getLayoutParams();
                if(p instanceof ViewGroup.MarginLayoutParams){ViewGroup.MarginLayoutParams m=(ViewGroup.MarginLayoutParams)p;
                    currentLeft[i]=m.leftMargin;currentRight[i]=m.rightMargin;m.leftMargin=nativeLeft[i];m.rightMargin=nativeRight[i];}
                if(!cellsShrunk){nativeCellWidths[i]=p.width;if(p instanceof android.widget.LinearLayout.LayoutParams)nativeWeights[i]=((android.widget.LinearLayout.LayoutParams)p).weight;}
                currentWidths[i]=p.width;p.width=nativeCellWidths[i];
                if(p instanceof android.widget.LinearLayout.LayoutParams){currentWeights[i]=((android.widget.LinearLayout.LayoutParams)p).weight;((android.widget.LinearLayout.LayoutParams)p).weight=nativeWeights[i];}}
            int[] extraVisibility=new int[4];
            for(int i=5;i<9;i++){extraVisibility[i-5]=cells[i].getVisibility();cells[i].setVisibility(View.GONE);}
            for(int i=0;i<5;i++){View item=content.getChildAt(i);currentVisibility[i]=item.getVisibility();item.setVisibility(visibility[i]);}
            try{
                content.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
                int[] cells=new int[5],occupied=new int[5];boolean ready=true;
                long minimum=content.getPaddingLeft()+content.getPaddingRight();
                for(int i=0;i<5;i++){
                    View item=content.getChildAt(i);ViewGroup.LayoutParams params=item.getLayoutParams();
                    cells[i]=item.getMeasuredWidth()>0?item.getMeasuredWidth():params.width>0?params.width:0;
                    occupied[i]=cells[i];if(cells[i]<=0)ready=false;
                    if(params instanceof ViewGroup.MarginLayoutParams){ViewGroup.MarginLayoutParams margin=(ViewGroup.MarginLayoutParams)params;occupied[i]+=margin.leftMargin+margin.rightMargin;}
                    minimum+=occupied[i];
                }
                if(!ready)return;
                if(width<minimum){sizingPhase="native_width_too_small";return;}
                originalWidth=width;sizingReady=true;sizingPhase="ready";
                System.arraycopy(cells,0,cellWidths,0,5);System.arraycopy(occupied,0,widths,0,5);
            }finally{for(int i=0;i<5;i++)content.getChildAt(i).setVisibility(currentVisibility[i]);
                for(int i=0;i<5;i++){ViewGroup.LayoutParams p=content.getChildAt(i).getLayoutParams();p.width=currentWidths[i];if(p instanceof android.widget.LinearLayout.LayoutParams)((android.widget.LinearLayout.LayoutParams)p).weight=currentWeights[i];
                    if(p instanceof ViewGroup.MarginLayoutParams){((ViewGroup.MarginLayoutParams)p).leftMargin=currentLeft[i];((ViewGroup.MarginLayoutParams)p).rightMargin=currentRight[i];}}
                for(int i=5;i<9;i++)cells[i].setVisibility(extraVisibility[i-5]);}
        }
    }

    // Declaration order preserves precedence when a target exposes several complete profiles.
    private enum Profile {
        MODERN("GameAssist17"), NAMED("GameAssist16"), COMPACT("compact-fields"), V16_5("GameAssist16.5"),
        COMPACT_SR("compact-fields-sr");

        final String label;

        Profile(String label) {
            this.label = label;
        }

        String fieldName(String modern, String named, String compact, String v165) {
            return switch (this) {
                case MODERN -> modern;
                case NAMED -> named;
                case COMPACT -> compact;
                case V16_5 -> v165;
                case COMPACT_SR -> compact;
            };
        }

        String methodName(String modern, String named) {
            return this == NAMED ? named : modern;
        }

        // One compact implementation moved both methods together. Never mix
        // its alpha/position handlers with a partial match from another profile.
        String methodName(String modern, String named, String compactSR) {
            return this == COMPACT_SR ? compactSR : methodName(modern, named);
        }
    }

    /** Validate the whole known OEM route before registering any interception. */
    private static final class Access {
        final String route;
        final Field context,content,background,shortBackground,fullWidth,currentWidth,shortWidth,layoutParams,shortened,selectedIndex,added,activeRoot,windowManager,pointX,nativeItems,nativeCount;
        final Method init,dimensions,params,showMode,add,backgroundAlpha,hitIndex,click,rectangle,clamp,updateWindow,saveX,fade;

        static Access resolve(ClassLoader loader) throws ReflectiveOperationException {
            Class<?> type = Class.forName(TYPE, false, loader);
            StringBuilder missing = new StringBuilder("No complete performance monitor profile");
            for (Profile profile : Profile.values()) {
                try {
                    return new Access(type, loader, profile);
                } catch (ReflectiveOperationException mismatch) {
                    missing.append("; ").append(profile.label).append(": ").append(mismatch);
                }
            }
            throw new ReflectiveOperationException(missing.toString());
        }

        private Access(Class<?> type, ClassLoader loader, Profile profile) throws ReflectiveOperationException {
            route = profile.label;
            nativeItems = field(type, profile.fieldName("H", "mViewList", "B", "D"), ArrayList.class);
            nativeCount = field(type, profile.fieldName("I", "mViewsSize", "C", "E"), int.class);
            context = field(type, profile.fieldName("j", "mContext", "d", "f"), Context.class);
            content = field(type, profile.fieldName("m", "mContentLayout", "g", "i"), android.widget.LinearLayout.class);
            background = field(type, profile.fieldName("n", "mMonitorBackgroundView", "h", "j"),
                    Class.forName(TYPE.replace("PerformanceMonitorFloatingWindow", "CornerRectangle"), false, loader));
            shortBackground = field(type, profile.fieldName("o", "mShortenMonitorBackgroundView", "i", "k"), background.getType());
            fullWidth = field(type, profile.fieldName("J", "mFixedWidth", "D", "F"), int.class);
            currentWidth = field(type, profile.fieldName("L", "mWindowWidth", "F", "H"), int.class);
            shortWidth = field(type, profile.fieldName("R", "mShortenViewWidth", "L", "N"), int.class);
            layoutParams = field(type, profile.fieldName("v", "mLayoutParams", "p", "r"), WindowManager.LayoutParams.class);
            shortened = field(type, profile.fieldName("U", "mIsViewGroupShorten", "O", "Q"), boolean.class);
            selectedIndex = field(type, profile.fieldName("V", "mLastClickIndex", "P", "R"), int.class);
            added = field(type, profile.fieldName("h", "mWindowAdd", "b", "d"), boolean.class);
            activeRoot = field(type, profile.fieldName("k", "mFloatLayout", "e", "g"), ViewGroup.class);
            windowManager = field(type, profile.fieldName("w", "mWindowManager", "q", "s"),
                    Class.forName("cn.nubia.gameassist.utils.WindowManagerUtil", false, loader));
            pointX = field(type, profile.fieldName("S", "mPointX", "M", "O"), int.class);

            init = method(type, profile.methodName("I", "initView"), void.class);
            dimensions = method(type, profile.methodName("H", "initSize"), void.class);
            params = method(type, profile.methodName("G", "initLayoutParams"), WindowManager.LayoutParams.class);
            showMode = method(type, profile.methodName("v", "addOpenOrShortenWindow"), void.class, boolean.class);
            add = method(type, "addFloatView", void.class, String.class);
            backgroundAlpha = method(type, profile.methodName("R", "setAlpha", "S"), void.class, float.class);
            hitIndex = method(type, profile.methodName("A", "getItemIndex"), int.class, float.class);
            click = method(type, profile.methodName("N", "onItemClick"), void.class, float.class);
            rectangle = method(background.getType(), "setRectanglePara", void.class, float.class, float.class);
            clamp = method(type, profile.methodName("w", "checkLayoutParams"), void.class);
            updateWindow = method(windowManager.getType(), profile.methodName("c", "updateViewLayout"), void.class, View.class, ViewGroup.LayoutParams.class);
            saveX = method(type, profile.methodName("Q", "saveFloatingX", "R"), void.class, int.class);
            fade = method(type, profile.methodName("y", "fadeLayout"), void.class, boolean.class);
        }

        private static Field field(Class<?> type, String name, Class<?> expected) throws ReflectiveOperationException {
            Field field = type.getDeclaredField(name);
            if (field.getType() != expected || Modifier.isStatic(field.getModifiers()))
                throw new NoSuchFieldException("Expected instance " + expected.getName() + " " + type.getName() + "." + name + ", found " + field);
            field.setAccessible(true);
            return field;
        }

        private static Method method(Class<?> type, String name, Class<?> result, Class<?>... args) throws ReflectiveOperationException {
            Method method = type.getDeclaredMethod(name, args);
            if (method.getReturnType() != result || Modifier.isStatic(method.getModifiers()))
                throw new NoSuchMethodException("Expected instance method returning " + result.getName() + ", found " + method);
            method.setAccessible(true);
            return method;
        }
    }
    private interface Action{Object run(Chain chain)throws Throwable;}
}
