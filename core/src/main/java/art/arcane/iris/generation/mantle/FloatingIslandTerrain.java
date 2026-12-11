package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.biome.FloatingIslandBoundarySampler;
import art.arcane.iris.generation.biome.FloatingIslandSample;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.cache.Cache;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.generation.stage.FloatingIslandColumnPainter;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import org.jetbrains.annotations.Nullable;

/** Island blocks for object placement, painted by the same code as the terrain stage, one column at a time. */
final class FloatingIslandTerrain implements IslandObjectPlacer.IslandTerrain {
    private final FloatingIslandColumnPainter painter;
    private final FloatingIslandBoundarySampler boundarySampler;
    private final PackRuntime runtime;
    private final int height;
    private final Long2ObjectOpenHashMap<Column> columns = new Long2ObjectOpenHashMap<>();

    FloatingIslandTerrain(FloatingIslandColumnPainter painter, FloatingIslandBoundarySampler boundarySampler,
                          PackRuntime runtime, int height) {
        this.painter = painter;
        this.boundarySampler = boundarySampler;
        this.runtime = runtime;
        this.height = height;
    }

    @Override
    public @Nullable NativeBlockState block(FloatingIslandSample sample, int x, int y, int z) {
        int index = y - sample.islandBaseY;
        if (index < 0 || index >= sample.solidMask.length) {
            return null;
        }
        long key = Cache.key(x, z);
        Column column = columns.get(key);
        if (column == null || column.sample != sample) {
            column = paint(sample, x, z);
            columns.put(key, column);
        }
        return column.blocks[index];
    }

    private Column paint(FloatingIslandSample sample, int x, int z) {
        NativeBlockState[] blocks = new NativeBlockState[sample.solidMask.length];
        IrisBiome parent = boundarySampler.parent(x, z);
        if (parent != null) {
            painter.paint(parent, sample, x, z, height, runtime, (y, block) -> blocks[y - sample.islandBaseY] = block);
        }
        return new Column(sample, blocks);
    }

    private record Column(FloatingIslandSample sample, NativeBlockState[] blocks) {
    }
}
