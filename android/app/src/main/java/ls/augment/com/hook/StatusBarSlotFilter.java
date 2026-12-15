package ls.augment.com.hook;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** UI thread only. Never edit the owner's collection (it may be shared or read-only). */
final class StatusBarSlotFilter implements AutoCloseable {
    private static final StatusBarSlotFilter EMPTY = new StatusBarSlotFilter(null);
    private static final Map<Class<?>, Fields> ACCESS = new HashMap<>();
    private static final Map<Class<?>, Presentation> PRESENTATIONS = new HashMap<>();

    // A data-visible icon may still be hidden during overflow or removal.
    private static final class Presentation {
        Method getter;
        Field state;
        Presentation(Class<?> type) {
            for (Class<?> at = type; at != null; at = at.getSuperclass()) {
                try {
                    Method method = at.getDeclaredMethod("getVisibleState");
                    if (!Modifier.isStatic(method.getModifiers()) && method.getReturnType() == int.class) {
                        method.setAccessible(true);
                        getter = method;
                    }
                    break;
                } catch (NoSuchMethodException next) {
                    // Continue with the parent.
                } catch (RuntimeException | LinkageError inaccessible) {
                    break;
                }
            }
            Field field = Fields.lookup(type, "mVisibleState");
            if (field != null && field.getType() == int.class) state = field;
        }
    }

    static Integer visibleState(Object icon) {
        if (icon == null) return null;
        Presentation access = PRESENTATIONS.computeIfAbsent(icon.getClass(), Presentation::new);
        if (access.getter != null) try {
            return (Integer) access.getter.invoke(icon);
        } catch (ReflectiveOperationException | RuntimeException ignored) { }
        if (access.state != null) try {
            return access.state.getInt(icon);
        } catch (IllegalAccessException | RuntimeException ignored) { }
        return null;
    }

    private static final class Fields {
        final Field ignored, underflow;
        final boolean compatibleType;
        Fields(Class<?> type) {
            ignored = lookup(type, "mIgnoredSlots");
            underflow = lookup(type, "mNeedsUnderflow");
            boolean valid = ignored != null && Collection.class.isAssignableFrom(ignored.getType());
            if (valid && ignored.getGenericType() instanceof java.lang.reflect.ParameterizedType parameterized) {
                java.lang.reflect.Type[] arguments = parameterized.getActualTypeArguments();
                if (arguments.length == 1 && arguments[0] instanceof Class<?> element)
                    valid = element == String.class;
            }
            compatibleType = valid;
        }
        private static Field lookup(Class<?> type, String name) {
            for (; type != null; type = type.getSuperclass()) {
                try {
                    Field field = type.getDeclaredField(name);
                    if (Modifier.isStatic(field.getModifiers())) return null;
                    field.setAccessible(true);
                    return field;
                } catch (NoSuchFieldException next) {
                    // Also support vendor subclasses of StatusIconContainer.
                } catch (RuntimeException | LinkageError inaccessible) {
                    return null;
                }
            }
            return null;
        }
    }

    private final Object owner;
    private Fields fields;
    private Object original;
    private Collection<Object> replacement;
    private boolean restoreUnderflow, originalUnderflow;
    private String failure;

    private StatusBarSlotFilter(Object owner) { this.owner = owner; }

    static StatusBarSlotFilter apply(Object owner, List<String> excluded) {
        if (owner == null || excluded.isEmpty()) return EMPTY;
        StatusBarSlotFilter scope = new StatusBarSlotFilter(owner);
        try {
            scope.fields = ACCESS.computeIfAbsent(owner.getClass(), Fields::new);
            Field field = scope.fields.ignored;
            if (field == null) return scope.fail("mIgnoredSlots instance field unavailable");
            if (!scope.fields.compatibleType) return scope.fail("mIgnoredSlots expected a slot-name collection");
            Object value = field.get(owner);
            Collection<Object> copy;
            if (value instanceof List) copy = new ArrayList<>();
            else if (value instanceof Set && value.getClass().getName().equals("android.util.ArraySet")) {
                @SuppressWarnings("unchecked")
                Collection<Object> arraySet = (Collection<Object>) value.getClass().getConstructor().newInstance();
                copy = arraySet;
            } else if (value instanceof Set) copy = new LinkedHashSet<>();
            else return scope.fail("mIgnoredSlots expected List/Set");
            if (!field.getType().isInstance(copy))
                return scope.fail("mIgnoredSlots unsupported " + field.getType().getName());
            for (Object slot : (Collection<?>) value) {
                if (!(slot instanceof String)) return scope.fail("mIgnoredSlots contains a non-string slot");
                copy.add(slot);
            }
            for (String slot : excluded) if (!copy.contains(slot)) copy.add(slot);
            scope.original = value;
            field.set(owner, copy);
            scope.replacement = copy;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            scope.fail("mIgnoredSlots " + e.getClass().getSimpleName());
        }
        return scope;
    }

    boolean applied() { return replacement != null; }
    String failure() { return failure; }
    private StatusBarSlotFilter fail(String reason) { failure = reason; return this; }

    void clearUnderflow() {
        if (!applied()) return;
        Field field = fields.underflow;
        if (field == null || field.getType() != boolean.class) {
            fail("mNeedsUnderflow:boolean unavailable");
            return;
        }
        try {
            originalUnderflow = field.getBoolean(owner);
            field.setBoolean(owner, false);
            restoreUnderflow = true;
        } catch (IllegalAccessException | RuntimeException e) {
            fail("mNeedsUnderflow " + e.getClass().getSimpleName());
        }
    }

    @Override public void close() {
        if (!applied()) return;
        try {
            if (fields.ignored.get(owner) == replacement) fields.ignored.set(owner, original);
        } catch (IllegalAccessException | RuntimeException e) {
            fail("mIgnoredSlots restore " + e.getClass().getSimpleName());
        } finally {
            replacement = null;
        }
        if (restoreUnderflow) {
            try {
                fields.underflow.setBoolean(owner, originalUnderflow);
            } catch (IllegalAccessException | RuntimeException e) {
                fail("mNeedsUnderflow restore " + e.getClass().getSimpleName());
            }
        }
    }
}
