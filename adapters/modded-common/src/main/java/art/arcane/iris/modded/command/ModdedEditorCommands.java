package art.arcane.iris.modded.command;

import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.modded.ModdedEngineBootstrap;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.studio.editor.IrisEditor;
import art.arcane.iris.studio.editor.IrisEditorCommands;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeCommandRegistration;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeCommandSource;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeCommandText;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeModdedServer;
import art.arcane.volmlib.util.director.parse.DirectorBracketGrouping;
import art.arcane.volmlib.util.localization.LanguageAudience;
import art.arcane.volmlib.util.localization.MessageArgument;
import art.arcane.volmlib.util.localization.TextKey;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

/** {@code /iris editor}, with the arguments it has on Bukkit, and the editor of the running server. */
public final class ModdedEditorCommands {
    private static final String ARGUMENTS = "arguments";
    private static final String LABEL = "label";
    private static final String SCOPES = "scopes";
    private static final String PACKS = "packs";
    private static final String PACK = "pack";
    private static final String EXPIRES = "expires";
    private static final List<String> OPTIONS = List.of(LABEL, SCOPES, PACKS, PACK, EXPIRES);
    private static volatile IrisEditor editor;

    private final IrisEditorCommands commands;
    // Pairing reads the packs and writes files, which must not hold up the server.
    private final Executor worker;

    ModdedEditorCommands(IrisEditorCommands commands, Executor worker) {
        this.commands = commands;
        this.worker = worker;
    }

    static LiteralArgumentBuilder<NativeCommandSource> tree() {
        return new ModdedEditorCommands(new IrisEditorCommands(() -> editor),
                (Runnable task) -> Thread.ofVirtual().name("Iris-editor-command").start(task)).build();
    }

    /** Opens the editor of a server that has started. */
    public static void start(NativeModdedServer server) {
        IrisEditor opened = new IrisEditor(new ModdedEditorHost(server, ModdedEngineBootstrap.loader()),
                IrisPlatforms.get().dataFolder().toPath(), new ModdedStudios(), new ModdedServerContent());
        editor = opened;
        Thread.ofVirtual().name("Iris-editor-start").start(opened::start);
    }

    /** Closes the editor of a server that stops. */
    public static void close() {
        IrisEditor running = editor;
        editor = null;
        if (running != null) {
            running.close();
        }
    }

    LiteralArgumentBuilder<NativeCommandSource> build() {
        return NativeCommandRegistration.literal("editor").requires(NativeCommandRegistration.GAMEMASTERS)
                .executes(ModdedCommandTree.localized((CommandContext<NativeCommandSource> context) -> ModdedCommandHelp.send(context.getSource(), "editor")))
                .then(command("pair", (Sender sender, String typed) -> commands.pair(sender, options(typed)), this::suggestOption))
                .then(NativeCommandRegistration.literal("status")
                        .executes(ModdedCommandTree.localized((CommandContext<NativeCommandSource> context) ->
                                run(context, "", (Sender sender, String typed) -> commands.status(sender)))))
                .then(command("tokens", (Sender sender, String typed) -> commands.tokens(sender, page(typed)),
                        (CommandContext<NativeCommandSource> context, SuggestionsBuilder builder) -> suggest(() -> List.of("page="), builder)))
                .then(command("revoke", (Sender sender, String typed) -> commands.revoke(sender, value("token", typed)),
                        (CommandContext<NativeCommandSource> context, SuggestionsBuilder builder) -> suggest(commands::tokenNames, builder)));
    }

    private LiteralArgumentBuilder<NativeCommandSource> command(String name, BiConsumer<Sender, String> action,
                                                                SuggestionProvider<NativeCommandSource> suggestions) {
        return NativeCommandRegistration.literal(name)
                .executes(ModdedCommandTree.localized((CommandContext<NativeCommandSource> context) -> run(context, "", action)))
                .then(NativeCommandRegistration.argument(ARGUMENTS, NativeCommandRegistration.greedyString()).suggests(suggestions)
                        .executes(ModdedCommandTree.localized((CommandContext<NativeCommandSource> context) ->
                                run(context, NativeCommandRegistration.getString(context, ARGUMENTS), action))));
    }

    private int run(CommandContext<NativeCommandSource> context, String typed, BiConsumer<Sender, String> action) {
        NativeCommandSource source = context.getSource();
        boolean console = source.isConsole();
        if (!console && !source.isPlayer()) {
            IrisModdedCommands.fail(source, "Use the local console or a player.");
            return 0;
        }
        Sender sender = new Sender(source, console ? Optional.empty() : Optional.of(source.playerId()),
                !console && source.isLocal(), console || source.isOwner());
        worker.execute(() -> LanguageAudience.run(sender.player().orElse(null), () -> {
            try {
                action.accept(sender, typed.strip());
            } catch (IllegalArgumentException invalid) {
                sender.tell(IrisEditorCommands.Tone.BAD, invalid.getMessage());
            } catch (RuntimeException failure) {
                IrisLogging.reportError("/iris editor failed", failure);
                sender.tell(IrisEditorCommands.Tone.BAD, String.valueOf(failure.getMessage()));
            }
        }));
        return 1;
    }

    static void watchPregen(NativeCommandSource source) {
        if (!source.isConsole() && !source.isPlayer()) return;
        try {
            new IrisEditorCommands(() -> editor).watchPregen(new Sender(source,
                    source.isConsole() ? Optional.empty() : Optional.of(source.playerId()), false, false));
        } catch (RuntimeException failure) {
            IrisLogging.reportError("Could not offer the Iris Studio monitor", failure);
        }
    }

    static IrisEditorCommands.Options options(String typed) {
        DirectorBracketGrouping.Result words = DirectorBracketGrouping.group(typed.isBlank() ? List.of() : List.of(typed.strip().split("\\s+")));
        if (words.unclosedKey() != null) {
            throw new IllegalArgumentException(words.unclosedKey() + "=[ is not closed");
        }
        Map<String, String> values = new HashMap<>();
        for (String word : words.tokens()) {
            int equals = word.indexOf('=');
            String name = equals < 0 ? word : word.substring(0, equals);
            if (equals < 0 || !OPTIONS.contains(name)) {
                throw new IllegalArgumentException("Unknown option " + name + "; options are " + String.join(", ", OPTIONS));
            }
            if (values.put(name, word.substring(equals + 1)) != null) {
                throw new IllegalArgumentException(name + " is given twice");
            }
        }
        return new IrisEditorCommands.Options(values.getOrDefault(LABEL, ""), values.getOrDefault(SCOPES, ""), values.getOrDefault(PACKS, ""),
                values.getOrDefault(PACK, ""), values.getOrDefault(EXPIRES, ""));
    }

    private static int page(String typed) {
        String page = value("page", typed);
        if (page.isEmpty()) {
            return 1;
        }
        if (!page.matches("[0-9]{1,6}")) {
            throw new IllegalArgumentException("page takes a number");
        }
        return Integer.parseInt(page);
    }

    /** Tokens and pages may come with their name, as Bukkit writes them, or without. */
    private static String value(String name, String typed) {
        return typed.startsWith(name + "=") ? typed.substring(name.length() + 1) : typed;
    }

    private CompletableFuture<Suggestions> suggestOption(CommandContext<NativeCommandSource> context, SuggestionsBuilder builder) {
        ModdedCommandFeedback.tab(context.getSource());
        String typed = builder.getRemaining();
        int start = typed.lastIndexOf(' ') + 1;
        SuggestionsBuilder word = builder.createOffset(builder.getStart() + start);
        String last = typed.substring(start);
        int equals = last.indexOf('=');
        if (equals < 0) {
            List<String> before = List.of(typed.substring(0, start).split(" "));
            return NativeCommandRegistration.suggest(OPTIONS.stream().map(name -> name + "=")
                    .filter(name -> before.stream().noneMatch(there -> there.startsWith(name))).toList(), word);
        }
        String value = last.substring(equals + 1);
        SuggestionsBuilder rest = word.createOffset(word.getStart() + equals + 1);
        return switch (last.substring(0, equals)) {
            case SCOPES -> suggest(() -> IrisEditorCommands.complete(value, IrisEditorCommands.scopeNames()), rest);
            case PACKS -> suggest(() -> IrisEditorCommands.complete(value, commands.packNames()), rest);
            case PACK -> suggest(commands::packNames, rest);
            default -> rest.buildFuture();
        };
    }

    private CompletableFuture<Suggestions> suggest(Supplier<List<String>> values, SuggestionsBuilder builder) {
        return CompletableFuture.supplyAsync(values, worker).thenCompose(names -> NativeCommandRegistration.suggest(names, builder));
    }

    private record Sender(NativeCommandSource source, Optional<UUID> player, boolean nearby, boolean mayRunCommands) implements IrisEditorCommands.Sender {
        @Override
        public String text(TextKey key, MessageArgument... arguments) {
            return IrisLanguage.plain(key, arguments);
        }

        @Override
        public void tell(IrisEditorCommands.Tone tone, String line) {
            source.execute(() -> {
                switch (tone) {
                    case GOOD -> ModdedCommandFeedback.ok(source, line);
                    case INFO -> ModdedCommandFeedback.send(source, NativeCommandText.literal(line));
                    case BAD -> ModdedCommandFeedback.fail(source, line);
                }
            });
        }

        @Override
        public void offer(IrisEditorCommands.Tone tone, String line, List<IrisEditorCommands.Button> buttons) {
            NativeCommandText message = tone == IrisEditorCommands.Tone.GOOD ? ModdedCommandFeedback.text(line, ModdedCommandFeedback.DESCRIPTION_ICON)
                    : NativeCommandText.literal(line);
            for (IrisEditorCommands.Button button : buttons) {
                message.append(line.isEmpty() ? "" : " ").append(button(button));
            }
            source.execute(() -> ModdedCommandFeedback.send(source, message));
        }

        private static NativeCommandText button(IrisEditorCommands.Button button) {
            int color = switch (button.press()) {
                case OPEN -> ModdedCommandFeedback.PARAMETER;
                case SUGGEST -> ModdedCommandFeedback.REQUIRED;
                default -> ModdedCommandFeedback.CATEGORY;
            };
            NativeCommandText hover = ModdedCommandFeedback.text(button.hover(), ModdedCommandFeedback.DESCRIPTION);
            return ModdedCommandFeedback.text("[" + button.label() + "]", color).withStyle((NativeCommandText.TextStyle style) -> {
                NativeCommandText.TextStyle hovered = style.hover(hover);
                return switch (button.press()) {
                    case OPEN -> hovered.openUrl(button.value());
                    case COPY -> hovered.copyToClipboard(button.value());
                    case SUGGEST -> hovered.suggestCommand(button.value());
                    case RUN -> hovered.runCommand(button.value());
                    case NONE -> hovered;
                };
            });
        }
    }
}
