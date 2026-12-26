package art.arcane.iris.structure.placement;

import art.arcane.iris.generation.mantle.ObjectTerrainSampler;
import art.arcane.iris.generation.stage.IrisTerrainNormalActuator;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.nativelib.terrain.structure.StructureStrata;

/** A column of a datapack's land whose ground a structure moves. The soil goes along, the rock under it stays. */
final class LandStrata implements StructureStrata.Column {
    private static final int SOIL_LAYERS = 8;
    private static final int LARGEST_CAVE = 64;

    private final ObjectTerrainSampler terrain;
    private final int x;
    private final int z;
    private final int surface;
    private final int offsetY;
    private final boolean submerged;
    private final NativeBlockState[] soil = new NativeBlockState[SOIL_LAYERS];
    private final NativeBlockState rock;

    /**
     * @param ground    the height of the land's own ground, counted from the bottom of the world like the surface
     * @param offsetY   the bottom of the world
     * @param emptyRock what a column without any ground is made of
     */
    LandStrata(ObjectTerrainSampler terrain, int x, int z, int ground, int surface, int offsetY, boolean submerged, NativeBlockState emptyRock) {
        this.terrain = terrain;
        this.x = x;
        this.z = z;
        this.surface = surface;
        this.offsetY = offsetY;
        this.submerged = submerged;
        NativeBlockState below = null;
        for (int depth = SOIL_LAYERS; below == null && depth < SOIL_LAYERS + LARGEST_CAVE; depth++) {
            below = solid(ground - depth);
        }
        rock = below == null ? emptyRock : below;
        below = rock;
        for (int depth = SOIL_LAYERS - 1; depth >= 0; depth--) {
            NativeBlockState own = solid(ground - depth);
            below = own == null ? below : own;
            soil[depth] = below;
        }
    }

    private NativeBlockState solid(int y) {
        NativeBlockState block = terrain.block(x, y, z, false, false);
        return block == null || !block.isSolid() ? null : block;
    }

    @Override
    public NativeBlockState block(int y) {
        int depth = surface - (y - offsetY);
        if (depth >= 0 && depth < SOIL_LAYERS) {
            return submerged ? IrisTerrainNormalActuator.submergedSoil(soil[depth]) : soil[depth];
        }
        NativeBlockState own = depth < 0 ? null : solid(y - offsetY);
        return own == null ? rock : own;
    }

    @Override
    public int soilDepth() {
        int depth = 0;
        while (depth < SOIL_LAYERS && soil[depth] != rock) {
            depth++;
        }
        return depth;
    }
}
