package art.arcane.iris.studio;

import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.localization.BukkitRuntimeMessages;
import art.arcane.iris.localization.ChatReport;
import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.platform.bukkit.plugin.VolmitSender;
import art.arcane.iris.world.history.GenerationHistory;
import art.arcane.iris.world.task.Scheduler;
import art.arcane.volmlib.util.localization.MessageArgument;

import java.io.File;
import java.util.Objects;

/** Installs a pack into a world folder, publishing its generation history when the world keeps one. */
public final class WorldPackPublishing {
    private WorldPackPublishing() {
    }

    public static GenerationPublication installIntoWorld(
            VolmitSender sender,
            IrisDimension dimension,
            File dimensionRoot,
            long worldSeed
    ) {
        return GenerationHistoryPublisher.publish(sender, dimension, dimensionRoot, worldSeed,
                GenerationHistoryPublisher.Mode.CREATE);
    }

    public static IrisDimension replaceIntoWorld(
            VolmitSender sender,
            IrisDimension dimension,
            File dimensionRoot,
            long worldSeed
    ) {
        GenerationPublication publication = GenerationHistoryPublisher.publish(sender, dimension, dimensionRoot,
                worldSeed, GenerationHistoryPublisher.Mode.STAGE_UPDATE);
        return publication == null ? null : publication.dimension();
    }

    public static IrisDimension installIntoTransientWorld(
            VolmitSender sender,
            IrisDimension dimension,
            File dimensionRoot
    ) {
        return WorldPackInstallation.install(sender, dimension, new File(dimensionRoot, "iris/pack"), false);
    }

    public static IrisDimension replaceIntoPackDirectory(VolmitSender sender, IrisDimension dimension, File folder) {
        return WorldPackInstallation.install(sender, dimension, folder, true);
    }

    public static IrisDimension installInto(VolmitSender sender, String type, File folder) {
        if (Scheduler.isPrimaryThread()) {
            sender.sendMessage(ChatReport.Tone.ERROR.paint("Iris refused to download or copy a pack on the Bukkit primary thread."));
            return null;
        }
        sender.sendInfo(IrisLanguage.text(BukkitRuntimeMessages.STUDIO_S_V_C_LOOKING_PACKAGE,MessageArgument.untrusted("type", String.valueOf(type))));
        IrisDimension dimension = IrisData.loadAnyDimension(type, null);
        if (dimension == null) {
            sender.sendMessage(ChatReport.Tone.ERROR.paint("Iris cannot repair world pack '" + type
                    + "' because no installed source contains it."));
            return null;
        }
        return replaceIntoPackDirectory(sender, dimension, folder);
    }

    public record GenerationPublication(IrisDimension dimension, GenerationHistory history) {
        public GenerationPublication {
            Objects.requireNonNull(dimension, "Published dimension");
            Objects.requireNonNull(history, "Published generation history");
        }
    }
}
