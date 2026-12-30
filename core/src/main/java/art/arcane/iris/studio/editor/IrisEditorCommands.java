package art.arcane.iris.studio.editor;

import art.arcane.iris.localization.EditorMessages;
import art.arcane.volmlib.util.editor.EditorTokens;
import art.arcane.volmlib.util.editor.service.EditorContext;
import art.arcane.volmlib.util.editor.service.EditorGrants;
import art.arcane.volmlib.util.editor.service.EditorScopes;
import art.arcane.volmlib.util.editor.service.EditorService;
import art.arcane.volmlib.util.localization.MessageArgument;
import art.arcane.volmlib.util.localization.TextKey;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/** What {@code /iris editor} does and says on every platform. */
public final class IrisEditorCommands {
    public static final String ALL = "all";
    static final int PAGE_TOKENS = 8;
    private static final String COMMAND = "/iris editor ";

    public enum Tone {
        GOOD, INFO, BAD
    }

    public enum Press {
        OPEN, COPY, SUGGEST, RUN, NONE
    }

    /** Something to press in a chat line. {@code value} is an address, a text or a command, as {@code press} says. */
    public record Button(String label, String hover, Press press, String value) {
    }

    /** Who sent the command, and how to answer. */
    public interface Sender {
        /** Empty for the console. */
        Optional<UUID> player();

        /** Whether a browser of the sender runs on this computer. */
        boolean nearby();

        /** Whether the sender may pair {@link IrisEditorScope#APPLY_COMMANDS}. */
        boolean mayRunCommands();

        String text(TextKey key, MessageArgument... arguments);

        void tell(Tone tone, String line);

        /** Tells a player a line with buttons behind it. */
        void offer(Tone tone, String line, List<Button> buttons);
    }

    /** The options of {@code pair} as typed; a blank one keeps its default. */
    public record Options(String label, String scopes, String packs, String pack, String expires) {
    }

    private final Supplier<IrisEditor> editor;

    /** {@code editor} may answer null while there is none. */
    public IrisEditorCommands(Supplier<IrisEditor> editor) {
        this.editor = editor;
    }

    /** This is a destination only. Never create a grant or put a pairing code in the log. */
    public void watchPregen(Sender sender) {
        var job = art.arcane.iris.world.pregen.PregeneratorJob.getInstance();
        if (job != null) watchPregen(sender, job.watch());
    }

    void watchPregen(Sender sender, UUID watch) {
        IrisEditor active = editor.get();
        if (active == null) return;
        var service = active.service();
        var context = service.context();
        if (context.isEmpty()) return;
        String fingerprint = context.get().identity().fingerprint();
        String server = fingerprint.substring("sha256:".length(), "sha256:".length() + 16);
        String url = art.arcane.volmlib.util.editor.service.EditorUrl.base(service.settings().editorUrl()) + "#/pregen/" + server + "/" + watch;
        String label = sender.text(EditorMessages.WATCH);
        if (sender.player().isEmpty()) {
            sender.tell(Tone.INFO, label + " " + url);
        } else {
            sender.offer(Tone.INFO, "", List.of(
                    new Button(label, sender.text(EditorMessages.WATCH_HOVER), Press.OPEN, url),
                    new Button(sender.text(EditorMessages.COPY_LABEL), sender.text(EditorMessages.WATCH_HOVER), Press.COPY, url)));
        }
    }

    public void pair(Sender sender, Options options) {
        Optional<IrisEditor> running = running(sender);
        if (running.isEmpty()) {
            return;
        }
        EditorService<IrisEditorScope> service = running.get().service();
        EditorTokens.Grant<IrisEditorScope> grant;
        EditorService.Link<IrisEditorScope> link;
        String pack = options.pack().strip();
        try {
            grant = new EditorGrants<>(IrisEditor.SPEC).grant(sender.player(), sender.mayRunCommands(), running.get().commandsNeed(),
                    new EditorGrants.Options(options.label(), options.scopes(), options.packs(), options.expires()), service.settings().tokenDays());
            installed(running.get(), grant.folders(), pack);
            link = service.pair(grant, sender.nearby());
        } catch (IllegalArgumentException | IOException refused) {
            sender.tell(Tone.BAD, refused.getMessage());
            return;
        }
        String url = link.url() + (pack.isEmpty() ? "" : "?pack=" + pack);
        String token = link.pairing().tokenId();
        MessageArgument minutes = MessageArgument.untrusted("minutes", EditorTokens.PAIRING_LIFETIME.toMinutes());
        if (sender.player().isPresent()) {
            sender.offer(Tone.GOOD, sender.text(EditorMessages.LINK_READY, minutes), List.of(
                    new Button(sender.text(EditorMessages.OPEN_LABEL), sender.text(EditorMessages.OPEN_HOVER), Press.OPEN, url),
                    new Button(sender.text(EditorMessages.COPY_LABEL), sender.text(EditorMessages.COPY_HOVER), Press.COPY, url),
                    revokeButton(sender, token)));
            return;
        }
        sender.tell(Tone.GOOD, sender.text(EditorMessages.LINK_CONSOLE, minutes, MessageArgument.untrusted("url", url)));
        sender.tell(Tone.INFO, sender.text(EditorMessages.LINK_DETAILS,
                MessageArgument.untrusted("scopes", String.join(", ", EditorScopes.wireNames(grant.scopes()))),
                MessageArgument.untrusted("packs", grant.folders().isEmpty() ? sender.text(EditorMessages.ALL_PACKS)
                        : sender.text(EditorMessages.SOME_PACKS, MessageArgument.untrusted("packs", String.join(", ", grant.folders())))),
                MessageArgument.untrusted("lifetime", EditorGrants.describe(grant.lifetime())),
                MessageArgument.untrusted("token", token)));
    }

    private static void installed(IrisEditor editor, List<String> limit, String pack) throws IOException {
        List<String> packs = editor.packs();
        List<String> named = new ArrayList<>(limit);
        if (!pack.isEmpty()) {
            named.add(pack);
        }
        for (String name : named) {
            if (!packs.contains(name)) {
                throw new IllegalArgumentException("No pack " + name + (packs.isEmpty() ? "" : "; packs are " + String.join(", ", packs)));
            }
        }
        if (!pack.isEmpty() && !limit.isEmpty() && !limit.contains(pack)) {
            throw new IllegalArgumentException("pack " + pack + " is not in packs=");
        }
    }

    private static Button revokeButton(Sender sender, String token) {
        return new Button(sender.text(EditorMessages.REVOKE_LABEL), sender.text(EditorMessages.REVOKE_HOVER), Press.SUGGEST, COMMAND + "revoke " + token);
    }

    public void status(Sender sender) {
        running(sender).ifPresent(running -> {
            List<String> status = running.service().status();
            if (sender.player().isPresent()) {
                sender.offer(Tone.INFO, running.service().headline(), List.of(new Button(sender.text(EditorMessages.DETAILS_LABEL), String.join("\n", status), Press.NONE, "")));
            } else {
                status.forEach(line -> sender.tell(Tone.INFO, line));
            }
        });
    }

    /** {@code page} counts from 1; one that does not exist shows the nearest. */
    public void tokens(Sender sender, int page) {
        Optional<EditorContext<IrisEditorScope>> context = running(sender).flatMap(running -> running.service().context());
        if (context.isEmpty()) {
            return;
        }
        List<EditorTokens.Token<IrisEditorScope>> tokens = context.get().tokens().list();
        if (tokens.isEmpty()) {
            sender.tell(Tone.INFO, sender.text(EditorMessages.TOKENS_EMPTY));
            return;
        }
        int pages = Math.ceilDiv(tokens.size(), PAGE_TOKENS);
        int shown = Math.clamp(page, 1, pages);
        EditorGrants<IrisEditorScope> grants = new EditorGrants<>(IrisEditor.SPEC);
        boolean player = sender.player().isPresent();
        for (EditorTokens.Token<IrisEditorScope> token : tokens.subList((shown - 1) * PAGE_TOKENS, Math.min(tokens.size(), shown * PAGE_TOKENS))) {
            String line = token.id() + " " + grants.describe(token, context.get().streams().open(token.id()));
            if (player) {
                sender.offer(Tone.INFO, line, List.of(revokeButton(sender, token.id())));
            } else {
                sender.tell(Tone.INFO, line);
            }
        }
        if (pages > 1) {
            String line = sender.text(EditorMessages.PAGE, MessageArgument.untrusted("page", shown), MessageArgument.untrusted("pages", pages));
            if (player) {
                String next = COMMAND + "tokens page=" + (shown % pages + 1);
                sender.offer(Tone.INFO, "", List.of(new Button(line, next, Press.RUN, next)));
            } else {
                sender.tell(Tone.INFO, line);
            }
        }
    }

    public void revoke(Sender sender, String token) {
        Optional<IrisEditor> running = running(sender);
        if (running.isEmpty()) {
            return;
        }
        if (token.isBlank()) {
            sender.tell(Tone.BAD, sender.text(EditorMessages.TOKEN_REQUIRED));
            return;
        }
        List<String> revoked;
        try {
            revoked = running.get().service().revoke(token.strip());
        } catch (IOException failure) {
            sender.tell(Tone.BAD, failure.getMessage());
            return;
        }
        if (revoked.isEmpty()) {
            sender.tell(Tone.BAD, sender.text(EditorMessages.UNKNOWN_TOKEN, MessageArgument.untrusted("token", token.strip())));
        } else if (revoked.size() == 1) {
            sender.tell(Tone.GOOD, sender.text(EditorMessages.REVOKED_ONE));
        } else {
            sender.tell(Tone.GOOD, sender.text(EditorMessages.REVOKED_MANY, MessageArgument.untrusted("count", revoked.size())));
        }
    }

    private Optional<IrisEditor> running(Sender sender) {
        Optional<IrisEditor> running = Optional.ofNullable(editor.get()).filter(each -> each.service().context().isPresent());
        if (running.isEmpty()) {
            sender.tell(Tone.BAD, sender.text(EditorMessages.NOT_RUNNING));
        }
        return running;
    }

    /** The values of {@code scopes=}. */
    public static List<String> scopeNames() {
        return IrisEditor.SPEC.scopes().names();
    }

    /** The values of {@code packs=} and {@code pack=}. */
    public List<String> packNames() {
        try {
            IrisEditor running = editor.get();
            return running == null ? List.of() : running.packs();
        } catch (IOException unreadable) {
            return List.of();
        }
    }

    /** What the last word of a comma separated option can become; words already there are left out. */
    public static List<String> complete(String typed, List<String> names) {
        String before = typed.substring(0, typed.lastIndexOf(',') + 1);
        List<String> there = List.of(before.split(","));
        return names.stream().filter(name -> !there.contains(name)).map(name -> before + name).toList();
    }

    /** The values of {@code revoke}. */
    public List<String> tokenNames() {
        List<String> names = new ArrayList<>(List.of(ALL));
        Optional.ofNullable(editor.get()).flatMap(running -> running.service().context()).ifPresent(context -> {
            context.tokens().list().forEach(token -> names.add(token.id()));
            context.tokens().openPairings().forEach(pairing -> names.add(pairing.tokenId()));
        });
        return names;
    }
}
