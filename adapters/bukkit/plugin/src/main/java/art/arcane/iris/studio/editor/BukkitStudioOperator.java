package art.arcane.iris.studio.editor;

import art.arcane.iris.platform.bukkit.plugin.VolmitSender;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;

import java.net.URI;

public record BukkitStudioOperator(VolmitSender sender, boolean console) implements StudioPairing.Operator {
    @Override
    public void tell(String message) {
        sender.sendMessage(message);
    }

    @Override
    public void offerCode(String message, String code) {
        sender.player().sendMessage(Component.text(message).clickEvent(ClickEvent.copyToClipboard(code)));
    }

    @Override
    public void offerSite(String message, URI site) {
        sender.player().sendMessage(Component.text(message).clickEvent(ClickEvent.openUrl(site.toString())));
    }
}
