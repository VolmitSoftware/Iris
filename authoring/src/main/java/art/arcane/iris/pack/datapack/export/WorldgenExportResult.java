package art.arcane.iris.pack.datapack.export;

import art.arcane.iris.pack.datapack.export.ir.ExportDiagnostic;

import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

public record WorldgenExportResult(Path output, String message, List<ExportDiagnostic> diagnostics, Map<String, String> loadKeyByBiomeId) {
    public WorldgenExportResult {
        Objects.requireNonNull(message);
        diagnostics = List.copyOf(diagnostics);
        loadKeyByBiomeId = Collections.unmodifiableSortedMap(new TreeMap<>(loadKeyByBiomeId));
    }

    public static WorldgenExportResult exported(Path output, List<ExportDiagnostic> diagnostics, Map<String, String> loadKeyByBiomeId) {
        return new WorldgenExportResult(Objects.requireNonNull(output), "", diagnostics, loadKeyByBiomeId);
    }

    public static WorldgenExportResult failed(String message) {
        return new WorldgenExportResult(null, message, List.of(), Map.of());
    }

    public boolean isSuccess() {
        return output != null;
    }
}
