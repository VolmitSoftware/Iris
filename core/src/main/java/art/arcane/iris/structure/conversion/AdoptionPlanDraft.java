package art.arcane.iris.structure.conversion;

import art.arcane.iris.structure.authoring.StructureKey;
import art.arcane.iris.structure.authoring.StructureTransactionReadSet;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** Everything an inspection decided, before it is sealed into a plan under a hash of that content. */
record AdoptionPlanDraft(
        AdoptionPlanStamp stamp,
        IrisStructureAdoptionRequest request,
        StructureKey target,
        IrisStructureAdoptionDisposition disposition,
        List<IrisStructureAdoptionDiagnostic> diagnostics,
        Map<String, String> sourceHashes,
        Map<String, String> mappings,
        StructureTransactionReadSet readSet,
        long sourceBytes,
        String closureHash
) {
    IrisStructureAdoptionPlan seal() {
        return new IrisStructureAdoptionPlan(
                stamp.planId(),
                stamp.createdAt(),
                stamp.expiresAt(),
                request,
                target,
                disposition,
                diagnostics,
                sourceHashes,
                mappings,
                readSet,
                sourceBytes,
                closureHash,
                planHash());
    }

    /** Diagnostics are hashed in sorted order, so the order they were found in does not change the hash. */
    String planHash() {
        StringBuilder canonical = new StringBuilder();
        canonical.append(stamp.planId()).append('\n')
                .append(stamp.createdAt()).append('\n')
                .append(stamp.expiresAt()).append('\n')
                .append(request.sourceStructure()).append('\n')
                .append(request.strategy()).append('\n')
                .append(request.inputKind()).append('\n')
                .append(target.value()).append('\n')
                .append(disposition).append('\n')
                .append(closureHash).append('\n');
        AdoptionCanonicalHash.appendMap(canonical, sourceHashes);
        AdoptionCanonicalHash.appendMap(canonical, mappings);
        AdoptionCanonicalHash.appendMap(canonical, readSet.fileHashes());
        for (String absentPath : readSet.absentPaths()) {
            canonical.append("absent=").append(absentPath).append('\n');
        }
        for (Map.Entry<String, List<String>> directory : readSet.directoryEntries().entrySet()) {
            canonical.append("directory=").append(directory.getKey()).append('\n');
            for (String entry : directory.getValue()) {
                canonical.append("entry=").append(entry).append('\n');
            }
        }
        List<IrisStructureAdoptionDiagnostic> orderedDiagnostics = new ArrayList<>(diagnostics);
        Collections.sort(orderedDiagnostics);
        for (IrisStructureAdoptionDiagnostic diagnostic : orderedDiagnostics) {
            canonical.append(diagnostic.summary()).append('\n');
        }
        return AdoptionCanonicalHash.of(canonical);
    }
}
