/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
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
package art.arcane.iris.structure.jigsaw.scene;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.studio.scene.GraphNode;
import art.arcane.iris.studio.scene.JsonPath;
import art.arcane.iris.studio.scene.SceneBlocks;
import art.arcane.iris.studio.scene.SceneEntry;
import art.arcane.iris.studio.scene.SceneForm;
import art.arcane.iris.studio.scene.SceneMark;
import art.arcane.iris.studio.scene.SceneMark.Tone;
import art.arcane.iris.studio.scene.ScenePart;
import art.arcane.iris.studio.scene.SceneRequest;
import art.arcane.iris.testsupport.CompatTestPlatform;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class JigsawSceneViewsTest {
    private static final String HALL_PIECE = """
            {"object": "hall", "connectors": [
              {"position": {"x": 2, "y": 0, "z": 0}, "direction": "EAST_POSITIVE_X", "pool": "halls", "name": "door", "targetName": "door"},
              {"position": {"x": 0, "y": 0, "z": 0}, "direction": "WEST_NEGATIVE_X", "pool": "halls", "name": "door", "targetName": "door"}
            ]}""";
    private static final String STUB_PIECE = """
            {"object": "hall", "rotatable": false, "connectors": [
              {"position": {"x": 2, "y": 0, "z": 0}, "direction": "EAST_POSITIVE_X", "pool": "doors", "name": "door", "targetName": "window"}
            ]}""";
    private static final String HALLS_POOL = """
            {"pieces": [{"piece": "hall", "weight": 2}, {"empty": true}, {"piece": "hall"}]}""";

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    private CompatTestPlatform platform;
    private IrisSettings previousSettings;
    private IrisData data;
    private Engine engine;

    @Before
    public void writePack() throws Exception {
        previousSettings = IrisSettings.settings;
        IrisSettings.settings = new IrisSettings();
        platform = CompatTestPlatform.bind(temporaryFolder.getRoot(),
                List.of("minecraft:stone", "minecraft:cobblestone", "minecraft:air", "minecraft:jigsaw"));
        File pack = temporaryFolder.newFolder("pack");
        writeHall(pack);
        CompatTestPlatform.write(pack, "jigsaw-pieces/hall.json", HALL_PIECE);
        CompatTestPlatform.write(pack, "jigsaw-pools/halls.json", HALLS_POOL);
        CompatTestPlatform.write(pack, "jigsaw-pools/start.json", "{\"pieces\": [{\"piece\": \"hall\"}]}");
        CompatTestPlatform.write(pack, "jigsaw-pieces/stub.json", STUB_PIECE);
        CompatTestPlatform.write(pack, "jigsaw-pools/doors.json", "{\"pieces\": [{\"piece\": \"hall\"}]}");
        CompatTestPlatform.write(pack, "jigsaw-pools/stubs.json", "{\"pieces\": [{\"piece\": \"stub\"}]}");
        CompatTestPlatform.write(pack, "structures/deadend.json",
                "{\"startPool\": \"stubs\", \"maxDepth\": 2, \"maxSizeChunks\": 1, \"branchFailurePolicy\": \"FAIL_ASSEMBLY\"}");
        CompatTestPlatform.write(pack, "structures/corridor.json",
                "{\"startPool\": \"start\", \"maxDepth\": 2, \"maxSizeChunks\": 2, \"branchFailurePolicy\": \"TERMINATE_BRANCH\"}");
        data = IrisData.get(pack);
        engine = mock(Engine.class);
        when(engine.getData()).thenReturn(data);
    }

    @After
    public void unbind() {
        if (data != null) {
            data.close();
        }
        platform.unbind();
        IrisSettings.settings = previousSettings;
    }

    @Test
    public void aPieceIsDrawnWithEachConnectorAsAJigsawBlockOfItsOwnPart() {
        SceneBlocks scene = new JigsawPieceSceneView().scene(engine, request("hall", 0));

        assertEquals(3, scene.count());
        assertEquals(List.of(SceneBlocks.NO_PART, 0, 1), sorted(scene.parts()));
    }

    @Test
    public void aPieceIsOutlinedWithAnArrowOutOfEachConnector() {
        SceneBlocks scene = new JigsawPieceSceneView().scene(engine, request("hall", 0));

        SceneMark outline = only(scene, Tone.OUTLINE);
        assertEquals(SceneBlocks.NO_PART, outline.part());
        assertArrayEquals(new double[]{-1, 0, 0}, outline.from(), 0);
        assertArrayEquals(new double[]{2, 1, 1}, outline.to(), 0);
        List<SceneMark> arrows = marked(scene, Tone.OPEN);
        assertEquals(List.of(0, 1), arrows.stream().map(SceneMark::part).toList());
        assertArrayEquals(new double[]{1.5, 0.5, 0.5}, arrows.get(0).from(), 0);
        assertArrayEquals(new double[]{1.5 + JigsawMarks.ARROW_REACH_BLOCKS, 0.5, 0.5}, arrows.get(0).to(), 0);
    }

    @Test
    public void aConnectorWithoutATargetIsBrokenAndOpensItsPool() throws Exception {
        CompatTestPlatform.write(data.getDataFolder(), "jigsaw-pieces/half.json",
                "{\"object\": \"hall\", \"connectors\": [{\"position\": {\"x\": 0, \"y\": 0, \"z\": 0}, \"direction\": \"WEST_NEGATIVE_X\", \"pool\": \"halls\", \"name\": \"door\"}]}");

        SceneBlocks scene = new JigsawPieceSceneView().scene(engine, request("half", 0));

        assertEquals(1, marked(scene, Tone.BROKEN).size());
        assertEquals(ScenePart.opening("door", JigsawPoolSceneView.ID, "halls"), scene.describedParts().get(0));
    }

    @Test
    public void aConnectorFacesWhereItConnects() {
        JsonObject connector = JsonParser.parseString("{\"direction\": \"UP_POSITIVE_Y\", \"top\": \"EAST_POSITIVE_X\"}").getAsJsonObject();

        assertEquals("minecraft:jigsaw[orientation=up_east]",
                JigsawDrawing.markerOf(data.getGson().fromJson(connector, art.arcane.iris.structure.jigsaw.IrisJigsawConnector.class)));
        assertEquals("minecraft:jigsaw[orientation=north_up]",
                JigsawDrawing.markerOf(new art.arcane.iris.structure.jigsaw.IrisJigsawConnector()));
    }

    @Test
    public void aPiecesConnectorsAreItsNodesInFileOrder() {
        List<GraphNode> graph = new JigsawPieceSceneView().graph(engine, "hall", JsonParser.parseString(HALL_PIECE).getAsJsonObject());

        GraphNode piece = graph.get(0);
        assertEquals("hall", piece.title());
        assertEquals(2, piece.children().size());
        GraphNode second = piece.children().get(1).node();
        assertEquals("door → door", second.title());
        assertEquals(1, second.part());
        assertEquals(List.of("halls"), second.roles());
        assertEquals(JsonPath.ROOT.member("connectors").element(1), second.path());
        assertEquals("Connector", piece.edits().additions().get(0).label());
    }

    @Test
    public void aNewPieceIsMadeForTheObjectOfItsName() {
        String starter = new JigsawPieceSceneView().creation().orElseThrow().starter("walls/gate");

        assertEquals("{\"object\":\"walls/gate\",\"connectors\":[]}", starter);
    }

    @Test
    public void aNewStructureStartsFromThePoolOfItsName() {
        String starter = new JigsawStructureSceneView().creation().orElseThrow().starter("towns/plains");

        assertEquals("{\"startPool\":\"towns/plains\"}", starter);
    }

    @Test
    public void aPoolLaysItsPiecesSideBySideOnePartPerEntry() {
        SceneBlocks scene = new JigsawPoolSceneView().scene(engine, request("halls", 0));

        assertEquals(6, scene.count());
        assertEquals(List.of(0, 0, 0, 2, 2, 2), sorted(scene.parts()));
    }

    @Test
    public void eachPieceOfAPoolIsOutlinedAndOpensThePiece() {
        SceneBlocks scene = new JigsawPoolSceneView().scene(engine, request("halls", 0));

        assertEquals(List.of(0, 2), marked(scene, Tone.OUTLINE).stream().map(SceneMark::part).toList());
        assertEquals(4, marked(scene, Tone.OPEN).size());
        assertEquals(ScenePart.opening("hall", JigsawPieceSceneView.ID, "hall"), scene.describedParts().get(2));
    }

    @Test
    public void anEmptyPoolEntryIsANodeOfItsOwn() {
        List<GraphNode> graph = new JigsawPoolSceneView().graph(engine, "halls", JsonParser.parseString(HALLS_POOL).getAsJsonObject());

        List<String> titles = graph.get(0).children().stream().map(link -> link.node().title()).toList();
        assertEquals(List.of("hall", "Nothing", "hall"), titles);
        assertEquals(List.of("×2"), graph.get(0).children().get(0).node().roles());
    }

    @Test
    public void aStructureHasOneVariantPerPreviewSeed() {
        List<SceneEntry> entries = new JigsawStructureSceneView().entries(engine);

        assertEquals(List.of(new SceneEntry("corridor", "corridor", "", JigsawStructureSceneView.PREVIEW_SEEDS),
                new SceneEntry("deadend", "deadend", "", JigsawStructureSceneView.PREVIEW_SEEDS)), entries);
        assertEquals(JigsawStructureSceneView.FIRST_PREVIEW_SEED, JigsawStructureSceneView.seedOf(0));
        assertEquals(JigsawStructureSceneView.FIRST_PREVIEW_SEED, JigsawStructureSceneView.seedOf(JigsawStructureSceneView.PREVIEW_SEEDS));
    }

    @Test
    public void anAssembledStructureHasOnePartPerPlacedPiece() {
        SceneBlocks scene = new JigsawStructureSceneView().scene(engine, request("corridor", 0));

        List<Integer> parts = sorted(scene.parts());
        assertTrue(scene.count() > 0);
        assertFalse(parts.contains(SceneBlocks.NO_PART));
        assertTrue(parts.get(parts.size() - 1) >= 1);
    }

    @Test
    public void anAssembledStructureOutlinesEachPieceAndLinksItsJoints() {
        SceneBlocks scene = new JigsawStructureSceneView().scene(engine, request("corridor", 0));

        int pieces = scene.describedParts().size();
        assertTrue(pieces >= 2);
        assertEquals(pieces, marked(scene, Tone.OUTLINE).size());
        assertEquals(2 * pieces, marked(scene, Tone.LINKED).size() + marked(scene, Tone.OPEN).size());
        assertEquals(2 * (pieces - 1), marked(scene, Tone.LINKED).size());
        assertEquals(ScenePart.opening("hall", JigsawPieceSceneView.ID, "hall"), scene.describedParts().get(0));
        SceneMark limit = only(scene, Tone.LIMIT);
        assertEquals(-32, limit.from()[0], 0);
        assertEquals(33, limit.to()[2], 0);
    }

    @Test
    public void aFailedAssemblyMarksTheBlockNothingFitInto() {
        SceneBlocks scene = new JigsawStructureSceneView().scene(engine, request("deadend", 0));

        SceneMark gap = marked(scene, Tone.FAILURE).stream().filter(mark -> mark.shape() == SceneMark.Shape.BOX).findFirst().orElseThrow();
        assertArrayEquals(new double[]{2, 0, 0}, gap.from(), 0);
        assertArrayEquals(new double[]{3, 1, 1}, gap.to(), 0);
        assertTrue(marked(scene, Tone.FAILURE).stream().anyMatch(pin -> pin.shape() == SceneMark.Shape.ARROW
                && Arrays.equals(new double[]{2.5, 1, 0.5}, pin.to())
                && pin.from()[1] == 1 + JigsawMarks.FAILURE_PIN_BLOCKS));
    }

    @Test
    public void theChecksSayWhatEachSeedAssembles() {
        SceneForm form = new JigsawStructureSceneView().form(engine, "corridor", Map.of());

        assertTrue(form.fields().isEmpty());
        assertTrue(form.notes().toString(), form.notes().stream().anyMatch(note -> note.startsWith("Seed 1337: ")));
        assertEquals(JigsawStructureSceneView.PREVIEW_SEEDS, form.notes().stream().filter(note -> note.startsWith("Seed ")).count());
        assertTrue(form.notes().get(0).startsWith("Seed 1337: "));
    }

    @Test
    public void aMissingEntryIsReportedAsMissing() {
        assertThrows(NoSuchElementException.class, () -> new JigsawPieceSceneView().scene(engine, request("gone", 0)));
        assertThrows(NoSuchElementException.class, () -> new JigsawPoolSceneView().scene(engine, request("gone", 0)));
        assertThrows(NoSuchElementException.class, () -> new JigsawStructureSceneView().form(engine, "gone", Map.of()));
    }

    // A hall three blocks long, written the way the studio captures objects: from the lowest corner.
    private static void writeHall(File pack) throws Exception {
        IrisObject hall = new IrisObject(3, 1, 1);
        hall.setUnsigned(0, 0, 0, B.getState("minecraft:stone"));
        hall.setUnsigned(1, 0, 0, B.getState("minecraft:cobblestone"));
        hall.setUnsigned(2, 0, 0, B.getState("minecraft:stone"));
        File file = new File(pack, "objects/hall.iob");
        file.getParentFile().mkdirs();
        hall.write(file);
    }

    private static List<SceneMark> marked(SceneBlocks scene, Tone tone) {
        return scene.marks().stream().filter(mark -> mark.tone() == tone).toList();
    }

    private static SceneMark only(SceneBlocks scene, Tone tone) {
        List<SceneMark> marks = marked(scene, tone);
        assertEquals(1, marks.size());
        return marks.get(0);
    }

    private static SceneRequest request(String key, int variant) {
        return new SceneRequest(key, variant, 0, Map.of());
    }

    private static List<Integer> sorted(int[] parts) {
        return Arrays.stream(parts).sorted().boxed().toList();
    }
}
