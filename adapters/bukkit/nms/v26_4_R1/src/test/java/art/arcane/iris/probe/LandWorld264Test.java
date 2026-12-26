package art.arcane.iris.probe;

import art.arcane.iris.generation.datapack.terrain.LandBlocks;
import art.arcane.iris.generation.land.Land;
import art.arcane.iris.generation.land.LandPlan;
import art.arcane.iris.generation.land.LandRuntime;
import art.arcane.iris.probe.LandWorld.Area;
import art.arcane.iris.probe.LandWorld.Column;
import art.arcane.volmlib.nativelib.terrain.NativePlacementFailures;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.VegetationBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ForkJoinPool;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** One piece of a world with a village of Minecraft's own overworld at the border to Iris, made and decorated as on a server. */
public final class LandWorld264Test {
    @ClassRule
    public static final PaperRegistryIsolation registryIsolation = new PaperRegistryIsolation();

    private static final long SEED = 264L;
    private static final int SIDE = 9;
    private static final int SHUFFLED = 25;
    private static final int THREADS = 4;
    private static final int WIDTH = 16;
    private static final int HIGH_STEP = 4;
    /** How far a hut of the sample pack levels the ground around its middle. */
    private static final int HUT_SITE = 24;
    private static final int[] SIDES_X = {1, 0, -1, 0};
    private static final int[] SIDES_Z = {0, 1, 0, -1};

    private static final List<String> failures = Collections.synchronizedList(new ArrayList<>());
    private static final Map<ChunkPos, Integer> shuffled = new ConcurrentHashMap<>();
    private static LandGame game;
    private static LandWorld world;
    private static StructureStart village;
    private static Area area;
    private static List<BlockPos> huts;

    @BeforeClass
    public static void make() throws Exception {
        game = LandGame.of(Map.of());
        try (LandWorld other = new LandWorld(game, LandWorld.MEETING, SEED)) {
            area = new LandWorldPlaces(other).village(SIDE);
            List<ChunkPos> chunks = new ArrayList<>();
            for (int chunk = 0; chunk < SIDE * SIDE; chunk++) {
                chunks.add(new ChunkPos(area.chunkX() + chunk / SIDE, area.chunkZ() + chunk % SIDE));
            }
            Collections.shuffle(chunks, new Random(5L));
            chunks.sort(Comparator.comparing(chunk -> other.land().plan().reach(chunk.x(), chunk.z()) != LandPlan.Reach.MIXED));
            chunks.subList(SHUFFLED, chunks.size()).clear();
            try (ForkJoinPool pool = new ForkJoinPool(THREADS)) {
                pool.submit(() -> chunks.parallelStream().forEach(chunk -> shuffled.put(chunk, LandWorld.hash(other.generate(chunk.x(), chunk.z()))))).join();
            }
        }
        world = new LandWorld(game, LandWorld.MEETING, SEED);
        NativePlacementFailures.register((failure, kind, id, x, z) -> failures.add(kind + " " + id + " at " + x + " " + z + ": " + failure));
        world.decorate(area);
        village = new LandWorldPlaces(world).nearestVillage();
        huts = huts();
        System.out.println("seed " + SEED + ", " + world.stages().name(village) + " " + village.getBoundingBox() + ", " + area);
    }

    @AfterClass
    public static void close() throws Exception {
        NativePlacementFailures.register(null);
        if (world != null) {
            world.close();
        }
        if (game != null) {
            game.close();
        }
    }

    /** The wood of every hut that Iris built in the square or beside it. */
    private static List<BlockPos> huts() {
        List<BlockPos> huts = new ArrayList<>();
        for (int x = area.minX() - WIDTH; x < area.minX() + area.width() + WIDTH; x++) {
            for (int z = area.minZ() - WIDTH; z < area.minZ() + area.width() + WIDTH; z++) {
                int ground = world.bare(x, z).ground();
                for (int y = ground - 4; y < ground + 12; y++) {
                    BlockPos wood = new BlockPos(x, y, z);
                    if (world.block(x, y, z).is(Blocks.MANGROVE_PLANKS) && huts.stream().noneMatch(hut -> hut.closerThan(wood, WIDTH))) {
                        huts.add(wood);
                    }
                }
            }
        }
        return huts;
    }

    /** Calls for every column of the square. */
    private static void columns(ColumnCheck check) {
        for (int x = area.minX(); x < area.minX() + area.width(); x++) {
            for (int z = area.minZ(); z < area.minZ() + area.width(); z++) {
                check.at(x, z, world.bare(x, z));
            }
        }
    }

    @FunctionalInterface
    private interface ColumnCheck {
        void at(int blockX, int blockZ, Column column);
    }

    private static void assertNone(String what, List<String> places) {
        assertEquals(what + ", " + places.size() + " places", "", String.join("\n", places.subList(0, Math.min(20, places.size()))));
    }

    @Test
    public void nothingFailed() {
        assertNone("failed", failures);
    }

    /** Iris counts its own ground as it is without caves and buildings, and a hut of Iris levels the ground around it. */
    @Test
    public void heightsAreThoseOfTheBlocks() {
        List<String> wrong = new ArrayList<>();
        int[] seen = new int[2];
        columns((x, z, column) -> {
            boolean isRight = world.engine().getHeight(x, z, true) + world.bottom() == column.ground();
            if (!world.isLand(x, z)) {
                seen[1] += isRight ? 0 : 1;
            } else if (!isBesideHut(x, z)) {
                seen[0]++;
                if (!isRight) {
                    wrong.add(x + " " + z + ": " + column.ground() + ", the engine says " + (world.engine().getHeight(x, z, true) + world.bottom()));
                }
            }
        });
        System.out.println("columns of the land away from huts: " + seen[0] + ", columns of Iris that caves or a hut changed: " + seen[1]);
        assertNone("wrong height", wrong);
        assertTrue("only " + seen[0], seen[0] > 2000);
        assertTrue("changed " + seen[1], seen[1] < area.width() * area.width() / 20);
    }

    private static boolean isBesideHut(int blockX, int blockZ) {
        return huts.stream().anyMatch(hut -> Math.max(Math.abs(hut.getX() - blockX), Math.abs(hut.getZ() - blockZ)) <= HUT_SITE);
    }

    /** Every column reaches from the bottom of the world to its ground and ends far below the top. */
    @Test
    public void everyColumnFitsTheWorld() {
        List<String> wrong = new ArrayList<>();
        int top = world.bottom() + world.height() - 1;
        columns((x, z, column) -> {
            if (!world.block(x, world.bottom(), z).is(Blocks.BEDROCK)) {
                wrong.add(x + " " + z + ": " + world.block(x, world.bottom(), z) + " at the bottom");
            }
            if (column.ground() < 0 || column.water() > top - 32) {
                wrong.add(x + " " + z + ": ground at " + column.ground() + ", water at " + column.water());
            }
            if (!world.block(x, top, z).isAir()) {
                wrong.add(x + " " + z + ": " + world.block(x, top, z) + " at the top");
            }
        });
        assertNone("does not fit", wrong);
    }

    /** A block of water under the sky has ground or water at its sides and below. */
    @Test
    public void openWaterIsHeld() {
        List<String> floating = new ArrayList<>();
        int[] wet = new int[1];
        columns((x, z, column) -> {
            if (!column.isWet()) {
                return;
            }
            wet[0]++;
            for (int side = 0; side < SIDES_X.length; side++) {
                Column other = world.bare(x + SIDES_X[side], z + SIDES_Z[side]);
                if (Math.max(other.ground(), other.water()) < column.water() && !isOwnFall(x, z, column.water(), side)) {
                    floating.add(x + " " + z + (world.isLand(x, z) ? " land" : " Iris") + ": water at " + column.water() + ", beside it " + other);
                }
            }
        });
        System.out.println("columns with open water: " + wet[0]);
        assertNone("water without a side", floating);
    }

    /** Whether the land itself has open air beside this water, as at a cave with a pool in its mouth. */
    private static boolean isOwnFall(int blockX, int blockZ, int water, int side) {
        LandRuntime runtime = world.land();
        int otherX = blockX + SIDES_X[side];
        int otherZ = blockZ + SIDES_Z[side];
        if (!world.isLand(blockX, blockZ) || !world.isLand(otherX, otherZ)) {
            return false;
        }
        Land land = runtime.lands().get(runtime.plan().owner(blockX, blockZ));
        LandBlocks other = runtime.chunk(land, otherX >> 4, otherZ >> 4);
        return other.surface(otherX & 15, otherZ & 15) + land.offset() <= water;
    }

    /** Near the border the ground has no high step that neither the land nor Iris would have alone. */
    @Test
    public void theBorderHasNoHighSteps() {
        List<LandWorldStep> steps = LandWorldStep.of(world, area);
        List<String> high = steps.stream().filter(step -> step.isMade() && step.height() > HIGH_STEP && !step.isCarved()).map(LandWorldStep::toString).toList();
        long carved = steps.stream().filter(step -> step.isMade() && step.height() > HIGH_STEP && step.isCarved()).count();
        System.out.println("dry pairs near the border: " + steps.size() + ", high steps at a cave mouth or a building: " + carved);
        assertNone("high steps", high);
        assertTrue("only " + steps.size(), steps.size() > 500);
        assertTrue("carved " + carved, carved * 50 < steps.size());
    }

    @Test
    public void chunksAreTheSameInAnyOrder() {
        Map<ChunkPos, Integer> expected = new HashMap<>();
        shuffled.keySet().forEach(chunk -> expected.put(chunk, world.hash(chunk.x(), chunk.z())));
        assertTrue(shuffled.keySet().stream().anyMatch(chunk -> world.land().plan().reach(chunk.x(), chunk.z()) == LandPlan.Reach.MIXED));
        assertEquals(expected, shuffled);
    }

    @Test
    public void plantsAndTrunksStandOnTheGround() {
        List<String> floating = new ArrayList<>();
        int[] seen = new int[2];
        Map<ChunkPos, WorldGenLevel> regions = new HashMap<>();
        columns((x, z, column) -> {
            WorldGenLevel region = regions.computeIfAbsent(new ChunkPos(x >> 4, z >> 4), chunk -> world.stages().region(chunk.x(), chunk.z()));
            for (int y = column.ground() - 8; y < column.ground() + 48; y++) {
                BlockState state = world.block(x, y, z);
                BlockPos position = new BlockPos(x, y, z);
                boolean isTrunk = state.is(BlockTags.LOGS) && !state.is(Blocks.CHERRY_LOG);
                if (!isTrunk && !(state.getBlock() instanceof VegetationBlock) || isBuilt(position)) {
                    continue;
                }
                seen[world.isLand(x, z) ? 0 : 1]++;
                // A patch of clay or sand of the next chunk can come below a plant, as in the game.
                if (isTrunk ? !isHeld(position) && !isBesideHut(x, z) : !state.canSurvive(region, position) && !LandWorld.isGround(world.block(x, y - 1, z))) {
                    floating.add(state + " at " + position.toShortString() + (world.isLand(x, z) ? " land" : " Iris"));
                }
            }
        });
        System.out.println("plants and trunks: " + seen[0] + " in the land, " + seen[1] + " on Iris' side");
        assertNone("floats", floating);
        assertTrue("only " + seen[0], seen[0] > 200);
    }

    private static boolean isBuilt(BlockPos position) {
        return village.getPieces().stream().anyMatch(piece -> piece.getBoundingBox().isInside(position));
    }

    private static boolean isHeld(BlockPos trunk) {
        for (BlockPos near : BlockPos.betweenClosed(trunk.offset(-1, -1, -1), trunk.offset(1, 0, 1))) {
            BlockState state = world.block(near.getX(), near.getY(), near.getZ());
            if (!near.equals(trunk) && (state.is(BlockTags.LOGS) || near.getY() < trunk.getY() && LandWorld.isGround(state))) {
                return true;
            }
        }
        return false;
    }

    /** A house hangs over no more columns than in the land's own dimension, where a village on a slope has some too. */
    @Test
    public void theVillageStandsOnTheGround() {
        List<String> hanging = new ArrayList<>();
        int houses = 0;
        for (StructurePiece piece : village.getPieces()) {
            BoundingBox box = piece.getBoundingBox();
            if (!(piece instanceof PoolElementStructurePiece pool) || pool.getElement().getProjection() != StructureTemplatePool.Projection.RIGID
                    || box.getXSpan() < 5 || box.getZSpan() < 5 || !isInside(box)) {
                continue;
            }
            houses++;
            int built = 0;
            int open = 0;
            StringBuilder where = new StringBuilder();
            for (int x = box.minX(); x <= box.maxX(); x++) {
                for (int z = box.minZ(); z <= box.maxZ(); z++) {
                    if (world.block(x, box.minY(), z).isAir()) {
                        continue;
                    }
                    built++;
                    int gap = openBelow(x, box.minY(), z);
                    if (gap > 0) {
                        open++;
                        where.append(" %d %d:%d".formatted(x, z, gap));
                    }
                }
            }
            // One corner over a street can stay open.
            if (built == 0 || open * 20 > built) {
                hanging.add("%s %s: %d of %d columns open, x z:depth%s".formatted(pool.getElement(), box, open, built, where));
            }
        }
        assertNone("houses without ground", hanging);
        assertTrue("only " + houses, houses > 2);
    }

    private static int openBelow(int x, int floor, int z) {
        int open = 0;
        while (open < 32 && world.block(x, floor - 1 - open, z).canBeReplaced()) {
            open++;
        }
        return open;
    }

    private static boolean isInside(BoundingBox box) {
        return box.minX() >= area.minX() && box.minZ() >= area.minZ() && box.maxX() < area.minX() + area.width() && box.maxZ() < area.minZ() + area.width();
    }
}
