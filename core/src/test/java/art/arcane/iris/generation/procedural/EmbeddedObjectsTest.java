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

import art.arcane.iris.generation.block.TileData;
import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.generation.procedural.part.EmbeddedObjects;
import art.arcane.iris.generation.procedural.part.ProceduralObject;
import art.arcane.iris.pack.loading.ResourceLoader;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectRotation;
import art.arcane.iris.structure.object.ObjectAnchor;
import art.arcane.iris.structure.object.ObjectDetails;
import art.arcane.iris.structure.object.ObjectFixture;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KMap;
import com.google.gson.Gson;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.net.URISyntaxException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;

/** An object placed as a part keeps its blocks and everything they hold, turned with it. */
public class EmbeddedObjectsTest {
    private static final BlockFace[] SIDES = {BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST};

    private final Map<String, String> recipes = new HashMap<>();
    private ProceduralFixture fixture;
    private ProceduralObjectCatalog catalog;
    private IrisObjectRotation.StateRotator previousRotator;

    @Before
    @SuppressWarnings("unchecked")
    public void bindPack() throws URISyntaxException {
        fixture = ProceduralFixture.bind();
        previousRotator = IrisObjectRotation.bindPlatformRotator((rotation, state, x, y, z) -> turned(rotation, state));
        ResourceLoader<ProceduralObject> definitions = mock(ResourceLoader.class);
        doAnswer(call -> recipes.containsKey(call.<String>getArgument(0)) ? definition(call.getArgument(0)) : null)
                .when(definitions).load(anyString(), eq(false));
        doReturn(definitions).when(fixture.data()).getProceduralObjectLoader();
        catalog = new ProceduralObjectCatalog(fixture.data());
        doAnswer(call -> catalog.object(call.getArgument(0), call.getArgument(1)).orElse(null)).when(fixture.data()).loadObject(anyString(), any());
    }

    @After
    public void unbindPlatform() {
        IrisObjectRotation.restorePlatformRotator(previousRotator);
        ProceduralFixture.unbind();
    }

    private ProceduralObject definition(String path) {
        return new Gson().fromJson(recipes.get(path), ProceduralObject.class);
    }

    private static NativeBlockState turned(IrisObjectRotation rotation, NativeBlockState state) {
        for (BlockFace side : SIDES) {
            if (side.key().equals(ProceduralBlocks.propertyValue(state, "facing"))) {
                IrisBlockVector to = rotation.rotate(new IrisBlockVector(side.stepX(), 0, side.stepZ()), 0, 0, 0);
                for (BlockFace other : SIDES) {
                    if (other.stepX() == to.getBlockX() && other.stepZ() == to.getBlockZ()) {
                        return state.withProperty("facing", other.key());
                    }
                }
            }
        }
        return state;
    }

    private static NativeBlockState block(String key) {
        return IrisPlatforms.get().registries().block(key);
    }

    /** A chest that looks south with stairs on its east, a floor under both and a lantern on the chest. */
    private static IrisObject hut() {
        IrisObject hut = new IrisObject(3, 3, 3);
        hut.setLoadKey("hut");
        put(hut, -1, -1, 0, "minecraft:oak_planks");
        put(hut, 0, -1, 0, "minecraft:oak_planks");
        put(hut, 1, -1, 0, "minecraft:oak_planks");
        put(hut, 0, 0, 0, "minecraft:chest[facing=south]");
        put(hut, 1, 0, 0, "minecraft:oak_stairs[facing=east]");
        put(hut, 0, 1, 0, "minecraft:lantern");
        put(hut, 0, 0, 1, "minecraft:air");
        hut.getStates().put(new IrisBlockVector(0, 0, 0), new TileData("minecraft:chest", new KMap<>()));
        return hut;
    }

    private static void put(IrisObject object, int x, int y, int z, String key) {
        object.getBlocks().put(new IrisBlockVector(x, y, z), block(key));
    }

    private IrisObject host(String parts) {
        return fixture.written("{\"variants\":1,\"materials\":[{\"role\":\"rock\",\"block\":\"minecraft:stone\"}],\"parts\":[" + parts + "]}")
                .variants().getFirst();
    }

    @Test
    public void aSavedObjectStandsOnItsSpotWithItsContentsAndClearedAir() {
        doReturn(hut()).when(fixture.data()).loadObject(eq("hut"), any());
        IrisObject baked = host("{\"blob\":{\"radius\":4,\"height\":1,\"depth\":1,\"section\":\"SQUARE\",\"profile\":1}},{\"object\":{\"place\":[\"hut\"]}}");
        Map<String, String> blocks = BakedBlocks.of(baked);
        assertEquals("minecraft:oak_planks", blocks.get("-1,0,0"));
        assertTrue(blocks.get("0,1,0"), blocks.get("0,1,0").startsWith("minecraft:chest[facing=south"));
        assertTrue(blocks.get("1,1,0"), blocks.get("1,1,0").startsWith("minecraft:oak_stairs[facing=east"));
        assertEquals("air of the object clears what was there", null, blocks.get("0,1,1"));
        assertEquals("minecraft:stone", blocks.get("1,1,1"));
        IrisBlockVector origin = baked.getDetails().origin();
        assertEquals("the chest keeps its contents", "minecraft:chest",
                baked.getStates().get(new IrisBlockVector(origin.getBlockX(), origin.getBlockY() + 1, origin.getBlockZ())).getMaterialKey());
    }

    @Test
    public void facingTurnsPositionsAndStatesTogether() {
        doReturn(hut()).when(fixture.data()).loadObject(eq("hut"), any());
        Map<String, String> east = BakedBlocks.of(host("{\"object\":{\"place\":[\"hut\"],\"facing\":85}}"));
        assertTrue(east.toString(), east.get("0,1,0").startsWith("minecraft:chest[facing=east"));
        assertTrue("what was to the left of its front still is", east.get("0,1,-1").startsWith("minecraft:oak_stairs[facing=north"));
        Map<String, String> north = BakedBlocks.of(host("{\"object\":{\"place\":[\"hut\"],\"facing\":180}}"));
        assertTrue(north.toString(), north.get("-1,1,0").startsWith("minecraft:oak_stairs[facing=west"));
    }

    @Test
    public void copiesAroundACenterLookOutward() {
        doReturn(hut()).when(fixture.data()).loadObject(eq("hut"), any());
        Map<String, String> blocks = BakedBlocks.of(host(
                "{\"cluster\":{\"layout\":\"LINE\",\"count\":2,\"radius\":8,\"facing\":90,\"part\":{\"object\":{\"place\":[\"hut\"]}}}}"));
        Set<String> chests = new HashSet<>();
        blocks.forEach((at, key) -> {
            if (key.startsWith("minecraft:chest")) {
                chests.add((BakedBlocks.position(at)[0] > 0 ? "right " : "left ") + key.substring(key.indexOf("facing="), key.indexOf(',')));
            }
        });
        assertEquals(Set.of("right facing=east", "left facing=west"), chests);
    }

    @Test
    public void fixturesClearedPositionsAnchorsAndSupportsComeAlong() {
        IrisObject hut = hut();
        ObjectFixture loot = new ObjectFixture(List.of("village/chest"), null, null, List.of());
        hut.setDetails(new ObjectDetails(new IrisBlockVector(0, 0, 0), Map.of(new IrisBlockVector(0, 0, 0), loot),
                List.of(new IrisBlockVector(0, 0, 2)), List.of(new ObjectAnchor("door", new IrisBlockVector(0, 0, 2), BlockFace.SOUTH)), false));
        hut.setAttachmentSupports(Map.of(new IrisBlockVector(0, 1, 0), new IrisBlockVector(0, 0, 0)));
        doReturn(hut).when(fixture.data()).loadObject(eq("hut"), any());

        IrisObject baked = host("{\"object\":{\"place\":[\"hut\"],\"facing\":90}}");
        ObjectDetails details = baked.getDetails();
        IrisBlockVector origin = details.origin();
        assertEquals(Map.of(origin, loot), details.fixtures());
        IrisBlockVector door = new IrisBlockVector(origin.getBlockX() + 2, origin.getBlockY(), origin.getBlockZ());
        assertTrue(details.cleared().contains(door));
        assertEquals(new ObjectAnchor("door", door, BlockFace.EAST), details.anchor("door"));
        assertEquals(Map.of(new IrisBlockVector(origin.getBlockX(), origin.getBlockY() + 1, origin.getBlockZ()), origin), baked.getAttachmentSupports());
    }

    @Test
    public void aRecipeStandsOnItsOwnOriginAndTakesTheHostsTheme() {
        recipes.put("rocks/post", """
                {"variants":2,"materials":[{"role":"body","block":"minecraft:stone"},{"role":"cap","block":"minecraft:dirt"}],
                 "parts":[{"role":"body","stem":{"length":[2,5]},"children":[{"role":"cap","blob":{"radius":0}}]}]}""");
        IrisObject baked = fixture.written("""
                {"variants":1,"materials":[{"role":"base","block":"minecraft:bricks"}],
                 "themes":[{"name":"warm","materials":[{"role":"base","block":"minecraft:terracotta"}]}],
                 "parts":[{"stem":{"length":2},"children":[{"offset":{"y":1},"object":{"place":["procedural/rocks/post#1"]},
                                                           "children":[{"blob":{"radius":0}}]}]}]}""").variants().getFirst();
        Map<String, String> blocks = BakedBlocks.of(baked);
        assertEquals("minecraft:stone", blocks.get("0,2,0"));
        assertTrue(blocks.containsValue("minecraft:dirt"));
        assertEquals("a child stands on top in the host's material", "minecraft:terracotta", blocks.get("0," + (baked.getH() - 1) + ",0"));

        baked = fixture.written("""
                {"variants":1,"materials":[{"role":"body","block":"minecraft:bricks"}],
                 "themes":[{"name":"warm","materials":[{"role":"body","block":"minecraft:terracotta"}]}],
                 "parts":[{"object":{"place":["procedural/rocks/post#1"]}}]}""").variants().getFirst();
        assertEquals(Set.of("minecraft:terracotta", "minecraft:dirt"), new HashSet<>(BakedBlocks.of(baked).values()));
    }

    /** The blocks that hold something, by the positions {@link BakedBlocks} gives them. */
    private static Map<String, String> holding(IrisObject baked) {
        Map<String, String> blocks = BakedBlocks.of(baked);
        IrisBlockVector origin = baked.getDetails().origin();
        Set<IrisBlockVector> holders = new HashSet<>(baked.getDetails().fixtures().keySet());
        baked.getStates().forEach((at, tile) -> holders.add(at));
        Map<String, String> holding = new HashMap<>();
        for (IrisBlockVector at : holders) {
            String position = BakedBlocks.at(at.getBlockX() - origin.getBlockX(), at.getBlockY() - origin.getBlockY(), at.getBlockZ() - origin.getBlockZ());
            holding.put(position, blocks.get(position).replaceAll("\\[.*", ""));
        }
        return holding;
    }

    private static IrisObject stockedHut() {
        IrisObject hut = hut();
        hut.setDetails(new ObjectDetails(new IrisBlockVector(0, -1, 0), Map.of(new IrisBlockVector(0, 0, 0),
                new ObjectFixture(List.of("village/chest"), null, null, List.of())), List.of(), List.of(), false));
        return hut;
    }

    @Test
    public void contentsStayOutOfBlocksAnotherCopyPlaced() {
        doReturn(stockedHut()).when(fixture.data()).loadObject(eq("hut"), any());
        String hut = "\"object\":{\"place\":[\"hut\"]}}";
        assertEquals("a chest that found its place taken", Map.of("0,1,0", "minecraft:chest"),
                holding(host("{" + hut + ",{\"mode\":\"FILL\",\"offset\":{\"y\":-1}," + hut)));

        IrisObject crate = new IrisObject(3, 3, 3);
        crate.setLoadKey("crate");
        for (int y = -1; y <= 1; y++) {
            put(crate, 0, y, 0, "minecraft:oak_planks");
        }
        doReturn(crate).when(fixture.data()).loadObject(eq("crate"), any());
        assertEquals("a chest the density left out", Map.of(),
                holding(host("{\"object\":{\"place\":[\"crate\"]}},{\"density\":0," + hut)));
    }

    @Test
    public void copiesOfOnePartThatFillLeaveEachOthersBlocksAlone() {
        IrisObject barrel = new IrisObject(1, 1, 1);
        barrel.setLoadKey("barrel");
        put(barrel, 0, 0, 0, "minecraft:barrel[facing=up]");
        barrel.getStates().put(new IrisBlockVector(0, 0, 0), new TileData("minecraft:barrel", new KMap<>()));
        doReturn(hut(), barrel).when(fixture.data()).loadObject(eq("stores"), any());
        IrisObject baked = host("{\"cluster\":{\"layout\":\"LINE\",\"count\":2,\"radius\":0,\"part\":{\"mode\":\"FILL\",\"object\":{\"place\":[\"stores\"],\"facing\":0}}}}");
        assertEquals("minecraft:oak_planks", BakedBlocks.of(baked).get("0,0,0"));
        assertEquals(Map.of("0,1,0", "minecraft:chest"), holding(baked));
    }

    @Test
    public void aRecipeThatReactsToAThemeTakesTheHostsEvenWithoutItsMaterials() {
        String host = """
                {"variants":1,"materials":[{"role":"base","block":"minecraft:bricks"}],
                 "themes":[{"name":"warm","materials":[{"role":"%s","block":"minecraft:terracotta"}],"params":[{"name":"tall","value":7}]}],
                 "parts":[{"object":{"place":["procedural/%s#0"]}}]}""";
        recipes.put("posts/capped", """
                {"variants":1,"materials":[{"role":"body","block":"minecraft:stone"},{"role":"cap","block":"minecraft:dirt"}],
                 "parts":[{"role":"body","stem":{"length":2},"children":[{"when":{"theme":"warm"},"role":"cap","blob":{"radius":0}}]}]}""");
        assertTrue("a part only this theme has", BakedBlocks.of(fixture.written(host.formatted("base", "posts/capped")).variants().getFirst())
                .containsValue("minecraft:dirt"));

        recipes.put("posts/tall", """
                {"variants":1,"params":[{"name":"tall","value":3}],"materials":[{"role":"body","block":"minecraft:stone"}],
                 "parts":[{"stem":{"length":{"param":"tall"}}}]}""");
        assertEquals("a param the theme sets", 7, fixture.written(host.formatted("base", "posts/tall")).variants().getFirst().getH());

        recipes.put("posts/mossy", """
                {"variants":1,"materials":[{"role":"body","block":"minecraft:stone"}],"parts":[{"stem":{"length":2}}],
                 "decorations":[{"at":"TOP","chance":1,"takes":"growth","block":"minecraft:moss_carpet"}]}""");
        assertTrue("a decoration that takes the theme's material", BakedBlocks.of(fixture.written(host.formatted("growth", "posts/mossy")).variants().getFirst())
                .containsValue("minecraft:terracotta"));

        recipes.put("posts/yard", """
                {"variants":1,"materials":[{"role":"ground","block":"minecraft:gravel"}],"parts":[{"object":{"place":["procedural/posts/plain"]}}]}""");
        recipes.put("posts/plain", "{\"variants\":1,\"materials\":[{\"role\":\"base\",\"block\":\"minecraft:stone\"}],\"parts\":[{\"stem\":{\"length\":2}}]}");
        assertEquals("a recipe inside it", Set.of("minecraft:terracotta"),
                new HashSet<>(BakedBlocks.of(fixture.written(host.formatted("base", "posts/yard")).variants().getFirst()).values()));
    }

    @Test
    public void aRecipeThatLeadsBackToItselfIsRefusedAndNamed() {
        String inside = "{\"materials\":[{\"role\":\"rock\"}],\"parts\":[{\"stem\":{},\"children\":[{\"choose\":[{\"part\":{\"object\":{\"place\":[\"procedural/%s\"]}}}]}]}]}";
        recipes.put("a", inside.formatted("b"));
        recipes.put("b", inside.formatted("c"));
        recipes.put("c", inside.formatted("a"));
        assertEquals("Object contains itself: a > b > c > a",
                EmbeddedObjects.nestingProblem("a", definition("a"), name -> definition(name)));
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
                () -> fixture.data().loadObject("procedural/b", new art.arcane.volmlib.util.math.RNG(1)));
        assertTrue(refused.getMessage(), refused.getMessage().contains("b > c > a > b"));

        recipes.put("c", "{\"materials\":[{\"role\":\"rock\"}],\"parts\":[{\"stem\":{}}]}");
        catalog.invalidate();
        assertNull(EmbeddedObjects.nestingProblem("a", definition("a"), name -> definition(name)));
        assertNotNull(fixture.data().loadObject("procedural/a", new art.arcane.volmlib.util.math.RNG(1)));
        recipes.put("c", inside.formatted("d"));
        recipes.put("d", inside.formatted("e"));
        recipes.put("e", inside.formatted("f"));
        recipes.put("f", "{\"materials\":[{\"role\":\"rock\"}],\"parts\":[{\"stem\":{}}]}");
        assertTrue(EmbeddedObjects.nestingProblem("a", definition("a"), name -> definition(name)).contains("more than 4 deep"));
    }

    @Test
    public void linkedInstancesKeepTheirOwnInputsAndLeaveThePoolAlone() {
        recipes.put("pier", """
                {"variants":1,"params":[{"name":"size","value":1}],
                 "materials":[{"role":"wall","block":"minecraft:stone"}],
                 "parts":[{"box":{"width":1,"depth":1,"height":{"param":"size"}}}]}
                """);
        var drawn = BakedBlocks.of(host("""
                {"object":{"place":["procedural/pier#0"],"inputs":[{"name":"size","value":4}]}},
                {"offset":{"x":3},"object":{"place":["procedural/pier#0"],"inputs":[{"name":"size","value":2}]}},
                {"offset":{"x":6},"object":{"place":["procedural/pier#0"]}}
                """));
        assertEquals(7, drawn.size());
        assertTrue(drawn.containsKey("0,3,0"));
        assertTrue(drawn.containsKey("3,1,0"));
        org.junit.Assert.assertFalse(drawn.containsKey("6,1,0"));
    }
}
