package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.terrain.InferredType;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.volmlib.util.interpolation.NoiseBounds;
import org.junit.Test;

import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

public class RegionBoundsTest {
    private static final GeneratorBounds FLAT = GeneratorBounds.NONE;
    private static final GeneratorBounds HILLS = bounds(4D, 30D);
    private static final GeneratorBounds KNOLLS = bounds(2D, 30D);

    @Test
    public void groupsEveryReachableBiomeAgreesOnAreConstantForTheRegion() {
        IrisBiome plains = new IrisBiome();
        IrisBiome forest = new IrisBiome();
        IrisBiome ocean = new IrisBiome();
        IrisRegion region = new IrisRegion();
        Map<IrisBiome, GeneratorBounds[]> bounds = new IdentityHashMap<>();
        bounds.put(plains, new GeneratorBounds[]{FLAT, HILLS});
        bounds.put(forest, new GeneratorBounds[]{FLAT, KNOLLS});
        bounds.put(ocean, new GeneratorBounds[]{FLAT, HILLS});

        RegionBounds compiled = RegionBounds.compile(List.of(region), 2,
                new Fixed(Map.of(InferredType.LAND, List.of(plains, forest), InferredType.SEA, List.of(ocean)), Map.of()),
                (group, biome) -> bounds.get(biome)[group]);
        RegionBounds.Constants constants = compiled.of(region);

        assertSame(FLAT, constants.any(0));
        assertSame(FLAT, constants.typed(InferredType.LAND, 0));
        assertSame(FLAT, constants.typed(InferredType.SEA, 0));
        assertNull(constants.any(1));
        assertNull(constants.typed(InferredType.LAND, 1));
        assertSame(HILLS, constants.typed(InferredType.SEA, 1));
        assertSame(HILLS, compiled.pick(plains, 1));
        assertSame(KNOLLS, compiled.pick(forest, 1));
    }

    @Test
    public void picksAreConstantOnlyWhenEveryDescendantAgrees() {
        IrisBiome steppe = new IrisBiome();
        IrisBiome meadow = new IrisBiome();
        IrisBiome mesa = new IrisBiome();
        IrisBiome canyon = new IrisBiome();
        IrisRegion region = new IrisRegion();
        Map<IrisBiome, GeneratorBounds> bounds = new IdentityHashMap<>();
        bounds.put(steppe, FLAT);
        bounds.put(meadow, FLAT);
        bounds.put(mesa, FLAT);
        bounds.put(canyon, HILLS);

        RegionBounds compiled = RegionBounds.compile(List.of(region), 1,
                new Fixed(Map.of(InferredType.LAND, List.of(steppe, mesa), InferredType.SEA, List.of()),
                        descendants(steppe, List.of(steppe, meadow), mesa, List.of(mesa, canyon))),
                (group, biome) -> bounds.get(biome));

        assertNull(compiled.of(region).typed(InferredType.LAND, 0));
        assertSame(FLAT, compiled.pick(steppe, 0));
        assertNull(compiled.pick(mesa, 0));
        assertNull(compiled.pick(canyon, 0));
    }

    @Test
    public void landAndSeaConstantsOnlyMergeWhenTheyAgree() {
        IrisBiome beach = new IrisBiome();
        IrisBiome reef = new IrisBiome();
        IrisRegion region = new IrisRegion();
        Map<IrisBiome, GeneratorBounds> bounds = new IdentityHashMap<>();
        bounds.put(beach, HILLS);
        bounds.put(reef, KNOLLS);

        RegionBounds.Constants constants = RegionBounds.compile(List.of(region), 1,
                new Fixed(Map.of(InferredType.LAND, List.of(beach), InferredType.SEA, List.of(reef)), Map.of()),
                (group, biome) -> bounds.get(biome)).of(region);

        assertNull(constants.any(0));
        assertSame(bounds.get(beach), constants.typed(InferredType.LAND, 0));
        assertSame(bounds.get(reef), constants.typed(InferredType.SEA, 0));
    }

    @Test
    public void emptyBiomeListsAndUnknownRegionsHaveNoConstant() {
        IrisRegion region = new IrisRegion();
        IrisBiome only = new IrisBiome();
        RegionBounds compiled = RegionBounds.compile(List.of(region), 1,
                new Fixed(Map.of(InferredType.LAND, List.of(only), InferredType.SEA, List.of()), Map.of()),
                (group, biome) -> FLAT);
        RegionBounds.Constants constants = compiled.of(region);

        assertSame(FLAT, constants.typed(InferredType.LAND, 0));
        assertNull(constants.typed(InferredType.SEA, 0));
        assertNull(constants.any(0));
        assertNull(constants.typed(InferredType.SHORE, 0));
        assertNull(constants.typed(InferredType.CAVE, 0));
        assertNull(compiled.of(new IrisRegion()));
        assertNull(compiled.of(null));
        assertNull(compiled.pick(new IrisBiome(), 0));
        assertNull(compiled.pick(null, 0));
    }

    private static Map<IrisBiome, List<IrisBiome>> descendants(IrisBiome first, List<IrisBiome> firstDescendants,
                                                               IrisBiome second, List<IrisBiome> secondDescendants) {
        Map<IrisBiome, List<IrisBiome>> descendants = new IdentityHashMap<>();
        descendants.put(first, firstDescendants);
        descendants.put(second, secondDescendants);
        return descendants;
    }

    private static GeneratorBounds bounds(double low, double high) {
        return new GeneratorBounds(new int[]{0}, new NoiseBounds[]{new NoiseBounds(low, high)});
    }

    private record Fixed(Map<InferredType, List<IrisBiome>> picks, Map<IrisBiome, List<IrisBiome>> descendants)
            implements RegionBounds.Reach {
        @Override
        public List<IrisBiome> biomes(IrisRegion region, InferredType type) {
            return picks.get(type);
        }

        @Override
        public Collection<IrisBiome> reachable(Collection<IrisBiome> biomes) {
            List<IrisBiome> known = descendants.get(biomes.iterator().next());
            return known == null ? biomes : known;
        }
    }
}
