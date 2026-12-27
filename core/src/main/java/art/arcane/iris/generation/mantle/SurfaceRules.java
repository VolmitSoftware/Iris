package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.decoration.ObjectHost;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.UpperDimensionContext;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The separated surface placements of every chunk.
 *
 * @param upper the dimension above whose placements count, or null for the ground
 */
record SurfaceRules(IrisComplex complex, IrisData data, @Nullable UpperDimensionContext upper) implements ObjectSeparation.ChunkPlacements {
    @Override
    public List<IrisObjectPlacement> at(int chunkX, int chunkZ) {
        if (!complex.allowsNewGenerationChunk(chunkX, chunkZ)) {
            return List.of();
        }
        List<IrisObjectPlacement> placements = new ArrayList<>();
        for (ObjectSide side : sides(chunkX, chunkZ)) {
            placements.addAll(of(side));
        }
        return placements;
    }

    @Override
    public boolean allows(int chunkX, int chunkZ, IrisObjectPlacement placement, int x, int z) {
        List<ObjectSide> sides = sides(chunkX, chunkZ);
        return sides.size() == 1 || sides.stream().anyMatch(side -> side.holds(x, z)
                && of(side).stream().anyMatch(own -> own == placement));
    }

    private List<ObjectSide> sides(int chunkX, int chunkZ) {
        return ObjectSide.of(upper == null ? complex.getLand() : null, chunkX, chunkZ);
    }

    private List<IrisObjectPlacement> of(ObjectSide side) {
        IrisBiome biome = upper == null ? complex.getTrueBiomeStream().get(side.x(), side.z()) : upper.getUpperBiome(side.x(), side.z());
        IrisRegion region = upper == null ? complex.getRegionStream().get(side.x(), side.z()) : upper.getUpperRegion(side.x(), side.z());
        List<IrisObjectPlacement> placements = new ArrayList<>();
        for (PlacementList list : PlacementList.values()) {
            for (ObjectHost host : Arrays.asList(biome, region)) {
                if (host != null) {
                    addSeparated(placements, list.surface(host));
                }
            }
        }
        return placements;
    }

    private void addSeparated(List<IrisObjectPlacement> placements, List<IrisObjectPlacement> surface) {
        for (IrisObjectPlacement placement : surface) {
            if (placement.isSeparated() && !placement.isCompatExcluded(data)) {
                placements.add(placement);
            }
        }
    }
}
