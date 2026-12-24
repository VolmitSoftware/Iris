package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.terrain.InferredType;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.stream.interpolation.Interpolated;
import org.junit.Test;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class RegionBiomesTest {
    @Test
    public void compilesOncePerRegionIdentityAndPreservesSampling() {
        IrisRegion first = new IrisRegion();
        IrisRegion second = new IrisRegion();
        AtomicInteger compilations = new AtomicInteger();
        IdentityHashMap<IrisRegion, EnumMap<InferredType, IrisBiome>> expected = new IdentityHashMap<>();
        List<InferredType> compilationOrder = new ArrayList<>();

        RegionBiomes regions = RegionBiomes.compile(
                List.of(first, first, second),
                List.of(InferredType.LAND, InferredType.CAVE),
                (region, inferredType) -> {
                    compilations.incrementAndGet();
                    compilationOrder.add(inferredType);
                    IrisBiome biome = new IrisBiome().setInferredType(inferredType);
                    expected.computeIfAbsent(region, ignored -> new EnumMap<>(InferredType.class))
                            .put(inferredType, biome);
                    return constant(biome);
                });

        assertEquals(4, compilations.get());
        assertEquals(List.of(InferredType.LAND, InferredType.CAVE, InferredType.LAND, InferredType.CAVE), compilationOrder);
        for (InferredType inferredType : List.of(InferredType.LAND, InferredType.CAVE)) {
            ProceduralStream<IrisBiome> firstStream = regions.stream(first, inferredType);
            assertSame(firstStream, regions.stream(first, inferredType));
            assertSame(expected.get(first).get(inferredType), firstStream.get(13D, 17D));
            assertSame(
                    expected.get(second).get(inferredType),
                    regions.stream(second, inferredType).get(13D, 17D)
            );
        }
        assertThrows(IllegalStateException.class, () -> regions.stream(first, InferredType.SEA));
    }

    @Test
    public void rejectsOnlyUnpreparedRegionIdentities() {
        IrisRegion prepared = new IrisRegion();
        IrisRegion unprepared = new IrisRegion();
        unprepared.setLoadKey("missing");
        RegionBiomes regions = RegionBiomes.compile(
                List.of(prepared),
                List.of(InferredType.LAND),
                (region, inferredType) -> constant(new IrisBiome().setInferredType(inferredType)));

        IllegalStateException error = assertThrows(
                IllegalStateException.class,
                () -> regions.stream(unprepared, InferredType.LAND)
        );

        assertTrue(error.getMessage().contains("missing"));
    }

    private static ProceduralStream<IrisBiome> constant(IrisBiome biome) {
        return ProceduralStream.of(
                (x, z) -> biome,
                Interpolated.of(value -> 0D, value -> biome)
        );
    }
}
