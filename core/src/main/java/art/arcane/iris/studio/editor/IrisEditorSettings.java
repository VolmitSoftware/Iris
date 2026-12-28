package art.arcane.iris.studio.editor;

import art.arcane.iris.configuration.IrisSettings.IrisSettingsEditor;
import art.arcane.volmlib.util.editor.service.EditorServiceSettings;
import art.arcane.volmlib.util.editor.service.EditorUrl;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

/** Reads the group {@code editor} of iris.json. A value that cannot be used is named in the log and left out. */
final class IrisEditorSettings {
    private static final int BODY_BYTES = 1 << 20;
    private static final int AT_ONCE = 8;
    private static final int PER_SECOND = 20;
    private static final int PAIR_ATTEMPTS = 10;
    private static final int CONNECTIONS = 64;
    private static final int FRAMES_PER_SECOND = 20;
    private static final int RELAY_MIN_SECONDS = 1;
    private static final int RELAY_MAX_SECONDS = 60;
    private static final int RELAY_REQUESTS = 64;

    private IrisEditorSettings() {
    }

    static EditorServiceSettings read(IrisSettingsEditor written, Consumer<String> warn) {
        IrisSettingsEditor usual = new IrisSettingsEditor();
        IrisSettingsEditor editor = written == null ? usual : written;
        String certificate = text(editor.tlsCertificate);
        String key = text(editor.tlsPrivateKey);
        if (certificate.isEmpty() != key.isEmpty()) {
            warn.accept("editor.tlsCertificate and editor.tlsPrivateKey in iris.json only work together");
            certificate = "";
            key = "";
        }
        int port = editor.port;
        if (port < 0 || port > 65_535) {
            warn.accept("editor.port in iris.json must be between 0 and 65535; Iris uses " + usual.port);
            port = usual.port;
        }
        String editorUrl = text(editor.editorUrl);
        try {
            EditorUrl.base(editorUrl);
        } catch (IllegalArgumentException invalid) {
            warn.accept("editor.editorUrl in iris.json is no web address; Iris uses " + usual.editorUrl);
            editorUrl = usual.editorUrl;
        }
        String advertised = text(editor.advertisedUrl).replaceFirst("/$", "");
        if (!advertised.isEmpty() && EditorServiceSettings.origin(advertised).filter(origin -> origin.startsWith("https://")).isEmpty()) {
            warn.accept("editor.advertisedUrl in iris.json must be an https:// address without a path");
            advertised = "";
        }
        // Another relay in place of a mistyped one would see traffic nobody meant for it.
        String relay = text(editor.relayUrl);
        boolean relayed = editor.relayEnabled && relay(relay);
        if (editor.relayEnabled && !relayed) {
            warn.accept("editor.relayUrl in iris.json must be a wss:// address; the relay stays off");
        }
        String address = text(editor.listenAddress);
        return new EditorServiceSettings(editor.enabled, text(editor.serverName), editorUrl, editor.listenerEnabled, address.isEmpty() ? usual.listenAddress : address,
                port, advertised, list(editor.trustedProxies), certificate, key, origins(list(editor.allowedOrigins), warn), Math.clamp(editor.tokenDays, 1, 365),
                BODY_BYTES, AT_ONCE, PER_SECOND, PAIR_ATTEMPTS, CONNECTIONS, FRAMES_PER_SECOND, relayed, relay, RELAY_MIN_SECONDS, RELAY_MAX_SECONDS, BODY_BYTES, RELAY_REQUESTS);
    }

    private static List<String> origins(List<String> written, Consumer<String> warn) {
        List<String> origins = new ArrayList<>();
        for (String each : written) {
            Optional<String> origin = EditorServiceSettings.origin(each);
            origin.ifPresentOrElse(origins::add, () -> warn.accept("editor.allowedOrigins in iris.json holds " + each + ", which is no origin such as https://iris.volmitsoftware.com"));
        }
        return origins;
    }

    private static boolean relay(String url) {
        try {
            URI relay = URI.create(url);
            return relay.getHost() != null && ("wss".equalsIgnoreCase(relay.getScheme()) || "ws".equalsIgnoreCase(relay.getScheme()) && EditorServiceSettings.loopback(relay.getHost()));
        } catch (IllegalArgumentException malformed) {
            return false;
        }
    }

    private static List<String> list(List<String> values) {
        return values == null ? List.of() : values.stream().map(IrisEditorSettings::text).filter(value -> !value.isEmpty()).toList();
    }

    private static String text(String value) {
        return value == null ? "" : value.strip();
    }
}
