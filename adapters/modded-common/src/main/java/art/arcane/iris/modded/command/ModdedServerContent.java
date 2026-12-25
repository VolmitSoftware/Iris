package art.arcane.iris.modded.command;

import art.arcane.iris.modded.ModdedEngineBootstrap;
import art.arcane.iris.modded.catalog.ModdedWorldgenCatalogs;
import art.arcane.iris.pack.catalog.WorldgenCatalog;
import art.arcane.iris.studio.editor.ServerContent;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeModFile;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeModdedLoader;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeModdedServer;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/** The mods and datapacks of a mod server and the land that was captured when it started. */
final class ModdedServerContent implements ServerContent {
    private final Supplier<NativeModdedLoader> loader;

    ModdedServerContent() {
        this(ModdedEngineBootstrap::loader);
    }

    ModdedServerContent(Supplier<NativeModdedLoader> loader) {
        this.loader = loader;
    }

    @Override
    public List<Source> sources() {
        List<Source> sources = new ArrayList<>();
        for (NativeModFile file : loader.get().modFiles()) {
            if (!file.mod().id().equals("irisworldgen")) {
                sources.add(new Source(Kind.MOD, file.mod().id(), file.mod().displayName(), file.mod().version(), file.roots()));
            }
        }
        NativeModdedServer server = loader.get().currentServer();
        if (server != null) {
            sources.addAll(ServerContent.datapacks(server.datapacks(), server.enabledDatapacks()));
        }
        return sources;
    }

    @Override
    public CompletableFuture<Optional<WorldgenCatalog>> worldgen() {
        Optional<WorldgenCatalog> latest = ModdedWorldgenCatalogs.latest();
        NativeModdedServer server = loader.get().currentServer();
        if (latest.isPresent() || server == null) {
            return CompletableFuture.completedFuture(latest);
        }
        return ModdedWorldgenCatalogs.capture(server).thenApply(result -> Optional.of(result.catalog()));
    }
}
