package art.arcane.iris.pack;

import art.arcane.iris.generation.image.IrisImageMap;

import java.io.File;
import java.io.IOException;
import java.util.Set;
import java.util.TreeSet;

/** Normalization of image-map keys and the pack keys a color legend targets. */
final class ImageMapKeys {
    private static final String IRIS_NAMESPACE_PREFIX = "iris:";

    private ImageMapKeys() {
    }

    static String normalized(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    static String failureMessage(Throwable error) {
        String message = error.getMessage();
        return message == null || message.isBlank() ? error.getClass().getSimpleName() : message;
    }

    /** The normalized color targets and fallback target of a legend, sorted. */
    static Set<String> legendTargets(IrisImageMap definition) {
        Set<String> targets = new TreeSet<>();
        if (definition.getColors() != null) {
            for (String target : definition.getColors().values()) {
                String normalized = normalized(target);
                if (normalized != null) {
                    targets.add(normalized);
                }
            }
        }
        String fallback = normalized(definition.getFallbackTarget());
        if (fallback != null) {
            targets.add(fallback);
        }
        return targets;
    }

    /** The pack key of a bare or iris: target, or null after reporting why the target is not one. */
    static String localIrisTarget(String context, String targetType, String target, Set<String> blockingErrors) {
        int separator = target.indexOf(':');
        String local = target;
        if (separator >= 0) {
            if (!target.startsWith(IRIS_NAMESPACE_PREFIX) || separator == target.length() - 1) {
                blockingErrors.add(context + " " + targetType
                        + " target must be a bare pack key or use the iris: namespace, got '" + target + "'.");
                return null;
            }
            local = target.substring(separator + 1);
        }
        if (local.isBlank() || local.startsWith("/") || local.contains("\\")) {
            blockingErrors.add(context + " " + targetType + " target '" + target + "' is not a valid pack key.");
            return null;
        }
        for (String segment : local.split("/")) {
            if (segment.isBlank() || segment.equals(".") || segment.equals("..")) {
                blockingErrors.add(context + " " + targetType + " target '" + target + "' is not a valid pack key.");
                return null;
            }
        }
        return local;
    }

    static String localIrisTargetOrNull(String target) {
        int separator = target.indexOf(':');
        if (separator < 0) {
            return target;
        }
        if (!target.startsWith(IRIS_NAMESPACE_PREFIX) || separator == target.length() - 1) {
            return null;
        }
        return target.substring(separator + 1);
    }

    /** The JSON file of a pack resource key, or null when the key would leave the folder. */
    static File resourceFile(File packFolder, String folder, String key) {
        String normalizedKey = normalized(key);
        if (normalizedKey == null || normalizedKey.startsWith("/") || normalizedKey.contains("\\")) {
            return null;
        }
        File root = new File(packFolder, folder);
        File target = new File(root, normalizedKey + ".json");
        try {
            if (!target.getCanonicalFile().toPath().startsWith(root.getCanonicalFile().toPath())) {
                return null;
            }
        } catch (IOException error) {
            return null;
        }
        return target;
    }
}
