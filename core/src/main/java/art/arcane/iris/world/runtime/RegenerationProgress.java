package art.arcane.iris.world.runtime;

import art.arcane.iris.localization.IrisLanguage;
import art.arcane.volmlib.util.localization.MessageArgument;

import static art.arcane.iris.localization.RuntimeProgressMessages.*;

public final class RegenerationProgress {
    private RegenerationProgress() {}

    public static String busy(String name) {
        return IrisLanguage.plain(REGEN_BUSY, MessageArgument.untrusted("world", name));
    }

    public static String stop(String world) {
        return IrisLanguage.plain(RegenerationService.stop(world) ? REGEN_STOPPING : REGEN_IDLE);
    }

    public static String describe(RegenerationService.Progress progress) {
        String stage = IrisLanguage.plain(switch (progress.state()) {
            case FAILED -> REGEN_FAILED;
            case COMPLETE -> REGEN_COMPLETE;
            case STOPPED -> REGEN_STOPPED;
            case RESTARTING -> REGEN_RESTART;
            case RUNNING -> CHUNK_STAGE_REGENERATING;
        });
        return stage + " · " + IrisLanguage.plain(REGEN_COUNTS,
                MessageArgument.trusted("applied", progress.applied()),
                MessageArgument.trusted("total", progress.total()),
                MessageArgument.trusted("skipped", progress.skipped()))
                + (progress.structures() == 0 ? "" : IrisLanguage.plain(REGEN_STRUCTURES,
                        MessageArgument.trusted("structures", progress.structures())))
                + (progress.state() == RegenerationService.State.RUNNING ? " · /iris std regen-stop" : "");
    }
}
