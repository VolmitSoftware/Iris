package art.arcane.iris.modded.command;

import art.arcane.volmlib.nativelib.minecraft26_2.modded.ModdedPlatformWorld;

final class RegenerationSections {
    private RegenerationSections() {}

    static Runnable capture(ModdedPlatformWorld world, int x, int z) {
        var chunk = world.level().getChunk(x, z);
        // This version has no section copy constructor. Save the block palette and
        // the biome container that fillBiomesFromNoise replaces during the write.
        var restores = new java.util.ArrayList<Runnable>();
        for (var section : chunk.getSections()) {
            var states = section.getStates().copy();
            var biomes = section.getBiomes();
            restores.add(() -> {
                section.acquire();
                try {
                    for (int dx = 0; dx < 16; dx++) {
                        for (int dy = 0; dy < 16; dy++) {
                            for (int dz = 0; dz < 16; dz++) {
                                section.setBlockState(dx, dy, dz, states.get(dx, dy, dz), false);
                            }
                        }
                    }
                } finally {
                    section.release();
                }
                section.fillBiomesFromNoise((dx, dy, dz, sampler) -> biomes.get(dx, dy, dz), null, 0, 0, 0);
            });
        }
        return () -> {
            restores.forEach(Runnable::run);
            chunk.setUnsaved(true);
        };
    }
}
