package art.arcane.iris.localization;

import art.arcane.volmlib.util.localization.MessageKey;
import art.arcane.volmlib.util.localization.TextKey;

import java.util.List;

/** The texts of {@code /iris editor}, without colours: each platform gives them its own. */
public final class EditorMessages {
    public static final TextKey HELP = TextKey.of("iris.editor.help.editor", "Pair Iris Studio with this server");
    public static final TextKey HELP_PAIR = TextKey.of("iris.editor.help.pair", "Make a one-time link that pairs a browser");
    public static final TextKey HELP_STATUS = TextKey.of("iris.editor.help.status", "Show the editor listener, relay and fingerprint");
    public static final TextKey HELP_TOKENS = TextKey.of("iris.editor.help.tokens", "List paired browsers");
    public static final TextKey HELP_REVOKE = TextKey.of("iris.editor.help.revoke", "End a pairing or cancel a link");
    public static final TextKey ARG_LABEL = TextKey.of("iris.editor.help.arg.label", "Name shown in the token list");
    public static final TextKey ARG_SCOPES = TextKey.of("iris.editor.help.arg.scopes", "What the editor may do, comma separated");
    public static final TextKey ARG_PACKS = TextKey.of("iris.editor.help.arg.packs", "Limit to these packs, comma separated");
    public static final TextKey ARG_PACK = TextKey.of("iris.editor.help.arg.pack", "Pack that opens after pairing");
    public static final TextKey ARG_EXPIRES = TextKey.of("iris.editor.help.arg.expires", "Lifetime without use, such as 7d, 12h or 30m");
    public static final TextKey ARG_TOKEN = TextKey.of("iris.editor.help.arg.token", "Token id, or all");
    public static final TextKey ARG_PAGE = TextKey.of("iris.editor.help.arg.page", "One-based list page");

    public static final TextKey LINK_READY = TextKey.of("iris.editor.link_ready", "Link ready. Open it within {minutes} minutes");
    public static final TextKey LINK_CONSOLE = TextKey.of("iris.editor.link_console", "Link ready. Open it within {minutes} minutes: {url}");
    public static final TextKey LINK_DETAILS = TextKey.of("iris.editor.link_details", "Scopes {scopes}; {packs}; ends after {lifetime} unused; token {token}");
    public static final TextKey ALL_PACKS = TextKey.of("iris.editor.all_packs", "all packs");
    public static final TextKey SOME_PACKS = TextKey.of("iris.editor.some_packs", "packs {packs}");
    public static final TextKey WATCH = TextKey.of("iris.editor.watch", "Watch in Iris Studio");
    public static final TextKey WATCH_HOVER = TextKey.of("iris.editor.watch_hover", "Follow this pregeneration with a paired Studio connection.");
    public static final TextKey OPEN_LABEL = TextKey.of("iris.editor.open_label", "Open editor");
    public static final TextKey OPEN_HOVER = TextKey.of("iris.editor.open_hover", "Open in your browser");
    public static final TextKey COPY_LABEL = TextKey.of("iris.editor.copy_label", "Copy");
    public static final TextKey COPY_HOVER = TextKey.of("iris.editor.copy_hover", "Copy the link");
    public static final TextKey REVOKE_LABEL = TextKey.of("iris.editor.revoke_label", "Revoke");
    public static final TextKey REVOKE_HOVER = TextKey.of("iris.editor.revoke_hover", "Cancel this link, or end the editor it paired");
    public static final TextKey DETAILS_LABEL = TextKey.of("iris.editor.details_label", "Details");
    public static final TextKey PAGE = TextKey.of("iris.editor.page", "Page {page}/{pages}");
    public static final TextKey NOT_RUNNING = TextKey.of("iris.editor.not_running", "Editor not running; set editor.enabled to true in iris.json");
    public static final TextKey TOKENS_EMPTY = TextKey.of("iris.editor.tokens_empty", "No editor tokens.");
    public static final TextKey UNKNOWN_TOKEN = TextKey.of("iris.editor.unknown_token", "No token {token}.");
    public static final TextKey REVOKED_ONE = TextKey.of("iris.editor.revoked_one", "Revoked 1 token; its connections closed.");
    public static final TextKey REVOKED_MANY = TextKey.of("iris.editor.revoked_many", "Revoked {count} tokens; their connections closed.");
    public static final TextKey TOKEN_REQUIRED = TextKey.of("iris.editor.token_required", "Name a token id, or all");

    private EditorMessages() {
    }

    public static List<MessageKey> keys() {
        return List.of(HELP, HELP_PAIR, HELP_STATUS, HELP_TOKENS, HELP_REVOKE, ARG_LABEL, ARG_SCOPES, ARG_PACKS, ARG_PACK, ARG_EXPIRES, ARG_TOKEN, ARG_PAGE,
                LINK_READY, LINK_CONSOLE, LINK_DETAILS, ALL_PACKS, SOME_PACKS, WATCH, WATCH_HOVER, OPEN_LABEL, OPEN_HOVER, COPY_LABEL, COPY_HOVER, REVOKE_LABEL, REVOKE_HOVER, DETAILS_LABEL, PAGE,
                NOT_RUNNING, TOKENS_EMPTY, UNKNOWN_TOKEN, REVOKED_ONE, REVOKED_MANY, TOKEN_REQUIRED);
    }
}
