package art.arcane.iris.structure.conversion;

import java.util.ArrayList;
import java.util.List;

/** The diagnostics of one inspection, capped in number; any error blocks the plan even past the cap. */
final class AdoptionPlanDiagnostics {
    private final int maximum;
    private final List<IrisStructureAdoptionDiagnostic> values = new ArrayList<>();
    private boolean blocked;

    AdoptionPlanDiagnostics(int maximum) {
        this.maximum = maximum;
    }

    void error(IrisStructureAdoptionDiagnostic.Code code, String resource, String detail, String recommendation) {
        add(IrisStructureAdoptionDiagnostic.Severity.ERROR, code, resource, detail, recommendation);
    }

    void warning(IrisStructureAdoptionDiagnostic.Code code, String resource, String detail, String recommendation) {
        add(IrisStructureAdoptionDiagnostic.Severity.WARNING, code, resource, detail, recommendation);
    }

    void info(IrisStructureAdoptionDiagnostic.Code code, String resource, String detail, String recommendation) {
        add(IrisStructureAdoptionDiagnostic.Severity.INFO, code, resource, detail, recommendation);
    }

    boolean blocked() {
        return blocked;
    }

    List<IrisStructureAdoptionDiagnostic> values() {
        return List.copyOf(values);
    }

    private void add(
            IrisStructureAdoptionDiagnostic.Severity severity,
            IrisStructureAdoptionDiagnostic.Code code,
            String resource,
            String detail,
            String recommendation
    ) {
        if (severity == IrisStructureAdoptionDiagnostic.Severity.ERROR) {
            blocked = true;
        }
        if (values.size() < maximum) {
            values.add(new IrisStructureAdoptionDiagnostic(severity, code, resource, detail, recommendation));
        }
    }
}
