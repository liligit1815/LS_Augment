package ls.augment.com.hook;

import android.content.Context;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.List;

/** Validate the native style, playback flag and local artwork as a unit before adding a candidate. */
final class FingerprintCandidates {
    private static final String NORMAL = "com.zte.fingerprint.theme.normal.";
    private static final String[] ART = {"fingerprintAnimIconId", "fingerprintDrawableId", "fingerprintDefaultDrawableId"};
    private FingerprintCandidates() {}
    private static Field field(Class<?> type, String name, Class<?> expected) throws ReflectiveOperationException {
        for (Class<?> at = type; at != null; at = at.getSuperclass()) {
            try {
                Field field = at.getDeclaredField(name);
                if (field.getType() != expected || Modifier.isStatic(field.getModifiers())) break;
                field.setAccessible(true);
                return field;
            } catch (NoSuchFieldException inherited) { }
        }
        throw new NoSuchFieldException(name);
    }

    static boolean is(Object item, String style) {
        if (item != null) for (Class<?> type = item.getClass(); type != null; type = type.getSuperclass()) {
            if (type.getName().equals(NORMAL + style)) return true;
        }
        return false;
    }

    private static String flag(Object item) throws ReflectiveOperationException {
        return (String) field(item.getClass(), "fingerprintStyleFlag", String.class).get(item);
    }

    private static String validate(Context context, Object item, String expected) throws ReflectiveOperationException {
        if (!expected.equals(flag(item))) return "flag_mismatch";
        for (String name : ART) {
            int id = field(item.getClass(), name, int.class).getInt(item);
            if (id == 0) return "missing_" + name;
            String type = context.getResources().getResourceTypeName(id);
            if (!"drawable".equals(type) && !"mipmap".equals(type)) return "invalid_" + name;
        }
        return null;
    }

    /** Only the known force-matrix implementations can yield their shared flag 16 to Chun. */
    static String ensure(Context context, ClassLoader loader, List<Object> items, String style, String expected) {
        try {
            Class<?> type = Class.forName(NORMAL + style, false, loader);
            int replace = -1;
            Object found = null;
            for (int i = 0; i < items.size(); i++) {
                Object item = items.get(i);
                if (item == null) continue;
                if (type.isInstance(item)) {
                    if (found != null || replace >= 0) return "duplicate_flag";
                    found = item;
                } else if (expected.equals(OemHooks.field(item, "fingerprintStyleFlag"))) {
                    if (found != null || replace >= 0 || !"16".equals(expected)
                            || !(is(item, "ForceMatrix") || is(item, "ForceMatrixTen"))) return "flag_conflict";
                    replace = i;
                }
            }
            if (found != null) return validate(context, found, expected);
            Method create = OemHooks.exactMethod(loader, type.getName(), "create", false, Context.class);
            if (create == null || !create.getReturnType().isAssignableFrom(type)
                    || create.getReturnType() == Object.class) return "missing_create_Context";
            Constructor<?> constructor = type.getDeclaredConstructor();
            constructor.setAccessible(true);
            create.setAccessible(true);
            Object item = create.invoke(constructor.newInstance(), context);
            if (!type.isInstance(item)) return "invalid_create_result";
            String problem = validate(context, item, expected);
            if (problem != null) return problem;
            if (replace >= 0) items.set(replace, item);
            else items.add(Math.min(1, items.size()), item);
            return null;
        } catch (NoSuchFieldException missing) {
            return "missing_" + missing.getMessage();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError missing) {
            return missing.getClass().getSimpleName();
        }
    }
}
