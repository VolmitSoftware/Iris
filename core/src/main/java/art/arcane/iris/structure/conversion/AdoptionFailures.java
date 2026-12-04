package art.arcane.iris.structure.conversion;

import art.arcane.iris.structure.authoring.StructureWriteResult;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Results for adoption attempts that ended without a receipt, and readable text for their causes. */
final class AdoptionFailures {
    static final String RUN_INSPECT_AGAIN = "Run inspect again.";
    static final String NO_RECEIPT_COMMITTED = "No adoption receipt was committed.";

    private AdoptionFailures() {
    }

    static IrisStructureAdoptionResult result(
            IrisStructureAdoptionResult.Status status,
            UUID planId,
            IrisStructureAdoptionDiagnostic.Code code,
            String resource,
            String detail,
            String recommendation,
            Optional<StructureWriteResult> writeResult
    ) {
        IrisStructureAdoptionDiagnostic diagnostic = new IrisStructureAdoptionDiagnostic(
                IrisStructureAdoptionDiagnostic.Severity.ERROR, code, resource, detail, recommendation);
        return new IrisStructureAdoptionResult(status, planId, List.of(diagnostic), Optional.empty(), writeResult);
    }

    static String describe(Throwable throwable) {
        String message = throwable.getMessage();
        return message == null || message.isBlank() ? throwable.getClass().getSimpleName() : message;
    }
}
