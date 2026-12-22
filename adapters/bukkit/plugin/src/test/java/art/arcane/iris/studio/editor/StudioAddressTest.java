package art.arcane.iris.studio.editor;

import art.arcane.iris.configuration.IrisSettings.IrisSettingsStudioEditor;
import org.junit.Test;

import java.util.function.Consumer;

import static org.junit.Assert.*;

public class StudioAddressTest {
    private static StudioAddress address(Consumer<IrisSettingsStudioEditor> edit) {
        var settings = new IrisSettingsStudioEditor();
        edit.accept(settings);
        return StudioAddress.from(settings);
    }

    private static void refuses(String setting, Consumer<IrisSettingsStudioEditor> edit) {
        var failure = assertThrows(IllegalArgumentException.class, () -> address(edit));
        assertTrue(failure.getMessage(), failure.getMessage().contains("studio.editor." + setting));
    }

    private static void tls(IrisSettingsStudioEditor settings) {
        settings.tlsCertificate = "tls/chain.pem";
        settings.tlsPrivateKey = "tls/key.pem";
    }

    @Test public void defaultsStayOnThisComputer() {
        var local = address(settings -> {});
        assertEquals("127.0.0.1", local.listener().listenAddress());
        assertEquals("http://127.0.0.1:4321", local.url(4321));
        assertFalse(local.remote());
    }

    @Test public void proxyAddressReplacesTheLoopbackListener() {
        var proxy = address(settings -> {
            settings.port = 9797;
            settings.advertisedUrl = " https://studio.example.net/ ";
        });
        assertEquals("127.0.0.1", proxy.listener().listenAddress());
        assertEquals("https://studio.example.net", proxy.url(9797));
        assertTrue(proxy.remote());
    }

    @Test public void certificateServesTheChosenInterface() {
        var direct = address(settings -> {
            tls(settings);
            settings.listenAddress = "203.0.113.7";
            settings.port = 9797;
        });
        assertTrue(direct.listener().tls());
        assertEquals("https://203.0.113.7:9797", direct.url(9797));
        var named = address(settings -> {
            tls(settings);
            settings.listenAddress = "0.0.0.0";
            settings.port = 9797;
            settings.advertisedUrl = "https://mc.example.net:9797";
        });
        assertEquals("https://mc.example.net:9797", named.url(9797));
    }

    @Test public void unsafeOrUnreachableSettingsNameTheKeyToFix() {
        refuses("tlsCertificate", settings -> settings.listenAddress = "0.0.0.0");
        refuses("tlsCertificate", settings -> settings.tlsPrivateKey = "key.pem");
        refuses("listenAddress", settings -> settings.listenAddress = "studio.example.net");
        refuses("port", settings -> settings.advertisedUrl = "https://studio.example.net");
        refuses("port", settings -> settings.port = 70000);
        refuses("advertisedUrl", settings -> {
            tls(settings);
            settings.listenAddress = "0.0.0.0";
            settings.port = 9797;
        });
        for (String url : new String[]{"http://studio.example.net", "https://studio.example.net/iris",
                "https://me@studio.example.net", "https://studio.example.net?x=1", "studio.example.net"}) {
            refuses("advertisedUrl", settings -> {
                settings.port = 9797;
                settings.advertisedUrl = url;
            });
        }
    }
}
