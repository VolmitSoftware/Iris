package art.arcane.iris.probe.cave;

import org.junit.Test;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class CaveCensusReferencesTest {
    private static final Map<String, List<String>> CHILDREN = Map.of(
            "ice", List.of("ice-child", "hollow"),
            "ice-child", List.of("ice-grandchild"),
            "ice-grandchild", List.of("ice"),
            "vault", List.of("vault-child"));

    @Test
    public void childrenAreFollowedToAnyDepthThroughCycles() {
        CaveReferences references = CaveReferences.collect(Map.of("region frozen", List.of("ice")), Map.of(), CaveCensusReferencesTest::children);
        assertEquals(Set.of("ice", "ice-child", "ice-grandchild", "hollow"), references.biomes().keySet());
        assertEquals(Set.of("region frozen", "child of ice-grandchild"), references.biomes().get("ice"));
        assertEquals(Set.of("child of ice-child"), references.biomes().get("ice-grandchild"));
    }

    @Test
    public void directReferencesDoNotPullInChildren() {
        CaveReferences references = CaveReferences.collect(Map.of(), Map.of("room frost", List.of("vault", "")), CaveCensusReferencesTest::children);
        assertEquals("a room uses the biome it names, never that biome's children", Set.of("vault"), references.biomes().keySet());
    }

    @Test
    public void aReferencedBiomeNoSampleFoundIsMissingWithItsSources() {
        CaveReferences references = CaveReferences.collect(Map.of("region frozen", List.of("ice")), Map.of("shape blue", List.of("hollow")),
                CaveCensusReferencesTest::children);
        Map<String, ? extends Set<String>> missing = references.missing(Set.of("ice", "ice-child"));
        assertEquals(List.of("hollow", "ice-grandchild"), List.copyOf(missing.keySet()));
        assertEquals(Set.of("shape blue", "child of ice"), missing.get("hollow"));
        assertTrue(references.missing(Set.of("ice", "ice-child", "ice-grandchild", "hollow", "unrelated")).isEmpty());
    }

    @Test
    public void aShapeIsUnusedWhenNoLiveHostBindsIt() {
        Map<String, List<String>> hosts = Map.of(
                "dimension overworld", List.of("shapes/crossings"),
                "biome ice", List.of("shapes/blue", "noise/ice"),
                "biome gone", List.of("shapes/lost", "shapes/blue"));
        Map<String, ? extends Set<String>> unused = CaveReferences.unusedShapes(
                List.of("shapes/crossings", "shapes/blue", "shapes/lost", "shapes/orphan"), hosts,
                Set.of("dimension overworld", "biome ice"));
        assertEquals(List.of("shapes/lost", "shapes/orphan"), List.copyOf(unused.keySet()));
        assertEquals(Set.of("biome gone"), unused.get("shapes/lost"));
        assertEquals(Set.of(), unused.get("shapes/orphan"));
    }

    private static Collection<String> children(String biome) {
        return CHILDREN.getOrDefault(biome, List.of());
    }
}
