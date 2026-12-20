package art.arcane.iris.structure;

import art.arcane.iris.platform.bukkit.plugin.VolmitSender;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.localization.BukkitRuntimeMessages;
import art.arcane.iris.localization.RuntimeUiMessages;
import art.arcane.volmlib.util.localization.MessageArgument;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Keep full diagnostics in the log while bounding player chat and action bar traffic. */
final class ImportFeed {
    private static final int CHAT_EXAMPLES = 5;
    private final VolmitSender sender;
    private final List<String> examples = new ArrayList<>();
    private int problems;
    private long nextUpdate;

    ImportFeed(VolmitSender sender) {
        this.sender = sender;
    }

    void start(String message) {
        sender.sendMessage(message);
    }

    void problem(String message) {
        problems++;
        IrisLogging.warn(message);
        if (sender.isPlayer() && examples.size() < CHAT_EXAMPLES) {
            examples.add(message);
        }
    }

    void progress(int imported, int skipped, int failed, int total) {
        int processed = imported + skipped + failed;
        if (processed == 0) {
            return;
        }
        progress(processed, total, IrisLanguage.text(BukkitRuntimeMessages.BULK_STRUCTURE_IMPORTER_IMPORTED_SKIPPED_FAILED,
                MessageArgument.trusted("processed", processed), MessageArgument.trusted("total", total),
                MessageArgument.trusted("imported", imported), MessageArgument.trusted("skipped", skipped),
                MessageArgument.trusted("failed", failed)));
    }

    void progress(int processed, int total, String message) {
        long now = System.nanoTime();
        if (now < nextUpdate || processed >= total) {
            return;
        }
        nextUpdate = now + TimeUnit.MILLISECONDS.toNanos(sender.isPlayer() ? 500 : 10000);
        if (sender.isPlayer()) {
            sender.sendAction(message);
        } else {
            sender.sendMessage(message);
        }
    }

    void finish(String summary) {
        if (sender.isPlayer()) {
            sender.sendAction("");
            examples.forEach(sender::sendMessage);
            if (problems > examples.size()) {
                sender.sendMessage(IrisLanguage.text(RuntimeUiMessages.IMPORT_MORE,
                        MessageArgument.trusted("count", problems - examples.size())));
            }
        }
        sender.sendMessage(summary);
    }
}
