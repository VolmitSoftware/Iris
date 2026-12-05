package art.arcane.iris.integration;

import java.util.function.Supplier;
import art.arcane.iris.api.terrain.IrisTerrainService;
import art.arcane.iris.integration.IrisPapiInstaller;
import art.arcane.iris.integration.IrisPapiListener;
import art.arcane.iris.integration.IrisPapiState;
import art.arcane.volmlib.util.bukkit.papi.PlaceholderRegistration;
import org.bukkit.Bukkit;
import org.bukkit.event.HandlerList;
import org.bukkit.plugin.Plugin;
import art.arcane.iris.Iris;

/**
 * Keeps the Iris placeholders registered with PlaceholderAPI while Iris runs, following PlaceholderAPI as it is
 * enabled and disabled around it.
 */
public final class PlaceholderApiHookup {
    private static final String PLACEHOLDER_API = "PlaceholderAPI";

    private final Plugin plugin;
    private final Supplier<IrisTerrainService> terrain;
    private boolean active;
    private PlaceholderRegistration registration;
    private IrisPapiListener listener;
    private IrisPapiState state;

    public PlaceholderApiHookup(Plugin plugin, Supplier<IrisTerrainService> terrain) {
        this.plugin = plugin;
        this.terrain = terrain;
    }

    public synchronized void activate() {
        active = true;
        attach();
    }

    public synchronized void deactivate() {
        active = false;
        detach();
    }

    public void onPluginEnabled(Plugin enabled) {
        if (isPlaceholderApi(enabled)) {
            attach();
        }
    }

    public void onPluginDisabled(Plugin disabled) {
        if (isPlaceholderApi(disabled)) {
            detach();
        }
    }

    public synchronized void attach() {
        if (!active || registration != null || !PlaceholderRegistration.isPlaceholderApiEnabled()) {
            return;
        }

        IrisPapiState attachedState = new IrisPapiState(terrain);
        PlaceholderRegistration attachedRegistration = new PlaceholderRegistration(plugin.getLogger());

        if (!IrisPapiInstaller.install(attachedRegistration, attachedState, plugin.getLogger())) {
            return;
        }

        IrisPapiListener attachedListener = new IrisPapiListener(attachedState);

        try {
            Bukkit.getPluginManager().registerEvents(attachedListener, plugin);
        } catch (RuntimeException | LinkageError failure) {
            attachedRegistration.unregister();
            Iris.warn("Failed to attach the Iris PlaceholderAPI listener: "
                    + failure.getClass().getName() + ": " + failure.getMessage());
            return;
        }

        state = attachedState;
        listener = attachedListener;
        registration = attachedRegistration;
    }

    private synchronized void detach() {
        IrisPapiListener attachedListener = listener;
        listener = null;
        if (attachedListener != null) {
            HandlerList.unregisterAll(attachedListener);
        }

        PlaceholderRegistration attachedRegistration = registration;
        registration = null;
        if (attachedRegistration != null) {
            attachedRegistration.unregister();
        }

        IrisPapiState attachedState = state;
        state = null;
        if (attachedState != null) {
            attachedState.clear();
        }
    }

    private static boolean isPlaceholderApi(Plugin candidate) {
        return PLACEHOLDER_API.equals(candidate.getName());
    }
}
