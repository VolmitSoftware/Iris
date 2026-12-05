package art.arcane.iris.testsupport;

import art.arcane.iris.platform.bukkit.nms.INMS;

/**
 * Installs the NMS binding state of a test JVM: no native provider is loaded there, so the binding selection fails and
 * Iris stays unbound, as it does on a server without native support.
 */
public final class UnboundNms {
    public static final String REASON = "No native NMS provider is loaded in tests";

    private UnboundNms() {
    }

    public static void install() {
        INMS.install(() -> {
            throw new UnsupportedOperationException(REASON);
        });
    }
}
