package art.arcane.iris.modded.command;

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.modded.IrisModdedChunkGenerator;
import art.arcane.iris.modded.ModdedDimensionManager;
import art.arcane.iris.modded.ModdedEngineBootstrap;
import art.arcane.iris.modded.service.ModdedStudioHotloadService;
import art.arcane.iris.studio.editor.OpenStudios;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/** The studio dimensions of a mod server, where every player can have one. */
final class ModdedStudios implements OpenStudios {
    @Override
    public List<Studio> list() {
        List<Studio> studios = new ArrayList<>();
        for (ModdedDimensionManager.Handle handle : ModdedDimensionManager.handles()) {
            if (handle.dimensionId().startsWith(ModdedStudioHotloadService.STUDIO_DIMENSION_PREFIX)) {
                studios.add(new Studio(ModdedPackCommands.packsRoot().toPath().resolve(handle.pack()), () -> hotload(handle)));
            }
        }
        return studios;
    }

    private static CompletableFuture<Void> hotload(ModdedDimensionManager.Handle handle) {
        IrisModdedChunkGenerator generator = handle.generator();
        Engine engine = generator == null ? null : generator.engineIfBound();
        ModdedStudioHotloadService service = ModdedEngineBootstrap.services().service(ModdedStudioHotloadService.class);
        if (engine == null || engine.isClosed() || service == null) {
            return CompletableFuture.failedFuture(new IllegalStateException("Studio is not ready for hotload."));
        }
        return service.queueHotload(handle.dimensionId(), engine);
    }
}
