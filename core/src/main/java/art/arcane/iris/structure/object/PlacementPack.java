package art.arcane.iris.structure.object;

import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.generation.runtime.SeedManager;

/** The pack runtime and seeds a placement draws its content and randomness from. */
public interface PlacementPack {
    /** The runtime objects derived from the pack, or null while no runtime is active. */
    PackRuntime getPackRuntime();

    SeedManager getSeedManager();
}
