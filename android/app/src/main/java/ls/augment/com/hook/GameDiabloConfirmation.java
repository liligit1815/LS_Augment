package ls.augment.com.hook;

import android.content.Context;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.function.BiConsumer;

import io.github.libxposed.api.XposedInterface.Hooker;
import ls.augment.com.GameOptions;

/** Only the GameAssist PerformanceModeController owns these confirmation continuations. */
final class GameDiabloConfirmation {
    private static final String PACKAGE = "cn.nubia.gameassist";
    private static final ThreadLocal<Boolean> confirming = new ThreadLocal<>();

    // These are pairs observed in OEM bytecode. A name has different meanings across builds.
    private enum Route {
        NAMED("setBiabloModeEnable", "showBiabloModeDialog", "canSetPerformanceMode", "hideBiabloModeDialog", "mContext", false),
        ALERT("C0", "F0", "Q", "X", "r", false),
        ALERT_P("p0", "s0", "Q", "X", "n", false),
        PANEL_J("j0", "m0", "canSetPerformanceMode", "R", "l", true),
        PANEL_K("k0", "n0", "canSetPerformanceMode", "S", "l", true);

        final String entry, prompt, gate, dismiss, context;
        final boolean layout;

        Route(String entry, String prompt, String gate, String dismiss, String context, boolean layout) {
            this.entry = entry;
            this.prompt = prompt;
            this.gate = gate;
            this.dismiss = dismiss;
            this.context = context;
            this.layout = layout;
        }
    }

    interface Binder {
        void register(Method method, Field context, Hooker action);
    }

    static void install(Class<?> controller, Binder bind,
                        BiConsumer<String, Throwable> missing) {
        boolean hasEntry = false;
        for (Route route : Route.values()) {
            Method entry;
            try {
                entry = TargetReflection.instanceMethod(controller, route.entry, void.class,
                        String.class, boolean.class, boolean.class);
            } catch (NoSuchMethodException absent) {
                continue;
            }
            hasEntry = true;
            try {
                bindRoute(entry, route, bind, missing);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                missing.accept(route.entry, failure);
            }
        }
        if (hasEntry) return;
        // Preserve the original callback-only controller. A broken three-argument
        // controller must never be mistaken for that older implementation.
        try {
            for (Class<?> at = controller; at != null && at != Object.class; at = at.getSuperclass()) {
                for (Method method : at.getDeclaredMethods()) {
                    Class<?>[] p = method.getParameterTypes();
                    if (p.length == 3 && p[0] == String.class && p[1] == boolean.class && p[2] == boolean.class)
                        throw new NoSuchMethodException("unknown confirmation entry");
                }
            }
            Method dismiss = privateMethod(controller, "X");
            Method prompt = privateMethod(controller, "F0", Runnable.class);
            bind.register(prompt, null, confirmation(prompt.getDeclaringClass(), null, dismiss, false, true));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            missing.accept("F0", failure);
        }
    }

    private static void bindRoute(Method entry, Route route, Binder bind,
                                  BiConsumer<String, Throwable> missing) throws ReflectiveOperationException {
        Class<?> owner = entry.getDeclaringClass();
        if (Modifier.isAbstract(entry.getModifiers())) throw new NoSuchMethodException(route.entry);
        // The readable entry predates the dialog variants. Keep its original contract.
        if (route != Route.NAMED) {
            privateMethod(owner, route.prompt, Runnable.class);
            Method gate = TargetReflection.instanceMethod(owner, route.gate, boolean.class, boolean.class);
            if (Modifier.isAbstract(gate.getModifiers())) throw new NoSuchMethodException(route.gate);
            // Some older k0 hosts expose only the entry contract.
            if (route != Route.PANEL_K) privateMethod(owner, route.dismiss);
        }
        Field source = contextField(owner, route);
        try {
            bind.register(entry, source, chain -> {
                if (!Boolean.TRUE.equals(chain.getArg(1)) || !Boolean.TRUE.equals(chain.getArg(2)))
                    return chain.proceed();
                if (route != Route.NAMED && !resources(context(source, chain.getThisObject()), route.layout))
                    return chain.proceed();
                // OEM positive click calls the very same entry with (game,true,false).
                // Leave the eligibility check, mode change and all exit paths to it.
                HookTelemetry.event("DIABLO", "entry_" + route.entry);
                return chain.proceed(new Object[]{chain.getArg(0), true, false});
            });
        } catch (RuntimeException | LinkageError failure) {
            missing.accept(route.entry, failure);
        }
        // An optimized caller can reach the private dialog without crossing the
        // public hook. A normal entry with confirm=false never takes this branch.
        try {
            Method prompt = privateMethod(owner, route.prompt, Runnable.class);
            Method dismiss = privateMethod(owner, route.dismiss);
            bind.register(prompt, source, confirmation(owner, source, dismiss, route.layout, false));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            missing.accept(route.prompt, failure);
        }
    }

    private static Field contextField(Class<?> owner, Route route) throws NoSuchFieldException {
        try {
            return HookCompatibility.field(owner, Context.class, false, route.context);
        } catch (NoSuchFieldException missing) {
            if (route != Route.PANEL_K && route != Route.NAMED) throw missing;
            // Older supported hosts expose only the application context. A field
            // with the wrong type is a conflicting contract, not an absent field.
            try { owner.getDeclaredField(route.context); }
            catch (NoSuchFieldException absent) { return null; }
            throw missing;
        }
    }

    private static Context context(Field field, Object owner) throws IllegalAccessException {
        return field == null ? FeatureSettings.from(owner) : (Context) field.get(owner);
    }

    private static Hooker confirmation(Class<?> owner, Field source, Method dismiss, boolean layout, boolean legacy) {
        return chain -> {
            Object controller = chain.getThisObject();
            if (!(chain.getArg(0) instanceof Runnable action) || Boolean.TRUE.equals(confirming.get())
                    || !resources(context(source, controller), layout)) return chain.proceed();
            if (!legacy && !ownsContinuation(owner, controller, action)) {
                HookTelemetry.event("DIABLO", "callback_unverified");
                return chain.proceed();
            }
            // As in the OEM dialog, close a stale window before the positive action.
            // Until that point any failure may still fall back to the original prompt.
            dismiss.invoke(controller);
            confirming.set(true);
            try {
                action.run();
                HookTelemetry.event("DIABLO", "callback_ran");
            } catch (RuntimeException | LinkageError failure) {
                // Protective interception would otherwise replay the dialog after
                // the original continuation had already started changing the mode.
                HookTelemetry.event("DIABLO", "callback_failed");
            } finally {
                confirming.remove();
            }
            return null;
        };
    }

    private static boolean ownsContinuation(Class<?> owner, Object controller, Runnable action) {
        Class<?> type = action.getClass();
        if (type.getClassLoader() != owner.getClassLoader()
                || !type.getPackageName().equals(owner.getPackageName())) return false;
        try {
            type.getDeclaredConstructor(owner, String.class);
            boolean sameOwner = false, game = false;
            for (Field field : type.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers())) continue;
                if (!Modifier.isFinal(field.getModifiers())) return false;
                field.setAccessible(true);
                Object value = field.get(action);
                if (field.getType() == owner && !sameOwner && value == controller) sameOwner = true;
                else if (field.getType() == String.class && !game && value instanceof String s && !s.isEmpty()) game = true;
                else return false;
            }
            return sameOwner && game;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return false;
        }
    }

    private static Method privateMethod(Class<?> type, String name, Class<?>... args) throws NoSuchMethodException {
        Method method = TargetReflection.instanceMethod(type, name, void.class, args);
        if (!Modifier.isPrivate(method.getModifiers())) throw new NoSuchMethodException(name + ":visibility");
        return method;
    }

    // The resource names belong to the runtime GameAssist APK.
    @SuppressWarnings("DiscouragedApi")
    private static boolean resources(Context context, boolean layout) {
        if (context != null) {
            if (layout ? context.getResources().getIdentifier("game_assist_biablo_mode_dialog", "layout", PACKAGE) != 0
                    : context.getResources().getIdentifier("biablo_mode_dialog_title", "string", PACKAGE) != 0
                    && context.getResources().getIdentifier("biablo_mode_dialog_content2", "string", PACKAGE) != 0)
                return true;
            FeatureSettings.diagnostic(context, GameOptions.HIDE_DIABLO_DIALOG + "_runtime",
                    layout ? "native_fallback:missing_biablo_dialog_layout" : "native_fallback:missing_biablo_dialog_strings");
        }
        HookTelemetry.event("DIABLO", "confirmation_resources_missing");
        return false;
    }

    private GameDiabloConfirmation() {}
}
