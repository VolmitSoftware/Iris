package art.arcane.iris.generation.locator;

import art.arcane.iris.generation.cave.IrisCave;
import art.arcane.iris.generation.subterrain.IrisSubterrainFamily;
import art.arcane.iris.generation.subterrain.IrisSubterrainFeature;
import org.junit.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.*;
import static org.mockito.Mockito.mock;

public class CaveTargetsTest {
    private final IrisCave ice = mock(IrisCave.class);
    private final CaveTargets targets = new CaveTargets(
            List.of("carving/ice", "carving/pink", "carving/jungle", "one/shared", "two/shared"),
            Map.of("shapes/frozen/ice", ice, "noise/frozen/blue-ice", ice,
                    "noise/one/cold", ice, "noise/two/cold", ice),
            List.of(room("pink", "carving/pink"), room("arches", "carving/jungle"),
                    room("disabled", "carving/ice").setEnabled(false)));

    @Test
    public void completionShortensUniqueNamesAndPreservesAmbiguousPaths() {
        assertEquals(Set.of("ice", "pink", "jungle", "one/shared", "two/shared", "arches", "gallery",
                "shapes/frozen/ice", "blue-ice", "noise/one/cold", "noise/two/cold"), targets.suggestions());
        assertThrows(IllegalArgumentException.class, () -> targets.resolve("shared", "auto"));
        assertThrows(IllegalArgumentException.class, () -> targets.resolve("cold", "auto"));
        assertThrows(IllegalArgumentException.class, () -> targets.resolve("disabled", "auto"));
        assertThrows(IllegalArgumentException.class, () -> targets.resolve("arches", "unknown"));
        assertEquals("one/shared", targets.resolve("one/shared", "auto").biome());
        assertSame(ice, targets.resolve("BLUE-ICE", "auto").design());
    }

    @Test
    public void sharedNamesSearchBothSourcesWithoutDuplicatingRoomQueries() {
        var selection = targets.resolve("pink", "auto");
        assertEquals("carving/pink", selection.biome());
        assertEquals(Set.of(new SubterrainLocator.Query("", null, "carving/pink")), selection.rooms());
        assertTrue(targets.resolve("pink", "biome").rooms().isEmpty());
        var feature = targets.resolve("pink", "feature");
        assertNull(feature.biome());
        assertEquals(Set.of(new SubterrainLocator.Query("pink", null, "")), feature.rooms());
        assertEquals(Set.of(new SubterrainLocator.Query("", null, "carving/jungle")),
                targets.resolve("jungle", "auto").rooms());
        assertEquals(Set.of(new SubterrainLocator.Query("arches", null, "")), targets.resolve("arches", "auto").rooms());
        assertEquals(Set.of(new SubterrainLocator.Query("", IrisSubterrainFamily.GALLERY, "")),
                targets.resolve("gallery", "auto").rooms());
    }

    @Test
    public void explicitDesignDisambiguatesAnEnvironment() {
        assertNull(targets.resolve("ice", "auto").design());
        assertSame(ice, targets.resolve("ice", "design").design());
        assertSame(ice, targets.resolve("shapes/frozen/ice", "auto").design());
        assertThrows(IllegalArgumentException.class, () -> targets.resolve("blue-ice", "biome"));
    }

    @Test
    public void rangeUsesTheActualPlayerPositionAndIncludesItsBoundary() {
        CaveRange bounds = new CaveRange(-1, 20, -1, 5);
        assertTrue(bounds.contains(2, 3));
        assertFalse(bounds.contains(2, 4));
        assertEquals(1, bounds.chunkRadius());
        assertThrows(IllegalArgumentException.class, () -> new CaveRange(0, 0, 0, -1));
        assertThrows(IllegalArgumentException.class, () -> new CaveRange(0, 0, 0, 32769));
    }

    private static IrisSubterrainFeature room(String id, String biome) {
        return new IrisSubterrainFeature().setId(id).setBiome(biome).setFamily(IrisSubterrainFamily.GALLERY);
    }
}
