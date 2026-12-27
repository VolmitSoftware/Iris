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

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.modded.ModdedDimensionCreations;
import art.arcane.iris.modded.ModdedDimensionManager;
import art.arcane.iris.modded.ModdedIrisLog;
import art.arcane.iris.modded.ModdedScheduler;
import art.arcane.iris.modded.localization.ModdedCommandMessages;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.world.runtime.EntryArea;
import art.arcane.iris.world.runtime.EntryTerrain;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeCommandSource;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeModdedServer;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeProtocolPlayer;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeWorldTeleport;
import art.arcane.volmlib.nativelib.terrain.NativeWorld;
import art.arcane.volmlib.util.localization.LanguageAudience;
import art.arcane.volmlib.util.localization.MessageArgument;

import java.io.File;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** Opens one studio, from the command to its owner standing in it. Only short steps run on the server thread. */
final class ModdedStudioOpening {
    private static final int ENTRY_X = 8;
    private static final int ENTRY_Z = 8;

    private final Request request;
    private final ModdedScheduler scheduler;
    private final Map<UUID, String> studios;
    private final ModdedStudioProgressBar progress;
    private final CompletableFuture<Void> opened = new CompletableFuture<>();

    ModdedStudioOpening(Request request, ModdedScheduler scheduler, Map<UUID, String> studios) {
        this.request = request;
        this.scheduler = scheduler;
        this.studios = studios;
        this.progress = new ModdedStudioProgressBar(request.source(), scheduler);
    }

    CompletableFuture<Void> open() {
        onServer(progress::show);
        opened.whenComplete((Void ignored, Throwable failure) -> request.server().execute(progress::close));
        offServer(this::requirePack);
        return opened;
    }

    private void requirePack() {
        String pack = request.pack();
        File packFolder = new File(ModdedPackCommands.packsRoot(), pack);
        if (!new File(packFolder, "dimensions/" + pack + ".json").isFile()) {
            throw new IllegalStateException("Required Studio pack '" + pack
                    + "' is not installed with dimensions/" + pack + ".json.");
        }
        IrisDimension dimension = IrisData.get(packFolder).getDimensionLoader().load(pack);
        if (dimension == null) {
            throw new IllegalStateException("Studio pack '" + pack
                    + "' has no dimensions/" + pack + ".json definition.");
        }
        onServer(this::createDimension);
    }

    private void createDimension() {
        String dimensionId = request.dimensionId();
        if (ModdedDimensionManager.level(request.server(), dimensionId) != null
                || ModdedDimensionManager.handle(dimensionId) != null) {
            ModdedDimensionManager.remove(request.server(), dimensionId, true);
        }
        studios.remove(request.owner(), dimensionId);
        ModdedDimensionCreations.createStudio(request.server(), dimensionId, request.pack(), request.seed(), progress::stage)
                .whenComplete((Void ignored, Throwable failure) -> {
                    if (failure != null) {
                        opened.completeExceptionally(failure);
                        return;
                    }
                    onServer(this::enterDimension);
                });
    }

    private void enterDimension() {
        studios.put(request.owner(), request.dimensionId());
        NativeWorld studio = ModdedDimensionManager.level(request.server(), request.dimensionId());
        offServer(() -> cleanUpOnFailure(() -> prepareEntry(studio)));
    }

    private void prepareEntry(NativeWorld studio) {
        Engine engine = IrisModdedCommands.engineFor(studio);
        if (engine == null) {
            throw new IllegalStateException("Studio engine is unavailable for " + request.dimensionId() + ".");
        }
        if (request.source().playerId() == null) {
            int surfaceY = surfaceY(engine);
            onServer(() -> reportConsoleStudio(studio, surfaceY));
            return;
        }
        EntryArea area = EntryArea.seenFrom(ENTRY_X, ENTRY_Z);
        progress.entry(EntryTerrain.prepare(engine, area));
        int surfaceY = surfaceY(engine);
        onServer(() -> cleanUpOnFailure(() -> teleport(studio, surfaceY, area)));
    }

    private static int surfaceY(Engine engine) {
        return engine.getMinHeight() + engine.getHeight(ENTRY_X, ENTRY_Z, false) + 2;
    }

    private void teleport(NativeWorld studio, int surfaceY, EntryArea area) {
        NativeProtocolPlayer player = request.server().player(request.owner());
        if (player == null) {
            throw new IllegalStateException("Studio owner disconnected before teleport.");
        }
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(EntryTerrain.TIMEOUT_SECONDS);
        NativeWorldTeleport.teleport(player, new NativeWorldTeleport.Destination(request.server(), studio,
                        ENTRY_X + 0.5D, surfaceY, ENTRY_Z + 0.5D, deadline), area.finishedAround())
                .whenComplete((Boolean success, Throwable failure) -> onServer(() -> arrived(success, failure)));
    }

    private void arrived(Boolean success, Throwable failure) {
        if (failure != null) {
            opened.completeExceptionally(failure);
            return;
        }
        if (!Boolean.TRUE.equals(success)) {
            throw new IllegalStateException("Studio native teleport did not complete successfully.");
        }
        IrisModdedCommands.ok(request.source(), IrisLanguage.plain(
                ModdedCommandMessages.MODDED_STUDIO_COMMANDS_STUDIO_OPEN_NOW_RUNS_SEED_USE_IRIS_STUDIO_CLOSE_WHEN,
                MessageArgument.untrusted("dimensionId", request.dimensionId()),
                MessageArgument.untrusted("pack", request.pack()),
                MessageArgument.untrusted("seed", request.seed())));
        opened.complete(null);
    }

    private void reportConsoleStudio(NativeWorld studio, int surfaceY) {
        NativeCommandSource source = request.source();
        String dimensionId = request.dimensionId();
        int surface = Math.max(studio.minHeight() + 1, Math.min(studio.maxHeight() - 2, surfaceY));
        IrisModdedCommands.ok(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STUDIO_COMMANDS_CONSOLE_STUDIO_OPEN_NOW_RUNS_SEED_TRANSIENT_NOT_WRITTEN_IRIS, MessageArgument.untrusted("dimensionId", dimensionId), MessageArgument.untrusted("pack", request.pack()), MessageArgument.untrusted("seed", request.seed())));
        IrisModdedCommands.ok(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STUDIO_COMMANDS_ENTER_IT_WITH_EXECUTE_RUN_TP_S_8_5_8, MessageArgument.untrusted("dimensionId", dimensionId), MessageArgument.untrusted("surface", surface)));
        IrisModdedCommands.ok(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STUDIO_COMMANDS_PREGEN_IT_WITH_IRIS_PREGEN_START_RADIUS, MessageArgument.untrusted("dimensionId", dimensionId)));
        IrisModdedCommands.ok(source, IrisLanguage.plain(ModdedCommandMessages.MODDED_STUDIO_COMMANDS_REMOVE_IT_WITH_IRIS_STUDIO_CLOSE));
        opened.complete(null);
    }

    /** A studio nobody could enter goes away again. After a failed teleport it stays: its owner can try once more. */
    private void cleanUpOnFailure(Runnable step) {
        try {
            step.run();
        } catch (Throwable failure) {
            request.server().execute(() -> {
                cleanUp(failure);
                opened.completeExceptionally(failure);
            });
        }
    }

    private void cleanUp(Throwable failure) {
        try {
            ModdedDimensionManager.remove(request.server(), request.dimensionId(), true);
            studios.remove(request.owner(), request.dimensionId());
        } catch (Throwable cleanupFailure) {
            failure.addSuppressed(cleanupFailure);
            ModdedIrisLog.error("Iris failed to clean up Studio '{}' after open failure",
                    request.dimensionId(), cleanupFailure);
        }
    }

    private void onServer(Runnable step) {
        request.server().execute(() -> attempt(step));
    }

    private void offServer(Runnable step) {
        scheduler.asyncIfRunning(() -> attempt(step), () -> opened.completeExceptionally(new IllegalStateException(
                "Iris modded scheduler rejected Studio open.")));
    }

    private void attempt(Runnable step) {
        try {
            LanguageAudience.run(request.source().playerId(), step);
        } catch (Throwable failure) {
            opened.completeExceptionally(failure);
        }
    }

    record Request(
            NativeCommandSource source,
            NativeModdedServer server,
            UUID owner,
            String dimensionId,
            String pack,
            long seed
    ) {
    }
}
