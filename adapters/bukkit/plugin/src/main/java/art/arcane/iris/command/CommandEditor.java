package art.arcane.iris.command;

import art.arcane.iris.Iris;
import art.arcane.iris.command.specialhandlers.OpenSuggestionHandler;
import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.localization.IrisMessages;
import art.arcane.iris.platform.bukkit.plugin.EditorChat;
import art.arcane.iris.platform.bukkit.plugin.VolmitSender;
import art.arcane.iris.studio.editor.EditorSVC;
import art.arcane.iris.studio.editor.IrisEditor;
import art.arcane.iris.studio.editor.IrisEditorCommands;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.director.annotations.Director;
import art.arcane.volmlib.util.director.annotations.Param;
import art.arcane.volmlib.util.localization.MessageArgument;
import art.arcane.volmlib.util.localization.TextKey;
import art.arcane.volmlib.util.plugin.ComponentMessenger;
import org.bukkit.command.ConsoleCommandSender;

import java.net.InetSocketAddress;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

/** {@code /iris editor}. */
@Director(name = "editor", description = "Pair Iris Studio with this server", descriptionKey = "iris.editor.help.editor")
public class CommandEditor implements DirectorExecutor {
    private final IrisEditorCommands commands;

    public CommandEditor() {
        this(running());
    }

    CommandEditor(IrisEditorCommands commands) {
        this.commands = commands;
    }

    private static IrisEditorCommands running() {
        return new IrisEditorCommands(() -> {
            EditorSVC service = Iris.service(EditorSVC.class);
            return service == null ? null : service.editor();
        });
    }

    @Director(name = "pair", description = "Make a one-time link that pairs a browser", descriptionKey = "iris.editor.help.pair")
    public void pair(
            @Param(name = "label", defaultValue = "", description = "Name shown in the token list", descriptionKey = "iris.editor.help.arg.label")
            String label,
            @Param(name = "scopes", defaultValue = "", description = "What the editor may do, comma separated", descriptionKey = "iris.editor.help.arg.scopes",
                    customHandler = Scopes.class)
            String scopes,
            @Param(name = "packs", defaultValue = "", description = "Limit to these packs, comma separated", descriptionKey = "iris.editor.help.arg.packs",
                    customHandler = Packs.class)
            String packs,
            @Param(name = "pack", defaultValue = "", description = "Pack that opens after pairing", descriptionKey = "iris.editor.help.arg.pack",
                    customHandler = Pack.class)
            String pack,
            @Param(name = "expires", defaultValue = "", description = "Lifetime without use, such as 7d, 12h or 30m", descriptionKey = "iris.editor.help.arg.expires")
            String expires
    ) {
        run(sender -> commands.pair(sender, new IrisEditorCommands.Options(label, scopes, packs, pack, expires)));
    }

    @Director(name = "status", description = "Show the editor listener, relay and fingerprint", descriptionKey = "iris.editor.help.status")
    public void status() {
        run(commands::status);
    }

    @Director(name = "tokens", description = "List paired browsers", descriptionKey = "iris.editor.help.tokens")
    public void tokens(
            @Param(name = "page", defaultValue = "1", description = "One-based list page", descriptionKey = "iris.editor.help.arg.page")
            int page
    ) {
        run(sender -> commands.tokens(sender, page));
    }

    @Director(name = "revoke", description = "End a pairing or cancel a link", descriptionKey = "iris.editor.help.revoke")
    public void revoke(
            @Param(name = "token", description = "Token id, or all", descriptionKey = "iris.editor.help.arg.token", customHandler = Tokens.class)
            String token
    ) {
        run(sender -> commands.revoke(sender, token));
    }

    static void watchPregen(VolmitSender user) {
        if (!user.isPlayer() && !(user.getS() instanceof ConsoleCommandSender)) return;
        try {
            running().watchPregen(new Sender(user, user.isPlayer() ? Optional.of(user.player().getUniqueId()) : Optional.empty(), false, false));
        } catch (RuntimeException failure) {
            Iris.reportError(failure);
        }
    }

    private void run(Consumer<Sender> command) {
        VolmitSender user = sender();
        boolean console = user.getS() instanceof ConsoleCommandSender;
        if (!console && !user.isPlayer()) {
            user.sendMessage("Use the local console or a player.");
            return;
        }
        // CommandSVC knows only the exact word, while Director takes near spellings such as edito.
        if (!console && !user.hasPermission(IrisEditor.PAIR)) {
            ComponentMessenger.sendSection(user.getS(), IrisLanguage.text(
                    IrisMessages.COMMAND_PERMISSION_DENIED, MessageArgument.trusted("permission", IrisEditor.PAIR)));
            return;
        }
        InetSocketAddress address = console ? null : user.player().getAddress();
        command.accept(new Sender(user, console ? Optional.empty() : Optional.of(user.player().getUniqueId()),
                address != null && address.getAddress() != null && address.getAddress().isLoopbackAddress(),
                console || user.hasPermission(IrisEditor.COMMANDS)));
    }

    private record Sender(VolmitSender user, Optional<UUID> player, boolean nearby, boolean mayRunCommands) implements IrisEditorCommands.Sender {
        @Override
        public String text(TextKey key, MessageArgument... arguments) {
            return IrisLanguage.plain(key, arguments);
        }

        @Override
        public void tell(IrisEditorCommands.Tone tone, String line) {
            EditorChat.tell(user, tone, line);
        }

        @Override
        public void offer(IrisEditorCommands.Tone tone, String line, List<IrisEditorCommands.Button> buttons) {
            EditorChat.offer(user, tone, line, buttons);
        }
    }

    /** Completions are asked for before {@link CommandSVC} has looked at any permission. */
    private abstract static class Values extends OpenSuggestionHandler {
        @Override
        protected Collection<String> suggestions() {
            VolmitSender user = sender();
            return user == null || !user.hasPermission(IrisEditor.PAIR) ? List.of() : values();
        }

        protected abstract List<String> values();
    }

    private abstract static class Listed extends Values {
        @Override
        public KList<String> getPossibilities(String typed) {
            return new KList<>(IrisEditorCommands.complete(typed == null ? "" : typed, getPossibilities()));
        }
    }

    public static final class Scopes extends Listed {
        @Override
        protected List<String> values() {
            return IrisEditorCommands.scopeNames();
        }
    }

    public static final class Packs extends Listed {
        @Override
        protected List<String> values() {
            return running().packNames();
        }
    }

    public static final class Pack extends Values {
        @Override
        protected List<String> values() {
            return running().packNames();
        }
    }

    public static final class Tokens extends Values {
        @Override
        protected List<String> values() {
            return running().tokenNames();
        }
    }
}
