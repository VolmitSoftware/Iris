package art.arcane.iris.structure.conversion;

import art.arcane.iris.structure.authoring.StructureOwnershipManifest;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import static art.arcane.iris.structure.conversion.AdoptionFailures.describe;
import static art.arcane.iris.structure.conversion.AdoptionJsonFields.requiredArray;
import static art.arcane.iris.structure.conversion.AdoptionJsonFields.requiredReference;
import static art.arcane.iris.structure.conversion.AdoptionJsonFields.requiredString;
import static art.arcane.iris.structure.conversion.AdoptionResourceLayout.JSON_EXTENSION;
import static art.arcane.iris.structure.conversion.AdoptionResourceLayout.LOOT;
import static art.arcane.iris.structure.conversion.AdoptionResourceLayout.MANIFESTS;
import static art.arcane.iris.structure.conversion.AdoptionResourceLayout.OBJECTS;
import static art.arcane.iris.structure.conversion.AdoptionResourceLayout.OBJECT_EXTENSION;
import static art.arcane.iris.structure.conversion.AdoptionResourceLayout.PIECES;
import static art.arcane.iris.structure.conversion.AdoptionResourceLayout.POOLS;
import static art.arcane.iris.structure.conversion.AdoptionResourceLayout.STRUCTURES;

/**
 * Proves that nothing outside a source graph refers into it, so the graph can be claimed in place: other
 * structures, pools and pieces must not reference its resources, and no ownership manifest may claim them.
 * The scan also snapshots what it read, so applying the plan can detect any change since.
 */
final class AdoptionExclusivityScan {
    private static final List<String> SNAPSHOT_DIRECTORIES = List.of(STRUCTURES, POOLS, PIECES, MANIFESTS);

    private final AdoptionPackFiles files;
    private final IrisStructureAdoptionLimits limits;
    private final String sourceStructure;
    private final Map<String, String> sourceHashes;
    private final TreeMap<String, String> globalHashes = new TreeMap<>();
    private final TreeMap<String, List<String>> directoryEntries = new TreeMap<>();
    private final List<ExclusivityIssue> issues = new ArrayList<>();

    private AdoptionExclusivityScan(
            AdoptionPackFiles files,
            IrisStructureAdoptionLimits limits,
            String sourceStructure,
            Map<String, String> sourceHashes
    ) {
        this.files = files;
        this.limits = limits;
        this.sourceStructure = sourceStructure;
        this.sourceHashes = sourceHashes;
    }

    static ExclusivitySnapshot scan(
            AdoptionPackFiles files,
            IrisStructureAdoptionLimits limits,
            String sourceStructure,
            Map<String, String> sourceHashes
    ) {
        return new AdoptionExclusivityScan(files, limits, sourceStructure, sourceHashes).run();
    }

    /** A failure part way keeps what was snapshotted so far and leaves exclusivity unproven. */
    private ExclusivitySnapshot run() {
        try {
            snapshotDirectories();
            scanOtherStructures();
            scanOtherPools();
            scanOtherPieces();
            scanOwnershipManifests();
        } catch (IOException | RuntimeException exception) {
            issues.add(new ExclusivityIssue(
                    IrisStructureAdoptionDiagnostic.Code.EXCLUSIVITY_UNPROVEN,
                    "",
                    describe(exception)));
        }
        return new ExclusivitySnapshot(globalHashes, directoryEntries, issues);
    }

    private void snapshotDirectories() throws IOException {
        long inspectedBytes = 0L;
        int inspectedResources = 0;
        for (String directory : SNAPSHOT_DIRECTORIES) {
            List<String> entries = files.snapshotDirectory(directory);
            inspectedResources = Math.addExact(inspectedResources, entries.size());
            if (inspectedResources > limits.maxResources()) {
                throw new IOException("Exclusivity snapshot exceeds "
                        + limits.maxResources() + " resources");
            }
            directoryEntries.put(directory, entries);
            for (String relativePath : entries) {
                AdoptionPackFiles.HashedResource resource = files.hash(relativePath, limits.maxJsonBytes());
                globalHashes.put(relativePath, resource.contentHash());
                inspectedBytes = Math.addExact(inspectedBytes, resource.size());
                if (inspectedBytes > limits.maxTotalBytes()) {
                    throw new IOException("Exclusivity snapshot exceeds "
                            + limits.maxTotalBytes() + " bytes");
                }
            }
        }
    }

    private void scanOtherStructures() throws IOException {
        List<String> structurePaths = directoryEntries.getOrDefault(STRUCTURES, List.of());
        if (structurePaths.size() > limits.maxStructuresScanned()) {
            issues.add(new ExclusivityIssue(
                    IrisStructureAdoptionDiagnostic.Code.EXCLUSIVITY_UNPROVEN,
                    STRUCTURES,
                    "Structure scan exceeds " + limits.maxStructuresScanned() + " roots"));
            return;
        }
        for (String structurePath : structurePaths) {
            if (!structurePath.endsWith(JSON_EXTENSION)) {
                continue;
            }
            String structureKey = AdoptionResourceLayout.internalKey(structurePath, STRUCTURES, JSON_EXTENSION);
            if (!structureKey.equals(sourceStructure)) {
                scanOtherStructure(structurePath, structureKey);
            }
        }
    }

    private void scanOtherStructure(String structurePath, String structureKey) throws IOException {
        JsonObject structure = files.readJsonObject(structurePath);
        if (structure.has("startPool")) {
            String startPool = requiredReference(structure, "startPool", structurePath);
            String referencedPath = AdoptionResourceLayout.path(POOLS, startPool, JSON_EXTENSION);
            if (sourceHashes.containsKey(referencedPath)) {
                issues.add(new ExclusivityIssue(
                        IrisStructureAdoptionDiagnostic.Code.SHARED_DEPENDENCY,
                        referencedPath,
                        "Structure '" + structureKey + "' directly references the source graph"));
            }
        }
        if (!structure.has("loot")) {
            return;
        }
        for (JsonElement lootEntry : requiredArray(structure, "loot", structurePath)) {
            reportSharedReference(LOOT, requiredString(lootEntry, "loot", structurePath), JSON_EXTENSION,
                    structurePath);
        }
    }

    private void scanOtherPools() throws IOException {
        for (String poolPath : directoryEntries.getOrDefault(POOLS, List.of())) {
            if (!poolPath.endsWith(JSON_EXTENSION) || sourceHashes.containsKey(poolPath)) {
                continue;
            }
            JsonObject pool = files.readJsonObject(poolPath);
            if (pool.has("fallback")) {
                String fallback = requiredReference(pool, "fallback", poolPath);
                if (!fallback.isBlank()) {
                    reportSharedReference(POOLS, fallback, JSON_EXTENSION, poolPath);
                }
            }
            for (JsonElement entry : requiredArray(pool, "pieces", poolPath)) {
                if (!entry.isJsonObject() || !entry.getAsJsonObject().has("piece")) {
                    continue;
                }
                String piece = requiredReference(entry.getAsJsonObject(), "piece", poolPath);
                reportSharedReference(PIECES, piece, JSON_EXTENSION, poolPath);
            }
        }
    }

    private void scanOtherPieces() throws IOException {
        for (String piecePath : directoryEntries.getOrDefault(PIECES, List.of())) {
            if (!piecePath.endsWith(JSON_EXTENSION) || sourceHashes.containsKey(piecePath)) {
                continue;
            }
            JsonObject piece = files.readJsonObject(piecePath);
            String object = requiredReference(piece, "object", piecePath);
            reportSharedReference(OBJECTS, object, OBJECT_EXTENSION, piecePath);
            if (!piece.has("connectors")) {
                continue;
            }
            for (JsonElement connector : requiredArray(piece, "connectors", piecePath)) {
                if (!connector.isJsonObject()) {
                    throw new IOException("Jigsaw piece has a non-object connector: " + piecePath);
                }
                String pool = requiredReference(connector.getAsJsonObject(), "pool", piecePath);
                reportSharedReference(POOLS, pool, JSON_EXTENSION, piecePath);
            }
        }
    }

    private void scanOwnershipManifests() {
        for (String manifestPath : directoryEntries.getOrDefault(MANIFESTS, List.of())) {
            StructureOwnershipManifest manifest;
            try {
                manifest = StructureOwnershipManifest.fromJson(files.read(manifestPath, limits.maxJsonBytes()));
            } catch (IOException | RuntimeException exception) {
                issues.add(new ExclusivityIssue(
                        IrisStructureAdoptionDiagnostic.Code.EXCLUSIVITY_UNPROVEN,
                        manifestPath,
                        "An ownership manifest is invalid: " + describe(exception)));
                continue;
            }
            Set<String> overlap = new TreeSet<>(manifest.resourceHashes().keySet());
            overlap.retainAll(sourceHashes.keySet());
            if (!overlap.isEmpty()) {
                issues.add(new ExclusivityIssue(
                        IrisStructureAdoptionDiagnostic.Code.SHARED_DEPENDENCY,
                        overlap.iterator().next(),
                        "Owned structure '" + manifest.structure() + "' already claims "
                                + overlap.size() + " source resources"));
            }
        }
    }

    private void reportSharedReference(String folder, String key, String extension, String owner) {
        String referencedPath = AdoptionResourceLayout.path(folder, key, extension);
        if (sourceHashes.containsKey(referencedPath)) {
            issues.add(new ExclusivityIssue(
                    IrisStructureAdoptionDiagnostic.Code.SHARED_DEPENDENCY,
                    referencedPath,
                    owner + " references a source graph resource"));
        }
    }

    record ExclusivityIssue(
            IrisStructureAdoptionDiagnostic.Code code,
            String resource,
            String detail
    ) {
    }

    record ExclusivitySnapshot(
            Map<String, String> fileHashes,
            Map<String, List<String>> directoryEntries,
            List<ExclusivityIssue> issues
    ) {
        ExclusivitySnapshot {
            fileHashes = Collections.unmodifiableMap(new TreeMap<>(fileHashes));
            directoryEntries = Collections.unmodifiableMap(new TreeMap<>(directoryEntries));
            issues = List.copyOf(issues);
        }

        static ExclusivitySnapshot empty() {
            return new ExclusivitySnapshot(Map.of(), Map.of(), List.of());
        }
    }
}
