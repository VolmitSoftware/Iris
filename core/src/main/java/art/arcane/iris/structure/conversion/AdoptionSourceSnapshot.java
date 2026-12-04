package art.arcane.iris.structure.conversion;

import art.arcane.iris.pack.StructurePackageClosure;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import static art.arcane.iris.structure.conversion.AdoptionFailures.describe;

/** The hashed resources of a source graph's closure, as inspected. */
record AdoptionSourceSnapshot(Map<String, String> resourceHashes, long totalBytes, String closureHash) {
    static AdoptionSourceSnapshot collect(
            AdoptionPackFiles files,
            IrisStructureAdoptionLimits limits,
            String sourceStructure,
            AdoptionPlanDiagnostics diagnostics
    ) {
        StructurePackageClosure closure = StructurePackageClosure.collect(
                files.root().toFile(),
                List.of(sourceStructure),
                new StructurePackageClosure.Limits(limits.maxResources(), limits.maxJsonBytes()));
        reportClosureErrors(closure, sourceStructure, diagnostics);
        Map<String, String> hashes = new TreeMap<>();
        long totalBytes = 0L;
        if (!closure.structures().isEmpty()) {
            totalBytes = hashResources(files, limits, AdoptionResourceLayout.sourcePaths(closure), hashes, diagnostics);
        }
        return new AdoptionSourceSnapshot(hashes, totalBytes, AdoptionCanonicalHash.ofMap(hashes));
    }

    private static void reportClosureErrors(StructurePackageClosure closure, String sourceStructure,
                                            AdoptionPlanDiagnostics diagnostics) {
        for (String error : closure.errors()) {
            diagnostics.error(
                    error.contains("exceeds")
                            ? IrisStructureAdoptionDiagnostic.Code.SOURCE_RESOURCE_LIMIT
                            : IrisStructureAdoptionDiagnostic.Code.SOURCE_GRAPH_INVALID,
                    sourceStructure,
                    error,
                    "Repair the source graph before adoption.");
        }
    }

    /** Hashes each resource into the map until the byte limit is passed, and returns the bytes counted. */
    private static long hashResources(
            AdoptionPackFiles files,
            IrisStructureAdoptionLimits limits,
            Set<String> relativePaths,
            Map<String, String> hashes,
            AdoptionPlanDiagnostics diagnostics
    ) {
        long totalBytes = 0L;
        for (String relativePath : relativePaths) {
            try {
                AdoptionPackFiles.HashedResource resource = files.hash(relativePath);
                hashes.put(relativePath, resource.contentHash());
                totalBytes = Math.addExact(totalBytes, resource.size());
                if (totalBytes > limits.maxTotalBytes()) {
                    diagnostics.error(
                            IrisStructureAdoptionDiagnostic.Code.SOURCE_RESOURCE_LIMIT,
                            relativePath,
                            "Source closure exceeds " + limits.maxTotalBytes() + " bytes",
                            "Reduce the graph or raise a safe configured limit.");
                    break;
                }
            } catch (IOException | RuntimeException exception) {
                diagnostics.error(
                        IrisStructureAdoptionDiagnostic.Code.SOURCE_RESOURCE_UNSAFE,
                        relativePath,
                        describe(exception),
                        "Repair or replace this resource before adoption.");
            }
        }
        return totalBytes;
    }
}
