package net.fabricmc.loader.vellum;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandleProxies;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import net.fabricmc.loader.api.LanguageAdapter;
import net.fabricmc.loader.api.LanguageAdapterException;
import net.fabricmc.loader.api.ModContainer;

public final class DefaultLanguageAdapter implements LanguageAdapter {
    public static final DefaultLanguageAdapter INSTANCE = new DefaultLanguageAdapter();

    private DefaultLanguageAdapter() {
    }

    @Override
    public <T> T create(ModContainer mod, String value, Class<T> type) throws LanguageAdapterException {
        ClassLoader loader = mod instanceof VellumMod vm ? vm.classLoader() : Thread.currentThread()
                .getContextClassLoader();
        return create(loader, value, type);
    }

    public static <T> T create(ClassLoader loader, String value, Class<T> type) throws LanguageAdapterException {
        if (loader == null) {
            throw new LanguageAdapterException("Mod class loader is gone, cannot create " + value);
        }
        int split = value.indexOf("::");
        try {
            if (split < 0) {
                Class<?> c = Class.forName(value, true, loader);
                if (!type.isAssignableFrom(c)) {
                    throw new LanguageAdapterException("Class " + c.getName() + " cannot be cast to " + type.getName());
                }
                return type.cast(instantiate(c));
            }
            Class<?> c = Class.forName(value.substring(0, split), true, loader);
            String member = value.substring(split + 2);
            Field field = findField(c, member);
            if (field != null) {
                field.setAccessible(true);
                Object v = field.get(Modifier.isStatic(field.getModifiers()) ? null : instantiate(c));
                if (!type.isInstance(v)) {
                    throw new LanguageAdapterException("Field " + value + " cannot be cast to " + type.getName());
                }
                return type.cast(v);
            }
            return type.cast(methodProxy(c, member, value, type));
        } catch (InvocationTargetException e) {
            throw new LanguageAdapterException(e.getCause() == null ? e : e.getCause());
        } catch (ReflectiveOperationException | LinkageError | IllegalArgumentException e) {
            throw new LanguageAdapterException(e);
        }
    }

    private static Object instantiate(Class<?> c) throws ReflectiveOperationException {
        return c.getDeclaredConstructor().newInstance();
    }

    private static Field findField(Class<?> c, String name) {
        try {
            return c.getDeclaredField(name);
        } catch (NoSuchFieldException e) {
            try {
                return c.getField(name);
            } catch (NoSuchFieldException e2) {
                return null;
            }
        }
    }

    private static Object methodProxy(Class<?> c, String member, String value, Class<?> type)
            throws ReflectiveOperationException, LanguageAdapterException {
        if (!type.isInterface()) {
            throw new LanguageAdapterException("Cannot create a method entrypoint " + value + " for non interface "
                    + type.getName());
        }
        Method found = null;
        for (Method m : c.getDeclaredMethods()) {
            if (m.getName().equals(member) && !m.isSynthetic()) {
                if (found != null) {
                    throw new LanguageAdapterException("Ambiguous methods named " + member + " in " + c.getName());
                }
                found = m;
            }
        }
        if (found == null) {
            throw new LanguageAdapterException("Could not find " + value);
        }
        found.setAccessible(true);
        MethodHandle handle = MethodHandles.lookup().unreflect(found);
        if (!Modifier.isStatic(found.getModifiers())) {
            handle = handle.bindTo(instantiate(c));
        }
        return MethodHandleProxies.asInterfaceInstance(type, handle);
    }
}
