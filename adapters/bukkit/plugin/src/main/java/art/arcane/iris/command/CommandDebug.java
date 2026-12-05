package art.arcane.iris.command;

import art.arcane.iris.Iris;
import art.arcane.iris.IrisRuntime;
import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.diagnostics.DiagnosticsReport;
import art.arcane.iris.localization.BukkitCommandMessagesExtended;
import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.command.DirectorExecutor;
import art.arcane.iris.platform.bukkit.plugin.VolmitPlugin;
import art.arcane.iris.platform.bukkit.plugin.VolmitSender;
import art.arcane.iris.world.IrisWorldGeneratorResolver;
import art.arcane.volmlib.util.director.annotations.Director;
import art.arcane.volmlib.util.director.annotations.Param;
import art.arcane.volmlib.util.director.help.DirectorMiniMenu;
import art.arcane.volmlib.util.localization.MessageArgument;
import art.arcane.volmlib.util.plugin.ComponentMessenger;
import org.bukkit.command.CommandSender;
import java.util.function.Supplier;

@Director(name = "debug", description = "Iris diagnostic tools", descriptionKey = "iris.director.commanddebug.description")
public final class CommandDebug implements DirectorExecutor {
    private final Supplier<IrisSettings> settings;
    private final Iris plugin;

    public CommandDebug(Supplier<IrisSettings> settings, Iris plugin) {
        this.plugin = plugin;
        this.settings = settings;
    }

    @Director(name = "dump", sync = true, description = "Create and optionally upload a diagnostic report", descriptionKey = "iris.director.commandiris.director.debugdump")
    public void dump(
            @Param(name = "upload", defaultValue = "true", description = "Upload the report to mclo.gs", descriptionKey = "iris.director.commandiris.param.debugdump_upload") boolean upload,
            @Param(name = "sender", contextual = true) CommandSender sender
    ) {
        IrisRuntime.require().debugDump().request(sender, upload);
    }

    @Director(sync = true, description = "Print version information", descriptionKey = "iris.director.commandiris.director.print_version_information")
    public void version(@Param(name = "sender", contextual = true) CommandSender sender) {
        ComponentMessenger.sendMarkup(sender, DirectorMiniMenu.version(
                "Iris", VolmitPlugin.versionOf(plugin), DirectorMiniMenu.Theme.irisGreen()));
    }

    @Director(sync = true, description = "Print build and system facts", descriptionKey = "iris.director.commanddebug.director.info")
    public void info() {
        VolmitSender sender = sender();
        DiagnosticsReport.sections(IrisWorldGeneratorResolver::awaitsExternalContent)
                .forEach(section -> sender.sendReport(section.report()));
    }

    @Director(description = "Toggle debug", descriptionKey = "iris.director.commandiris.director.toggle_debug")
    public void toggle() {
        IrisSettings current = settings.get();
        boolean enabled = !current.getGeneral().isDebug();
        current.getGeneral().setDebug(enabled);
        current.forceSave();
        sender().sendMessage(IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_IRIS_SET_DEBUG,
                MessageArgument.untrusted("to", enabled)));
    }
}
