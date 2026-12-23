package art.arcane.iris.generation.hydrology.plan;

import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;

import java.lang.reflect.Field;

/** Holds the numbers of a hydrology section to the {@link MinNumber} and {@link MaxNumber} that the schema shows for their keys. */
final class HydrologyBounds {
    private HydrologyBounds() {
    }

    static void requireAll(Object section, String path) {
        for (Field field : section.getClass().getDeclaredFields()) {
            if (field.isAnnotationPresent(MinNumber.class) && field.isAnnotationPresent(MaxNumber.class)) {
                require(section, field, path);
            }
        }
    }

    static void require(Object section, String key, String path) {
        try {
            require(section, section.getClass().getDeclaredField(key), path);
        } catch (NoSuchFieldException missing) {
            throw new IllegalStateException(missing);
        }
    }

    private static void require(Object section, Field field, String path) {
        double least = field.getAnnotation(MinNumber.class).value();
        double most = field.getAnnotation(MaxNumber.class).value();
        double value = number(section, field);
        if (!(value >= least && value <= most)) {
            throw new IllegalArgumentException("Hydrology " + path + "." + field.getName() + " must stay within " + least + ".." + most + ", got " + value);
        }
    }

    private static double number(Object section, Field field) {
        try {
            field.setAccessible(true);
            return ((Number) field.get(section)).doubleValue();
        } catch (IllegalAccessException blocked) {
            throw new IllegalStateException(blocked);
        }
    }
}
