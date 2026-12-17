package ls.augment.com.hook;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.service.notification.StatusBarNotification;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.WeakHashMap;
import java.lang.ref.WeakReference;
import java.util.IdentityHashMap;
import java.util.ArrayList;
import java.util.function.BiConsumer;
import ls.augment.com.IslandDownloadPolicy;
import static ls.augment.com.hook.SystemUiAdapter.*;

/** Supplemental content in OEM cards. The OEM manager owns gestures, windows and animations. */
final class DuoNotificationCards {
    private static final String OEM="com.zte.feature.dynamicisland.";
    private static final String ID="ls.augment.com_duo_notification";
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    // SystemUI process-owned host; close retires callbacks after native removal completes.
    //noinspection StaticFieldLeak
    private static final java.util.Set<DuoNotificationCards> hosts=java.util.Collections.newSetFromMap(new IdentityHashMap<>());
    // Removal can reach the OEM polling hook after close(). Keep only weak identity for that handoff.
    private static final Map<View,WeakReference<Object>> navigation=new WeakHashMap<>();
    static boolean navigationCard(Object manager,Object card){
        WeakReference<Object> owner=navigation.get(card);
        return owner!=null&&owner.get()==manager;
    }
    private final String id;
    private static DuoNotificationCards forManager(Object manager){
        for(DuoNotificationCards host:hosts)if(host.manager==manager&&host.selected())return host;return null;
    }
    private static DuoNotificationCards forView(Object view){
        for(DuoNotificationCards host:hosts)if(host.island==view||host.panelFor(view)!=null)return host;return null;
    }
    static boolean ownsSurface(Object manager,Object view){
        DuoNotificationCards host=forView(view);return host!=null&&!host.closed&&host.manager==manager;
    }
    private static DuoNotificationCards forHeight(Object value){
        for(DuoNotificationCards host:hosts)if(Integer.valueOf(host.panelHeightId).equals(value)&&host.selectedHeight()>0)return host;return null;
    }
    // A close callback can arrive after hide(), even after another card or host was attached.
    private static final Map<View, OrdinaryClose> ordinaryCards = new WeakHashMap<>();
    private static boolean closeHook;
    private static final class OrdinaryClose {
        final WeakReference<Object> manager;
        final WeakReference<View> statusBar;
        boolean closing, withdrawing;
        OrdinaryClose(Object manager,View statusBar) {
            this.manager = new WeakReference<>(manager);
            this.statusBar = new WeakReference<>(statusBar);
        }
    }
    static View closingStatusBar(Object manager) {
        if (ordinaryCards.isEmpty()) return null;
        try {
            OrdinaryClose state = ordinaryCards.get(call(manager,"getPermanentIsland"));
            return state != null && state.manager.get() == manager ? state.statusBar.get() : null;
        } catch (ReflectiveOperationException missing) { return null; }
    }
    private final View statusBar;
    private final Context context;
    private final Object manager;
    private final boolean fullscreen;
    private final Runnable open;
    private IslandGestureActions.Target gesture;
    private Object gestureRevision;
    static IslandGestureActions.Target gestureTarget(Object manager){
        DuoNotificationCards host=forManager(manager);return host==null?null:host.gesture;
    }
    Runnable panelChanged;
    private final Method initialize,add,remove,panelHeight,heartbeat;
    private final Map<String,Object> registry;
    private final int panelWidth,panelHeightId;
    private ViewGroup island,panel;
    private View compact,content;
    private DuoCompactText compactText;
    private IslandCompactWidth compactWidth;
    private ImageView mini;
    private DuoDownloadPanel download;
    private int height;
    private boolean closed,published;
    private View pendingAdd;
    private final Runnable retryAdd=this::retryAdd;
    private int waitingFrames;
    private final IslandFrameProof frames=new IslandFrameProof();
    private final Runnable pulse=this::pulse;
    private final Map<View,Retired> retiring=new IdentityHashMap<>();
    private final Runnable reap=this::reap;
    private long retireDeadline;
    private static final class Retired {
        final View panel;final DuoDownloadPanel content;final int height;
        Retired(View panel,DuoDownloadPanel content,int height){this.panel=panel;this.content=content;this.height=height;}
    }
    private View panelFor(Object view){Retired old=retiring.get(view);return old!=null?old.panel:view==island?panel:null;}
    private int selectedHeight(){try{Object view=call(manager,"getPermanentIsland");Retired old=retiring.get(view);
        return old!=null?old.height:view==island?height:0;}catch(Exception missing){return 0;}}

    static int install(AugmentModule module,ClassLoader loader){
        int count=0;
        int completion = hookNamed(module,loader,"duo_notification_cards",OEM+"PermanentIslandManager",
                "onPermanentIslandPanelCloseAnimationEnd",3,(owner,args,result)->{
            OrdinaryClose state = ordinaryCards.get(args[0]);
            if (state == null || state.manager.get() != owner
                    || !(args[1] instanceof Boolean) || !(args[2] instanceof Boolean)) return PASS;
            if (IslandPanelGuard.owns(owner,args[0]) && IslandPanelGuard.close(owner,args[0],
                    (Boolean)args[1],(Boolean)args[2],"notification_manager_hook")) return null;
            state.closing = false;
            View card = (View)args[0];
            boolean removed = state.withdrawing || (Boolean)args[1];
            boolean handled = NativeIslandPanelCompat.closeEnd(owner,card,removed,(Boolean)args[2],
                    message -> FeatureSettings.diagnostic(card.getContext(),"ls_augment_duo_panel_close",message));
            return handled ? null : PASS;
        },null);
        closeHook = completion > 0;
        count += completion;
        count+=hookNamed(module,loader,"duo_notification_cards",OEM+"PermanentIslandManager","showPermanentPanelIsland",0,(o,a,r)->{
            DuoNotificationCards h=forManager(o);
            if(h!=null&&!h.fullscreen&&o==h.manager&&h.selected()&&!h.prepareExpansion())return null;
            return PASS;
        },null);
        count+=hookNamed(module,loader,"duo_notification_cards",OEM+"DynamicPermanentIsland","updateViewVisibility",2,(o,a,r)->{
            DuoNotificationCards h=forView(o);
            if(h!=null&&!h.fullscreen&&h.panelFor(o)!=null){((View)o).setAlpha((Boolean)a[0]?1f:0f);return null;}
            return PASS;
        },null);
        count+=hookNamed(module,loader,"duo_notification_cards",OEM+"DynamicPermanentIsland","updatePanelVisibility",3,(o,a,r)->{
            DuoNotificationCards h=forView(o);
            if(h!=null&&!h.fullscreen&&h.panelFor(o)!=null){
                Class<?> animation=Class.forName(OEM+"DynamicIslandAnimation",false,loader);
                Method alpha=animation.getDeclaredMethod("startPanelAlphaAnimation",View.class,boolean.class,boolean.class);
                alpha.setAccessible(true);alpha.invoke(null,o,!(Boolean)a[0],false);alpha.invoke(null,h.panelFor(o),(Boolean)a[0],true);
                return null;
            }return PASS;
        },null);
        count+=hookNamed(module,loader,"duo_notification_cards","com.zte.utils.ResourceUtil","getDimensionPixelSizeInDefaultDpi",1,(o,a,r)->{
            DuoNotificationCards h=forHeight(a[0]);
            return h!=null&&!h.fullscreen&&h.selectedHeight()>0&&Integer.valueOf(h.panelHeightId).equals(a[0])?h.selectedHeight():PASS;
        },null);
        count+=hookNamed(module,loader,"duo_notification_cards",OEM+"PermanentIslandManager","onClick",0,(o,a,r)->{
            DuoNotificationCards h=forManager(o);
            if(h!=null&&h.fullscreen&&o==h.manager&&h.selected())h.prepareExpansion();
            if(h!=null && !h.fullscreen){h.expand();return null;}
            return PASS;
        },null);
        // Fullscreen long press opens the source. Preserve the original PendingIntent,
        // rather than reconstructing a different activity Intent from its package.
        count+=hookNamed(module,loader,"duo_notification_cards",OEM+"RemoteViewIsland","handleIslandClick",0,(o,a,r)->{
            DuoNotificationCards h=forView(o);
            if(h!=null&&o==h.island){h.open.run();return false;}return PASS;
        },null);
        count+=hookNamed(module,loader,"duo_notification_cards",OEM+"PermanentIslandManager","onLongClick",0,(o,a,r)->{
            DuoNotificationCards h=forManager(o);
            if(h!=null&&o==h.manager&&h.selected()){
                if(!Boolean.TRUE.equals(call(o,"forceNotClick")))h.open.run();return null;
            }return PASS;
        },null);
        return count+IslandGestureActions.install(module,loader);
    }

    @SuppressWarnings("unchecked")
    DuoNotificationCards(Context context,ClassLoader loader,Object manager,boolean fullscreen,Runnable open,View statusBar)throws Exception{
        this(context,loader,manager,fullscreen,open,statusBar,ID);
    }
    @SuppressWarnings("unchecked")
    DuoNotificationCards(Context context,ClassLoader loader,Object manager,boolean fullscreen,Runnable open,View statusBar,String id)throws Exception{
        this.id=id;this.statusBar=statusBar;
        this.context=context;this.manager=manager;this.fullscreen=fullscreen;this.open=open;
        Class<?> base=Class.forName(OEM+"DynamicPermanentIsland",false,loader);
        Class<?> type=Class.forName(OEM+"RemoteViewIsland",false,loader);
        Class<?> panelType=Class.forName(OEM+"RemoteViewPanelIsland",false,loader);
        if(!FrameLayout.class.isAssignableFrom(type)||!FrameLayout.class.isAssignableFrom(panelType))throw new IllegalStateException("notification_card_view_type");
        Method init;
        try{init=MagicIslandScenes.exact(type,"initIsland",void.class,String.class,String.class,String.class,Intent.class,String.class,int.class,boolean.class,boolean.class);}
        catch(NoSuchMethodException modern){
            try{init=MagicIslandScenes.exact(type,"initIsland",void.class,String.class,String.class,Intent.class,String.class,int.class);}
            catch(NoSuchMethodException old){init=MagicIslandScenes.exact(type,"initIsland",void.class,String.class,String.class,String.class,int.class);}
        }
        initialize=init;
        add=fullscreen?MagicIslandScenes.exact(manager.getClass(),"addPermanentIslandFullScreen",void.class,base,boolean.class)
                :MagicIslandScenes.exact(manager.getClass(),"addPermanentIslandInner",void.class,base);
        remove=fullscreen?MagicIslandScenes.exact(manager.getClass(),"handleRemoveIsland",void.class,String.class)
                :MagicIslandScenes.exact(manager.getClass(),"removePermanentIsland",void.class,base);
        // Only the separate fullscreen window uses this method and the native app registry.
        panelHeight=fullscreen?MagicIslandScenes.exact(manager.getClass(),"updatePanelHeight",void.class,View.class):null;
        if(!fullscreen){
            MagicIslandScenes.exact(manager.getClass(),"updateDynamicWindowHeightParams",void.class,boolean.class);
            MagicIslandScenes.typed(manager.getClass(),"mDynamicIslandContainer",View.class);
            if (!NativeIslandPanelCompat.canExpand(manager,detail ->
                    FeatureSettings.diagnostic(context,"ls_augment_duo_panel_close",detail))
                    || (NativeIslandPanelCompat.ordinary(manager) && !closeHook))
                throw new IllegalStateException("ordinary_panel_close_contract");
        }
        MagicIslandScenes.exact(type,"setPanelIsland",void.class,base);
        MagicIslandScenes.exact(type,"setSmallIsland",void.class,View.class);
        if(fullscreen)MagicIslandScenes.exact(type,"handleIslandClick",boolean.class);
        MagicIslandScenes.exact(manager.getClass(),"forceNotClick",boolean.class);
        MagicIslandScenes.exact(manager.getClass(),"onClick",void.class);
        MagicIslandScenes.exact(manager.getClass(),"onLongClick",void.class);
        MagicIslandScenes.exact(manager.getClass(),"getPermanentIsland",base);
        registry=fullscreen?(Map<String,Object>)MagicIslandScenes.typed(manager.getClass(),"mAppIslandList",Map.class).get(manager):null;
        if(fullscreen&&registry==null)throw new IllegalStateException("app_island_registry_missing");
        Method beat=null;
        if(fullscreen)try{beat=MagicIslandScenes.exact(manager.getClass(),"handleIslandHeartBeat",void.class,String.class);}
        catch(NoSuchMethodException older){/* The older application-card engine has no heartbeat protocol. */}
        heartbeat=beat;
        for(String name:new String[]{"remote_view_island_layout","remote_view_panel_island_layout","remote_view_small_island_layout","app_island_layout","app_island_panel_layout"})resource("layout",name);
        if(heartbeat!=null){
            MagicIslandScenes.exact(manager.getClass(),"markIslandOnTime",void.class,String.class);
            MagicIslandScenes.exact(manager.getClass(),"reportIslandStatus",void.class,base,int.class);
            MagicIslandScenes.exact(manager.getClass(),"setIslandShowing",void.class,String.class,boolean.class);
        }
        panelWidth=context.getResources().getDimensionPixelSize(resource("dimen","dynamic_island_window_width"));
        panelHeightId=resource("dimen","dynamic_island_panel_height_normal");
        if(panelWidth<=0)throw new IllegalStateException("notification_card_width");
        hosts.add(this);
    }
    private void create(boolean progress)throws Exception{
        if(island!=null&&progress==(download!=null))return;
        hide();
        ViewGroup next=(ViewGroup)inflate("remote_view_island_layout");
        ViewGroup expanded=(ViewGroup)inflate("remote_view_panel_island_layout");
        if (!fullscreen) DuoPanelShape.attach(expanded,field(manager,"mDynamicIslandRoot"));
        View small=inflate("app_island_layout"),large=inflate("app_island_panel_layout");
        call(small,"initAppIsland","ls.augment.com","","",null,null,"",null,"");
        if(progress || field(small,"mDisplayText") instanceof TextView)prepareCompactLabel(small);
        call(large,"initPanelIsland","ls.augment.com","");
        // New flags grant visibility over fullscreen apps/on keyguard, not the host layout.
        // Supplemental notifications retain the previous native restrictions.
        if(initialize.getParameterCount()==8)initialize.invoke(next,"ls.augment.com",id,"duo_notification",null,null,1,false,false);
        else if(initialize.getParameterCount()==5)initialize.invoke(next,"ls.augment.com",id,null,null,1);
        else initialize.invoke(next,"ls.augment.com",id,null,1);
        call(next,"setPanelIsland",expanded);set(next,"mKeyguardIsland",false);
        ViewGroup smallHost=(ViewGroup)inflate("remote_view_small_island_layout");
        ImageView smallIcon=new ImageView(context);smallIcon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        int iconSize=Math.round(Native12IslandStyle.SMALL_ICON*context.getResources().getDisplayMetrics().density);
        FrameLayout.LayoutParams iconParams=new FrameLayout.LayoutParams(iconSize,iconSize);iconParams.gravity=android.view.Gravity.CENTER;
        smallHost.addView(smallIcon,iconParams);call(next,"setSmallIsland",smallHost);
        next.addView(small,new FrameLayout.LayoutParams(-1,-1));
        expanded.addView(large,new FrameLayout.LayoutParams(-1,-2));
        DuoDownloadPanel progressPanel=progress?new DuoDownloadPanel(large):null;
        if(!progress)large.setOnLongClickListener(v->{open.run();return true;});
        island=next;panel=expanded;compact=small;content=large;download=progressPanel;mini=smallIcon;
        compactWidth=null;
        if(progress)try{compactWidth=new IslandCompactWidth(context,manager,island);}
        catch(Exception missing){FeatureRuntimeLog.state("ISLAND_COMPACT_WIDTH","native",missing.getMessage());}
        Native12IslandStyle.compact(small);Native12IslandStyle.panel(large);
        if(fullscreen&&!IslandNativeSurface.blackSurfaceAvailable(manager,false)){
            small.setBackground(Native12IslandStyle.background(context,false));smallHost.setBackground(Native12IslandStyle.background(context,false));
        }
        if(fullscreen&&!IslandNativeSurface.blackSurfaceAvailable(manager,true))large.setBackground(Native12IslandStyle.background(context,true));
        if (!fullscreen && NativeIslandPanelCompat.ordinary(manager))
            ordinaryCards.put(next,new OrdinaryClose(manager,statusBar));
        // A native secondary tap opens this panel directly, without the primary
        // onClick hook. Register the owned surface before either entry can use it.
        bindInteraction();
    }
    private void prepareCompactLabel(View card) {
        Object value = field(card,"mDisplayText");
        if (!(value instanceof TextView)) throw new IllegalStateException("compact_text_missing");
        TextView label = (TextView)value;
        // Some ordinary layouts leave AppIsland's text hidden or outside the compact window.
        // This copy belongs to Duo. Keep the OEM icon in its start slot and pin the metric at the end.
        if (label.getParent() instanceof FrameLayout) {
            FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(-1,-2);
            params.gravity = android.view.Gravity.END | android.view.Gravity.CENTER_VERTICAL;
            params.setMarginStart(Math.round(34 * context.getResources().getDisplayMetrics().density));
            params.setMarginEnd(Math.round(10 * context.getResources().getDisplayMetrics().density));
            label.setLayoutParams(params);
        }
        label.setVisibility(View.VISIBLE);
        label.setAlpha(1f);
        label.setSingleLine(true);
        label.setGravity(android.view.Gravity.END | android.view.Gravity.CENTER_VERTICAL);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        Native12IslandStyle.text(label,Native12IslandStyle.COMPACT_TEXT,true);
        compactText=new DuoCompactText(label);
    }
    boolean show(String title,String subtitle,String label,Drawable icon){
        if(closed)return false;
        gesture=null;gestureRevision=null;
        try{
            create(false);
            String summary=label==null||label.isBlank()?title:label;
            if(compactText!=null)compactText.bind(summary,"");else call(compact,"setDisplayText",summary);
            image(compact,"mDisplayIcon",icon);mini.setImageDrawable(icon);
            text(content,"mDisplayText",title);text(content,"mDisplaySecondText",subtitle);image(content,"mDisplayIcon",icon);
            Object badge=field(content,"mDisplaySmallIcon");if(badge instanceof View)((View)badge).setVisibility(View.GONE);
            publish();return true;
        }catch(Exception failure){failed(failure);return false;}
    }
    boolean showEvent(IslandEvent event,java.util.function.Consumer<IslandEvent.Action> dispatch){
        if(closed)return false;
        try{
            IslandContentPresentation display=IslandContentPresentation.event(context,event);
            create(true);
            boolean navigation = "navigation".equals(event.scene);
            if(navigation&&fullscreen)DuoNotificationCards.navigation.put(island,new WeakReference<>(manager));
            compactText.navigation(navigation);
            compactText.bind(display.compact,IslandContentPresentation.compactMetric(event.compact,display.compact,event.progress));
            if (navigation && event.icon instanceof ls.augment.com.GlassIcon && event.contentFields.containsKey("road")) {
                Object image = field(compact, "mDisplayIcon");
                if (image instanceof ImageView) bindDirection((ImageView) image, event.icon);
                bindDirection(mini, ((ls.augment.com.GlassIcon) event.icon).copyDirection());
            } else {
                image(compact,"mDisplayIcon",event.icon);
                mini.setImageDrawable(event.icon);
            }
            download.bindEvent(event,dispatch);
            gestureSource(event.notification,event.scene);
            String summary = "navigation".equals(event.scene) ? display.title : display.title+"，"+display.compact;
            compact.setContentDescription(summary);mini.setContentDescription(summary);
            content.setContentDescription(display.detail.isEmpty()?display.title:display.title+"，"+display.detail);
            publish();return true;
        }catch(Exception failure){failed(failure);return false;}
    }
    boolean showDownload(IslandDownloadPolicy.Entry<StatusBarNotification> entry,Drawable icon,String app,
            BiConsumer<IslandDownloadPolicy.Entry<StatusBarNotification>,PendingIntent> action){
        if(closed||entry==null)return false;
        try{
            String state=entry.paused?"已暂停":entry.indeterminate?"传输中":entry.percent+"%";
            String original=DuoCompactText.fileName(entry.source.getNotification());
            IslandContentPresentation display=IslandContentPresentation.source(context,entry.source,app,"downloads",
                    original,"","",entry.indeterminate?"":entry.percent+"%",state);
            create(true);compactText.bind(display.compact,display.compact.equals(original)?state:"");
            Drawable selectedIcon=IslandNotificationArtwork.resolve(context,entry.source,"downloads",false,icon);
            image(compact,"mDisplayIcon",selectedIcon);mini.setImageDrawable(selectedIcon);download.bind(entry,icon,app,action);
            gestureSource(entry.source,"downloads");publish();return true;
        }catch(Exception failure){failed(failure);return false;}
    }
    boolean showNotice(StatusBarNotification source,Drawable icon,String app,BiConsumer<StatusBarNotification,PendingIntent> action){
        if(closed||source==null)return false;
        try{
            String original=DuoCompactText.messageSummary(source.getNotification(),app);
            IslandContentPresentation display=IslandContentPresentation.source(context,source,app,"notifications",original,"","","","");
            create(true);compactText.bind(display.compact,IslandContentPresentation.compactMetric(original,display.compact,IslandNotificationText.progress(source.getNotification())));
            Drawable selectedIcon=IslandNotificationArtwork.resolve(context,source,"notifications",false,icon);image(compact,"mDisplayIcon",selectedIcon);mini.setImageDrawable(selectedIcon);
            download.bindNotice(source,icon,app,action);gestureSource(source,"notifications");publish();
            Object revision=gestureRevision;
            noticeLabelEvidence(source,field(compact,"mDisplayText"),"supplemental",
                    ()->!closed && (!fullscreen || published) && revision==gestureRevision);
            return true;
        }catch(Exception failure){failed(failure);return false;}
    }
    static void noticeLabelEvidence(StatusBarNotification source,Object value,String route,java.util.function.BooleanSupplier current){
        if(!(value instanceof TextView))return;
        TextView label=(TextView)value;
        String pkg=source.getPackageName();
        boolean payload=IslandNotificationText.read(pkg,source.getNotification()).hasContent()
                || !DuoCompactText.messageBody(source.getNotification()).isBlank();
        label.postOnAnimation(()->{
            if(!current.getAsBoolean())return;
            String detail="route="+route+";package="+pkg+";sourceText="+payload+";labelText="+(label.length()>0)
                    +";shown="+label.isShown()+";width="+label.getWidth()+";height="+label.getHeight()
                    +";alpha="+label.getAlpha()+";argb="+Integer.toHexString(label.getCurrentTextColor());
            FeatureRuntimeLog.state("ISLAND_NOTICE_LABEL",detail,detail);
        });
    }
    private void publish()throws Exception{
        if(compactWidth!=null&&compactText!=null)try{compactWidth.apply(compactText.naturalWidth(),published&&selected());}
        catch(Exception missing){FeatureRuntimeLog.state("ISLAND_COMPACT_WIDTH","native",missing.getClass().getSimpleName());compactWidth=null;}
        int available=content.getWidth()>0?Math.min(content.getWidth(),panelWidth):panelWidth;
        content.measure(View.MeasureSpec.makeMeasureSpec(available,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
        int minimum=download!=null?Math.round(56*context.getResources().getDisplayMetrics().density)
                :context.getResources().getDimensionPixelSize(panelHeightId);
        height=Math.max(minimum,download!=null?download.desiredHeight(available):content.getMeasuredHeight());
        height=Math.min(height,context.getResources().getDisplayMetrics().heightPixels/2);
        content.setLayoutParams(new FrameLayout.LayoutParams(-1,height));
        panel.setLayoutParams(new FrameLayout.LayoutParams(-1,height));
        if(fullscreen){
            // The native manager removes unregistered views during consistency checks.
            if(!published){
                if(heartbeat!=null)call(manager,"markIslandOnTime",id);
                registry.put(id,island);
                if(heartbeat!=null)call(manager,"reportIslandStatus",island,1);
                add.invoke(manager,island,true);published=true;
                if(heartbeat!=null)call(manager,"setIslandShowing",id,true);
            }
            if(registry.get(id)!=island){hide();return;}
            panelHeight.invoke(manager,panel);
        }else{
            if(waitingFrames==0)mountOrdinary();
            if(expanded()&&!Boolean.TRUE.equals(field(manager,"mAnimProcessing"))){
                View container=(View)field(manager,"mDynamicIslandContainer");
                ViewGroup.LayoutParams params=container.getLayoutParams();
                if(params!=null&&params.height!=height){params.height=height;container.setLayoutParams(params);call(manager,"updateDynamicWindowHeightParams",true);}
            }
        }
        MAIN.removeCallbacks(pulse);
        if(fullscreen&&heartbeat!=null){heartbeat.invoke(manager,id);MAIN.postDelayed(pulse,2000);}
    }
    private boolean retiringSameCard(){
        for(DuoNotificationCards host:hosts){
            if(host.manager!=manager||!host.id.equals(id))continue;
            for(Map.Entry<View,Retired> retired:host.retiring.entrySet()){
                View old=retired.getKey(),oldPanel=retired.getValue().panel;
                if(old==host.pendingAdd||old.getParent()!=null||oldPanel!=null&&oldPanel.getParent()!=null)return true;
            }
        }
        return false;
    }
    private void mountOrdinary()throws Exception{
        if(closed||island==null||island==pendingAdd||island.getParent()!=null)return;
        // A replacement has a different View but the same scene ID. Wait only for that ID.
        if(retiringSameCard()){
            if(++waitingFrames<=250){MAIN.postDelayed(retryAdd,16);return;}
            throw new IllegalStateException("previous_card_still_attached");
        }
        waitingFrames=0;
        View target=island;
        pendingAdd=target;
        try{add.invoke(manager,target);}
        catch(Exception failure){pendingAdd=null;throw failure;}
        if(target.getParent()!=null){pendingAdd=null;return;}
        // addPermanentIslandInner posts the actual insertion. A removal before insertion
        // is ignored by the OEM membership check, so retire it after the queued work.
        MAIN.post(()->{
            if(pendingAdd!=target)return;
            pendingAdd=null;
            if(target==island)return;
            try{if(target.getParent()!=null)remove.invoke(manager,target);}
            catch(Exception failure){FeatureSettings.diagnostic(context,"ls_augment_duo_notification_cards","late_remove_failed:"+failure.getClass().getSimpleName());}
            reap();
        });
    }
    private void retryAdd(){
        try{mountOrdinary();}catch(Exception failure){failed(failure);}
    }
    private void pulse(){
        if(closed||!published||registry.get(id)!=island)return;
        try{heartbeat.invoke(manager,id);MAIN.postDelayed(pulse,2000);}
        catch(Exception failure){failed(failure);}
    }
    private void failed(Exception failure){hide();FeatureSettings.diagnostic(context,"ls_augment_duo_notification_cards","unavailable:"+failure.getClass().getSimpleName()+":"+failure.getMessage());}
    static boolean expandOrdinarySelection(Object manager){
        DuoNotificationCards cards=forManager(manager);
        if(cards==null || cards.fullscreen)return false;
        cards.expand();return true;
    }
    boolean selected(){try{return island!=null&&call(manager,"getPermanentIsland")==island;}catch(Exception missing){return false;}}
    boolean visible(){return island!=null&&(island.isShown()||expanded());}
    boolean confirmedFrame(Object revision,Runnable drawn){
        // Fullscreen expansion may temporarily remove the compact child. mTempIsland
        // still binds the visible panel to this exact source while getPermanentIsland is null.
        boolean showingPanel=expanded();
        return !closed&&(showingPanel||selected())&&frames.confirm(showingPanel?panel:island,revision,drawn);
    }
    boolean readyForFirstExpansion(){
        return visible()&&selected()&&!Boolean.TRUE.equals(field(manager,"mAnimProcessing"))
                &&!Boolean.TRUE.equals(field(manager,"mPriorityProcessing"))&&!Boolean.TRUE.equals(field(manager,"mDynamicPanelClosing"));
    }
    boolean expanded(){return island!=null&&Boolean.TRUE.equals(field(manager,"mDynamicPanelShowing"))
            &&(fullscreen?field(manager,"mTempIsland")==island:selected());}
    void expand(){try{if(selected()){
        // Fullscreen onClick owns the mutating native click throttle. Calling it here
        // first consumes the timestamp and makes the real onClick reject our request.
        if(!fullscreen&&Boolean.TRUE.equals(call(manager,"forceNotClick")))return;
        if(!prepareExpansion())return;
        call(manager,fullscreen?"onClick":"showPermanentPanelIsland");
    }}catch(Exception failure){failed(failure);}}
    private void bindInteraction(){
        IslandPanelInteraction.bind(this,manager,island,panel,true,()->{if(panelChanged!=null)panelChanged.run();},()->gesture);
    }
    private void gestureSource(StatusBarNotification source,String scene){
        gestureRevision=IslandGestureActions.stamp(source);
        if(source==null){gesture=null;return;}
        Object expected=gestureRevision;
        View expectedIsland=island;
        gesture=new IslandGestureActions.Target(this,context,source,scene,()->!closed&&island==expectedIsland
                &&java.util.Objects.equals(gestureRevision,expected)&&statusBar.isShown()&&(!fullscreen||registry.get(id)==expectedIsland)
                &&context.getResources().getConfiguration().orientation!=android.content.res.Configuration.ORIENTATION_LANDSCAPE
                &&Boolean.TRUE.equals(field(manager,"mInteractive"))&&Boolean.FALSE.equals(field(manager,"mOnKeyguard"))
                &&!Boolean.TRUE.equals(field(manager,"mAODVisibility"))&&!Boolean.TRUE.equals(field(manager,"mQsPanelExpanded"))
                &&!Boolean.TRUE.equals(field(manager,"mControlPanelExpanded")),()->{hide();if(panelChanged!=null)panelChanged.run();});
    }
    private boolean prepareExpansion(){
        bindInteraction();
        if(fullscreen)return true;
        for(String name:new String[]{"mAnimProcessing","mPriorityProcessing","mDynamicPanelShowing","mDynamicPanelClosing"})
            if(Boolean.TRUE.equals(field(manager,name)))return true;
        OrdinaryClose state=ordinaryCards.get(island);
        return IslandPanelGuard.prepare(manager,island,()->{if(state!=null)state.closing=false;});
    }
    void dismiss(){
        if(!expanded())return;
        OrdinaryClose state = ordinaryCards.get(island);
        if (state != null && (state.closing || Boolean.TRUE.equals(field(manager,"mDynamicPanelClosing")))) return;
        try{if(fullscreen)call(manager,"hidePanelIsland",false);
            else {
                if (state != null) state.closing = true;
                call(field(manager,"mDynamicAnimation"),"startPermanentPanelCloseAnimation",island,false,false);
            }}
        catch(Exception failure){
            if (state != null) state.closing = false;
            FeatureSettings.diagnostic(context,"ls_augment_duo_notification_cards","collapse_failed:"+failure.getClass().getSimpleName());}
    }
    void abortPresentation(){
        // These are Duo-owned content views. Native exit animation may still run on the outer
        // card, so make its content invisible before restoring a native heads-up.
        for(View view:new View[]{compact,content,mini})if(view!=null)view.setVisibility(View.INVISIBLE);
        if(island!=null)island.setAlpha(0f);if(panel!=null)panel.setAlpha(0f);
        hide();
    }
    void hide(){
        IslandGestureActions.release(this);gesture=null;gestureRevision=null;
        frames.clear();
        IslandPanelInteraction.release(this);
        MAIN.removeCallbacks(pulse);
        MAIN.removeCallbacks(retryAdd);waitingFrames=0;
        View old=island;
        IslandPanelGuard.withdrawing(manager,old);
        OrdinaryClose state = ordinaryCards.get(old);
        if (state != null) state.withdrawing = true;
        if(old!=null)try{if(fullscreen){if(registry.get(id)==old)remove.invoke(manager,id);}
            else if(old==pendingAdd){old.setAlpha(0f);}
            else if (state == null || !expanded() || (!state.closing && !Boolean.TRUE.equals(field(manager,"mDynamicPanelClosing"))))
                remove.invoke(manager,old);}
        catch(Exception failure){FeatureSettings.diagnostic(context,"ls_augment_duo_notification_cards","remove_failed:"+failure.getClass().getSimpleName());}
        if(old!=null){retiring.put(old,new Retired(panel,download,height));retireDeadline=System.nanoTime()+4_000_000_000L;}
        island=null;panel=null;compact=null;compactText=null;content=null;download=null;mini=null;published=false;
        reap();
    }
    private void reap(){
        MAIN.removeCallbacks(reap);
        for(View view:new ArrayList<>(retiring.keySet())){
            Retired old=retiring.get(view);
            if(view!=pendingAdd&&view.getParent()==null&&(old.panel==null||old.panel.getParent()==null)){
                if(old.content!=null)old.content.clear();retiring.remove(view);
            }
        }
        // Native removal can finish asynchronously. Keep visibility adapters alive through its callback.
        if(!retiring.isEmpty()&&System.nanoTime()<retireDeadline)MAIN.postDelayed(reap,500);
        else if(!retiring.isEmpty()){
            for(Retired old:retiring.values())if(old.content!=null)old.content.clear();
            retiring.clear();FeatureSettings.diagnostic(context,"ls_augment_duo_notification_cards","native_removal_timeout");
            if(closed)hosts.remove(this);
        }
        else if(closed)hosts.remove(this);
    }
    void close(){closed=true;hide();if(retiring.isEmpty())hosts.remove(this);}
    private void text(Object owner,String name,String value){Object view=field(owner,name);if(view instanceof TextView)((TextView)view).setText(value);}
    private static void bindDirection(ImageView slot, Drawable direction) {
        slot.setForceDarkAllowed(false);
        slot.setImageTintList(null);
        slot.clearColorFilter();
        slot.setImageAlpha(255);
        slot.setImageDrawable(direction);
    }
    private void image(Object owner,String name,Drawable value){Object view=field(owner,name);if(view instanceof ImageView)((ImageView)view).setImageDrawable(value);}
    private View inflate(String name){return LayoutInflater.from(context).inflate(resource("layout",name),null);}
    // Runtime SystemUI resources, not resources in the module APK.
    //noinspection DiscouragedApi
    private int resource(String type,String name){int id=context.getResources().getIdentifier(name,type,"com.android.systemui");
        if(id==0)throw new IllegalStateException("missing_"+type+":"+name);return id;}
}
