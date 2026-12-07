package art.arcane.iris.spi;

/**
 * A runtime service the host platform enables once at startup and disables at shutdown.
 */
public interface LifecycleService {
    void onEnable();

    void onDisable();
}
