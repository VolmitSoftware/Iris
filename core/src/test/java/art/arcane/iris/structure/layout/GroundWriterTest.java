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

import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.generation.procedural.GameLikeBlocks;
import art.arcane.iris.generation.procedural.ProceduralInputs;
import art.arcane.iris.generation.procedural.built.BlockForm;
import art.arcane.iris.generation.procedural.built.BlockShape;
import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.structure.layout.GroundColumn.Kind;
import art.arcane.iris.structure.layout.PieceCatalog.PieceSize;
import art.arcane.iris.testsupport.MockPackData;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class GroundWriterTest {
    private final Land land = new Land();
    private final GroundWorks works = new GroundWorks();

    @Before
    public void bindBlocks() {
        new GameLikeBlocks().bind();
    }

    @After
    public void unbindBlocks() {
        IrisPlatforms.unbind();
    }

    @Test
    public void everyColumnEndsAtItsHeight() {
        for (int y = 60; y <= 80; y++) {
            works.set(y, 0, new GroundColumn(y, Kind.GROUND, GroundSurface.NATURAL, 4));
        }

        write(SampleLand.flat());

        for (int y = 60; y <= 80; y++) {
            assertEquals("minecraft:grass_block", land.at(y, y, 0));
            assertEquals("minecraft:dirt", land.at(y, y - 1, 0));
            for (int above = y + 1; above <= Math.max(y + 4, 70); above++) {
                assertNull("open at " + above + " over " + y, land.at(y, above, 0));
            }
        }
        assertEquals("the column beside keeps its ground", "minecraft:grass_block", land.at(59, 70, 0));
    }

    @Test
    public void treesInTheHeadroomGoAndOnesAboveItStay() {
        land.set(0, 72, 0, "minecraft:oak_log[axis=y]");
        land.set(0, 76, 0, "minecraft:oak_leaves");
        works.set(0, 0, new GroundColumn(70, Kind.GROUND, GroundSurface.NATURAL, 5));

        write(SampleLand.flat());

        assertNull(land.at(0, 72, 0));
        assertEquals("minecraft:oak_leaves", land.material(0, 76, 0));
    }

    @Test
    public void nothingHangsOverACutColumn() {
        for (int y = 40; y <= 71; y++) {
            land.smooth(y, 71, 0, "minecraft:stone_slab");
            works.set(y, 0, new GroundColumn(y, Kind.GROUND, GroundSurface.NATURAL, 5));
        }
        land.smooth(0, 71, 1, "minecraft:stone_slab");
        works.set(0, 1, new GroundColumn(70, Kind.GROUND, GroundSurface.BARE, 5));

        write(SampleLand.flat());

        for (int y = 40; y < 70; y++) {
            for (int above = y + 1; above <= 76; above++) {
                assertNull("hangs at " + above + " over " + y, land.at(y, above, 0));
            }
        }
        assertEquals("lies on the land that stays", "minecraft:stone_slab", land.at(70, 71, 0));
        assertEquals("minecraft:grass_block", land.at(71, 71, 0));
        assertNull("in the way on bared ground", land.at(0, 71, 1));
    }

    @Test
    public void aPavedColumnShowsItsPavingAndStaysBare() {
        works.set(0, 0, new GroundColumn(70, Kind.GROUND, GroundSurface.paved(palette("gravel")), 3));
        works.set(1, 0, new GroundColumn(71, Kind.GROUND, GroundSurface.NATURAL, 3));
        works.set(2, 0, new GroundColumn(70, Kind.GROUND, GroundSurface.NATURAL, 3));

        write(SampleLand.flat());

        assertEquals("minecraft:gravel", land.at(0, 70, 0));
        assertEquals(GroundFinish.BARE, land.finished.get(GroundWorks.key(0, 0)));
        assertEquals(GroundFinish.PLANTED, land.finished.get(GroundWorks.key(1, 0)));
        assertEquals("left as it was", GroundFinish.KEPT, land.finished.get(GroundWorks.key(2, 0)));
    }

    @Test
    public void theLandAroundAPavedColumnIsKeptInsideTheBounds() {
        works.set(0, 0, new GroundColumn(70, Kind.GROUND, GroundSurface.paved(palette("gravel")), 3));
        works.keepAround(3, new LayoutBounds(-2, -10, 10, 10));

        write(SampleLand.flat());

        assertEquals(GroundFinish.BARE, land.finished.get(GroundWorks.key(0, 0)));
        assertEquals(GroundFinish.KEPT, land.finished.get(GroundWorks.key(3, -3)));
        assertEquals(GroundFinish.KEPT, land.finished.get(GroundWorks.key(-2, 3)));
        assertNull("outside the bounds", land.finished.get(GroundWorks.key(-3, 0)));
        assertNull("too far", land.finished.get(GroundWorks.key(4, 0)));
    }

    @Test
    public void waterOverAColumnIsNeverEmptied() {
        SampleLand river = SampleLand.river(0, 4);
        works.set(2, 0, new GroundColumn(50, Kind.GROUND, GroundSurface.BARE, 20));
        works.set(3, 0, new GroundColumn(68, Kind.DECK, GroundSurface.paved(palette("oak_planks")), 3));

        write(river);

        for (int y = 57; y <= 66; y++) {
            assertEquals("minecraft:water", land.at(river, 2, y));
            assertEquals("minecraft:water", land.at(river, 3, y));
        }
        assertEquals("minecraft:oak_planks", land.at(3, 68, 0));
        assertEquals("the bed under a deck stays", "minecraft:grass_block", land.at(river, 3, 56));
    }

    @Test
    public void raisedBlocksStandOnTheColumnCutAndTurned() {
        IrisMaterialPalette bricks = palette("stone_bricks");
        works.raise(0, 0, new GroundRun(68, 72, bricks, BlockShape.FULL, 0));
        works.raise(0, 0, new GroundRun(73, 73, bricks, BlockShape.facing(BlockForm.STAIRS, BlockFace.EAST), 0));
        works.raise(1, 0, new GroundRun(71, 71, bricks, BlockShape.of(BlockForm.WALL), 0));

        write(SampleLand.flat());

        for (int y = 68; y <= 72; y++) {
            assertEquals("minecraft:stone_bricks", land.at(0, y, 0));
        }
        assertEquals("minecraft:stone_brick_stairs", land.material(0, 73, 0));
        assertTrue(land.at(0, 73, 0), land.at(0, 73, 0).contains("facing=east"));
        assertTrue("joins the masonry beside it: " + land.at(1, 71, 0), land.at(1, 71, 0).contains("west=low"));
    }

    @Test
    public void agedBlocksCrackAndGatherMossLowDown() {
        for (int x = 0; x < 60; x++) {
            works.raise(x, 0, new GroundRun(71, 82, palette("stone_bricks"), BlockShape.FULL, 1));
            works.raise(x + 60, 0, new GroundRun(71, 82, palette("stone_bricks"), BlockShape.FULL, 0));
        }

        write(SampleLand.flat());

        int cracked = 0;
        int mossyBelow = 0;
        int mossyAbove = 0;
        for (int x = 0; x < 60; x++) {
            for (int y = 71; y <= 82; y++) {
                String block = land.at(x, y, 0);
                cracked += block.contains("cracked") ? 1 : 0;
                mossyBelow += block.contains("mossy") && y <= 74 ? 1 : 0;
                mossyAbove += block.contains("mossy") && y >= 79 ? 1 : 0;
                assertEquals("minecraft:stone_bricks", land.at(x + 60, y, 0));
            }
        }
        assertTrue("cracked " + cracked, cracked > 60);
        assertTrue(mossyBelow + " low and " + mossyAbove + " high", mossyBelow > 1.3 * mossyAbove && mossyAbove > 0);
    }

    @Test
    public void nothingIsOpenUnderAPathAcrossARaisedPad() {
        SampleLand slope = new SampleLand((x, z) -> 70 - Math.max(0, x), SampleLand.DRY_LEVEL);
        LayoutDraft draft = new LayoutDraft(new LayoutContext(null, 0, 71, 0, 48, 1, false, ProceduralInputs.NONE, slope, new SamplePieces()));
        draft.pad(new LayoutBounds(0, -6, 16, 6), 70, GroundSurface.NATURAL, 3);
        draft.path(-8, 0, 16, 0, 3, GroundSurface.paved(palette("gravel")), GroundSurface.paved(palette("oak_planks")), 3);
        draft.place("post", new PieceSize(1, 1, 1, 0), 0, 71, 5, BlockFace.SOUTH, ProceduralInputs.NONE, 1);
        draft.finish().ground().forEach((key, column) -> works.set(GroundWorks.x(key), GroundWorks.z(key), column));

        write(slope);

        for (int x = 0; x <= 16; x++) {
            assertEquals("minecraft:gravel", land.at(x, 70, 0));
            for (int y = slope.ground(x, 0); y <= 70; y++) {
                assertNotNull("open under the path at " + x + "," + y, land.at(x, y, 0));
            }
        }
    }

    @Test
    public void aFoundationReachesTheFloorOfADeepCave() {
        for (int y = 40; y <= 71; y++) {
            land.open.put(Land.key(0, y, 0), true);
            land.open.put(Land.key(1, y, 0), y <= 68);
            land.open.put(Land.key(2, y, 0), y <= 67);
        }
        for (int x = 0; x <= 2; x++) {
            works.set(x, 0, new GroundColumn(70, Kind.GROUND, GroundSurface.NATURAL, 3));
        }

        write(SampleLand.flat());

        for (int y = 40; y <= 70; y++) {
            assertEquals("under the open floor at " + y, false, land.isOpen(0, y, 0));
            assertEquals("under the thin roof at " + y, false, land.isOpen(1, y, 0));
        }
        assertTrue("a cave under a roof that holds is left alone", land.isOpen(2, 60, 0));
    }

    @Test
    public void aCaveUnderAColumnIsClosed() {
        for (int y = 66; y <= 70; y++) {
            land.open.put(Land.key(0, y, 0), true);
        }
        works.set(0, 0, new GroundColumn(70, Kind.GROUND, GroundSurface.NATURAL, 3));

        write(SampleLand.flat());

        for (int y = 66; y <= 70; y++) {
            assertEquals("solid at " + y, false, land.isOpen(0, y, 0));
        }
    }

    @Test
    public void aCaveThatOpensInTheSurfaceIsClosedWithTheSoilOfTheLand() {
        for (int y = 40; y <= 70; y++) {
            land.open.put(Land.key(0, y, 0), true);
        }
        works.set(0, 0, new GroundColumn(70, Kind.GROUND, GroundSurface.NATURAL, 0));

        write(SampleLand.flat());

        for (int y = 40; y <= 70; y++) {
            assertEquals("at " + y, y == 70 ? "minecraft:grass_block" : y > 66 ? "minecraft:dirt" : "minecraft:stone", land.at(0, y, 0));
        }
        assertEquals("plants grow on it", GroundFinish.PLANTED, land.finished.get(GroundWorks.key(0, 0)));
    }

    @Test
    public void aHighFillShowsRockUnderItsSoil() {
        works.set(0, 0, new GroundColumn(84, Kind.GROUND, GroundSurface.NATURAL, 3));

        write(SampleLand.flat());

        assertEquals("minecraft:grass_block", land.at(0, 84, 0));
        for (int y = 71; y <= 83; y++) {
            assertEquals("at " + y, y > 80 ? "minecraft:dirt" : "minecraft:stone", land.at(0, y, 0));
        }
    }

    @Test
    public void heldGroundShowsItsWallDownToTheColumnBeside() {
        works.set(0, 0, new GroundColumn(76, Kind.GROUND, GroundSurface.NATURAL.withFill(palette("cobblestone")), 3));

        write(SampleLand.flat());

        assertEquals("minecraft:grass_block", land.at(0, 76, 0));
        for (int y = 70; y <= 75; y++) {
            assertEquals("minecraft:cobblestone", land.at(0, y, 0));
        }
    }

    @Test
    public void stairsLeadUpTheSlope() {
        IrisMaterialPalette stairs = palette("cobblestone_stairs");
        for (int z = 0; z <= 2; z++) {
            works.set(0, z, new GroundColumn(70 + z, Kind.GROUND, GroundSurface.paved(z == 0 ? palette("gravel") : stairs), 3));
            works.set(5 + z, 10, new GroundColumn(72 - z, Kind.GROUND, GroundSurface.paved(z == 2 ? palette("gravel") : stairs), 3));
        }
        works.set(10, 10, new GroundColumn(71, Kind.GROUND, GroundSurface.paved(stairs), 3));
        works.set(9, 10, new GroundColumn(70, Kind.GROUND, GroundSurface.paved(palette("gravel")), 3));
        works.set(10, 11, new GroundColumn(70, Kind.GROUND, GroundSurface.paved(palette("gravel")), 3));

        write(SampleLand.flat());

        assertEquals("south", property(land.at(0, 71, 1), "facing"));
        assertEquals("south", property(land.at(0, 72, 2), "facing"));
        assertEquals("west", property(land.at(6, 71, 10), "facing"));
        assertEquals("straight", property(land.at(6, 71, 10), "shape"));
        String corner = land.at(10, 71, 10);
        assertEquals("high to the north east only", true, "north".equals(property(corner, "facing")) && "outer_right".equals(property(corner, "shape"))
                || "east".equals(property(corner, "facing")) && "outer_left".equals(property(corner, "shape")));
    }

    @Test
    public void fencesDoNotConnectToPlants() {
        works.set(0, 0, new GroundColumn(70, Kind.GROUND, GroundSurface.BARE, 3, new GroundFence(palette("oak_fence"), 1)));
        works.set(1, 0, new GroundColumn(70, Kind.GROUND, GroundSurface.BARE, 3, new GroundFence(palette("wheat"), 1, false)));
        works.set(2, 0, new GroundColumn(71, Kind.GROUND, GroundSurface.BARE, 3, new GroundFence(palette("wheat"), 1, false)));
        works.set(3, 0, new GroundColumn(72, Kind.GROUND, GroundSurface.BARE, 3, new GroundFence(palette("oak_fence"), 1)));

        write(SampleLand.flat());

        assertEquals("false", property(0, 71, "east"));
        assertEquals("false", property(3, 73, "west"));
        assertNull("no second one on top", land.at(1, 72, 0));
        assertNull(land.at(2, 73, 0));
    }

    @Test
    public void fencesConnectAlongTheirRunAndAcrossSteps() {
        GroundFence fence = new GroundFence(palette("oak_fence"), 1);
        for (int x = 0; x < 3; x++) {
            works.set(x, 0, new GroundColumn(x == 2 ? 71 : 70, Kind.GROUND, GroundSurface.BARE, 3, fence));
        }

        write(SampleLand.flat());

        assertEquals("true", property(0, 71, "east"));
        assertEquals("false", property(0, 71, "west"));
        assertEquals("true", property(1, 71, "west"));
        assertEquals("the lower one reaches up to the step", "true", property(1, 72, "east"));
        assertEquals("true", property(2, 72, "west"));
        assertNull(land.at(2, 73, 0));
    }

    @Test
    public void wallsConnectLowAndStandAsPostsOnlyWhereTheyTurnOrEnd() {
        GroundFence fence = new GroundFence(palette("cobblestone_wall"), 2);
        for (int x = 0; x < 3; x++) {
            works.set(x, 0, new GroundColumn(70, Kind.GROUND, GroundSurface.BARE, 3, fence));
        }

        write(SampleLand.flat());

        assertEquals("tall", property(1, 71, "west"));
        assertEquals("low", property(1, 72, "west"));
        assertEquals("false", property(1, 72, "up"));
        assertEquals("true", property(0, 72, "up"));
        assertEquals("none", property(0, 72, "west"));
    }

    @Test
    public void chunksThatGenerateInAnyOrderShapeTheSameGround() {
        Random random = new Random(3);
        GroundFence fence = new GroundFence(palette("oak_fence"), 1);
        for (int x = -30; x <= 30; x++) {
            for (int z = -30; z <= 30; z++) {
                if (random.nextInt(3) > 0) {
                    works.set(x, z, new GroundColumn(66 + random.nextInt(9), random.nextInt(4) == 0 ? Kind.DECK : Kind.GROUND,
                            random.nextBoolean() ? GroundSurface.NATURAL : GroundSurface.paved(palette("gravel")), 3, random.nextInt(4) == 0 ? fence : null));
                }
                if (random.nextInt(9) == 0) {
                    works.raise(x, z, new GroundRun(72, 75, palette("stone_bricks"), BlockShape.FULL, 0));
                }
                if (random.nextInt(4) == 0) {
                    land.set(x, 70 + random.nextInt(8), z, "minecraft:oak_leaves");
                }
            }
        }
        works.keepAround(3, new LayoutBounds(-33, -33, 32, 32));
        Map<Long, String> trees = new HashMap<>(land.written);
        LayoutTerrain hills = SampleLand.hills(5);
        write(hills);
        Map<Long, String> whole = new HashMap<>(land.written);
        Map<Long, GroundFinish> finished = new HashMap<>(land.finished);
        List<LayoutBounds> parts = new ArrayList<>();
        works.chunks().forEach((long chunk) -> parts.add(new LayoutBounds(GroundWorks.x(chunk) << 4, GroundWorks.z(chunk) << 4, GroundWorks.x(chunk) << 4 | 15, GroundWorks.z(chunk) << 4 | 15)));
        assertEquals("from -3 to 2 both ways", 36, parts.size());

        for (int turn = 0; turn < 4; turn++) {
            Collections.shuffle(parts, random);
            land.written.clear();
            land.written.putAll(trees);
            land.finished.clear();
            parts.forEach(part -> GroundWriter.write(MockPackData.create(), works, hills, land, 11, part));

            assertEquals(whole, land.written);
            assertEquals(finished, land.finished);
        }
    }

    private String property(int x, int y, String name) {
        return property(land.at(x, y, 0), name);
    }

    private static String property(String block, String name) {
        Matcher value = Pattern.compile("[\\[,]" + name + "=(\\w+)").matcher(String.valueOf(block));
        return value.find() ? value.group(1) : null;
    }

    private void write(LayoutTerrain terrain) {
        land.terrain = terrain;
        GroundWriter.write(MockPackData.create(), works, terrain, land, 11);
    }

    private static IrisMaterialPalette palette(String block) {
        return new IrisMaterialPalette().qclear().qadd("minecraft:" + block);
    }

    /** Grass over dirt over stone, with what was written on top; an empty string is dug out. */
    private static final class Land implements GroundSpace {
        private final Map<Long, String> written = new HashMap<>();
        /** What the terrain itself lays over its surface, which no object owns. */
        private final Map<Long, String> smoothed = new HashMap<>();
        private final Map<Long, Boolean> open = new HashMap<>();
        private final Map<Long, GroundFinish> finished = new HashMap<>();
        private LayoutTerrain terrain = SampleLand.flat();

        private static long key(int x, int y, int z) {
            return (long) x << 40 | (long) (z & 0xFFFFF) << 20 | y & 0xFFFFF;
        }

        void set(int x, int y, int z, String state) {
            written.put(key(x, y, z), state);
        }

        void smooth(int x, int y, int z, String state) {
            smoothed.put(key(x, y, z), state);
        }

        String at(int x, int y, int z) {
            return at(terrain, x, y, z);
        }

        String at(LayoutTerrain land, int x, int y) {
            return at(land, x, y, 0);
        }

        private String at(LayoutTerrain land, int x, int y, int z) {
            String state = written.get(key(x, y, z));
            if (state != null) {
                return state.isEmpty() ? null : state;
            }
            if (smoothed.containsKey(key(x, y, z))) {
                return smoothed.get(key(x, y, z));
            }
            int ground = land.ground(x, z);
            return y > ground ? land.isWater(x, z) && y <= land.waterSurface(x, z) ? "minecraft:water" : null
                    : isOpen(x, y, z) ? null : y == ground ? "minecraft:grass_block" : y > ground - 4 ? "minecraft:dirt" : "minecraft:stone";
        }

        String material(int x, int y, int z) {
            String state = at(x, y, z);
            return state == null ? null : state.replaceAll("\\[.*", "");
        }

        @Override
        public NativeBlockState terrain(int x, int y, int z) {
            return isOpen(x, y, z) ? null : uncarved(x, y, z);
        }

        @Override
        public NativeBlockState uncarved(int x, int y, int z) {
            int ground = terrain.ground(x, z);
            return y > ground ? null : B.getState(y == ground ? "minecraft:grass_block" : y > ground - 4 ? "minecraft:dirt" : "minecraft:stone");
        }

        @Override
        public boolean isOpen(int x, int y, int z) {
            return open.getOrDefault(key(x, y, z), false);
        }

        @Override
        public boolean isFlooded(int x, int y, int z) {
            return false;
        }

        @Override
        public void put(int x, int y, int z, NativeBlockState block) {
            open.remove(key(x, y, z));
            written.put(key(x, y, z), block.key());
        }

        @Override
        public void dig(int x, int y, int z) {
            written.put(key(x, y, z), "");
        }

        @Override
        public void clear(int x, int y, int z) {
            written.remove(key(x, y, z));
        }

        @Override
        public void finish(int x, int y, int z, GroundFinish finish) {
            finished.put(GroundWorks.key(x, z), finish);
        }
    }
}
