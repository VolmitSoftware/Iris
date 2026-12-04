package art.arcane.iris.generation.stage;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisBiomePaletteLayer;
import art.arcane.iris.generation.block.BlockStates;
import art.arcane.iris.generation.decoration.IrisProceduralBlocks;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveAction;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveCell;
import art.arcane.iris.generation.mantle.CaveTerrainSnapshot;
import art.arcane.iris.generation.runtime.GenerationFailures;
import art.arcane.iris.generation.stage.IrisCarveModifier.CaveZone;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.volmlib.util.math.PowerOfTwoCoordinates;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.matter.MatterCavern;

import static art.arcane.iris.generation.stage.IrisCarveModifier.normalizeHydrologyWaterlogging;

/**
 * Lays the floor and ceiling palettes of one chunk's carved zones and settles the waterlogging of the blocks around
 * each zone. Zones come from the carved column masks, or from the wall cells a neighbouring chunk's carve left on this
 * chunk's boundary.
 */
final class CaveZonePainter {
    private static final int SUBMERGED_FLOOR_SUBSTRATE_DEPTH = 8;
    private static final int CAVE_LAYER_MAX_DEPTH = 3;

    private final Hunk<NativeBlockState> output;
    private final CaveTerrainSnapshot terrain;
    private final CaveBiomeLookup biomes;
    private final CaveInputs inputs;
    private final CaveLayerMemo layers;
    private final RNG rng;
    private final NativeBlockState air;

    CaveZonePainter(Hunk<NativeBlockState> output, CaveTerrainSnapshot terrain, CaveBiomeLookup biomes,
                    CaveLayerMemo layers, RNG rng, NativeBlockState air) {
        this.output = output;
        this.terrain = terrain;
        this.biomes = biomes;
        this.inputs = biomes.inputs();
        this.layers = layers;
        this.rng = rng;
        this.air = air;
    }

    void paintColumn(CarveColumnMask columnMask, int columnIndex) {
        if (columnMask == null || columnMask.isEmpty()) {
            return;
        }

        int firstHeight = columnMask.nextSetBit(0);
        if (firstHeight < 0) {
            return;
        }

        int localX = PowerOfTwoCoordinates.unpackLocal16X(columnIndex);
        int localZ = columnIndex & 15;
        int worldX = localX + PowerOfTwoCoordinates.chunkToBlock(inputs.chunkX);
        int worldZ = localZ + PowerOfTwoCoordinates.chunkToBlock(inputs.chunkZ);
        int height = inputs.height;
        layers.reset();
        int floor = firstHeight;
        while (floor >= 0 && floor <= height) {
            int end = columnMask.nextClearBit(floor) - 1;
            CaveZone zone = new CaveZone();
            zone.setFloor(floor);
            zone.setCeiling(Math.min(end, height));
            if (zone.isValid(height)) {
                paintZone(zone, localX, localZ, worldX, worldZ);
            }
            floor = columnMask.nextSetBit(end + 1);
        }
    }

    void paintBoundaryColumn(CarveColumnMask boundaryMask, CarveWallBuffer walls, int columnIndex) {
        int firstHeight = boundaryMask.nextSetBit(0);
        if (firstHeight < 0) {
            return;
        }

        int localX = PowerOfTwoCoordinates.unpackLocal16X(columnIndex);
        int localZ = columnIndex & 15;
        int worldX = localX + PowerOfTwoCoordinates.chunkToBlock(inputs.chunkX);
        int worldZ = localZ + PowerOfTwoCoordinates.chunkToBlock(inputs.chunkZ);
        layers.reset();
        int zoneFloor = firstHeight;
        int zoneCeiling = firstHeight;
        int y = boundaryMask.nextSetBit(firstHeight + 1);

        while (y >= 0) {
            if (y == zoneCeiling + 1) {
                zoneCeiling = y;
            } else {
                paintBoundaryZone(walls, localX, localZ, worldX, worldZ, zoneFloor, zoneCeiling);
                zoneFloor = y;
                zoneCeiling = y;
            }
            y = boundaryMask.nextSetBit(y + 1);
        }

        paintBoundaryZone(walls, localX, localZ, worldX, worldZ, zoneFloor, zoneCeiling);
    }

    void paintBoundaryZone(CarveWallBuffer walls, int localX, int localZ, int worldX, int worldZ, int zoneFloor,
                           int zoneCeiling) {
        IrisBiome floorBiome = biomes.cavernBiome(walls.get(localX, zoneFloor, localZ), worldX, zoneFloor, worldZ);
        IrisBiome ceilingBiome = biomes.cavernBiome(walls.get(localX, zoneCeiling, localZ), worldX, zoneCeiling, worldZ);
        if (floorBiome == null && ceilingBiome == null) {
            return;
        }

        if (floorBiome != null) {
            layFloor(floorBiome, localX, localZ, worldX, worldZ, zoneFloor);
        }

        if (ceilingBiome != null) {
            int worldMaxY = inputs.engine.getWorld().maxHeight() - inputs.engine.getWorld().minHeight();
            layCeiling(ceilingBiome, localX, localZ, worldX, worldZ, zoneCeiling, worldMaxY);
        }
    }

    private void paintZone(CaveZone zone, int localX, int localZ, int worldX, int worldZ) {
        int maxY = output.getHeight();

        if (zone.getCeiling() + 1 < maxY && BlockStates.isDecorant(output.getRaw(localX, zone.getCeiling() + 1, localZ))) {
            output.setRaw(localX, zone.getCeiling() + 1, localZ, air);
        }

        if (BlockStates.isDecorant(output.getRaw(localX, zone.getCeiling(), localZ))) {
            output.setRaw(localX, zone.getCeiling(), localZ, air);
        }

        IrisBiome floorBiome = biomes.boundaryBiome(terrain, localX, zone.getFloor(), localZ, worldX, worldZ);
        IrisBiome ceilingBiome = biomes.boundaryBiome(terrain, localX, zone.getCeiling(), localZ, worldX, worldZ);
        if (floorBiome == null && ceilingBiome == null) {
            normalizeWaterlogging(zone, localX, localZ, worldX, worldZ);
            return;
        }

        if (floorBiome != null) {
            layFloor(floorBiome, localX, localZ, worldX, worldZ, zone.getFloor());
        }

        if (ceilingBiome != null) {
            layCeiling(ceilingBiome, localX, localZ, worldX, worldZ, zone.getCeiling(), maxY);
        }

        normalizeWaterlogging(zone, localX, localZ, worldX, worldZ);
    }

    private void layFloor(IrisBiome biome, int localX, int localZ, int worldX, int worldZ, int floorY) {
        HydrologyCaveCell floorHydrology = terrain.hydrology(localX, floorY, localZ);
        KList<NativeBlockState> floorBlocks = floorLayers(biome, worldX, worldZ, floorY);
        for (int i = 0; i < floorY - 1; i++) {
            if (!floorBlocks.hasIndex(i)) {
                break;
            }
            int y = floorY - i - 1;
            HydrologyCaveCell hydrology = terrain.hydrology(localX, y, localZ);
            if (hydrology != null && hydrology.action() != HydrologyCaveAction.SEAL_GUARD) {
                continue;
            }
            NativeBlockState block = resolveSubmergedCaveFloorLayer(
                    output, localX, y, localZ, floorBlocks.get(i), floorHydrology);
            NativeBlockState existing = output.getRaw(localX, y, localZ);
            if (!BlockStates.isSolid(existing)
                    || !canReplaceHydrologyGuard(hydrology, block)
                    || !canReplaceCaveFloorLayer(output, localX, y, localZ, block)) {
                continue;
            }
            if (BlockStates.isOre(existing)) {
                output.setRaw(localX, y, localZ, BlockStates.toDeepSlateOre(existing, block));
                continue;
            }
            output.setRaw(localX, y, localZ, block);
        }
    }

    private void layCeiling(IrisBiome biome, int localX, int localZ, int worldX, int worldZ, int ceilingY, int limitY) {
        KList<NativeBlockState> ceilingBlocks = ceilingLayers(biome, worldX, worldZ, ceilingY);
        for (int i = 0; i < ceilingBlocks.size(); i++) {
            int y = ceilingY + i + 1;
            if (y >= limitY) {
                break;
            }
            HydrologyCaveCell hydrology = terrain.hydrology(localX, y, localZ);
            if (hydrology != null && hydrology.action() != HydrologyCaveAction.SEAL_GUARD) {
                continue;
            }
            NativeBlockState block = ceilingBlocks.get(i);
            NativeBlockState existing = output.getRaw(localX, y, localZ);
            if (!BlockStates.isSolid(existing) || !canReplaceHydrologyGuard(hydrology, block)) {
                continue;
            }
            if (BlockStates.isOre(existing)) {
                output.setRaw(localX, y, localZ, BlockStates.toDeepSlateOre(existing, block));
                continue;
            }
            output.setRaw(localX, y, localZ, block);
        }
    }

    private KList<NativeBlockState> floorLayers(IrisBiome biome, int worldX, int worldZ, int floorY) {
        if (!hasHeightFreeFloorLayers(biome)) {
            return biome.generateLayers(inputs.dimension, worldX, worldZ, rng, CAVE_LAYER_MAX_DEPTH, floorY, inputs.runtime, inputs.complex);
        }
        KList<NativeBlockState> remembered = layers.floor(biome);
        if (remembered != null) {
            return remembered;
        }
        KList<NativeBlockState> blocks = biome.generateLayers(inputs.dimension, worldX, worldZ, rng, CAVE_LAYER_MAX_DEPTH, floorY, inputs.runtime, inputs.complex);
        layers.rememberFloor(biome, blocks);
        return blocks;
    }

    private KList<NativeBlockState> ceilingLayers(IrisBiome biome, int worldX, int worldZ, int ceilingY) {
        KList<NativeBlockState> remembered = layers.ceiling(biome);
        if (remembered != null) {
            return remembered;
        }
        KList<NativeBlockState> blocks = biome.generateCeilingLayers(inputs.dimension, worldX, worldZ, rng, CAVE_LAYER_MAX_DEPTH, ceilingY, inputs.runtime, inputs.complex);
        layers.rememberCeiling(biome, blocks);
        return blocks;
    }

    static boolean hasHeightFreeFloorLayers(IrisBiome biome) {
        if (biome.isLockLayers()) {
            return false;
        }
        KList<IrisBiomePaletteLayer> layers = biome.getLayers();
        for (int index = 0; index < layers.size(); index++) {
            if (!layers.get(index).getSlopeCondition().isDefault()) {
                return false;
            }
        }
        return true;
    }

    void normalizeWaterlogging(CaveZone zone, int localX, int localZ, int worldX, int worldZ) {
        if (!terrain.hasHydrology()) {
            return;
        }
        int minimumY = Math.max(0, zone.getFloor() - 1);
        int maximumY = Math.min(output.getHeight() - 1, zone.getCeiling() + 1);
        for (int y = minimumY; y <= maximumY; y++) {
            HydrologyCaveCell hydrology = terrain.hydrology(localX, y, localZ);
            if (hydrology == null) {
                continue;
            }
            MatterCavern baseline = terrain.cavern(localX, y, localZ);
            NativeBlockState current = output.getRaw(localX, y, localZ);
            NativeBlockState columnFluid = hydrology.isWet()
                    ? inputs.complex.resolveCaveCellFluid(hydrology.fluidProfileKey(), worldX, worldZ)
                    : null;
            try {
                NativeBlockState normalized = normalizeHydrologyWaterlogging(
                        current,
                        baseline,
                        hydrology,
                        columnFluid
                );
                if (normalized != current) {
                    output.setRaw(localX, y, localZ, normalized);
                }
            } catch (Exception e) {
                GenerationFailures.skipPlacement(e, "waterlogging", current == null ? "null" : current.key(), worldX, y, worldZ, "none");
            }
        }
    }

    static boolean canReplaceHydrologyGuard(HydrologyCaveCell hydrology, NativeBlockState layer) {
        if (hydrology == null || hydrology.action() != HydrologyCaveAction.SEAL_GUARD) {
            return true;
        }
        return layer != null
                && BlockStates.isSolid(layer)
                && !BlockStates.isFluid(layer)
                && !IrisProceduralBlocks.isGravityAffected(layer);
    }

    static boolean canReplaceCaveFloorLayer(Hunk<NativeBlockState> output, int x, int y, int z, NativeBlockState layer) {
        return !IrisProceduralBlocks.isGravityAffected(layer) || y > 0 && BlockStates.isSolid(output.getRaw(x, y - 1, z));
    }

    static NativeBlockState resolveSubmergedCaveFloorLayer(
            Hunk<NativeBlockState> output,
            int x,
            int y,
            int z,
            NativeBlockState layer,
            HydrologyCaveCell hydrologyAbove
    ) {
        if (hydrologyAbove == null || !hydrologyAbove.isWet() || !isVegetatedHydrologyBed(layer)) {
            return layer;
        }
        int minimumY = Math.max(0, y - SUBMERGED_FLOOR_SUBSTRATE_DEPTH);
        for (int substrateY = y - 1; substrateY >= minimumY; substrateY--) {
            NativeBlockState substrate = output.getRaw(x, substrateY, z);
            if (BlockStates.isSolid(substrate)
                    && !BlockStates.isFluid(substrate)
                    && !isVegetatedHydrologyBed(substrate)
                    && !IrisProceduralBlocks.isGravityAffected(substrate)) {
                return substrate;
            }
        }
        return layer;
    }

    private static boolean isVegetatedHydrologyBed(NativeBlockState state) {
        if (state == null) {
            return false;
        }
        String key = IrisProceduralBlocks.materialKey(state);
        return key.equals("minecraft:grass_block") || key.equals("minecraft:moss_block");
    }
}
