/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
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

package art.arcane.iris.modded.command;


import art.arcane.iris.modded.ModdedIrisLog;
import art.arcane.iris.studio.StudioTransitionQueue;
import art.arcane.iris.studio.view.GuiHost;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.studio.workspace.IrisProjectCopier;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.modded.ModdedDimensionManager;
import art.arcane.iris.modded.ModdedEngineBootstrap;
import art.arcane.iris.modded.ModdedScheduler;
import art.arcane.iris.modded.ModdedWorkspaceGenerator;
import art.arcane.iris.modded.service.ModdedStudioHotloadService;
import art.arcane.iris.generation.concurrent.BurstExecutor;
import art.arcane.iris.generation.concurrent.MultiBurst;
import art.arcane.volmlib.util.collection.KMap;
import art.arcane.volmlib.util.format.Form;
import art.arcane.volmlib.util.math.Spiraler;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeCommandSource;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeCommandRegistration;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeModdedServer;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeWorldTeleport;
import art.arcane.volmlib.nativelib.terrain.NativeWorld;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeProtocolPlayer;

import java.awt.Desktop;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import java.util.regex.Pattern;

import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.modded.localization.ModdedCommandMessages;
import art.arcane.volmlib.util.localization.LanguageAudience;
import art.arcane.volmlib.util.localization.MessageArgument;
import art.arcane.iris.spi.FutureCompletion;
import art.arcane.iris.spi.CleanupFailures;
public final class ModdedStudioCommands {
    private static final Predicate<NativeCommandSource> GATE = NativeCommandRegistration.GAMEMASTERS;
    private static final Pattern PROJECT_NAME = Pattern.compile("[a-z0-9_-]+");
    private static final Pattern STUDIO_ID_SANITIZER = Pattern.compile("[^a-z0-9_-]");
    private static final String STUDIO_NAMESPACE = "irisworldgen";
    private static final String STUDIO_PREFIX = "studio_";
    private static final String DEFAULT_TEMPLATE = "example";
    private static final UUID CONSOLE_OWNER = new UUID(0L, 0L);
    private final Map<UUID, String> studios = new ConcurrentHashMap<>();
    private final StudioTransitionQueue<UUID> transitions = new StudioTransitionQueue<>();
    private final IrisModdedCommands irisCommands;
    private final ModdedStudioViewCommands studioViewCommands;

    ModdedStudioCommands(IrisModdedCommands irisCommands, ModdedStudioViewCommands studioViewCommands) {
        this.irisCommands = irisCommands;
        this.studioViewCommands = studioViewCommands;
    }


    public LiteralArgumentBuilder<NativeCommandSource> tree(String name) {
        LiteralArgumentBuilder<NativeCommandSource> root = NativeCommandRegistration.literal(name).requires(GATE);

        root.executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> ModdedCommandHelp.send(context.getSource(), name)));

        root.then(createTree("create"));
        root.then(createTree("+"));

        root.then(packageTree("package"));
        root.then(packageTree("pkg"));

        root.then(NativeCommandRegistration.literal("version")
                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> version(context.getSource(), null)))
                .then(NativeCommandRegistration.argument("pack", StringArgumentType.word()).suggests(IrisModdedCommands.PACK_NAMES)
                        .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> version(context.getSource(), StringArgumentType.getString(context, "pack"))))));

        root.then(NativeCommandRegistration.literal("regions")
                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> regions(context.getSource(), 500)))
                .then(NativeCommandRegistration.argument("radius", IntegerArgumentType.integer(8, 1000))
                        .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> regions(context.getSource(), IntegerArgumentType.getInteger(context, "radius"))))));

        root.then(openTree("open"));
        root.then(openTree("o"));
        root.then(NativeCommandRegistration.literal("close")
                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> close(context.getSource()))));
        root.then(NativeCommandRegistration.literal("x")
                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> close(context.getSource()))));
        root.then(NativeCommandRegistration.literal("tpstudio")
                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> tpStudio(context.getSource()))));
        root.then(NativeCommandRegistration.literal("stp")
                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> tpStudio(context.getSource()))));
        root.then(NativeCommandRegistration.literal("status")
                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> status(context.getSource()))));
        root.then(NativeCommandRegistration.literal("hotload")
                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> hotload(context.getSource()))));
        root.then(NativeCommandRegistration.literal("refresh")
                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> hotload(context.getSource()))));
        root.then(regenTree("regen"));
        root.then(regenTree("rg"));
        root.then(workspaceTree("vscode", true));
        root.then(workspaceTree("vsc", true));
        root.then(workspaceTree("update", false));
        root.then(message("importvanilla", "Vanilla tree/object/structure capture generates features in throwaway Bukkit worlds via NMS; run /iris studio importvanilla on a Bukkit server against this pack, then copy the pack folder over."));
        root.then(message("importv", "Vanilla tree/object/structure capture generates features in throwaway Bukkit worlds via NMS; run /iris studio importvanilla on a Bukkit server against this pack, then copy the pack folder over."));
        root.then(message("iv", "Vanilla tree/object/structure capture generates features in throwaway Bukkit worlds via NMS; run /iris studio importvanilla on a Bukkit server against this pack, then copy the pack folder over."));
        root.then(studioViewCommands.noiseTree("noise"));
        root.then(studioViewCommands.noiseTree("nmap"));
        root.then(studioViewCommands.mapTree("map"));
        root.then(studioViewCommands.mapTree("render"));
        root.then(studioViewCommands.imageMapTree("imagemap"));
        root.then(studioViewCommands.imageMapTree("imap"));
        root.then(message("loot", "Loot simulation opens a Bukkit chest inventory GUI; it is not available on modded servers."));
        root.then(message("profile", "Pack performance profiling is part of the Bukkit studio toolchain and is not ported to modded servers."));
        root.then(message("spawn", "Iris entity spawning uses the Bukkit entity pipeline and is not ported to modded servers."));
        root.then(message("summon", "Iris entity spawning uses the Bukkit entity pipeline and is not ported to modded servers."));
        root.then(message("objects", "The chunk object report reads Bukkit chunk data and is not ported to modded servers."));
        root.then(message("find-objects", "The chunk object report reads Bukkit chunk data and is not ported to modded servers."));

        return root;
    }

    private LiteralArgumentBuilder<NativeCommandSource> createTree(String name) {
        return NativeCommandRegistration.literal(name)
                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) ->
                        create(context.getSource(), "studio", DEFAULT_TEMPLATE)))
                .then(NativeCommandRegistration.argument("name", StringArgumentType.word())
                        .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) ->
                                create(context.getSource(), StringArgumentType.getString(context, "name"), DEFAULT_TEMPLATE)))
                        .then(NativeCommandRegistration.argument("template", StringArgumentType.word())
                                .suggests(IrisModdedCommands.PACK_NAMES)
                                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) ->
                                        create(context.getSource(),
                                                StringArgumentType.getString(context, "name"),
                                                StringArgumentType.getString(context, "template"))))));
    }

    private LiteralArgumentBuilder<NativeCommandSource> packageTree(String name) {
        return NativeCommandRegistration.literal(name)
                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> pkg(context.getSource(), null)))
                .then(NativeCommandRegistration.argument("pack", StringArgumentType.word())
                        .suggests(IrisModdedCommands.PACK_NAMES)
                        .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) ->
                                pkg(context.getSource(), StringArgumentType.getString(context, "pack")))));
    }

    public void clear() {
        transitions.clear();
        studios.clear();
    }

    private LiteralArgumentBuilder<NativeCommandSource> regenTree(String name) {
        return NativeCommandRegistration.literal(name)
                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> irisCommands.regen(context.getSource(), 0)))
                .then(NativeCommandRegistration.argument("radius", IntegerArgumentType.integer(0, 64))
                        .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> irisCommands.regen(context.getSource(), IntegerArgumentType.getInteger(context, "radius")))));
    }

    private LiteralArgumentBuilder<NativeCommandSource> openTree(String name) {
        return NativeCommandRegistration.literal(name)
                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> openHelp(context.getSource())))
                .then(NativeCommandRegistration.argument("pack", StringArgumentType.word()).suggests(IrisModdedCommands.PACK_NAMES)
                        .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> open(context.getSource(), StringArgumentType.getString(context, "pack"), 1337L)))
                        .then(NativeCommandRegistration.argument("seed", LongArgumentType.longArg())
                                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> open(context.getSource(), StringArgumentType.getString(context, "pack"), LongArgumentType.getLong(context, "seed"))))));
    }

    private int openHelp(NativeCommandSource source) {
        IrisModdedCommands.fail(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STUDIO_COMMANDS_PROVIDE_DIMENSION_PACK_IRIS_STUDIO_OPEN_PACK_SEED));
        return 0;
    }

    private LiteralArgumentBuilder<NativeCommandSource> workspaceTree(String name, boolean open) {
        return NativeCommandRegistration.literal(name)
                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> workspace(context.getSource(), null, open)))
                .then(NativeCommandRegistration.argument("pack", StringArgumentType.word()).suggests(IrisModdedCommands.PACK_NAMES)
                        .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> workspace(context.getSource(), StringArgumentType.getString(context, "pack"), open))));
    }

    private int workspace(NativeCommandSource source, String pack, boolean open) {
        File folder = resolvePack(source, pack);
        if (folder == null) {
            return 0;
        }
        File workspace;
        try {
            workspace = ModdedWorkspaceGenerator.writeWorkspace(IrisData.get(folder), folder, open);
        } catch (Exception e) {
            ModdedIrisLog.error("Iris workspace write failed for {}", folder, e);
            IrisModdedCommands.fail(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STUDIO_COMMANDS_FAILED_WRITE_WORKSPACE, MessageArgument.untrusted("value", folder.getAbsolutePath()), MessageArgument.untrusted("value2", String.valueOf(e.getMessage()))));
            return 0;
        }
        IrisModdedCommands.ok(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STUDIO_COMMANDS_WORKSPACE_REGENERATED_WITH_JSON_SCHEMAS_AUTOCOMPLETE, MessageArgument.untrusted("value", workspace.getAbsolutePath())));
        if (!open) {
            return 1;
        }
        if (!GuiHost.isAvailable() || !Desktop.isDesktopSupported()) {
            IrisModdedCommands.fail(source, studioViewCommands.guiUnavailableMessage());
            return 0;
        }
        try {
            Desktop.getDesktop().open(workspace);
        } catch (Exception e) {
            ModdedIrisLog.error("Iris workspace open failed for {}", workspace, e);
            IrisModdedCommands.fail(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STUDIO_COMMANDS_COULD_NOT_OPEN, MessageArgument.untrusted("value", workspace.getName()), MessageArgument.untrusted("value2", e.getClass().getSimpleName())));
            return 0;
        }
        IrisModdedCommands.ok(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STUDIO_COMMANDS_OPENING_YOUR_EDITOR, MessageArgument.untrusted("value", workspace.getName())));
        return 1;
    }

    private LiteralArgumentBuilder<NativeCommandSource> message(String name, String text) {
        return NativeCommandRegistration.literal(name)
                .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> {
                    IrisModdedCommands.fail(context.getSource(), text);
                    return 0;
                }))
                .then(NativeCommandRegistration.argument("args", StringArgumentType.greedyString())
                        .executes(ModdedCommandBoundary.guard((CommandContext<NativeCommandSource> context) -> {
                            IrisModdedCommands.fail(context.getSource(), text);
                            return 0;
                        })));
    }

    private File resolvePack(NativeCommandSource source, String pack) {
        String name = pack;
        if (name == null || name.isBlank()) {
            Engine engine = IrisModdedCommands.engineFor(source.world());
            if (engine == null || engine.getDimension() == null) {
                IrisModdedCommands.fail(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STUDIO_COMMANDS_THIS_DIMENSION_IS_NOT_GENERATED_BY_IRIS_SPECIFY_PACK_NAME));
                return null;
            }
            name = engine.getDimension().getLoadKey();
        }
        File folder = new File(ModdedPackCommands.packsRoot(), name);
        if (!folder.isDirectory() || !new File(folder, "dimensions").isDirectory()) {
            IrisModdedCommands.fail(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STUDIO_COMMANDS_PACK_NOT_FOUND_UNDER, MessageArgument.untrusted("name", name), MessageArgument.untrusted("value", ModdedPackCommands.packsRoot().getAbsolutePath())));
            return null;
        }
        return folder;
    }

    private String studioDimensionId(NativeProtocolPlayer player) {
        String base = STUDIO_ID_SANITIZER.matcher(player.name().toLowerCase(Locale.ROOT)).replaceAll("_");
        if (base.isBlank()) {
            base = player.id().toString().replace("-", "");
        }
        return STUDIO_NAMESPACE + ":" + STUDIO_PREFIX + base;
    }

    private String studioConsoleDimensionId() {
        return STUDIO_NAMESPACE + ":" + STUDIO_PREFIX + "console";
    }

    private int open(NativeCommandSource source, String pack, long seed) {
        if (pack == null || pack.isBlank()) {
            IrisModdedCommands.fail(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STUDIO_COMMANDS_PROVIDE_DIMENSION_PACK_IRIS_STUDIO_OPEN_PACK_SEED_2));
            return 0;
        }
        NativeProtocolPlayer player = source.player();
        UUID owner = player == null ? CONSOLE_OWNER : player.id();
        String dimensionId = player == null ? studioConsoleDimensionId() : studioDimensionId(player);
        NativeModdedServer server = source.server();
        IrisModdedCommands.ok(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STUDIO_COMMANDS_OPENING_STUDIO_SEED, MessageArgument.untrusted("pack", pack), MessageArgument.untrusted("seed", seed)));
        CompletableFuture<Void> transition = transitions.submit(
                owner,
                () -> openTransition(source, server, owner, dimensionId, pack, seed));
        reportOpenFailure(source, server, dimensionId, pack, transition);
        return 1;
    }

    private CompletableFuture<Void> openTransition(
            NativeCommandSource source,
            NativeModdedServer server,
            UUID owner,
            String dimensionId,
            String pack,
            long seed
    ) {
        CompletableFuture<Void> transition = new CompletableFuture<>();
        ModdedScheduler scheduler = ModdedEngineBootstrap.schedulerOrNull();
        if (scheduler == null) {
            transition.completeExceptionally(new IllegalStateException(
                    "Iris modded scheduler is unavailable for Studio open."));
            return transition;
        }
        scheduler.asyncIfRunning(() -> prepareStudioOpen(
                        source,
                        server,
                        owner,
                        dimensionId,
                        pack,
                        seed,
                        transition),
                () -> transition.completeExceptionally(new IllegalStateException(
                        "Iris modded scheduler rejected Studio open.")));
        return transition;
    }

    private void prepareStudioOpen(
            NativeCommandSource source,
            NativeModdedServer server,
            UUID owner,
            String dimensionId,
            String pack,
            long seed,
            CompletableFuture<Void> transition
    ) {
        FutureCompletion.handOff(transition, () -> {
            File packFolder = new File(ModdedPackCommands.packsRoot(), pack);
            if (!new File(packFolder, "dimensions/" + pack + ".json").isFile()) {
                throw new IllegalStateException("Required Studio pack '" + pack
                        + "' is not installed with dimensions/" + pack + ".json.");
            }
            IrisData data = IrisData.get(packFolder);
            IrisDimension dimension = data.getDimensionLoader().load(pack);
            if (dimension == null) {
                throw new IllegalStateException("Studio pack '" + pack
                        + "' has no dimensions/" + pack + ".json definition.");
            }
            ModdedWorkspaceGenerator.writeWorkspace(data, packFolder, true);
            server.execute(() -> executeStudioOpen(
                    source,
                    server,
                    owner,
                    dimensionId,
                    pack,
                    seed,
                    transition));
        });
    }

    private void executeStudioOpen(
            NativeCommandSource source,
            NativeModdedServer server,
            UUID owner,
            String dimensionId,
            String pack,
            long seed,
            CompletableFuture<Void> transition
    ) {
        ModdedDimensionManager.Handle handle = null;
        try {
            replaceExistingStudio(server, owner, dimensionId);
            handle = ModdedDimensionManager.createTransientStudio(server, dimensionId, pack, pack, seed);
            studios.put(owner, dimensionId);
            if (owner.equals(CONSOLE_OWNER)) {
                completeConsoleOpen(source, dimensionId, pack, seed, handle);
                transition.complete(null);
                return;
            }
            NativeProtocolPlayer player = server.player(owner);
            if (player == null) {
                throw new IllegalStateException("Studio owner disconnected before teleport.");
            }
            NativeWorld studio = handle.level();
            Engine engine = IrisModdedCommands.engineFor(studio);
            if (engine == null) {
                throw new IllegalStateException("Studio engine is unavailable for " + dimensionId + ".");
            }
            int surfaceY = engine.getMinHeight() + engine.getHeight(8, 8, false) + 2;
            CompletableFuture<Boolean> teleport = NativeWorldTeleport.teleport(player,
                    new NativeWorldTeleport.Destination(server, studio, 8.5D, surfaceY, 8.5D, 0L));
            teleport.whenComplete((success, failure) -> server.execute(() -> {
                if (transition.isDone()) {
                    return;
                }
                if (failure != null) {
                    transition.completeExceptionally(failure);
                    return;
                }
                if (!Boolean.TRUE.equals(success)) {
                    transition.completeExceptionally(new IllegalStateException(
                            "Studio native teleport did not complete successfully."));
                    return;
                }
                IrisModdedCommands.ok(source, IrisLanguage.plain(
                        ModdedCommandMessages.MODDED_STUDIO_COMMANDS_STUDIO_OPEN_NOW_RUNS_SEED_USE_IRIS_STUDIO_CLOSE_WHEN,
                        MessageArgument.untrusted("dimensionId", dimensionId),
                        MessageArgument.untrusted("pack", pack),
                        MessageArgument.untrusted("seed", seed)));
                transition.complete(null);
            }));
        } catch (Throwable failure) {
            transition.completeExceptionally(failure);
            if (handle != null && transition.isCompletedExceptionally()) {
                cleanupFailedOpen(server, owner, dimensionId, failure);
            }
        }
    }

    private void replaceExistingStudio(NativeModdedServer server, UUID owner, String dimensionId) {
        if (ModdedDimensionManager.level(server, dimensionId) != null
                || ModdedDimensionManager.handle(dimensionId) != null) {
            ModdedDimensionManager.remove(server, dimensionId, true);
        }
        studios.remove(owner, dimensionId);
    }

    private void cleanupFailedOpen(
            NativeModdedServer server,
            UUID owner,
            String dimensionId,
            Throwable failure
    ) {
        Throwable cleanupFailure = CleanupFailures.run(null, () -> {
            ModdedDimensionManager.remove(server, dimensionId, true);
            studios.remove(owner, dimensionId);
        });
        if (cleanupFailure == null) {
            return;
        }
        CleanupFailures.append(failure, cleanupFailure);
        ModdedIrisLog.error("Iris failed to clean up Studio '{}' after open failure", dimensionId, cleanupFailure);
    }

    private void completeConsoleOpen(
            NativeCommandSource source,
            String dimensionId,
            String pack,
            long seed,
            ModdedDimensionManager.Handle handle
    ) {
        NativeWorld studio = handle.level();
        Engine engine = IrisModdedCommands.engineFor(studio);
        int surface = engine == null
                ? studio.minHeight() + 1
                : engine.getMinHeight() + engine.getHeight(8, 8, false) + 2;
        surface = Math.max(studio.minHeight() + 1, Math.min(studio.maxHeight() - 2, surface));
        IrisModdedCommands.ok(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STUDIO_COMMANDS_CONSOLE_STUDIO_OPEN_NOW_RUNS_SEED_TRANSIENT_NOT_WRITTEN_IRIS, MessageArgument.untrusted("dimensionId", dimensionId), MessageArgument.untrusted("pack", pack), MessageArgument.untrusted("seed", seed)));
        IrisModdedCommands.ok(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STUDIO_COMMANDS_ENTER_IT_WITH_EXECUTE_RUN_TP_S_8_5_8, MessageArgument.untrusted("dimensionId", dimensionId), MessageArgument.untrusted("surface", surface)));
        IrisModdedCommands.ok(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STUDIO_COMMANDS_PREGEN_IT_WITH_IRIS_PREGEN_START_RADIUS, MessageArgument.untrusted("dimensionId", dimensionId)));
        IrisModdedCommands.ok(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STUDIO_COMMANDS_REMOVE_IT_WITH_IRIS_STUDIO_CLOSE));
    }

    private void reportOpenFailure(
            NativeCommandSource source,
            NativeModdedServer server,
            String dimensionId,
            String pack,
            CompletableFuture<Void> transition
    ) {
        transition.whenComplete((ignored, failure) -> {
            if (failure == null) {
                return;
            }
            Throwable cause = unwrapFailure(failure);
            ModdedIrisLog.error("Iris Studio open failed for '{}' ({})", dimensionId, pack, cause);
            server.execute(() -> IrisModdedCommands.fail(source, IrisLanguage.plain(
                    ModdedCommandMessages.MODDED_STUDIO_COMMANDS_STUDIO_OPEN_FAILED,
                    MessageArgument.untrusted("value", cause.getClass().getSimpleName()),
                    MessageArgument.trusted("errorMessage", IrisLanguage.errorDetail(cause)))));
        });
    }

    private int close(NativeCommandSource source) {
        NativeProtocolPlayer player = source.player();
        NativeModdedServer server = source.server();
        UUID owner = player == null ? CONSOLE_OWNER : player.id();
        transitions.submit(owner, () -> closeTransition(source, server, owner));
        return 1;
    }

    private CompletableFuture<Void> closeTransition(
            NativeCommandSource source,
            NativeModdedServer server,
            UUID owner
    ) {
        CompletableFuture<Void> transition = new CompletableFuture<>();
        server.execute(() -> {
            String dimensionId = studios.get(owner);
            if (dimensionId == null) {
                IrisModdedCommands.fail(source, IrisLanguage.plain(
                        ModdedCommandMessages.MODDED_STUDIO_COMMANDS_YOU_DO_NOT_HAVE_OPEN_STUDIO_USE_IRIS_STUDIO_OPEN));
                transition.complete(null);
                return;
            }
            try {
                ModdedDimensionManager.remove(server, dimensionId, true);
                studios.remove(owner, dimensionId);
                IrisModdedCommands.ok(source, IrisLanguage.plain(
                        ModdedCommandMessages.MODDED_STUDIO_COMMANDS_STUDIO_CLOSED_WAS_EVACUATED_UNLOADED_ITS_REGION_DATA_DELETED,
                        MessageArgument.untrusted("dimensionId", dimensionId)));
                transition.complete(null);
            } catch (Throwable failure) {
                ModdedIrisLog.error("Iris Studio close failed for {}", dimensionId, failure);
                IrisModdedCommands.fail(source, IrisLanguage.plain(
                        ModdedCommandMessages.MODDED_STUDIO_COMMANDS_STUDIO_CLOSE_FAILED,
                        MessageArgument.untrusted("value", failure.getClass().getSimpleName()),
                        MessageArgument.trusted("errorMessage", IrisLanguage.errorDetail(failure))));
                transition.completeExceptionally(failure);
            }
        });
        return transition;
    }

    private int hotload(NativeCommandSource source) {
        NativeProtocolPlayer player = source.player();
        NativeModdedServer server = source.server();
        UUID owner = player == null ? CONSOLE_OWNER : player.id();
        UUID audience = source.playerId();
        Executor feedback = task -> server.execute(() -> LanguageAudience.run(audience, task));
        CompletableFuture<Void> transition = transitions.submit(owner, () -> hotloadTransition(source, owner, feedback));
        transition.whenComplete((ignored, failure) -> {
            if (failure == null) {
                return;
            }
            Throwable cause = unwrapFailure(failure);
            ModdedIrisLog.error("Iris Studio hotload command failed", cause);
            feedback.execute(() -> IrisModdedCommands.fail(source, IrisLanguage.plain(
                    ModdedCommandMessages.MODDED_STUDIO_COMMANDS_STUDIO_HOTLOAD_FAILED,
                    MessageArgument.trusted("errorMessage", IrisLanguage.errorDetail(cause)))));
        });
        return 1;
    }

    private CompletableFuture<Void> hotloadTransition(
            NativeCommandSource source,
            UUID owner,
            Executor feedback
    ) {
        return CompletableFuture.supplyAsync(() -> hotloadStudio(source, owner, feedback), feedback)
                .thenCompose(request -> request);
    }

    private CompletableFuture<Void> hotloadStudio(
            NativeCommandSource source,
            UUID owner,
            Executor feedback
    ) {
        String dimensionId = studios.get(owner);
        if (dimensionId == null) {
            IrisModdedCommands.fail(source, IrisLanguage.plain(
                    ModdedCommandMessages.MODDED_STUDIO_COMMANDS_YOU_DO_NOT_HAVE_OPEN_STUDIO_USE_IRIS_STUDIO_OPEN));
            return CompletableFuture.completedFuture(null);
        }
        NativeWorld studio = ModdedDimensionManager.level(source.server(), dimensionId);
        if (studio == null) {
            studios.remove(owner, dimensionId);
            IrisModdedCommands.fail(source, IrisLanguage.plain(
                    ModdedCommandMessages.MODDED_STUDIO_COMMANDS_YOUR_STUDIO_DIMENSION_IS_NO_LONGER_LOADED_USE_IRIS_STUDIO));
            return CompletableFuture.completedFuture(null);
        }
        Engine engine = IrisModdedCommands.engineFor(studio);
        ModdedStudioHotloadService service = ModdedEngineBootstrap.services().service(ModdedStudioHotloadService.class);
        if (engine == null || service == null) {
            throw new IllegalStateException("The Studio engine or hotload service is unavailable.");
        }
        return service.requestHotload(dimensionId, engine)
                .thenAcceptAsync(completed -> sendHotloadResult(source, completed), feedback);
    }

    private void sendHotloadResult(NativeCommandSource source, boolean completed) {
        if (completed) {
            IrisModdedCommands.ok(source, IrisLanguage.plain(
                    ModdedCommandMessages.MODDED_STUDIO_COMMANDS_STUDIO_HOTLOAD_COMPLETE));
        } else {
            IrisModdedCommands.fail(source, IrisLanguage.plain(
                    ModdedCommandMessages.MODDED_STUDIO_COMMANDS_STUDIO_HOTLOAD_BUSY));
        }
    }

    private int status(NativeCommandSource source) {
        NativeModdedServer server = source.server();
        List<ModdedDimensionManager.Handle> handles = ModdedDimensionManager.handles();
        List<ModdedDimensionManager.Handle> studios = new ArrayList<>();
        for (ModdedDimensionManager.Handle handle : handles) {
            if (handle.dimensionId().startsWith(STUDIO_NAMESPACE + ":" + STUDIO_PREFIX) && ModdedDimensionManager.level(server, handle.dimensionId()) != null) {
                studios.add(handle);
            }
        }
        if (studios.isEmpty()) {
            IrisModdedCommands.ok(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STUDIO_COMMANDS_NO_STUDIO_DIMENSIONS_ARE_CURRENTLY_OPEN));
            return 1;
        }
        IrisModdedCommands.ok(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STUDIO_COMMANDS_ACTIVE_STUDIO_DIMENSION_S, MessageArgument.untrusted("value", studios.size())));
        for (ModdedDimensionManager.Handle handle : studios) {
            UUID owner = ownerOf(handle.dimensionId());
            String ownerName = owner == null ? "unclaimed" : ownerName(server, owner);
            IrisModdedCommands.ok(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STUDIO_COMMANDS_PACK_SEED_OWNER, MessageArgument.untrusted("value", handle.dimensionId()), MessageArgument.untrusted("value2", handle.pack()), MessageArgument.untrusted("value3", handle.seed()), MessageArgument.untrusted("ownerName", ownerName)));
        }
        return 1;
    }

    private UUID ownerOf(String dimensionId) {
        for (Map.Entry<UUID, String> entry : studios.entrySet()) {
            if (entry.getValue().equals(dimensionId)) {
                return entry.getKey();
            }
        }
        return null;
    }

    private String ownerName(NativeModdedServer server, UUID owner) {
        if (owner.equals(CONSOLE_OWNER)) {
            return "console";
        }
        NativeProtocolPlayer player = server.player(owner);
        return player == null ? owner.toString() : player.name();
    }

    private int tpStudio(NativeCommandSource source) {
        NativeProtocolPlayer player = source.player();
        if (player == null) {
            IrisModdedCommands.fail(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STUDIO_COMMANDS_THIS_COMMAND_CAN_ONLY_BE_USED_BY_PLAYERS));
            return 0;
        }
        NativeModdedServer server = source.server();
        UUID owner = player.id();
        CompletableFuture<Void> transition = transitions.submit(
                owner,
                () -> teleportToStudio(source, server, owner));
        reportTeleportFailure(source, server, transition);
        return 1;
    }

    private CompletableFuture<Void> teleportToStudio(
            NativeCommandSource source,
            NativeModdedServer server,
            UUID owner
    ) {
        CompletableFuture<Void> transition = new CompletableFuture<>();
        server.execute(() -> {
            if (transition.isDone()) {
                return;
            }
            String dimensionId = studios.get(owner);
            if (dimensionId == null) {
                IrisModdedCommands.fail(source, IrisLanguage.plain(
                        ModdedCommandMessages.MODDED_STUDIO_COMMANDS_YOU_DO_NOT_HAVE_OPEN_STUDIO_USE_IRIS_STUDIO_OPEN_2));
                transition.complete(null);
                return;
            }
            NativeWorld studio = ModdedDimensionManager.level(server, dimensionId);
            if (studio == null) {
                studios.remove(owner, dimensionId);
                IrisModdedCommands.fail(source, IrisLanguage.plain(
                        ModdedCommandMessages.MODDED_STUDIO_COMMANDS_YOUR_STUDIO_DIMENSION_IS_NO_LONGER_LOADED_USE_IRIS_STUDIO));
                transition.complete(null);
                return;
            }
            NativeProtocolPlayer activePlayer = server.player(owner);
            Engine engine = IrisModdedCommands.engineFor(studio);
            if (activePlayer == null || engine == null) {
                transition.completeExceptionally(new IllegalStateException(
                        "Studio player or engine is unavailable for teleport."));
                return;
            }
            int surfaceY = engine.getMinHeight() + engine.getHeight(8, 8, false) + 2;
            CompletableFuture<Boolean> teleport = NativeWorldTeleport.teleport(activePlayer,
                    new NativeWorldTeleport.Destination(server, studio, 8.5D, surfaceY, 8.5D, 0L));
            teleport.whenComplete((success, failure) -> server.execute(() -> {
                if (transition.isDone()) {
                    return;
                }
                if (failure != null) {
                    transition.completeExceptionally(failure);
                    return;
                }
                if (!Boolean.TRUE.equals(success)) {
                    transition.completeExceptionally(new IllegalStateException(
                            "Studio native teleport did not complete successfully."));
                    return;
                }
                IrisModdedCommands.ok(source, IrisLanguage.plain(
                        ModdedCommandMessages.MODDED_STUDIO_COMMANDS_TELEPORTED_YOUR_STUDIO,
                        MessageArgument.untrusted("dimensionId", dimensionId)));
                transition.complete(null);
            }));
        });
        return transition;
    }

    private void reportTeleportFailure(
            NativeCommandSource source,
            NativeModdedServer server,
            CompletableFuture<Void> transition
    ) {
        transition.whenComplete((ignored, failure) -> {
            if (failure == null) {
                return;
            }
            Throwable cause = unwrapFailure(failure);
            ModdedIrisLog.error("Iris Studio teleport failed", cause);
            server.execute(() -> IrisModdedCommands.fail(source, IrisLanguage.plain(
                    ModdedCommandMessages.MODDED_STUDIO_COMMANDS_STUDIO_OPEN_FAILED,
                    MessageArgument.untrusted("value", cause.getClass().getSimpleName()),
                    MessageArgument.trusted("errorMessage", IrisLanguage.errorDetail(cause)))));
        });
    }

    private Throwable unwrapFailure(Throwable failure) {
        Throwable cause = failure;
        while (cause instanceof CompletionException && cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause;
    }

    private int version(NativeCommandSource source, String pack) {
        File folder = resolvePack(source, pack);
        if (folder == null) {
            return 0;
        }
        IrisData data = IrisData.get(folder);
        IrisDimension dimension = data.getDimensionLoader().load(folder.getName());
        if (dimension == null) {
            IrisModdedCommands.fail(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STUDIO_COMMANDS_PACK_HAS_NO_DIMENSIONS_JSON_2, MessageArgument.untrusted("value", folder.getName()), MessageArgument.untrusted("value2", folder.getName())));
            return 0;
        }
        IrisModdedCommands.ok(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STUDIO_COMMANDS_PACK_HAS_VERSION, MessageArgument.untrusted("value", dimension.getName()), MessageArgument.untrusted("value2", dimension.getVersion())));
        return 1;
    }

    private int create(NativeCommandSource source, String nameRaw, String template) {
        String name = nameRaw.toLowerCase(Locale.ROOT);
        if (!PROJECT_NAME.matcher(name).matches()) {
            IrisModdedCommands.fail(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STUDIO_COMMANDS_INVALID_PROJECT_NAME_ALLOWED_Z_0_9, MessageArgument.untrusted("nameRaw", nameRaw)));
            return 0;
        }
        File packsRoot = ModdedPackCommands.packsRoot();
        File target = new File(packsRoot, name);
        if (target.exists()) {
            IrisModdedCommands.fail(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STUDIO_COMMANDS_PACK_ALREADY_EXISTS_AT, MessageArgument.untrusted("name", name), MessageArgument.untrusted("value", target.getAbsolutePath())));
            return 0;
        }
        NativeModdedServer server = source.server();
        IrisModdedCommands.ok(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STUDIO_COMMANDS_CREATING_PROJECT_FROM_TEMPLATE, MessageArgument.untrusted("name", name), MessageArgument.untrusted("template", template)));
        Thread thread = new Thread(() -> {
            try {
                File templateFolder = new File(packsRoot, template);
                if (!new File(templateFolder, "dimensions/" + template + ".json").isFile()) {
                    server.execute(() -> IrisModdedCommands.fail(source, IrisLanguage.plain(
                            ModdedCommandMessages.MODDED_STUDIO_COMMANDS_REQUIRED_PACK_IS_NOT_INSTALLED_INSTALL_THEN_RESTART,
                            MessageArgument.untrusted("pack", template))));
                    return;
                }
                IrisProjectCopier.copyProject(templateFolder, target, template, name);
                try {
                    ModdedWorkspaceGenerator.writeWorkspace(IrisData.get(target), target);
                } catch (IOException e) {
                    ModdedIrisLog.error("Iris studio create workspace generation failed for {}", name, e);
                }
                server.execute(() -> {
                    IrisModdedCommands.ok(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STUDIO_COMMANDS_CREATED_PROJECT_AT, MessageArgument.untrusted("name", name), MessageArgument.untrusted("value", target.getAbsolutePath())));
                    IrisModdedCommands.ok(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STUDIO_COMMANDS_EDIT_DIMENSIONS_JSON_REST_PACK_VSCODE_WORKSPACE_WITH_JSON_SCHEMA, MessageArgument.untrusted("name", name)));
                });
            } catch (Exception e) {
                ModdedIrisLog.error("Iris studio create failed for {}", name, e);
                server.execute(() -> IrisModdedCommands.fail(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STUDIO_COMMANDS_PROJECT_CREATION_FAILED, MessageArgument.untrusted("value", e.getClass().getSimpleName()), MessageArgument.trusted("errorMessage", IrisLanguage.errorDetail(e)))));
            }
        }, "Iris Studio Create");
        thread.setDaemon(true);
        thread.start();
        return 1;
    }

    private int pkg(NativeCommandSource source, String pack) {
        File folder = resolvePack(source, pack);
        if (folder == null) {
            return 0;
        }
        NativeModdedServer server = source.server();
        String dimKey = folder.getName();
        IrisModdedCommands.ok(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STUDIO_COMMANDS_PACKAGING_DIMENSION, MessageArgument.untrusted("dimKey", dimKey)));
        Thread thread = new Thread(() -> {
            try {
                File exports = ModdedEngineBootstrap.loader().configDir().resolve("irisworldgen").resolve("exports").toFile();
                File result = ModdedStudioPackageCompiler.compilePackage(folder, dimKey, exports);
                server.execute(() -> IrisModdedCommands.ok(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STUDIO_COMMANDS_PACKAGE_COMPILED, MessageArgument.untrusted("value", result.getAbsolutePath()))));
            } catch (Exception e) {
                ModdedIrisLog.error("Iris package failed for {}", dimKey, e);
                server.execute(() -> IrisModdedCommands.fail(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STUDIO_COMMANDS_PACKAGING_FAILED, MessageArgument.untrusted("value", e.getClass().getSimpleName()), MessageArgument.trusted("errorMessage", IrisLanguage.errorDetail(e)))));
            }
        }, "Iris Studio Package");
        thread.setDaemon(true);
        thread.start();
        return 1;
    }

    private int regions(NativeCommandSource source, int radius) {
        NativeProtocolPlayer player = source.player();
        if (player == null) {
            IrisModdedCommands.fail(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STUDIO_COMMANDS_THIS_COMMAND_CAN_ONLY_BE_USED_BY_PLAYERS_SAMPLING_IS));
            return 0;
        }
        Engine engine = IrisModdedCommands.engineFor(source.world());
        if (engine == null) {
            IrisModdedCommands.fail(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STUDIO_COMMANDS_THIS_DIMENSION_IS_NOT_GENERATED_BY_IRIS));
            return 0;
        }
        NativeModdedServer server = source.server();
        int blockX = player.blockX();
        int blockZ = player.blockZ();
        IrisModdedCommands.ok(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STUDIO_COMMANDS_SAMPLING_REGION_DISTRIBUTION_X_CHUNKS_AROUND_YOU, MessageArgument.untrusted("value", (radius * 2)), MessageArgument.untrusted("value2", (radius * 2))));
        Thread thread = new Thread(() -> {
            try {
                int diameter = radius * 2;
                int totalTasks = diameter * diameter;
                KMap<String, AtomicInteger> counts = new KMap<>();
                engine.getDimension().getRegions().forEach((String key) -> counts.put(key, new AtomicInteger(0)));
                // finally-scoped: a throw mid-scan previously leaked the sampler's whole
                // ForkJoinPool (close() is the only thing that shuts it down).
                MultiBurst burst = new MultiBurst("Region Sampler");
                try {
                    BurstExecutor executor = burst.burst(totalTasks);
                    new Spiraler(diameter, diameter, (int x, int z) -> executor.queue(() -> {
                        IrisRegion region = engine.getRegion((x << 4) + 8, (z << 4) + 8);
                        counts.computeIfAbsent(region.getLoadKey(), (String key) -> new AtomicInteger(0)).incrementAndGet();
                    })).setOffset(blockX >> 4, blockZ >> 4).drain();
                    executor.complete();
                } finally {
                    burst.close();
                }
                server.execute(() -> counts.forEach((String key, AtomicInteger count) -> {
                    IrisRegion region = engine.getData().getRegionLoader().load(key);
                    String rarity = region == null ? "?" : String.valueOf(region.getRarity());
                    IrisModdedCommands.ok(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STUDIO_COMMANDS_RARITY, MessageArgument.untrusted("key", key), MessageArgument.untrusted("rarity", rarity), MessageArgument.untrusted("value", Form.f((double) count.get() / totalTasks * 100, 2))));
                }));
            } catch (Exception e) {
                ModdedIrisLog.error("Iris region sampling failed", e);
                server.execute(() -> IrisModdedCommands.fail(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STUDIO_COMMANDS_REGION_SAMPLING_FAILED, MessageArgument.untrusted("value", e.getClass().getSimpleName()))));
            }
        }, "Iris Region Sampler");
        thread.setDaemon(true);
        thread.start();
        return 1;
    }

}
