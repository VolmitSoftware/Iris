package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.cave.IrisCave;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.iris.generation.context.IrisContext;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisEngineMantle;
import art.arcane.iris.generation.subterrain.SubterrainPosition;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.mantle.runtime.MantleHooks;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterCavern;

import java.util.BitSet;

/** A single search owns this carving pass. It never publishes the sampled chunks. */
public final class CaveProbe {
    private final Object source;
    private final MantleCarvingComponent layer;
    private final BitSet cells = new BitSet();

    public CaveProbe(Engine engine, IrisCave cave) {
        source = cave.shaped() ? cave : cave.noise();
        layer = new MantleCarvingComponent(engine.getMantle(), false, this);
    }

    // Later writes win, just as they do in the mantle. In particular a shape can overwrite a noise pass.
    void record(Object design, int x, int y, int z) {
        cells.set((y << 8) | (x << 4) | z, design == source);
    }

    public record Match(SubterrainPosition position, BitSet openings, int bottom) {
        public boolean contains(int x, int worldY, int z) {
            return x >> 4 == position.x() >> 4 && z >> 4 == position.z() >> 4 && worldY >= bottom
                    && openings.get(((worldY - bottom) << 8) | ((x & 15) << 4) | (z & 15));
        }
    }

    public Match sample(Engine engine, long session, int cx, int cz) {
        cells.clear();
        int ox = cx << 4, oz = cz << 4;
        var em = engine.getMantle();
        var context = new ChunkContext(ox, oz, engine.getComplex(), session, false, ChunkContext.PrefillPlan.NONE, null);
        var chunk = new MantleChunk<Matter>((engine.getHeight() + 15) >> 4, cx, cz,
                IrisEngineMantle.createRuntimeDataAdapter(engine.getData()), MantleHooks.NONE);
        try (var ignored = IrisContext.open(engine, session, context);
             var writer = MantleWriter.around(em, em.getMantle(), chunk, cx, cz, 0)) {
            layer.generateLayer(writer, cx, cz, context);
            return openings(chunk, ox, oz, engine.getMinHeight());
        }
    }

    private Match openings(MantleChunk<Matter> chunk, int ox, int oz, int bottom) {
        BitSet openings = new BitSet();
        SubterrainPosition best = null;
        int bestHeight = 1;
        for (int index = cells.nextSetBit(256); index >= 0; index = cells.nextSetBit(index + 1)) {
            if (!cells.get(index + 256)) continue;
            int x = ox + ((index >> 4) & 15), z = oz + (index & 15), y = index >> 8;
            var below = TerrainMatterView.getComposedCavern(chunk, x, y - 1, z);
            if (below != null && below.isCavern()) continue;
            int height = 0;
            while (cells.get(index + (height << 8)) && dry(TerrainMatterView.getComposedCavern(chunk, x, y + height, z))) {
                height++;
            }
            if (height < 2) continue;
            // Decoration may raise the actual floor. Keep the headroom mask for the live landing check.
            for (int dy = 0; dy < height - 1; dy++) openings.set(index + (dy << 8));
            if (height > bestHeight) {
                bestHeight = height;
                best = new SubterrainPosition(x, bottom + y, z);
            }
        }
        return best == null ? null : new Match(best, openings, bottom);
    }

    private static boolean dry(MatterCavern cell) {
        return cell != null && cell.isCavern() && (cell.isAir() || cell.getLiquid() == 3);
    }
}
