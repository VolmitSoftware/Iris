package art.arcane.iris.pack.datapack;

import com.sun.net.httpserver.HttpServer;
import org.bukkit.Server;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class DatapackSourceAccessTest extends DatapackIngestSupport {
    private interface PaperLikeServer extends Server {
        String getMinecraftVersion();
    }

    @Test
    public void serverVersionUsesTheRuntimeMinecraftReleaseInsteadOfTheLeafBuildToken() {
        PaperLikeServer server = mock(PaperLikeServer.class);
        doReturn("26.2").when(server).getMinecraftVersion();
        doReturn("26.2.build.33").when(server).getBukkitVersion();

        assertEquals("26.2", DatapackIngestService.serverMcVersion(server));
    }

    @Test
    public void serverVersionPreservesLegacyThreePartMinecraftReleases() {
        Server server = mock(Server.class);
        doReturn("1.21.4-R0.1-SNAPSHOT").when(server).getBukkitVersion();

        assertEquals("1.21.4", DatapackIngestService.serverMcVersion(server));
    }

    @Test
    public void windowsLongPathAliasAcceptsTheSameVolumeSerialAndRoot() throws Exception {
        FileStore shortPathStore = mock(FileStore.class);
        FileStore longPathStore = mock(FileStore.class);
        when(shortPathStore.getAttribute("volume:vsn")).thenReturn(41234L);
        when(longPathStore.getAttribute("volume:vsn")).thenReturn(41234L);

        assertTrue(DatapackScratchRecovery.sameWindowsVolume(
                shortPathStore, "C:\\", longPathStore, "c:\\"));
    }

    @Test
    public void windowsLongPathAliasRejectsDifferentRootsAndVolumeSerials() throws Exception {
        FileStore firstStore = mock(FileStore.class);
        FileStore secondStore = mock(FileStore.class);
        when(firstStore.getAttribute("volume:vsn")).thenReturn(1L);
        when(secondStore.getAttribute("volume:vsn")).thenReturn(2L);

        assertFalse(DatapackScratchRecovery.sameWindowsVolume(
                firstStore, "C:\\", secondStore, "C:\\"));

        when(secondStore.getAttribute("volume:vsn")).thenReturn(1L);
        assertFalse(DatapackScratchRecovery.sameWindowsVolume(
                firstStore, "C:\\", secondStore, "D:\\"));
    }

    @Test
    public void scratchDirectoryRejectsJunctionLikeOtherAttributes() {
        BasicFileAttributes attributes = mock(BasicFileAttributes.class);
        when(attributes.isDirectory()).thenReturn(true);
        when(attributes.isOther()).thenReturn(true);

        assertFalse(DatapackScratchRecovery.isSupportedScratchDirectory(attributes));

        when(attributes.isOther()).thenReturn(false);
        assertTrue(DatapackScratchRecovery.isSupportedScratchDirectory(attributes));
    }

    @Test
    public void packMetadataMustContainAValidPackContract() throws Exception {
        File valid = temporaryFolder.newFolder("valid");
        Files.writeString(new File(valid, "pack.mcmeta").toPath(), """
                {"pack":{"description":"test","pack_format":88}}
                """, StandardCharsets.UTF_8);

        DatapackPackMetadata.validatePackMetadata(valid);

        File invalid = temporaryFolder.newFolder("invalid");
        Files.writeString(new File(invalid, "pack.mcmeta").toPath(), "{}", StandardCharsets.UTF_8);
        try {
            DatapackPackMetadata.validatePackMetadata(invalid);
            fail("Expected invalid metadata to be rejected");
        } catch (Exception expected) {
            assertTrue(expected.getMessage().contains("pack object"));
        }
    }

    @Test
    public void downloadFollowsRelativeRedirects() throws Exception {
        byte[] archive = "archive".getBytes(StandardCharsets.UTF_8);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/start", exchange -> {
            exchange.getResponseHeaders().add("Location", "files/pack.zip");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        server.createContext("/files/pack.zip", exchange -> {
            exchange.sendResponseHeaders(200, archive.length);
            exchange.getResponseBody().write(archive);
            exchange.close();
        });
        server.start();
        try {
            File destination = new File(temporaryFolder.newFolder("download"), "pack.zip");
            DownloadResult result = DatapackArchive.download(
                    "http://127.0.0.1:" + server.getAddress().getPort() + "/start",
                    destination,
                    null,
                    null
            );

            assertFalse(result.notModified());
            assertEquals("archive", Files.readString(destination.toPath(), StandardCharsets.UTF_8));
        } finally {
            server.stop(0);
        }
    }

    @Test
    public void downloadUsesConditionalValidators() throws Exception {
        AtomicBoolean conditional = new AtomicBoolean();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/pack.zip", exchange -> {
            conditional.set("\"v1\"".equals(exchange.getRequestHeaders().getFirst("If-None-Match"))
                    && "Wed, 21 Oct 2015 07:28:00 GMT".equals(exchange.getRequestHeaders().getFirst("If-Modified-Since")));
            exchange.sendResponseHeaders(304, -1);
            exchange.close();
        });
        server.start();
        try {
            File destination = new File(temporaryFolder.newFolder("conditional"), "pack.zip");
            DownloadResult result = DatapackArchive.download(
                    "http://127.0.0.1:" + server.getAddress().getPort() + "/pack.zip",
                    destination,
                    "\"v1\"",
                    "Wed, 21 Oct 2015 07:28:00 GMT"
            );

            assertTrue(result.notModified());
            assertTrue(conditional.get());
            assertFalse(destination.exists());
        } finally {
            server.stop(0);
        }
    }

    @Test
    public void downloadRejectsAnUnsuccessfulStatus() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/pack.zip", exchange -> {
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
        });
        server.start();
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/pack.zip";
            IOException failure = assertThrows(IOException.class, () -> DatapackArchive.download(
                    url, new File(temporaryFolder.newFolder("missing-remote"), "pack.zip"), null, null));
            assertEquals("HTTP 404 downloading " + url, failure.getMessage());
        } finally {
            server.stop(0);
        }
    }

    @Test
    public void downloadRejectsARedirectWithoutALocation() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/pack.zip", exchange -> {
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        server.start();
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/pack.zip";
            IOException failure = assertThrows(IOException.class, () -> DatapackArchive.download(
                    url, new File(temporaryFolder.newFolder("no-location"), "pack.zip"), null, null));
            assertEquals("Redirect without a location header from " + url, failure.getMessage());
        } finally {
            server.stop(0);
        }
    }

    @Test
    public void downloadGivesUpOnARedirectLoop() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/loop", exchange -> {
            exchange.getResponseHeaders().add("Location", "loop");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        server.start();
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/loop";
            File destination = new File(temporaryFolder.newFolder("loop"), "pack.zip");
            IOException failure = assertThrows(IOException.class, () -> DatapackArchive.download(
                    url, destination, null, null));
            assertEquals("Too many redirects downloading " + url, failure.getMessage());
            assertFalse(destination.exists());
        } finally {
            server.stop(0);
        }
    }

    @Test
    public void downloadRejectsARedirectAwayFromHttp() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/pack.zip", exchange -> {
            exchange.getResponseHeaders().add("Location", "ftp://example.invalid/pack.zip");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        server.start();
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/pack.zip";
            IOException failure = assertThrows(IOException.class, () -> DatapackArchive.download(
                    url, new File(temporaryFolder.newFolder("ftp"), "pack.zip"), null, null));
            assertEquals("Datapack URL must use HTTP or HTTPS: ftp://example.invalid/pack.zip", failure.getMessage());
        } finally {
            server.stop(0);
        }
    }

    @Test
    public void downloadCopiesLocalFileUrl() throws Exception {
        Path source = temporaryFolder.newFile("local source.zip").toPath();
        Files.writeString(source, "local-archive", StandardCharsets.UTF_8);
        File destination = new File(temporaryFolder.newFolder("local-download"), "pack.zip");

        DownloadResult result = DatapackArchive.download(
                source.toUri().toASCIIString(),
                destination,
                null,
                null
        );

        assertFalse(result.notModified());
        assertEquals("local-archive", Files.readString(destination.toPath(), StandardCharsets.UTF_8));
    }

    @Test
    public void failedLocalDownloadPreservesExistingDestination() throws Exception {
        Path missing = temporaryFolder.getRoot().toPath().resolve("missing.zip");
        File destination = new File(temporaryFolder.newFolder("local-download-existing"), "pack.zip");
        Files.writeString(destination.toPath(), "existing", StandardCharsets.UTF_8);

        try {
            DatapackArchive.download(
                    missing.toUri().toASCIIString(),
                    destination,
                    null,
                    null
            );
            fail("Expected missing local source rejection");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("regular non-symbolic-link file"));
        }

        assertEquals("existing", Files.readString(destination.toPath(), StandardCharsets.UTF_8));
    }

    @Test
    public void localDropFolderDiscoversOnlyTopLevelZipFilesInStableOrder() throws Exception {
        File imports = temporaryFolder.newFolder("local-imports");
        Path first = new File(imports, "Alpha Pack.ZIP").toPath();
        Path second = new File(imports, "bravo.zip").toPath();
        Files.writeString(first, "alpha", StandardCharsets.UTF_8);
        Files.writeString(second, "bravo", StandardCharsets.UTF_8);
        Files.writeString(new File(imports, "ignored.txt").toPath(), "ignored", StandardCharsets.UTF_8);
        Path nested = new File(imports, "nested/hidden.zip").toPath();
        Files.createDirectories(nested.getParent());
        Files.writeString(nested, "nested", StandardCharsets.UTF_8);

        List<String> discovered = DatapackImportSources.discoverLocalDatapackImports(imports);

        assertEquals(List.of(
                first.toAbsolutePath().normalize().toUri().toASCIIString(),
                second.toAbsolutePath().normalize().toUri().toASCIIString()
        ), discovered);
    }

    @Test
    public void configuredFileSourceNormalizesToTheDiscoveredArchiveUri() throws Exception {
        Path source = temporaryFolder.newFile("normalized-local.zip").toPath();
        String discovered = source.toAbsolutePath().normalize().toUri().toASCIIString();
        String alternate = discovered.replace("file:///", "file:/");

        assertEquals(discovered, DatapackImportSources.normalizeConfiguredSource(alternate));
        assertEquals(
                Set.of("https://example.test/dimension.zip", discovered),
                DatapackImportSources.mergeConfiguredImports(
                        List.of("https://example.test/dimension.zip", alternate),
                        List.of(discovered)));
    }
}
