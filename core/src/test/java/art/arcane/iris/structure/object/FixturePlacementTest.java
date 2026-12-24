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

import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.block.IrisBlockData;
import art.arcane.iris.generation.block.TileData;
import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.generation.procedural.GameLikeBlocks;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.ResourceLoader;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.structure.placement.StructurePlacementMarker;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KMap;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.math.Vector3i;
import art.arcane.volmlib.util.matter.MatterMarker;
import art.arcane.volmlib.util.matter.MatterUpdate;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.withSettings;

/** What a baked object holds and clears, after the object was turned, scaled and placed. */
public class FixturePlacementTest {
    private static final String KEY = "procedural/ruin/crypt#2";
    private static final Cell CHEST = new Cell(1, 0, 0);
    private static final Cell SPAWNER = new Cell(-1, 0, 1);
    private static final Cell SIGN = new Cell(0, 0, -1);
    private static final Cell BED = new Cell(0, -1, 1);
    private static final Cell POT = new Cell(-1, 0, -1);
    private static final List<Cell> CLEARED = List.of(new Cell(0, 0, 0), new Cell(0, 0, 1), new Cell(0, 1, 0), new Cell(3, 0, 0));

    private IrisData data;
    private IrisObjectRotation.StateRotator previousRotator;
    private TileData.TileFactory previousTiles;

    @Before
    public void bind() {
        new GameLikeBlocks().bind();
        previousRotator = IrisObjectRotation.bindPlatformRotator((rotation, state, x, y, z) -> state);
        previousTiles = TileData.bindPlatformFactory((state, properties) -> new TileData(state.materialKey(), properties));
        data = mock(IrisData.class, withSettings().stubOnly().defaultAnswer(CALLS_REAL_METHODS));
        doReturn(null).when(data).getEngine();
        doReturn(mock(ResourceLoader.class)).when(data).getBlockLoader();
    }

    @After
    public void unbind() {
        IrisObjectRotation.restorePlatformRotator(previousRotator);
        TileData.restorePlatformFactory(previousTiles);
        IrisPlatforms.unbind();
    }

    @Test
    public void contentsFollowEveryQuarterTurn() {
        IrisObject room = room();
        for (int degrees : new int[]{0, 90, 180, 270}) {
            IrisObjectRotation turn = IrisObjectRotation.of(0, degrees, 0);
            World world = place(room, turn);

            assertRoom(world, cell -> turned(cell, turn));
            assertEquals("turned " + degrees, CLEARED.stream().map(cell -> turned(cell, turn)).collect(Collectors.toSet()), world.emptied());
        }
    }

    @Test
    public void aCeilingObjectKeepsItsContentsUpsideDown() {
        IrisObjectRotation flip = IrisObjectRotation.of(180, 0, 0);
        assertRoom(place(room(), flip), cell -> turned(cell, flip));
    }

    @Test
    public void anyOtherTurnKeepsExactlyOneOfEachHoldingBlock() {
        IrisObject room = room();
        for (int degrees = 5; degrees < 360; degrees += 10) {
            World world = place(room, IrisObjectRotation.of(0, degrees, 0));

            assertEquals("chests at " + degrees, 1, world.count("minecraft:chest"));
            assertEquals("spawners at " + degrees, 1, world.count("minecraft:spawner"));
            assertEquals("signs at " + degrees, 1, world.count("minecraft:oak_sign"));
            assertEquals("tables at " + degrees, 1, world.loot().size());
            assertEquals("minecraft:chest", world.key(world.loot().keySet().iterator().next()));
            assertEquals(1, world.markers().size());
            assertTrue(world.emptied().size() >= CLEARED.size() - 1);
        }
    }

    @Test
    public void scaledRoomsGrowAroundTheirContents() {
        IrisObject room = room();
        for (IrisObjectPlacementScaleInterpolator interpolator : IrisObjectPlacementScaleInterpolator.values()) {
            for (double scale : new double[]{1, 1.25, 1.5, 2, 3}) {
                for (IrisObject scaled : List.of(room.scaled(scale, interpolator), room.scaledAroundOrigin(scale, interpolator))) {
                    String label = interpolator + " " + scale;
                    World world = place(scaled, IrisObjectRotation.of(0, 90, 0));

                    assertEquals(label, 1, world.count("minecraft:chest"));
                    assertEquals(label, 1, world.count("minecraft:spawner"));
                    assertEquals(label, 1, world.count("minecraft:oak_sign"));
                    assertEquals(label, 1, world.loot().size());
                    assertEquals(label, 1, world.markers().size());
                    assertEquals(label, "minecraft:chest", world.key(world.loot().keySet().iterator().next()));
                    for (IrisBlockVector cleared : scaled.getDetails().cleared()) {
                        assertTrue(label, B.isAir(scaled.getBlocks().get(cleared)));
                    }
                }
            }
        }
        IrisObject doubled = room.scaledAroundOrigin(2, IrisObjectPlacementScaleInterpolator.NONE);
        assertEquals("the clearing doubles and takes the rest of the chest's, spawner's and sign's corners in",
                CLEARED.size() * 8 + 3 * 7, doubled.getDetails().cleared().size());
        assertEquals(new IrisBlockVector(6, 0, 0), doubled.getDetails().anchor(ObjectAnchor.ENTRANCE).position());
        assertEquals(new IrisBlockVector(0, 0, 0), doubled.getDetails().origin());
    }

    @Test
    public void aShrunkRoomLosesNoChest() {
        World world = place(room().scaledAroundOrigin(0.5, IrisObjectPlacementScaleInterpolator.NONE), IrisObjectRotation.of(0, 0, 0));

        assertEquals(1, world.count("minecraft:chest"));
        assertEquals(1, world.loot().size());
    }

    @Test
    public void nothingOutsideTheClearedCellsIsCarved() {
        World world = new World();
        NativeBlockState stone = B.getState("minecraft:stone");
        for (int x = -6; x <= 6; x++) {
            for (int y = -6; y <= 6; y++) {
                for (int z = -6; z <= 6; z++) {
                    world.blocks.put(new Cell(x, y, z), stone);
                }
            }
        }
        IrisObject room = room();
        place(room, IrisObjectRotation.of(0, 0, 0), world, new IrisObjectPlacement());

        Set<Cell> written = new HashSet<>(CLEARED);
        room.getBlocks().keys().forEach(block -> written.add(Cell.of(block)));
        world.blocks.forEach((cell, state) -> {
            if (!written.contains(cell)) {
                assertEquals(cell.toString(), stone, state);
            }
        });
        assertEquals(new HashSet<>(CLEARED), world.emptied());
    }

    @Test
    public void aFloodedRoomIsClearedToWater() {
        World world = new World();
        CLEARED.forEach(cell -> world.blocks.put(cell, B.getState("minecraft:water")));
        IrisObjectPlacement placement = new IrisObjectPlacement();
        placement.setWaterloggable(true);
        place(room(), IrisObjectRotation.of(0, 0, 0), world, placement);

        assertTrue(world.emptied().isEmpty());
        assertEquals("minecraft:water", world.key(CLEARED.getFirst()));
    }

    @Test
    public void aLootMarkerNamesThePlacementAndOneOfTheTables() {
        World world = place(room(), IrisObjectRotation.of(0, 0, 0));
        StructurePlacementMarker.Decoded marker = StructurePlacementMarker.decode((String) world.datum(CHEST, String.class));

        assertEquals(KEY, marker.objectKey());
        assertEquals(17, marker.placementId());
        assertTrue(Set.of("crypt/common", "minecraft:chests/simple_dungeon").contains(marker.loot()));
        assertEquals("the same chest rolls the same table", marker.loot(),
                StructurePlacementMarker.decode((String) place(room(), IrisObjectRotation.of(0, 0, 0)).datum(CHEST, String.class)).loot());

        Set<String> rolled = new HashSet<>();
        for (int x = 0; x < 64; x++) {
            World far = new World();
            room().place(x * 100, 64, 0, far, placement(IrisObjectRotation.of(0, 0, 0)), new RNG(1), data);
            rolled.addAll(far.loot().values());
        }
        assertEquals(Set.of("crypt/common", "minecraft:chests/simple_dungeon"), rolled);
    }

    @Test
    public void onlyChestsWaitForTheirLoot() {
        World world = place(room(), IrisObjectRotation.of(0, 0, 0));

        assertNull("a chest is filled when its chunk loads", world.tiles.get(CHEST));
        assertEquals("minecraft:pots/trial_chambers/corridor", world.tiles.get(POT).getProperties().get("LootTable"));
        assertNotNull(world.tiles.get(POT).getProperties().get("LootTableSeed"));
        assertFalse(world.loot().containsKey(POT));
    }

    @Test
    public void whatVillagersClaimIsSetAgainWhenTheChunkLoads() {
        IrisObject house = new IrisObject(7, 1, 1);
        house.setLoadKey(KEY);
        house.setLoader(data);
        List<String> blocks = List.of("minecraft:white_bed[facing=east,part=head]", "minecraft:white_bed[facing=east,part=foot]",
                "minecraft:composter", "minecraft:lectern", "minecraft:chest", "minecraft:smoker");
        for (int x = 0; x < blocks.size(); x++) {
            put(house, new Cell(x - 3, 0, 0), blocks.get(x));
        }
        house.getStates().put(new Cell(0, 0, 0).vector(), new TileData("minecraft:lectern", new KMap<>()));

        World world = place(house, IrisObjectRotation.of(0, 0, 0));

        Set<Cell> updated = world.values.entrySet().stream().filter(entry -> entry.getValue().containsKey(MatterUpdate.class))
                .map(Map.Entry::getKey).collect(Collectors.toSet());
        assertEquals("a lectern with a book keeps it", Set.of(new Cell(-3, 0, 0), new Cell(-1, 0, 0), new Cell(2, 0, 0)), updated);
    }

    @Test
    public void anEditedBlockKeepsItsMarkerAndLosesTheRest() {
        IrisObjectPlacement placement = new IrisObjectPlacement();
        for (String block : List.of("minecraft:chest", "minecraft:spawner", "minecraft:white_bed")) {
            IrisObjectReplace edit = new IrisObjectReplace();
            edit.getFind().add(new IrisBlockData(block));
            edit.getReplace().getPalette().clear();
            edit.getReplace().getPalette().add(new IrisBlockData("minecraft:gold_block"));
            placement.getEdit().add(edit);
        }
        World world = place(room(), IrisObjectRotation.of(0, 0, 0), new World(), placement);

        assertEquals("minecraft:gold_block", world.key(CHEST));
        assertTrue(world.loot().isEmpty());
        assertNull(world.tiles.get(SPAWNER));
        assertEquals("villager", ((MatterMarker) world.datum(BED, MatterMarker.class)).getTag());
    }

    @Test
    public void anAttachedBlockDoesNotTakeTheTilesOfTheBlocksAfterIt() {
        IrisObject object = new IrisObject(9, 3, 3);
        object.setLoadKey(KEY);
        object.setLoader(data);
        for (int x = -4; x <= 4; x++) {
            object.getBlocks().put(new IrisBlockVector(x, 0, 0), B.getState("minecraft:oak_sign"));
            object.getStates().put(new IrisBlockVector(x, 0, 0), new TileData("minecraft:oak_sign", new KMap<>()));
        }
        object.setAttachmentSupports(Map.of(new IrisBlockVector(-4, 0, 0), new IrisBlockVector(-3, 0, 0)));

        World world = place(object, IrisObjectRotation.of(0, 0, 0));

        assertEquals(9, world.tiles.size());
    }

    @Test
    public void shrinkingTheBoxMovesTheContentsWithTheBlocks() {
        IrisObject room = room();
        room.setW(41);
        room.setCenter(new Vector3i(20, room.getH() / 2, room.getD() / 2));
        room.getBlocks().put(new IrisBlockVector(9, 0, 0), B.getState("minecraft:stone"));
        room.shrinkwrap();

        for (IrisBlockVector position : room.getDetails().fixtures().keySet()) {
            assertNotNull(room.getBlocks().get(position));
        }
        for (IrisBlockVector position : room.getDetails().cleared()) {
            assertNull(room.getBlocks().get(position));
        }
    }

    private void assertRoom(World world, UnaryOperator<Cell> turn) {
        assertEquals("minecraft:chest", world.key(turn.apply(CHEST)));
        assertEquals(Set.of(turn.apply(CHEST)), world.loot().keySet());
        assertEquals("minecraft:spawner", world.key(turn.apply(SPAWNER)));
        assertEquals(Map.of("entity", Map.of("id", "minecraft:zombie")), world.tiles.get(turn.apply(SPAWNER)).getProperties().get("SpawnData"));
        assertEquals(Map.of("messages", List.of("Here lies", "", "", "")), world.tiles.get(turn.apply(SIGN)).getProperties().get("front_text"));
        assertEquals(Map.of(turn.apply(BED), "villager"), world.markers());
    }

    private static Cell turned(Cell cell, IrisObjectRotation turn) {
        return Cell.of(turn.rotate(new IrisBlockVector(cell.x(), cell.y(), cell.z())));
    }

    /** A floor with a chest, a spawner, a sign, a pot and a bed on it, around a cleared middle. */
    private IrisObject room() {
        IrisObject object = new IrisObject(7, 3, 3);
        object.setLoadKey(KEY);
        object.setLoader(data);
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                put(object, new Cell(x, -1, z), "minecraft:cobblestone");
            }
        }
        put(object, new Cell(-1, 0, 0), "minecraft:oak_planks");
        put(object, CHEST, "minecraft:chest");
        put(object, SPAWNER, "minecraft:spawner");
        put(object, SIGN, "minecraft:oak_sign");
        put(object, BED, "minecraft:white_bed");
        put(object, POT, "minecraft:decorated_pot");
        Map<IrisBlockVector, ObjectFixture> fixtures = new HashMap<>();
        fixtures.put(CHEST.vector(), ObjectFixture.of(List.of("crypt/common", "minecraft:chests/simple_dungeon"), null, null, null));
        fixtures.put(SPAWNER.vector(), ObjectFixture.of(null, "minecraft:zombie", null, null));
        fixtures.put(SIGN.vector(), ObjectFixture.of(null, null, null, List.of("Here lies")));
        fixtures.put(BED.vector(), ObjectFixture.of(null, null, "villager", null));
        fixtures.put(POT.vector(), ObjectFixture.of(List.of("minecraft:pots/trial_chambers/corridor"), null, null, null));
        // As a baked object keeps them for an .iob: placing one still rolls its own loot.
        fixtures.forEach((position, fixture) -> {
            TileData saved = FixtureTiles.saved(object.getBlocks().get(position), fixture);
            if (saved != null) {
                object.getStates().put(position, saved);
            }
        });
        object.setDetails(new ObjectDetails(new IrisBlockVector(0, 0, 0), fixtures, CLEARED.stream().map(Cell::vector).toList(),
                List.of(new ObjectAnchor(ObjectAnchor.ENTRANCE, new IrisBlockVector(3, 0, 0), BlockFace.EAST)), false));
        return object;
    }

    private static void put(IrisObject object, Cell cell, String block) {
        object.getBlocks().put(cell.vector(), B.getState(block));
    }

    private World place(IrisObject object, IrisObjectRotation rotation) {
        return place(object, rotation, new World(), new IrisObjectPlacement());
    }

    private World place(IrisObject object, IrisObjectRotation rotation, World world, IrisObjectPlacement placement) {
        placement.setRotation(rotation);
        placement.setMode(ObjectPlaceMode.STRUCTURE_PIECE);
        // The listener writes the plain placement marker block by block, as generation does.
        object.place(0, 0, 0, world, placement, new RNG(1),
                (position, state) -> world.setData(position.getX(), position.getY(), position.getZ(), KEY + "@17"), null, data);
        return world;
    }

    private static IrisObjectPlacement placement(IrisObjectRotation rotation) {
        return new IrisObjectPlacement().setRotation(rotation).setMode(ObjectPlaceMode.STRUCTURE_PIECE);
    }

    private record Cell(int x, int y, int z) {
        static Cell of(IrisBlockVector vector) {
            return new Cell(vector.getBlockX(), vector.getBlockY(), vector.getBlockZ());
        }

        IrisBlockVector vector() {
            return new IrisBlockVector(x, y, z);
        }
    }

    private static final class World implements IObjectPlacer {
        private final Map<Cell, NativeBlockState> blocks = new HashMap<>();
        private final Map<Cell, TileData> tiles = new HashMap<>();
        private final Map<Cell, Map<Class<?>, Object>> values = new HashMap<>();

        String key(Cell cell) {
            NativeBlockState state = blocks.get(cell);
            return state == null ? null : state.materialKey();
        }

        long count(String material) {
            return blocks.values().stream().filter(state -> material.equals(state.materialKey())).count();
        }

        Set<Cell> emptied() {
            return blocks.entrySet().stream().filter(entry -> entry.getValue().isAir()).map(Map.Entry::getKey).collect(Collectors.toSet());
        }

        Object datum(Cell cell, Class<?> type) {
            return values.getOrDefault(cell, Map.of()).get(type);
        }

        Map<Cell, String> loot() {
            Map<Cell, String> loot = new HashMap<>();
            values.forEach((cell, data) -> {
                StructurePlacementMarker.Decoded marker = StructurePlacementMarker.decode((String) data.get(String.class));
                if (marker != null && marker.loot() != null) {
                    loot.put(cell, marker.loot());
                }
            });
            return loot;
        }

        Map<Cell, String> markers() {
            Map<Cell, String> markers = new HashMap<>();
            values.forEach((cell, data) -> {
                if (data.get(MatterMarker.class) instanceof MatterMarker marker) {
                    markers.put(cell, marker.getTag());
                }
            });
            return markers;
        }

        @Override
        public void set(int x, int y, int z, NativeBlockState state) {
            blocks.put(new Cell(x, y, z), state);
        }

        @Override
        public NativeBlockState get(int x, int y, int z) {
            return blocks.getOrDefault(new Cell(x, y, z), B.getState("minecraft:air"));
        }

        @Override
        public void setTile(int x, int y, int z, TileData tile) {
            tiles.put(new Cell(x, y, z), tile);
        }

        @Override
        public <T> void setData(int x, int y, int z, T value) {
            values.computeIfAbsent(new Cell(x, y, z), ignored -> new HashMap<>()).put(value.getClass(), value);
        }

        @Override
        public <T> T getData(int x, int y, int z, Class<T> type) {
            return type.cast(datum(new Cell(x, y, z), type));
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
            return false;
        }

        @Override
        public boolean isSolid(int x, int y, int z) {
            return !get(x, y, z).isAir();
        }

        @Override
        public boolean isUnderwater(int x, int z) {
            return false;
        }

        @Override
        public int getFluidHeight() {
            return -1000;
        }

        @Override
        public boolean isDebugSmartBore() {
            return false;
        }

        @Override
        public Engine getEngine() {
            return null;
        }
    }
}
