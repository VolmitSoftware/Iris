package art.arcane.iris.modded;

import art.arcane.iris.modded.command.IrisModdedCommands;
import art.arcane.iris.modded.command.ModdedWandService;
import art.arcane.iris.modded.service.ModdedChunkUpdateService;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeEditInteraction;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeModdedCallbacks;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeModdedServer;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeProtocolPlayer;

public final class ModdedLifecycleCallbacks {
    private ModdedLifecycleCallbacks() {
    }

    public static NativeModdedCallbacks create() {
        return new NativeModdedCallbacks(
                ModdedEngineBootstrap::serverAboutToStart,
                ModdedEngineBootstrap::start,
                ModdedEngineBootstrap::levelsReady,
                ModdedEngineBootstrap::serverStarted,
                ModdedEngineBootstrap::stop,
                ModdedEngineBootstrap::stopped,
                ModdedEngineBootstrap::levelLoaded,
                ModdedEngineBootstrap::levelUnloaded,
                ModdedProtocolHandler::onPlayerJoin,
                ModdedProtocolHandler::onPlayerDisconnect,
                ModdedForcedDatapack::repositorySource,
                IrisModdedCommands::register,
                ModdedBlockBreakHandler::prepare,
                ModdedBlockBreakHandler::cancel,
                ModdedBlockBreakHandler::clearPlacedProvenance,
                interaction -> ModdedWandService.attackBlock(interaction) || awaitsLoot(interaction),
                interaction -> ModdedWandService.useBlock(interaction) || awaitsLoot(interaction),
                server -> {
                    ModdedEngineBootstrap.tick(server);
                    ModdedWandService.serverTick(server);
                });
    }

    private static boolean awaitsLoot(NativeEditInteraction interaction) {
        ModdedChunkUpdateService updates = ModdedEngineBootstrap.services().service(ModdedChunkUpdateService.class);
        return updates != null && updates.awaitsLoot(interaction.world().world(), interaction.position());
    }
}
