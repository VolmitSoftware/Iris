package art.arcane.iris.studio.editor;

import art.arcane.iris.Iris;
import art.arcane.iris.platform.generation.PlatformChunkGenerator;
import art.arcane.iris.studio.workspace.IrisProject;
import art.arcane.iris.studio.StudioSVC;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/** The studio project that is open on a Bukkit server. There is never more than one. */
public final class BukkitStudios implements OpenStudios {
    @Override
    public List<Studio> list() {
        StudioSVC service = Iris.service(StudioSVC.class);
        IrisProject project = service == null ? null : service.getActiveProject();
        return project == null ? List.of() : List.of(new Studio(project.getPath().toPath(), () -> hotload(project)));
    }

    private static CompletableFuture<Void> hotload(IrisProject project) {
        PlatformChunkGenerator generator = project.getActiveProvider();
        if (generator == null) {
            return CompletableFuture.failedFuture(new IllegalStateException("Studio is not ready for hotload."));
        }
        return generator.hotloadAsync().whenComplete((done, failure) -> {
            if (failure != null) {
                Iris.reportError(failure);
            }
        });
    }
}
