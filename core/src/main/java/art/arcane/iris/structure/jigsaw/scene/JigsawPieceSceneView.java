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

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.iris.structure.jigsaw.IrisJigsawConnector;
import art.arcane.iris.structure.jigsaw.IrisJigsawPiece;
import art.arcane.iris.structure.jigsaw.IrisJigsawPieceRules;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.studio.scene.EditableSceneView;
import art.arcane.iris.studio.scene.GraphNode;
import art.arcane.iris.studio.scene.GraphNode.Addition;
import art.arcane.iris.studio.scene.GraphNode.Edits;
import art.arcane.iris.studio.scene.GraphNode.Link;
import art.arcane.iris.studio.scene.GraphNode.NodeSettings;
import art.arcane.iris.studio.scene.JsonPath;
import art.arcane.iris.studio.scene.SceneBlocks;
import art.arcane.iris.studio.scene.SceneEntry;
import art.arcane.iris.studio.scene.ScenePart;
import art.arcane.iris.studio.scene.SceneRequest;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** Each jigsaw piece as its object with its connectors, which are the piece's parts, edited as nodes. */
public final class JigsawPieceSceneView implements EditableSceneView {
    static final String ID = "jigsawPieces";
    private static final String CONNECTORS = "connectors";
    private static final String RULES = "rules";
    private static final String POSITION = "position";
    private static final String NAME = "name";
    private static final String DISPLAY_NAME = "displayName";
    private static final String POOL = "pool";
    private static final String TARGET = "targetName";
    private static final String CONNECTS = "";
    private static final String NEW_CONNECTOR = """
            {"position": {"x": 0, "y": 0, "z": 0}, "direction": "NORTH_NEGATIVE_Z", "name": "", "targetName": "", "pool": ""}""";
    // A piece is named like its object, as Jigsaw Studio names them, so a piece made for an object is valid at once.
    private static final Creation CREATION = new Creation("jigsaw-pieces", JigsawPieceSceneView::starterOf, "");
    private static final int ONE_SCENE = 1;

    private final JigsawEntries<IrisJigsawPiece> pieces = new JigsawEntries<>(IrisJigsawPiece.class, "jigsaw piece");

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String label() {
        return "Jigsaw pieces";
    }

    @Override
    public String description() {
        return "Every jigsaw piece with its connectors in 3D, edited as nodes";
    }

    @Override
    public List<SceneEntry> entries(Engine engine) {
        return pieces.list(engine.getData(), ONE_SCENE);
    }

    @Override
    public SceneBlocks scene(Engine engine, SceneRequest request) {
        IrisJigsawPiece piece = pieces.load(engine.getData(), request.key());
        IrisObject object = engine.getData().getObjectLoader().load(piece.getObject());
        SceneCanvas canvas = new SceneCanvas();
        JigsawDrawing.drawObject(canvas, object, 0, 0, 0, SceneBlocks.NO_PART);
        JigsawDrawing.drawConnectors(canvas, object, piece.getConnectors(), 0, 0, 0, connector -> connector);
        JigsawMarks.markObject(canvas, object, 0, 0, 0, SceneBlocks.NO_PART);
        JigsawMarks.markConnectors(canvas, object, piece.getConnectors(), 0, 0, 0, connector -> connector);
        describeConnectors(canvas, piece.getConnectors());
        return canvas.toScene();
    }

    // Pointing at a connector names it, and it opens the pool it draws from.
    private static void describeConnectors(SceneCanvas canvas, List<IrisJigsawConnector> connectors) {
        if (connectors == null) {
            return;
        }
        for (int index = 0; index < connectors.size(); index++) {
            IrisJigsawConnector connector = connectors.get(index);
            if (connector == null) {
                continue;
            }
            String title = titleOf(connector.getName(), connector.getTargetName());
            String pool = connector.getPool() == null ? "" : connector.getPool().trim();
            canvas.describe(index, pool.isEmpty() ? ScenePart.named(title) : ScenePart.opening(title, JigsawPoolSceneView.ID, pool));
        }
    }

    @Override
    public boolean tracesParts() {
        return true;
    }

    @Override
    public Optional<File> fileOf(Engine engine, String key) {
        return pieces.fileOf(engine.getData(), key);
    }

    @Override
    public List<GraphNode> graph(Engine engine, String key, JsonObject file) {
        JsonPath connectors = JsonPath.ROOT.member(CONNECTORS);
        String title = JsonMembers.textAt(file, DISPLAY_NAME).filter(name -> !name.isBlank()).orElse(JigsawEntries.nameOf(key));
        GraphNode piece = new GraphNode("Piece", title, JsonPath.ROOT, SceneBlocks.NO_PART, List.of(),
                List.of(new NodeSettings("Piece", JsonPath.ROOT, IrisJigsawPiece.class, Set.of(CONNECTORS, RULES)),
                        new NodeSettings("Rules", JsonPath.ROOT.member(RULES), IrisJigsawPieceRules.class, Set.of())),
                connectorLinks(connectors, file.get(CONNECTORS)),
                new Edits(Optional.empty(), false, List.of(new Addition("Connector", connectors, NEW_CONNECTOR))));
        return List.of(piece);
    }

    @Override
    public Optional<Creation> creation() {
        return Optional.of(CREATION);
    }

    private static String starterOf(String key) {
        JsonObject starter = new JsonObject();
        starter.addProperty("object", key);
        starter.add(CONNECTORS, new JsonArray());
        return starter.toString();
    }

    // The scene numbers each connector by its place in the file, so a connector's node and its jigsaw block are one part.
    private static List<Link> connectorLinks(JsonPath list, JsonElement written) {
        if (!(written instanceof JsonArray array)) {
            return List.of();
        }
        List<Link> links = new ArrayList<>();
        for (int index = 0; index < array.size(); index++) {
            JsonPath path = list.element(index);
            JsonObject connector = array.get(index) instanceof JsonObject object ? object : new JsonObject();
            links.add(new Link(CONNECTS, new GraphNode("Connector", connectorTitle(connector), path, index, poolOf(connector),
                    List.of(new NodeSettings("Connector", path, IrisJigsawConnector.class, Set.of(POSITION)),
                            new NodeSettings("Position", path.member(POSITION), IrisPosition.class, Set.of())),
                    List.of(), Edits.NONE)));
        }
        return links;
    }

    private static String connectorTitle(JsonObject connector) {
        return titleOf(JsonMembers.textAt(connector, NAME).orElse(""), JsonMembers.textAt(connector, TARGET).orElse(""));
    }

    private static String titleOf(String writtenName, String writtenTarget) {
        String name = writtenName == null ? "" : writtenName;
        String target = writtenTarget == null ? "" : writtenTarget;
        if (name.isBlank() && target.isBlank()) {
            return "Connector";
        }
        return target.isBlank() ? name : (name.isBlank() ? "?" : name) + " → " + target;
    }

    private static List<String> poolOf(JsonObject connector) {
        return JsonMembers.textAt(connector, POOL).filter(pool -> !pool.isBlank()).map(List::of).orElse(List.of());
    }
}
