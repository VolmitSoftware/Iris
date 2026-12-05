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

package art.arcane.iris.structure;

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.volmlib.nativelib.NativeAdapters;
import art.arcane.volmlib.nativelib.terrain.NativeStructureReader;
import art.arcane.iris.structure.authoring.StructureBackend;
import art.arcane.iris.structure.authoring.StructureCapability;
import art.arcane.iris.structure.authoring.StructureKey;
import art.arcane.iris.structure.authoring.StructureLoss;
import art.arcane.iris.structure.authoring.StructureResourceBundle;
import art.arcane.iris.structure.authoring.StructureSource;
import art.arcane.iris.structure.authoring.StructureWriteMode;
import art.arcane.iris.structure.authoring.StructureWriteResult;
import art.arcane.iris.structure.graph.StructureGraphValidationException;
import art.arcane.iris.structure.graph.StructureResourceBundleGraphCompiler;
import art.arcane.iris.structure.jigsaw.IrisJigsawBranchFailurePolicy;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.spi.IrisLogging;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.structure.Structure;

import java.io.IOException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public final class VillageImporter {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Set<String> PRINTED_FAILURE_SIGNATURES = ConcurrentHashMap.newKeySet();
    private static final VillageGraphCapture.TemplateSource SERVER_TEMPLATES = new ServerTemplates();

    public record Result(
            boolean success,
            String message,
            int pools,
            int pieces,
            List<StructureLoss> losses,
            boolean retryableFailure
    ) {
        public Result(boolean success, String message, int pools, int pieces, List<StructureLoss> losses) {
            this(success, message, pools, pieces, losses, false);
        }

        public Result {
            losses = List.copyOf(losses);
        }
    }

    private VillageImporter() {
    }

    public static Result importVillage(IrisData data, NamespacedKey structureKey, String name, StructureImporter.Mode mode) {
        return importVillage(data, structureKey, name, mode, StructureImporter.Ownership.EDITABLE);
    }

    static Result importVillage(
            IrisData data,
            NamespacedKey structureKey,
            String name,
            StructureImporter.Mode mode,
            StructureImporter.Ownership ownership
    ) {
        NativeStructureReader.Session session;
        try {
            session = NativeAdapters.require(NativeStructureReader.class).open();
        } catch (Exception e) {
            reportFailure(e);
            return failed("Failed to access server registries: " + e, List.of(), true);
        }

        NativeStructureReader.Structure nativeStructure;
        int maxDepth;
        int maxDistanceFromCenter;
        try {
            nativeStructure = session.structure(structureKey.toString());
            if (nativeStructure == null) {
                return failed("No structure registered for key " + structureKey, List.of());
            }
            if (!nativeStructure.jigsaw()) {
                return failed("Structure " + structureKey + " is not a jigsaw structure ("
                        + nativeStructure.typeName() + "); use 'import' for single-template structures", List.of());
            }
            maxDepth = nativeStructure.maxDepth();
            maxDistanceFromCenter = nativeStructure.maxDistanceFromCenter();
        } catch (Exception e) {
            reportFailure(e);
            return failed("Failed to read jigsaw structure graph: " + e, List.of(), true);
        }

        String startPoolKey;
        try {
            startPoolKey = nativeStructure.startPoolKey();
        } catch (Exception e) {
            reportFailure(e);
            return failed("Could not resolve the start pool key for " + structureKey + ": " + e, List.of(), true);
        }
        if (startPoolKey == null) {
            return failed("Could not resolve the start pool key for " + structureKey, List.of());
        }

        VillageGraphCapture graph = new VillageGraphCapture(session, name, startPoolKey, new java.util.Random(structureKey.hashCode()),
                SERVER_TEMPLATES);
        graph.capture();
        if (graph.incomplete()) {
            return failed("Failed to capture the complete graph for " + structureKey + ": " + graph.incompleteReason(),
                    graph.losses(), graph.retryableFailure());
        }
        if (graph.emittedPoolMembers() == 0) {
            return failed("Imported 0 attachable or empty pool members for " + structureKey, graph.losses());
        }
        VillageRoot root = new VillageRoot(structureKey, name, startPoolKey, maxDepth, maxDistanceFromCenter);
        return writeGraph(data, ownership, writeMode(mode), root, graph);
    }

    /** The imported structure's identity and the limits its graph is assembled under. */
    private record VillageRoot(
            NamespacedKey structureKey,
            String name,
            String startPoolKey,
            int maxDepth,
            int maxDistanceFromCenter
    ) {
    }

    private static StructureWriteMode writeMode(StructureImporter.Mode mode) {
        return mode == StructureImporter.Mode.OVERWRITE ? StructureWriteMode.OVERWRITE : StructureWriteMode.ADD_ONLY;
    }

    private static Result writeGraph(
            IrisData data,
            StructureImporter.Ownership ownership,
            StructureWriteMode writeMode,
            VillageRoot root,
            VillageGraphCapture graph
    ) {
        List<StructureLoss> losses = graph.losses();
        String writeNote;
        try {
            StructureResourceBundle bundle = bundle(root, graph);
            StructureResourceBundleGraphCompiler.requireViable(bundle);
            StructureWriteResult writeResult = ownership.write(data, bundle, writeMode);
            reportWriteFailure(writeResult);
            if (!writeResult.successful()) {
                return new Result(false, writeFailureMessage(root.name(), writeResult), graph.poolCount(),
                        graph.pieceCount(), losses, writeResult.failure().isPresent());
            }
            if (writeResult.committed()) {
                data.invalidateStructureResources();
            }
            writeNote = writeResultNote(writeResult);
        } catch (StructureGraphValidationException e) {
            return new Result(false, "Failed writing jigsaw resources for '" + root.name() + "': " + e.getMessage(),
                    graph.poolCount(), graph.pieceCount(), losses, graph.retryableFailure());
        } catch (Exception e) {
            reportFailure(e);
            return new Result(false, "Failed writing jigsaw resources for '" + root.name() + "': " + e,
                    graph.poolCount(), graph.pieceCount(), losses, true);
        }

        String msg = "Imported jigsaw structure " + root.structureKey() + " as '" + root.name() + "': " + graph.pieceCount() + " pieces, " + graph.poolCount() + " pools, " + graph.pieceBlocks() + " blocks";
        if (!losses.isEmpty()) {
            msg += " (" + losses.size() + " fidelity warning(s) recorded)";
        }
        return new Result(true, msg + writeNote, graph.poolCount(), graph.pieceCount(), losses);
    }

    private static StructureResourceBundle bundle(VillageRoot root, VillageGraphCapture graph) throws IOException {
        Set<StructureCapability> capabilities = graph.capabilities();
        StructureKey sourceKey = StructureKey.parse(root.structureKey().toString());
        StructureSource.Kind sourceKind = root.structureKey().getNamespace().equals("minecraft")
                ? StructureSource.Kind.VANILLA : StructureSource.Kind.DATAPACK;
        StructureSource source = new StructureSource(sourceKind, sourceKey, Bukkit.getBukkitVersion(), "");
        Map<String, byte[]> objectResources = graph.serializedObjects();
        Map<String, Object> rootStructure = structureJson(
                root.structureKey().toString(),
                poolName(root.name(), root.startPoolKey()),
                root.maxDepth(),
                root.maxDistanceFromCenter());
        return buildBundle(
                new StructureKey("iris", root.name()),
                source,
                objectResources,
                graph.pieces(),
                graph.pools(),
                rootStructure,
                capabilities,
                graph.losses());
    }

    static StructureResourceBundle buildBundle(
            StructureKey bundleKey,
            StructureSource source,
            Map<String, byte[]> objects,
            Map<String, Map<String, Object>> pieces,
            Map<String, Map<String, Object>> pools,
            Map<String, Object> structure,
            Set<StructureCapability> capabilities,
            List<StructureLoss> losses
    ) {
        StructureResourceBundle.Builder bundle = StructureResourceBundle.builder(bundleKey)
                .source(source)
                .backend(StructureBackend.IRIS_ASSEMBLY)
                .capabilities(capabilities)
                .losses(losses);
        for (Map.Entry<String, byte[]> entry : objects.entrySet()) {
            bundle.resource("objects/" + entry.getKey() + ".iob", entry.getValue());
        }
        for (Map.Entry<String, Map<String, Object>> entry : pieces.entrySet()) {
            bundle.textResource("jigsaw-pieces/" + entry.getKey() + ".json", GSON.toJson(entry.getValue()));
        }
        for (Map.Entry<String, Map<String, Object>> entry : pools.entrySet()) {
            bundle.textResource("jigsaw-pools/" + entry.getKey() + ".json", GSON.toJson(entry.getValue()));
        }
        bundle.textResource("structures/" + bundleKey.path() + ".json", GSON.toJson(structure));
        return bundle.build();
    }

    record ImportedTemplate(
            IrisObject object,
            int blocks,
            int nonAirBlocks,
            List<Map<String, Object>> connectors,
            List<StructureCapability> capabilities
    ) {
        ImportedTemplate {
            connectors = List.copyOf(connectors);
            capabilities = List.copyOf(capabilities);
        }

        int emittedBlocks(PoolMemberNormalization normalization) {
            return normalization.disposition() == PoolMemberDisposition.PHYSICAL ? blocks : 0;
        }

        List<StructureCapability> emittedCapabilities(PoolMemberNormalization normalization) {
            return normalization.disposition() == PoolMemberDisposition.PHYSICAL ? capabilities : List.of();
        }
    }

    enum PoolMemberDisposition {
        PHYSICAL,
        EMPTY,
        OMITTED
    }

    record PoolMemberNormalization(
            PoolMemberDisposition disposition,
            Map<String, Object> poolEntry,
            List<StructureLoss> losses
    ) {
        PoolMemberNormalization {
            poolEntry = Collections.unmodifiableMap(new LinkedHashMap<>(poolEntry));
            losses = List.copyOf(losses);
        }
    }

    static Map<String, Object> connectorJson(
            int x,
            int y,
            int z,
            String front,
            String top,
            String poolId,
            String baseName,
            String nameId,
            String targetId,
            Object jointType,
            ConnectorMetadata metadata
    ) {
        Map<String, Object> connector = new LinkedHashMap<>();
        Map<String, Object> position = new LinkedHashMap<>();
        position.put("x", x);
        position.put("y", y);
        position.put("z", z);
        connector.put("position", position);
        connector.put("direction", irisDirection(front));
        connector.put("top", irisDirection(top));
        connector.put("pool", poolId == null ? "" : poolName(baseName, poolId));
        connector.put("name", nameId);
        connector.put("targetName", targetId);
        connector.put("joint", jointType != null && jointType.toString().toUpperCase().contains("ALIGN") ? "ALIGNED" : "ROLLABLE");
        connector.put("finalState", metadata.finalState());
        connector.put("selectionPriority", metadata.selectionPriority());
        connector.put("placementPriority", metadata.placementPriority());
        return connector;
    }

    static ConnectorMetadata readConnectorMetadata(NativeStructureReader.ConnectorMetadata source) {
        String finalState = source.finalState();
        String normalizedFinalState = finalState == null || finalState.isBlank()
                ? "minecraft:air"
                : StructureImporter.normalizeJigsawFinalState(finalState);
        return new ConnectorMetadata(normalizedFinalState, source.selectionPriority(), source.placementPriority());
    }

    private static String irisDirection(String front) {
        return switch (front) {
            case "up" -> "UP_POSITIVE_Y";
            case "down" -> "DOWN_NEGATIVE_Y";
            case "south" -> "SOUTH_POSITIVE_Z";
            case "east" -> "EAST_POSITIVE_X";
            case "west" -> "WEST_NEGATIVE_X";
            default -> "NORTH_NEGATIVE_Z";
        };
    }

    static PoolElementResolution resolvePoolElement(NativeStructureReader.Element element) throws Exception {
        if (element == null) {
            return new PoolElementResolution(null, null, 0, 0);
        }
        List<NativeStructureReader.Element> elements = element.children();
        if (elements == null) {
            return new PoolElementResolution(element, element.templateLocation(), 0, 0);
        }
        if (elements.isEmpty()) {
            return new PoolElementResolution(null, null, 1, 0);
        }
        PoolElementResolution primary = resolvePoolElement(elements.getFirst());
        return new PoolElementResolution(
                primary.physicalElement(),
                primary.templateLocation(),
                primary.listLevels() + 1,
                primary.omittedElements() + elements.size() - 1
        );
    }

    static StructureLoss listElementFallbackLoss(PoolElementResolution resolution, String poolKey) {
        int omitted = resolution.omittedElements();
        String elementLabel = omitted == 1 ? "element" : "elements";
        String levelLabel = resolution.listLevels() == 1 ? "list level" : "nested list levels";
        return StructureLoss.warning(
                StructureCapability.LIST_ELEMENTS,
                "list_pool_overlays_not_imported",
                "Converted the first physical template from a ListPoolElement in source pool " + poolKey
                        + " and omitted " + omitted + " colocated " + elementLabel
                        + ", including their processors, across " + resolution.listLevels() + " " + levelLabel + "."
        );
    }

    static String poolName(String base, String poolKey) {
        StructureKey key = StructureKey.parse(poolKey);
        return base + "/pool/" + key.namespace() + "/" + key.path();
    }

    static String pieceName(String base, String templateLocation) {
        StructureKey key = StructureKey.parse(templateLocation);
        return base + "/piece/" + key.namespace() + "/" + key.path();
    }

    static Map<String, Object> pieceJson(
            String pieceName,
            List<Map<String, Object>> connectors,
            int nonAirBlocks
    ) {
        Map<String, Object> piece = new LinkedHashMap<>();
        piece.put("object", pieceName);
        piece.put("connectors", connectors);
        piece.put("rotatable", true);
        if (nonAirBlocks == 0) {
            piece.put("collidable", false);
        }
        return piece;
    }

    static PoolMemberNormalization normalizePoolMember(
            String sourcePoolKey,
            String irisPoolName,
            boolean startPoolMember,
            int sourcePoolMembershipCount,
            String sourceFallbackKey,
            String templateLocation,
            String irisPieceName,
            int weight,
            int nonAirBlocks,
            List<Map<String, Object>> connectors
    ) {
        if (!connectors.isEmpty() || startPoolMember) {
            return new PoolMemberNormalization(
                    PoolMemberDisposition.PHYSICAL,
                    piecePoolEntry(irisPieceName, weight),
                    List.of());
        }
        if (sourceFallbackKey != null
                && !sourceFallbackKey.isBlank()
                && !sourceFallbackKey.equals(sourcePoolKey)) {
            return new PoolMemberNormalization(
                    PoolMemberDisposition.PHYSICAL,
                    piecePoolEntry(irisPieceName, weight),
                    List.of());
        }
        String affectedResource = "jigsaw-pools/" + irisPoolName + ".json";
        if (nonAirBlocks == 0 && sourcePoolMembershipCount == 1) {
            StructureLoss loss = StructureLoss.warning(
                    StructureCapability.IRIS_PLACEMENT,
                    "connectorless_all_air_member_normalized_empty",
                    "Source pool member " + templateLocation + " in " + sourcePoolKey
                            + " captured no non-air blocks and exposed no jigsaw connectors;"
                            + " its singleton membership was normalized to an explicit empty Iris pool entry"
                            + fallbackContext(sourcePoolKey, sourceFallbackKey) + ".")
                    .affecting(affectedResource);
            return new PoolMemberNormalization(
                    PoolMemberDisposition.EMPTY,
                    emptyPoolEntry(weight),
                    List.of(loss));
        }
        if (nonAirBlocks == 0) {
            StructureLoss loss = StructureLoss.warning(
                    StructureCapability.IRIS_PLACEMENT,
                    "connectorless_all_air_mixed_member_omitted",
                    "Source pool member " + templateLocation + " in " + sourcePoolKey
                            + " captured no non-air blocks and exposed no jigsaw connectors;"
                            + " it was omitted from the mixed " + sourcePoolMembershipCount + "-member pool"
                            + fallbackContext(sourcePoolKey, sourceFallbackKey)
                            + ", changing source selection weights and RNG consumption.")
                    .affecting(affectedResource);
            return new PoolMemberNormalization(
                    PoolMemberDisposition.OMITTED,
                    Map.of(),
                    List.of(loss));
        }
        StructureLoss loss = StructureLoss.warning(
                StructureCapability.BLOCKS,
                "connectorless_non_air_member_omitted",
                "Source pool member " + templateLocation + " in " + sourcePoolKey
                        + " captured " + nonAirBlocks + " non-air block(s) but exposed no jigsaw connectors;"
                        + " it was omitted because it cannot attach to the Iris assembly graph"
                        + fallbackContext(sourcePoolKey, sourceFallbackKey)
                        + ", changing source selection weights and RNG consumption while dropping those blocks.")
                .affecting(affectedResource);
        return new PoolMemberNormalization(
                PoolMemberDisposition.OMITTED,
                Map.of(),
                List.of(loss));
    }

    private static String fallbackContext(String sourcePoolKey, String sourceFallbackKey) {
        if (sourceFallbackKey == null || sourceFallbackKey.isBlank()) {
            return " with no source fallback";
        }
        if (sourceFallbackKey.equals(sourcePoolKey)) {
            return " with its source self-fallback";
        }
        return " before source fallback " + sourceFallbackKey;
    }

    static Map<String, Object> emptyPoolEntry(int weight) {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("empty", true);
        entry.put("weight", weight);
        return entry;
    }

    static Map<String, Object> piecePoolEntry(String pieceName, int weight) {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("piece", pieceName);
        entry.put("weight", weight);
        return entry;
    }

    static Map<String, Object> structureJson(
            String source,
            String startPool,
            int maxDepth,
            int maxDistanceFromCenter
    ) {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("startPool", startPool);
        root.put("maxDepth", Math.max(1, Math.min(30, maxDepth)));
        int maxSizeChunks = Math.max(1, Math.min(32, (Math.max(1, maxDistanceFromCenter) + 15) / 16));
        root.put("maxSizeChunks", maxSizeChunks);
        root.put("placeMode", "STRUCTURE_PIECE");
        root.put("branchFailurePolicy", IrisJigsawBranchFailurePolicy.TERMINATE_BRANCH.name());
        root.put("vanillaSource", source);
        return root;
    }

    private static Result failed(String message, List<StructureLoss> losses) {
        return new Result(false, message, 0, 0, losses);
    }

    private static Result failed(String message, List<StructureLoss> losses, boolean retryableFailure) {
        return new Result(false, message, 0, 0, losses, retryableFailure);
    }

    static void reportFailure(Throwable failure) {
        IrisLogging.reportError(failure);
        if (shouldPrintFullTrace(failure)) {
        }
    }

    /**
     * True the first time a failure signature is seen. A bulk import repeats the same failure once
     * per registered structure, so printing every trace buries the boot log in hundreds of copies
     * of one problem; the per-structure "[fail] key: message" line still reports each occurrence.
     */
    static boolean shouldPrintFullTrace(Throwable failure) {
        if (failure == null) {
            return false;
        }
        StackTraceElement[] trace = failure.getStackTrace();
        String signature = failure.getClass().getName() + '|' + failure.getMessage()
                + '|' + (trace.length == 0 ? "" : trace[0].toString());
        return PRINTED_FAILURE_SIGNATURES.add(signature);
    }

    static void resetFailureLogState() {
        PRINTED_FAILURE_SIGNATURES.clear();
    }

    private static void reportWriteFailure(StructureWriteResult result) {
        result.failure().ifPresent(VillageImporter::reportFailure);
    }

    private static String writeResultNote(StructureWriteResult result) {
        return result.status() == StructureWriteResult.Status.COMMITTED_CLEANUP_REQUIRED
                ? " (committed; staging cleanup is required, see console)" : "";
    }

    private static String writeFailureMessage(String name, StructureWriteResult result) {
        if (result.status() == StructureWriteResult.Status.ADD_ONLY_CONFLICT) {
            return "Skipped (add-only): '" + name + "' already exists";
        }
        if (!result.conflicts().isEmpty()) {
            StructureWriteResult.Conflict conflict = result.conflicts().getFirst();
            return "Import conflict for '" + name + "': " + conflict.relativePath() + " is "
                    + conflict.reason().name().toLowerCase() + ". Existing authored files were preserved.";
        }
        String failure = result.failure().map(VillageImporter::failureDetail).orElse(result.status().name());
        return "Failed writing jigsaw import for '" + name + "': " + failure;
    }

    static String failureDetail(Throwable failure) {
        String message = failure.getMessage();
        return message == null || message.isBlank() ? failure.getClass().getSimpleName() : message;
    }

    record ConnectorMetadata(String finalState, int selectionPriority, int placementPriority) {
    }

    record PoolElementResolution(
            NativeStructureReader.Element physicalElement,
            String templateLocation,
            int listLevels,
            int omittedElements
    ) {
    }

    /** Reads village templates from the server's structure manager. */
    private static final class ServerTemplates implements VillageGraphCapture.TemplateSource {
        @Override
        public boolean isTemplateKey(String templateLocation) {
            return templateKey(templateLocation) != null;
        }

        @Override
        public VillageGraphCapture.TemplateLoad load(String templateLocation) {
            Structure template;
            try {
                template = Bukkit.getStructureManager().loadStructure(templateKey(templateLocation));
            } catch (Exception e) {
                return new VillageGraphCapture.TemplateLoad.LoadFailed(e);
            }
            if (template == null || template.getPalettes().isEmpty()) {
                return new VillageGraphCapture.TemplateLoad.Unregistered();
            }
            try {
                return new VillageGraphCapture.TemplateLoad.Captured(StructureImporter.captureStructure(template));
            } catch (Exception e) {
                return new VillageGraphCapture.TemplateLoad.CaptureFailed(e);
            }
        }

        private static NamespacedKey templateKey(String templateLocation) {
            return NamespacedKey.fromString(templateLocation.toLowerCase());
        }
    }
}
