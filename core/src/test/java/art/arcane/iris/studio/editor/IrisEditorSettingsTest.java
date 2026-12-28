package art.arcane.iris.studio.editor;

import art.arcane.iris.configuration.IrisSettings.IrisSettingsEditor;
import art.arcane.volmlib.util.editor.service.EditorServiceSettings;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class IrisEditorSettingsTest {
    private final IrisSettingsEditor editor = new IrisSettingsEditor();
    private final List<String> warnings = new ArrayList<>();

    private EditorServiceSettings read() {
        return IrisEditorSettings.read(editor, warnings::add);
    }

    @Test
    public void aNewServerListensAtHomeAndUsesTheRelay() {
        EditorServiceSettings settings = read();
        assertTrue(settings.enabled() && settings.listenerEnabled() && settings.relayEnabled());
        assertEquals("127.0.0.1", settings.listenAddress());
        assertEquals(9798, settings.port());
        assertEquals("https://iris.volmitsoftware.com", settings.editorUrl());
        assertTrue(settings.allowedOrigins().contains("https://iris.volmitsoftware.com"));
        assertEquals(7, settings.tokenDays());
        assertEquals(settings, IrisEditorSettings.read(null, warnings::add));
        assertEquals(List.of(), warnings);
    }

    @Test
    public void valuesThatCannotWorkAreNamedAndLeftOut() {
        editor.port = 70_000;
        editor.editorUrl = "iris";
        editor.advertisedUrl = "http://play.example.com";
        editor.tlsCertificate = "tls/server.pem";
        editor.allowedOrigins = List.of("https://studio.example.com", "nonsense");
        editor.tokenDays = 4000;
        EditorServiceSettings settings = read();
        assertEquals(9798, settings.port());
        assertEquals("https://iris.volmitsoftware.com", settings.editorUrl());
        assertEquals("", settings.advertisedUrl());
        assertEquals("", settings.tlsCertificate());
        assertEquals(List.of("https://studio.example.com"), settings.allowedOrigins());
        assertEquals(365, settings.tokenDays());
        assertEquals(warnings.toString(), 5, warnings.size());
        for (String key : List.of("editor.port", "editor.editorUrl", "editor.advertisedUrl", "editor.tlsCertificate", "editor.allowedOrigins")) {
            assertEquals(key, 1, warnings.stream().filter(line -> line.startsWith(key + " ")).count());
        }
    }

    @Test
    public void aRelayIsNeverReplacedByAnotherOne() {
        for (String url : List.of("", "https://relay.example.com", "ws://relay.example.com", "wss://", "wss:// x")) {
            editor.relayUrl = url;
            assertFalse(url, read().relayEnabled());
        }
        assertEquals(5, warnings.size());
        editor.relayUrl = "wss://relay.example.com";
        assertTrue(read().relayEnabled());
        editor.relayUrl = "ws://127.0.0.1:8080";
        assertTrue(read().relayEnabled());
        editor.relayEnabled = false;
        editor.relayUrl = "";
        assertFalse(read().relayEnabled());
        assertEquals(5, warnings.size());
    }

    @Test
    public void listsAndTextsMayBeEmptyInTheFile() {
        editor.trustedProxies = null;
        editor.allowedOrigins = new ArrayList<>();
        editor.serverName = null;
        editor.listenAddress = " ";
        EditorServiceSettings settings = read();
        assertEquals(List.of(), settings.trustedProxies());
        assertEquals(List.of(), settings.allowedOrigins());
        assertEquals("", settings.serverName());
        assertEquals("127.0.0.1", settings.listenAddress());
        assertEquals(List.of(), warnings);
    }
}
