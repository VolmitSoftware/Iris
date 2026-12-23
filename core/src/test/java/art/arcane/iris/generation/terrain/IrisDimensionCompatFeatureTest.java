package art.arcane.iris.generation.terrain;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.subterrain.IrisSubterrainFeature;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.ResourceLoader;
import art.arcane.iris.pack.validation.CompatAction;
import art.arcane.iris.pack.validation.CompatFinding;
import art.arcane.iris.pack.validation.CompatRegistry;
import art.arcane.iris.pack.validation.CompatStatus;
import art.arcane.iris.pack.validation.ContentGate;
import art.arcane.iris.pack.validation.PackCompatReport;
import art.arcane.iris.testsupport.PackCompatFixtures;
import art.arcane.volmlib.util.collection.KList;
import org.junit.Test;

import java.util.List;
import java.util.Map;

import static art.arcane.iris.testsupport.PackCompatFixtures.biome;
import static art.arcane.iris.testsupport.PackCompatFixtures.exclude;
import static art.arcane.iris.testsupport.PackCompatFixtures.find;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class IrisDimensionCompatFeatureTest {
    private static final String MISSING_BIOME = "minecraft:ice_caves";

    private final PackCompatReport report = new PackCompatReport();

    @SuppressWarnings("unchecked")
    private IrisDimension dimension(IrisSubterrainFeature... features) {
        IrisData data = PackCompatFixtures.data(report);
        ResourceLoader<IrisBiome> biomes = mock(ResourceLoader.class);
        when(data.getBiomeLoader()).thenReturn(biomes);
        IrisBiome lush = biome("carving/lush");
        IrisBiome ice = exclude(biome("carving/ice-caves"), CompatRegistry.BIOME, MISSING_BIOME);
        when(biomes.load("carving/lush")).thenReturn(lush);
        when(biomes.load("carving/ice-caves")).thenReturn(ice);
        IrisDimension dimension = new IrisDimension().setSubterrainFeatures(new KList<>(features));
        dimension.setLoadKey("overworld");
        dimension.setLoader(data);
        return dimension;
    }

    private static IrisSubterrainFeature feature(String id, String biome, String childBiome) {
        return new IrisSubterrainFeature().setId(id).setBiome(biome).setChildBiome(childBiome);
    }

    @Test
    public void aFeatureWhoseBiomeIsExcludedIsDropped() {
        IrisDimension dimension = dimension(
                feature("green", "carving/lush", ""),
                feature("ice", "carving/ice-caves", "carving/lush"));

        CompatStatus status = dimension.evaluateCompat(new ContentGate(null, Map.of(), report));

        assertFalse(status.excluded());
        assertEquals(List.of("green"), dimension.getSubterrainFeatures().stream().map(IrisSubterrainFeature::getId).toList());
        CompatFinding dropped = find(report, CompatAction.DROPPED, "dimension", "overworld");
        assertNotNull(dropped);
        assertEquals(MISSING_BIOME, dropped.key());
        assertEquals("subterrainFeatures[1].biome carving/ice-caves", dropped.detail());
    }

    @Test
    public void aFeatureWhoseChildBiomeIsExcludedKeepsItsOwnBiomeThroughout() {
        IrisDimension dimension = dimension(feature("green", "carving/lush", "carving/ice-caves"));

        dimension.evaluateCompat(new ContentGate(null, Map.of(), report));

        assertEquals(1, dimension.getSubterrainFeatures().size());
        assertEquals("carving/lush", dimension.getSubterrainFeatures().get(0).getBiome());
        assertEquals("", dimension.getSubterrainFeatures().get(0).getChildBiome());
        CompatFinding dropped = find(report, CompatAction.DROPPED, "dimension", "overworld");
        assertNotNull(dropped);
        assertEquals("subterrainFeatures[0].childBiome carving/ice-caves", dropped.detail());
    }

    @Test
    public void featuresWithoutOrWithAvailableBiomesStay() {
        IrisDimension dimension = dimension(feature("plain", "", ""), feature("green", "carving/lush", "carving/lush"));

        dimension.evaluateCompat(new ContentGate(null, Map.of(), report));

        assertEquals(2, dimension.getSubterrainFeatures().size());
        assertNull(find(report, CompatAction.DROPPED, "dimension", "overworld"));
    }
}
