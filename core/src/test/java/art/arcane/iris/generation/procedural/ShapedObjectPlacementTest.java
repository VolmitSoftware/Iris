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

package art.arcane.iris.generation.procedural;

import art.arcane.iris.generation.block.IrisBlockData;
import art.arcane.iris.generation.block.TileData;
import art.arcane.iris.generation.cave.CarvingMode;
import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.structure.object.IObjectPlacer;
import art.arcane.iris.structure.object.IrisAxisRotationClamp;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.iris.structure.object.IrisObjectPlacementScaleInterpolator;
import art.arcane.iris.structure.object.IrisObjectReplace;
import art.arcane.iris.structure.object.IrisObjectRotation;
import art.arcane.iris.structure.object.MirrorImages;
import art.arcane.iris.structure.object.ObjectPlaceMode;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.RNG;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Recipes with stairs, buds and the like turn by quarters only, and what hangs from a ceiling is turned over block by block. */
public class ShapedObjectPlacementTest {
    private static final BlockFace[] SIDES = {BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST};
    private static final int ROOF = 100;
    private static final int SEEDS = 80;

    private ProceduralFixture fixture;
    private IrisObjectRotation.StateRotator previousRotator;

    @Before
    public void bindPlatform() throws URISyntaxException {
        fixture = ProceduralFixture.bind();
        previousRotator = IrisObjectRotation.bindPlatformRotator(ShapedObjectPlacementTest::turned);
    }

    @After
    public void unbindPlatform() {
        IrisObjectRotation.restorePlatformRotator(previousRotator);
        ProceduralFixture.unbind();
    }

    private static NativeBlockState turned(IrisObjectRotation rotation, NativeBlockState state, int spinX, int spinY, int spinZ) {
        for (BlockFace side : SIDES) {
            if (side.key().equals(ProceduralBlocks.propertyValue(state, "facing"))) {
                IrisBlockVector to = rotation.rotate(new IrisBlockVector(side.stepX(), 0, side.stepZ()), quarters(spinX), quarters(spinY), quarters(spinZ));
                for (BlockFace other : SIDES) {
                    if (other.stepX() == Math.round(to.getX()) && other.stepZ() == Math.round(to.getZ())) {
                        return state.withProperty("facing", other.key());
                    }
                }
            }
        }
        return state;
    }

    /** Every platform turns block states in steps of a quarter. */
    private static int quarters(int spin) {
        return 90 * (int) Math.ceil(Math.abs(spin % 360D / 90D));
    }

    private IrisObject recipe(String materials, String parts) {
        return fixture.written("{\"variants\":1,\"materials\":[" + materials + "],\"parts\":[" + parts + "]}").variants().getFirst();
    }

    private IrisObject blocks(String... blocks) {
        return recipe("{\"role\":\"core\",\"block\":\"minecraft:oak_planks\"}", "{\"role\":\"core\",\"blocks\":[" + String.join(",", blocks) + "]}");
    }

    private static String fixed(int right, int up, String block) {
        return "{\"right\":" + right + ",\"up\":" + up + ",\"fixture\":{\"block\":\"" + block + "\"}}";
    }

    /** Stairs on all four sides of a block, longer to the east so that every turn looks different. */
    private IrisObject crossOfStairs() {
        return blocks("{}", "{\"right\":1}", "{\"right\":2,\"form\":\"STAIRS\",\"turn\":90}", "{\"right\":-1,\"form\":\"STAIRS\",\"turn\":270}",
                "{\"out\":1,\"form\":\"STAIRS\",\"turn\":0}", "{\"out\":-1,\"form\":\"STAIRS\",\"turn\":180}");
    }

    /** The same cross of plain blocks. */
    private IrisObject crossOfPlanks() {
        return blocks("{}", "{\"right\":1}", "{\"right\":2}", "{\"right\":-1}", "{\"out\":1}", "{\"out\":-1}");
    }

    private static IrisObjectRotation every(double interval) {
        IrisObjectRotation rotation = new IrisObjectRotation();
        rotation.setYAxis(new IrisAxisRotationClamp(true, false, 0, 0, interval));
        return rotation;
    }

    private Map<String, String> standing(IrisObject object, IrisObjectRotation rotation, RNG rng) {
        World world = new World();
        IrisObjectPlacement placement = new IrisObjectPlacement().setRotation(rotation).setMode(ObjectPlaceMode.STRUCTURE_PIECE);
        assertTrue(object.place(0, 50, 0, world, placement, rng, fixture.data()) >= 0);
        return world.blocks;
    }

    private Map<String, String> standing(IrisObject object, IrisObjectRotation rotation) {
        return standing(object, rotation, new RNG(1));
    }

    private Set<Map<String, String>> quarterTurns(IrisObject object) {
        Set<Map<String, String>> turns = new HashSet<>();
        for (int degrees = 0; degrees < 360; degrees += 90) {
            turns.add(standing(object, IrisObjectRotation.of(0, degrees, 0)));
        }
        assertEquals(4, turns.size());
        return turns;
    }

    @Test
    public void aCrossOfStairsAtFortyFiveDegreesTurnsAQuarter() {
        IrisObject cross = crossOfStairs();
        assertEquals(6, cross.getBlocks().size());
        for (int[] angle : new int[][]{{45, 90}, {44, 0}, {60, 90}, {135, 180}, {200, 180}, {315, 0}, {350, 0}}) {
            assertEquals("asked for " + angle[0], standing(cross, IrisObjectRotation.of(0, angle[1], 0)),
                    standing(cross, IrisObjectRotation.of(0, angle[0], 0)));
        }
    }

    @Test
    public void rolledAnglesGoToTheNearestQuarterAndTakeAsManyDraws() {
        IrisObject cross = crossOfStairs();
        Set<Map<String, String>> quarters = quarterTurns(cross);
        for (double interval : new double[]{45, 30, 0}) {
            Set<Map<String, String>> seen = new HashSet<>();
            for (int seed = 0; seed < SEEDS; seed++) {
                RNG free = new RNG(seed);
                RNG right = new RNG(seed);
                seen.add(standing(cross, every(interval), free));
                standing(cross, every(90), right);
                assertEquals(right.nextLong(), free.nextLong());
            }
            assertEquals("every " + interval, quarters, seen);
        }
    }

    @Test
    public void tiltsAreLeftOutUnlessTheyAreQuarters() {
        IrisObject cross = crossOfStairs();
        assertEquals(standing(cross, IrisObjectRotation.of(0, 90, 0)), standing(cross, IrisObjectRotation.of(20, 90, -10)));
        assertEquals(standing(cross, IrisObjectRotation.of(180, 90, 0)), standing(cross, IrisObjectRotation.of(180, 100, 7)));

        IrisObjectRotation leaning = every(90);
        leaning.setXAxis(new IrisAxisRotationClamp(true, false, -9, 9, 1));
        Set<Map<String, String>> seen = new HashSet<>();
        for (int seed = 0; seed < SEEDS; seed++) {
            seen.add(standing(cross, leaning, new RNG(seed)));
        }
        assertEquals(quarterTurns(cross), seen);
    }

    @Test
    public void plainBlocksAndSavedModelsStillTurnFreely() {
        IrisObject plain = crossOfPlanks();
        IrisObject saved = crossOfStairs();
        saved.setDetails(null);
        for (IrisObject object : List.of(plain, saved)) {
            assertFalse(quarterTurns(object).contains(standing(object, IrisObjectRotation.of(0, 45, 0))));
        }
    }

    @Test
    public void copiesImagesAndScaledObjectsTurnTheSame() {
        IrisObject cross = crossOfStairs();
        for (IrisObject object : List.of(cross.copy(), MirrorImages.of(cross), cross.scaled(2, IrisObjectPlacementScaleInterpolator.NONE))) {
            assertEquals(standing(object, IrisObjectRotation.of(0, 90, 0)), standing(object, IrisObjectRotation.of(0, 45, 0)));
        }
    }

    /** A block above every column at ROOF, as a cave has. */
    private Map<String, String> hanging(IrisObject object, IrisObjectPlacement placement) {
        World world = new World();
        placement.setMode(ObjectPlaceMode.CEILING_HANG).setCarvingSupport(CarvingMode.ANYWHERE).setRequireSurfaceSupport(false);
        assertTrue(object.place(0, ROOF - 1 - Math.floorDiv(object.getH(), 2), 0, world, placement, new RNG(1), fixture.data()) >= 0);
        return world.blocks;
    }

    @Test
    public void whatHangsIsTurnedOverBlockByBlock() {
        String dripstone = "minecraft:pointed_dripstone[thickness=%s,vertical_direction=up,waterlogged=false]";
        IrisObject column = blocks("{}", "{\"right\":1}", "{\"right\":2}", "{\"right\":3}", "{\"right\":4}",
                fixed(0, 1, dripstone.formatted("base")), fixed(0, 2, dripstone.formatted("frustum")), fixed(0, 3, dripstone.formatted("tip")),
                fixed(1, 1, "minecraft:oak_slab[type=bottom]"), fixed(2, 1, "minecraft:amethyst_cluster[facing=up,waterlogged=false]"),
                fixed(3, 1, "minecraft:glow_lichen[down=true,east=true,north=false,south=false,up=false,west=false]"),
                fixed(4, 1, "minecraft:oak_stairs[facing=west,half=bottom]"), fixed(4, 2, "minecraft:lantern[hanging=false]"));
        Map<Integer, List<String>> columns = new TreeMap<>();
        hanging(column, new IrisObjectPlacement().setRotation(IrisObjectRotation.of(0, 0, 0))).forEach((at, key) -> {
            int[] position = BakedBlocks.position(at);
            columns.computeIfAbsent(position[0], ignored -> new ArrayList<>()).add((ROOF - position[1]) + " " + key);
        });
        List<List<String>> hung = new ArrayList<>(columns.values());
        hung.forEach(blocks -> blocks.sort(String::compareTo));
        String under = "minecraft:pointed_dripstone[thickness=%s,vertical_direction=down,waterlogged=false]";
        String roof = "1 minecraft:oak_planks";
        assertEquals(List.of(
                List.of(roof, "2 " + under.formatted("base"), "3 " + under.formatted("frustum"), "4 " + under.formatted("tip")),
                List.of(roof, "2 minecraft:oak_slab[type=top,waterlogged=false]"),
                List.of(roof, "2 minecraft:amethyst_cluster[facing=down,waterlogged=false]"),
                List.of(roof, "2 minecraft:glow_lichen[down=false,east=true,north=false,south=false,up=true,west=false]"),
                List.of(roof, "2 minecraft:oak_stairs[facing=west,half=top,shape=straight,waterlogged=false]", "3 minecraft:lantern[hanging=true,waterlogged=false]")), hung);
    }

    @Test
    public void savedModelsAndEditedBlocksAreTurnedOverToo() {
        IrisObject saved = new IrisObject(1, 3, 1);
        saved.setUnsigned(0, 0, 0, block("minecraft:oak_planks"));
        saved.setUnsigned(0, 1, 0, block("minecraft:vine[east=false,north=true,south=false,up=false,west=false]"));
        saved.setUnsigned(0, 2, 0, block("minecraft:oak_stairs[facing=west,half=top]"));
        IrisMaterialPalette slabs = new IrisMaterialPalette();
        slabs.setPalette(new KList<>(new IrisBlockData("minecraft:oak_slab[type=bottom]")));
        IrisObjectPlacement placement = new IrisObjectPlacement().setRotation(IrisObjectRotation.of(0, 0, 0));
        placement.setEdit(new KList<>(new IrisObjectReplace().setFind(new KList<>(new IrisBlockData("minecraft:oak_stairs"))).setReplace(slabs)));
        assertEquals(Map.of("0,99,0", "minecraft:oak_planks", "0,98,0", "minecraft:vine[east=false,north=true,south=false,up=false,west=false]",
                "0,97,0", "minecraft:oak_slab[type=top,waterlogged=false]"), hanging(saved, placement));
    }

    private static NativeBlockState block(String key) {
        return IrisPlatforms.get().registries().block(key);
    }

    private static final class World implements IObjectPlacer {
        private final Map<String, String> blocks = new TreeMap<>();

        @Override
        public void set(int x, int y, int z, NativeBlockState state) {
            blocks.put(BakedBlocks.at(x, y, z), state.key());
        }

        @Override
        public NativeBlockState get(int x, int y, int z) {
            return block("minecraft:air");
        }

        @Override
        public CaveCell caveCell(int x, int y, int z) {
            return y >= ROOF ? CaveCell.GROUND : CaveCell.OPEN;
        }

        @Override
        public boolean isSolid(int x, int y, int z) {
            return y >= ROOF;
        }

        @Override
        public int getHighest(int x, int z, IrisData data) {
            return 0;
        }

        @Override
        public int getHighest(int x, int z, IrisData data, boolean ignoreFluid) {
            return 0;
        }

        @Override
        public boolean isPreventingDecay() {
            return false;
        }

        @Override
        public boolean isCarved(int x, int y, int z) {
            return y < ROOF;
        }

        @Override
        public boolean isUnderwater(int x, int z) {
            return false;
        }

        @Override
        public int getFluidHeight() {
            return 0;
        }

        @Override
        public boolean isDebugSmartBore() {
            return false;
        }

        @Override
        public void setTile(int x, int y, int z, TileData tile) {
        }

        @Override
        public <T> void setData(int x, int y, int z, T data) {
        }

        @Override
        public <T> T getData(int x, int y, int z, Class<T> type) {
            return null;
        }

        @Override
        public Engine getEngine() {
            return null;
        }
    }
}
