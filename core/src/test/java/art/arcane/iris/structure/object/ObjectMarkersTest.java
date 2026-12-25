/*
 * Iris is a PlacedBlocks Generator for Minecraft Servers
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

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.block.TileData;
import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.generation.procedural.GameLikeBlocks;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.ObjectResourceLoader;
import art.arcane.iris.pack.loading.ResourceLoader;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.structure.layout.IrisObjectDoors;
import art.arcane.iris.structure.object.PlacedBlocks.Cell;
import art.arcane.volmlib.util.collection.KMap;
import art.arcane.volmlib.util.math.RNG;
import com.google.gson.Gson;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.function.UnaryOperator;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.withSettings;

/** The markers a file in doors gives to the saved object of the same name. */
public class ObjectMarkersTest {
    private static final String KEY = "hall";
    private static final String TWO = "{\"markers\":[{\"position\":{\"x\":4,\"y\":0,\"z\":2},\"marker\":\"camp/guard\"},{\"position\":{\"x\":0,\"y\":1,\"z\":0},\"marker\":\"smith\"}]}";

    @Rule
    public TemporaryFolder pack = new TemporaryFolder();

    private IrisSettings previousSettings;
    private IrisObjectRotation.StateRotator previousRotator;
    private TileData.TileFactory previousTiles;
    private IrisData data;

    @Before
    public void bind() {
        new GameLikeBlocks().bind();
        previousSettings = IrisSettings.settings;
        IrisSettings.settings = new IrisSettings();
        previousRotator = IrisObjectRotation.bindPlatformRotator((rotation, state, x, y, z) -> state);
        previousTiles = TileData.bindPlatformFactory((state, properties) -> new TileData(state.materialKey(), properties));
        data = mock(IrisData.class, withSettings().stubOnly().defaultAnswer(CALLS_REAL_METHODS));
        doReturn(null).when(data).getEngine();
        doReturn(pack.getRoot()).when(data).getDataFolder();
        doReturn(new Gson()).when(data).getGson();
        doReturn(mock(ResourceLoader.class)).when(data).getBlockLoader();
        doReturn(new ResourceLoader<>(pack.getRoot(), data, IrisObjectDoors.FOLDER, "Doors", IrisObjectDoors.class, ResourceLoader.Options.datapackCompiler()))
                .when(data).getDoorsLoader();
    }

    @After
    public void unbind() {
        IrisObjectRotation.restorePlatformRotator(previousRotator);
        TileData.restorePlatformFactory(previousTiles);
        IrisSettings.settings = previousSettings;
        IrisPlatforms.unbind();
    }

    @Test
    public void markersAreCountedLikeDoorsAndTurnWithTheObject() throws IOException {
        IrisObject hall = hall(TWO);
        for (int degrees : new int[]{0, 90, 180, 270}) {
            IrisObjectRotation turn = IrisObjectRotation.of(0, degrees, 0);
            UnaryOperator<Cell> turned = cell -> Cell.of(turn.rotate(cell.vector()));
            // 5 wide, 3 high and 4 deep: the corner is 2, 1 and 2 away from the middle.
            assertEquals("turned " + degrees, Map.of(turned.apply(new Cell(2, -1, 0)), "camp/guard", turned.apply(new Cell(-2, 0, -2)), "smith"),
                    place(hall, turn, ObjectPlaceMode.STRUCTURE_PIECE).markers());
        }
    }

    @Test
    public void markersFlipWithTheObject() throws IOException {
        IrisObject image = MirrorImages.of(hall(TWO));

        assertEquals(Map.of(new Cell(-2, -1, 0), "camp/guard", new Cell(2, 0, -2), "smith"),
                place(image, IrisObjectRotation.of(0, 0, 0), ObjectPlaceMode.STRUCTURE_PIECE).markers());
        assertNull("no front of its own", image.getDetails().origin());
    }

    @Test
    public void aScaledObjectKeepsItsMarkers() throws IOException {
        IrisObject hall = hall(TWO);
        for (double scale : new double[]{0.5, 1.5, 2}) {
            assertEquals("scaled " + scale, 2, place(hall.scaled(scale, IrisObjectPlacementScaleInterpolator.NONE), IrisObjectRotation.of(0, 90, 0),
                    ObjectPlaceMode.STRUCTURE_PIECE).markers().size());
        }
    }

    @Test
    public void aBlockHoldsTheFirstOfTwoMarkers() throws IOException {
        IrisObject hall = hall("""
                {"doors":[],"markers":[{"position":{"x":1,"y":0,"z":1},"marker":"first"},{"position":{"x":1,"y":0,"z":1},"marker":"second"}]}""");

        assertEquals(Map.of(new Cell(-1, -1, -1), "first"), place(hall, IrisObjectRotation.of(0, 0, 0), ObjectPlaceMode.STRUCTURE_PIECE).markers());
    }

    @Test
    public void markersWithoutABlockAreLeftOut() throws IOException {
        assertNull(hall("""
                {"markers":[{"position":{"x":2,"y":1,"z":2},"marker":"air"},{"position":{"x":5,"y":0,"z":0},"marker":"outside"},{"position":{"x":1,"y":0,"z":1}}]}""").getDetails());
    }

    @Test
    public void everyPlacementOfTheObjectBringsThem() throws IOException {
        IrisObject hall = hall(TWO);
        IrisObjectRotation still = IrisObjectRotation.of(0, 0, 0);
        for (ObjectPlaceMode mode : new ObjectPlaceMode[]{ObjectPlaceMode.STRUCTURE_PIECE, ObjectPlaceMode.CENTER_HEIGHT, ObjectPlaceMode.MAX_HEIGHT, ObjectPlaceMode.PAINT}) {
            assertEquals(mode.name(), 2, place(hall, still, mode).markers().size());
        }
        assertEquals("placing uses nothing up", 2, hall.getDetails().fixtures().size());
    }

    @Test
    public void blocksAndContentsStayAsSaved() throws IOException {
        IrisObject plain = hall(null);
        assertNull(plain.getDetails());
        IrisObject marked = hall("{\"markers\":[{\"position\":{\"x\":0,\"y\":1,\"z\":0},\"marker\":\"smith\"}]}");
        assertNotNull(marked.getDetails());
        for (ObjectPlaceMode mode : new ObjectPlaceMode[]{ObjectPlaceMode.STRUCTURE_PIECE, ObjectPlaceMode.CENTER_HEIGHT}) {
            for (int degrees : new int[]{0, 45, 90}) {
                PlacedBlocks before = place(plain, IrisObjectRotation.of(0, degrees, 0), mode);
                PlacedBlocks after = place(marked, IrisObjectRotation.of(0, degrees, 0), mode);
                assertEquals(before.blocks, after.blocks);
                assertEquals(before.tiles, after.tiles);
                assertEquals("the chest that is marked keeps what it holds", 1, after.tiles.size());
                assertEquals(Map.of(), before.markers());
            }
        }
    }

    @Test
    public void onlyTheObjectOfThatNameIsMarked() throws IOException {
        IrisObject hall = hall(TWO);
        write("other", null);
        ObjectResourceLoader loader = loader();

        assertNull(loader.load("other", false).getDetails());
        assertEquals(hall.getDetails(), loader.load(KEY, false).getDetails());
        assertSame(loader.load(KEY, false), loader.load(KEY, false));
    }

    private IrisObject hall(String listed) throws IOException {
        write(KEY, listed);
        return loader().load(KEY, false);
    }

    private ObjectResourceLoader loader() {
        return new ObjectResourceLoader(pack.getRoot(), data, "objects", "Object", ResourceLoader.Options.datapackCompiler());
    }

    /** A floor with a wall and a filled chest on it. */
    private void write(String key, String listed) throws IOException {
        IrisObject object = new IrisObject(5, 3, 4);
        for (int x = 0; x < 5; x++) {
            for (int z = 0; z < 4; z++) {
                object.getBlocks().put(object.getSigned(x, 0, z), B.getState("minecraft:cobblestone"));
            }
            object.getBlocks().put(object.getSigned(x, 1, 0), B.getState("minecraft:oak_planks"));
        }
        object.getBlocks().put(object.getSigned(2, 1, 2), B.getState("minecraft:air"));
        IrisBlockVector chest = object.getSigned(0, 1, 0);
        object.getBlocks().put(chest, B.getState("minecraft:chest"));
        object.getStates().put(chest, new TileData("minecraft:chest", new KMap<>()));
        File file = path("objects/" + key + ".iob").toFile();
        object.write(file);
        Path doors = path("doors/" + key + ".json");
        if (listed == null) {
            Files.deleteIfExists(doors);
        } else {
            Files.writeString(doors, listed);
        }
    }

    private Path path(String relative) throws IOException {
        Path path = pack.getRoot().toPath().resolve(relative);
        Files.createDirectories(path.getParent());
        return path;
    }

    private PlacedBlocks place(IrisObject object, IrisObjectRotation rotation, ObjectPlaceMode mode) {
        PlacedBlocks world = new PlacedBlocks();
        IrisObjectPlacement placement = new IrisObjectPlacement().setRotation(rotation).setMode(mode);
        object.place(0, 0, 0, world, placement, new RNG(1), null, null, data);
        return world;
    }
}
