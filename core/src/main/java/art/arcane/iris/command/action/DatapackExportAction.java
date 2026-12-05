package art.arcane.iris.command.action;

import art.arcane.iris.localization.DirectorCommandMessages;
import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.pack.datapack.DataVersion;
import art.arcane.iris.pack.datapack.export.DatapackExportDestinations;
import art.arcane.iris.pack.datapack.export.WorldgenExportMode;
import art.arcane.iris.pack.datapack.export.WorldgenExportProgress;
import art.arcane.iris.pack.datapack.export.WorldgenExportRequest;
import art.arcane.iris.pack.datapack.export.WorldgenExportResult;
import art.arcane.iris.pack.datapack.export.WorldgenExportService;
import art.arcane.iris.pack.datapack.export.WorldgenExportTargets;
import art.arcane.iris.pack.datapack.export.ir.ExportDiagnostic;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.volmlib.util.localization.MessageArgument;
import art.arcane.volmlib.util.localization.MessageKey;

import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * Exports a dimension as a vanilla worldgen datapack for {@code /iris datapack export}: checks the request, runs the
 * export in the background, reports its progress, and hands the finished result to the platform's presenter.
 */
public final class DatapackExportAction {
    private static final int RESOURCE_REPORTS = 4;

    private final WorldgenExportService service;
    private final Executor background;

    public DatapackExportAction(WorldgenExportService service, Executor background) {
        this.service = Objects.requireNonNull(service, "service");
        this.background = Objects.requireNonNull(background, "background");
    }

    /**
     * Starts the export, or answers why the request is invalid. The presenter receives the result on the caller's
     * thread.
     *
     * @return whether the export was started
     */
    public boolean start(CommandCaller caller, WorldgenExportRequest request, Consumer<WorldgenExportResult> presenter) {
        DataVersion target;
        try {
            target = validate(request);
        } catch (IllegalArgumentException invalid) {
            caller.reply(ReplyTone.ERROR, DirectorCommandMessages.COMMAND_DATAPACK_EXPORT_INVALID,
                    MessageArgument.untrusted("reason", invalid.getMessage()));
            return false;
        }
        caller.reply(ReplyTone.INFO, DirectorCommandMessages.COMMAND_DATAPACK_EXPORT_STARTED,
                MessageArgument.untrusted("dimension", request.dimension()),
                MessageArgument.untrusted("version", target.getVersion()));
        background.execute(() -> export(caller, request, presenter));
        return true;
    }

    /**
     * Resolves the target version and checks the mode and format.
     *
     * @throws IllegalArgumentException naming the first unsupported argument
     */
    public static DataVersion validate(WorldgenExportRequest request) {
        DataVersion target = WorldgenExportTargets.resolve(request.version());
        WorldgenExportMode.parse(request.mode());
        DatapackExportDestinations.parseFormat(request.format());
        return target;
    }

    public static String diagnosticLabel(ExportDiagnostic diagnostic) {
        return diagnostic.resource().isEmpty()
                ? diagnostic.limit().name()
                : diagnostic.limit().name() + " " + diagnostic.resource();
    }

    public static MessageKey outcomeKey(WorldgenExportResult result) {
        return switch (result.status()) {
            case EXPORTED -> DirectorCommandMessages.COMMAND_DATAPACK_EXPORT_EXPORTED;
            case REJECTED -> DirectorCommandMessages.COMMAND_DATAPACK_EXPORT_REJECTED;
            case FAILED -> DirectorCommandMessages.COMMAND_DATAPACK_EXPORT_FAILED;
        };
    }

    public static MessageArgument outcomeArgument(WorldgenExportResult result) {
        return result.isSuccess()
                ? MessageArgument.untrusted("path", result.output())
                : MessageArgument.untrusted("reason", result.message());
    }

    private void export(CommandCaller caller, WorldgenExportRequest request, Consumer<WorldgenExportResult> presenter) {
        WorldgenExportResult result;
        try {
            result = service.export(request, new ProgressReplies(caller));
        } catch (Exception failure) {
            IrisLogging.reportError("Datapack export failed for '" + request.dimension() + "'.", failure);
            caller.deliver(() -> caller.reply(ReplyTone.ERROR, DirectorCommandMessages.COMMAND_DATAPACK_EXPORT_FAILED,
                    MessageArgument.untrusted("reason", IrisLanguage.errorDetail(failure))));
            return;
        }
        caller.deliver(() -> presenter.accept(result));
    }

    private record ProgressReplies(CommandCaller caller) implements WorldgenExportProgress {
        @Override
        public void stage(String stage) {
            caller.deliver(() -> caller.reply(ReplyTone.PROGRESS, DirectorCommandMessages.COMMAND_DATAPACK_EXPORT_STAGE,
                    MessageArgument.untrusted("stage", stage)));
        }

        @Override
        public void resources(int done, int total) {
            int stride = Math.max(1, total / RESOURCE_REPORTS);
            if (done != total && done % stride != 0) {
                return;
            }
            caller.deliver(() -> caller.reply(ReplyTone.PROGRESS, DirectorCommandMessages.COMMAND_DATAPACK_EXPORT_RESOURCES,
                    MessageArgument.untrusted("done", done), MessageArgument.untrusted("total", total)));
        }
    }
}
