package art.arcane.iris.structure.object;

import art.arcane.iris.generation.geometry.WorldHeights;

/** Everything object placement asks of the world it writes into. */
public interface PlacementWorld extends WorldHeights, TerrainSurface, WaterSurface, NativeStructureFootprints, PlacementPack {
}
