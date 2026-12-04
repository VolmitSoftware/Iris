package art.arcane.iris.structure.conversion;

import art.arcane.iris.structure.authoring.StructureKey;
import art.arcane.iris.structure.authoring.StructureOwnershipManifest;
import art.arcane.iris.structure.authoring.StructureTransactionReadSet;
import art.arcane.iris.structure.conversion.AdoptionExclusivityScan.ExclusivityIssue;
import art.arcane.iris.structure.conversion.AdoptionExclusivityScan.ExclusivitySnapshot;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static art.arcane.iris.structure.conversion.AdoptionFailures.describe;

/**
 * Turns an adoption request into a plan: it hashes the source closure, checks ownership, decides between
 * claiming the graph in place and cloning it, picks the target, and records everything applying the plan must
 * find unchanged.
 */
final class AdoptionInspector {
    private static final String UNAVAILABLE_TARGET_SUFFIX = "-studio-unavailable";

    private final AdoptionPackFiles files;
    private final IrisStructureAdoptionLimits limits;
    private final AdoptionSourceOwnership sourceOwnership;
    private final AdoptionCloneTargets cloneTargets;

    AdoptionInspector(AdoptionPackFiles files, IrisStructureAdoptionLimits limits) {
        this.files = files;
        this.limits = limits;
        this.sourceOwnership = new AdoptionSourceOwnership(files, limits);
        this.cloneTargets = new AdoptionCloneTargets(files);
    }

    IrisStructureAdoptionPlan inspect(
            AdoptionPlanStamp stamp,
            IrisStructureAdoptionRequest request,
            AdoptionPlanDiagnostics diagnostics
    ) {
        StructureKey sourceKey = request.sourceOwnershipKey();
        StructureKey initialTarget = request.requestedTarget().orElse(sourceKey);
        requireOwnedNamespace(initialTarget, diagnostics);
        AdoptionSourceSnapshot source = AdoptionSourceSnapshot.collect(
                files, limits, request.sourceStructure(), diagnostics);
        Map<String, String> sourceHashes = source.resourceHashes();
        Map<String, String> ownershipReadHashes = sourceOwnership.verify(request, sourceHashes, diagnostics);
        boolean clone = strategyRequiresClone(request, sourceKey, initialTarget, diagnostics);
        ExclusivitySnapshot exclusivity = ExclusivitySnapshot.empty();
        if (!clone && !diagnostics.blocked()) {
            exclusivity = AdoptionExclusivityScan.scan(files, limits, request.sourceStructure(), sourceHashes);
            clone = reportExclusivityIssues(request, exclusivity, diagnostics);
        }
        StructureKey target = clone
                ? cloneTarget(request, sourceKey, initialTarget, sourceHashes.keySet(), diagnostics)
                : initialTarget;
        Map<String, String> mappings = clone
                ? AdoptionResourceLayout.cloneMappings(request.sourceStructure(), target.path(), sourceHashes.keySet())
                : AdoptionResourceLayout.identityMappings(sourceHashes.keySet());
        StructureTransactionReadSet.Builder readSet = StructureTransactionReadSet.builder()
                .files(sourceHashes)
                .files(ownershipReadHashes);
        if (clone) {
            recordCloneReads(readSet, target, mappings, sourceHashes.keySet(), ownershipReadHashes.keySet(), diagnostics);
        } else {
            recordInPlaceReads(readSet, sourceKey, target, exclusivity, diagnostics);
        }
        return new AdoptionPlanDraft(
                stamp,
                request,
                target,
                disposition(diagnostics, clone),
                diagnostics.values(),
                sourceHashes,
                mappings,
                readSet.build(),
                source.totalBytes(),
                source.closureHash()
        ).seal();
    }

    private static void requireOwnedNamespace(StructureKey target, AdoptionPlanDiagnostics diagnostics) {
        if (!target.namespace().equals(AdoptionResourceLayout.OWNED_NAMESPACE)) {
            diagnostics.error(
                    IrisStructureAdoptionDiagnostic.Code.TARGET_NAMESPACE_UNSUPPORTED,
                    target.value(),
                    "Iris graph ownership targets must use the iris namespace",
                    "Choose an iris:<path> target.");
        }
    }

    /** Whether the strategy, the requested target or a managed source already rules out claiming in place. */
    private static boolean strategyRequiresClone(
            IrisStructureAdoptionRequest request,
            StructureKey sourceKey,
            StructureKey initialTarget,
            AdoptionPlanDiagnostics diagnostics
    ) {
        boolean differentTarget = request.requestedTarget().filter(target -> !target.equals(sourceKey)).isPresent();
        boolean inPlace = request.strategy() == IrisStructureAdoptionStrategy.IN_PLACE;
        if (inPlace && differentTarget) {
            diagnostics.error(
                    IrisStructureAdoptionDiagnostic.Code.TARGET_REQUIRED_FOR_CLONE,
                    initialTarget.value(),
                    "In-place adoption cannot change the structure key",
                    "Use clone strategy for a different target.");
        }
        boolean clone = request.strategy() == IrisStructureAdoptionStrategy.CLONE || !inPlace && differentTarget;
        if (request.inputKind() != IrisStructureAdoptionInputKind.MANAGED_DATAPACK) {
            return clone;
        }
        if (inPlace) {
            diagnostics.error(
                    IrisStructureAdoptionDiagnostic.Code.MANAGED_INPUT_REQUIRES_CLONE,
                    request.sourceStructure(),
                    "Managed datapack graphs cannot be adopted in place",
                    "Inspect a clone target so managed cleanup remains isolated.");
            return clone;
        }
        diagnostics.warning(
                IrisStructureAdoptionDiagnostic.Code.MANAGED_INPUT_REQUIRES_CLONE,
                request.sourceStructure(),
                "Managed datapack ownership requires a private clone",
                "The source will remain managed and unchanged.");
        return true;
    }

    /** Blocks an in-place request on shared resources; any other strategy falls back to a clone instead. */
    private static boolean reportExclusivityIssues(
            IrisStructureAdoptionRequest request,
            ExclusivitySnapshot exclusivity,
            AdoptionPlanDiagnostics diagnostics
    ) {
        boolean clone = false;
        for (ExclusivityIssue issue : exclusivity.issues()) {
            if (request.strategy() == IrisStructureAdoptionStrategy.IN_PLACE) {
                diagnostics.error(issue.code(), issue.resource(), issue.detail(),
                        "Choose clone adoption instead.");
            } else {
                diagnostics.warning(issue.code(), issue.resource(), issue.detail(),
                        "A private clone will avoid overlapping ownership.");
                clone = true;
            }
        }
        return clone;
    }

    private StructureKey cloneTarget(
            IrisStructureAdoptionRequest request,
            StructureKey sourceKey,
            StructureKey initialTarget,
            Set<String> sourcePaths,
            AdoptionPlanDiagnostics diagnostics
    ) {
        StructureKey target = request.requestedTarget().isPresent()
                ? initialTarget
                : automaticCloneTarget(request.sourceStructure(), sourcePaths, diagnostics);
        if (target.equals(sourceKey)) {
            diagnostics.error(
                    IrisStructureAdoptionDiagnostic.Code.TARGET_REQUIRED_FOR_CLONE,
                    target.value(),
                    "Clone adoption cannot write over the source graph",
                    "Choose a different iris:<path> target.");
        }
        return target;
    }

    private StructureKey automaticCloneTarget(
            String sourceStructure,
            Set<String> sourcePaths,
            AdoptionPlanDiagnostics diagnostics
    ) {
        try {
            return cloneTargets.firstAvailable(sourceStructure, sourcePaths);
        } catch (IllegalArgumentException | IllegalStateException exception) {
            diagnostics.error(
                    IrisStructureAdoptionDiagnostic.Code.TARGET_RESOURCE_UNSAFE,
                    sourceStructure,
                    describe(exception),
                    "Choose an explicit safe target after repairing the pack path.");
            return new StructureKey(AdoptionResourceLayout.OWNED_NAMESPACE, sourceStructure + UNAVAILABLE_TARGET_SUFFIX);
        }
    }

    /** A clone reads its source and must find every target path still absent when it is applied. */
    private void recordCloneReads(
            StructureTransactionReadSet.Builder readSet,
            StructureKey target,
            Map<String, String> mappings,
            Set<String> sourcePaths,
            Set<String> ownershipReadPaths,
            AdoptionPlanDiagnostics diagnostics
    ) {
        TreeSet<String> targetPaths = new TreeSet<>(mappings.values());
        targetPaths.add(StructureOwnershipManifest.relativePath(target));
        TreeSet<String> absentTargetPaths = new TreeSet<>(targetPaths);
        absentTargetPaths.removeAll(sourcePaths);
        absentTargetPaths.removeAll(ownershipReadPaths);
        readSet.absent(absentTargetPaths);
        cloneTargets.reportUnavailablePaths(targetPaths, diagnostics);
        if (!diagnostics.blocked()) {
            diagnostics.info(
                    IrisStructureAdoptionDiagnostic.Code.CLONE_SELECTED,
                    target.value(),
                    "The graph will be copied into project-private resource paths",
                    "Apply the inspected plan ID to commit it.");
        }
    }

    /** An in-place claim must find the source unowned and the scanned pack unchanged when it is applied. */
    private static void recordInPlaceReads(
            StructureTransactionReadSet.Builder readSet,
            StructureKey sourceKey,
            StructureKey target,
            ExclusivitySnapshot exclusivity,
            AdoptionPlanDiagnostics diagnostics
    ) {
        readSet.absent(StructureOwnershipManifest.relativePath(sourceKey));
        readSet.files(exclusivity.fileHashes());
        for (Map.Entry<String, List<String>> directory : exclusivity.directoryEntries().entrySet()) {
            readSet.directory(directory.getKey(), directory.getValue());
        }
        if (!diagnostics.blocked()) {
            diagnostics.info(
                    IrisStructureAdoptionDiagnostic.Code.IN_PLACE_AVAILABLE,
                    target.value(),
                    "The exclusive source graph can be claimed without rewriting resource bytes",
                    "Apply the inspected plan ID to install ownership.");
        }
    }

    private static IrisStructureAdoptionDisposition disposition(AdoptionPlanDiagnostics diagnostics, boolean clone) {
        if (diagnostics.blocked()) {
            return IrisStructureAdoptionDisposition.BLOCKED;
        }
        return clone ? IrisStructureAdoptionDisposition.CLONE_REQUIRED : IrisStructureAdoptionDisposition.IN_PLACE;
    }
}
