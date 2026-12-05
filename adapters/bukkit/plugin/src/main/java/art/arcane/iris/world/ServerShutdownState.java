package art.arcane.iris.world;

import art.arcane.iris.platform.bukkit.nms.INMS;

/**
 * Whether the server has begun stopping. Teardown paths ask it to skip work the stop makes pointless and to stay quiet
 * about failures the stop makes expected.
 */
@FunctionalInterface
public interface ServerShutdownState {
    boolean isStopping();

    /** Asks the bound native binding, which sees the server's own stop flag; nothing is stopping before it binds. */
    static ServerShutdownState fromNativeBinding() {
        return () -> INMS.isBound() && INMS.get().isServerStopping();
    }
}
