package art.arcane.iris.platform.bukkit.plugin;

import art.arcane.iris.studio.editor.IrisEditorCommands;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;

import java.util.List;

/** Chat lines of the editor. Names that browsers and players chose stay plain text in them. */
public final class EditorChat {
    private EditorChat() {
    }

    public static void tell(VolmitSender sender, IrisEditorCommands.Tone tone, String line) {
        sender.sendComponent(text(tone, line));
    }

    public static void offer(VolmitSender sender, IrisEditorCommands.Tone tone, String line, List<IrisEditorCommands.Button> buttons) {
        TextComponent message = text(tone, line);
        for (IrisEditorCommands.Button button : buttons) {
            message = message.append(Component.text(line.isEmpty() ? "" : " ")).append(button(button));
        }
        sender.sendComponent(message);
    }

    public static void copyButton(VolmitSender sender, String label, String hover, String payload) {
        sender.sendComponent(Component.text(label, NamedTextColor.GREEN)
                .clickEvent(ClickEvent.copyToClipboard(payload))
                .hoverEvent(HoverEvent.showText(Component.text(hover))));
    }

    /** A line that no command asked for. */
    public static void notice(VolmitSender sender, String line) {
        sender.sendComponent(Component.text("Iris: ", NamedTextColor.GREEN).append(Component.text(line, NamedTextColor.GRAY)));
    }

    private static TextComponent text(IrisEditorCommands.Tone tone, String line) {
        return Component.text(line, switch (tone) {
            case GOOD -> NamedTextColor.GREEN;
            case INFO -> NamedTextColor.GRAY;
            case BAD -> NamedTextColor.RED;
        });
    }

    private static TextComponent button(IrisEditorCommands.Button button) {
        TextComponent text = Component.text("[" + button.label() + "]", switch (button.press()) {
            case OPEN -> NamedTextColor.AQUA;
            case SUGGEST -> NamedTextColor.RED;
            default -> NamedTextColor.WHITE;
        }).hoverEvent(HoverEvent.showText(Component.text(button.hover())));
        return switch (button.press()) {
            case OPEN -> text.clickEvent(ClickEvent.openUrl(button.value()));
            case COPY -> text.clickEvent(ClickEvent.copyToClipboard(button.value()));
            case SUGGEST -> text.clickEvent(ClickEvent.suggestCommand(button.value()));
            case RUN -> text.clickEvent(ClickEvent.runCommand(button.value()));
            case NONE -> text;
        };
    }
}
