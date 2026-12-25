package art.arcane.iris.modded.command;

import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.modded.localization.ModdedCommandMessages;
import art.arcane.iris.studio.editor.StudioPairing;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeCommandRegistration;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeCommandSource;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeCommandText;
import art.arcane.volmlib.util.localization.MessageArgument;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;

import java.net.URI;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/** {@code /iris studio editor}, with the arguments it has on Bukkit. */
public final class ModdedStudioEditor {
    private static final String ARGUMENTS = "arguments";
    private static final String PACK = "pack=";
    private static final List<String> OPTIONS = List.of(PACK, "apply=true", "pregen=true", "launch=web",
            "launch=desktop", "stop=true");
    private static final StudioPairing LINK = new StudioPairing(new ModdedStudios(), new ModdedServerContent());

    private ModdedStudioEditor() {
    }

    static LiteralArgumentBuilder<NativeCommandSource> tree() {
        return tree(LINK);
    }

    static LiteralArgumentBuilder<NativeCommandSource> tree(StudioPairing link) {
        return NativeCommandRegistration.literal("editor")
                .executes(ModdedCommandTree.localized((CommandContext<NativeCommandSource> context) -> run(link, context, "")))
                .then(NativeCommandRegistration.argument(ARGUMENTS, NativeCommandRegistration.greedyString())
                        .suggests(ModdedStudioEditor::suggest)
                        .executes(ModdedCommandTree.localized((CommandContext<NativeCommandSource> context) ->
                                run(link, context, NativeCommandRegistration.getString(context, ARGUMENTS)))));
    }

    /** Ends the pairing of a server that stops. */
    public static void close() {
        LINK.close();
    }

    private static int run(StudioPairing link, CommandContext<NativeCommandSource> context, String raw) {
        NativeCommandSource source = context.getSource();
        boolean console = source.isConsole();
        if (!console && !source.isPlayer()) {
            IrisModdedCommands.fail(source, "Use the local console or a player.");
            return 0;
        }
        StudioPairing.Request request;
        try {
            request = ModdedEditorArguments.parse(raw);
        } catch (IllegalArgumentException invalid) {
            IrisModdedCommands.fail(source, IrisLanguage.plain(
                    ModdedCommandMessages.MODDED_STUDIO_COMMANDS_INVALID_EDITOR_ARGUMENTS,
                    MessageArgument.untrusted("reason", invalid.getMessage())));
            return 0;
        }
        link.run(new Operator(source, console), request);
        return 1;
    }

    private static CompletableFuture<Suggestions> suggest(CommandContext<NativeCommandSource> context,
                                                          SuggestionsBuilder builder) throws CommandSyntaxException {
        int token = builder.getRemaining().lastIndexOf(' ') + 1;
        SuggestionsBuilder current = builder.createOffset(builder.getStart() + token);
        if (current.getRemaining().startsWith(PACK)) {
            return IrisModdedCommands.PACK_NAMES.getSuggestions(context, current.createOffset(current.getStart() + PACK.length()));
        }
        ModdedCommandFeedback.tab(context.getSource());
        return NativeCommandRegistration.suggest(OPTIONS, current);
    }

    private record Operator(NativeCommandSource source, boolean console) implements StudioPairing.Operator {
        @Override
        public void tell(String message) {
            ModdedCommandFeedback.send(source, NativeCommandText.literal(message));
        }

        @Override
        public void offerCode(String message, String code) {
            offer(message, code);
        }

        @Override
        public void offerSite(String message, URI site) {
            offer(message, site.toString());
        }

        private void offer(String message, String copied) {
            ModdedCommandFeedback.send(source, NativeCommandText.literal(message)
                    .withStyle(style -> style.copyToClipboard(copied)));
        }
    }
}
