package art.arcane.iris.platform.bukkit.nms;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisBiomeEntry;
import art.arcane.iris.generation.context.IrisContext;
import art.arcane.iris.generation.land.SampleLand;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.GenerationSessionException;
import art.arcane.iris.generation.runtime.GenerationSessionLease;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.ResourceLoader;
import art.arcane.iris.testsupport.BukkitTestServer;
import art.arcane.iris.world.IrisWorld;
import art.arcane.volmlib.nativelib.terrain.NativeBiomeRegistry;
import art.arcane.volmlib.nativelib.terrain.NativeBiomeSourcePolicy;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.stream.interpolation.Interpolated;
import org.bukkit.block.Biome;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.Optional;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class BukkitBiomeLandTest {
    private static final String OWN = "minecraft:forest";
    private static final int QUART_Z = 10;

    private BukkitBiomePolicy<String, String> policy;
    private Engine engine;

    @BeforeClass
    public static void initializeBukkit() {
        BukkitTestServer.initializeRegistries();
    }

    @Before
    public void open() throws GenerationSessionException {
        policy = policy();
    }

    @Test
    public void chunksStoreTheBiomesOfTheirLand() {
        NativeBiomeSourcePolicy.VisibleResolver<String> resolver = policy.visibleResolver();
        for (int quartX = -4; quartX < 40; quartX++) {
            String expected = biome(quartX);
            for (int quartY = -16; quartY < 80; quartY += 8) {
                assertEquals(quartX + ", " + quartY, expected, resolver.biome(quartX, quartY, QUART_Z));
                assertEquals(quartX + ", " + quartY, expected, policy.getVisibleNoiseBiome(quartX, quartY, QUART_Z));
            }
        }
    }

    private static String biome(int quartX) {
        int blockX = quartX << 2;
        return blockX < SampleLand.FIRST || blockX > SampleLand.LAST ? OWN : blockX >= SampleLand.SEA_X ? "minecraft:ocean" : "minecraft:plains";
    }

    @Test
    public void structuresOfIrisFindNoBiomeInLand() {
        for (int quartY : new int[]{-16, 30}) {
            assertEquals("minecraft:the_void", policy.getNoiseBiome(SampleLand.STEP_X >> 2, quartY, QUART_Z));
            assertEquals(OWN, policy.getNoiseBiome(-4, quartY, QUART_Z));
        }
        assertEquals(Set.of(OWN), policy.possibleStructureBiomes());
    }

    @Test
    public void aStartOnASteepHillFindsNoBiome() {
        when(engine.getHeight(anyInt(), anyInt(), anyBoolean())).thenAnswer(call -> 150 + 2 * call.<Integer>getArgument(0));
        int surface = 150 - 64 >> 2;
        assertEquals(OWN, policy.getNoiseBiome(0, surface, QUART_Z));
        try (IrisContext.Scope ignored = IrisContext.open(engine, 1L, null)) {
            assertEquals("minecraft:the_void", policy.getNoiseBiome(0, surface, QUART_Z));
            assertEquals("deep below it", OWN, policy.getNoiseBiome(0, surface - 20, QUART_Z));
        }
        assertEquals(OWN, policy.getNoiseBiome(0, surface, QUART_Z));
    }

    @Test
    public void searchFindsBiomesOfTheLand() {
        assertEquals(Set.of(OWN, "minecraft:plains", "minecraft:ocean"), policy.possibleBiomes());
        assertEquals(new NativeBiomeSourcePolicy.BiomeLocation<>(128, 60, 40, "minecraft:ocean"), find("minecraft:ocean"));
        assertEquals(new NativeBiomeSourcePolicy.BiomeLocation<>(32, 60, 40, "minecraft:plains"), find("minecraft:plains"));
        assertEquals(new NativeBiomeSourcePolicy.BiomeLocation<>(0, 60, 40, OWN), find(OWN));
        assertNull(find("minecraft:desert"));
    }

    private NativeBiomeSourcePolicy.BiomeLocation<String> find(String wanted) {
        return policy.findClosestBiome3d(new NativeBiomeSourcePolicy.ClosestQuery<>(wanted::equals, (candidates, resolver) -> {
            for (int x = 0; x < 256; x += 32) {
                String biome = resolver.resolve(x, 40).sample(60);
                if (candidates.contains(biome)) {
                    return new NativeBiomeSourcePolicy.BiomeLocation<>(x, 60, 40, biome);
                }
            }
            return null;
        }));
    }

    private BukkitBiomePolicy<String, String> policy() throws GenerationSessionException {
        IrisBiome forest = new IrisBiome().setDerivative(OWN);
        forest.setLoadKey("forest");
        IrisRegion region = new IrisRegion().setLandBiomes(IrisBiomeEntry.plainList("forest"));
        region.setLoadKey("region");
        IrisDimension dimension = mock(IrisDimension.class);
        when(dimension.getReachableBiomes(any())).thenReturn(new KList<>(forest));
        when(dimension.getAllRegions(any())).thenReturn(new KList<>(region));
        when(dimension.getCarving()).thenReturn(new KList<>());
        when(dimension.getSubterrainFeatures()).thenReturn(new KList<>());
        @SuppressWarnings("unchecked")
        ResourceLoader<IrisBiome> biomes = (ResourceLoader<IrisBiome>) mock(ResourceLoader.class);
        when(biomes.load("forest")).thenReturn(forest);
        IrisData data = mock(IrisData.class);
        when(data.getBiomeLoader()).thenReturn(biomes);
        IrisComplex complex = mock(IrisComplex.class);
        ProceduralStream<IrisBiome> forests = ProceduralStream.of((x, z) -> forest, Interpolated.of(value -> 0D, value -> forest));
        when(complex.getLand()).thenReturn(new SampleLand());
        when(complex.getTrueBiomeStream()).thenReturn(forests);
        when(complex.getLandBiomeStream()).thenReturn(forests);
        when(complex.getSeaBiomeStream()).thenReturn(forests);
        when(complex.getShoreBiomeStream()).thenReturn(forests);
        when(complex.getRegionStream()).thenReturn(ProceduralStream.of((x, z) -> region, Interpolated.of(value -> 0D, value -> region)));
        when(complex.historicalPhysicalBiomeKeyAt(anyInt(), anyInt(), anyInt())).thenReturn(Optional.empty());
        engine = mock(Engine.class);
        when(engine.getDimension()).thenReturn(dimension);
        when(engine.getData()).thenReturn(data);
        when(engine.getComplex()).thenReturn(complex);
        when(engine.getWorld()).thenReturn(IrisWorld.builder().minHeight(-64).maxHeight(320).build());
        when(engine.getMinHeight()).thenReturn(-64);
        when(engine.getCacheID()).thenReturn(1);
        when(engine.acquireGenerationLease(anyString())).thenReturn(GenerationSessionLease.noop());
        when(engine.getHostSurfaceBiome(anyInt(), anyInt())).thenReturn(forest);
        when(engine.getCaveBiome(anyInt(), anyInt(), anyInt(), any())).thenReturn(forest);
        @SuppressWarnings("unchecked")
        NativeBiomeRegistry<String, String> registry = mock(NativeBiomeRegistry.class);
        when(registry.lookup(anyString())).thenAnswer(invocation -> invocation.getArgument(0));
        when(registry.lookup(any(Biome.class))).thenAnswer(invocation -> invocation.<Biome>getArgument(0).getKey().toString());
        return new BukkitBiomePolicy<>(new BukkitBiomePolicy.RuntimeOptions<>(1L, engine, () -> registry), registry);
    }
}
