package art.arcane.iris.studio;

import art.arcane.iris.studio.object.StudioOpenCoordinator;
import art.arcane.iris.studio.workspace.IrisProject;

import java.util.concurrent.CompletableFuture;

/** The open Studio project, as core's world tools see it. The Bukkit plugin's studio service provides it. */
public interface StudioProjects {
    boolean isProjectOpen();

    IrisProject getActiveProject();

    CompletableFuture<StudioOpenCoordinator.StudioCloseResult> close();
}
