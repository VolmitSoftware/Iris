package art.arcane.iris.diagnostics;

import java.io.File;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** Capture platform state on the server thread before collecting file and JVM data asynchronously. */
public record DiagnosticsReport(File levelRoot, Set<String> pendingPacks, int plannedWorkers) {
    public List<DiagnosticSection> sections(boolean shared) {
        return List.of(BuildFacts.current(result -> pendingPacks.contains(result.getPackName()), shared),
                SystemFacts.current(levelRoot, plannedWorkers));
    }

    public String plainText() {
        return sections(true).stream().map(DiagnosticSection::plainText).collect(Collectors.joining("\n"));
    }
}
