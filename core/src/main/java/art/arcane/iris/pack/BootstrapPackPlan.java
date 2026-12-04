package art.arcane.iris.pack;

import java.nio.file.Path;

/** What provisioning does with one pack: whether it existed, whether Iris manages it, and whether it is replaced. */
record BootstrapPackPlan(
        DefaultPackBootstrapProvisioner.PackSpec spec,
        Path root,
        boolean existed,
        boolean managed,
        BootstrapArchive archive,
        boolean replace
) {
}
