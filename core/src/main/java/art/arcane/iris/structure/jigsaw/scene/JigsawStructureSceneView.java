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
import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.iris.structure.graph.StructureAssemblyResult;
import art.arcane.iris.structure.graph.StructureGraphCatalog;
import art.arcane.iris.structure.graph.StructureGraphCompilation;
import art.arcane.iris.structure.graph.StructureGraphDiagnostic;
import art.arcane.iris.structure.jigsaw.IrisJigsawThemeSet;
import art.arcane.iris.structure.jigsaw.IrisJigsawWorkcell;
import art.arcane.iris.structure.placement.ConnectorSpot;
import art.arcane.iris.structure.placement.IrisStructure;
import art.arcane.iris.structure.placement.PlacedConnector;
import art.arcane.iris.structure.placement.PlacedStructurePiece;
import art.arcane.iris.structure.placement.StructureAssembler;
import art.arcane.iris.studio.scene.EditableSceneView;
import art.arcane.iris.studio.scene.GraphNode;
import art.arcane.iris.studio.scene.GraphNode.Addition;
import art.arcane.iris.studio.scene.GraphNode.Edits;
import art.arcane.iris.studio.scene.GraphNode.Link;
import art.arcane.iris.studio.scene.GraphNode.NodeSettings;
import art.arcane.iris.studio.scene.JsonPath;
import art.arcane.iris.studio.scene.SceneBlocks;
import art.arcane.iris.studio.scene.SceneEntry;
import art.arcane.iris.studio.scene.SceneForm;
import art.arcane.iris.studio.scene.ScenePart;
import art.arcane.iris.studio.scene.SceneRequest;
import art.arcane.volmlib.util.math.RNG;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Each jigsaw structure as the assembler builds it, one variant per preview seed and one part per placed piece, with
 * what the structure's checks find about it. Its own file is edited as nodes.
 */
public final class JigsawStructureSceneView implements EditableSceneView {
    /** The seed of the first variant, the one the in-game preview assembles too. */
    static final long FIRST_PREVIEW_SEED = 1337L;
    static final int PREVIEW_SEEDS = 8;
    /** Diagnostics of one severity listed before the rest are only counted. */
    static final int SHOWN_DIAGNOSTICS = 5;
    static final String ID = "jigsawStructures";
    private static final IrisPosition ORIGIN = new IrisPosition(0, 0, 0);
    private static final int BLOCKS_PER_CHUNK = 16;
    private static final String THEMES = "themeSets";
    private static final String WORKCELLS = "planarWorkcells";
    private static final String PLAIN = "";
    private static final String NEW_THEME = "{\"key\": \"\", \"weight\": 1}";
    // A structure starts from the pool of its own name, as Jigsaw Studio projects do, so one made for a pool is valid at once.
    private static final Creation CREATION = new Creation("structures", JigsawStructureSceneView::starterOf, "");

    private final JigsawEntries<IrisStructure> structures = new JigsawEntries<>(IrisStructure.class, "structure");

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String label() {
        return "Structures";
    }

    @Override
    public String description() {
        return "Every jigsaw structure assembled in 3D, one variant per seed, edited as nodes";
    }

    @Override
    public List<SceneEntry> entries(Engine engine) {
        return structures.list(engine.getData(), PREVIEW_SEEDS);
    }

    // A seed that fails draws the pieces placed before it failed and marks where it gave up, or draws nothing when it
    // never started; the form says why.
    @Override
    public SceneBlocks scene(Engine engine, SceneRequest request) {
        IrisData data = engine.getData();
        IrisStructure structure = structures.load(data, request.key());
        Assembly assembly = assemble(data, structure, seedOf(request.variant()));
        SceneCanvas canvas = new SceneCanvas();
        if (assembly.result() == null) {
            return canvas.toScene();
        }
        List<PlacedStructurePiece> pieces = assembly.result().pieces();
        List<List<PlacedConnector>> connectors = pieces.stream().map(assembly.assembler()::connectorsOf).toList();
        Set<ConnectorSpot> everySpot = connectors.stream().flatMap(List::stream).map(PlacedConnector::spot).collect(Collectors.toSet());
        for (int index = 0; index < pieces.size(); index++) {
            PlacedStructurePiece piece = pieces.get(index);
            JigsawDrawing.drawPlaced(canvas, piece, connectors.get(index), index);
            JigsawMarks.markPlaced(canvas, piece, index);
            JigsawMarks.markPlacedConnectors(canvas, connectors.get(index), everySpot, index);
            String pieceKey = piece.getPiece().getLoadKey();
            canvas.describe(index, ScenePart.opening(JigsawEntries.nameOf(pieceKey), JigsawPieceSceneView.ID, pieceKey));
        }
        assembly.result().failure().ifPresent(spot -> JigsawMarks.markFailure(canvas, spot));
        markLimit(canvas, structure, pieces);
        return canvas.toScene();
    }

    // The assembler keeps every piece within maxSizeChunks of the origin across, at any height.
    private static void markLimit(SceneCanvas canvas, IrisStructure structure, List<PlacedStructurePiece> pieces) {
        if (pieces.isEmpty()) {
            return;
        }
        int minY = pieces.stream().mapToInt(PlacedStructurePiece::getMinY).min().orElseThrow();
        int maxY = pieces.stream().mapToInt(PlacedStructurePiece::getMaxY).max().orElseThrow();
        JigsawMarks.markLimit(canvas, structure.getMaxSizeChunks() * BLOCKS_PER_CHUNK, minY, maxY);
    }

    @Override
    public boolean tracesParts() {
        return true;
    }

    @Override
    public boolean hasForm() {
        return true;
    }

    @Override
    public SceneForm form(Engine engine, String key, Map<String, String> overrides) {
        IrisData data = engine.getData();
        IrisStructure structure = structures.load(data, key);
        StructureGraphCompilation compilation = StructureGraphCatalog.compile(data, structure);
        List<String> notes = new ArrayList<>();
        if (compilation.hasErrors()) {
            notes.add("Nothing assembles until the errors are fixed.");
        } else {
            for (int variant = 0; variant < PREVIEW_SEEDS; variant++) {
                notes.add(outcomeOf(assemble(data, structure, seedOf(variant))));
            }
        }
        notes.addAll(diagnosticsOf(compilation, StructureGraphDiagnostic.Severity.ERROR, "Error: "));
        notes.addAll(diagnosticsOf(compilation, StructureGraphDiagnostic.Severity.WARNING, "Warning: "));
        return new SceneForm("Checks", List.of(), notes);
    }

    // A graph imported from vanilla can warn about each of a hundred connectors; the first few say what is wrong.
    private static List<String> diagnosticsOf(StructureGraphCompilation compilation, StructureGraphDiagnostic.Severity severity, String prefix) {
        List<String> messages = compilation.getDiagnostics().stream()
                .filter(diagnostic -> diagnostic.severity() == severity)
                .map(diagnostic -> prefix + diagnostic.message())
                .toList();
        if (messages.size() <= SHOWN_DIAGNOSTICS) {
            return messages;
        }
        List<String> shown = new ArrayList<>(messages.subList(0, SHOWN_DIAGNOSTICS));
        shown.add("…and " + (messages.size() - SHOWN_DIAGNOSTICS) + " more like these");
        return shown;
    }

    @Override
    public Optional<File> fileOf(Engine engine, String key) {
        return structures.fileOf(engine.getData(), key);
    }

    @Override
    public List<GraphNode> graph(Engine engine, String key, JsonObject file) {
        JsonPath themes = JsonPath.ROOT.member(THEMES);
        List<Link> children = new ArrayList<>();
        children.addAll(listed(themes, file.get(THEMES), "Theme", IrisJigsawThemeSet.class));
        children.addAll(listed(JsonPath.ROOT.member(WORKCELLS), file.get(WORKCELLS), "Workcell", IrisJigsawWorkcell.class));
        GraphNode structure = new GraphNode("Structure", JigsawEntries.nameOf(key), JsonPath.ROOT, SceneBlocks.NO_PART, List.of(),
                List.of(new NodeSettings("Structure", JsonPath.ROOT, IrisStructure.class, Set.of(THEMES, WORKCELLS))),
                children, new Edits(Optional.empty(), false, List.of(new Addition("Theme", themes, NEW_THEME))));
        return List.of(structure);
    }

    @Override
    public Optional<Creation> creation() {
        return Optional.of(CREATION);
    }

    static long seedOf(int variant) {
        return FIRST_PREVIEW_SEED + Math.floorMod(variant, PREVIEW_SEEDS);
    }

    private static String starterOf(String key) {
        JsonObject starter = new JsonObject();
        starter.addProperty("startPool", key);
        return starter.toString();
    }

    private static Assembly assemble(IrisData data, IrisStructure structure, long seed) {
        try {
            StructureAssembler assembler = StructureAssembler.forData(data, structure, ORIGIN);
            return new Assembly(seed, assembler, assembler.assemble(new RNG(seed)), null);
        } catch (IllegalStateException | IllegalArgumentException failed) {
            return new Assembly(seed, null, null, failed.getMessage());
        }
    }

    private static String outcomeOf(Assembly assembly) {
        String seed = "Seed " + assembly.seed() + ": ";
        if (assembly.result() == null) {
            return seed + "fails, " + assembly.failure();
        }
        StructureAssemblyResult result = assembly.result();
        String pieces = piecesOf(result.pieces().size());
        String theme = result.selectedTheme().isEmpty() ? "" : " in theme " + result.selectedTheme();
        return switch (result.status()) {
            case COMPLETE -> seed + pieces + theme;
            case INTENTIONAL_EMPTY -> seed + "places nothing, " + result.detail();
            default -> seed + "fails after " + pieces + theme + ", " + result.detail();
        };
    }

    private static String piecesOf(int count) {
        return count + (count == 1 ? " piece" : " pieces");
    }

    private static List<Link> listed(JsonPath list, JsonElement written, String kind, Class<?> settings) {
        if (!(written instanceof JsonArray array)) {
            return List.of();
        }
        List<Link> links = new ArrayList<>();
        for (int index = 0; index < array.size(); index++) {
            JsonPath path = list.element(index);
            links.add(new Link(PLAIN, new GraphNode(kind, kind, path, SceneBlocks.NO_PART, List.of(),
                    List.of(new NodeSettings(kind, path, settings, Set.of())), List.of(), Edits.NONE)));
        }
        return links;
    }

    /** One assembly of a structure: the assembler and what it placed, or why it threw. */
    private record Assembly(long seed, StructureAssembler assembler, StructureAssemblyResult result, String failure) {
    }
}
