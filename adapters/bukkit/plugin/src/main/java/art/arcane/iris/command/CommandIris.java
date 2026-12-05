/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package art.arcane.iris.command;

import art.arcane.iris.command.action.SettingsReloadAction;
import art.arcane.iris.command.specialhandlers.OpenSuggestionHandler;
import art.arcane.iris.Iris;
import art.arcane.iris.IrisRuntime;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.world.BukkitWorldReconciler;
import art.arcane.iris.platform.bukkit.BukkitPlatform;
import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.world.GeneratedWorlds;
import art.arcane.iris.world.IrisCreator;
import art.arcane.iris.world.IrisWorldStorage;
import art.arcane.iris.world.IrisWorlds;
import art.arcane.iris.world.PendingWorldReplacementManager;
import art.arcane.iris.pack.datapack.ServerRestart;
import art.arcane.iris.pack.datapack.LoadedDatapackRuntime;
import art.arcane.iris.world.WorldCreationServices;
import art.arcane.iris.world.WorldEvacuation;
import art.arcane.iris.world.lifecycle.IrisWorldRemovalService;
import art.arcane.iris.world.lifecycle.LifecycleOperationCoordinator;
import art.arcane.iris.world.lifecycle.WorldLifecycleService;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.PackDownloader;
import art.arcane.iris.pack.PackDirectoryResolver;
import art.arcane.iris.studio.StudioService;
import art.arcane.iris.world.IrisToolbelt;
import art.arcane.iris.platform.generation.PlatformChunkGenerator;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.bukkit.WorldIdentity;
import art.arcane.volmlib.util.director.DirectorParameterHandler;
import art.arcane.volmlib.util.director.DirectorOrigin;
import art.arcane.volmlib.util.director.annotations.Director;
import art.arcane.volmlib.util.director.annotations.Param;
import art.arcane.volmlib.util.director.exceptions.DirectorParsingException;
import art.arcane.iris.command.specialhandlers.NullablePlayerHandler;
import art.arcane.iris.localization.LegacyChatColor;
import art.arcane.iris.localization.BukkitRuntimeMessages;
import art.arcane.iris.localization.ChatReport;
import art.arcane.iris.platform.bukkit.plugin.VolmitSender;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

import static art.arcane.iris.platform.bootstrap.ServerProperties.BUKKIT_YML;
import static org.bukkit.Bukkit.getServer;

import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.localization.PackDownloadMessages;
import art.arcane.volmlib.util.localization.MessageArgument;
import art.arcane.iris.localization.BukkitCommandMessagesExtended;
import art.arcane.iris.localization.RuntimeUiMessages;
import art.arcane.iris.world.task.RegionScheduler;
import java.util.function.Supplier;
@Director(name = "iris", aliases = {"ir", "irs"}, description = "Basic Command", descriptionKey = "iris.director.commandiris.director.basic_command")
public class CommandIris implements DirectorExecutor {
    private static final String NO_DOWNLOAD_SOURCE = "__none__";
    private static final String PRESERVE_REPLACEMENT_SEED = "preserve";
    private static final long WORLD_UNLOAD_TIMEOUT_SECONDS = 150L;
    private static final int METRICS_DETAIL_LIMIT = 12;

    private CommandStudio studio;
    private CommandPregen pregen;
    private CommandObject object;
    private CommandStructure structure;
    private CommandJigsaw jigsaw;
    private CommandWhat what;
    private CommandEdit edit;
    private CommandDeveloper developer;
    private CommandPack pack;
    private CommandFind find;
    private CommandDatapack datapack;
    private CommandDebug debug;

    private final StudioService studioService;
    private final WorldCreationServices worldCreation;
    private final LoadedDatapackRuntime datapackRuntime;
    private final ServerRestart serverRestart;
    private final RegionScheduler scheduler;
    private final Supplier<IrisSettings> settings;
    private final GeneratedWorlds worlds;
    private final WorldEvacuation evacuation;

    public CommandIris(Subcommands subcommands, StudioService studioService, WorldCreationServices worldCreation,
                       RegionScheduler scheduler, Supplier<IrisSettings> settings, GeneratedWorlds worlds,
                       WorldEvacuation evacuation) {
        this.worlds = worlds;
        this.evacuation = evacuation;
        this.studioService = studioService;
        this.worldCreation = worldCreation;
        this.datapackRuntime = worldCreation.datapacks().runtime();
        this.serverRestart = worldCreation.datapacks().restart();
        this.scheduler = scheduler;
        this.settings = settings;
        this.studio = subcommands.studio();
        this.pregen = subcommands.pregen();
        this.object = subcommands.object();
        this.structure = subcommands.structure();
        this.jigsaw = subcommands.jigsaw();
        this.what = subcommands.what();
        this.edit = subcommands.edit();
        this.developer = subcommands.developer();
        this.pack = subcommands.pack();
        this.find = subcommands.find();
        this.datapack = subcommands.datapack();
        this.debug = subcommands.debug();
    }

    public record Subcommands(
            CommandStudio studio,
            CommandPregen pregen,
            CommandObject object,
            CommandStructure structure,
            CommandJigsaw jigsaw,
            CommandWhat what,
            CommandEdit edit,
            CommandDeveloper developer,
            CommandPack pack,
            CommandFind find,
            CommandDatapack datapack,
            CommandDebug debug
    ) {
    }

    @Director(description = "Choose your language or the server default")
    public void language() {
        Iris.instance.selectLanguage(sender().getS(), new String[0]);
    }

    @Director(description = "Create a new world", descriptionKey = "iris.director.commandiris.director.create_new_world", aliases = {"c"})
    public void create(
            @Param(aliases = "world-name", description = "The name of the world to create", descriptionKey = "iris.director.commandiris.param.name_world_create")
            String name,
            @Param(
                    aliases = {"dimension", "pack"},
                    description = "The dimension/pack to create the world with", descriptionKey = "iris.director.commandiris.param.dimension_pack_create_world_with",
                    defaultValue = "default",
                    customHandler = PackDimensionTypeHandler.class
            )
            String type,
            @Param(description = "The seed to generate the world with", descriptionKey = "iris.director.commandiris.param.seed_generate_world_with", defaultValue = "1337")
            long seed
    ) {
        NamespacedKey worldKey;
        try {
            worldKey = IrisWorldStorage.managedKeyFromName(name);
            IrisWorldStorage.requireSafeManagedDimensionRoot(worldKey);
        } catch (IllegalArgumentException e) {
            sender().sendMessage(LegacyChatColor.RED + e.getMessage());
            return;
        }
        String worldName = IrisWorldStorage.logicalName(worldKey);
        if (worldName.equalsIgnoreCase("iris")) {
            sender().sendMessage(IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_IRIS_YOU_CANNOT_USE_WORLD_NAME_IRIS_CREATING_WORLDS_AS_IRIS));
            sender().sendMessage(IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_IRIS_MAY_WE_SUGGEST_NAME_IRISWORLD_INSTEAD));
            return;
        }

        if (worldName.equalsIgnoreCase("benchmark")) {
            sender().sendMessage(IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_IRIS_YOU_CANNOT_USE_WORLD_NAME_BENCHMARK_CREATING_WORLDS_AS_IRIS));
            sender().sendMessage(IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_IRIS_MAY_WE_SUGGEST_NAME_IRISWORLD_INSTEAD_2));
            return;
        }

        if (IrisWorldStorage.dimensionRoot(worldName).exists()) {
            sender().sendMessage(IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_IRIS_THAT_FOLDER_ALREADY_EXISTS));
            return;
        }

        Optional<String> startupDenial = datapackRuntime.worldCreationDenialReason(false);
        if (startupDenial.isPresent()) {
            sender().sendMessage(LegacyChatColor.YELLOW + startupDenial.get());
            return;
        }

        String resolvedType = type.equalsIgnoreCase("default")
                ? settings.get().getGenerator().getDefaultWorldType()
                : type;

        IrisDimension dimension = IrisToolbelt.getDimension(resolvedType);
        if (dimension == null) {
            sender().sendMessage(IrisLanguage.text(
                    BukkitCommandMessagesExtended.COMMAND_IRIS_DIMENSION_NOT_FOUND,
                    MessageArgument.untrusted("dimension", resolvedType)
            ));
            sender().sendMessage(IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_IRIS_TRY_ONE_OVERWORLD_VANILLA_FLAT_THEEND));
            sender().sendMessage(IrisLanguage.text(
                    BukkitCommandMessagesExtended.COMMAND_IRIS_INSTALL_PACK_AND_RESTART,
                    MessageArgument.untrusted("command", PackDownloader.downloadCommandFor(resolvedType))
            ));
            return;
        }

        try {
            new IrisCreator(worldCreation)
                    .dimension(resolvedType)
                    .name(worldName)
                    .seed(seed)
                    .sender(sender())
                    .studio(false)
                    .create();
        } catch (Exception e) {
            if (reportExpectedCreationInterruption(e)) {
                return;
            }
            sender().sendMessage(IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_IRIS_EXCEPTION_RAISED_DURING_CREATION_SEE_CONSOLE_MORE_DETAILS));
            IrisLogging.reportError("Exception raised during world creation for \"" + worldName + "\".", e);
            return;
        }

        sender().sendMessage(IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_IRIS_SUCCESSFULLY_CREATED_YOUR_WORLD));
    }

    @Director(
            description = "Replace an existing world with Iris generation on the next restart",
            descriptionKey = "iris.director.commandiris.param.replace_exact_existing_world_slot_next_restart",
            aliases = {"override", "overwrite"}
    )
    public void replace(
            @Param(
                    name = "target",
                    aliases = "world-name",
                    description = "The exact existing world slot to replace",
                    descriptionKey = "iris.director.commandiris.param.replace_exact_existing_world_slot_next_restart",
                    customHandler = WorldSlotHandler.class
            )
            String target,
            @Param(
                    aliases = {"dimension", "pack"},
                    description = "The dimension/pack to replace the world with",
                    defaultValue = "default",
                    customHandler = PackDimensionTypeHandler.class
            )
            String type,
            @Param(
                    name = "seed",
                    aliases = "s",
                    description = "The replacement seed; omit to preserve the target world's seed",
                    defaultValue = PRESERVE_REPLACEMENT_SEED,
                    customHandler = ReplacementSeedHandler.class
            )
            Long seed
    ) {
        NamespacedKey worldKey;
        try {
            worldKey = IrisRuntime.require().pendingWorldReplacements().resolveRequestedWorldKey(target);
        } catch (IllegalArgumentException e) {
            sender().sendMessage(LegacyChatColor.RED + e.getMessage());
            return;
        }

        String resolvedType = type.equalsIgnoreCase("default")
                ? settings.get().getGenerator().getDefaultWorldType()
                : type;
        IrisDimension dimension = IrisToolbelt.getDimension(resolvedType);
        if (dimension == null) {
            sender().sendMessage(IrisLanguage.text(
                    BukkitCommandMessagesExtended.COMMAND_IRIS_DIMENSION_NOT_FOUND,
                    MessageArgument.untrusted("dimension", resolvedType)
            ));
            sender().sendMessage(IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_IRIS_TRY_ONE_OVERWORLD_VANILLA_FLAT_THEEND));
            sender().sendMessage(IrisLanguage.text(
                    BukkitCommandMessagesExtended.COMMAND_IRIS_INSTALL_PACK_AND_RESTART,
                    MessageArgument.untrusted("command", PackDownloader.downloadCommandFor(resolvedType))
            ));
            return;
        }

        try {
            PendingWorldReplacementManager.StagedReplacement staged = IrisRuntime.require()
                    .pendingWorldReplacements()
                    .stageReplacement(sender(), worldKey, dimension, seed);
            String seedDetail = seed == null
                    ? " preserving seed " + staged.seed()
                    : " using seed " + staged.seed();
            sender().sendMessage(LegacyChatColor.GREEN + "Staged Iris replacement for " + staged.worldKey()
                    + seedDetail + ". Restart once to publish it. The current dimension is retained until Iris "
                    + "verifies the replacement.");
        } catch (LifecycleOperationCoordinator.BusyException busy) {
            sender().sendMessage(LegacyChatColor.YELLOW + busy.getMessage());
        } catch (Exception failure) {
            IrisLogging.reportError("Failed to stage Iris world replacement for " + worldKey + ".", failure);
            String detail = failure.getMessage() == null || failure.getMessage().isBlank()
                    ? failure.getClass().getSimpleName()
                    : failure.getMessage();
            sender().sendMessage(LegacyChatColor.RED + "Could not stage the world replacement: " + detail);
        }
    }

    private boolean reportExpectedCreationInterruption(Throwable failure) {
        Throwable current = failure;
        while (current != null) {
            if (current instanceof LifecycleOperationCoordinator.BusyException) {
                sender().sendMessage(LegacyChatColor.YELLOW + current.getMessage());
                return true;
            }
            current = current.getCause();
        }
        String message = failure.getMessage();
        if (message != null && message.contains("queued a restart")) {
            sender().sendMessage(LegacyChatColor.YELLOW + message);
            return true;
        }
        return false;
    }

    @Director(description = "Teleport to another world", descriptionKey = "iris.director.commandiris.director.teleport_another_world", aliases = {"tp"}, sync = true)
    public void teleport(
            @Param(description = "World to teleport to", descriptionKey = "iris.director.commandiris.param.world_teleport")
            World world,
            @Param(description = "Player to teleport", descriptionKey = "iris.director.commandiris.param.player_teleport", defaultValue = "---", customHandler = NullablePlayerHandler.class)
            Player player
    ) {
        if (player == null && sender().isPlayer())
            player = sender().player();

        final Player target = player;
        if (target == null) {
            sender().sendMessage(IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_IRIS_SPECIFIED_PLAYER_DOES_NOT_EXIST));
            return;
        }

        final Location spawn = world.getSpawnLocation();
        final Runnable teleportTask = () -> {
            BukkitPlatform.teleportAsync(target, spawn);
            new VolmitSender(target).sendMessage(LegacyChatColor.GREEN + IrisLanguage.text(
                    RuntimeUiMessages.TELEPORTED_TO_WORLD,
                    MessageArgument.untrusted("world", world.getName())
            ));
        };
        if (!scheduler.runEntity(target, teleportTask)) {
            teleportTask.run();
        }
    }

    @Director(hidden = true, sync = true, description = "Print version information", descriptionKey = "iris.director.commandiris.director.print_version_information")
    public void version(@Param(name = "sender", contextual = true) CommandSender sender) {
        debug.version(sender);
    }

    @Director(description = "Print world height information", descriptionKey = "iris.director.commandiris.director.print_world_height_information", origin = DirectorOrigin.PLAYER)
    public void height() {
        if (sender().isPlayer()) {
            sender().sendMessage(IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_IRIS_TO, MessageArgument.untrusted("value", sender().player().getWorld().getMinHeight()), MessageArgument.untrusted("value2", sender().player().getWorld().getMaxHeight())));
            sender().sendMessage(IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_IRIS_TOTAL_HEIGHT, MessageArgument.untrusted("value", (sender().player().getWorld().getMaxHeight() - sender().player().getWorld().getMinHeight()))));
        } else {
            World mainWorld = getServer().getWorlds().get(0);
            Iris.info(LegacyChatColor.GREEN + "" + mainWorld.getMinHeight() + " to " + mainWorld.getMaxHeight());
            Iris.info(LegacyChatColor.GREEN + "Total Height: " + (mainWorld.getMaxHeight() - mainWorld.getMinHeight()));
        }
    }

    @Director(description = "Check access of all worlds.", descriptionKey = "iris.director.commandiris.director.check_access_all_worlds", aliases = {"accesslist"})
    public void worlds() {
        KList<World> IrisWorlds = new KList<>();
        KList<World> BukkitWorlds = new KList<>();

        for (World w : Bukkit.getServer().getWorlds()) {
            try {
                Engine engine = worlds.access(w).getEngine();
                if (engine != null) {
                    IrisWorlds.add(w);
                }
            } catch (Exception e) {
                BukkitWorlds.add(w);
            }
        }

        sender().sendReport(worldListReport(ChatReport.Tone.SUCCESS,
                IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_IRIS_IRIS_WORLDS), IrisWorlds));
        sender().sendReport(worldListReport(ChatReport.Tone.INFO,
                IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_IRIS_BUKKIT_WORLDS), BukkitWorlds));
    }

    private static ChatReport worldListReport(ChatReport.Tone tone, String title, List<World> worlds) {
        ChatReport.Builder report = ChatReport.of(tone, title).unlimited();
        for (World world : worlds) {
            report.item(world.getName());
        }
        return report.build();
    }

    @Director(description = "Remove an Iris world", descriptionKey = "iris.director.commandiris.director.remove_iris_world", aliases = {"rm"}, sync = true)
    public void remove(
            @Param(description = "The loaded or disk-only Iris world to remove", descriptionKey = "iris.director.commandiris.param.world_remove", customHandler = ManagedWorldNameHandler.class)
            String world,
            @Param(description = "Whether to also remove the folder (if set to false, just does not load the world)", descriptionKey = "iris.director.commandiris.param.whether_also_remove_folder_if_set_false_just_does_not_load_world", defaultValue = "true")
            boolean delete
    ) {
        VolmitSender responseSender = sender();
        responseSender.sendMessage(LegacyChatColor.GRAY + "Removing Iris world '" + world + "'...");
        IrisWorldRemovalService.get().remove(world, delete).whenComplete((result, throwable) -> {
            Runnable response = () -> reportRemovalResult(responseSender, world, result, throwable);
            if (responseSender.isPlayer() && scheduler.runEntity(responseSender.player(), response)) {
                return;
            }
            scheduler.runOnServerThread(response);
        });
    }

    private void reportRemovalResult(
            VolmitSender responseSender,
            String requestedWorld,
            IrisWorldRemovalService.RemovalResult result,
            Throwable throwable
    ) {
        if (throwable != null || result == null) {
            Throwable failure = throwable == null
                    ? new IllegalStateException("World removal returned no result.")
                    : throwable;
            responseSender.sendMessage(LegacyChatColor.RED + "World removal failed unexpectedly; nothing further was deleted.");
            IrisLogging.reportError("Unexpected world removal failure for \"" + requestedWorld + "\".", failure);
            return;
        }

        switch (result.status()) {
            case UNREGISTERED -> responseSender.sendMessage(LegacyChatColor.GREEN + "Unloaded and unregistered '"
                    + result.target().logicalName() + "'; its files were preserved.");
            case DELETED -> responseSender.sendMessage(LegacyChatColor.GREEN + "Removed Iris world '"
                    + result.target().logicalName() + "' and deleted its folder.");
            case DELETE_QUEUED -> responseSender.sendMessage(LegacyChatColor.YELLOW + "Removed Iris world '"
                    + result.target().logicalName() + "'; its quarantined folder will be deleted at startup.");
            case BUSY -> responseSender.sendMessage(LegacyChatColor.YELLOW + "World changes are busy with "
                    + result.blockingOperation().kind().name().toLowerCase(Locale.ROOT) + " for '"
                    + result.blockingOperation().target() + "'. Try again when it completes.");
            case INVALID_IDENTIFIER, PROTECTED_WORLD, NOT_IRIS_WORLD, UNSAFE_PATH, NOT_FOUND ->
                    responseSender.sendMessage(LegacyChatColor.RED + removalFailureDetail(result));
            default -> {
                responseSender.sendMessage(LegacyChatColor.RED + "World removal stopped at "
                        + result.status().name().toLowerCase(Locale.ROOT) + ": " + removalFailureDetail(result));
                if (result.quarantineDirectory() != null) {
                    responseSender.sendMessage(LegacyChatColor.YELLOW + "The recoverable world folder is "
                            + result.quarantineDirectory().toAbsolutePath() + ".");
                } else if (result.configurationChanged() || result.registryChanged()) {
                    responseSender.sendMessage(LegacyChatColor.YELLOW + "Removal changed registration state before stopping; "
                            + "the original world folder was not deleted.");
                }
                if (result.failure() != null) {
                    IrisLogging.reportError("World removal failed for \"" + requestedWorld + "\" at "
                            + result.status().name() + ".", result.failure());
                }
            }
        }
    }

    private String removalFailureDetail(IrisWorldRemovalService.RemovalResult result) {
        Throwable failure = result.failure();
        if (failure == null || failure.getMessage() == null || failure.getMessage().isBlank()) {
            return result.status().name().toLowerCase(Locale.ROOT).replace('_', ' ');
        }
        return failure.getMessage();
    }

    @Director(description = "Download a project.", descriptionKey = "iris.director.commandiris.director.download_project", aliases = "dl")
    public void download(
            @Param(name = "pack", description = "The built-in pack to download", descriptionKey = "iris.director.commandiris.param.pack_download", defaultValue = NO_DOWNLOAD_SOURCE, customHandler = DownloadPackHandler.class)
            String pack,
            @Param(name = "link", description = "A direct HTTP or HTTPS zip link", defaultValue = NO_DOWNLOAD_SOURCE)
            String link,
            @Param(name = "overwrite", description = "Back up and replace an installed pack", defaultValue = "false")
            boolean overwrite
    ) {
        String builtInPack = NO_DOWNLOAD_SOURCE.equals(pack) ? null : pack;
        String directLink = NO_DOWNLOAD_SOURCE.equals(link) ? null : link;
        if ((builtInPack == null) == (directLink == null)) {
            sender().sendMessage(IrisLanguage.text(PackDownloadMessages.INVALID_SOURCE));
            return;
        }
        if (builtInPack != null) {
            studioService.downloadBuiltIn(sender(), builtInPack, overwrite);
            return;
        }
        if (!PackDownloader.isDirectZipUrl(directLink)) {
            sender().sendMessage(IrisLanguage.text(PackDownloadMessages.INVALID_URL));
            return;
        }
        studioService.downloadUrl(sender(), directLink, overwrite);
    }

    @Director(description = "Get metrics for your world", descriptionKey = "iris.director.commandiris.director.get_metrics_your_world", aliases = "measure", origin = DirectorOrigin.PLAYER)
    public void metrics() {
        if (!worlds.isIrisWorld(world())) {
            sender().sendMessage(IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_IRIS_YOU_MUST_BE_IRIS_WORLD));
            return;
        }
        List<String> lines = new ArrayList<>();
        engine().printMetrics(lines::add);
        String detailsHeader = IrisLanguage.text(BukkitRuntimeMessages.IRIS_ENGINE_DETAILS);
        int detailsIndex = lines.indexOf(detailsHeader);
        List<String> totals = detailsIndex < 0 ? lines : lines.subList(0, detailsIndex);
        sender().sendReport(ChatReport.of(ChatReport.Tone.SUCCESS,
                        IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_IRIS_SENDING_METRICS))
                .items(totals)
                .unlimited()
                .build());
        if (detailsIndex >= 0) {
            sender().sendReport(ChatReport.of(ChatReport.Tone.INFO, detailsHeader)
                    .items(lines.subList(detailsIndex + 1, lines.size()))
                    .limit(METRICS_DETAIL_LIMIT)
                    .build());
        }
    }

    @Director(description = "Reload configuration file (this is also done automatically)", descriptionKey = "iris.director.commandiris.director.reload_configuration_file_this_is_also_done_automatically")
    public void reload() {
        SettingsReloadAction.reloadSettings();
        SettingsReloadAction.reloadLanguage(new BukkitCommandCaller(sender()));
    }




    @Director(name = "unload-world", description = "Unload an Iris World", descriptionKey = "iris.director.commandiris.director.unload_iris_world", origin = DirectorOrigin.PLAYER, sync = true)
    public void unloadWorld(
            @Param(description = "The world to unload", descriptionKey = "iris.director.commandiris.param.world_unload")
            World world
    ) {
        if (!worlds.isIrisWorld(world)) {
            sender().sendMessage(IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_IRIS_THIS_IS_NOT_IRIS_WORLD_IRIS_WORLDS_2, MessageArgument.untrusted("value", String.join(", ", getServer().getWorlds().stream().filter(worlds::isIrisWorld).map(World::getName).toList()))));
            return;
        }
        VolmitSender responseSender = sender();
        responseSender.sendMessage(IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_IRIS_UNLOADING_WORLD, MessageArgument.untrusted("value", world.getName())));
        LifecycleOperationCoordinator.Lease lease;
        try {
            lease = LifecycleOperationCoordinator.get().acquire(
                    LifecycleOperationCoordinator.Domain.WORLD_MUTATION,
                    LifecycleOperationCoordinator.OperationKind.WORLD_UNLOAD,
                    WorldIdentity.serialize(world)
            );
        } catch (LifecycleOperationCoordinator.BusyException e) {
            responseSender.sendMessage(LegacyChatColor.YELLOW + e.getMessage());
            return;
        }
        PlatformChunkGenerator generator = worlds.access(world);
        // Maintenance that forbids mantle stages refuses every chunk, and Folia treats a refused chunk as a chunk
        // system failure, so it starts only once no player is left to request one.
        AtomicBoolean maintenanceEntered = new AtomicBoolean(false);
        try {
            AtomicBoolean terminalTimeout = new AtomicBoolean(false);
            CompletableFuture<Boolean> sequence = evacuation.evacuateAsync(world)
                    .thenCompose(evacuated -> {
                        if (terminalTimeout.get()) {
                            return CompletableFuture.failedFuture(new TimeoutException(
                                    "World unload stopped after its terminal timeout."));
                        }
                        if (!Boolean.TRUE.equals(evacuated)) {
                            return CompletableFuture.completedFuture(false);
                        }
                        worlds.beginMaintenance(world, "world-unload", true);
                        maintenanceEntered.set(true);
                        return WorldLifecycleService.get().unloadAsync(world, true);
                    })
                    .thenCompose(unloaded -> {
                        if (terminalTimeout.get()) {
                            return CompletableFuture.failedFuture(new TimeoutException(
                                    "World unload stopped after its terminal timeout."));
                        }
                        if (!Boolean.TRUE.equals(unloaded) || generator == null) {
                            return CompletableFuture.completedFuture(Boolean.TRUE.equals(unloaded));
                        }
                        return generator.closeAsync().thenApply(ignored -> true);
                    });
            guardUnloadCompletion(sequence, terminalTimeout, world.getName())
                    .whenComplete((unloaded, throwable) -> {
                        if (maintenanceEntered.get()) {
                            worlds.endMaintenance(world, "world-unload", true);
                        }
                        lease.close();
                        Runnable response = () -> reportUnloadResult(responseSender, world, unloaded, throwable);
                        if (responseSender.isPlayer() && scheduler.runEntity(responseSender.player(), response)) {
                            return;
                        }
                        scheduler.runOnServerThread(response);
                    });
        } catch (Exception e) {
            if (maintenanceEntered.get()) {
                worlds.endMaintenance(world, "world-unload", true);
            }
            lease.close();
            responseSender.sendMessage(IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_IRIS_FAILED_UNLOAD_WORLD_3, MessageArgument.untrusted("value", String.valueOf(e.getMessage()))));
            IrisLogging.reportError("Failed to unload world \"" + world.getName() + "\".", e);
        }
    }

    private CompletableFuture<Boolean> guardUnloadCompletion(
            CompletableFuture<Boolean> source,
            AtomicBoolean terminalTimeout,
            String worldName
    ) {
        CompletableFuture<Boolean> guarded = new CompletableFuture<>();
        AtomicBoolean settled = new AtomicBoolean(false);
        source.whenComplete((unloaded, throwable) -> {
            if (!settled.compareAndSet(false, true)) {
                return;
            }
            if (throwable == null) {
                guarded.complete(Boolean.TRUE.equals(unloaded));
            } else {
                guarded.completeExceptionally(throwable);
            }
        });
        CompletableFuture.delayedExecutor(WORLD_UNLOAD_TIMEOUT_SECONDS, TimeUnit.SECONDS).execute(() -> {
            if (!settled.compareAndSet(false, true)) {
                return;
            }
            terminalTimeout.set(true);
            TimeoutException timeout = new TimeoutException(
                    "World unload did not settle within " + WORLD_UNLOAD_TIMEOUT_SECONDS
                            + " seconds for \"" + worldName + "\".");
            serverRestart.restart("World unload timed out for \"" + worldName + "\".");
            guarded.completeExceptionally(timeout);
        });
        return guarded;
    }

    private void reportUnloadResult(VolmitSender responseSender, World world, Boolean unloaded, Throwable throwable) {
        if (throwable != null) {
            responseSender.sendMessage(IrisLanguage.text(
                    BukkitCommandMessagesExtended.COMMAND_IRIS_FAILED_UNLOAD_WORLD_3,
                    MessageArgument.untrusted("value", String.valueOf(throwable.getMessage()))
            ));
            IrisLogging.reportError("Failed to unload world \"" + world.getName() + "\".", throwable);
            return;
        }
        if (Boolean.TRUE.equals(unloaded)) {
            responseSender.sendMessage(IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_IRIS_WORLD_UNLOADED_SUCCESSFULLY));
        } else {
            responseSender.sendMessage(IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_IRIS_FAILED_UNLOAD_WORLD_2));
        }
    }

    @Director(name = "load-world", description = "Load an Iris World", descriptionKey = "iris.director.commandiris.director.load_iris_world", origin = DirectorOrigin.PLAYER, sync = true, aliases = {"import"})
    public void loadWorld(
            @Param(
                    description = "The name of the world to load",
                    descriptionKey = "iris.director.commandiris.param.name_world_load",
                    customHandler = ManagedWorldNameHandler.class)
            String world
    ) {
        NamespacedKey worldKey;
        try {
            worldKey = IrisWorldStorage.managedKeyFromName(world);
            IrisWorldStorage.requireSafeManagedDimensionRoot(worldKey);
        } catch (IllegalArgumentException failure) {
            sender().sendMessage(LegacyChatColor.RED + failure.getMessage());
            return;
        }
        String logicalWorldName = IrisWorldStorage.logicalName(worldKey);
        boolean worldExists = doesWorldExist(logicalWorldName);

        if (!worldExists) {
            sender().sendMessage(IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_IRIS_DOESNT_EXIST_ON_SERVER, MessageArgument.untrusted("logicalWorldName", logicalWorldName)));
            return;
        }

        VolmitSender responseSender = sender();
        responseSender.sendMessage(IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_IRIS_LOADING_WORLD, MessageArgument.untrusted("logicalWorldName", logicalWorldName)));
        IrisRuntime.require().worldReconciler()
                .loadWorld(BUKKIT_YML, worldKey.toString())
                .whenComplete((result, failure) -> {
                    Runnable response = () -> reportLoadWorldResult(
                            responseSender,
                            logicalWorldName,
                            result,
                            failure);
                    if (responseSender.isPlayer() && scheduler.runEntity(responseSender.player(), response)) {
                        return;
                    }
                    scheduler.runOnServerThread(response);
                });
    }

    private void reportLoadWorldResult(
            VolmitSender responseSender,
            String logicalWorldName,
            BukkitWorldReconciler.LoadResult result,
            Throwable failure
    ) {
        if (failure != null) {
            responseSender.sendMessage(LegacyChatColor.RED + "Failed to load Iris world \"" + logicalWorldName + "\": " + failure.getMessage());
            IrisLogging.reportError("Failed to load Iris world \"" + logicalWorldName + "\".", failure);
            return;
        }
        if (result == null) {
            IllegalStateException missingResult = new IllegalStateException("World load completed without a result.");
            responseSender.sendMessage(LegacyChatColor.RED + missingResult.getMessage());
            IrisLogging.reportError("Failed to load Iris world \"" + logicalWorldName + "\".", missingResult);
            return;
        }
        if (result.succeeded()) {
            responseSender.sendMessage(IrisLanguage.text(
                    BukkitCommandMessagesExtended.COMMAND_IRIS_LOADED_SUCCESSFULLY,
                    MessageArgument.untrusted("logicalWorldName", logicalWorldName)));
            return;
        }

        LegacyChatColor color = result.status() == BukkitWorldReconciler.ReconciliationStatus.BUSY
                || result.status() == BukkitWorldReconciler.ReconciliationStatus.RESTART_REQUIRED
                ? LegacyChatColor.YELLOW
                : LegacyChatColor.RED;
        responseSender.sendMessage(color + result.message());
        Throwable resultFailure = result.failure();
        if (resultFailure != null
                && result.status() != BukkitWorldReconciler.ReconciliationStatus.BUSY
                && result.status() != BukkitWorldReconciler.ReconciliationStatus.RESTART_REQUIRED) {
            IrisLogging.reportError("Failed to load Iris world \"" + logicalWorldName + "\".", resultFailure);
        }
    }

    @Director(description = "Evacuate an iris world", descriptionKey = "iris.director.commandiris.director.evacuate_iris_world", origin = DirectorOrigin.PLAYER, sync = true)
    public void evacuate(
            @Param(description = "Evacuate the world", descriptionKey = "iris.director.commandiris.param.evacuate_world")
            World world
    ) {
        if (!worlds.isIrisWorld(world)) {
            sender().sendMessage(IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_IRIS_THIS_IS_NOT_IRIS_WORLD_IRIS_WORLDS_3, MessageArgument.untrusted("value", String.join(", ", getServer().getWorlds().stream().filter(worlds::isIrisWorld).map(World::getName).toList()))));
            return;
        }
        sender().sendMessage(IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_IRIS_EVACUATING_WORLD, MessageArgument.untrusted("value", world.getName())));
        evacuation.evacuate(world);
    }

    boolean doesWorldExist(String worldName) {
        NamespacedKey worldKey = IrisWorldStorage.managedKeyFromName(worldName);
        File levelRoot = IrisWorldStorage.levelRoot();
        return IrisWorldStorage.frozenDimensionRoot(
                Bukkit.getWorldContainer(),
                levelRoot,
                IrisWorldStorage.configuredWorldName(worldKey, levelRoot.getName()),
                worldKey
        ).isPresent();
    }

    public static final class WorldSlotHandler extends OpenSuggestionHandler {
        @Override
        protected Collection<String> suggestions() {
            return Bukkit.getWorlds().stream().map(world -> world.getKey().toString()).toList();
        }
    }

    public static class ManagedWorldNameHandler implements DirectorParameterHandler<String> {
        @Override
        public KList<String> getPossibilities() {
            Set<String> options = new LinkedHashSet<>();
            for (World world : Bukkit.getWorlds()) {
                if (!GeneratedWorlds.live().isIrisWorld(world)) {
                    continue;
                }
                options.add(IrisWorldStorage.logicalName(world));
                String startupName = configuredStartupName(world);
                if (startupName != null) {
                    options.add(startupName);
                }
            }
            for (String identity : IrisWorlds.get().getWorlds().keySet()) {
                try {
                    options.add(IrisWorldStorage.logicalName(WorldIdentity.parse(identity)));
                } catch (IllegalArgumentException ignored) {
                }
            }

            File namespace = new File(IrisWorldStorage.levelRoot(), "dimensions/iris");
            File[] diskWorlds = namespace.listFiles(File::isDirectory);
            if (diskWorlds != null) {
                for (File diskWorld : diskWorlds) {
                    if (!Files.isSymbolicLink(diskWorld.toPath())
                            && diskWorld.getName().matches("[a-z0-9_-]+")) {
                        options.add(diskWorld.getName());
                    }
                }
            }
            return new KList<>(options);
        }

        /**
         * "iris worlds" prints the Bukkit startup name, so it has to be offered and accepted here too.
         */
        private static String configuredStartupName(World world) {
            try {
                String configured = IrisWorldStorage.configuredWorldName(
                        WorldIdentity.key(world),
                        IrisWorldStorage.levelRoot().getName()
                );
                return configured.equals(world.getName()) ? configured : null;
            } catch (RuntimeException failure) {
                return null;
            }
        }

        @Override
        public String toString(String value) {
            return value == null ? "" : value;
        }

        @Override
        public String parse(String in, boolean force) throws DirectorParsingException {
            if (in == null || in.isBlank()) {
                throw new DirectorParsingException("World identifier cannot be empty");
            }
            return in.trim();
        }

        @Override
        public boolean supports(Class<?> type) {
            return type == String.class;
        }
    }

    public static class PackDimensionTypeHandler implements DirectorParameterHandler<String> {
        @Override
        public KList<String> getPossibilities() {
            return packDimensionOptions(Iris.instance.getDataFolder("packs"));
        }

        static KList<String> packDimensionOptions(File packsFolder) {
            Set<String> options = new LinkedHashSet<>();

            for (File pack : PackDirectoryResolver.listVisiblePackDirectories(packsFolder)) {
                options.add(pack.getName());

                try {
                    IrisData data = IrisData.get(pack);
                    for (String key : data.getDimensionLoader().getPossibleKeys()) {
                        options.add(packDimensionOption(pack.getName(), key));
                    }
                } catch (Exception ex) {
                    Iris.warn("Failed to read dimension keys from pack %s: %s%s",
                            pack.getName(),
                            ex.getClass().getSimpleName(),
                            ex.getMessage() == null ? "" : " - " + ex.getMessage());
                    IrisLogging.reportError(ex);
                }
            }

            return new KList<>(options);
        }

        static String packDimensionOption(String packName, String dimensionKey) {
            return packName.equalsIgnoreCase(dimensionKey)
                    ? packName
                    : packName + ":" + dimensionKey;
        }

        @Override
        public String toString(String value) {
            return value == null ? "" : value;
        }

        @Override
        public String parse(String in, boolean force) throws DirectorParsingException {
            if (in == null || in.trim().isEmpty()) {
                throw new DirectorParsingException("World type cannot be empty");
            }

            return in.trim();
        }

        @Override
        public boolean supports(Class<?> type) {
            return type == String.class;
        }
    }

    public static class ReplacementSeedHandler implements DirectorParameterHandler<Long> {
        @Override
        public KList<Long> getPossibilities() {
            return null;
        }

        @Override
        public String toString(Long value) {
            return value == null ? PRESERVE_REPLACEMENT_SEED : Long.toString(value);
        }

        @Override
        public Long parse(String in, boolean force) throws DirectorParsingException {
            String seed = in == null ? "" : in.trim();
            if (PRESERVE_REPLACEMENT_SEED.equalsIgnoreCase(seed)) {
                return null;
            }
            try {
                return Long.parseLong(seed);
            } catch (NumberFormatException failure) {
                throw new DirectorParsingException("Seed must be a signed 64-bit integer");
            }
        }

        @Override
        public boolean supports(Class<?> type) {
            return type == Long.class;
        }

        @Override
        public String getRandomDefault() {
            return "1337";
        }
    }

    public static class DownloadPackHandler implements DirectorParameterHandler<String> {
        @Override
        public KList<String> getPossibilities() {
            return new KList<>(PackDownloader.builtInPacks());
        }

        @Override
        public String toString(String value) {
            return value == null ? "" : value;
        }

        @Override
        public String parse(String in, boolean force) throws DirectorParsingException {
            if (NO_DOWNLOAD_SOURCE.equals(in)) {
                return null;
            }
            String pack = in == null ? "" : in.trim().toLowerCase(Locale.ROOT);
            if (!PackDownloader.isBuiltInPack(pack)) {
                throw new DirectorParsingException("Pack must be 'overworld' or 'underworld'");
            }
            return pack;
        }

        @Override
        public boolean supports(Class<?> type) {
            return type == String.class;
        }
    }

}
