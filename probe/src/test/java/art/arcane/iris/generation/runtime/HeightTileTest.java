package art.arcane.iris.generation.runtime;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.generation.stream.ProvisionalSampling;
import art.arcane.iris.spi.IrisPlatform;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.studio.map.components.MapLayer;
import art.arcane.iris.studio.map.components.MapTile;
import art.arcane.iris.studio.map.components.MapTileRenderer;
import art.arcane.iris.studio.map.components.PickDisplay;
import art.arcane.iris.studio.map.components.TileType;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import org.junit.After;
import org.junit.Before;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class HeightTileTest {
    @ClassRule public static final PlatformLeakGuard PLATFORM_GUARD = PlatformLeakGuard.clean();
    @Rule public TemporaryFolder temporaryFolder = new TemporaryFolder();

    private IrisSettings previousSettings;

    @Before
    public void prepareRuntime() {
        previousSettings = IrisSettings.settings;
        IrisSettings.settings = new IrisSettings();
        IrisServices.register(PreservationRegistry.class, mock(PreservationRegistry.class));
        IrisPlatform platform = mock(IrisPlatform.class);
        when(platform.platformName()).thenReturn("bukkit");
        IrisPlatforms.bind(platform);
    }

    @After
    public void releaseRuntime() {
        IrisPlatforms.unbind();
        IrisServices.remove(PreservationRegistry.class);
        IrisSettings.settings = previousSettings;
    }

    @Test(timeout = 15_000L)
    public void heightTileReturnsWhilePlanningAndRefreshesToFinalTerrain() throws Exception {
        Path pack = HydrologyFixture.pack(temporaryFolder.newFolder().toPath(), null, null);
        try (HydrologyFixture fixture = new HydrologyFixture(pack)) {
            fixture.hydrology.hold();
            MapTileRenderer renderer = new MapTileRenderer(fixture.engine);
            MapLayer layer = new MapLayer(TileType.HEIGHT, null, PickDisplay.PICKS, false);
            long before = ProvisionalSampling.revision();

            MapTile preview = renderer.prepareTile(0D, 0D, 1D, 16, layer, true).render(() -> false);

            assertEquals(HydrologyFixture.NATURAL, preview.heightAt(8, 8), 0D);
            assertNotEquals(before, ProvisionalSampling.revision());
            fixture.hydrology.release();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10L);
            MapTile settled;
            do {
                assertTrue("Height tile never settled", System.nanoTime() < deadline);
                Thread.sleep(10L);
                before = ProvisionalSampling.revision();
                settled = renderer.prepareTile(0D, 0D, 1D, 16, layer, true).render(() -> false);
            } while (before != ProvisionalSampling.revision());

            double terrain = fixture.complex.getHeightStream().getDouble(8D, 8D);
            assertNotEquals(HydrologyFixture.NATURAL, terrain, 0D);
            assertEquals(terrain, settled.heightAt(8, 8), 0D);
            assertEquals(before, ProvisionalSampling.revision());
        }
    }
}
