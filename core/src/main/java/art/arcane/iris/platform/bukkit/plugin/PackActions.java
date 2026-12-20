package art.arcane.iris.platform.bukkit.plugin;

import art.arcane.iris.pack.PackCommandSyntax;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;

public final class PackActions {
    private PackActions() {}

    public static void send(VolmitSender sender, String pack) {
        PackCommandSyntax syntax = PackCommandSyntax.KEYED;
        sender.sendComponent(action(syntax.validate(pack)).append(Component.text("  |  "))
                .append(action(syntax.compat(pack))));
    }

    private static Component action(String command) {
        return Component.text(command, NamedTextColor.AQUA).clickEvent(ClickEvent.suggestCommand(command));
    }
}
