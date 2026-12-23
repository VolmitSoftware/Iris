package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.cave.CaveHost;
import art.arcane.iris.generation.cave.IrisCave;
import art.arcane.iris.generation.cave.IrisCaveProfile;
import art.arcane.iris.generation.cave.TestSettings;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class CaveObjectHostsTest {
    private final IrisBiome moss = biome("carving/moss");
    private final IrisBiome ice = biome("carving/ice");
    private final IrisBiome deep = biome("carving/deep");
    private final IrisBiome crystal = biome("carving/crystal");

    @Test
    public void everyCaveBiomeInTheChunkHostsItsOwnColumns() {
        CaveObjectHosts.Layer region = (x, z) -> x < 24 ? moss : ice;

        List<CaveObjectHosts.Host> hosts = CaveObjectHosts.resolve(16, 32, List.of(region), List.of(), List.of());

        assertEquals(List.of(moss, ice), biomes(hosts));
        assertTrue(hosts.get(0).ownsColumn(23, 40));
        assertFalse(hosts.get(0).ownsColumn(24, 40));
        assertTrue(hosts.get(1).ownsColumn(24, 40));
    }

    @Test
    public void depthBandsHostObjectsBelowTheRegionBiome() {
        List<CaveObjectHosts.Host> hosts = CaveObjectHosts.resolve(0, 0, List.of((x, z) -> moss, (x, z) -> deep), List.of(), List.of());

        assertEquals(List.of(moss, deep), biomes(hosts));
        assertTrue(hosts.get(1).ownsColumn(3, 3));
    }

    @Test
    public void oneBiomeInSeveralLayersIsHostedOnce() {
        List<CaveObjectHosts.Host> hosts = CaveObjectHosts.resolve(0, 0,
                List.of((x, z) -> x < 8 ? moss : ice, (x, z) -> moss), List.of(moss), List.of(moss));

        assertEquals(List.of(moss, ice), biomes(hosts));
        assertTrue(hosts.get(0).ownsColumn(12, 0));
    }

    @Test
    public void shapeBiomesOwnEveryColumnButGiveUpForeignAnchors() {
        List<CaveObjectHosts.Host> hosts = CaveObjectHosts.resolve(0, 0, List.of((x, z) -> moss), List.of(crystal), List.of(deep));

        assertEquals(List.of(moss, crystal, deep), biomes(hosts));
        assertTrue(hosts.get(1).ownsColumn(9, 9));
        assertFalse(hosts.get(0).endsAtForeignAnchor());
        assertTrue(hosts.get(1).endsAtForeignAnchor());
        assertFalse(hosts.get(2).endsAtForeignAnchor());
    }

    @Test
    public void columnsWithoutACaveBiomeAreSkipped() {
        List<CaveObjectHosts.Host> hosts = CaveObjectHosts.resolve(0, 0, List.of((x, z) -> x < 8 ? null : moss), List.of(), List.of());

        assertEquals(List.of(moss), biomes(hosts));
        assertFalse(hosts.getFirst().ownsColumn(2, 2));
    }

    @Test
    public void theNoiseAndTheShapesOfAHostBothBringTheirBiomes() {
        IrisCaveProfile noise = new IrisCaveProfile();
        noise.setEnabled(true).setBiome("moss");
        IrisCave hall = TestSettings.of(IrisCave.class, "{\"biome\":\"ice\",\"cavern\":{\"pillars\":{\"biome\":\"crystal\"}}}");
        hall.setLoadKey("hall");
        CaveHost host = mock(CaveHost.class);
        when(host.getCaveBindings()).thenReturn(new CaveHost.Bindings(noise, List.of(hall)));
        when(host.getCaveMode()).thenReturn(CaveHost.Mode.ADD);

        assertEquals(List.of("moss", "ice", "crystal"), List.copyOf(CaveObjectHosts.painted(List.of(host))));

        when(host.getCaveMode()).thenReturn(CaveHost.Mode.DISABLE);
        assertEquals(List.of("moss"), List.copyOf(CaveObjectHosts.painted(List.of(host))));
    }

    private static List<IrisBiome> biomes(List<CaveObjectHosts.Host> hosts) {
        return hosts.stream().map(CaveObjectHosts.Host::biome).toList();
    }

    private static IrisBiome biome(String key) {
        IrisBiome biome = new IrisBiome();
        biome.setLoadKey(key);
        return biome;
    }
}
