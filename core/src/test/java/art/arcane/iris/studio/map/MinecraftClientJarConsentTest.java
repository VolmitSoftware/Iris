package art.arcane.iris.studio.map;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.spi.IrisPlatform;
import art.arcane.iris.spi.IrisPlatforms;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class MinecraftClientJarConsentTest {
    private static final String MINECRAFT_VERSION = "26.3";

    @Rule
    public final TemporaryFolder dataFolder = new TemporaryFolder();

    private IrisSettings previousSettings;

    @Before
    public void bindPlatform() {
        IrisPlatform platform = mock(IrisPlatform.class);
        when(platform.minecraftVersion()).thenReturn(MINECRAFT_VERSION);
        when(platform.dataFile(any(String[].class))).thenAnswer(call ->
                new File(dataFolder.getRoot(), String.join(File.separator, (String[]) call.getRawArguments()[0])));
        IrisPlatforms.unbind();
        IrisPlatforms.bind(platform);
        previousSettings = IrisSettings.settings;
    }

    @After
    public void restore() {
        IrisSettings.settings = previousSettings;
        IrisPlatforms.unbind();
    }

    @Test
    public void downloadConsentIsOffByDefault() {
        assertFalse(IrisSettings.parseHotloadSnapshot("{}").getStudio().isAcceptMinecraftDownload());
    }

    @Test
    public void withoutConsentOpenFailsAtOnceEvenWhenAJarIsCached() throws IOException {
        useConsent(false);
        writeCachedJar();

        CompletableFuture<ZipFile> opened = MinecraftClientJar.open();

        assertTrue(opened.isCompletedExceptionally());
        ExecutionException refusal = assertThrows(ExecutionException.class, opened::get);
        assertTrue(refusal.getCause() instanceof MinecraftClientJar.DownloadNotAcceptedException);
        assertTrue(refusal.getCause().getMessage().contains("studio.acceptMinecraftDownload"));
    }

    @Test
    public void withConsentACachedJarOpensWithoutDownloading() throws Exception {
        useConsent(true);
        writeCachedJar();

        try (ZipFile jar = MinecraftClientJar.open().get(10, TimeUnit.SECONDS)) {
            assertNotNull(jar.getEntry("version.json"));
            assertEquals(1, jar.size());
        }
    }

    private void useConsent(boolean accepted) {
        IrisSettings settings = new IrisSettings();
        settings.getStudio().setAcceptMinecraftDownload(accepted);
        IrisSettings.settings = settings;
    }

    private void writeCachedJar() throws IOException {
        File jar = new File(dataFolder.getRoot(), String.join(File.separator, "cache", "minecraft-client", MINECRAFT_VERSION + ".jar"));
        assertTrue(jar.getParentFile().mkdirs());
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(jar))) {
            zip.putNextEntry(new ZipEntry("version.json"));
            zip.write("{}".getBytes());
            zip.closeEntry();
        }
    }
}
