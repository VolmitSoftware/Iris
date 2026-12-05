package art.arcane.iris.structure;

import java.util.Objects;

/**
 * The structure template source the running platform binds at startup, read by the structure importers.
 */
public final class BoundStructureTemplates {
    private static volatile StructureTemplates bound;

    private BoundStructureTemplates() {
    }

    public static synchronized StructureTemplates bind(StructureTemplates templates) {
        StructureTemplates previous = bound;
        bound = Objects.requireNonNull(templates, "templates");
        return previous;
    }

    public static synchronized void restore(StructureTemplates previous) {
        bound = previous;
    }

    static StructureTemplates require() {
        StructureTemplates templates = bound;
        if (templates == null) {
            throw new IllegalStateException("No structure template source is bound");
        }
        return templates;
    }
}
