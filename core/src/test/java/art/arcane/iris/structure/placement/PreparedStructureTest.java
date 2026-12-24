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

package art.arcane.iris.structure.placement;

import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.procedural.GameLikeBlocks;
import art.arcane.iris.generation.procedural.part.ProceduralValue;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.structure.layout.IrisLayoutPiece;
import art.arcane.iris.structure.layout.IrisSiteLayout;
import art.arcane.iris.structure.layout.IrisStructureLayout;
import art.arcane.iris.structure.layout.SitePattern;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.testsupport.MockPackData;
import art.arcane.iris.testsupport.RecordedWorld;
import art.arcane.iris.testsupport.RecordedWorld.Cell;
import art.arcane.volmlib.util.collection.KList;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.when;

/** Places a ring of stones in a forest, as the command does. */
public class PreparedStructureTest {
    private static final String STONE = "minecraft:stone";
    private static final String BOULDER = "minecraft:andesite";
    private static final String BEAM = "minecraft:oak_log[axis=x]";
    private static final String FERN_TOP = "minecraft:large_fern[half=upper]";
    private static final int AREA = 60;

    private final Set<String> loaded = new HashSet<>();
    private RecordedWorld world;

    @Before
    public void setUp() {
        new GameLikeBlocks().bind();
        world = new RecordedWorld();
        int tree = 0;
        for (int x = -48; x <= 48; x += 16) {
            for (int z = -48; z <= 48; z += 8) {
                world.tree(x, z, "trees/oak@" + ++tree);
            }
        }
    }

    @After
    public void unbind() {
        IrisPlatforms.unbind();
    }

    @Test
    public void everyTreeIsEitherWholeOrGoneAndUndoingBringsThemBack() {
        Map<Cell, String> forest = world.standing(-AREA, AREA);
        PreparedStructure ring = prepare(64);
        assertFalse(loaded.isEmpty());

        ring.write(world);

        Map<Cell, String> placed = world.standing(-AREA, AREA);
        assertTrue(placed.containsValue(STONE));
        placed.values().removeIf(STONE::equals);
        int whole = 0;
        int trees = 0;
        for (int x = -48; x <= 48; x += 16) {
            for (int z = -48; z <= 48; z += 8) {
                int left = 0;
                for (Cell cell : placed.keySet()) {
                    left += Math.abs(cell.x() - x) <= 6 && Math.abs(cell.z() - z) <= 3 ? 1 : 0;
                }
                assertTrue(left + " blocks of the tree at " + x + "," + z, left == 0 || left == forest.size() / 91);
                whole += left == 0 ? 0 : 1;
                trees++;
            }
        }
        assertEquals(91, trees);
        assertTrue(whole + " of " + trees, whole > 0 && whole < trees);

        world.undo();
        assertEquals(forest, world.standing(-AREA, AREA));
    }

    /** Nothing records bamboo and cacti, and the ring clears less than they are tall. */
    @Test
    public void bambooAndCactiAreEitherWholeOrGoneAndNoStoneStandsOnThem() {
        clearForest();
        String[] stalks = {"minecraft:bamboo[age=1,leaves=none,stage=0]", "minecraft:cactus[age=0]"};
        for (int x = -AREA; x <= AREA; x++) {
            for (int z = -AREA; z <= AREA; z++) {
                for (int y = 1; (x + z) % 3 == 0 && y <= 16; y++) {
                    world.build(x, RecordedWorld.LAND + y, z, stalks[x & 1]);
                }
            }
        }
        Map<Cell, String> thicket = world.standing(-AREA, AREA);

        prepare(4).write(world);

        assertStonesOnTheLand();
        Map<Long, Integer> left = new HashMap<>();
        world.standing(-AREA, AREA).forEach((cell, block) -> {
            if (!block.equals(STONE)) {
                left.merge((long) cell.x() << 32 | cell.z() & 0xFFFFFFFFL, 1, Integer::sum);
            }
        });
        assertEquals("a stalk is whole or gone", Set.of(16), new HashSet<>(left.values()));
        assertTrue(left.size() * 16 < thicket.size());

        world.undo();
        assertEquals(thicket, world.standing(-AREA, AREA));
    }

    @Test
    public void bouldersAreEitherWholeOrGoneAndNoStoneStandsOnThem() {
        clearForest();
        for (int x = -AREA; x < AREA; x++) {
            for (int z = -AREA; z < AREA; z++) {
                for (int y = 1; y <= 6; y++) {
                    world.grow(new Cell(x, RecordedWorld.LAND + y, z), BOULDER, "rocks/boulder@" + ((x + AREA) / 3 * 100 + (z + AREA) / 3));
                }
            }
        }

        prepare(2).write(world);

        assertStonesOnTheLand();
        Map<Integer, Integer> left = new HashMap<>();
        world.standing(-AREA, AREA).forEach((cell, block) -> {
            if (block.equals(BOULDER)) {
                left.merge((cell.x() + AREA) / 3 * 100 + (cell.z() + AREA) / 3, 1, Integer::sum);
            }
        });
        assertEquals("a boulder is whole or gone", Set.of(3 * 3 * 6), new HashSet<>(left.values()));
        assertTrue(left.size() < 40 * 40);
    }

    /** Trees a player grew or another generator made. */
    @Test
    public void noPieceOfATreeNobodyRecordedStaysInTheAir() {
        clearForest();
        for (int x = -48; x <= 48; x += 16) {
            for (int z = -48; z <= 48; z += 8) {
                world.tree(x, z, "trees/oak@1");
            }
        }
        Map<Cell, String> forest = world.standing(-AREA, AREA);
        forest.forEach((cell, block) -> {
            world.ungrow(cell);
            world.build(cell.x(), cell.y(), cell.z(), block);
        });

        prepare(4).write(world);

        Map<Cell, String> placed = world.standing(-AREA, AREA);
        assertNothingHangs(placed);
        placed.values().removeIf(STONE::equals);
        assertTrue(placed.size() + " of " + forest.size(), !placed.isEmpty() && placed.size() < forest.size());

        world.undo();
        assertEquals(forest, world.standing(-AREA, AREA));
    }

    /** A generated house is not recorded, and its logs are read as trees that stand on the ground. */
    @Test
    public void theBeamOfAHouseGoesWithItsPostsAndStaysOnItsWall() {
        clearForest();
        for (int x = -50; x <= 46; x += 12) {
            for (int z = -56; z <= 56; z += 2) {
                for (int y = 1; y <= 4; y++) {
                    world.build(x, RecordedWorld.LAND + y, z, z % 4 == 0 ? RecordedWorld.LOG : BOULDER);
                    world.build(x + 9, RecordedWorld.LAND + y, z, RecordedWorld.LOG);
                }
                for (int along = 1; along < 9; along++) {
                    world.build(x + along, RecordedWorld.LAND + 4, z, BEAM);
                }
            }
        }
        Map<Cell, String> houses = world.standing(-AREA, AREA);

        prepare(2).write(world);

        Map<Cell, String> placed = world.standing(-AREA, AREA);
        assertNothingHangs(placed);
        assertTrue(placed.size() < houses.size());
        int leaning = 0;
        for (int x = -50; x <= 46; x += 12) {
            for (int z = -54; z <= 56; z += 4) {
                boolean onWall = BOULDER.equals(placed.get(new Cell(x, RecordedWorld.LAND + 4, z)))
                        && BEAM.equals(placed.get(new Cell(x + 1, RecordedWorld.LAND + 4, z)));
                leaning += onWall && !placed.containsKey(new Cell(x + 9, RecordedWorld.LAND + 1, z)) ? 1 : 0;
            }
        }
        assertTrue("a beam whose post alone is cut", leaning > 0);

        world.undo();
        assertEquals(houses, world.standing(-AREA, AREA));
    }

    @Test
    public void aTallFernIsEitherWholeOrGone() {
        clearForest();
        for (int x = -AREA; x <= AREA; x++) {
            for (int z = -AREA; z <= AREA; z++) {
                world.build(x, RecordedWorld.LAND + 1, z, "minecraft:large_fern[half=lower]");
                world.build(x, RecordedWorld.LAND + 2, z, FERN_TOP);
            }
        }
        Map<Cell, String> ferns = world.standing(-AREA, AREA);

        prepare(1).write(world);

        int whole = 0;
        for (Map.Entry<Cell, String> block : world.standing(-AREA, AREA).entrySet()) {
            Cell cell = block.getKey();
            if (block.getValue().equals(FERN_TOP)) {
                assertEquals("under " + cell, "minecraft:large_fern[half=lower]", world.at(cell.x(), cell.y() - 1, cell.z()));
                whole++;
            }
        }
        assertTrue(whole + " of " + ferns.size() / 2, whole > 0 && whole < ferns.size() / 2);

        world.undo();
        assertEquals(ferns, world.standing(-AREA, AREA));
    }

    private static void assertNothingHangs(Map<Cell, String> standing) {
        Map<Cell, String> hanging = new TreeMap<>(standing);
        ArrayDeque<Cell> held = new ArrayDeque<>();
        standing.keySet().stream().filter(cell -> cell.y() == RecordedWorld.LAND + 1).forEach(cell -> {
            hanging.remove(cell);
            held.add(cell);
        });
        while (!held.isEmpty()) {
            Cell cell = held.remove();
            for (int side = 0; side < 27; side++) {
                Cell beside = new Cell(cell.x() + side / 9 - 1, cell.y() + side / 3 % 3 - 1, cell.z() + side % 3 - 1);
                if (hanging.remove(beside) != null) {
                    held.add(beside);
                }
            }
        }
        assertEquals("in the air", Map.of(), hanging);
    }

    private void clearForest() {
        world.standing(-AREA, AREA).keySet().forEach(world::ungrow);
    }

    private void assertStonesOnTheLand() {
        int stones = 0;
        for (Map.Entry<Cell, String> block : world.standing(-AREA, AREA).entrySet()) {
            Cell cell = block.getKey();
            if (block.getValue().equals(STONE)) {
                stones++;
                assertTrue("at " + cell, cell.y() <= RecordedWorld.LAND + 5);
            }
        }
        assertEquals(6 * 5, stones);
    }

    private PreparedStructure prepare(int clearance) {
        IrisData data = MockPackData.stubOnly();
        IrisObject stone = new IrisObject(3, 5, 3);
        for (int y = 0; y < 5; y++) {
            stone.setUnsigned(1, y, 1, B.getState(STONE));
        }
        stone.setLoadKey("stone");
        when(data.load(IrisObject.class, "stone", false)).thenReturn(stone);
        IrisStructure ring = new IrisStructure().setMaxSizeChunks(2).setLayout(new IrisStructureLayout().setSite(new IrisSiteLayout()
                .setPattern(SitePattern.RING).setCount(ProceduralValue.constant(6)).setClearance(clearance)
                .setObjects(new KList<>(new IrisLayoutPiece().setPlace(new KList<>("stone"))))));
        ring.setLoadKey("ring");
        PreparedStructure prepared = PreparedStructure.prepare(data, ring, new IrisPosition(0, RecordedWorld.LAND, 0), world, RecordedWorld.BOTTOM,
                RecordedWorld.BOTTOM + RecordedWorld.HEIGHT - 1, (chunkX, chunkZ, turn, task) -> {
                    task.run();
                    return true;
                }, (chunkX, chunkZ) -> {
                    loaded.add(chunkX + "," + chunkZ);
                    return CompletableFuture.completedFuture(null);
                }).join();
        assertNull(prepared.refusal());
        return prepared;
    }
}
