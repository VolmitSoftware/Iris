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
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.structure.jigsaw.IrisJigsawPiece;
import art.arcane.iris.structure.jigsaw.IrisJigsawPieceEntry;
import art.arcane.iris.structure.jigsaw.IrisJigsawPool;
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
import com.google.gson.JsonPrimitive;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** Each jigsaw pool as its pieces side by side, one part per entry, edited as nodes. */
public final class JigsawPoolSceneView implements EditableSceneView {
    /** Blocks of air left between two pieces of a pool. */
    static final int GAP_BLOCKS = 3;
    static final String ID = "jigsawPools";
    private static final String PIECES = "pieces";
    private static final String PIECE = "piece";
    private static final String EMPTY = "empty";
    private static final String WEIGHT = "weight";
    private static final String CHOSEN = "";
    private static final String NEW_PIECE = "{\"piece\": \"\", \"weight\": 1}";
    private static final String NEW_EMPTY = "{\"empty\": true, \"weight\": 1}";
    private static final Creation CREATION = new Creation("jigsaw-pools", "{\"pieces\": []}", "");
    private static final int ONE_SCENE = 1;

    private final JigsawEntries<IrisJigsawPool> pools = new JigsawEntries<>(IrisJigsawPool.class, "jigsaw pool");

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String label() {
        return "Jigsaw pools";
    }

    @Override
    public String description() {
        return "Every jigsaw pool with its pieces side by side in 3D, edited as nodes";
    }

    @Override
    public List<SceneEntry> entries(Engine engine) {
        return pools.list(engine.getData(), ONE_SCENE);
    }

    // Pieces stand in rows of a near square grid, so a large pool stays in view; an entry whose piece or object is
    // missing takes no room.
    @Override
    public SceneBlocks scene(Engine engine, SceneRequest request) {
        IrisData data = engine.getData();
        IrisJigsawPool pool = pools.load(data, request.key());
        List<IrisJigsawPieceEntry> entries = pool.getPieces() == null ? List.of() : pool.getPieces();
        List<Shown> shown = new ArrayList<>();
        for (int index = 0; index < entries.size(); index++) {
            IrisJigsawPiece piece = pieceOf(data, entries.get(index));
            IrisObject object = piece == null ? null : data.getObjectLoader().load(piece.getObject());
            if (object != null) {
                shown.add(new Shown(index, entries.get(index).getPiece().trim(), piece, object));
            }
        }
        SceneCanvas canvas = new SceneCanvas();
        int perRow = Math.max(1, (int) Math.ceil(Math.sqrt(shown.size())));
        int rowZ = 0;
        for (int rowStart = 0; rowStart < shown.size(); rowStart += perRow) {
            List<Shown> row = shown.subList(rowStart, Math.min(shown.size(), rowStart + perRow));
            int nextX = 0;
            for (Shown entry : row) {
                draw(canvas, entry, nextX, rowZ);
                nextX += entry.object().getW() + GAP_BLOCKS;
            }
            rowZ += row.stream().mapToInt(entry -> entry.object().getD()).max().orElse(0) + GAP_BLOCKS;
        }
        return canvas.toScene();
    }

    @Override
    public boolean tracesParts() {
        return true;
    }

    @Override
    public Optional<File> fileOf(Engine engine, String key) {
        return pools.fileOf(engine.getData(), key);
    }

    @Override
    public List<GraphNode> graph(Engine engine, String key, JsonObject file) {
        JsonPath pieces = JsonPath.ROOT.member(PIECES);
        GraphNode pool = new GraphNode("Pool", JigsawEntries.nameOf(key), JsonPath.ROOT, SceneBlocks.NO_PART, List.of(),
                List.of(new NodeSettings("Pool", JsonPath.ROOT, IrisJigsawPool.class, Set.of(PIECES))),
                entryLinks(pieces, file.get(PIECES)),
                new Edits(Optional.empty(), false, List.of(new Addition("Piece", pieces, NEW_PIECE), new Addition("Empty", pieces, NEW_EMPTY))));
        return List.of(pool);
    }

    @Override
    public Optional<Creation> creation() {
        return Optional.of(CREATION);
    }

    // Objects store their blocks around their center, so the center is added to put the lowest corner at (x, 0, z).
    private static void draw(SceneCanvas canvas, Shown entry, int x, int z) {
        IrisObject object = entry.object();
        int dx = x + object.getCenter().getBlockX();
        int dy = object.getCenter().getBlockY();
        int dz = z + object.getCenter().getBlockZ();
        JigsawDrawing.drawObject(canvas, object, dx, dy, dz, entry.part());
        JigsawDrawing.drawConnectors(canvas, object, entry.piece().getConnectors(), dx, dy, dz, connector -> entry.part());
        JigsawMarks.markObject(canvas, object, dx, dy, dz, entry.part());
        JigsawMarks.markConnectors(canvas, object, entry.piece().getConnectors(), dx, dy, dz, connector -> entry.part());
        canvas.describe(entry.part(), ScenePart.opening(JigsawEntries.nameOf(entry.pieceKey()), JigsawPieceSceneView.ID, entry.pieceKey()));
    }

    private static IrisJigsawPiece pieceOf(IrisData data, IrisJigsawPieceEntry entry) {
        if (entry == null || entry.isEmpty() || entry.getPiece() == null || entry.getPiece().isBlank()) {
            return null;
        }
        return data.load(IrisJigsawPiece.class, entry.getPiece().trim(), false);
    }

    // The scene numbers each entry by its place in the file, so an entry's node and its piece are one part.
    private static List<Link> entryLinks(JsonPath list, JsonElement written) {
        if (!(written instanceof JsonArray array)) {
            return List.of();
        }
        List<Link> links = new ArrayList<>();
        for (int index = 0; index < array.size(); index++) {
            JsonPath path = list.element(index);
            JsonObject entry = array.get(index) instanceof JsonObject object ? object : new JsonObject();
            boolean empty = entry.get(EMPTY) instanceof JsonPrimitive flag && flag.isBoolean() && flag.getAsBoolean();
            String title = empty ? "Nothing" : JsonMembers.textAt(entry, PIECE).filter(piece -> !piece.isBlank()).orElse("No piece");
            links.add(new Link(CHOSEN, new GraphNode(empty ? "Empty" : "Entry", title, path, index, weightOf(entry),
                    List.of(new NodeSettings("Entry", path, IrisJigsawPieceEntry.class, Set.of())), List.of(), Edits.NONE)));
        }
        return links;
    }

    private static List<String> weightOf(JsonObject entry) {
        return entry.get(WEIGHT) instanceof JsonPrimitive weight && weight.isNumber() ? List.of("×" + weight.getAsNumber()) : List.of("×1");
    }

    /** An entry that has a piece to draw, as the part numbered by its place in the pool. */
    private record Shown(int part, String pieceKey, IrisJigsawPiece piece, IrisObject object) {
    }
}
