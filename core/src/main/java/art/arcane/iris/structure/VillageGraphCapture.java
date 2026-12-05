package art.arcane.iris.structure;

import art.arcane.iris.structure.authoring.StructureCapability;
import art.arcane.iris.structure.authoring.StructureLoss;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.volmlib.nativelib.terrain.NativeStructureReader;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Walks a native jigsaw graph from its start pool and converts every reachable pool, template and connector into
 * Iris pool, piece and object resources, recording what could not be carried over.
 */
final class VillageGraphCapture {
    private final NativeStructureReader.Session session;
    private final String name;
    private final String startPoolKey;
    private final Random random;
    private final TemplateSource templates;
    private final List<StructureLoss> losses = new ArrayList<>();
    private final Set<String> visitedPools = new HashSet<>();
    private final Deque<String> poolQueue = new ArrayDeque<>();
    private final Map<String, Map<String, Object>> emittedPools = new LinkedHashMap<>();
    private final Map<String, Map<String, Object>> emittedPieces = new LinkedHashMap<>();
    private final Map<String, IrisObject> emittedObjects = new LinkedHashMap<>();
    private final Map<String, VillageImporter.ImportedTemplate> importedTemplates = new LinkedHashMap<>();
    private final Set<StructureCapability> capabilities = new HashSet<>();
    private final List<String> fatalErrors = new ArrayList<>();
    private boolean retryableFailure;
    private int pieceBlocks;
    private int emittedPoolMembers;

    VillageGraphCapture(NativeStructureReader.Session session, String name, String startPoolKey, Random random,
                        TemplateSource templates) {
        this.session = session;
        this.name = name;
        this.startPoolKey = startPoolKey;
        this.random = random;
        this.templates = templates;
        capabilities.add(StructureCapability.BLOCKS);
        capabilities.add(StructureCapability.CONNECTORS);
        capabilities.add(StructureCapability.IRIS_PLACEMENT);
        losses.add(StructureLoss.warning(
                StructureCapability.NATIVE_PLACEMENT,
                "native_placement_settings_not_imported",
                "Native jigsaw placement settings other than the start pool, maximum depth, and maximum distance are not represented by the Iris assembly."));
    }

    /** Where the village's structure templates come from: the server's structure manager in production. */
    interface TemplateSource {
        boolean isTemplateKey(String templateLocation);

        TemplateLoad load(String templateLocation);
    }

    /** The outcome of loading one structure template and capturing it as an Iris object. */
    sealed interface TemplateLoad {
        record Captured(StructureImporter.CapturedStructure structure) implements TemplateLoad {
        }

        record Unregistered() implements TemplateLoad {
        }

        record LoadFailed(Exception failure) implements TemplateLoad {
        }

        record CaptureFailed(Exception failure) implements TemplateLoad {
        }
    }

    private record Connectors(
            List<Map<String, Object>> json,
            Set<String> targetPoolKeys,
            List<StructureLoss> losses,
            boolean retryableFailure
    ) {
    }

    private record PoolContext(
            String poolKey,
            String irisPoolName,
            String fallbackKey,
            int memberCount,
            List<Object> pieceEntries
    ) {
        String resource() {
            return "jigsaw-pools/" + irisPoolName + ".json";
        }
    }

    void capture() {
        poolQueue.add(startPoolKey);
        while (!poolQueue.isEmpty()) {
            String poolKey = poolQueue.poll();
            if (visitedPools.add(poolKey)) {
                capturePool(poolKey);
            }
        }
    }

    List<StructureLoss> losses() {
        return losses;
    }

    boolean retryableFailure() {
        return retryableFailure;
    }

    boolean incomplete() {
        return !fatalErrors.isEmpty();
    }

    String incompleteReason() {
        return fatalErrors.getFirst() + (fatalErrors.size() == 1 ? "" : " (" + (fatalErrors.size() - 1) + " more)");
    }

    int emittedPoolMembers() {
        return emittedPoolMembers;
    }

    int pieceBlocks() {
        return pieceBlocks;
    }

    int poolCount() {
        return emittedPools.size();
    }

    int pieceCount() {
        return emittedPieces.size();
    }

    Map<String, Map<String, Object>> pools() {
        return emittedPools;
    }

    Map<String, Map<String, Object>> pieces() {
        return emittedPieces;
    }

    /** Connectors are only claimed when none of them was lost on the way. */
    Set<StructureCapability> capabilities() {
        for (StructureLoss loss : losses) {
            if (loss.capability() == StructureCapability.CONNECTORS) {
                capabilities.remove(StructureCapability.CONNECTORS);
                break;
            }
        }
        return capabilities;
    }

    Map<String, byte[]> serializedObjects() throws IOException {
        Map<String, byte[]> objectResources = new LinkedHashMap<>();
        for (Map.Entry<String, IrisObject> entry : emittedObjects.entrySet()) {
            objectResources.put(entry.getKey(), serialize(entry.getValue()));
        }
        return objectResources;
    }

    private void capturePool(String poolKey) {
        NativeStructureReader.Pool pool;
        try {
            pool = session.pool(poolKey);
        } catch (Exception e) {
            recordRetryableFailure(e);
            fatalErrors.add("pool " + poolKey + ": " + e.getMessage());
            return;
        }
        if (pool == null) {
            fatalErrors.add("pool " + poolKey + " is not registered");
            return;
        }
        String irisPoolName = VillageImporter.poolName(name, poolKey);
        String fallbackKey = fallbackKey(pool, poolKey, irisPoolName);
        boolean distinctFallback = fallbackKey != null && !fallbackKey.equals(poolKey);
        if (distinctFallback) {
            poolQueue.add(fallbackKey);
        }
        List<NativeStructureReader.Entry> members = members(pool, poolKey);
        PoolContext context = new PoolContext(poolKey, irisPoolName, fallbackKey, members.size(), new ArrayList<>());
        for (NativeStructureReader.Entry member : members) {
            captureMember(context, member);
        }
        Map<String, Object> poolJson = new LinkedHashMap<>();
        poolJson.put("pieces", context.pieceEntries());
        if (distinctFallback) {
            poolJson.put("fallback", VillageImporter.poolName(name, fallbackKey));
        }
        emittedPools.put(irisPoolName, poolJson);
    }

    private String fallbackKey(NativeStructureReader.Pool pool, String poolKey, String irisPoolName) {
        try {
            return pool.fallbackKey();
        } catch (Exception e) {
            recordRetryableFailure(e);
            losses.add(StructureLoss.warning(
                    StructureCapability.CONNECTORS,
                    "fallback_pool_not_imported",
                    "The fallback for source pool " + poolKey + " could not be resolved: " + VillageImporter.failureDetail(e))
                    .affecting("jigsaw-pools/" + irisPoolName + ".json"));
            return null;
        }
    }

    private List<NativeStructureReader.Entry> members(NativeStructureReader.Pool pool, String poolKey) {
        try {
            return pool.entries();
        } catch (Exception e) {
            recordRetryableFailure(e);
            fatalErrors.add("templates " + poolKey + ": " + e.getMessage());
            return List.of();
        }
    }

    private void captureMember(PoolContext pool, NativeStructureReader.Entry member) {
        NativeStructureReader.Element element;
        int weight;
        try {
            element = member.element();
            weight = Math.max(1, member.weight());
        } catch (Exception e) {
            recordRetryableFailure(e);
            losses.add(StructureLoss.warning(
                    StructureCapability.LIST_ELEMENTS,
                    "pool_entry_not_imported",
                    "A source entry in pool " + pool.poolKey() + " could not be read: " + VillageImporter.failureDetail(e))
                    .affecting(pool.resource()));
            return;
        }
        if (element == null) {
            return;
        }
        VillageImporter.PoolElementResolution resolution;
        try {
            resolution = VillageImporter.resolvePoolElement(element);
        } catch (Exception e) {
            recordRetryableFailure(e);
            losses.add(StructureLoss.warning(
                    StructureCapability.BLOCKS,
                    "template_location_not_imported",
                    "A source template location in pool " + pool.poolKey() + " could not be read: " + VillageImporter.failureDetail(e))
                    .affecting(pool.resource()));
            return;
        }
        if (resolution.omittedElements() > 0) {
            losses.add(VillageImporter.listElementFallbackLoss(resolution, pool.poolKey()).affecting(pool.resource()));
        }
        if (resolution.templateLocation() == null) {
            captureTemplatelessMember(pool, element, resolution.physicalElement(), weight);
            return;
        }
        captureTemplateMember(pool, element, resolution.templateLocation(), weight);
    }

    /** Empty elements stay as empty pool entries; any other element without a template is not supported. */
    private void captureTemplatelessMember(PoolContext pool, NativeStructureReader.Element element,
                                           NativeStructureReader.Element physicalElement, int weight) {
        String elementType = physicalElement == null ? element.typeName() : physicalElement.typeName();
        if (elementType.endsWith("EmptyPoolElement")) {
            pool.pieceEntries().add(VillageImporter.emptyPoolEntry(weight));
            emittedPoolMembers++;
            return;
        }
        losses.add(StructureLoss.warning(
                unsupportedCapability(elementType),
                "unsupported_pool_element",
                "Skipped unsupported " + elementType + " in source pool " + pool.poolKey() + ".")
                .affecting(pool.resource()));
    }

    private void captureTemplateMember(PoolContext pool, NativeStructureReader.Element element, String templateLocation,
                                       int weight) {
        if (!templates.isTemplateKey(templateLocation)) {
            fatalErrors.add("invalid piece key " + templateLocation + " in pool " + pool.poolKey());
            return;
        }
        String irisPieceName = VillageImporter.pieceName(name, templateLocation);
        VillageImporter.ImportedTemplate importedTemplate = importedTemplates.get(irisPieceName);
        if (importedTemplate == null) {
            importedTemplate = importTemplate(element, templateLocation, irisPieceName);
        }
        if (importedTemplate == null) {
            return;
        }
        emitMember(pool, templateLocation, irisPieceName, weight, importedTemplate);
    }

    /** Loads and captures a template the first time a pool names it, queueing the pools its connectors target. */
    private VillageImporter.ImportedTemplate importTemplate(NativeStructureReader.Element element, String templateLocation,
                                                           String irisPieceName) {
        StructureImporter.CapturedStructure captured = switch (templates.load(templateLocation)) {
            case TemplateLoad.Captured(StructureImporter.CapturedStructure structure) -> structure;
            case TemplateLoad.Unregistered() -> templateRejected(templateLocation + ": no loadable structure template was registered");
            case TemplateLoad.LoadFailed(Exception failure) -> templateFailed(templateLocation, "load", failure);
            case TemplateLoad.CaptureFailed(Exception failure) -> templateFailed(templateLocation, "capture", failure);
        };
        if (captured == null) {
            return null;
        }
        for (StructureLoss loss : captured.losses()) {
            losses.add(loss.affecting("objects/" + irisPieceName + ".iob"));
        }
        Connectors connectors = readConnectors(element, irisPieceName);
        retryableFailure |= connectors.retryableFailure();
        VillageImporter.ImportedTemplate importedTemplate = new VillageImporter.ImportedTemplate(
                captured.object(),
                captured.blocks(),
                captured.nonAirBlocks(),
                connectors.json(),
                captured.capabilities());
        importedTemplates.put(irisPieceName, importedTemplate);
        poolQueue.addAll(connectors.targetPoolKeys());
        losses.addAll(connectors.losses());
        return importedTemplate;
    }

    private StructureImporter.CapturedStructure templateRejected(String reason) {
        fatalErrors.add(reason);
        return null;
    }

    private StructureImporter.CapturedStructure templateFailed(String templateLocation, String stage, Exception failure) {
        recordRetryableFailure(failure);
        fatalErrors.add(templateLocation + ": failed to " + stage + " structure template: " + VillageImporter.failureDetail(failure));
        return null;
    }

    private void emitMember(PoolContext pool, String templateLocation, String irisPieceName, int weight,
                            VillageImporter.ImportedTemplate importedTemplate) {
        VillageImporter.PoolMemberNormalization normalization = VillageImporter.normalizePoolMember(
                pool.poolKey(),
                pool.irisPoolName(),
                pool.poolKey().equals(startPoolKey),
                pool.memberCount(),
                pool.fallbackKey(),
                templateLocation,
                irisPieceName,
                weight,
                importedTemplate.nonAirBlocks(),
                importedTemplate.connectors());
        losses.addAll(normalization.losses());
        if (!emittedPieces.containsKey(irisPieceName)) {
            emitPiece(irisPieceName, importedTemplate, normalization);
        }
        if (!normalization.poolEntry().isEmpty()) {
            pool.pieceEntries().add(normalization.poolEntry());
            emittedPoolMembers++;
        }
    }

    private void emitPiece(String irisPieceName, VillageImporter.ImportedTemplate importedTemplate,
                           VillageImporter.PoolMemberNormalization normalization) {
        pieceBlocks += importedTemplate.emittedBlocks(normalization);
        capabilities.addAll(importedTemplate.emittedCapabilities(normalization));
        if (normalization.disposition() != VillageImporter.PoolMemberDisposition.PHYSICAL) {
            return;
        }
        emittedObjects.put(irisPieceName, importedTemplate.object());
        emittedPieces.put(irisPieceName, VillageImporter.pieceJson(
                irisPieceName,
                importedTemplate.connectors(),
                importedTemplate.nonAirBlocks()));
    }

    private Connectors readConnectors(NativeStructureReader.Element element, String pieceName) {
        List<Map<String, Object>> connectors = new ArrayList<>();
        Set<String> targets = new HashSet<>();
        List<StructureLoss> connectorLosses = new ArrayList<>();
        boolean connectorFailure = false;
        String affectedResource = "jigsaw-pieces/" + pieceName + ".json";
        try {
            NativeStructureReader.ConnectorSet extracted = element.connectors(random::nextLong);
            if (extracted.status() == NativeStructureReader.ConnectorStatus.UNSUPPORTED) {
                connectorLosses.add(StructureLoss.warning(
                        StructureCapability.CONNECTORS,
                        "connector_extraction_unavailable",
                        "The source pool element does not expose jigsaw connector extraction on this server version.")
                        .affecting(affectedResource));
                return new Connectors(connectors, targets, connectorLosses, false);
            }
            if (extracted.status() == NativeStructureReader.ConnectorStatus.MISSING) {
                connectorLosses.add(StructureLoss.warning(
                        StructureCapability.CONNECTORS,
                        "connector_extraction_returned_null",
                        "The source pool element returned no connector collection.")
                        .affecting(affectedResource));
                return new Connectors(connectors, targets, connectorLosses, false);
            }
            for (NativeStructureReader.Connector jigsaw : extracted.connectors()) {
                String[] rawPoolKey = new String[1];
                try {
                    Map<String, Object> connector = connectorFrom(jigsaw, rawPoolKey);
                    connectors.add(connector);
                    if (rawPoolKey[0] != null && !rawPoolKey[0].isEmpty()) {
                        targets.add(rawPoolKey[0]);
                    }
                } catch (Exception e) {
                    VillageImporter.reportFailure(e);
                    connectorFailure = true;
                    connectorLosses.add(StructureLoss.warning(
                            StructureCapability.CONNECTORS,
                            "connector_not_imported",
                            "A source jigsaw connector could not be converted: " + VillageImporter.failureDetail(e))
                            .affecting(affectedResource));
                }
            }
        } catch (Exception e) {
            VillageImporter.reportFailure(e);
            connectorFailure = true;
            connectorLosses.add(StructureLoss.warning(
                    StructureCapability.CONNECTORS,
                    "connector_extraction_failed",
                    "Source jigsaw connectors could not be extracted: " + VillageImporter.failureDetail(e))
                    .affecting(affectedResource));
        }
        return new Connectors(connectors, targets, connectorLosses, connectorFailure);
    }

    private Map<String, Object> connectorFrom(NativeStructureReader.Connector jigsaw, String[] rawPoolKeyOut) throws Exception {
        NativeStructureReader.ConnectorData value = jigsaw.read();
        rawPoolKeyOut[0] = value.pool();
        return VillageImporter.connectorJson(value.x(), value.y(), value.z(), value.front(), value.top(), value.pool(), name,
                value.name(), value.target(), value.joint(), VillageImporter.readConnectorMetadata(value.metadata()));
    }

    private void recordRetryableFailure(Exception failure) {
        VillageImporter.reportFailure(failure);
        retryableFailure = true;
    }

    private static StructureCapability unsupportedCapability(String elementType) {
        if (elementType.endsWith("ListPoolElement")) {
            return StructureCapability.LIST_ELEMENTS;
        }
        if (elementType.endsWith("FeaturePoolElement")) {
            return StructureCapability.FEATURE_ELEMENTS;
        }
        return StructureCapability.BLOCKS;
    }

    private static byte[] serialize(IrisObject object) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        object.write(output);
        return output.toByteArray();
    }
}
