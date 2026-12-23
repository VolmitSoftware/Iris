package art.arcane.iris.generation.runtime;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.terrain.InferredType;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.IrisPlatform;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.testsupport.CompatTestPlatform;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import org.junit.After;
import org.junit.Before;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.mockito.MockedStatic;

import java.io.File;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

public class IrisComplexCaveChildrenTest {
    private static final int GRID = 96;
    private static final int STRIDE = 16;

    @ClassRule
    public static final PlatformLeakGuard PLATFORM_GUARD = PlatformLeakGuard.clean();

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    private IrisSettings previous;

    @Before
    public void prepareRuntime() {
        previous = IrisSettings.settings;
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
        IrisSettings.settings = previous;
    }

    @Test
    public void regionCaveBiomesResolveTheirChildrenToAnyDepth() throws Exception {
        Map<String, Integer> found = caveBiomes();

        assertEquals(found.toString(), Set.of("family", "room", "den"), found.keySet());
        for (Map.Entry<String, Integer> entry : found.entrySet()) {
            assertTrue(found.toString(), entry.getValue() > GRID * GRID / 50);
        }
    }

    private Map<String, Integer> caveBiomes() throws Exception {
        IrisData data = IrisData.openRuntime(fixture());
        try (MockedStatic<B> blocks = mockStatic(B.class)) {
            NativeBlockState block = mock(NativeBlockState.class);
            when(block.isFluid()).thenReturn(true);
            blocks.when(() -> B.getState(anyString())).thenReturn(block);
            blocks.when(() -> B.getStateOrNull(anyString(), eq(false))).thenReturn(block);
            IrisComplex complex = new IrisComplex(engine(data));
            try {
                Map<String, Integer> found = new TreeMap<>();
                for (int x = 0; x < GRID; x++) {
                    for (int z = 0; z < GRID; z++) {
                        IrisBiome biome = complex.getCaveBiomeStream().get(x * STRIDE, z * STRIDE);
                        assertEquals(InferredType.CAVE, biome.getInferredType());
                        found.merge(biome.getLoadKey(), 1, Integer::sum);
                    }
                }
                return found;
            } finally {
                complex.close();
            }
        } finally {
            data.close();
        }
    }

    private static Engine engine(IrisData data) {
        IrisDimension dimension = data.getDimensionLoader().load("main");
        Engine engine = mock(Engine.class, CALLS_REAL_METHODS);
        doReturn(data).when(engine).getData();
        doReturn(dimension).when(engine).getDimension();
        doReturn(384).when(engine).getHeight();
        doReturn(-64).when(engine).getMinHeight();
        doReturn(320).when(engine).getMaxHeight();
        doReturn(false).when(engine).isStudio();
        doReturn(null).when(engine).getFocus();
        doReturn(null).when(engine).getFocusRegion();
        doReturn(mock(EnginePlatformHooks.class)).when(engine).getPlatformHooks();
        doReturn(new SeedManager(1337L)).when(engine).getSeedManager();
        return engine;
    }

    private File fixture() throws Exception {
        File pack = temporaryFolder.newFolder();
        CompatTestPlatform.write(pack, "dimensions/main.json", """
                {"regions":["owned"],"fluidHeight":63,"logicalHeight":384,"dimensionHeight":{"min":-64,"max":320},
                 "caveBiomeStyle":{"style":"SIMPLEX"}}
                """);
        CompatTestPlatform.write(pack, "regions/owned.json", """
                {"landBiomes":["land"],"seaBiomes":["land"],"shoreBiomes":["land"],"caveBiomes":["family"]}
                """);
        CompatTestPlatform.write(pack, "generators/flat.json", "{\"composite\":[{\"enabled\":false,\"offsetY\":1}]}");
        CompatTestPlatform.write(pack, "biomes/land.json", "{\"generators\":[{\"generator\":\"flat\",\"min\":10,\"max\":10}]}");
        CompatTestPlatform.write(pack, "biomes/family.json", "{\"children\":[\"room\"],\"childStyle\":{\"style\":\"SIMPLEX\"}}");
        CompatTestPlatform.write(pack, "biomes/room.json", "{\"children\":[\"den\"],\"childStyle\":{\"style\":\"SIMPLEX\",\"zoom\":0.6}}");
        CompatTestPlatform.write(pack, "biomes/den.json", "{}");
        return pack;
    }
}
