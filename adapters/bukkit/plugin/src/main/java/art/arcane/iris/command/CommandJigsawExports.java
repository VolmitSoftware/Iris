package art.arcane.iris.command;

import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.studio.jigsaw.JigsawStudioService;
import art.arcane.iris.structure.export.VanillaJigsawDatapackExporter;
import art.arcane.iris.structure.export.VanillaJigsawExportDiagnostic;
import art.arcane.iris.pack.datapack.export.DatapackExportDestinations;
import art.arcane.iris.structure.export.VanillaJigsawExportRequest;
import art.arcane.iris.structure.export.VanillaJigsawExportResult;
import art.arcane.iris.localization.LegacyChatColor;
import art.arcane.iris.platform.bukkit.plugin.VolmitSender;
import art.arcane.iris.world.task.Scheduler;
import org.bukkit.entity.Player;

import java.nio.file.Path;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

final class CommandJigsawExports {
    private static final Set<UUID> EXPORTING_PLAYERS = ConcurrentHashMap.newKeySet();

    private CommandJigsawExports() {
    }

    static String exportStartError(JigsawStudioService.ExportStart exportStart) {
        Objects.requireNonNull(exportStart, "Jigsaw Studio export start status");
        return switch (exportStart) {
            case NOT_ACTIVE -> "The active Jigsaw Studio is no longer available.";
            case NOT_OWNER -> "Only the Jigsaw Studio owner can export this project.";
            case DIRTY -> "Wait for the pending autosave or discard the edits before exporting the on-disk graph.";
            case CLOSING -> "The active Jigsaw Studio is closing and cannot be exported.";
            case SAVE_IN_PROGRESS -> "Wait for the current Jigsaw Studio save to finish before exporting.";
            case OPERATION_IN_PROGRESS -> "Wait for the current Jigsaw Studio operation to finish before exporting.";
            case IN_PROGRESS -> "A Jigsaw Studio export is already in progress.";
            case STARTED -> throw new IllegalArgumentException("STARTED is not an export failure");
        };
    }

    static boolean beginExport(UUID playerId, Path destination) {
        Objects.requireNonNull(playerId);
        Objects.requireNonNull(destination);
        if (!EXPORTING_PLAYERS.add(playerId)) {
            return false;
        }
        if (DatapackExportDestinations.claim(destination)) {
            return true;
        }
        EXPORTING_PLAYERS.remove(playerId);
        return false;
    }

    static void finishExport(UUID playerId, Path destination) {
        EXPORTING_PLAYERS.remove(Objects.requireNonNull(playerId));
        DatapackExportDestinations.release(destination);
    }

    static void runExport(ExportOperation operation) {
        VanillaJigsawExportResult result = null;
        Throwable failure = null;
        try {
            result = new VanillaJigsawDatapackExporter(IrisPlatforms.live()).export(operation.request());
        } catch (Throwable throwable) {
            failure = throwable;
            IrisLogging.reportError("Vanilla Jigsaw export failed for '" + operation.structureKey() + "'.", throwable);
        } finally {
            operation.lease().release();
        }
        VanillaJigsawExportResult completedResult = result;
        Throwable completedFailure = failure;
        Runnable response = () -> reportExport(operation, completedResult, completedFailure);
        Scheduler.runEntity(operation.player(), response);
    }

    private static void reportExport(
            ExportOperation operation,
            VanillaJigsawExportResult result,
            Throwable failure
    ) {
        if (failure != null || result == null) {
            operation.sender().sendMessage(LegacyChatColor.RED + "Background vanilla export for '"
                    + operation.structureKey() + "' failed: "
                    + (failure == null ? "no result" : failure.getMessage()));
            return;
        }
        for (VanillaJigsawExportDiagnostic diagnostic : result.diagnostics()) {
            LegacyChatColor color = diagnostic.isBlocking() ? LegacyChatColor.RED : LegacyChatColor.YELLOW;
            operation.sender().sendMessage(color.toString() + diagnostic.code() + ": " + diagnostic.message());
        }
        CommandJigsaw.ActiveContext current = CommandJigsaw.active(operation.player());
        boolean sameSession = current != null
                && current.request().requestId().equals(operation.requestId());
        String contextLabel = sameSession ? "Vanilla export" : "Background vanilla export for '"
                + operation.structureKey() + "'";
        operation.sender().sendMessage((result.isSuccess() ? LegacyChatColor.GREEN : LegacyChatColor.RED) + contextLabel + " "
                + result.status() + ": " + result.output());
    }

    record ExportOperation(
            Player player,
            VolmitSender sender,
            UUID requestId,
            String structureKey,
            VanillaJigsawExportRequest request,
            ExportLease lease
    ) {
    }

    static final class ExportLease {
        private final Runnable release;
        private final AtomicBoolean released;

        ExportLease(Runnable release) {
            this.release = Objects.requireNonNull(release, "Jigsaw export lease release action");
            this.released = new AtomicBoolean();
        }

        void release() {
            if (released.compareAndSet(false, true)) {
                release.run();
            }
        }
    }
}
