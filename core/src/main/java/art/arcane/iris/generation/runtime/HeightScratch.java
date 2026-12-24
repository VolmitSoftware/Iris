package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.noise.TerrainBatchScratch;

/** Everything one height sample or batch writes to on its way. A nested sample borrows its own. */
final class HeightScratch {
    static final ScratchPool<HeightScratch> POOL = new ScratchPool<>(HeightScratch::new);

    final TerrainBatchScratch noise = new TerrainBatchScratch();
    final BoundsBlend blend = new BoundsBlend();
    final ColumnBounds column = new ColumnBounds();
    final BatchBounds columns = new BatchBounds();
}
