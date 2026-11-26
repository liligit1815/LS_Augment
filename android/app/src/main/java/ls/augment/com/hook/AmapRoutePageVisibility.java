package ls.augment.com.hook;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntConsumer;
import io.github.libxposed.api.XposedInterface.ExceptionMode;

/** Reports only the display of an actual focused, resumed, full-screen Amap route page. */
final class AmapRoutePageVisibility {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final IntConsumer changed;
    private WeakReference<Object> visible = new WeakReference<>(null);

    private AmapRoutePageVisibility(IntConsumer changed) {
        this.changed = changed;
    }

    private static final class Page {
        final Class<?> type;
        final Method content, activity, resumed;

        Page(Class<?> type) throws NoSuchMethodException {
            this.type = type;
            content = method(type, "getContentView", View.class);
            activity = method(type, "getActivity", Activity.class);
            resumed = method(type, "isResumed", boolean.class);
        }

        int visibleDisplay(Object page) throws ReflectiveOperationException {
            if (!Boolean.TRUE.equals(resumed.invoke(page))) return -1;
            View view = (View)content.invoke(page);
            Activity owner = (Activity)activity.invoke(page);
            if (view == null || owner == null || owner.isFinishing() || owner.isDestroyed()
                    || owner.isInMultiWindowMode() || owner.isInPictureInPictureMode()
                    || !view.isAttachedToWindow() || !view.isShown() || view.getWindowVisibility() != View.VISIBLE
                    || !view.hasWindowFocus() || view.getDisplay() == null
                    || owner.getWindow() == null || view.getRootView() != owner.getWindow().getDecorView()) return -1;
            return view.getDisplay().getDisplayId();
        }
    }

    private static Method method(Class<?> type, String name, Class<?> result, Class<?>... arguments)
            throws NoSuchMethodException {
        Method method = type.getMethod(name, arguments);
        if (Modifier.isStatic(method.getModifiers()) || !result.isAssignableFrom(method.getReturnType()))
            throw new NoSuchMethodException(name);
        return method;
    }

    static void install(AugmentModule module, ClassLoader loader, IntConsumer changed) {
        AmapRoutePageVisibility tracker = new AmapRoutePageVisibility(changed);
        Map<Method, List<Page>> callbacks = new LinkedHashMap<>();
        for (String name : new String[]{"com.amap.bundle.drive.navi.drivenavi.normal.page.AjxRouteCarNaviPage",
                "com.autonavi.minimap.route.foot.page.AjxFootNaviPage"}) {
            try {
                Page page = new Page(Class.forName(name, false, loader));
                Method[] lifecycle = {method(page.type, "onResume", void.class), method(page.type, "onPause", void.class),
                        method(page.type, "onWindowFocusChanged", void.class, boolean.class), method(page.type, "onDestroy", void.class)};
                for (Method callback : lifecycle) callbacks.computeIfAbsent(callback, unused -> new ArrayList<>()).add(page);
            } catch (ReflectiveOperationException | LinkageError missing) {
                module.logFeatureInfo("AMAP_ROUTE_VISIBILITY " + name + " missing:" + missing.getMessage());
            }
        }
        callbacks.forEach((callback, pages) -> {
            try {
                module.registerFeatureHook(module.prepareFeatureHook(callback,
                        "island.amap.page." + callback.getDeclaringClass().getName() + "." + callback.getName(), true)
                        .setExceptionMode(ExceptionMode.PASSTHROUGH).intercept(chain -> {
                            Object result = chain.proceed();
                            Object target = chain.getThisObject();
                            for (Page page : pages) if (page.type.isInstance(target)) {
                                boolean leaving = "onPause".equals(callback.getName()) || "onDestroy".equals(callback.getName())
                                        || ("onWindowFocusChanged".equals(callback.getName()) && Boolean.FALSE.equals(chain.getArg(0)));
                                tracker.main.post(() -> tracker.update(page, target, leaving));
                                break;
                            }
                            return result;
                        }));
            } catch (RuntimeException | LinkageError missing) {
                module.logFeatureInfo("AMAP_ROUTE_VISIBILITY missing:" + callback.getName());
            }
        });
    }

    private void update(Page page, Object target, boolean leaving) {
        int display = -1;
        if (!leaving) try {
            display = page.visibleDisplay(target);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // Unknown host state leaves the normal navigation island available.
        }
        if (display < 0 && visible.get() != target) return;
        visible = new WeakReference<>(display < 0 ? null : target);
        changed.accept(display);
    }
}
