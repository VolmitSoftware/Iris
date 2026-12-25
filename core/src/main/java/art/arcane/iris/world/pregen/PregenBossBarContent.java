package art.arcane.iris.world.pregen;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.localization.RuntimeUiMessages;
import art.arcane.iris.platform.protocol.IrisProtocolServer;
import art.arcane.iris.platform.protocol.IrisSession;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.spi.protocol.IrisProtocol;
import art.arcane.volmlib.util.format.Form;
import art.arcane.volmlib.util.localization.MessageArgument;

import java.util.UUID;

/** What the pregeneration boss bar shows, the same on plugins and mods. */
public record PregenBossBarContent(String text, double fraction, boolean paused) {
    public static PregenBossBarContent starting() {
        return new PregenBossBarContent(IrisLanguage.plain(RuntimeUiMessages.PREGEN_STARTING), 0D, false);
    }

    public static PregenBossBarContent of(PregeneratorJob.PregenProgress progress) {
        double fraction = Math.clamp(progress.percent() / 100D, 0D, 1D);
        return new PregenBossBarContent(progress.paused() ? pausedText(progress) : runningText(progress),
                fraction, progress.paused());
    }

    /** Whether the player needs the bar; a client with the Iris mod draws the progress itself. */
    public static boolean isNeededBy(UUID player) {
        if (!IrisSettings.get().getGeneral().isProgressBossBar()) {
            return false;
        }
        IrisProtocolServer protocol = IrisServices.getOrNull(IrisProtocolServer.class);
        if (protocol == null) {
            return true;
        }
        IrisSession session = protocol.registry().get(player.toString());
        return session == null || !session.isReady() || !session.hasCapability(IrisProtocol.CAPABILITY_PREGEN);
    }

    private static String pausedText(PregeneratorJob.PregenProgress progress) {
        return IrisLanguage.plain(
                RuntimeUiMessages.PREGEN_BOSSBAR_PAUSED,
                MessageArgument.trusted("generated", Form.f(progress.generated())),
                MessageArgument.trusted("total", Form.f(progress.totalChunks())),
                MessageArgument.trusted("percent", String.format("%.1f", progress.percent())));
    }

    private static String runningText(PregeneratorJob.PregenProgress progress) {
        String eta = progress.eta() > 0L
                ? IrisLanguage.plain(RuntimeUiMessages.PREGEN_ETA_FRAGMENT,
                        MessageArgument.trusted("eta", Form.duration(progress.eta(), 1)))
                : "";
        String failed = progress.failed() > 0L
                ? IrisLanguage.plain(RuntimeUiMessages.PREGEN_FAILED_FRAGMENT,
                        MessageArgument.trusted("failed", Form.f(progress.failed())))
                : "";
        return IrisLanguage.plain(
                RuntimeUiMessages.PREGEN_BOSSBAR_RUNNING,
                MessageArgument.trusted("generated", Form.f(progress.generated())),
                MessageArgument.trusted("total", Form.f(progress.totalChunks())),
                MessageArgument.trusted("percent", String.format("%.1f", progress.percent())),
                MessageArgument.trusted("speed", Form.f((int) progress.chunksPerSecond())),
                MessageArgument.trusted("eta", eta),
                MessageArgument.trusted("failed", failed));
    }
}
