package art.arcane.iris.structure.conversion;

import art.arcane.iris.structure.authoring.StructureBackend;
import art.arcane.iris.structure.authoring.StructureCapability;
import art.arcane.iris.structure.authoring.StructureHash;
import art.arcane.iris.structure.authoring.StructureOwnershipManifest;
import art.arcane.iris.structure.authoring.StructureResourceBundle;
import art.arcane.iris.structure.authoring.StructureSource;
import art.arcane.iris.structure.authoring.StructureTransactionWriter;
import art.arcane.iris.structure.authoring.StructureWriteOptions;
import art.arcane.iris.structure.authoring.StructureWriteResult;

import java.io.IOException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;

import static art.arcane.iris.structure.conversion.AdoptionFailures.describe;

/**
 * Commits an inspected plan through the structure transaction writer: an in-place plan installs an ownership
 * manifest over the unchanged resources, a clone writes rewritten private copies. Either way the receipt
 * records provenance and how to roll the adoption back.
 */
final class AdoptionApplier {
    private static final String ADOPTION_VERSION = "iris-adoption-1";

    private final AdoptionPackFiles files;
    private final StructureTransactionWriter writer;
    private final Clock clock;

    AdoptionApplier(AdoptionPackFiles files, StructureTransactionWriter writer, Clock clock) {
        this.files = files;
        this.writer = writer;
        this.clock = clock;
    }

    IrisStructureAdoptionResult apply(IrisStructureAdoptionPlan plan) {
        try {
            return plan.disposition() == IrisStructureAdoptionDisposition.IN_PLACE
                    ? applyInPlace(plan)
                    : applyClone(plan);
        } catch (AdoptionStalePlanException exception) {
            return AdoptionFailures.result(
                    IrisStructureAdoptionResult.Status.STALE,
                    plan.planId(),
                    IrisStructureAdoptionDiagnostic.Code.PLAN_STALE,
                    exception.resource(),
                    exception.getMessage(),
                    AdoptionFailures.RUN_INSPECT_AGAIN,
                    Optional.empty());
        } catch (IOException | RuntimeException exception) {
            return AdoptionFailures.result(
                    IrisStructureAdoptionResult.Status.FAILED,
                    plan.planId(),
                    IrisStructureAdoptionDiagnostic.Code.TRANSACTION_FAILED,
                    "",
                    describe(exception),
                    AdoptionFailures.NO_RECEIPT_COMMITTED,
                    Optional.empty());
        }
    }

    private IrisStructureAdoptionResult applyInPlace(IrisStructureAdoptionPlan plan) {
        IrisStructureAdoptionReceipt receipt = receipt(
                plan,
                StructureOwnershipManifest.Origin.ADOPTED_EXISTING,
                plan.sourceResourceHashes(),
                StructureOwnershipManifest.RollbackDisposition.NONE);
        StructureOwnershipManifest manifest = new StructureOwnershipManifest(
                StructureOwnershipManifest.CURRENT_SCHEMA_VERSION,
                plan.targetStructure(),
                source(plan),
                StructureBackend.IRIS_ASSEMBLY,
                defaultCapabilities(),
                List.of(),
                plan.sourceResourceHashes(),
                receipt.provenance());
        StructureWriteResult writeResult = writer.claimExisting(manifest, plan.readSet());
        return completeApply(plan, receipt, writeResult);
    }

    private IrisStructureAdoptionResult applyClone(IrisStructureAdoptionPlan plan) throws IOException {
        StructureResourceBundle bundle = cloneBundle(plan);
        Map<String, String> targetHashes = new TreeMap<>();
        for (StructureResourceBundle.Resource resource : bundle.resources().values()) {
            targetHashes.put(resource.relativePath(), resource.contentHash());
        }
        IrisStructureAdoptionReceipt receipt = receipt(
                plan,
                plan.request().inputKind() == IrisStructureAdoptionInputKind.MANAGED_DATAPACK
                        ? StructureOwnershipManifest.Origin.ADOPTED_MANAGED_CLONE
                        : StructureOwnershipManifest.Origin.ADOPTED_CLONE,
                targetHashes,
                StructureOwnershipManifest.RollbackDisposition.DELETE_CREATED_IF_UNCHANGED);
        StructureWriteResult writeResult = writer.writeVerified(
                bundle,
                StructureWriteOptions.addOnly(),
                plan.readSet(),
                receipt.provenance());
        return completeApply(plan, receipt, writeResult);
    }

    /** Copies each source resource as inspected, with its references rewritten to the clone's paths. */
    private StructureResourceBundle cloneBundle(IrisStructureAdoptionPlan plan) throws IOException {
        StructureResourceBundle.Builder bundle = StructureResourceBundle.builder(plan.targetStructure())
                .source(source(plan))
                .backend(StructureBackend.IRIS_ASSEMBLY)
                .capabilities(defaultCapabilities());
        AdoptionResourceRewriter rewriter = new AdoptionResourceRewriter(plan.sourceToTargetPaths());
        for (Map.Entry<String, String> mapping : plan.sourceToTargetPaths().entrySet()) {
            String sourcePath = mapping.getKey();
            byte[] content = files.read(sourcePath);
            String observedHash = StructureHash.sha256(content);
            String expectedHash = plan.sourceResourceHashes().get(sourcePath);
            if (!observedHash.equals(expectedHash)) {
                throw new AdoptionStalePlanException(sourcePath, "Source resource changed after inspection");
            }
            bundle.resource(mapping.getValue(), rewriter.rewrite(sourcePath, content));
        }
        return bundle.build();
    }

    private IrisStructureAdoptionResult completeApply(
            IrisStructureAdoptionPlan plan,
            IrisStructureAdoptionReceipt receipt,
            StructureWriteResult writeResult
    ) {
        if (writeResult.committed()) {
            return applied(plan, receipt, writeResult);
        }
        boolean stale = isStale(writeResult);
        return AdoptionFailures.result(
                stale ? IrisStructureAdoptionResult.Status.STALE : IrisStructureAdoptionResult.Status.FAILED,
                plan.planId(),
                stale
                        ? IrisStructureAdoptionDiagnostic.Code.PLAN_STALE
                        : IrisStructureAdoptionDiagnostic.Code.TRANSACTION_FAILED,
                writeResult.conflicts().isEmpty() ? writeResult.manifestPath()
                        : writeResult.conflicts().getFirst().relativePath(),
                failureDetail(writeResult),
                stale ? AdoptionFailures.RUN_INSPECT_AGAIN : AdoptionFailures.NO_RECEIPT_COMMITTED,
                Optional.of(writeResult));
    }

    private static IrisStructureAdoptionResult applied(
            IrisStructureAdoptionPlan plan,
            IrisStructureAdoptionReceipt receipt,
            StructureWriteResult writeResult
    ) {
        List<IrisStructureAdoptionDiagnostic> diagnostics = new ArrayList<>();
        diagnostics.add(new IrisStructureAdoptionDiagnostic(
                IrisStructureAdoptionDiagnostic.Severity.INFO,
                IrisStructureAdoptionDiagnostic.Code.APPLIED,
                plan.targetStructure().value(),
                "Ownership and adoption provenance were committed",
                "The graph is ready for owned authoring."));
        if (writeResult.status() == StructureWriteResult.Status.COMMITTED_CLEANUP_REQUIRED) {
            diagnostics.add(new IrisStructureAdoptionDiagnostic(
                    IrisStructureAdoptionDiagnostic.Severity.WARNING,
                    IrisStructureAdoptionDiagnostic.Code.TRANSACTION_FAILED,
                    writeResult.manifestPath(),
                    "The transaction committed but recovery cleanup remains",
                    "Run structure transaction recovery before another mutation."));
        }
        return new IrisStructureAdoptionResult(
                IrisStructureAdoptionResult.Status.APPLIED,
                plan.planId(),
                diagnostics,
                Optional.of(receipt),
                Optional.of(writeResult));
    }

    private static boolean isStale(StructureWriteResult writeResult) {
        return writeResult.conflicts().stream().anyMatch(conflict ->
                conflict.reason() == StructureWriteResult.ConflictReason.STALE_READ_SET
                        || conflict.reason() == StructureWriteResult.ConflictReason.RESOURCE_EXISTS
                        || conflict.reason() == StructureWriteResult.ConflictReason.MANIFEST_EXISTS);
    }

    private static String failureDetail(StructureWriteResult writeResult) {
        if (!writeResult.conflicts().isEmpty()) {
            StructureWriteResult.Conflict conflict = writeResult.conflicts().getFirst();
            return conflict.detail().isBlank()
                    ? "Transaction conflict at " + conflict.relativePath() + ": " + conflict.reason()
                    : conflict.detail();
        }
        return writeResult.failure().map(AdoptionFailures::describe)
                .orElse("Structure transaction did not commit");
    }

    private IrisStructureAdoptionReceipt receipt(
            IrisStructureAdoptionPlan plan,
            StructureOwnershipManifest.Origin origin,
            Map<String, String> targetHashes,
            StructureOwnershipManifest.RollbackDisposition rollbackDisposition
    ) {
        return new IrisStructureAdoptionReceipt(
                UUID.randomUUID(),
                plan.planId(),
                origin,
                clock.instant(),
                plan.request().sourceOwnershipKey(),
                plan.targetStructure(),
                plan.sourceClosureHash(),
                plan.planHash(),
                plan.sourceResourceHashes(),
                targetHashes,
                plan.sourceToTargetPaths(),
                rollbackDisposition);
    }

    private static StructureSource source(IrisStructureAdoptionPlan plan) {
        return new StructureSource(
                StructureSource.Kind.IRIS,
                plan.request().sourceOwnershipKey(),
                ADOPTION_VERSION,
                plan.sourceClosureHash());
    }

    private static List<StructureCapability> defaultCapabilities() {
        return List.copyOf(EnumSet.of(
                StructureCapability.BLOCKS,
                StructureCapability.CONNECTORS,
                StructureCapability.IRIS_PLACEMENT));
    }
}
