package art.arcane.iris.pack.datapack.export.ir;

import java.util.Objects;

public record ExportDiagnostic(ExportLimit limit, String resource, String message) {
    public ExportDiagnostic {
        Objects.requireNonNull(limit);
        resource = resource == null ? "" : resource;
        Objects.requireNonNull(message);
    }
}
