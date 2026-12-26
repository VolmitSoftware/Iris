package art.arcane.iris.probe;

import art.arcane.iris.generation.datapack.terrain.LandColumn;
import art.arcane.iris.generation.land.Land;
import art.arcane.iris.generation.land.LandPlan;
import art.arcane.iris.generation.land.LandRuntime;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.probe.LandWorld.Area;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.structure.StructureStart;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.function.BiPredicate;
import java.util.function.IntBinaryOperator;
import java.util.function.Predicate;

/** Places at the border of the two lands of a {@link LandWorld}, the nearest to the middle of the world first. */
final class LandWorldPlaces {
    private static final int STEP = 12;
    private static final int REACH = 48;
    private static final int CHUNKS = 200;
    private static final int TRIES = 200;
    private static final int VILLAGE_CHUNKS = 3;

    private final LandWorld world;

    LandWorldPlaces(LandWorld world) {
        this.world = world;
    }

    /** What lies around a place, in columns {@value #STEP} blocks apart. */
    private static final class Around {
        private int irisDry;
        private int irisSea;
        private int irisRiver;
        private int landDry;
        private int landWet;
        private int landRiver;
    }

    /** Both sides dry. */
    Area dry(int side) {
        return dry(side, List.of());
    }

    /** @param known places to stay away from */
    Area dry(int side, List<Area> known) {
        return find(side, known, around -> around.irisDry >= 25 && around.landDry >= 25 && around.irisSea + around.irisRiver + around.landWet == 0);
    }

    /** Both sides with a sea and with ground above it. */
    Area coast(int side) {
        return find(side, around -> around.irisSea >= 8 && around.irisDry >= 8 && around.landWet - around.landRiver >= 8 && around.landDry >= 8);
    }

    /** Water that Iris leads through high ground. */
    Area irisRiver(int side) {
        return find(side, around -> around.irisRiver >= 2 && around.irisSea == 0 && around.landDry >= 20);
    }

    /** A river of the land that ends at dry ground of Iris. */
    Area landRiver(int side) {
        return find(side, List.of(), this::hasLandRiver, around -> around.landRiver >= 3 && around.irisDry >= 15);
    }

    /**
     * Where two countries touch.
     *
     * @param first  the dimension of a land, or null for Iris
     * @param second another dimension
     */
    Area between(int side, String first, String second) {
        int[] found = search((chunkX, chunkZ) -> {
            int[] columns = new int[2];
            for (int x = chunkX * 16 - REACH; world.land().plan().reach(chunkX, chunkZ) == LandPlan.Reach.MIXED && x <= chunkX * 16 + REACH; x += STEP) {
                for (int z = chunkZ * 16 - REACH; z <= chunkZ * 16 + REACH; z += STEP) {
                    int owner = world.owner(x, z);
                    String land = owner == LandPlan.IRIS ? null : world.land().lands().get(owner).dimension();
                    columns[0] += Objects.equals(land, first) ? 1 : 0;
                    columns[1] += Objects.equals(land, second) ? 1 : 0;
                }
            }
            return Math.min(columns[0], columns[1]) >= 30 ? 1 : 0;
        });
        return new Area(found[0] - side / 2, found[1] - side / 2, side);
    }

    /** Around a village at most some chunks from the border. */
    Area village(int side) {
        StructureStart village = nearestVillage();
        BlockPos middle = village.getBoundingBox().getCenter();
        return Area.around(middle.getX(), middle.getZ(), side);
    }

    StructureStart nearestVillage() {
        StructureStart[] found = new StructureStart[1];
        search((chunkX, chunkZ) -> {
            if (world.isLand(chunkX * 16 + 8, chunkZ * 16 + 8) && isNearBorder(chunkX, chunkZ, 2 * VILLAGE_CHUNKS)) {
                found[0] = world.stages().starts(chunkX, chunkZ).stream().filter(start -> world.stages().name(start).contains("village")).filter(start -> {
                    BlockPos middle = start.getBoundingBox().getCenter();
                    return isNearBorder(middle.getX() >> 4, middle.getZ() >> 4, VILLAGE_CHUNKS);
                }).findFirst().orElse(null);
            }
            return found[0] == null ? 0 : 1;
        });
        return found[0];
    }

    private boolean isNearBorder(int chunkX, int chunkZ, int chunks) {
        for (int x = -chunks; x <= chunks; x++) {
            for (int z = -chunks; z <= chunks; z++) {
                if (world.land().plan().reach(chunkX + x, chunkZ + z) == LandPlan.Reach.MIXED) {
                    return true;
                }
            }
        }
        return false;
    }

    private Area find(int side, Predicate<Around> wanted) {
        return find(side, List.of(), wanted);
    }

    /** Whether the river biome of the land is in a chunk. */
    private boolean hasLandRiver(int chunkX, int chunkZ) {
        LandRuntime runtime = world.land();
        for (int column = 0; column < 16; column++) {
            int x = chunkX * 16 + column % 4 * 4;
            int z = chunkZ * 16 + column / 4 * 4;
            int owner = world.owner(x, z);
            if (owner != LandPlan.IRIS) {
                Land land = runtime.lands().get(owner);
                if (land.source().biomes().get(runtime.biome(land, x, land.source().seaLevel(), z)).id().endsWith("river")) {
                    return true;
                }
            }
        }
        return false;
    }

    /** How many of the columns with a river of Iris lie how far from a land, in steps of 32 blocks. */
    String irisRivers(int blocks) {
        Engine engine = world.engine();
        int[] rivers = new int[blocks / 32 + 1];
        int[] all = new int[rivers.length];
        for (int x = -blocks * 4; x < blocks * 4; x += 16) {
            for (int z = -blocks * 4; z < blocks * 4; z += 16) {
                if (!world.isLand(x, z)) {
                    int far = Math.min(Math.abs(world.land().plan().distance(x, z)), blocks) / 32;
                    all[far]++;
                    rivers[far] += engine.getHeight(x, z, false) > engine.getHeight(x, z, true)
                            && engine.getComplex().naturalTrueHeight(x, z) > engine.getDimension().getFluidHeight() + 1 ? 1 : 0;
                }
            }
        }
        return Arrays.toString(rivers) + " of " + Arrays.toString(all);
    }

    private Area find(int side, List<Area> known, Predicate<Around> wanted) {
        return find(side, known, (chunkX, chunkZ) -> true, wanted);
    }

    /** @param first asked before all others, because it is cheap */
    private Area find(int side, List<Area> known, BiPredicate<Integer, Integer> first, Predicate<Around> wanted) {
        LandPlan plan = world.land().plan();
        int[] tries = new int[1];
        int[] found = search((chunkX, chunkZ) -> {
            if (Math.floorMod(chunkX, 3) + Math.floorMod(chunkZ, 3) != 0 || plan.reach(chunkX, chunkZ) != LandPlan.Reach.MIXED
                    || known.stream().anyMatch(area -> Math.abs(area.chunkX() + side / 2 - chunkX) < side && Math.abs(area.chunkZ() + side / 2 - chunkZ) < side) || !first.test(chunkX, chunkZ)) {
                return 0;
            }
            if (tries[0]++ == TRIES) {
                throw new AssertionError("No such place at " + TRIES + " places of the border");
            }
            return wanted.test(around(chunkX * 16 + 8, chunkZ * 16 + 8)) ? 1 : 0;
        });
        return new Area(found[0] - side / 2, found[1] - side / 2, side);
    }

    /** @param test not 0 for the place that is wanted */
    private static int[] search(IntBinaryOperator test) {
        for (int ring = 0; ring < CHUNKS; ring++) {
            for (int x = -ring; x <= ring; x++) {
                for (int z = -ring; z <= ring; z += Math.abs(x) == ring ? 1 : Math.max(1, 2 * ring)) {
                    if (test.applyAsInt(x, z) != 0) {
                        return new int[]{x, z};
                    }
                }
            }
        }
        throw new AssertionError("No such place within " + CHUNKS + " chunks");
    }

    private Around around(int blockX, int blockZ) {
        Around around = new Around();
        Engine engine = world.engine();
        LandRuntime runtime = world.land();
        int sea = engine.getDimension().getFluidHeight();
        for (int x = blockX - REACH; x <= blockX + REACH; x += STEP) {
            for (int z = blockZ - REACH; z <= blockZ + REACH; z += STEP) {
                int owner = runtime.plan().owner(x, z);
                if (owner != LandPlan.IRIS) {
                    Land land = runtime.lands().get(owner);
                    LandColumn column = runtime.column(land, x, z);
                    boolean isWet = column.surface() > column.floor();
                    boolean isRiver = isWet && land.source().biomes().get(runtime.biome(land, x, land.source().seaLevel(), z)).id().endsWith("river");
                    around.landWet += isWet ? 1 : 0;
                    around.landRiver += isRiver ? 1 : 0;
                    around.landDry += isWet ? 0 : 1;
                } else if (engine.getHeight(x, z, false) > engine.getHeight(x, z, true)) {
                    boolean isSea = engine.getComplex().naturalTrueHeight(x, z) <= sea + 1;
                    around.irisSea += isSea ? 1 : 0;
                    around.irisRiver += isSea ? 0 : 1;
                } else {
                    around.irisDry++;
                }
            }
        }
        return around;
    }
}
