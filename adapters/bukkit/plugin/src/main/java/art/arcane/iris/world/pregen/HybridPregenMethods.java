package art.arcane.iris.world.pregen;

import art.arcane.iris.platform.bukkit.nms.INMSBinding;
import art.arcane.iris.world.IrisToolbelt;
import art.arcane.iris.world.ServerShutdownState;
import org.bukkit.World;

import java.util.function.Supplier;

/** Pregenerates Bukkit worlds with the hybrid method: async chunk requests where the server allows them. */
public final class HybridPregenMethods implements IrisToolbelt.PregenMethods {
    private final ServerShutdownState serverShutdown;
    private final Supplier<INMSBinding> nativeBinding;

    public HybridPregenMethods(ServerShutdownState serverShutdown, Supplier<INMSBinding> nativeBinding) {
        this.serverShutdown = serverShutdown;
        this.nativeBinding = nativeBinding;
    }

    @Override
    public PregeneratorMethod parallel(World world, int threads) {
        return new HybridPregenMethod(world, threads, serverShutdown, nativeBinding);
    }

    @Override
    public PregeneratorMethod strictSerial(World world) {
        return HybridPregenMethod.strictSerial(world, serverShutdown, nativeBinding);
    }
}
