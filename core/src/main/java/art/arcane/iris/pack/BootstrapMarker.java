package art.arcane.iris.pack;

import java.util.Properties;

/**
 * The marker bootstrap provisioning leaves once it completes. Per-pack keys are prefixed with the pack key; the
 * overworld pack still reads the unprefixed keys older markers wrote.
 */
final class BootstrapMarker {
    static final int SCHEMA = 6;

    private BootstrapMarker() {
    }

    static String key(DefaultPackBootstrapProvisioner.PackSpec spec, String property) {
        return "pack." + spec.key() + "." + property;
    }

    static String property(Properties marker, DefaultPackBootstrapProvisioner.PackSpec spec, String property) {
        String current = marker.getProperty(key(spec, property));
        if (current != null || !"overworld".equals(spec.key())) {
            return current;
        }
        return switch (property) {
            case "source" -> marker.getProperty("source");
            case "sourceSha256" -> marker.getProperty("sourceSha256");
            case "managed" -> marker.getProperty("managedDefault");
            case "fingerprint" -> marker.getProperty("defaultPackFingerprint");
            default -> null;
        };
    }
}
