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

package art.arcane.iris.probe;

import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.structure.object.IrisObject;
import org.junit.AfterClass;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;

/** Looks for holes in a house of stone, five blocks wide and four high inside, with a door and a window. */
public final class BuildingHolesTest {
    private static final String STONE = "stone";
    private static final int OUTER = 3;
    private static final int ROOF = 4;

    @ClassRule
    public static final TemporaryFolder SCRATCH = new TemporaryFolder();

    private final Map<IrisBlockVector, String> house = new HashMap<>();

    @BeforeClass
    public static void bindPlatform() throws Exception {
        StubPlatform.bindGenerationStateHandlers();
        StubPlatform.blocks(BlockTable.read(Path.of(System.getProperty("iris.studio.registries"))));
        IrisPlatforms.bind(new StubPlatform(SCRATCH.newFolder("platform")));
    }

    @AfterClass
    public static void unbindPlatform() {
        StubPlatform.blocks(null);
        IrisPlatforms.unbind();
    }

    @Before
    public void build() {
        for (int x = -OUTER; x <= OUTER; x++) {
            for (int z = -OUTER; z <= OUTER; z++) {
                for (int y = 0; y <= ROOF; y++) {
                    if (y == ROOF || Math.abs(x) == OUTER || Math.abs(z) == OUTER) {
                        put(x, y, z, STONE);
                    }
                }
            }
        }
        put(0, 0, OUTER, "oak_door[facing=north,half=lower]");
        put(0, 1, OUTER, "oak_door[facing=north,half=upper]");
        put(OUTER, 1, 0, "glass_pane[north=true,south=true]");
    }

    private void put(int x, int y, int z, String block) {
        house.put(new IrisBlockVector(x, y, z), block);
    }

    private void open(int x, int y, int z) {
        house.remove(new IrisBlockVector(x, y, z));
    }

    /** Lifts the house on a post, with a floor under it. */
    private void raise() {
        Map<IrisBlockVector, String> raised = new HashMap<>();
        house.forEach((at, block) -> raised.put(new IrisBlockVector(at.getBlockX(), at.getBlockY() + ROOF, at.getBlockZ()), block));
        house.clear();
        house.putAll(raised);
        for (int x = -OUTER; x <= OUTER; x++) {
            for (int z = -OUTER; z <= OUTER; z++) {
                put(x, ROOF - 1, z, STONE);
            }
        }
        for (int y = 0; y < ROOF - 1; y++) {
            put(0, y, 0, STONE);
        }
    }

    private List<BuildingHoles.Hole> holes() {
        IrisObject object = new IrisObject(9, 9, 9);
        house.forEach((at, block) -> object.getBlocks().put(at, StubPlatform.blockStateForTest("minecraft:" + block)));
        return BuildingHoles.in(object);
    }

    private void assertHole(BlockFace toward, int x, int y, int z, int faces) {
        assertHole(toward, x, y, z, x, y, z, faces);
    }

    private void assertHole(BlockFace toward, int x, int y, int z, int toX, int toY, int toZ, int faces) {
        assertEquals(List.of(new BuildingHoles.Hole(toward, new IrisBlockVector(x, y, z), new IrisBlockVector(toX, toY, toZ), faces)), holes());
    }

    private void assertClosed() {
        assertEquals(List.of(), holes());
    }

    @Test
    public void aWholeHouseHasNone() {
        assertClosed();
        raise();
        assertClosed();
    }

    @Test
    public void findsABlockMissingInTheRoof() {
        open(1, ROOF, 1);
        assertHole(BlockFace.UP, 1, ROOF - 1, 1, 4);
    }

    @Test
    public void findsABlockMissingInAWall() {
        open(-OUTER, 2, 1);
        assertHole(BlockFace.WEST, -OUTER + 1, 2, 1, 4);
    }

    @Test
    public void findsABlockMissingInAFloorOverTheOpen() {
        raise();
        open(1, ROOF - 1, 2);
        assertHole(BlockFace.DOWN, 1, ROOF, 2, 4);
    }

    @Test
    public void findsABlockMissingInTheFloorOfAnOpenPlatform() {
        raise();
        for (int x = -OUTER; x <= OUTER; x++) {
            for (int z = -OUTER; z <= OUTER; z++) {
                open(x, 2 * ROOF, z);
            }
        }
        assertClosed();
        open(1, ROOF - 1, 2);
        assertHole(BlockFace.DOWN, 1, ROOF, 2, 4);
    }

    @Test
    public void findsHalfABlockLeftOpenBySlabs() {
        put(-OUTER, 3, 1, "stone_slab[type=bottom]");
        assertHole(BlockFace.WEST, -OUTER + 1, 3, 1, 2);
    }

    @Test
    public void takesTheNotchOfStairsForAnArch() {
        put(-OUTER, 2, 1, "stone_stairs[facing=north,half=top]");
        assertClosed();
    }

    @Test
    public void leavesOpenDoorwaysAndWindowsAlone() {
        open(0, 0, OUTER);
        open(0, 1, OUTER);
        assertClosed();
        open(OUTER, 2, 0);
        put(OUTER, 1, 0, "oak_fence");
        assertClosed();
    }

    @Test
    public void leavesAWindowOverATableTopAlone() {
        open(-OUTER, 1, 1);
        assertHole(BlockFace.WEST, -OUTER + 1, 1, 1, 4);
        put(-OUTER, 1, 1, "stone_slab[type=top]");
        open(-OUTER, 2, 1);
        assertClosed();
    }

    @Test
    public void leavesAWindowBehindAShelfAlone() {
        put(-OUTER + 1, 1, 1, "oak_shelf[facing=east]");
        open(-OUTER, 2, 1);
        assertHole(BlockFace.WEST, -OUTER + 1, 2, 1, 4);
        open(-OUTER, 1, 1);
        assertClosed();
    }

    @Test
    public void findsTheNotchesOfStairsAlongABeam() {
        put(-OUTER, 2, 1, "stone_stairs[facing=north,half=bottom]");
        put(-OUTER + 1, 2, 1, "stone_stairs[facing=north,half=bottom]");
        put(-OUTER + 1, 2, 2, STONE);
        put(-OUTER + 1, 3, 1, STONE);
        assertHole(BlockFace.WEST, -OUTER + 2, 2, 1, 1);
        put(-OUTER + 2, 1, 1, "stone_stairs[facing=north,half=bottom]");
        assertHole(BlockFace.WEST, -OUTER + 2, 2, 1, 1);
    }

    @Test
    public void leavesTheWayUpAFlightAlone() {
        put(-OUTER + 1, 0, 1, "stone_stairs[facing=west,half=bottom]");
        put(-OUTER, 1, 1, "stone_stairs[facing=west,half=bottom]");
        put(-OUTER, 2, 1, STONE);
        assertClosed();
    }

    @Test
    public void leavesAHatchOverALadderAlone() {
        open(-2, ROOF, 0);
        put(-2, 3, 0, "ladder[facing=east]");
        assertClosed();
    }

    @Test
    public void leavesAStairwellAlone() {
        raise();
        open(1, ROOF - 1, 2);
        put(1, ROOF - 2, 2, "stone_stairs[facing=east]");
        assertClosed();
    }

    @Test
    public void leavesStepsMadeOfSlabsAlone() {
        raise();
        open(1, ROOF - 1, 2);
        open(0, ROOF - 1, 2);
        put(1, ROOF - 2, 2, "stone_slab[type=bottom]");
        assertHole(BlockFace.DOWN, 0, ROOF, 2, 1, ROOF, 2, 8);
        put(0, ROOF - 2, 2, "stone_slab[type=top]");
        assertClosed();
    }

    @Test
    public void aTrapdoorOnTheFloorIsARug() {
        open(0, 0, OUTER);
        open(0, 1, OUTER);
        put(-1, 0, OUTER - 1, STONE);
        put(1, 0, OUTER - 1, STONE);
        put(0, 0, OUTER - 2, "oak_trapdoor[facing=north,half=bottom,open=false]");
        assertClosed();
    }

    @Test
    public void leavesTheLastStepOfSlabsBetweenWallsAlone() {
        open(-1, ROOF, 1);
        put(-1, ROOF - 1, 1, "stone_slab[type=bottom]");
        put(-2, ROOF - 1, 1, STONE);
        put(-1, ROOF - 1, 0, STONE);
        put(-1, ROOF - 1, 2, STONE);
        assertHole(BlockFace.WEST, 0, ROOF - 1, 1, 2);
        put(0, ROOF - 2, 1, "stone_slab[type=top]");
        assertClosed();
    }

    @Test
    public void aCampfireInTheFloorClosesIt() {
        raise();
        put(1, ROOF - 1, 2, "campfire[lit=true]");
        assertClosed();
    }

    @Test
    public void leavesAChimneyAlone() {
        open(1, ROOF, 1);
        for (int y = ROOF + 1; y <= ROOF + 3; y++) {
            put(0, y, 1, STONE);
            put(2, y, 1, STONE);
            put(1, y, 0, STONE);
            put(1, y, 2, STONE);
        }
        assertClosed();
    }

    @Test
    public void leavesTheSpaceUnderAnAwningAlone() {
        for (int x = -OUTER; x <= OUTER; x++) {
            for (int z = OUTER + 1; z <= OUTER + 3; z++) {
                put(x, 3, z, "oak_slab[type=top]");
            }
        }
        assertClosed();
    }
}
