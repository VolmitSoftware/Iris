package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.volmlib.util.mantle.runtime.Mantle;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterCavern;
import art.arcane.volmlib.util.matter.MatterSlice;
import art.arcane.volmlib.util.matter.slices.RawMatter;

/** The biomes that caverns of one column brought along. */
final class CavernBiomeColumn implements AutoCloseable {
    private final Engine engine;
    private final int x;
    private final int z;
    private boolean opened;
    private MantleChunk<Matter> chunk;
    private int height;
    private int section = -1;
    private MatterSlice<MatterCavern> caverns;
    private String key;
    private IrisBiome biome;

    CavernBiomeColumn(Engine engine, int x, int z) {
        this.engine = engine;
        this.x = x;
        this.z = z;
    }

    /** The highest height up from this one that has no biome either, or the height itself where one may be. */
    int lastLike(int y) {
        enter(y);
        return y >= height ? Integer.MAX_VALUE : caverns == null ? y | 15 : y;
    }

    IrisBiome biomeAt(int y) {
        enter(y);
        if (caverns == null) {
            return null;
        }
        MatterCavern cavern = caverns.get(x & 15, y & 15, z & 15);
        if (cavern == null || !hasBiome(cavern)) {
            return null;
        }
        if (!cavern.getCustomBiome().equals(key)) {
            key = cavern.getCustomBiome();
            biome = engine.getData().getBiomeLoader().load(key);
        }
        return biome;
    }

    private void enter(int y) {
        if (!opened) {
            open();
        }
        if (y >> 4 != section) {
            section = y >> 4;
            Matter matter = y >= height ? null : chunk.get(section);
            caverns = matter == null ? null : withBiomes(matter.getSlice(MatterCavern.class));
        }
    }

    private static MatterSlice<MatterCavern> withBiomes(MatterSlice<MatterCavern> slice) {
        return slice instanceof RawMatter<MatterCavern> stored && stored.isPalette()
                && !stored.palette().mayHold(CavernBiomeColumn::hasBiome) ? null : slice;
    }

    private static boolean hasBiome(MatterCavern cavern) {
        return cavern.getCustomBiome() != null && !cavern.getCustomBiome().isEmpty();
    }

    private void open() {
        Mantle<Matter> mantle = engine.getMantle().getMantle();
        int chunkX = x >> 4;
        int chunkZ = z >> 4;
        if (mantle.hasTectonicPlate(chunkX >> 5, chunkZ >> 5)) {
            chunk = mantle.useChunk(chunkX, chunkZ);
            height = mantle.getWorldHeight();
        }
        opened = true;
    }

    @Override
    public void close() {
        if (chunk != null) {
            chunk.release();
        }
    }
}
