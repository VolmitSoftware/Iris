package art.arcane.iris.generation.decoration;

import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.RNG;


final class IrisSugarCane {
    private static final int[][] NEIGHBORS = {{-1, 0}, {1, 0}, {0, -1}, {0, 1}};

    private IrisSugarCane() {
    }

    static boolean isSugarCane(NativeBlockState state) {
        if (state == null) {
            return false;
        }
        String key = state.key();
        return key != null && (key.equals("minecraft:sugar_cane") || key.startsWith("minecraft:sugar_cane["));
    }

    static boolean canPlace(NativeBlockState block, DecorationColumn column, int y, Engine engine) {
        if (!isSugarCane(block)) {
            return true;
        }
        if (y <= 0 || y >= column.height()) {
            return false;
        }
        if (!isFreeSpotOnSupport(block, column.get(y - 1), column.get(y))) {
            return false;
        }
        int baseY = caneBaseY(column, y - 1);
        NativeBlockState base = column.get(baseY);
        if (base == null || isSugarCane(base) || !block.canPlaceOnto(base)) {
            return false;
        }
        return hasWaterBeside(column, baseY, engine);
    }

    private static boolean isFreeSpotOnSupport(NativeBlockState block, NativeBlockState support,
                                               NativeBlockState target) {
        return support != null && block.canPlaceOnto(support) && (target == null || target.isAir());
    }

    private static int caneBaseY(DecorationColumn column, int supportY) {
        int baseY = supportY;
        NativeBlockState support = column.get(baseY);
        while (isSugarCane(support) && baseY > 0) {
            support = column.get(--baseY);
        }
        return baseY;
    }

    private static boolean hasWaterBeside(DecorationColumn column, int baseY, Engine engine) {
        Hunk<NativeBlockState> data = column.output();
        for (int[] offset : NEIGHBORS) {
            int adjacentX = column.localX() + offset[0];
            int adjacentZ = column.localZ() + offset[1];
            if (adjacentX >= 0 && adjacentX < data.getWidth()
                    && adjacentZ >= 0 && adjacentZ < data.getDepth()) {
                if (supportsAdjacent(data.get(adjacentX, baseY, adjacentZ))) {
                    return true;
                }
            } else if (engine != null
                    && plannedWater(engine, column.worldX() + offset[0], baseY, column.worldZ() + offset[1])) {
                return true;
            }
        }
        return false;
    }

    static boolean supportsAdjacent(NativeBlockState state) {
        if (state == null) {
            return false;
        }
        String key = state.key();
        return state.isWater() || state.isWaterLogged() || key != null
                && (key.equals("minecraft:frosted_ice") || key.startsWith("minecraft:frosted_ice["));
    }

    private static boolean plannedWater(Engine engine, int x, int y, int z) {
        IrisComplex complex = engine.getComplex();
        int terrainHeight = (int) Math.round(complex.getHeightStream().getDouble(x, z));
        int fluidHeight = (int) Math.round(complex.getWaterHeadStream().getDouble(x, z));
        if (y <= terrainHeight || y > fluidHeight) {
            return false;
        }
        if (complex.getWaterRoleStream().get(x, z).wet()) {
            return supportsAdjacent(complex.resolveWaterFluid(x, z));
        }
        IrisBiome biome = complex.getTrueBiomeStream().get(x, z);
        KList<NativeBlockState> layers = biome.generateSeaLayers(x, z,
                new RNG(engine.getSeedManager().getTerrain()), fluidHeight - terrainHeight, PackRuntime.of(engine));
        int depth = fluidHeight - y;
        return supportsAdjacent(layers.hasIndex(depth) ? layers.get(depth) : complex.resolveSeaFluid(x, z));
    }
}
