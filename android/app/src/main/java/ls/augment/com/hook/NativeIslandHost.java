package ls.augment.com.hook;

import android.content.Context;
import android.graphics.Outline;
import android.graphics.drawable.Drawable;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.TextView;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import ls.augment.com.IslandActivityPolicy;
import ls.augment.com.SystemUiOptions;
import static ls.augment.com.hook.SystemUiAdapter.*;

/** Adapts the ROM's live_island window, scene views and animations. No overlay fallback. */
final class NativeIslandHost {
    private static final String N="com.zte.feature.dynamicisland.";
    private static final String P=SystemUiOptions.PREFIX+"island_";
    private static final Handler MAIN=new Handler(Looper.getMainLooper());

    // The active window owns the host until release/native-owner replacement; release removes callbacks and retires ownership.
    //noinspection StaticFieldLeak
    private static NativeIslandHost active;
    private static Object initializedManager;
    private static Object failedDuoInitialization;
    private static boolean initializedByDuo;
    private static boolean panelCloseAdapterInstalled,panelTransitionsInstalled;
    private static boolean legacyCardHooksInstalled;
    private static boolean nativeSelected,baselineKnown,baselineFeature;
    private static Object nativeFeature;

    // The active window owns the host until release/native-owner replacement; release removes callbacks and retires ownership.
    //noinspection StaticFieldLeak
    private static NativeIslandHost nativeOwner;
    private static ClassLoader loader;
    private static java.lang.ref.WeakReference<View> keyguardView=new java.lang.ref.WeakReference<>(null);
    private final View phone;
    private final Context context;
    private final Runnable click,longClick;
    private Runnable panelChanged;
    private final java.util.function.Consumer<Runnable> action;
    private final Map<Integer,String> dimensions=new HashMap<>();
    private final Map<View,Drawable> backgrounds=new HashMap<>();
    private final IslandPanelTransition panelTransition=new IslandPanelTransition();
    private final IslandWindowMotion windowMotion=new IslandWindowMotion();
    private final IslandFrameProof frames=new IslandFrameProof();
    private String motionDiagnostic="";
    private Object feature,manager,permanent,disposable;
    private View root,container,current,music,notice,charge,chargingView,noticePanel,chargePanel;
    private View download,downloadPanel;
    private DuoDownloadPanel downloadContent,noticeContent;
    private final IslandMediaLyrics lyrics=new IslandMediaLyrics();
    private final IslandLegacyMediaProgress legacyProgress=new IslandLegacyMediaProgress();
    private DuoCompactText downloadLabel;
    private boolean acquired,originalFeature,originalEnabled,flagsOverridden;
    private int width,height,offsetX,offsetY;
    private int nativeX,nativeY,nativeWidth,nativeHeight;
    private int nativeContainerWidth,nativeContainerHeight;
    private long statusBarFadeUntil;
    private String lastDiagnostic="";
    private NativeIslandScenes nativeScenes;
    private NativeIslandFullscreen nativeFullscreen;
    private MagicIslandScenes magicScenes;
    private IslandNativeSurface nativeSurface;
    private IslandAppearanceHost appearanceHost;
    private NativeIslandMusicRecovery musicRecovery;
    private DuoNotificationCards notificationCards;
    private IslandLiveScenes liveScenes;
    private DuoIslandCompatibility duoCompatibility;
    private DuoIslandLegacyCards legacyCards;
    private IslandGestureActions.Target gesture;
    private Object gestureRevision;
    private boolean nativeRequested;
    private Runnable retryCards;
    private View waitingNativeRoot;
    private View.OnAttachStateChangeListener nativeAttach;
    private final Runnable nativeAttachTimeout=()->{
        if(waitingNativeRoot!=null&&!waitingNativeRoot.isAttachedToWindow()){
            cancelNativeWait();report("native_selection_unavailable:native_window_attach_timeout");
            cardsUnavailable("native_window_attach_timeout");
        }
    };
    private final Runnable publish=this::publishCurrent;
    private final Runnable observe=this::observeState;
    private void observeState(){
        if(!acquired)return;
        String state="root="+describe(root)+";container="+describe(container)+";current="+describe(current)
                +";interactive="+field(permanent,"mInteractive")+";aod="+field(permanent,"mAODVisibility")
                +";keyguard="+field(permanent,"mOnKeyguard")+";enabled="+field(permanent,"mIsDynamicIslandEnable")
                +";animation="+field(permanent,"mAnimProcessing")+";panel="+expanded();
        FeatureSettings.diagnostic(context,"ls_augment_native_island_views",state);
    }

    static int install(AugmentModule module,ClassLoader classLoader){
        loader=classLoader;
        IslandPanelInteraction.install(module);
        int count=hookNamed(module,loader,"native_island",N+"DynamicIslandManager","initDynamicIsland",0,(o,a,r)->
                initializedManager==o&&field(field(o,"mPermanentIslandManager"),"mDynamicIslandRoot")!=null?null:PASS,null);
        count+=hookNamed(module,loader,"native_island",N+"DynamicIslandFeature","onKeyguardStatusBarInflate",1,null,(o,a,r)->{
            if(a[0] instanceof View){keyguardView=new java.lang.ref.WeakReference<>((View)a[0]);
                if(active!=null)call(active.manager,"initKeyguardSystemIconContainer",a[0]);
                else if(nativeSelected&&initializedManager!=null)call(initializedManager,"initKeyguardSystemIconContainer",a[0]);}return PASS;
        });
        count+=hookNamed(module,loader,"native_island",N+"PermanentIslandManager","updateKeyguardBarWidth",1,(o,a,r)->
                field(o,"mKeyguardStatus")==null?null:PASS,null);
        count+=hookNamed(module,loader,"native_island",N+"PermanentIslandManager","onRotationStateChangedInner",1,(o,a,r)->{
            // This ROM's ordinary layout has no StickyAnimationView, but its
            // rotation runnable dereferences that full-screen-only view.
            if(o==field(initializedManager,"mPermanentIslandManager")&&field(o,"mStickyAnimationView")==null){
                set(o,"mCurRotation",a[0]);MAIN.post(()->rotateOrdinary(o,(Integer)a[0]));return null;
            }return PASS;
        },null);
        count+=hookNamed(module,loader,"native_island",N+"PermanentIslandManager","isOrientationLandscape",0,(o,a,r)->{
            NativeIslandHost h=active;return h!=null&&h.ownsSelected(o)?false:PASS;
        },null);
        count+=hookNamed(module,loader,"native_island",N+"islands.MediaIsland","getPanelIsland",0,(o,a,r)->{
            NativeIslandHost h=active;return h!=null&&o==h.music?field(o,"mMediaPanelIsland"):PASS;
        },null);
        int legacyPanel=hookNamed(module,loader,"native_island",N+"DynamicPermanentIsland","getPanelIsland",0,(o,a,r)->{
            NativeIslandHost h=active;
            return h!=null&&h.legacyCards!=null&&h.legacyCards.owns(o)?o==h.notice?h.noticePanel:o==h.charge?h.chargePanel:o==h.download?h.downloadPanel:PASS:PASS;
        },null);
        int legacyVisibility=hookNamed(module,loader,"native_island",N+"DynamicPermanentIsland","updateViewVisibility",2,(o,a,r)->{
            NativeIslandHost h=active;
            if(h!=null&&h.legacyCards!=null&&h.legacyCards.owns(o)){
                h.legacyCards.visibility(o,(Boolean)a[0],(Boolean)a[1]);return null;
            }return PASS;
        },null);
        int panelVisibility=hookNamed(module,loader,"native_island",N+"DynamicPermanentIsland","updatePanelVisibility",3,(o,a,r)->{
            NativeIslandHost h=active;
            if(h!=null&&(o==h.notice||o==h.charge||o==h.download)){
                boolean show=(Boolean)a[0];View panel=o==h.notice?h.noticePanel:o==h.charge?h.chargePanel:h.downloadPanel;
                try{
                    invokeStatic(N+"DynamicIslandAnimation","startPanelAlphaAnimation",new Class<?>[]{View.class,boolean.class,boolean.class},(View)o,!show,false);
                    invokeStatic(N+"DynamicIslandAnimation","startPanelAlphaAnimation",new Class<?>[]{View.class,boolean.class,boolean.class},panel,show,true);
                }catch(Exception e){h.report("panel_animation_failed:"+cause(e));}
                return null;
            }return PASS;
        },null);
        legacyCardHooksInstalled=legacyPanel>0&&legacyVisibility>0&&panelVisibility>0;
        count+=legacyPanel+legacyVisibility+panelVisibility;
        count+=installPanelStatusBar(module,loader);
        count+=hookNamed(module,loader,"native_island",N+"PermanentIslandManager","onPermanentIslandPanelCloseAnimationStart",0,(o,a,r)->{
            View closingBar=DuoNotificationCards.closingStatusBar(o);
            if(closingBar!=null&&!IslandPanelGuard.restoresStatusBar(o,call(o,"getPermanentIsland"))){
                NativeIslandHost owner=nativeOwner;
                if(owner!=null&&owner.phone==closingBar)owner.statusBarFadeUntil=android.os.SystemClock.uptimeMillis()+600;
                invokeStatic(N+"DynamicIslandAnimation","startStatusBarAnimation",new Class<?>[]{View.class,boolean.class},closingBar,true);
            }
            NativeIslandHost h=active;if(h!=null&&o==h.permanent){
                h.restoreBackgrounds();h.statusBarFadeUntil=android.os.SystemClock.uptimeMillis()+600;
                if(h.ownsSelected(o)&&NativeIslandPanelCompat.ordinary(o)&&!IslandPanelGuard.restoresStatusBar(o,call(o,"getPermanentIsland")))
                    invokeStatic(N+"DynamicIslandAnimation","startStatusBarAnimation",new Class<?>[]{View.class,boolean.class},h.phone,true);
            }return PASS;
        },(o,a,r)->{IslandPanelGuard.closeStarted(o);return PASS;});
        int closeAdapter=hookNamed(module,loader,"native_island_panel",N+"PermanentIslandManager","onPermanentIslandPanelCloseAnimationEnd",3,(o,a,r)->{
            NativeIslandHost h=active;
            if(a[1] instanceof Boolean&&a[2] instanceof Boolean&&IslandPanelGuard.owns(o,a[0])
                    &&IslandPanelGuard.close(o,a[0],(Boolean)a[1],(Boolean)a[2],"manager_hook"))return null;
            if(h!=null&&o==h.permanent&&h.ownsView(a[0])&&a[1] instanceof Boolean&&a[2] instanceof Boolean
                    &&NativeIslandPanelCompat.closeEnd(o,a[0],(Boolean)a[1],(Boolean)a[2],h::reportPanel)){
                MAIN.post(h::applyAppearance);MAIN.post(h.observe);return null;
            }
            IslandPanelGuard.event("ISLAND_PANEL_BRANCH","manager_hook:native_fallback;active="+(h!=null)
                    +";managerMatch="+(h!=null&&o==h.permanent)+";viewMatch="+(h!=null&&h.ownsView(a[0])),o,a[0]);
            return PASS;
        },null);
        panelCloseAdapterInstalled=closeAdapter>0;count+=closeAdapter;
        int closeGuard=hookNamed(module,loader,"native_island_panel",N+"DynamicIslandAnimation","startPermanentPanelCloseAnimation",3,(o,a,r)->{
            NativeIslandHost h=active;
            if(h!=null&&o==field(h.permanent,"mDynamicAnimation")&&h.ownsView(a[0])
                    &&!h.panelTransition.prepareClose(a[0]))return null;
            return PASS;
        },null);
        count+=closeGuard;panelTransitionsInstalled=closeGuard>0;
        // OEM listeners may have compiled calls to the old manager method. The callback
        // bridge installed before expansion also protects that path without replacing animations.
        for(String method:new String[]{"createPermanentPanelOpenAnimation","createPermanentPanelCloseAnimation"}){
            boolean closing=method.equals("createPermanentPanelCloseAnimation");
            int tracked=hookNamed(module,loader,"native_island_panel",N+"PermanentIslandAnimation",method,-1,null,(o,a,r)->{
                NativeIslandHost h=active;
                if(h!=null&&a.length>0&&h.ownsView(a[0])&&r instanceof android.animation.Animator){
                    IslandPanelGuard.event("ISLAND_PANEL_ANIMATION",closing?"close_created":"open_created",h.permanent,a[0]);
                    h.panelTransition.track(a[0],(android.animation.Animator)r,closing);
                }
                return PASS;
            });
            count+=tracked;panelTransitionsInstalled&=tracked>0;
        }
        count+=hookNamed(module,loader,"native_island",N+"DynamicIslandAnimation","createPanelViewShapeAnimation",2,(o,a,r)->{
            NativeIslandHost h=active;
            if(h!=null&&a[0]==field(h.music,"mDisplayImage")){
                // The stock animation accepts only RoundedBitmapDrawable. Keep its
                // position/size animation for all app artwork; our outline owns shape.
                android.animation.ValueAnimator shape=android.animation.ValueAnimator.ofFloat(0f,1f);
                shape.setDuration(350);return shape;
            }return PASS;
        },null);
        for(String method:new String[]{"onPermanentIslandPanelCloseAnimationEnd","onPermanentIslandPanelOpenAnimationEnd","onPermanentIslandAnimationEnd"})
            count+=hookNamed(module,loader,"native_island",N+"PermanentIslandManager",method,-1,null,(o,a,r)->{
                NativeIslandHost h=active;if(h!=null&&o==h.permanent){MAIN.post(h::applyAppearance);MAIN.post(h.observe);}return PASS;
            });
        count+=hookNamed(module,loader,"native_island","com.zte.utils.ResourceUtil","getDimensionPixelSizeInDefaultDpi",1,
                (o,a,r)->active==null?PASS:active.dimension((Integer)a[0]),
                (o,a,r)->active==null?NativeIslandScenes.ordinaryDimension((Integer)a[0],r):PASS);
        count+=hookNamed(module,loader,"native_island","android.view.WindowManagerImpl","updateViewLayout",2,(o,a,r)->{
            NativeIslandHost h=active;
            if(h!=null&&a[0]==h.root&&a[1] instanceof WindowManager.LayoutParams)h.window((WindowManager.LayoutParams)a[1]);
            if(a[0] instanceof View&&a[1] instanceof WindowManager.LayoutParams)
                NativeIslandScenes.adjustWindow((View)a[0],(WindowManager.LayoutParams)a[1]);
            return PASS;
        },null);
        for(String method:new String[]{"onClick","onLongClick"}){
            final boolean longPress=method.equals("onLongClick");
            count+=hookNamed(module,loader,"native_island",N+"PermanentIslandManager",method,0,(o,a,r)->{
                NativeIslandHost h=active;
                if(h!=null&&h.ownsSelected(o)){(longPress?h.longClick:h.click).run();return null;}return PASS;
            },null);
        }
        // Native observers stay registered once initialized. Gate their entry points
        // after release, and let Duo's policy own music/charging while enabled.
        count+=hookNamed(module,loader,"native_island",N+"PermanentIslandManager","addPermanentIslandInner",1,(o,a,r)->{
            if(NativeIslandScenes.blocked(a[0]))return null;
            if(dormantAfterRelease()&&o==field(initializedManager,"mPermanentIslandManager"))return null;
            NativeIslandHost h=active;
            if(h!=null&&o==h.permanent&&h.dormantNativeScene(o,a[0],true))return null;
            if(h!=null&&o==h.permanent&&a[0]==field(o,"mMediaIsland"))return null;
            return PASS;
        },null);
        count+=hookNamed(module,loader,"native_island",N+"DisposableIslandManager","updateDynamicIslandVisibility",1,(o,a,r)->{
            if(NativeIslandScenes.blocked(a[0]))return null;
            if(dormantAfterRelease()&&o==field(initializedManager,"mDisposableIslandManager"))return null;
            NativeIslandHost h=active;
            if(h!=null&&o==h.disposable&&h.dormantNativeScene(o,a[0],false))return null;
            if(h!=null&&o==h.disposable&&a[0]==field(o,"mChargingIsland"))return null;
            return PASS;
        },null);
        count+=hookNamed(module,loader,"native_island",N+"PermanentIslandManager","onDynamicIslandSettingsChanged",1,null,(o,a,r)->{
            NativeIslandHost h=active;if(h!=null&&o==h.permanent){h.originalEnabled=(Boolean)a[0];set(o,"mIsDynamicIslandEnable",true);}return PASS;
        });
        return count+NativeIslandScenes.install(module,loader)+DuoNotificationCards.install(module,loader)+IslandNativeSurface.install(module,loader)+IslandAppearanceHost.install(module,loader)
                +NativeIslandMediaAdmission.install(module,loader)+NativeIslandCharging.install(module,loader)+IslandFaceFeedback.install(module,loader);
    }

    private boolean dormantNativeScene(Object owner,Object island,boolean persistent){
        if(originalFeature||!(island instanceof View))return false;
        // A fallback host cannot complete OEM scenes. Do not accidentally wake their
        // second renderer while the original capsule still owns them. Duo's own
        // separately inflated activities continue through the same native host.
        String[] names=persistent?new String[]{"mRecordIsland","mFlashlightIsland","mCallIsland","mMediaIsland",
                "mCountDownIsland","mFaceDetectIsland","mMeetingIsland","mAIIsland","mAIMemIsland"}
                :new String[]{"mChargingIsland","mLowPowerIsland","mBluetoothIsland","mHeadsetIsland"};
        for(String name:names)if(field(owner,name)==island)return true;
        return false;
    }

    private static boolean dormantAfterRelease(){
        return initializedByDuo && !nativeSelected && active==null && Boolean.FALSE.equals(field(nativeFeature,"mEnabled"));
    }
    private static void rotateOrdinary(Object owner,int rotation){
        NativeIslandHost h=active;boolean ours=h!=null&&h.ownsSelected(owner);
        if(ours)h.dismiss();
        Object children=field(owner,"mDynamicPermanentContainer");
        boolean show=children instanceof ViewGroup&&((ViewGroup)children).getChildCount()>0
                &&!Boolean.TRUE.equals(field(owner,"mOnKeyguard"))
                &&!Boolean.TRUE.equals(field(owner,"mQsPanelExpanded"))
                &&!Boolean.TRUE.equals(field(owner,"mControlPanelExpanded"))
                &&(ours||rotation==0||rotation==2)&&!dormantAfterRelease();
        for(String key:new String[]{"mDynamicIslandRoot","mDynamicIslandContainer","mDynamicPanelContainer"}){
            Object view=field(owner,key);if(view instanceof View)((View)view).setVisibility(show?View.VISIBLE:View.INVISIBLE);
        }
        try{call(owner,"updateWindowFlags",show);}catch(Exception ignored){}
        if(ours){h.geometry();h.applyAppearance();MAIN.postDelayed(h::applyAppearance,600);MAIN.postDelayed(h.observe,700);}
    }


    // Names belong to runtime OEM/module packages, not this APK's compile-time resources; preserve missing-resource fallback.
    //noinspection DiscouragedApi
    NativeIslandHost(View phone,Runnable click,Runnable longClick,java.util.function.Consumer<Runnable> action){
        this.phone=phone;context=phone.getContext();this.click=click;this.longClick=longClick;this.action=action;
        for(String name:new String[]{"dynamic_island_permanent_width","dynamic_island_layout_permanent_change_width",
                "dynamic_island_min_width","dynamic_island_layout_height","dynamic_island_layout_container_height",
                "dynamic_island_layout_container_height_status_bar","dynamic_island_app_island_text_width_long"}){
            int id=context.getResources().getIdentifier(name,"dimen","com.android.systemui");if(id!=0)dimensions.put(id,name);
        }
    }
    private Object dimension(int id){
        if(!acquired||current==null||!ownsSelected(permanent))return PASS;
        String name=dimensions.get(id);if(name==null||width<=0||height<=0)return PASS;
        if(name.endsWith("text_width_long"))return Math.max(dp(24),width-dp(56));
        return name.contains("height")?height:width;
    }
    private static Object invokeStatic(String type,String name,Class<?>[] types,Object... args)throws Exception{
        Method method=Class.forName(type,true,loader).getDeclaredMethod(name,types);method.setAccessible(true);return method.invoke(null,args);
    }
    boolean acquire(){
        if(acquired)return true;
        // The attachment callback already owns the next presentation on this window.
        if(waitingNativeRoot!=null||active!=null&&active!=this)return false;
        try{
            feature=invokeStatic("com.zte.base.Feature","get",new Class<?>[]{String.class},"DYNAMIC_ISLAND");
            manager=field(feature,"mDynamicIslandManager");
            permanent=field(manager,"mPermanentIslandManager");disposable=field(manager,"mDisposableIslandManager");
            if(manager==null||permanent==null||disposable==null)throw new IllegalStateException("native_manager_missing");
            if(failedDuoInitialization==manager)throw new IllegalStateException("duo_initialization_failed_restart_required");
            Context nativeContext=(Context)field(manager,"mContext");
            duoCompatibility=DuoIslandCompatibility.resolve(loader,manager,permanent,nativeContext);
            if(duoCompatibility.legacyCards&&!legacyCardHooksInstalled)throw new IllegalStateException("duo_legacy_card_hooks_missing");
            if(duoCompatibility.legacyCards&&legacyCards==null)legacyCards=new DuoIslandLegacyCards(nativeContext,duoCompatibility);
            originalFeature=Boolean.TRUE.equals(call(feature,"enabled"));
            rememberBaseline(feature,originalFeature);
            android.util.Log.i("DuoNativeIsland","mode=duo;host="+duoCompatibility.route+";feature="+originalFeature+",root="+(field(permanent,"mDynamicIslandRoot")!=null));
            geometry();active=this;
            if(field(permanent,"mDynamicIslandRoot")==null){
                // Remember before invoking: a partially initialized engine must never
                // be initialized a second time and register duplicate windows/listeners.
                if(initializedManager==manager)throw new IllegalStateException("native_initialization_incomplete");
                initializedManager=manager;initializedByDuo=!originalFeature;
                try{call(manager,"initDynamicIsland");duoCompatibility.registerConfiguration(manager);}
                catch(Exception failure){failedDuoInitialization=manager;throw failure;}
            }
            root=(View)field(permanent,"mDynamicIslandRoot");container=(View)field(permanent,"mDynamicIslandContainer");
            if(root==null||container==null||!root.isAttachedToWindow())throw new IllegalStateException("native_window_missing");
            WindowManager.LayoutParams nativeParams=(WindowManager.LayoutParams)field(permanent,"mParams");
            nativeX=nativeParams.x;nativeY=nativeParams.y;nativeWidth=nativeParams.width;nativeHeight=nativeParams.height;
            if(container.getLayoutParams()!=null){nativeContainerWidth=container.getLayoutParams().width;nativeContainerHeight=container.getLayoutParams().height;}
            originalEnabled=Boolean.TRUE.equals(field(permanent,"mIsDynamicIslandEnable"));
            call(manager,"initSystemIconContainer",phone);
            View keyguard=keyguardView.get();if(keyguard!=null)call(manager,"initKeyguardSystemIconContainer",keyguard);
            flagsOverridden=true;
            if(!set(feature,"mEnabled",true)||!set(permanent,"mIsDynamicIslandEnable",true))
                throw new IllegalStateException("duo_enable_not_applied");
            android.os.PowerManager power=context.getSystemService(android.os.PowerManager.class);
            android.app.KeyguardManager keyguardManager=context.getSystemService(android.app.KeyguardManager.class);
            call(permanent,"onKeyguardStateChanged",keyguardManager==null||keyguardManager.isKeyguardLocked());
            String wake=power!=null&&power.isInteractive()?NativeIslandWake.synchronize(manager,permanent):"not_interactive";
            acquired=true;report("ready;mode=duo;host="+duoCompatibility.route+";featureBefore="+originalFeature+";bootstrapped="+initializedByDuo+";wake="+wake);
            return true;
        }catch(Exception failure){
            if(active==this)active=null;
            if(flagsOverridden){set(feature,"mEnabled",originalFeature);set(permanent,"mIsDynamicIslandEnable",originalEnabled);flagsOverridden=false;}
            if(initializedByDuo&&!originalFeature&&root!=null)root.setVisibility(View.INVISIBLE);
            android.util.Log.e("DuoNativeIsland","acquire",failure);report("unavailable:"+cause(failure));return false;
        }
    }
    void appearanceChanged(){
        if(appearanceHost!=null)appearanceHost.configure();
        if(nativeSurface!=null)nativeSurface.refresh();
        if(nativeScenes!=null)nativeScenes.configurationChanged();
        if(acquired){geometry();applyAppearance();}
    }
    private static void rememberBaseline(Object feature,boolean enabled){
        if(!baselineKnown || nativeFeature!=feature){baselineKnown=true;baselineFeature=enabled;nativeFeature=feature;}
    }
    /** Own the native engine; the display backend is an implementation detail, never a product selection. */
    void selectNative(boolean selected){
        boolean wasRequested=nativeRequested;
        nativeRequested=selected;
        if(!selected){
            cancelCardRetry();
            if(appearanceHost!=null){appearanceHost.close();appearanceHost=null;}
            if(nativeSurface!=null){nativeSurface.close();nativeSurface=null;}
            if(musicRecovery!=null){musicRecovery.close();musicRecovery=null;}
            if(liveScenes!=null){liveScenes.close();liveScenes=null;}
            if(notificationCards!=null){notificationCards.close();notificationCards=null;}
            if(wasRequested)FeatureSettings.diagnostic(context,ls.augment.com.DuoIslandPolicy.CAPABILITY,"inactive");
            if(wasRequested || (nativeOwner==null&&!FeatureSettings.enabled(context,SystemUiOptions.ISLAND)))NativeIslandSettingsHook.synchronize(context,false);
            if(magicScenes!=null){magicScenes.close();magicScenes=null;}
            cancelNativeWait();
            if(nativeFullscreen!=null){try{
                nativeFullscreen.apply(NativeIslandSettingsHook.nativeEnabled(context,nativeFullscreen.original));
            }catch(Exception e){report("native_fullscreen_exit_failed:"+cause(e));}nativeFullscreen=null;}
            if(nativeOwner==this){
                if(nativeScenes!=null){nativeScenes.close();nativeScenes=null;}
                nativeSelected=false;
                nativeOwner=null;
                set(nativeFeature,"mEnabled",baselineFeature);
                Object pm=field(field(nativeFeature,"mDynamicIslandManager"),"mPermanentIslandManager");
                if(pm!=null)try{call(pm,"onDynamicIslandSettingsChanged",NativeIslandSettingsHook.nativeEnabled(context,baselineFeature));}catch(Exception e){report("native_exit_failed:"+cause(e));}
                baselineKnown=false;
            }
            return;
        }
        if(nativeSelected&&nativeOwner==this){
            if(retryCards!=null)retryCards.run();
            if(appearanceHost!=null)appearanceHost.configure();
            if(nativeScenes!=null)nativeScenes.configurationChanged();
            if(magicScenes!=null)magicScenes.refresh();
            if(nativeSurface!=null)nativeSurface.refresh();
            return;
        }
        if(nativeOwner!=null&&nativeOwner!=this)nativeOwner.selectNative(false);
        try{
            Object f=invokeStatic("com.zte.base.Feature","get",new Class<?>[]{String.class},"DYNAMIC_ISLAND");
            Object m=field(f,"mDynamicIslandManager"),pm=field(m,"mPermanentIslandManager");
            if(m==null||pm==null)throw new IllegalStateException("native_manager_missing");
            boolean before=Boolean.TRUE.equals(call(f,"enabled"));rememberBaseline(f,before);
            Class<?> appTools=Class.forName("com.zte.tools.AppTools",true,loader);
            boolean fullscreen=appTools.getField("ZTE_FEATURE_LIVE_ISLAND_FULL_SCREEN").getBoolean(null);
            if(fullscreen&&nativeFullscreen==null)nativeFullscreen=new NativeIslandFullscreen(m,pm);
            if(field(pm,"mDynamicIslandRoot")==null){
                if(initializedManager==m)throw new IllegalStateException("native_initialization_incomplete");
                initializedManager=m;initializedByDuo=!before;
                call(m,"initDynamicIsland");call(m,"registerConfigChangeListener");
            }
            Object view=field(pm,"mDynamicIslandRoot");
            if(!(view instanceof View))throw new IllegalStateException("native_window_missing");
            if(nativeFullscreen!=null)nativeFullscreen.validateWindow();
            View awaiting=nativeFullscreen!=null?nativeFullscreen.awaitingWindow():!((View)view).isAttachedToWindow()?(View)view:null;
            if(awaiting!=null){
                awaitNativeWindow(awaiting);report("native_pending:window_attach");return;
            }
            cancelNativeWait();
            // Withdraw any compatibility card before the new host starts listening.
            // Once notificationCards exists, hide() targets that host instead.
            if(acquired)release();
            call(m,"initSystemIconContainer",phone);
            View keyguard=keyguardView.get();if(keyguard!=null)call(m,"initKeyguardSystemIconContainer",keyguard);
            if(!set(f,"mEnabled",true)||!Boolean.TRUE.equals(call(f,"enabled")))
                throw new IllegalStateException("native_feature_enable_not_applied");
            nativeSelected=true;nativeOwner=this;
            boolean on=true;
            NativeIslandSettingsHook.synchronize(context,true);
            if(nativeFullscreen!=null)nativeFullscreen.apply(true);
            call(pm,"onDynamicIslandSettingsChanged",on);
            android.app.KeyguardManager guard=context.getSystemService(android.app.KeyguardManager.class);
            call(pm,"onKeyguardStateChanged",guard==null||guard.isKeyguardLocked());
            android.os.PowerManager power=context.getSystemService(android.os.PowerManager.class);
            if(power!=null&&power.isInteractive())NativeIslandWake.synchronize(m,pm);
            if(nativeScenes!=null)nativeScenes.close();
            nativeScenes=null;
            if(on&&!fullscreen){nativeScenes=new NativeIslandScenes(context,loader,m,pm,(View)view,baselineFeature);nativeScenes.start();}
            if(on&&fullscreen&&magicScenes==null){
                try{magicScenes=new MagicIslandScenes(context,pm);magicScenes.start();}
                catch(Exception unavailable){FeatureSettings.diagnostic(context,ls.augment.com.MagicIslandPolicy.CAPABILITY,"unavailable:"+unavailable.getMessage());}
            }
            if(on&&fullscreen&&musicRecovery==null)try{
                musicRecovery=new NativeIslandMusicRecovery(context,m,pm);musicRecovery.start();
            }catch(Exception missing){FeatureRuntimeLog.state("ISLAND_MUSIC_RECOVERY","unavailable","unavailable:"+cause(missing));}
            attachCards(m,pm,fullscreen,(View)view);
            if(fullscreen&&nativeSurface==null)try{
                nativeSurface=new IslandNativeSurface(context,pm);nativeSurface.start();
                FeatureSettings.diagnostic(context,"ls_augment_island_surface","ready:"+ls.augment.com.BuildConfig.VERSION_CODE);
            }catch(Exception missing){FeatureSettings.diagnostic(context,"ls_augment_island_surface","unavailable:"+cause(missing));}
            if(fullscreen&&appearanceHost==null)try{appearanceHost=new IslandAppearanceHost(pm,phone);}
            catch(ReflectiveOperationException | RuntimeException missing){FeatureRuntimeLog.state("ISLAND_APPEARANCE","native","host_unavailable:"+cause(missing));}
            report("duo_owner;enabled="+on+";feature="+call(f,"enabled")+";windowAttached=true;duo=true;fullscreen="+fullscreen
                    +";scene_extensions="+(fullscreen?(magicScenes!=null?"fullscreen_native_scenes":"fullscreen_native_only"):"capability_checked"));
        }catch(Exception failure){
            cancelCardRetry();
            NativeIslandSettingsHook.synchronize(context,false);
            if(appearanceHost!=null){appearanceHost.close();appearanceHost=null;}
            if(nativeSurface!=null){nativeSurface.close();nativeSurface=null;}
            if(musicRecovery!=null){musicRecovery.close();musicRecovery=null;}
            if(liveScenes!=null){liveScenes.close();liveScenes=null;}
            if(notificationCards!=null){notificationCards.close();notificationCards=null;}
            cancelNativeWait();
            if(magicScenes!=null){magicScenes.close();magicScenes=null;}
            if(nativeScenes!=null){nativeScenes.close();nativeScenes=null;}
            if(nativeFullscreen!=null){try{nativeFullscreen.restore();}catch(Exception ignored){}nativeFullscreen=null;}
            nativeSelected=false;if(nativeOwner==this)nativeOwner=null;
            if(baselineKnown){
                set(nativeFeature,"mEnabled",baselineFeature);
                Object pm=field(field(nativeFeature,"mDynamicIslandManager"),"mPermanentIslandManager");
                if(pm!=null)try{call(pm,"onDynamicIslandSettingsChanged",NativeIslandSettingsHook.nativeEnabled(context,baselineFeature));}catch(Exception ignored){}
            }
            report("native_selection_unavailable:"+cause(failure));
            cardsUnavailable(cause(failure));
        }
    }
    private void attachCards(Object manager,Object permanent,boolean fullscreen,View root){
        if(liveScenes!=null)return;
        try{
            if(notificationCards==null){
                Context nativeContext=(Context)field(manager,"mContext");
                if(nativeContext==null)throw new IllegalStateException("card_context_not_ready");
                notificationCards=new DuoNotificationCards(nativeContext,loader,permanent,fullscreen,longClick,phone);
                notificationCards.panelChanged=()->{if(panelChanged!=null)panelChanged.run();};
            }
            liveScenes=new IslandLiveScenes(context,loader,permanent,fullscreen,root,phone);
            liveScenes.start();
            cancelCardRetry();
            FeatureSettings.diagnostic(context,ls.augment.com.DuoIslandPolicy.CAPABILITY,"ready:"+ls.augment.com.BuildConfig.VERSION_CODE);
        }catch(Exception|LinkageError missing){
            if(liveScenes!=null){liveScenes.close();liveScenes=null;}
            cardsUnavailable(cause(missing));
            // A window attach can precede the last OEM fields. Try once on the next main
            // loop, then only on configuration changes. Never initialize the native host twice.
            if(retryCards==null){
                retryCards=()->{
                    if(nativeRequested&&nativeOwner==this&&nativeSelected&&root.isAttachedToWindow()
                            &&field(nativeFeature,"mDynamicIslandManager")==manager
                            &&field(manager,"mPermanentIslandManager")==permanent&&field(permanent,"mDynamicIslandRoot")==root)
                        attachCards(manager,permanent,fullscreen,root);
                };
                MAIN.post(retryCards);
            }
        }
    }
    private void cancelCardRetry(){
        if(retryCards!=null){MAIN.removeCallbacks(retryCards);retryCards=null;}
    }
    private void cardsUnavailable(String reason){
        FeatureSettings.diagnostic(context,ls.augment.com.DuoIslandPolicy.CAPABILITY,"unavailable:"+reason);
        IslandLiveScenes.unavailable(context,reason);
        HookTelemetry.event("ISLAND","cards_unavailable");
    }
    private void awaitNativeWindow(View view){
        if(waitingNativeRoot==view)return;
        cancelNativeWait();waitingNativeRoot=view;
        nativeAttach=new View.OnAttachStateChangeListener(){
            @Override public void onViewAttachedToWindow(View attached){
                MAIN.post(()->{if(nativeRequested&&waitingNativeRoot==attached)selectNative(true);});
            }
            @Override public void onViewDetachedFromWindow(View detached){}
        };
        view.addOnAttachStateChangeListener(nativeAttach);
        MAIN.postDelayed(nativeAttachTimeout,3000);
        if(view.isAttachedToWindow())MAIN.post(()->{if(nativeRequested)selectNative(true);});
    }
    private void cancelNativeWait(){
        MAIN.removeCallbacks(nativeAttachTimeout);
        if(waitingNativeRoot!=null&&nativeAttach!=null)waitingNativeRoot.removeOnAttachStateChangeListener(nativeAttach);
        waitingNativeRoot=null;nativeAttach=null;
    }
    void close(){selectNative(false);release();}

    void nativeForegroundChanged(){if(nativeScenes!=null)nativeScenes.foregroundChanged();if(musicRecovery!=null)musicRecovery.request();}
    boolean managesNativeScenes(){return nativeSelected&&nativeOwner==this;}
    private static final String[] ONGOING_CHIPS={"ongoing_call_chip","ongoing_activity_chip_primary","ongoing_activity_chip_secondary"};
    static boolean containsStatusBarTouch(View bar,float screenX,float screenY){
        NativeIslandHost host=nativeOwner!=null?nativeOwner:active;
        View view=host!=null?host.container:null;
        if(nativeOwner!=null){
            Object manager=field(field(nativeFeature,"mDynamicIslandManager"),"mPermanentIslandManager");
            // The compact card can change before UP while its touch container is still visible.
            for(String name:new String[]{"mDynamicPermanentContainer","mDynamicPanelContainer"}){
                Object touch=field(manager,name);
                if(touch instanceof ViewGroup){
                    ViewGroup group=(ViewGroup)touch;
                    for(int i=0;i<group.getChildCount();i++)
                        if(containsPoint(group.getChildAt(i),screenX,screenY))return true;
                }
            }
            try{
                Object card=call(manager,"getPermanentIsland");
                view=card instanceof View?(View)card:null;
            }catch(ReflectiveOperationException | RuntimeException unavailable){view=null;}
        }
        if(containsPoint(view,screenX,screenY))return true;
        // A rejected island card hands the call back to the ordinary status-bar chip.
        for(String name:ONGOING_CHIPS){
            int id=bar.getResources().getIdentifier(name,"id","com.android.systemui");
            if(id!=0 && containsPoint(bar.findViewById(id),screenX,screenY))return true;
        }
        return false;
    }
    private static boolean containsPoint(View view,float screenX,float screenY){
        if(view==null || !view.isShown() || view.getAlpha()<=0f)return false;
        android.graphics.Rect visible=new android.graphics.Rect();
        if(!view.getLocalVisibleRect(visible))return false;
        int[] origin=new int[2];view.getLocationOnScreen(origin);
        visible.offset(origin[0],origin[1]);
        return visible.contains((int)screenX,(int)screenY);
    }

    // Measure the host's actual system inset resource; the existing missing-ID fallback is required across OEM layouts.
    // Names belong to runtime OEM/module packages, not this APK's compile-time resources; preserve missing-resource fallback.
    //noinspection DiscouragedApi,InternalInsetResource
    void geometry(){
        int screen=phone.getWidth()>0?phone.getWidth():context.getResources().getDisplayMetrics().widthPixels;
        int bar=phone.getHeight();if(bar<=0){int id=context.getResources().getIdentifier("status_bar_height","dimen","android");bar=id==0?dp(34):context.getResources().getDimensionPixelSize(id);}
        width=Math.min(dp(138),Math.max(1,screen-dp(16)));
        height=Math.min(Native12IslandStyle.dp(context,Native12IslandStyle.COMPACT_HEIGHT),Math.max(1,bar-dp(2)));
        width=IslandAppearanceHost.scaled(width,IslandAppearanceHost.percent(context,ls.augment.com.IslandSceneRegistry.COMPACT_WIDTH,75,160),dp(96),screen-dp(16));
        height=IslandAppearanceHost.scaled(height,IslandAppearanceHost.percent(context,ls.augment.com.IslandSceneRegistry.COMPACT_HEIGHT,75,130),dp(22),Math.max(1,bar-dp(2)));
        offsetX=0;offsetY=Math.max(0,bar-height)/2;
    }
    private int dp(int value){return Math.round(value*context.getResources().getDisplayMetrics().density);}

    // Names belong to runtime OEM/module packages, not this APK's compile-time resources; preserve missing-resource fallback.
    //noinspection DiscouragedApi
    private View inflate(String name)throws Exception{
        Context nativeContext=(Context)field(manager,"mContext");
        int id=nativeContext.getResources().getIdentifier(name,"layout","com.android.systemui");
        if(id==0)throw new IllegalStateException("missing_layout_"+name);
        return LayoutInflater.from(nativeContext).inflate(id,null);
    }
    private View appIsland()throws Exception{
        if(duoCompatibility.legacyCards)return legacyCards.create(false);
        View view=inflate("app_island_layout");
        call(view,"initAppIsland","ls.augment.com","","",null,null,"",null,"");
        view.setContentDescription("灵动岛");return view;
    }
    private View appPanel()throws Exception{
        View view=duoCompatibility.legacyCards?legacyCards.create(true):inflate("app_island_panel_layout");
        if(!duoCompatibility.legacyCards)call(view,"initPanelIsland","ls.augment.com","");
        view.setOnClickListener(v->click.run());return view;
    }
    private void setAppPanel(View island,View panel)throws Exception{
        if(!duoCompatibility.legacyCards)call(island,"setPanelIsland",panel);
    }
    private Object sceneField(Object owner,String name){
        return legacyCards!=null&&legacyCards.owns(owner)?legacyCards.member(owner,name):field(owner,name);
    }
    boolean show(int kind,String title,String subtitle,String compact,Drawable icon,boolean playing,int battery,MediaController controller,int ownerUser){
        if(managesNativeScenes())return notificationCards!=null&&notificationCards.show(title,subtitle,compact,icon);
        if(!acquire())return false;
        gesture=null;gestureRevision=null;
        try{
            geometry();View next;
            if(kind!=IslandActivityPolicy.MUSIC){lyrics.clear();legacyProgress.clear();}
            if(kind==IslandActivityPolicy.MUSIC){
                if(music==null)music=inflate("media_island_layout");
                call(music,"updateMediaData",null,playing,controller.getPackageName());
                image(music,"mDisplayImage",icon);
                Object panel=field(music,"mMediaPanelIsland");
                text(panel,"mDisplayTitle",title);text(panel,"mDisplayText",subtitle);
                Object heading=field(panel,"mDisplayTitle");
                if(heading instanceof TextView){
                    View group=(View)((TextView)heading).getParent();
                    ViewGroup.MarginLayoutParams p=(ViewGroup.MarginLayoutParams)group.getLayoutParams();
                    p.setMarginStart(dp(85));p.width=dp(222);group.setLayoutParams(p);
                    ((TextView)heading).setEllipsize(android.text.TextUtils.TruncateAt.END);
                }
                set(panel,"mMediaController",controller);
                lyrics.bind(permanent,music,panel,controller,ownerUser);
                Object playPause=field(panel,"mPanelPlayPause");
                if(playPause instanceof ImageView){((ImageView)playPause).setImageResource(playing?android.R.drawable.ic_media_pause:android.R.drawable.ic_media_play);
                    ((ImageView)playPause).setImageTintList(android.content.res.ColorStateList.valueOf(android.graphics.Color.WHITE));}
                PlaybackState state=controller.getPlaybackState();long actions=state==null?0:state.getActions();
                button(panel,"mPanelPrev","上一首",(actions&PlaybackState.ACTION_SKIP_TO_PREVIOUS)!=0,()->controller.getTransportControls().skipToPrevious());
                button(panel,"mPanelNext","下一首",(actions&PlaybackState.ACTION_SKIP_TO_NEXT)!=0,()->controller.getTransportControls().skipToNext());
                button(panel,"mPanelPlayPause",playing?"暂停":"播放",(actions&(PlaybackState.ACTION_PLAY_PAUSE|(playing?PlaybackState.ACTION_PAUSE:PlaybackState.ACTION_PLAY)))!=0,
                        ()->{if(playing)controller.getTransportControls().pause();else controller.getTransportControls().play();});
                legacyProgress.bind(panel,controller);
                next=music;
            }else if(kind==IslandActivityPolicy.CHARGING){
                if(charge==null){
                    charge=appIsland();chargingView=inflate("charging_island_layout");
                    ((ViewGroup)charge).removeAllViews();((ViewGroup)charge).addView(chargingView,new ViewGroup.LayoutParams(-1,-1));
                    Object views=field(charge,"mViewList");if(views instanceof java.util.List){((java.util.List)views).clear();((java.util.List)views).add(chargingView);}
                    chargePanel=appPanel();setAppPanel(charge,chargePanel);
                }
                call(chargingView,"updateViewVisibility",true,false);text(chargingView,"mDisplayTitle","充电中");text(chargingView,"mDisplayText",battery+"%");
                NativeIslandCharging.nativeContent(chargingView);
                Object chargingIcon=field(chargingView,"mDisplayImage");
                panel(chargePanel,title,subtitle,chargingIcon instanceof ImageView?((ImageView)chargingIcon).getDrawable():icon);next=charge;
            }else{
                if(notice==null){notice=appIsland();noticePanel=appPanel();setAppPanel(notice,noticePanel);}
                if(duoCompatibility.legacyCards)text(notice,"mDisplayText",compact);else call(notice,"setDisplayText",compact);
                image(notice,"mDisplayIcon",icon);if(noticeContent==null)panel(noticePanel,title,subtitle,icon);next=notice;
            }
            set(next,"mKeyguardIsland",false);set(next,"mIslandWidth",width);
            next.setContentDescription("灵动岛："+compact+"。轻点展开，长按打开来源");
            next.setOnClickListener(v->click.run());next.setOnLongClickListener(v->{longClick.run();return true;});
            if(current!=next){hide();next.setAlpha(1f);if(noticePanel!=null)noticePanel.setAlpha(1f);current=next;MAIN.removeCallbacks(publish);MAIN.post(publish);}
            else if(next.getParent()==null&&!MAIN.hasCallbacks(publish))MAIN.post(publish);
            applyAppearance();MAIN.post(this::applyAppearance);
            MAIN.removeCallbacks(observe);MAIN.postDelayed(observe,700);
            report("duo;host="+duoCompatibility.route+";scene="+kind+";width="+width+";height="+height+";x="+offsetX+";y="+offsetY);
            return true;
        }catch(Exception failure){android.util.Log.e("DuoNativeIsland","show",failure);hide();report("render_failed:"+cause(failure));return false;}
    }
    boolean showDownload(ls.augment.com.IslandDownloadPolicy.Entry<android.service.notification.StatusBarNotification> entry,
            Drawable icon,String app,java.util.function.BiConsumer<ls.augment.com.IslandDownloadPolicy.Entry<android.service.notification.StatusBarNotification>,android.app.PendingIntent> action){
        if(managesNativeScenes())return notificationCards!=null&&notificationCards.showDownload(entry,icon,app,action);
        if(entry==null||!acquire())return false;
        try{
            geometry();
            if(download==null){
                View compact=appIsland(),panel=appPanel();DuoDownloadPanel content=new DuoDownloadPanel(panel);
                Object label=sceneField(compact,"mDisplayText");
                downloadLabel=label instanceof TextView?new DuoCompactText((TextView)label):null;
                setAppPanel(compact,panel);download=compact;downloadPanel=panel;downloadContent=content;
            }
            String compact=entry.paused?"已暂停":entry.indeterminate?"下载中":entry.percent+"%";
            if(downloadLabel!=null)downloadLabel.bind(DuoCompactText.fileName(entry.source.getNotification()),compact);
            else if(duoCompatibility.legacyCards)text(download,"mDisplayText",compact);else call(download,"setDisplayText",compact);
            image(download,"mDisplayIcon",IslandNotificationArtwork.resolve(context,entry.source,"downloads",false,icon));downloadContent.bind(entry,icon,app,action);
            set(download,"mKeyguardIsland",false);set(download,"mIslandWidth",width);
            download.setContentDescription(app+"，下载"+compact+"。轻点展开，长按打开来源");
            download.setOnClickListener(v->click.run());download.setOnLongClickListener(v->{longClick.run();return true;});
            if(current!=download){hide();current=download;MAIN.removeCallbacks(publish);MAIN.post(publish);}
            else if(download.getParent()==null&&!MAIN.hasCallbacks(publish))MAIN.post(publish);
            gestureSource(entry.source,"downloads");applyAppearance();return true;
        }catch(Exception unavailable){hide();report("download_unavailable:"+cause(unavailable));return false;}
    }
    boolean showNotice(android.service.notification.StatusBarNotification source,String title,String subtitle,String app,Drawable icon,
            java.util.function.BiConsumer<android.service.notification.StatusBarNotification,android.app.PendingIntent> action){
        if(managesNativeScenes())return notificationCards!=null&&notificationCards.showNotice(source,icon,app,action);
        if(!show(IslandActivityPolicy.NOTICE,title,subtitle,DuoCompactText.messageSummary(source.getNotification(),app),IslandNotificationArtwork.resolve(context,source,"notifications",false,icon),false,0,null,source.getUserId()))return false;
        try{
            if(noticeContent==null)noticeContent=new DuoDownloadPanel(noticePanel);
            noticeContent.bindNotice(source,icon,app,action);
            applyAppearance();
        }catch(Exception unavailable){report("notice_controls_unavailable:"+cause(unavailable));}
        gestureSource(source,"notifications");
        Object revision=gestureRevision;
        DuoNotificationCards.noticeLabelEvidence(source,sceneField(notice,"mDisplayText"),"duo",
                ()->current==notice && current!=null && revision==gestureRevision);
        return true;
    }
    private void panel(View view,String title,String subtitle,Drawable icon)throws Exception{
        text(view,"mDisplayText",title);text(view,"mDisplaySecondText",subtitle);image(view,"mDisplayIcon",icon);
        Object badge=field(view,"mDisplaySmallIcon");if(badge instanceof View)((View)badge).setVisibility(View.GONE);
        for(String key:new String[]{"mDisplayText","mDisplaySecondText"}){
            Object value=sceneField(view,key);if(value instanceof TextView){TextView t=(TextView)value;
                t.setMaxLines(key.equals("mDisplayText")?1:2);t.setEllipsize(android.text.TextUtils.TruncateAt.END);
                resize(t,dp(245),-2);
            }
        }
    }
    private void button(Object owner,String name,String description,boolean enabled,Runnable action){
        Object value=field(owner,name);if(!(value instanceof View))return;View v=(View)value;
        v.setContentDescription(description);v.setEnabled(enabled);v.setAlpha(enabled?1f:.35f);
        v.setOnClickListener(ignored->{if(acquired&&current==music&&phone.isShown())this.action.accept(action);});
    }
    private void text(Object owner,String name,String text){Object value=sceneField(owner,name);if(value instanceof TextView){((TextView)value).setText(text);((TextView)value).setTextColor(android.graphics.Color.WHITE);}}
    private void image(Object owner,String name,Drawable icon){
        Object value=sceneField(owner,name);if(!(value instanceof ImageView))return;ImageView v=(ImageView)value;v.setImageDrawable(icon);
        v.setOnClickListener(ignored->click.run());v.setOnLongClickListener(ignored->{longClick.run();return true;});
        applyIconShape(v,false,dp(5));
    }
    static void applyIconShape(ImageView v,boolean circle,float corner){
        v.setOutlineProvider(new ViewOutlineProvider(){@Override public void getOutline(View view,Outline outline){
            float radius=circle?Math.min(view.getWidth(),view.getHeight())/2f:corner;outline.setRoundRect(0,0,view.getWidth(),view.getHeight(),radius);
        }});v.setClipToOutline(true);
    }
    private void window(WindowManager.LayoutParams params){
        if(!acquired)return;
        if(current==null||!ownsSelected(permanent)){
            windowMotion.restoreAll(this::reportMotion);
            params.x=nativeX;params.y=nativeY;
            if(!Boolean.TRUE.equals(field(permanent,"mDynamicPanelShowing"))){params.width=nativeWidth;params.height=nativeHeight;}
            return;
        }
        // Center-gravity width changes move the window's left edge. The OEM view animation already
        // morphs the island; a second WMS move animation replays the old left edge as a visible jump.
        windowMotion.suppress(params,this::reportMotion);
        boolean expanded=expanded();
        int screen=context.getResources().getDisplayMetrics().widthPixels;
        params.width=expanded?Math.min(dp(Native12IslandStyle.PANEL_WIDTH),screen):Math.max(width,dp(1));
        if(expanded){
            int percent=IslandAppearanceHost.percent(context,ls.augment.com.IslandSceneRegistry.PANEL_WIDTH,75,125);
            if(percent!=100)params.width=IslandAppearanceHost.scaled(params.width,percent,dp(240),screen-dp(16));
            int target=FeatureSettings.integer(context,ls.augment.com.IslandSceneRegistry.PANEL_HEIGHT,0,0,480);
            if(target>0 && params.height>0)params.height=Math.max(params.height,Math.min(dp(target),context.getResources().getDisplayMetrics().heightPixels-offsetY));
        }
        params.x=expanded?0:offsetX;params.y=offsetY;
        if(!expanded)params.height=height;
    }
    void applyAppearance(){
        if(!acquired||current==null||active!=this||!ownsSelected(permanent))return;
        try{
            if(!expanded()){
                resize(container,width,height);resize(current,-1,-1);
                int iconSize=Math.min(dp(22),Math.max(dp(12),height-dp(4)));
                if(current==music){
                    compactView(field(music,"mDisplayImage"),iconSize,iconSize,false);
                    compactView(field(music,"mMediaContainer"),dp(27),Math.min(dp(18),height),true);
                }else if(current==notice||current==download){
                    Object icon=sceneField(current,"mDisplayIcon");if(icon instanceof View)resize((View)icon,iconSize,iconSize);
                }
                if(current==notice||current==download){
                    Object value=sceneField(current,"mDisplayText");if(value instanceof TextView){TextView text=(TextView)value;
                        text.setVisibility(View.VISIBLE);text.setAlpha(1f);
                        text.setTextColor(android.graphics.Color.WHITE);text.setEllipsize(android.text.TextUtils.TruncateAt.END);
                        if(text.getLayoutParams() instanceof android.widget.FrameLayout.LayoutParams){
                            android.widget.FrameLayout.LayoutParams p=(android.widget.FrameLayout.LayoutParams)text.getLayoutParams();
                            p.width=Math.max(dp(24),width-dp(48));p.setMarginStart(dp(30));p.gravity=android.view.Gravity.START|android.view.Gravity.CENTER_VERTICAL;text.setLayoutParams(p);
                        }}
                }
            }
            if(!backgrounds.containsKey(container))backgrounds.put(container,container.getBackground());
            container.setBackground(Native12IslandStyle.background(context,expanded()));
            nativeForeground(Native12IslandStyle.foreground(context));
            Native12IslandStyle.compact(current);
            Native12IslandStyle.panel(noticePanel);Native12IslandStyle.panel(downloadPanel);Native12IslandStyle.panel(chargePanel);
            WindowManager.LayoutParams params=(WindowManager.LayoutParams)field(permanent,"mParams");
            if(params!=null&&root.isAttachedToWindow()){window(params);((WindowManager)field(permanent,"mWindowManager")).updateViewLayout(root,params);}
        }catch(RuntimeException failure){report("geometry_failed:"+cause(failure));}
    }
    private void compactView(Object value,int w,int h,boolean end){
        if(!(value instanceof View))return;View view=(View)value;
        if(!(view.getLayoutParams() instanceof android.widget.FrameLayout.LayoutParams))return;
        android.widget.FrameLayout.LayoutParams p=(android.widget.FrameLayout.LayoutParams)view.getLayoutParams();
        p.width=w;p.height=h;p.gravity=android.view.Gravity.TOP|(end?android.view.Gravity.END:android.view.Gravity.START);
        p.topMargin=(height-h)/2;p.bottomMargin=0;p.setMarginStart(0);p.setMarginEnd(0);view.setLayoutParams(p);
    }
    private void nativeForeground(int color){
        if(downloadContent!=null)downloadContent.foreground(color);
        if(noticeContent!=null)noticeContent.foreground(color);
        Object mediaPanel=field(music,"mMediaPanelIsland");
        for(Object view:new Object[]{field(mediaPanel,"mDisplayTitle"),field(mediaPanel,"mDisplayText"),sceneField(notice,"mDisplayText"),
                sceneField(noticePanel,"mDisplayText"),sceneField(noticePanel,"mDisplaySecondText"),sceneField(chargePanel,"mDisplayText"),sceneField(chargePanel,"mDisplaySecondText"),sceneField(download,"mDisplayText")}){
            if(view instanceof TextView){TextView text=(TextView)view;text.setTextColor(color);
                text.setShadowLayer(0,0,0,0);}
        }
        for(String name:new String[]{"mPanelPrev","mPanelNext","mPanelPlayPause"}){
            Object view=field(mediaPanel,name);if(view instanceof ImageView)((ImageView)view).setImageTintList(android.content.res.ColorStateList.valueOf(color));
        }
    }
    private void resize(View view,int w,int h){ViewGroup.LayoutParams p=view.getLayoutParams();if(p!=null&&(p.width!=w||p.height!=h)){p.width=w;p.height=h;view.setLayoutParams(p);}}
    boolean visible(){return notificationCards!=null?notificationCards.visible():acquired&&current!=null&&root!=null&&root.isShown()&&(expanded()||current.isShown());}
    boolean confirmedFrame(Object revision,Runnable drawn){
        if(notificationCards!=null)return notificationCards.confirmedFrame(revision,drawn);
        if(!visible()||!ownsSelected(permanent)||(current!=notice&&current!=download))return false;
        return frames.confirm(expanded()?(current==download?downloadPanel:noticePanel):current,revision,drawn);
    }
    boolean readyForFirstExpansion(){
        if(notificationCards!=null)return notificationCards.readyForFirstExpansion();
        return visible()&&ownsSelected(permanent)&&!Boolean.TRUE.equals(field(permanent,"mAnimProcessing"))
                &&!Boolean.TRUE.equals(field(permanent,"mPriorityProcessing"));
    }
    boolean expanded(){return notificationCards!=null?notificationCards.expanded():ownsSelected(permanent)&&Boolean.TRUE.equals(field(permanent,"mDynamicPanelShowing"));}
    void onPanelChanged(Runnable changed){panelChanged=changed;}
    boolean holdsActivity(){return IslandPanelInteraction.holds(notificationCards!=null?notificationCards:this);}
    void panelActivity(){IslandPanelInteraction.activity(notificationCards!=null?notificationCards:this);}
    private static int installPanelStatusBar(AugmentModule module, ClassLoader loader) {
        try {
            Method fade = IslandPanelStatusBar.fade(loader);
            Class<?> manager = Class.forName(N+"PermanentIslandManager", false, loader);
            Method start = NativeIslandSceneContract.method(manager, "onPermanentIslandPanelCloseAnimationStart", void.class);
            // Keep an existing native fade observable even when its caller was compiled before hooking.
            if (start == null || !module.deoptimize(start)) throw new IllegalStateException("close_start_observation_missing");
            module.registerFeatureHook(module.prepareFeatureHook(fade, "rm.ui.native_panel.status_bar", false).intercept(chain -> {
                Object[] args = chain.getArgs().toArray();
                if (args[0] instanceof View && Boolean.TRUE.equals(args[1])) IslandPanelStatusBar.shown((View) args[0]);
                return chain.proceed(args);
            }));
            IslandPanelStatusBar.observeCalls(start.getDeclaringClass());
            return 1;
        } catch (Throwable missing) {
            module.logFeatureError("NATIVE_PANEL_STATUS_BAR", missing);
            return 0;
        }
    }

    boolean ownsStatusBarFade(){
        if(IslandPanelStatusBar.ownsFade(phone))return true;
        if(notificationCards==null&&!acquired)return false;
        return expanded()||android.os.SystemClock.uptimeMillis()<statusBarFadeUntil;
    }
    private void publishCurrent(){
        if(!acquired||current==null||active!=this)return;
        try{call(permanent,"addPermanentIslandInner",current);MAIN.post(this::applyAppearance);}
        catch(Exception e){report("publish_failed:"+cause(e));}
    }
    private boolean ownsSelected(Object owner){if(owner!=permanent||current==null)return false;try{return call(permanent,"getPermanentIsland")==current;}catch(Exception e){return false;}}
    static IslandGestureActions.Target gestureTarget(Object manager){
        NativeIslandHost host=active;
        return host!=null&&!host.managesNativeScenes()&&host.acquired&&host.ownsSelected(manager)?host.gesture:null;
    }
    static boolean ownsGestureSurface(Object manager,Object view){
        NativeIslandHost host=active;
        return host!=null&&!host.managesNativeScenes()&&host.acquired&&host.permanent==manager&&host.current==view&&view!=null;
    }
    private void gestureSource(android.service.notification.StatusBarNotification source,String scene){
        gestureRevision=IslandGestureActions.stamp(source);
        if(source==null){gesture=null;IslandGestureActions.release(this);return;}
        final boolean legacy;
        try{legacy="permanent_visibility".equals(NativeIslandWake.contract(manager,permanent));}
        catch(ReflectiveOperationException unavailable){gesture=null;IslandGestureActions.release(this);report("gesture_lifecycle_unavailable:"+unavailable.getMessage());return;}
        Object revision=gestureRevision;View expected=current;
        gesture=new IslandGestureActions.Target(this,context,source,scene,()->acquired&&active==this&&!managesNativeScenes()
                &&current==expected&&java.util.Objects.equals(gestureRevision,revision)&&ownsSelected(permanent)
                &&phone.isAttachedToWindow()&&phone.isShown()&&root!=null&&root.isAttachedToWindow()
                &&IslandGestureHostState.allowed(context,permanent,legacy),()->{hide();if(panelChanged!=null)panelChanged.run();});
        try{IslandPanelInteraction.bind(this,permanent,current,call(current,"getPanelIsland"),true,
                ()->{if(panelChanged!=null)panelChanged.run();},()->gesture);}
        catch(Exception unavailable){report("gesture_panel_unavailable:"+cause(unavailable));}
    }
    private boolean ownsView(Object view){return view!=null&&(view==music||view==notice||view==charge||view==download);}
    void expand(){
        if(notificationCards!=null){notificationCards.expand();return;}
        if(!visible()||!NativeIslandPanelCompat.canExpand(permanent,this::reportPanel))return;
        if(NativeIslandPanelCompat.ordinary(permanent)&&(!panelCloseAdapterInstalled||!panelTransitionsInstalled)){
            reportPanel("panel_capability_missing:close_hooks");return;
        }
        try{restoreBackgrounds();
        panelTransition.finish();
        java.lang.ref.WeakReference<NativeIslandHost> owner=new java.lang.ref.WeakReference<>(this);
        if(!IslandPanelGuard.prepare(permanent,current,()->{
            NativeIslandHost h=owner.get();if(h!=null){MAIN.post(h::applyAppearance);MAIN.post(h.observe);}
        })){reportPanel("panel_capability_missing:animation_callback_bridge");return;}
        Object panel=call(current,"getPanelIsland");
        IslandPanelInteraction.bind(this,permanent,current,panel,true,()->{if(panelChanged!=null)panelChanged.run();},()->gesture);
        FeatureSettings.diagnostic(context,"ls_augment_native_island_panel","request;panel="+(panel==null?"null":panel.getClass().getSimpleName())+";anim="+field(permanent,"mAnimProcessing")+";priority="+field(permanent,"mPriorityProcessing"));
        call(permanent,"showPermanentPanelIsland");MAIN.postDelayed(observe,500);
    }catch(Exception e){report("expand_failed:"+cause(e));}}
    void dismiss(){
        if(notificationCards!=null){notificationCards.dismiss();return;}
        if(!acquired||current==null||!expanded())return;
        IslandPanelGuard.event("ISLAND_PANEL_CLOSE_REQUEST","module_dismiss",permanent,current);
        try{call(field(permanent,"mDynamicAnimation"),"startPermanentPanelCloseAnimation",current,false,false);}catch(Exception e){report("collapse_failed:"+cause(e));}
    }
    void abortPresentation(){
        if(notificationCards!=null){notificationCards.abortPresentation();return;}
        // Ordinary native views are reused; restore their alpha when next published.
        if(current!=null)current.setAlpha(0f);if(noticePanel!=null)noticePanel.setAlpha(0f);
        hide();
    }
    void hide(){
        legacyProgress.clear();lyrics.clear();frames.clear();
        if(notificationCards!=null){notificationCards.hide();return;}
        gestureSource(null,null);
        IslandPanelInteraction.release(this);
        MAIN.removeCallbacks(publish);dismiss();
        // end() dispatches the owned close callback while the manager, panel and getter hooks are still alive.
        // Removing the scene or releasing the host before that callback leaves a dangling native transition.
        try{panelTransition.finish();}catch(RuntimeException e){report("panel_finish_failed:"+cause(e));}
        restoreBackgrounds();View old=current;current=null;
        if(old==download&&downloadContent!=null)downloadContent.clear();
        if(old==notice&&noticeContent!=null)noticeContent.clear();
        if(old!=null)try{call(permanent,"removePermanentIslandInner",old);}catch(Exception e){report("remove_failed:"+cause(e));}
    }
    private void restoreBackgrounds(){
        for(Map.Entry<View,Drawable> e:backgrounds.entrySet())if(e.getKey().getBackground()==null)e.getKey().setBackground(e.getValue());
        backgrounds.clear();
    }
    private void reportPanel(String value){
        report(value);FeatureSettings.diagnostic(context,"ls_augment_native_island_panel_lifecycle",value+";at="+android.os.SystemClock.elapsedRealtime());
    }
    private void reportMotion(String value){
        if(!value.equals(motionDiagnostic)){motionDiagnostic=value;FeatureSettings.diagnostic(context,"ls_augment_native_island_motion",value);}
    }
    void release(){
        MAIN.removeCallbacks(observe);if(!acquired)return;hide();restoreBackgrounds();
        windowMotion.restoreAll(this::reportMotion);acquired=false;if(active==this)active=null;
        set(feature,"mEnabled",originalFeature);set(permanent,"mIsDynamicIslandEnable",originalEnabled);flagsOverridden=false;
        if(container!=null)resize(container,nativeContainerWidth,nativeContainerHeight);
        Object params=field(permanent,"mParams");if(params instanceof WindowManager.LayoutParams){WindowManager.LayoutParams p=(WindowManager.LayoutParams)params;p.x=nativeX;p.y=nativeY;p.width=nativeWidth;p.height=nativeHeight;}
        try{
            if(duoCompatibility!=null&&duoCompatibility.legacyLifecycle){
                call(permanent,"updateDynamicWindowHeightParams",false);call(permanent,"updateRooterVisibility");
                if(root!=null&&root.isAttachedToWindow()&&params instanceof WindowManager.LayoutParams)
                    ((WindowManager)field(permanent,"mWindowManager")).updateViewLayout(root,(WindowManager.LayoutParams)params);
            }else{call(permanent,"updateResources");call(permanent,"updateDynamicWindowParams");}
        }catch(Exception e){report("restore_failed:"+cause(e));}
        if(initializedByDuo&&!originalFeature&&root!=null)root.setVisibility(View.INVISIBLE);
        report("released;featureRestored="+originalFeature);
        FeatureSettings.diagnostic(context,"ls_augment_native_island_views","released");
    }
    private static String cause(Throwable e){while(e.getCause()!=null)e=e.getCause();return e.getClass().getSimpleName()+":"+e.getMessage();}
    private static String describe(View v){if(v==null)return "null";int[] xy=new int[2];v.getLocationOnScreen(xy);
        return v.getClass().getSimpleName()+","+v.getVisibility()+","+v.isShown()+","+v.getAlpha()+","+xy[0]+","+xy[1]+","+v.getWidth()+"x"+v.getHeight();}
    private void report(String value){if(!value.equals(lastDiagnostic)){lastDiagnostic=value;FeatureSettings.diagnostic(context,"ls_augment_native_island",value);android.util.Log.i("DuoNativeIsland",value);}}
}
