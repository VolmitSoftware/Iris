package art.arcane.iris.structure.object;

import art.arcane.iris.structure.placement.PlacedObject;
import org.jetbrains.annotations.Nullable;
import art.arcane.iris.generation.geometry.WorldHeights;

/** Everything object placement asks of the world it writes into. */
public interface PlacementWorld extends WorldHeights, TerrainSurface, WaterSurface, NativeStructureFootprints, PlacementPack {
    /** The placed object a mantle placement marker names, or null when the marker names none. */
    PlacedObject resolveObjectPlacementMarker(int x, int z, @Nullable String marker);
}
