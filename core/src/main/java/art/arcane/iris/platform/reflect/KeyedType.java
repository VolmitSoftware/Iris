package art.arcane.iris.platform.reflect;

import org.bukkit.Keyed;
import org.bukkit.NamespacedKey;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Method;

public class KeyedType {
    private static final boolean KEYED_PRESENT = detectKeyed();

    private static boolean detectKeyed() {
        try {
            Class.forName("org.bukkit.Keyed", false, KeyedType.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    @Nullable
    public static NamespacedKey getKey(Object value) {
        // KEYED_PRESENT first: without it the instanceof below resolves org.bukkit.Keyed and
        // NoClassDefFoundErrors on the modded loaders instead of degrading to null.
        if (!KEYED_PRESENT || value == null) {
            return null;
        }

        if (value instanceof Keyed keyed) {
            NamespacedKey key = keyed.getKey();
            if (key != null) {
                return key;
            }
        }

        NamespacedKey keyOrThrow = invokeKey(value, "getKeyOrThrow");
        if (keyOrThrow != null) {
            return keyOrThrow;
        }

        return invokeKey(value, "getKey");
    }

    @Nullable
    private static NamespacedKey invokeKey(Object value, String methodName) {
        try {
            Method method = value.getClass().getMethod(methodName);
            Object result = method.invoke(value);
            if (result instanceof NamespacedKey namespacedKey) {
                return namespacedKey;
            }
            return null;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }
}
