package art.arcane.iris.generation.terrain;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisBiomeEntry;
import art.arcane.iris.generation.biome.IrisFloatingChildBiomes;
import art.arcane.iris.generation.hydrology.config.IrisHydrology;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyPolicy;
import art.arcane.iris.testsupport.PackCompatFixtures;

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.ResourceLoader;
import art.arcane.volmlib.util.collection.KList;
import com.google.gson.Gson;
import org.junit.Test;

import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class IrisDimensionReachableBiomesTest {
    @Test
    @SuppressWarnings("unchecked")
    public void includesOutOfPoolFocusBiomeAndRegion() {
        IrisDimension dimension = new IrisDimension()
                .setRegions(IrisRegionEntry.plainList("declared"))
                .setFocus("focused-biome")
                .setFocusRegion("focused-region");
        IrisRegion declared = new IrisRegion().setLandBiomes(IrisBiomeEntry.plainList("declared-biome"));
        IrisRegion focused = new IrisRegion().setLandBiomes(IrisBiomeEntry.plainList("focused-region-biome"));
        declared.setLoadKey("declared");
        focused.setLoadKey("focused-region");
        IrisBiome declaredBiome = biome("declared-biome");
        IrisBiome focusedBiome = biome("focused-biome");
        IrisBiome focusedRegionBiome = biome("focused-region-biome");

        IrisData data = mock(IrisData.class);
        ResourceLoader<IrisRegion> regionLoader = mock(ResourceLoader.class);
        ResourceLoader<IrisBiome> biomeLoader = mock(ResourceLoader.class);
        when(data.getRegionLoader()).thenReturn(regionLoader);
        when(data.getBiomeLoader()).thenReturn(biomeLoader);
        when(regionLoader.load("declared")).thenReturn(declared);
        when(regionLoader.load("focused-region")).thenReturn(focused);
        when(biomeLoader.load("declared-biome")).thenReturn(declaredBiome);
        when(biomeLoader.load("focused-biome")).thenReturn(focusedBiome);
        when(biomeLoader.load("focused-region-biome")).thenReturn(focusedRegionBiome);

        Set<String> regionKeys = dimension.getAllRegions(() -> data).stream()
                .map(IrisRegion::getLoadKey)
                .collect(Collectors.toSet());
        Set<String> biomeKeys = dimension.getReachableBiomes(() -> data).stream()
                .map(IrisBiome::getLoadKey)
                .collect(Collectors.toSet());

        assertEquals(Set.of("declared", "focused-region"), regionKeys);
        assertEquals(Set.of("declared-biome", "focused-biome", "focused-region-biome"), biomeKeys);
    }

    @Test
    @SuppressWarnings("unchecked")
    public void structureBiomesCoverEveryRoleOfABiome() {
        IrisDimension dimension = new IrisDimension().setRegions(IrisRegionEntry.plainList("region"));
        IrisRegion region = new IrisRegion().setLandBiomes(IrisBiomeEntry.plainList("forest", "ocean"));
        region.setLoadKey("region");
        IrisData data = mock(IrisData.class);
        ResourceLoader<IrisRegion> regionLoader = mock(ResourceLoader.class);
        ResourceLoader<IrisBiome> biomeLoader = mock(ResourceLoader.class);
        when(data.getRegionLoader()).thenReturn(regionLoader);
        when(data.getBiomeLoader()).thenReturn(biomeLoader);
        when(regionLoader.load("region")).thenReturn(region);
        IrisBiome forest = biome("forest").setDerivative("minecraft:forest");
        IrisBiome ocean = biome("ocean").setDerivative("deep_ocean");
        when(data.getGson()).thenReturn(new Gson());
        forest.setLoader(data);
        ocean.setLoader(data);
        when(biomeLoader.load("forest")).thenReturn(forest);
        when(biomeLoader.load("ocean")).thenReturn(ocean);

        Set<String> keys = dimension.getStructureBiomeKeys(() -> data);

        assertEquals(Set.of("minecraft:forest", "minecraft:the_void", "minecraft:beach", "minecraft:deep_ocean"), keys);
        for (InferredType type : InferredType.values()) {
            assertTrue(keys.contains(forest.withInferredType(type).getStructureDerivativeKey()));
            assertTrue(keys.contains(ocean.withInferredType(type).getStructureDerivativeKey()));
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    public void includesExactRecursiveGenerationClosure() {
        IrisDimensionCarvingEntry deepBand = new IrisDimensionCarvingEntry()
                .setId("global-deep-band")
                .setBiome("deep-root");
        IrisDimensionCarvingEntry disabledBand = new IrisDimensionCarvingEntry()
                .setId("disabled-band")
                .setEnabled(false)
                .setBiome("disabled-deep");
        IrisDimensionCarvingEntry floatingCarvingEntry = new IrisDimensionCarvingEntry()
                .setId("floating-carving-entry")
                .setEnabled(false)
                .setBiome("entry-floating-carve");
        IrisDimension dimension = new IrisDimension().setRegions(IrisRegionEntry.plainList("reachable", "missing"));
        dimension.setCarving(new KList<>(deepBand, disabledBand, floatingCarvingEntry));
        IrisRegion reachable = new IrisRegion()
                .setLandBiomes(IrisBiomeEntry.plainList("parent", "shared"))
                .setSeaBiomes(IrisBiomeEntry.plainList("shared"));
        IrisBiome parent = biome("parent")
                .setChildren(IrisBiomeEntry.plainList("child", "shared"))
                .setCarvingBiome("carve")
                .setFloatingChildBiomes(new KList<>(floating("floating-target", "direct-floating-carve")));
        IrisBiome child = biome("child").setChildren(IrisBiomeEntry.plainList("parent"));
        IrisBiome shared = biome("shared");
        IrisBiome carve = biome("carve");
        IrisBiome floatingTarget = biome("floating-target")
                .setChildren(IrisBiomeEntry.plainList("floating-child"))
                .setCarvingBiome("floating-carve");
        IrisBiome floatingChild = biome("floating-child")
                .setFloatingChildBiomes(new KList<>(floating("nested-floating", "floating-carving-entry")));
        IrisBiome floatingCarve = biome("floating-carve");
        IrisBiome directFloatingCarve = biome("direct-floating-carve");
        IrisBiome entryFloatingCarve = biome("entry-floating-carve");
        IrisBiome shadowedFloatingCarve = biome("floating-carving-entry");
        IrisBiome nestedFloating = biome("nested-floating")
                .setFloatingChildBiomes(new KList<>(floating("parent")));
        IrisBiome deepRoot = biome("deep-root").setChildren(IrisBiomeEntry.plainList("deep-child"));
        IrisBiome deepChild = biome("deep-child").setCarvingBiome("deep-carve");
        IrisBiome deepCarve = biome("deep-carve")
                .setFloatingChildBiomes(new KList<>(floating("deep-floating")));
        IrisBiome deepFloating = biome("deep-floating").setChildren(IrisBiomeEntry.plainList("deep-root"));
        IrisBiome disabledDeep = biome("disabled-deep");
        IrisBiome unused = biome("unused");

        IrisData data = mock(IrisData.class);
        ResourceLoader<IrisRegion> regionLoader = mock(ResourceLoader.class);
        ResourceLoader<IrisBiome> biomeLoader = mock(ResourceLoader.class);
        when(data.getRegionLoader()).thenReturn(regionLoader);
        when(data.getBiomeLoader()).thenReturn(biomeLoader);
        when(regionLoader.load("reachable")).thenReturn(reachable);
        when(biomeLoader.load("parent")).thenReturn(parent);
        when(biomeLoader.load("child")).thenReturn(child);
        when(biomeLoader.load("shared")).thenReturn(shared);
        when(biomeLoader.load("carve")).thenReturn(carve);
        when(biomeLoader.load("floating-target")).thenReturn(floatingTarget);
        when(biomeLoader.load("floating-child")).thenReturn(floatingChild);
        when(biomeLoader.load("floating-carve")).thenReturn(floatingCarve);
        when(biomeLoader.load("direct-floating-carve")).thenReturn(directFloatingCarve);
        when(biomeLoader.load("entry-floating-carve")).thenReturn(entryFloatingCarve);
        when(biomeLoader.load("floating-carving-entry")).thenReturn(shadowedFloatingCarve);
        when(biomeLoader.load("nested-floating")).thenReturn(nestedFloating);
        when(biomeLoader.load("deep-root")).thenReturn(deepRoot);
        when(biomeLoader.load("deep-child")).thenReturn(deepChild);
        when(biomeLoader.load("deep-carve")).thenReturn(deepCarve);
        when(biomeLoader.load("deep-floating")).thenReturn(deepFloating);
        when(biomeLoader.load("disabled-deep")).thenReturn(disabledDeep);
        when(biomeLoader.load("unused")).thenReturn(unused);

        KList<IrisBiome> biomes = dimension.getReachableBiomes(() -> data);
        Set<String> keys = biomes.stream().map(IrisBiome::getLoadKey).collect(Collectors.toSet());

        assertEquals(Set.of(
                "parent", "child", "shared", "carve",
                "floating-target", "floating-child", "floating-carve", "direct-floating-carve",
                "entry-floating-carve", "nested-floating",
                "deep-root", "deep-child", "deep-carve", "deep-floating"
        ), keys);
        assertEquals(keys.size(), biomes.size());
    }

    @Test(timeout = 20_000L)
    @SuppressWarnings("unchecked")
    public void terminatesMixedDependencyCyclesWithoutReloadingBiomes() {
        IrisDimension dimension = new IrisDimension().setRegions(IrisRegionEntry.plainList("reachable"));
        IrisRegion reachable = new IrisRegion().setLandBiomes(IrisBiomeEntry.plainList("a"));
        IrisBiome a = biome("a").setChildren(IrisBiomeEntry.plainList("b"));
        IrisBiome b = biome("b").setCarvingBiome("c");
        IrisBiome c = biome("c").setFloatingChildBiomes(new KList<>(floating("d", "a")));
        IrisBiome d = biome("d")
                .setChildren(IrisBiomeEntry.plainList("a"))
                .setFloatingChildBiomes(new KList<>(floating("b")));

        IrisData data = mock(IrisData.class);
        ResourceLoader<IrisRegion> regionLoader = mock(ResourceLoader.class);
        ResourceLoader<IrisBiome> biomeLoader = mock(ResourceLoader.class);
        when(data.getRegionLoader()).thenReturn(regionLoader);
        when(data.getBiomeLoader()).thenReturn(biomeLoader);
        when(regionLoader.load("reachable")).thenReturn(reachable);
        when(biomeLoader.load("a")).thenReturn(a);
        when(biomeLoader.load("b")).thenReturn(b);
        when(biomeLoader.load("c")).thenReturn(c);
        when(biomeLoader.load("d")).thenReturn(d);

        KList<IrisBiome> biomes = dimension.getReachableBiomes(() -> data);
        Set<String> keys = biomes.stream().map(IrisBiome::getLoadKey).collect(Collectors.toSet());

        assertEquals(Set.of("a", "b", "c", "d"), keys);
        assertEquals(keys.size(), biomes.size());
        verify(biomeLoader, times(1)).load("a");
        verify(biomeLoader, times(1)).load("b");
        verify(biomeLoader, times(1)).load("c");
        verify(biomeLoader, times(1)).load("d");
    }

    @Test
    @SuppressWarnings("unchecked")
    public void excludesUnavailableCavePoolFromReachableClosure() {
        IrisDimension dimension = new IrisDimension().setRegions(IrisRegionEntry.plainList("reachable"));
        IrisRegion reachable = new IrisRegion()
                .setLandBiomes(IrisBiomeEntry.plainList("plains"))
                .setCaveBiomes(IrisBiomeEntry.plainList("carving/sulfur"));
        IrisBiome plains = biome("plains");
        IrisBiome sulfur = PackCompatFixtures.excludeBlock(biome("carving/sulfur"))
                .setChildren(IrisBiomeEntry.plainList("carving/sulfur-hollows"));

        IrisData data = mock(IrisData.class);
        ResourceLoader<IrisRegion> regionLoader = mock(ResourceLoader.class);
        ResourceLoader<IrisBiome> biomeLoader = mock(ResourceLoader.class);
        when(data.getRegionLoader()).thenReturn(regionLoader);
        when(data.getBiomeLoader()).thenReturn(biomeLoader);
        when(regionLoader.load("reachable")).thenReturn(reachable);
        when(biomeLoader.load("plains")).thenReturn(plains);
        when(biomeLoader.load("carving/sulfur")).thenReturn(sulfur);

        Set<String> keys = dimension.getReachableBiomes(() -> data).stream()
                .map(IrisBiome::getLoadKey)
                .collect(Collectors.toSet());

        assertEquals(Set.of("plains"), keys);
        verify(biomeLoader, never()).load("carving/sulfur-hollows");
    }

    @Test
    @SuppressWarnings("unchecked")
    public void includesHydrologyShoreBiomesOnlyWhereAWidthPlacesThem() {
        IrisDimension dimension = new IrisDimension()
                .setRegions(IrisRegionEntry.plainList("reachable"))
                .setHydrologyPolicy(new IrisHydrologyPolicy().setShoreBiomes(new KList<>("dimension-shore")));
        IrisRegion reachable = new IrisRegion()
                .setLandBiomes(IrisBiomeEntry.plainList("root", "plain"))
                .setHydrologyPolicy(new IrisHydrologyPolicy().setShoreBiomes(new KList<>("region-shore")));
        IrisBiome root = biome("root").setHydrologyPolicy(new IrisHydrologyPolicy().setShoreBiomes(new KList<>("biome-shore")));
        IrisBiome regionShore = biome("region-shore").setChildren(IrisBiomeEntry.plainList("shore-child"));

        IrisData data = mock(IrisData.class);
        ResourceLoader<IrisRegion> regionLoader = mock(ResourceLoader.class);
        ResourceLoader<IrisBiome> biomeLoader = mock(ResourceLoader.class);
        when(data.getRegionLoader()).thenReturn(regionLoader);
        when(data.getBiomeLoader()).thenReturn(biomeLoader);
        when(regionLoader.load("reachable")).thenReturn(reachable);
        when(biomeLoader.load("root")).thenReturn(root);
        when(biomeLoader.load("plain")).thenReturn(biome("plain"));
        when(biomeLoader.load("dimension-shore")).thenReturn(biome("dimension-shore"));
        when(biomeLoader.load("region-shore")).thenReturn(regionShore);
        when(biomeLoader.load("shore-child")).thenReturn(biome("shore-child"));
        when(biomeLoader.load("biome-shore")).thenReturn(biome("biome-shore"));

        assertEquals(Set.of("root", "plain"), reachableKeys(dimension, data));
        dimension.setHydrology(new IrisHydrology().setEnabled(true));
        assertEquals(Set.of("root", "plain"), reachableKeys(dimension, data));
        dimension.getHydrologyPolicy().setShoreBiomeWidth(3);
        assertEquals(Set.of("root", "plain", "region-shore", "shore-child", "biome-shore"), reachableKeys(dimension, data));
        dimension.setHydrology(new IrisHydrology().setEnabled(false));
        assertEquals(Set.of("root", "plain"), reachableKeys(dimension, data));
        dimension.setHydrology(new IrisHydrology().setEnabled(true));
        reachable.getHydrologyPolicy().setShoreBiomeWidth(0);
        assertEquals(Set.of("root", "plain"), reachableKeys(dimension, data));
        root.getHydrologyPolicy().setShoreBiomeWidth(2);
        assertEquals(Set.of("root", "plain", "biome-shore"), reachableKeys(dimension, data));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void aParentWidthReachesTheShoreListOfItsChildren() {
        IrisDimension dimension = new IrisDimension()
                .setRegions(IrisRegionEntry.plainList("reachable"))
                .setHydrology(new IrisHydrology().setEnabled(true));
        IrisRegion reachable = new IrisRegion().setLandBiomes(IrisBiomeEntry.plainList("parent"));
        IrisBiome parent = biome("parent").setChildren(IrisBiomeEntry.plainList("child"));
        IrisBiome child = biome("child").setHydrologyPolicy(new IrisHydrologyPolicy().setShoreBiomes(new KList<>("child-shore")));

        IrisData data = mock(IrisData.class);
        ResourceLoader<IrisRegion> regionLoader = mock(ResourceLoader.class);
        ResourceLoader<IrisBiome> biomeLoader = mock(ResourceLoader.class);
        when(data.getRegionLoader()).thenReturn(regionLoader);
        when(data.getBiomeLoader()).thenReturn(biomeLoader);
        when(regionLoader.load("reachable")).thenReturn(reachable);
        when(biomeLoader.load("parent")).thenReturn(parent);
        when(biomeLoader.load("child")).thenReturn(child);
        when(biomeLoader.load("child-shore")).thenReturn(biome("child-shore"));

        assertEquals(Set.of("parent", "child"), reachableKeys(dimension, data));
        parent.setHydrologyPolicy(new IrisHydrologyPolicy().setShoreBiomeWidth(5));
        assertEquals(Set.of("parent", "child", "child-shore"), reachableKeys(dimension, data));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void caveBiomesAreTheRegionCaveBiomesAndTheEnabledCarvingBands() {
        IrisDimension dimension = new IrisDimension().setRegions(IrisRegionEntry.plainList("tropical"));
        dimension.setCarving(new KList<>(
                new IrisDimensionCarvingEntry().setId("deep").setBiome("deep-dark"),
                new IrisDimensionCarvingEntry().setId("off").setEnabled(false).setBiome("disabled-band")));
        IrisRegion tropical = new IrisRegion()
                .setLandBiomes(IrisBiomeEntry.plainList("volcanoes"))
                .setShoreBiomes(IrisBiomeEntry.plainList("beach"))
                .setCaveBiomes(IrisBiomeEntry.plainList("hollow", "magma", "missing"));
        tropical.setLoadKey("tropical");
        IrisBiome volcanoes = biome("volcanoes").setCarvingBiome("magma").setChildren(IrisBiomeEntry.plainList("ash"));

        IrisData data = mock(IrisData.class);
        ResourceLoader<IrisRegion> regionLoader = mock(ResourceLoader.class);
        ResourceLoader<IrisBiome> biomeLoader = mock(ResourceLoader.class);
        when(data.getRegionLoader()).thenReturn(regionLoader);
        when(data.getBiomeLoader()).thenReturn(biomeLoader);
        when(regionLoader.load("tropical")).thenReturn(tropical);
        when(biomeLoader.load("volcanoes")).thenReturn(volcanoes);
        when(biomeLoader.load("ash")).thenReturn(biome("ash"));
        when(biomeLoader.load("beach")).thenReturn(biome("beach"));
        when(biomeLoader.load("hollow")).thenReturn(biome("hollow"));
        when(biomeLoader.load("magma")).thenReturn(biome("magma"));
        when(biomeLoader.load("deep-dark")).thenReturn(biome("deep-dark"));
        when(biomeLoader.load("disabled-band")).thenReturn(biome("disabled-band"));

        KList<IrisBiome> caves = dimension.getReachableCaveBiomes(() -> data);

        assertEquals(Set.of("hollow", "magma", "deep-dark"), caves.stream().map(IrisBiome::getLoadKey).collect(Collectors.toSet()));
        assertEquals(3, caves.size());
    }

    @Test
    @SuppressWarnings("unchecked")
    public void waterCavesBringTheirBiomesAlong() {
        IrisHydrology hydrology = new IrisHydrology().setEnabled(true);
        hydrology.getUnderground().getGrottos().setBiome("sea-cave");
        hydrology.getUnderground().getSinkingRivers().setBiome("sink");
        IrisDimension dimension = new IrisDimension().setRegions(new KList<>()).setHydrology(hydrology);
        IrisData data = mock(IrisData.class);
        ResourceLoader<IrisRegion> regionLoader = mock(ResourceLoader.class);
        ResourceLoader<IrisBiome> biomeLoader = mock(ResourceLoader.class);
        when(data.getRegionLoader()).thenReturn(regionLoader);
        when(data.getBiomeLoader()).thenReturn(biomeLoader);
        when(biomeLoader.load("sea-cave")).thenReturn(biome("sea-cave"));
        when(biomeLoader.load("sink")).thenReturn(biome("sink"));

        assertEquals(Set.of("sea-cave", "sink"), reachableKeys(dimension, data));
        assertEquals(2, dimension.getReachableCaveBiomes(() -> data).size());
        hydrology.getUnderground().getSinkingRivers().setEnabled(false);
        assertEquals(Set.of("sea-cave"), reachableKeys(dimension, data));
        hydrology.setEnabled(false);
        assertEquals(Set.of(), reachableKeys(dimension, data));
    }

    private static Set<String> reachableKeys(IrisDimension dimension, IrisData data) {
        return dimension.getReachableBiomes(() -> data).stream()
                .map(IrisBiome::getLoadKey)
                .collect(Collectors.toSet());
    }

    private IrisBiome biome(String loadKey) {
        IrisBiome biome = new IrisBiome();
        biome.setLoadKey(loadKey);
        return biome;
    }

    private IrisFloatingChildBiomes floating(String biomeKey) {
        return new IrisFloatingChildBiomes().setBiome(biomeKey);
    }

    private IrisFloatingChildBiomes floating(String biomeKey, String carvingKey) {
        return floating(biomeKey).setCarving(carvingKey);
    }
}
