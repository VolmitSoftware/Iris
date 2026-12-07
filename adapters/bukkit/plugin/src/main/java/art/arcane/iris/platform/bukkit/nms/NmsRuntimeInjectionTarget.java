package art.arcane.iris.platform.bukkit.nms;

import art.arcane.iris.world.runtime.RuntimeInjectionTarget;

/** Injects through the server's NMS binding; a missing or fallback binding cannot inject. */
public final class NmsRuntimeInjectionTarget implements RuntimeInjectionTarget {
    @Override
    public boolean usable() {
        return INMS.isBound() && !INMS.get().isFallback();
    }

    @Override
    public boolean inject() {
        return INMS.get().injectBukkit();
    }
}
