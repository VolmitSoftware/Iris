package art.arcane.iris.studio.editor;

import art.arcane.iris.configuration.IrisSettings.IrisSettingsStudioEditor;
import art.arcane.volmlib.util.editor.EditorAddresses;
import art.arcane.volmlib.util.editor.ListenerSettings;

import java.net.InetAddress;
import java.net.URI;
import java.util.List;

/** Where the Studio link listens, and the address its pairing codes carry. */
record StudioAddress(ListenerSettings listener, String advertised) {
    static StudioAddress from(IrisSettingsStudioEditor settings) {
        String host = text(settings.listenAddress);
        String certificate = text(settings.tlsCertificate), key = text(settings.tlsPrivateKey);
        String advertised = text(settings.advertisedUrl).replaceFirst("/$", "");
        InetAddress address = EditorAddresses.literal(host.isEmpty() ? "127.0.0.1" : host)
                .orElseThrow(() -> invalid("listenAddress", "to an IP address"));
        boolean tls = !certificate.isEmpty();
        if (tls == key.isEmpty()) {
            throw invalid("tlsCertificate", "and studio.editor.tlsPrivateKey together");
        }
        if (!tls && !address.isLoopbackAddress()) {
            throw invalid("tlsCertificate", "and studio.editor.tlsPrivateKey to listen outside this computer");
        }
        if (settings.port < 0 || settings.port > 65535) {
            throw invalid("port", "between 0 and 65535");
        }
        if (!advertised.isEmpty() && !origin(advertised)) {
            throw invalid("advertisedUrl", "to an https:// address without a path");
        }
        if (tls && address.isAnyLocalAddress() && advertised.isEmpty()) {
            throw invalid("advertisedUrl", "to the https:// address of this server");
        }
        if (!advertised.isEmpty() && settings.port == 0) {
            throw invalid("port", "to the fixed port behind studio.editor.advertisedUrl");
        }
        List<String> proxies = settings.trustedProxies == null ? List.of() : settings.trustedProxies;
        return new StudioAddress(new ListenerSettings(address.getHostAddress(), settings.port, certificate, key,
                16, proxies, 16 << 20, "", 0), advertised);
    }

    private static String text(String value) {
        return value == null ? "" : value.strip();
    }

    private static IllegalArgumentException invalid(String setting, String fix) {
        return new IllegalArgumentException("Set studio.editor." + setting + " " + fix + ".");
    }

    private static boolean origin(String value) {
        try {
            URI uri = URI.create(value);
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null && uri.getUserInfo() == null
                    && uri.getRawPath().isEmpty() && uri.getRawQuery() == null && uri.getRawFragment() == null;
        } catch (IllegalArgumentException malformed) {
            return false;
        }
    }

    boolean remote() {
        return !advertised.isEmpty() || listener.tls();
    }

    String url(int port) {
        if (!advertised.isEmpty()) return advertised;
        String host = listener.listenAddress();
        if (listener.tls()) return "https://" + (host.contains(":") ? "[" + host + "]" : host) + ":" + port;
        // Browsers allow plain HTTP only to these two names, and localhost also reaches ::1.
        return "http://" + (host.equals("127.0.0.1") ? host : "localhost") + ":" + port;
    }
}
