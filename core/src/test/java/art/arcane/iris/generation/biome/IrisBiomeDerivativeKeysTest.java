package art.arcane.iris.generation.biome;

import art.arcane.iris.platform.bukkit.nms.BukkitBiomePolicy;
import art.arcane.iris.platform.registry.KeyedRegistry;
import art.arcane.iris.platform.registry.RegistryUtil;
import art.arcane.iris.testsupport.BukkitTestServer;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.noise.CNG;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Biome;
import org.junit.After;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.spy;

/**
 * Pins which vanilla biome the Bukkit policy resolves for the derivative and scatter entries a biome picks, next to
 * the key the string lookups pick, for every vanilla biome and the spellings packs use. The Bukkit side resolves the
 * authored spelling through the Bukkit biome registry, faked here with one stand-in per vanilla key, so no server is
 * needed.
 */
public class IrisBiomeDerivativeKeysTest {
    private static final int GRID_STEPS = 16;
    private static final double GRID_SPACING_BLOCKS = 37.5D;

    private final Map<NamespacedKey, Biome> registry = new LinkedHashMap<>();
    private final Map<Biome, String> keysByBiome = new IdentityHashMap<>();
    private MockedStatic<RegistryUtil> registryUtil;

    @BeforeClass
    public static void initializeTheBukkitBiomeType() {
        BukkitTestServer.initializeRegistries();
    }

    @Before
    public void fakeTheBukkitBiomeRegistry() {
        for (String path : vanillaBiomePaths()) {
            NamespacedKey key = NamespacedKey.minecraft(path);
            Biome biome = standIn(key);
            registry.put(key, biome);
            keysByBiome.put(biome, "minecraft:" + path);
        }
        registryUtil = mockStatic(RegistryUtil.class);
        registryUtil.when(() -> RegistryUtil.lookup(Biome.class)).thenReturn(KeyedRegistry.wrapped(registry));
    }

    @After
    public void releaseTheRegistry() {
        registryUtil.close();
    }

    @Test
    public void everyVanillaDerivativeResolvesToItsOwnKeyEitherWay() {
        assertTrue("the fake registry needs the vanilla biome list", registry.size() > 50);
        for (NamespacedKey key : registry.keySet()) {
            for (String spelling : List.of(key.getKey(), key.toString())) {
                IrisBiome biome = new IrisBiome().setDerivative(spelling);

                assertEquals(spelling, key.toString(), keyOf(bukkitBiome(biome.getDerivative())));
                assertEquals(spelling, key.toString(), biome.getDerivativeKey());
                assertEquals(spelling, key.toString(), keyOf(bukkitBiome(biome.getAuthoredGroundBiome(null, null, 0, 0, 0))));
                assertEquals(spelling, key.toString(), biome.getGroundBiomeKey(null, null, 0, 0, 0));
                assertEquals(spelling, key.toString(), keyOf(bukkitBiome(biome.getAuthoredSkyBiome(null, null, 0, 0, 0))));
                assertEquals(spelling, key.toString(), biome.getSkyBiomeKey(null, null, 0, 0, 0));
                assertEquals(spelling, key.toString(), keyOf(biome.resolveVanillaDerivative(BukkitBiomePolicy::authoredVanillaBiome)));
                assertEquals(spelling, key.toString(), biome.getVanillaDerivativeKey());
            }
        }
    }

    @Test
    public void aSingleScatterEntryWinsOverTheDerivativeEitherWay() {
        for (NamespacedKey key : registry.keySet()) {
            IrisBiome biome = new IrisBiome().setDerivative("minecraft:plains")
                    .setBiomeScatter(new KList<>(key.getKey())).setBiomeSkyScatter(new KList<>(key.toString()));

            assertEquals(key.toString(), keyOf(bukkitBiome(biome.getAuthoredGroundBiome(null, null, 0, 0, 0))));
            assertEquals(key.toString(), biome.getGroundBiomeKey(null, null, 0, 0, 0));
            assertEquals(key.toString(), keyOf(bukkitBiome(biome.getAuthoredSkyBiome(null, null, 0, 0, 0))));
            assertEquals(key.toString(), biome.getSkyBiomeKey(null, null, 0, 0, 0));
        }
    }

    @Test
    public void aVanillaDerivativeOverridesTheDerivativeEitherWay() {
        IrisBiome biome = new IrisBiome().setDerivative("plains").setVanillaDerivative("minecraft:desert");

        assertEquals("minecraft:desert", keyOf(biome.resolveVanillaDerivative(BukkitBiomePolicy::authoredVanillaBiome)));
        assertEquals("minecraft:desert", biome.getVanillaDerivativeKey());
    }

    @Test
    public void aVanillaDerivativeTheBukkitRegistryRejectsFallsBackToTheDerivativeOnBukkitOnly() {
        IrisBiome biome = new IrisBiome().setDerivative("minecraft:desert").setVanillaDerivative("PLAINS");

        assertEquals("minecraft:desert", keyOf(biome.resolveVanillaDerivative(BukkitBiomePolicy::authoredVanillaBiome)));
        assertEquals("minecraft:PLAINS", biome.getVanillaDerivativeKey());
    }

    @Test
    public void multipleScatterEntriesPickTheSameBiomeAtEveryPositionEitherWay() {
        List<String> scatter = registry.keySet().stream().limit(7).map(NamespacedKey::getKey).toList();
        List<String> skyScatter = registry.keySet().stream().skip(7).limit(4).map(NamespacedKey::toString).toList();
        IrisBiome biome = spy(new IrisBiome().setDerivative("plains")
                .setBiomeScatter(new KList<>(scatter)).setBiomeSkyScatter(new KList<>(skyScatter)));
        doReturn(new CNG(new RNG(9137L), 1D, 1).scale(0.1D)).when(biome).getBiomeGenerator(any(), any());
        Set<String> groundPicks = new HashSet<>();

        for (int step = 0; step < GRID_STEPS * GRID_STEPS; step++) {
            double x = (step % GRID_STEPS) * GRID_SPACING_BLOCKS;
            double z = (step / GRID_STEPS) * GRID_SPACING_BLOCKS - 300D;
            String ground = biome.getGroundBiomeKey(null, null, x, 40D, z);

            assertEquals(ground, keyOf(bukkitBiome(biome.getAuthoredGroundBiome(null, null, x, 40D, z))));
            assertEquals(biome.getSkyBiomeKey(null, null, x, 90D, z), keyOf(bukkitBiome(biome.getAuthoredSkyBiome(null, null, x, 90D, z))));
            groundPicks.add(ground);
        }
        assertTrue("the grid must cross several scatter entries to mean anything: " + groundPicks, groundPicks.size() > 3);
    }

    @Test
    public void aFailingGroundScatterPickFallsBackToTheFirstEntryOnlyOnTheAuthoredPath() {
        IllegalStateException failure = new IllegalStateException("noise failed");
        CNG failingGenerator = spy(new CNG(new RNG(9137L), 1D, 1));
        doThrow(failure).when(failingGenerator).fit(anyInt(), anyInt(), any(double[].class));
        doThrow(failure).when(failingGenerator).fit(anyInt(), anyInt(), anyDouble(), anyDouble(), anyDouble());
        IrisBiome biome = spy(new IrisBiome().setDerivative("plains")
                .setBiomeScatter(new KList<>(List.of("desert", "forest", "taiga")))
                .setBiomeSkyScatter(new KList<>(List.of("badlands", "jungle"))));
        doReturn(failingGenerator).when(biome).getBiomeGenerator(any(), any());

        assertEquals("desert", biome.getAuthoredGroundBiome(null, null, 0, 0, 0));
        assertSame(failure, assertThrows(IllegalStateException.class, () -> biome.getAuthoredSkyBiome(null, null, 0, 0, 0)));
        assertSame(failure, assertThrows(IllegalStateException.class, () -> biome.getGroundBiomeKey(null, null, 0, 0, 0)));
        assertSame(failure, assertThrows(IllegalStateException.class, () -> biome.getSkyBiomeKey(null, null, 0, 0, 0)));
    }

    @Test
    public void spellingsTheBukkitRegistryRejectsAreTheOnlyDisagreement() {
        Map<String, String> bukkitPicks = new LinkedHashMap<>();
        Map<String, String> keyPicks = new LinkedHashMap<>();
        for (String spelling : List.of("PLAINS", "Minecraft:Plains", " plains", "plains ", "minecraft:not_a_biome", "custom:plains")) {
            IrisBiome biome = new IrisBiome().setDerivative(spelling);
            bukkitPicks.put(spelling, keyOf(bukkitBiome(biome.getAuthoredGroundBiome(null, null, 0, 0, 0))));
            keyPicks.put(spelling, biome.getGroundBiomeKey(null, null, 0, 0, 0));
        }

        Map<String, String> expectedBukkit = new LinkedHashMap<>();
        Map<String, String> expectedKeys = new LinkedHashMap<>();
        expectedBukkit.put("PLAINS", null);
        expectedKeys.put("PLAINS", "minecraft:PLAINS");
        expectedBukkit.put("Minecraft:Plains", null);
        expectedKeys.put("Minecraft:Plains", "Minecraft:Plains");
        expectedBukkit.put(" plains", null);
        expectedKeys.put(" plains", "minecraft:plains");
        expectedBukkit.put("plains ", null);
        expectedKeys.put("plains ", "minecraft:plains");
        expectedBukkit.put("minecraft:not_a_biome", null);
        expectedKeys.put("minecraft:not_a_biome", "minecraft:not_a_biome");
        expectedBukkit.put("custom:plains", null);
        expectedKeys.put("custom:plains", "custom:plains");
        assertEquals(expectedBukkit, bukkitPicks);
        assertEquals(expectedKeys, keyPicks);
    }

    private static Biome standIn(NamespacedKey key) {
        return (Biome) Proxy.newProxyInstance(Biome.class.getClassLoader(), new Class<?>[]{Biome.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "getKey" -> key;
                    case "hashCode" -> key.hashCode();
                    case "equals" -> proxy == arguments[0];
                    case "toString" -> key.toString();
                    default -> null;
                });
    }

    private static Biome bukkitBiome(String authoredBiome) {
        return BukkitBiomePolicy.authoredVanillaBiome(authoredBiome);
    }

    private String keyOf(Biome biome) {
        return biome == null ? null : keysByBiome.get(biome);
    }

    private static List<String> vanillaBiomePaths() {
        List<String> paths = new ArrayList<>();
        for (Field field : Biome.class.getFields()) {
            if (Modifier.isStatic(field.getModifiers()) && field.getType() == Biome.class && !"CUSTOM".equals(field.getName())) {
                paths.add(field.getName().toLowerCase(Locale.ROOT));
            }
        }
        return paths;
    }
}
