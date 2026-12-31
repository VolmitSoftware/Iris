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

package art.arcane.iris.structure.object;

import art.arcane.iris.generation.block.DataProvider;
import art.arcane.iris.generation.decoration.tree.TreeGrounding;
import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.generation.procedural.GameLikeBlocks;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.RNG;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;

/** A mirrored object is the same building seen in a mirror, block states included. */
public class ObjectMirrorTest {
    @Before
    public void bindGameLikePlatform() {
        new GameLikeBlocks().bind();
    }

    @After
    public void unbindPlatform() {
        IrisPlatforms.unbind();
    }

    private static NativeBlockState block(String key) {
        return IrisPlatforms.get().registries().block(key);
    }

    @Test
    public void statesFlipFromEastToWest() {
        Map<String, String> flips = Map.ofEntries(
                Map.entry("minecraft:barrel[facing=east,open=false]", "minecraft:barrel[facing=west,open=false]"),
                Map.entry("minecraft:barrel[facing=north,open=true]", "minecraft:barrel[facing=north,open=true]"),
                Map.entry("minecraft:oak_stairs[facing=west,half=top,shape=inner_left,waterlogged=true]", "minecraft:oak_stairs[facing=east,half=top,shape=inner_right,waterlogged=true]"),
                Map.entry("minecraft:oak_door[facing=south,half=lower,hinge=left,open=true,powered=false]", "minecraft:oak_door[facing=south,half=lower,hinge=right,open=true,powered=false]"),
                Map.entry("minecraft:chest[facing=south,type=left,waterlogged=false]", "minecraft:chest[facing=south,type=right,waterlogged=false]"),
                Map.entry("minecraft:oak_fence[east=true,north=true,south=false,waterlogged=false,west=false]", "minecraft:oak_fence[east=false,north=true,south=false,waterlogged=false,west=true]"),
                Map.entry("minecraft:stone_brick_wall[east=tall,north=none,south=none,up=true,waterlogged=false,west=low]", "minecraft:stone_brick_wall[east=low,north=none,south=none,up=true,waterlogged=false,west=tall]"),
                Map.entry("minecraft:oak_log[axis=x]", "minecraft:oak_log[axis=x]"),
                Map.entry("minecraft:oak_sign[rotation=4]", "minecraft:oak_sign[rotation=12]"),
                Map.entry("minecraft:oak_sign[rotation=0]", "minecraft:oak_sign[rotation=0]"),
                Map.entry("minecraft:rail[shape=ascending_east]", "minecraft:rail[shape=ascending_west]"),
                Map.entry("minecraft:rail[shape=south_west]", "minecraft:rail[shape=south_east]"),
                Map.entry("minecraft:crafter[orientation=up_west]", "minecraft:crafter[orientation=up_east]"),
                Map.entry("minecraft:oak_slab[type=top,waterlogged=false]", "minecraft:oak_slab[type=top,waterlogged=false]"),
                Map.entry("minecraft:stone", "minecraft:stone"));
        flips.forEach((key, flipped) -> {
            assertEquals(flipped, MirrorImages.flipped(block(key)).key());
            assertEquals("twice is as it was", key, MirrorImages.flipped(MirrorImages.flipped(block(key))).key());
        });
    }

    @Test
    public void statesTurnOver() {
        Map<String, String> turns = Map.ofEntries(
                Map.entry("minecraft:pointed_dripstone[thickness=tip,vertical_direction=up,waterlogged=false]", "minecraft:pointed_dripstone[thickness=tip,vertical_direction=down,waterlogged=false]"),
                Map.entry("minecraft:oak_stairs[facing=west,half=bottom,shape=inner_left,waterlogged=true]", "minecraft:oak_stairs[facing=west,half=top,shape=inner_left,waterlogged=true]"),
                Map.entry("minecraft:oak_slab[type=bottom,waterlogged=false]", "minecraft:oak_slab[type=top,waterlogged=false]"),
                Map.entry("minecraft:oak_slab[type=double,waterlogged=false]", "minecraft:oak_slab[type=double,waterlogged=false]"),
                Map.entry("minecraft:oak_trapdoor[facing=north,half=top,open=true,powered=false,waterlogged=false]", "minecraft:oak_trapdoor[facing=north,half=bottom,open=true,powered=false,waterlogged=false]"),
                Map.entry("minecraft:peony[half=lower]", "minecraft:peony[half=upper]"),
                Map.entry("minecraft:amethyst_cluster[facing=up,waterlogged=false]", "minecraft:amethyst_cluster[facing=down,waterlogged=false]"),
                Map.entry("minecraft:amethyst_cluster[facing=east,waterlogged=false]", "minecraft:amethyst_cluster[facing=east,waterlogged=false]"),
                Map.entry("minecraft:lever[face=floor,facing=north,powered=false]", "minecraft:lever[face=ceiling,facing=north,powered=false]"),
                Map.entry("minecraft:lever[face=wall,facing=north,powered=false]", "minecraft:lever[face=wall,facing=north,powered=false]"),
                Map.entry("minecraft:bell[attachment=floor,facing=north,powered=false]", "minecraft:bell[attachment=ceiling,facing=north,powered=false]"),
                Map.entry("minecraft:lantern[hanging=false,waterlogged=false]", "minecraft:lantern[hanging=true,waterlogged=false]"),
                Map.entry("minecraft:glow_lichen[down=true,east=false,north=true,south=false,up=false,waterlogged=false,west=false]", "minecraft:glow_lichen[down=false,east=false,north=true,south=false,up=true,waterlogged=false,west=false]"),
                Map.entry("minecraft:vine[east=false,north=false,south=false,up=true,west=true]", "minecraft:vine[east=false,north=false,south=false,up=true,west=true]"),
                Map.entry("minecraft:stone_brick_wall[east=tall,north=none,south=none,up=true,waterlogged=false,west=low]", "minecraft:stone_brick_wall[east=tall,north=none,south=none,up=true,waterlogged=false,west=low]"),
                Map.entry("minecraft:redstone_wire[east=up,north=side,power=0,south=none,west=none]", "minecraft:redstone_wire[east=up,north=side,power=0,south=none,west=none]"),
                Map.entry("minecraft:crafter[orientation=up_west]", "minecraft:crafter[orientation=down_west]"),
                Map.entry("minecraft:crafter[orientation=north_up]", "minecraft:crafter[orientation=north_up]"),
                Map.entry("minecraft:oak_log[axis=y]", "minecraft:oak_log[axis=y]"),
                Map.entry("minecraft:stone", "minecraft:stone"));
        turns.forEach((key, over) -> {
            assertEquals(over, MirrorImages.turnedOver(block(key)).key());
            assertEquals("twice is as it was", key, MirrorImages.turnedOver(MirrorImages.turnedOver(block(key))).key());
        });
    }

    private static IrisObject wide(int width) {
        IrisObject object = new IrisObject(width, 1, 1);
        object.setLoadKey("wide");
        for (int x = 0; x < width; x++) {
            object.getBlocks().put(object.getSigned(x, 0, 0), block(x == 0 ? "minecraft:barrel[facing=west]" : "minecraft:stone"));
        }
        return object;
    }

    @Test
    public void changingOrReclaimingAnObjectDropsItsOldMirror() {
        IrisObject source = wide(5);
        IrisObject original = MirrorImages.of(source);
        source.mirror.clear();
        IrisObject recreated = MirrorImages.of(source);
        assertNotSame(original, recreated);
        source.setUnsigned(0, 0, 0, block("minecraft:stone"));
        IrisObject edited = MirrorImages.of(source);
        assertNotSame(recreated, edited);
        assertEquals("minecraft:stone", edited.getBlocks().get(source.getSigned(4, 0, 0)).key());
        assertSame(edited, MirrorImages.of(source));
        source.getBlocks().remove(source.getSigned(0, 0, 0));
        assertNotSame(edited, MirrorImages.of(source));
    }

    @Test
    public void theImageFillsTheSameBox() {
        for (int width : new int[]{4, 5}) {
            IrisObject object = wide(width);
            IrisObject image = MirrorImages.of(object);
            Set<IrisBlockVector> positions = new HashSet<>();
            Set<IrisBlockVector> flipped = new HashSet<>();
            object.getBlocks().forEach((position, state) -> positions.add(position));
            image.getBlocks().forEach((position, state) -> flipped.add(position));
            assertEquals(positions, flipped);
            assertEquals("minecraft:barrel[facing=east,open=false]", image.getBlocks().get(object.getSigned(width - 1, 0, 0)).key());
            assertEquals(List.of(width, 1, 1, "wide"), List.of(image.getW(), image.getH(), image.getD(), image.getLoadKey()));
            assertSame("made once", image, MirrorImages.of(object));
        }
    }

    @Test
    public void whatTheObjectCarriesFlipsWithIt() {
        IrisObject object = wide(5);
        IrisBlockVector west = new IrisBlockVector(-2, 0, 0);
        IrisBlockVector east = new IrisBlockVector(2, 0, 0);
        IrisBlockVector middle = new IrisBlockVector(0, 0, 0);
        ObjectFixture fixture = new ObjectFixture(List.of("loot"), null, null, List.of());
        object.setDetails(new ObjectDetails(new IrisBlockVector(-1, 0, 0), Map.of(west, fixture), List.of(east),
                List.of(new ObjectAnchor("door", west, BlockFace.WEST), new ObjectAnchor("back", middle, BlockFace.NORTH)), false));
        object.setAttachmentSupports(Map.of(west, middle));
        object.setTreeGrounding(TreeGrounding.create(List.of(new TreeGrounding.Root(-2, 0, 0, block("minecraft:oak_log[axis=x]"))), 3,
                Set.of(new TreeGrounding.Cell(-1, 0, 0))));

        IrisObject image = MirrorImages.of(object);
        assertEquals(new ObjectDetails(new IrisBlockVector(1, 0, 0), Map.of(east, fixture), List.of(west),
                List.of(new ObjectAnchor("door", east, BlockFace.EAST), new ObjectAnchor("back", middle, BlockFace.NORTH)), false), image.getDetails());
        assertEquals(Map.of(east, middle), image.getAttachmentSupports());
        assertEquals(2, image.getTreeGrounding().roots().getFirst().x());
        assertTrue(image.getTreeGrounding().isCanopy(1, 0, 0));
    }

    @Test
    public void aPlacementFlipsAboutHalfTheObjectsItPlacesOnlyWhenAsked() {
        IrisObject object = wide(4);
        IrisData data = mock(IrisData.class);
        doReturn(object).when(data).loadObject(eq("procedural/wide"), any());
        DataProvider provider = () -> data;
        IrisObjectPlacement placement = new IrisObjectPlacement();
        placement.setPlace(new KList<>("procedural/wide"));

        RNG untouched = new RNG(4);
        RNG used = new RNG(4);
        untouched.nextInt(1);
        assertSame(object, placement.getObject(provider, used));
        assertEquals("a placement that does not mirror rolls nothing for it", untouched.nextLong(), used.nextLong());

        placement.setMirror(ObjectMirror.RANDOM);
        IrisObjectPlacement copy = placement.toPlacement("procedural/wide");
        RNG rng = new RNG(7);
        int mirrored = 0;
        for (int roll = 0; roll < 200; roll++) {
            IrisObject drawn = copy.getObject(provider, rng);
            mirrored += drawn == object ? 0 : 1;
        }
        assertTrue("about half of 200, not " + mirrored, mirrored > 70 && mirrored < 130);
    }
}
