package art.arcane.iris.world.pregen;

import art.arcane.iris.world.IrisToolbelt;
import org.bukkit.World;

/** Pregenerates Bukkit worlds with the hybrid method: async chunk requests where the server allows them. */
public final class HybridPregenMethods implements IrisToolbelt.PregenMethods {
    @Override
    public PregeneratorMethod parallel(World world, int threads) {
        return new HybridPregenMethod(world, threads);
    }

    @Override
    public PregeneratorMethod strictSerial(World world) {
        return HybridPregenMethod.strictSerial(world);
    }
}
