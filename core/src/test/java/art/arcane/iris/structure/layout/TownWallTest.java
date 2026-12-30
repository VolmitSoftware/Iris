/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package art.arcane.iris.structure.layout;

import art.arcane.iris.generation.procedural.ProceduralInputs;
import art.arcane.iris.generation.procedural.built.BlockShape;
import art.arcane.iris.generation.procedural.part.ProceduralValue;
import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.iris.pack.PackLimits;
import art.arcane.volmlib.util.collection.KList;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import org.junit.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.function.LongFunction;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class TownWallTest {
    private static final int SEEDS = 10;
    private static final int CREEK_SEEDS = 24;
    private static final int STEEP_SEEDS = 24;
    private static final int RADIUS = 136;
    /** How far beyond the reach of a town somebody may walk to get out of it. */
    private static final int AROUND = 40;
    /** The most a town is worn that people live in. */
    private static final double WORN = 0.06D;
    private static final int NEAR = 14;
    private static final int RIVER_FROM = 104;
    private static final int RIVER_TO = 111;
    /** Only the battlements of a tower on the bank stand out over the river, from this height on. */
    private static final int OVERHANG = 70 + new IrisLayoutWall().getHeight();
    /** How many columns the shortest wall between two gaps takes. */
    private static final int LEAST_WALL = 100;
    private static final LongOpenHashSet NOTHING = new LongOpenHashSet();
    private static final String WALK_BLOCK = "minecraft:smooth_stone";
    private static final String DECK_BLOCK = "minecraft:birch_planks";
    /** Single blocks of the walk that may stick out behind a round tower where the wall ends at a creek. */
    private static final int LEDGES = 2;
    private static final IrisTownLayout WALLED = TownPlannerTest.town().setWall(new IrisLayoutWall().setFloor(new IrisMaterialPalette().qclear().qadd(WALK_BLOCK))).setFieldCount(ProceduralValue.constant(PackLimits.MAX_TOWN_FIELDS));
    private static final List<Town> TOWNS = towns();

    @Test
    public void theSameSeedPlansTheSameWalledTown() {
        for (Town town : TOWNS.subList(0, 8)) {
            assertEquals(town.name(), BuiltPlan.described(town.plan()), BuiltPlan.described(plan(town.land(), town.seed(), 0)));
        }
    }

    @Test
    public void nothingLeavesTheReach() {
        for (Town town : TOWNS) {
            LayoutBounds reach = context(town.land(), 0, ProceduralInputs.NONE).reach();
            assertTrue(town.name() + " " + town.plan().bounds(), reach.contains(town.plan().bounds()));
            town.plan().ground().forEachRaised((key, runs) -> assertTrue(town.name(), reach.contains(GroundWorks.x(key), GroundWorks.z(key))));
        }
    }

    @Test
    public void everyTownThatAsksForAWallHasOne() {
        for (Town town : TOWNS) {
            assertFalse(town.name(), town.gates().isEmpty());
        }
    }

    /** Creeks and a ragged shore cut dents into the land of a town, and its roads run in and out of them. */
    @Test
    public void aTownAmongCreeksIsWalledOrNotBuilt() {
        int planned = 0;
        int houses = 0;
        for (long seed = 0; seed < CREEK_SEEDS; seed++) {
            SampleLand land = SampleLand.creeks(100, -60, seed);
            LayoutPlan plan = plan(land, seed, 0);
            if (plan == null) {
                continue;
            }
            planned++;
            BuiltPlan built = new BuiltPlan(plan, land);
            Town town = new Town("creeks " + seed, plan, land, seed, built, gates(plan, built));
            assertFalse(town.name() + " is open", town.gates().isEmpty());
            assertWalked(town);
            LongOpenHashSet reached = built.reached(new WallCorner(plan.known().getX(), plan.known().getZ()), context(land, seed, ProceduralInputs.NONE).reach(), NOTHING);
            for (PlannedPiece piece : plan.pieces()) {
                if (TownPlannerTest.BUILDINGS.contains(piece.key())) {
                    houses++;
                    assertTrue(town.name() + " " + piece + " is reached", reached.contains(town.place(piece.columnX(1, 0), piece.columnZ(1, 0))));
                }
            }
        }
        assertTrue(planned + " planned", planned >= 0.9 * CREEK_SEEDS);
        assertTrue(houses + " houses in " + planned, houses >= 12 * planned);
    }

    /** Between two gaps a wall has a gate, or enough of it stands to have been worth building. */
    @Test
    public void noScrapOfAWallStandsAlone() {
        int planned = 0;
        for (long seed = CREEK_SEEDS; seed < 2 * CREEK_SEEDS; seed++) {
            SampleLand land = SampleLand.streams(seed);
            LayoutPlan plan = plan(land, seed, 0);
            if (plan == null) {
                continue;
            }
            planned++;
            LongOpenHashSet gates = gates(plan, new BuiltPlan(plan, land));
            LongOpenHashSet masonry = new LongOpenHashSet();
            plan.ground().forEachRaised((key, runs) -> masonry.add(key.longValue()));
            while (!masonry.isEmpty()) {
                LongOpenHashSet joined = joined(masonry.iterator().nextLong(), masonry);
                long first = joined.iterator().nextLong();
                assertTrue("streams " + seed + " has " + joined.size() + " columns of wall alone at " + GroundWorks.x(first) + "," + GroundWorks.z(first),
                        joined.size() >= LEAST_WALL || joined.longStream().anyMatch(gates::contains));
                masonry.removeAll(joined);
            }
        }
        assertTrue(planned + " planned", planned >= 0.9 * CREEK_SEEDS);
    }

    /** The columns that lead from one to the next, corner to corner. */
    private static LongOpenHashSet joined(long from, LongOpenHashSet columns) {
        LongOpenHashSet joined = new LongOpenHashSet(new long[]{from});
        LongArrayList open = new LongArrayList(new long[]{from});
        while (!open.isEmpty()) {
            long at = open.removeLong(open.size() - 1);
            for (int side = 0; side < 9; side++) {
                long beside = GroundWorks.key(GroundWorks.x(at) + side / 3 - 1, GroundWorks.z(at) + side % 3 - 1);
                if (columns.contains(beside) && joined.add(beside)) {
                    open.add(beside);
                }
            }
        }
        return joined;
    }

    @Test
    public void theFieldsOfAWalledTownLieOutsideItsGates() {
        List<Integer> fields = fields(new IrisTownField(), seed -> List.of(SampleLand.flat(), SampleLand.slope(0.2), SampleLand.hills(seed), SampleLand.river(RIVER_FROM, RIVER_TO)));
        assertTrue("fields " + fields, fields.getFirst() >= 3 && fields.get(fields.size() / 2) >= 6);
    }

    @Test
    public void wideFieldsMakeDoWithLessRoomOnUnevenLand() {
        List<Integer> fields = fields(new IrisTownField().setWidth(ProceduralValue.range(12, 26)).setDepth(ProceduralValue.range(12, 26)), seed -> List.of(SampleLand.rolling(seed)));
        assertTrue("fields " + fields, fields.getFirst() >= 4 && fields.get(fields.size() / 2) >= 7);
    }

    /** How many fields the walled towns on some lands have outside, the fewest first. */
    private static List<Integer> fields(IrisTownField field, LongFunction<List<SampleLand>> lands) {
        IrisMaterialPalette soil = new IrisMaterialPalette().qclear().qadd("minecraft:farmland");
        IrisTownLayout farming = TownPlannerTest.town().setWall(new IrisLayoutWall()).setFieldCount(ProceduralValue.constant(8)).setGardens(new KList<>())
                .setFields(new KList<>(field.setGround(soil)));
        List<Integer> fields = new ArrayList<>();
        for (long seed = 0; seed < SEEDS; seed++) {
            for (SampleLand land : lands.apply(seed)) {
                LayoutPlan plan = farming.plan(context(land, seed, ProceduralInputs.NONE));
                if (plan == null) {
                    continue;
                }
                LongOpenHashSet tilled = new LongOpenHashSet();
                plan.ground().forEach((key, column) -> {
                    if (column.surface().top() == soil) {
                        tilled.add((long) key);
                    }
                });
                fields.add(patches(tilled));
            }
        }
        fields.sort(null);
        return fields;
    }

    private static int patches(LongOpenHashSet columns) {
        int patches = 0;
        while (!columns.isEmpty()) {
            patches++;
            LongArrayList open = new LongArrayList(new long[]{columns.iterator().nextLong()});
            columns.remove(open.getLong(0));
            while (!open.isEmpty()) {
                long at = open.removeLong(open.size() - 1);
                for (int side = 0; side < 9; side++) {
                    long beside = GroundWorks.key(GroundWorks.x(at) + side / 3 - 1, GroundWorks.z(at) + side % 3 - 1);
                    if (columns.remove(beside)) {
                        open.add(beside);
                    }
                }
            }
        }
        return patches;
    }

    @Test
    public void theWayIntoATownIsThroughItsGates() {
        for (Town town : TOWNS) {
            if (town.gates().isEmpty() || town.isOnARiver()) {
                continue;
            }
            LayoutBounds reach = context(town.land(), 0, ProceduralInputs.NONE).reach();
            WallCorner square = new WallCorner(town.plan().known().getX(), town.plan().known().getZ());
            LongOpenHashSet open = town.built().reached(square, reach, NOTHING);
            LongOpenHashSet shut = town.built().reached(square, reach, town.gates());
            WallCorner outside = new WallCorner(reach.minX(), reach.minZ());

            assertTrue(town.name() + " can be left", open.contains(town.place(outside.x(), outside.z())));
            assertFalse(town.name() + " is closed", shut.contains(town.place(outside.x(), outside.z())));
            for (PlannedPiece piece : town.plan().pieces()) {
                int beforeX = piece.columnX(1, 0);
                int beforeZ = piece.columnZ(1, 0);
                if (TownPlannerTest.BUILDINGS.contains(piece.key())) {
                    assertTrue(town.name() + " " + piece + " stands inside", shut.contains(town.place(beforeX, beforeZ)));
                    assertTrue(town.name() + " " + piece + " is reached from outside", open.contains(town.place(beforeX, beforeZ)));
                }
            }
            for (long key : town.crops()) {
                assertFalse(town.name() + " field inside", shut.contains(town.place(GroundWorks.x(key), GroundWorks.z(key))));
            }
        }
    }

    /** The ground in a gate is level across, and the street that comes to it may slope or turn. */
    @Test
    public void noStreetDropsAtTheSideOfAGate() {
        List<String> drops = new ArrayList<>();
        for (Town town : TOWNS) {
            LongOpenHashSet near = new LongOpenHashSet();
            for (long gate : town.gates()) {
                for (int x = GroundWorks.x(gate) - NEAR; x <= GroundWorks.x(gate) + NEAR; x++) {
                    for (int z = GroundWorks.z(gate) - NEAR; z <= GroundWorks.z(gate) + NEAR; z++) {
                        near.add(GroundWorks.key(x, z));
                    }
                }
            }
            for (long key : near) {
                int x = GroundWorks.x(key);
                int z = GroundWorks.z(key);
                for (int side = 0; side < 2 && isStreet(town, x, z); side++) {
                    int step = town.built().ground(x + side, z + 1 - side) - town.built().ground(x, z);
                    if (Math.abs(step) > 1 && isStreet(town, x + side, z + 1 - side)) {
                        drops.add(town.name() + " by " + step + " at " + x + "," + z);
                    }
                }
            }
        }
        assertEquals(String.join("\n", drops.subList(0, Math.min(12, drops.size()))), 0, drops.size());
    }

    private static boolean isStreet(Town town, int x, int z) {
        GroundColumn column = town.plan().ground().at(x, z);
        IrisMaterialPalette top = column == null ? null : column.surface().top();
        return top != null && (top == WALLED.getRoad().getSurface() || top == WALLED.getRoad().getSteps());
    }

    /** Where a wall ends at a river, a creek or a cliff, it does so without a gap, also where it is a little worn. */
    @Test
    public void nobodyWalksAroundTheEndsOfAWall() {
        int planned = 0;
        for (long seed = 0; seed < SEEDS; seed++) {
            for (SampleLand land : broken(seed)) {
                LayoutPlan intact = plan(land, seed, 0);
                if (intact == null) {
                    continue;
                }
                planned++;
                assertNull(seed + " is left without a gate", wayOut(intact, land, seed));
                assertNull(seed + " is left without a gate when worn", wayOut(plan(land, seed, WORN), land, seed));
            }
        }
        assertTrue(planned + " planned", planned >= 3.4 * SEEDS);
    }

    /** A worn wall that has no room to close its ends keeps them open, and a ruin has gaps anyway. */
    @Test
    public void noWornTownIsGivenUpForTheEndsOfItsWall() {
        int open = 0;
        for (long seed = 0; seed < SEEDS; seed++) {
            for (SampleLand land : broken(seed)) {
                LayoutPlan worn = plan(land, seed, WORN);
                LayoutPlan ruin = plan(land, seed, 0.6);
                assertEquals(seed + " as a ruin", worn == null, ruin == null);
                assertTrue(seed + " worn", worn != null || plan(land, seed, 0) == null);
                open += ruin != null && wayOut(ruin, land, seed) != null ? 1 : 0;
            }
        }
        assertTrue(open + " ruins are open", open >= 3 * SEEDS);
    }

    private static List<SampleLand> broken(long seed) {
        return List.of(SampleLand.streams(seed), SampleLand.creeks(100, -60, seed), SampleLand.river(RIVER_FROM, RIVER_TO), SampleLand.gorge(80 + 4 * (int) seed, -30, 30));
    }

    /** Where somebody gets out of the town who passes no gate; null when nobody does. */
    private static WallCorner wayOut(LayoutPlan plan, SampleLand land, long seed) {
        BuiltPlan built = new BuiltPlan(plan, land);
        LayoutBounds around = context(land, seed, ProceduralInputs.NONE).reach().grown(AROUND);
        LongOpenHashSet reached = built.reached(new WallCorner(plan.known().getX(), plan.known().getZ()), around, gates(plan, built));
        for (int x = around.minX(); x <= around.maxX(); x++) {
            for (int z = around.minZ(); z <= around.maxZ(); z++) {
                boolean isEdge = x == around.minX() || x == around.maxX() || z == around.minZ() || z == around.maxZ();
                if (isEdge && reached.contains(BuiltPlan.place(x, built.ground(x, z), z))) {
                    return new WallCorner(x, z);
                }
            }
        }
        return null;
    }

    @Test
    public void everyTowerAndEveryWalkIsReachedFromTheSquare() {
        for (Town town : TOWNS) {
            assertWalked(town);
        }
    }

    private static void assertWalked(Town town) {
        LayoutBounds reach = context(town.land(), 0, ProceduralInputs.NONE).reach();
        LongOpenHashSet reached = town.built().reached(new WallCorner(town.plan().known().getX(), town.plan().known().getZ()), reach, NOTHING);
        List<String> missed = town.built().unreached(reached, WALK_BLOCK);
        assertTrue(town.name() + ": " + missed.size() + " like " + missed.stream().limit(5).toList(), missed.size() <= LEDGES);
    }

    @Test
    public void noTownWallHasMuchMoreToItThanItsHeight() {
        int footOfATower = 1;
        int highest = WallPlanner.limit(WALLED.getWall()) + footOfATower;
        int built = 0;
        for (long seed = 0; seed < STEEP_SEEDS; seed++) {
            for (SampleLand land : List.of(SampleLand.foothills(seed), SampleLand.flank(116 + (int) seed * 2, 0.8 + seed * 0.1))) {
                LayoutPlan plan = plan(land, seed, 0);
                if (plan == null) {
                    continue;
                }
                built++;
                int face = new BuiltPlan(plan, land).tallestFace(WALK_BLOCK);
                assertTrue(seed + " has a face of " + face, face >= WALLED.getWall().getHeight() && face <= highest);
            }
        }
        assertTrue("built " + built, built >= STEEP_SEEDS);
    }

    @Test
    public void theWallKeepsOffTheHouses() {
        for (Town town : TOWNS) {
            for (PlannedPiece piece : town.plan().pieces()) {
                LayoutBounds plot = piece.plot().grown(1);
                for (int x = plot.minX(); x <= plot.maxX(); x++) {
                    for (int z = plot.minZ(); z <= plot.maxZ(); z++) {
                        assertTrue(town.name() + " masonry at " + x + "," + z + " by " + piece, town.plan().ground().raised(x, z).isEmpty());
                    }
                }
            }
        }
    }

    @Test
    public void aRiverThroughTheTownIsLeftOpen() {
        int across = 0;
        for (Town town : TOWNS) {
            if (!town.isOnARiver() || town.gates().isEmpty()) {
                continue;
            }
            int[] houses = {0, 0};
            for (PlannedPiece piece : town.plan().pieces()) {
                houses[piece.x() > RIVER_TO ? 1 : 0] += TownPlannerTest.BUILDINGS.contains(piece.key()) ? 1 : 0;
            }
            town.plan().ground().forEachRaised((key, runs) -> assertFalse(town.name() + " masonry in the river", town.land().isWater(GroundWorks.x(key), GroundWorks.z(key))
                    && runs.stream().anyMatch(run -> run.from() < OVERHANG)));
            boolean[] walls = {false, false};
            town.plan().ground().forEachRaised((key, runs) -> walls[GroundWorks.x(key) > RIVER_TO ? 1 : 0] = true);
            assertTrue(town.name() + " leaves a bank with houses open", (houses[0] == 0 || walls[0]) && (houses[1] == 0 || walls[1]));
            across += houses[0] > 0 && houses[1] > 0 ? 1 : 0;
        }
        assertTrue("towns on both banks " + across, across >= 3);
    }

    /** No wall here has a moat, so every bridge is one over a river or a creek. */
    @Test
    public void aRoadFromAGateToTheWaterCrossesItOnABridge() {
        int byGates = 0;
        for (long seed = 0; seed < SEEDS; seed++) {
            for (SampleLand land : List.of(SampleLand.creeks(100, -60, seed), SampleLand.river(RIVER_FROM, RIVER_TO), SampleLand.river(150, 156))) {
                LayoutPlan plan = plan(land, seed, 0);
                if (plan == null) {
                    continue;
                }
                String name = seed + " " + land;
                LongOpenHashSet gates = gates(plan, new BuiltPlan(plan, land));
                int[] bridged = {0};
                plan.ground().forEach((key, column) -> {
                    int x = GroundWorks.x(key);
                    int z = GroundWorks.z(key);
                    if (column.surface().top() == null || !land.isWater(x, z)) {
                        return;
                    }
                    assertTrue(name + " road under water at " + x + "," + z, column.y() >= land.waterSurface(x, z));
                    bridged[0] += column.kind() == GroundColumn.Kind.DECK && gates.longStream().anyMatch(gate -> Math.abs(GroundWorks.x(gate) - x) + Math.abs(GroundWorks.z(gate) - z) < 16) ? 1 : 0;
                });
                byGates += bridged[0] > 0 ? 1 : 0;
            }
        }
        assertTrue("towns with a bridge by a gate " + byGates, byGates >= 5);
    }

    @Test
    public void everyRoadCrossesTheMoatOnOneLevelDeck() {
        int width = WALLED.getRoad().getWidth();
        IrisLayoutWall wall = new IrisLayoutWall().setMoat(new IrisWallMoat().setBridge(new IrisMaterialPalette().qclear().qadd(DECK_BLOCK)));
        wall.getGates().setWidth(width);
        IrisTownLayout moated = TownPlannerTest.town().setWall(wall);
        int bridges = 0;
        for (long seed = 0; seed < SEEDS; seed++) {
            for (SampleLand land : List.of(SampleLand.flat(), SampleLand.slope(0.03), SampleLand.hills(seed))) {
                LayoutPlan plan = moated.plan(context(land, seed, ProceduralInputs.NONE));
                assertNotNull(seed + " " + land, plan);
                BuiltPlan built = new BuiltPlan(plan, land);
                Long2IntOpenHashMap decks = decks(plan);
                LongOpenHashSet seen = new LongOpenHashSet();
                for (long start : decks.keySet().toLongArray()) {
                    if (seen.contains(start)) {
                        continue;
                    }
                    LongOpenHashSet deck = joined(decks, start);
                    seen.addAll(deck);
                    int level = decks.get(start);
                    int ends = 0;
                    for (long key : deck) {
                        assertEquals(seed + " " + land + " deck at " + GroundWorks.x(key) + "," + GroundWorks.z(key), level, decks.get(key));
                        for (int[] side : WallDrawing.SIDES) {
                            int x = GroundWorks.x(key) + side[0];
                            int z = GroundWorks.z(key) + side[1];
                            if (deck.contains(GroundWorks.key(x, z)) || built.isRaised(GroundWorks.x(key), level + 1, GroundWorks.z(key))) {
                                continue;
                            }
                            GroundColumn road = plan.ground().at(x, z);
                            assertTrue(seed + " " + land + " ends at " + x + "," + z + " " + road, road != null && road.y() == level && road.surface().top() != null);
                            ends++;
                        }
                    }
                    assertEquals(seed + " " + land + " deck by " + GroundWorks.x(start) + "," + GroundWorks.z(start), 2 * width, ends);
                    bridges++;
                }
            }
        }
        assertTrue("bridges " + bridges, bridges >= SEEDS * 2 * 2);
    }

    /** The height of the deck on every column that has one. */
    private static Long2IntOpenHashMap decks(LayoutPlan plan) {
        Long2IntOpenHashMap decks = new Long2IntOpenHashMap();
        plan.ground().forEachRaised((key, runs) -> runs.stream().filter(run -> run.from() == run.to() && run.shape().equals(BlockShape.FULL) && isDeck(run.blocks()))
                .forEach(run -> decks.put(key.longValue(), Math.max(run.to(), decks.getOrDefault(key.longValue(), Integer.MIN_VALUE)))));
        plan.ground().forEach((key, column) -> {
            if (column.surface().top() != null && isDeck(column.surface().top())) {
                decks.put(key.longValue(), column.y());
            }
        });
        return decks;
    }

    private static LongOpenHashSet joined(Long2IntOpenHashMap decks, long start) {
        LongOpenHashSet joined = new LongOpenHashSet();
        LongArrayList next = new LongArrayList();
        joined.add(start);
        next.add(start);
        while (!next.isEmpty()) {
            long key = next.removeLong(next.size() - 1);
            for (int[] side : WallDrawing.SIDES) {
                long beside = GroundWorks.key(GroundWorks.x(key) + side[0], GroundWorks.z(key) + side[1]);
                if (decks.containsKey(beside) && joined.add(beside)) {
                    next.add(beside);
                }
            }
        }
        return joined;
    }

    private static boolean isDeck(IrisMaterialPalette blocks) {
        return blocks.getPalette().getFirst().getBlock().equals(DECK_BLOCK);
    }

    @Test
    public void nothingFloatsHoweverWorn() {
        for (Town town : TOWNS) {
            assertTrue(town.name(), town.built().floating().isEmpty());
        }
        for (long seed = 0; seed < SEEDS; seed++) {
            SampleLand land = SampleLand.hills(seed);
            List<String> floating = new BuiltPlan(plan(land, seed, 0.65), land).floating();
            assertTrue(seed + " " + floating.stream().limit(5).toList(), floating.isEmpty());
        }
    }

    private record Town(String name, LayoutPlan plan, SampleLand land, long seed, BuiltPlan built, LongOpenHashSet gates) {
        private boolean isOnARiver() {
            return land.isWater(RIVER_FROM, 0);
        }

        private long place(int x, int z) {
            return BuiltPlan.place(x, built.ground(x, z), z);
        }

        private List<Long> crops() {
            List<Long> crops = new ArrayList<>();
            plan.ground().forEach((key, column) -> {
                if (column.fence() != null && column.fence().blocks().getPalette().getFirst().getBlock().contains("wheat")) {
                    crops.add(key);
                }
            });
            return crops;
        }
    }

    private static List<Town> towns() {
        List<Town> towns = new ArrayList<>();
        for (long seed = 0; seed < SEEDS; seed++) {
            Map<String, SampleLand> lands = new LinkedHashMap<>();
            lands.put("flat", SampleLand.flat());
            lands.put("slope", SampleLand.slope(0.2));
            lands.put("hills", SampleLand.hills(seed));
            lands.put("river", SampleLand.river(RIVER_FROM, RIVER_TO));
            for (Map.Entry<String, SampleLand> land : lands.entrySet()) {
                LayoutPlan plan = plan(land.getValue(), seed, 0);
                String name = land.getKey() + " " + seed;
                assertNotNull(name, plan);
                BuiltPlan built = new BuiltPlan(plan, land.getValue());
                towns.add(new Town(name, plan, land.getValue(), seed, built, gates(plan, built)));
            }
        }
        return towns;
    }

    /** The columns of paving one walks over under masonry. */
    private static LongOpenHashSet gates(LayoutPlan plan, BuiltPlan built) {
        LongOpenHashSet gates = new LongOpenHashSet();
        plan.ground().forEachRaised((key, runs) -> {
            int x = GroundWorks.x(key);
            int z = GroundWorks.z(key);
            int ground = built.ground(x, z);
            GroundColumn column = plan.ground().at(x, z);
            boolean open = !built.isRaised(x, ground + 1, z) && !built.isRaised(x, ground + 2, z);
            if (open && column != null && column.surface().top() != null && built.top(x, z) > ground + 4) {
                gates.add(key);
            }
        });
        return gates;
    }

    private static LayoutContext context(SampleLand land, long seed, ProceduralInputs style) {
        return new LayoutContext(null, 100, land.ground(100, -60) + 1, -60, RADIUS, seed, false, style, land, TownPlannerTest.PIECES);
    }

    private static LayoutPlan plan(SampleLand land, long seed, double decay) {
        ProceduralInputs style = decay == 0 ? ProceduralInputs.NONE : new ProceduralInputs(Map.of(), null, OptionalDouble.of(decay));
        return WALLED.plan(context(land, seed, style));
    }
}
