package art.arcane.iris.diagnostics;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.world.IrisWorldStorage;
import art.arcane.iris.world.RuntimeSchedulerModeResolver;
import art.arcane.iris.pack.PackValidationResult;

import java.util.List;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/** The build and system blocks, gathered fresh for each reader: the startup print, the command and the debug dump. */
public final class DiagnosticsReport {
    private DiagnosticsReport() {
    }

    public static List<DiagnosticSection> sections(Predicate<PackValidationResult> awaitingExternalContent) {
        return List.of(BuildFacts.current(awaitingExternalContent), SystemFacts.current(IrisWorldStorage::levelRoot,
                () -> RuntimeSchedulerModeResolver.resolve(IrisSettings.get().getPregen())));
    }

    public static String plainText(Predicate<PackValidationResult> awaitingExternalContent) {
        return sections(awaitingExternalContent).stream()
                .map(DiagnosticSection::plainText)
                .collect(Collectors.joining("\n"));
    }
}
