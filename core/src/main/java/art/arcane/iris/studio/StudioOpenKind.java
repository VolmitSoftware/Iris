package art.arcane.iris.studio;

import art.arcane.iris.world.DatapackPreparation;

import java.util.Objects;

public enum StudioOpenKind {
    STANDARD(
            true,
            true,
            DatapackPreparation.REUSE_LOADED_RUNTIME_IF_READY),
    FORCED_STANDARD(
            true,
            true,
            DatapackPreparation.FORCE_REUSE_LOADED_RUNTIME),
    OBJECT(
            false,
            true,
            DatapackPreparation.REUSE_LOADED_RUNTIME_IF_READY),
    JIGSAW(
            false,
            false,
            DatapackPreparation.REUSE_LOADED_RUNTIME_IF_READY);

    private final boolean teleportThroughStandardEntry;
    private final boolean openWorkspace;
    private final DatapackPreparation datapackPreparation;

    StudioOpenKind(
            boolean teleportThroughStandardEntry,
            boolean openWorkspace,
            DatapackPreparation datapackPreparation
    ) {
        this.teleportThroughStandardEntry = teleportThroughStandardEntry;
        this.openWorkspace = openWorkspace;
        this.datapackPreparation = Objects.requireNonNull(
                datapackPreparation,
                "Studio datapack preparation");
    }

    public boolean teleportThroughStandardEntry() {
        return teleportThroughStandardEntry;
    }

    public boolean openWorkspace() {
        return openWorkspace;
    }

    public boolean prepareGeneratorState() {
        return this == STANDARD || this == FORCED_STANDARD;
    }

    public DatapackPreparation datapackPreparation() {
        return datapackPreparation;
    }
}
