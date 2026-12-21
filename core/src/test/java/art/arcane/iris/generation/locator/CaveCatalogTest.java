package art.arcane.iris.generation.locator;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisBiomeEntry;
import art.arcane.iris.generation.cave.IrisCave;
import art.arcane.iris.generation.cave.TestSettings;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.pack.loading.ResourceLoader;
import art.arcane.volmlib.util.collection.KList;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class CaveCatalogTest {
    @Test
    public void shortKeysMustBeUniqueAndFullKeysWin() {
        var keys = List.of("shapes/frozen/ice-caves", "shapes/other/ice-caves", "shapes/frozen/blue-ice");
        assertNull(CaveCatalog.resolve(keys, "ice-caves"));
        assertEquals(keys.get(0), CaveCatalog.resolve(keys, keys.get(0)));
        assertEquals(keys.get(2), CaveCatalog.resolve(keys, "BLUE-ICE"));
        assertEquals("ice", CaveCatalog.resolve(List.of("frozen/ice", "other/ice", "ice"), "ice"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void surfaceAndCaveBiomesHaveSeparateChildrenAndDesignsRespectDisabledCarving() {
        var engine = mock(Engine.class);
        var dimension = spy(new IrisDimension());
        var region = new IrisRegion().setLandBiomes(IrisBiomeEntry.plainList("frozen/ice-spikes"))
                .setCaveBiomes(IrisBiomeEntry.plainList("carving/ice-caves"));
        doReturn(new KList<>(region)).when(dimension).getAllRegions(engine);
        when(engine.getDimension()).thenReturn(dimension);
        var spikes = biome("frozen/ice-spikes");
        var parent = biome("carving/ice-caves").setChildren(IrisBiomeEntry.plainList("carving/ice-caves-hollows"));
        var child = biome("carving/ice-caves-hollows");
        when(engine.getAllBiomes()).thenReturn(new KList<>(spikes, parent, child));
        var cave = TestSettings.of(IrisCave.class, "{\"cavern\":{\"size\":32}}");
        cave.setLoadKey("shapes/frozen/ice-caves");
        ResourceLoader<IrisCave> loader = mock(ResourceLoader.class);
        when(loader.load(cave.getLoadKey())).thenReturn(cave);
        parent.setCaves(new KList<>(cave.getLoadKey()));
        parent.bindCaves(loader);
        assertEquals(List.of(spikes), CaveCatalog.biomes(engine, false));
        assertEquals(List.of(parent, child), CaveCatalog.biomes(engine, true));
        assertSame(cave, CaveCatalog.designs(engine).get(cave.getLoadKey()));
        dimension.setCarvingEnabled(false);
        assertTrue(CaveCatalog.designs(engine).isEmpty());
    }

    private static IrisBiome biome(String key) {
        var biome = new IrisBiome();
        biome.setLoadKey(key);
        return biome;
    }
}
