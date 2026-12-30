package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.noise.IrisGenerator;
import art.arcane.iris.generation.noise.IrisInterpolator;
import art.arcane.volmlib.util.interpolation.InterpolationMethod;
import art.arcane.volmlib.util.interpolation.NoiseBounds;
import art.arcane.volmlib.util.interpolation.RoundSamples;
import org.junit.Test;

import java.lang.ref.WeakReference;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class BoundsBlendTest {
    @Test
    public void everyInterpolatorGivesEachGeneratorTheBoundsOfItsOwnPass() {
        for (InterpolationMethod method : InterpolationMethod.values()) {
            Terrain terrain = new Terrain(method, 13D);
            BoundsBlend blend = new BoundsBlend();
            int varied = 0;
            for (int x = -90; x <= 90; x += 9) {
                for (int z = -70; z <= 70; z += 7) {
                    blend.begin();
                    blend.add(terrain.compiled, 0, x, z, terrain::links);
                    GeneratorBounds actual = blend.result();
                    for (int generator = 0; generator < terrain.compiled.size(); generator++) {
                        String key = terrain.compiled.generators()[generator].getLoadKey();
                        NoiseBounds expected = terrain.interpolator.interpolateBounds(x, z, (sampleX, sampleZ) -> {
                            IrisBiome biome = terrain.biome(sampleX, sampleZ);
                            return new NoiseBounds(biome.getGenLinkMin(key), biome.getGenLinkMax(key));
                        });
                        String place = method + " " + key + " " + x + "," + z;
                        assertEquals(place, expected.min(), actual.of(generator).min(), 1.0E-12D);
                        assertEquals(place, expected.max(), actual.of(generator).max(), 1.0E-12D);
                        varied += expected.min() != Math.rint(expected.min()) ? 1 : 0;
                    }
                }
            }
            assertTrue(method.name(), varied > 0 || method == InterpolationMethod.NONE);
        }
    }

    @Test
    public void aRoundBlendThatKnowsItsSurroundingsAsksForNoPoint() {
        Terrain terrain = new Terrain(InterpolationMethod.ROUND, 13D);
        GeneratorBounds linked = terrain.compiled.links(0, terrain.both);
        BoundsBlend blend = new BoundsBlend();
        blend.begin();
        blend.add(terrain.compiled, 0, 41D, -7D, new BoundsBlend.Links() {
            @Override
            public GeneratorBounds at(int group, double x, double z) {
                throw new AssertionError("point " + x + " " + z);
            }

            @Override
            public RoundLinks.Block block(int group, long row, long column) {
                return new RoundLinks.Block(group, row, column, (pointRow, pointColumn) -> linked);
            }
        });

        assertTrue(linked.sameAs(blend.result()));
    }

    @Test
    public void onlyTheIntersectionWithTheRoundGridNeedsToBeUniform() {
        Terrain terrain = new Terrain(InterpolationMethod.ROUND, 13D);
        GeneratorBounds one = terrain.compiled.links(0, terrain.first);
        GeneratorBounds two = terrain.compiled.links(0, terrain.both);
        RoundLinks.Block mixed = new RoundLinks.Block(0, -1, 1, (row, column) -> row >= -3 && column >= 12 ? two : one);

        assertSame(two, mixed.uniform(-3, 7, 12, 21));
        assertSame(one, mixed.uniform(-12, -4, 5, 21));
        assertSame(one, mixed.uniform(-8, -1, 8, 11));
        assertNull(mixed.uniform(-4, -1, 12, 15));
        assertNull(mixed.uniform(-3, -1, 11, 15));
    }

    @Test
    public void griddedRoundBlendsMatchPointOrderExactlyAtMixedBlockEdges() {
        double scale = 13D;
        Terrain terrain = new Terrain(InterpolationMethod.ROUND, scale);
        BoundsBlend.Links source = new BoundsBlend.Links() {
            @Override
            public GeneratorBounds at(int group, double x, double z) {
                return terrain.compiled.links(group, x < 0 || z > 32 ? terrain.first : terrain.both);
            }

            @Override
            public RoundLinks.Block block(int group, long row, long column) {
                return new RoundLinks.Block(group, row, column, (r, c) -> at(group, RoundSamples.x(r, c, scale), RoundSamples.z(r, c, scale)));
            }
        };
        BoundsBlend points = new BoundsBlend();
        BoundsBlend blocks = new BoundsBlend();
        for (int x = -120; x <= 120; x += 5) {
            for (int z = -90; z <= 90; z += 7) {
                points.begin();
                blocks.begin();
                points.add(terrain.compiled, 0, x, z, source::at);
                blocks.add(terrain.compiled, 0, x, z, source);
                assertTrue(x + "," + z, points.result().sameAs(blocks.result()));
            }
        }
    }

    @Test
    public void aRoundBlendMeetsAsManyRangesAsItHasPoints() {
        IrisInterpolator interpolator = new IrisInterpolator().setFunction(InterpolationMethod.ROUND).setHorizontalScale(13D);
        IrisGenerator[] shapes = {generator("alpha", interpolator), generator("beta", interpolator), generator("gamma", interpolator)};
        IrisBiome[] biomes = new IrisBiome[40];
        for (int index = 0; index < biomes.length; index++) {
            biomes[index] = FixedLink.biome(new FixedLink(shapes[index % 3], -index, index), new FixedLink(shapes[(index + 1) % 3], index, 2 * index));
        }
        TerrainGenerators terrain = TerrainGenerators.compile(List.of(biomes), FixedLink::find);
        BoundsBlend blend = new BoundsBlend();
        blend.begin();
        int[] looked = new int[1];
        blend.add(terrain, 0, 3D, 9D, (group, x, z) -> terrain.links(group, biomes[looked[0]++ % biomes.length]));

        for (int shape = 0; shape < shapes.length; shape++) {
            String key = shapes[shape].getLoadKey();
            int[] sampled = new int[1];
            NoiseBounds expected = interpolator.interpolateBounds(3D, 9D, (x, z) -> {
                IrisBiome biome = biomes[sampled[0]++ % biomes.length];
                return new NoiseBounds(biome.getGenLinkMin(key), biome.getGenLinkMax(key));
            });
            assertEquals(key, expected.min(), blend.result().of(shape).min(), 1.0E-12D);
            assertEquals(key, expected.max(), blend.result().of(shape).max(), 1.0E-12D);
        }
    }

    @Test
    public void severalGeneratorsLookUpEachBiomeOnce() {
        for (InterpolationMethod method : InterpolationMethod.values()) {
            Terrain terrain = new Terrain(method, 13D);
            AtomicInteger single = new AtomicInteger();
            AtomicInteger blended = new AtomicInteger();
            BoundsBlend blend = new BoundsBlend();
            for (int x = -90; x <= 90; x += 9) {
                terrain.interpolator.interpolateBounds(x, 5D, (sampleX, sampleZ) -> {
                    single.incrementAndGet();
                    return GeneratorBounds.FLAT;
                });
                blend.begin();
                blend.add(terrain.compiled, 0, x, 5D, (group, sampleX, sampleZ) -> {
                    blended.incrementAndGet();
                    return terrain.links(group, sampleX, sampleZ);
                });
            }
            assertEquals(method.name(), single.get(), blended.get());
        }
    }

    @Test
    public void aFinishedBlendLetsGoOfItsBiomeSource() throws InterruptedException {
        Terrain terrain = new Terrain(InterpolationMethod.BILINEAR_STARCAST_9, 13D);
        BoundsBlend blend = new BoundsBlend();
        blend.begin();
        WeakReference<BoundsBlend.Links> source = blendOnce(blend, terrain);
        long deadline = System.nanoTime() + 10_000_000_000L;
        while (source.get() != null && System.nanoTime() < deadline) {
            System.gc();
            Thread.sleep(10L);
        }
        assertNull(source.get());
        assertNotSame(GeneratorBounds.NONE, blend.result());
    }

    private static WeakReference<BoundsBlend.Links> blendOnce(BoundsBlend blend, Terrain terrain) {
        byte[] held = new byte[1];
        BoundsBlend.Links source = (group, x, z) -> held.length == 0 ? null : terrain.links(group, x, z);
        blend.add(terrain.compiled, 0, 41D, -7D, source);
        return new WeakReference<>(source);
    }

    @Test
    public void oneRangeAroundThePlaceComesThroughUntouched() {
        for (InterpolationMethod method : InterpolationMethod.values()) {
            Terrain terrain = new Terrain(method, 13D);
            BoundsBlend blend = new BoundsBlend();
            blend.begin();
            blend.add(terrain.compiled, 0, 41D, -7D, (group, x, z) -> terrain.compiled.links(group, terrain.both));

            GeneratorBounds bounds = blend.result();

            assertEquals(method.name(), 2, bounds.size());
            assertEquals(method.name(), new NoiseBounds(-7D, 3D), bounds.of(0));
            assertEquals(method.name(), new NoiseBounds(5D, 31D), bounds.of(1));
        }
    }

    @Test
    public void aGeneratorTheBiomesAgreeOnKeepsItsExactRange() {
        IrisInterpolator interpolator = new IrisInterpolator().setFunction(InterpolationMethod.BILINEAR_STARCAST_9).setHorizontalScale(12D);
        IrisGenerator agreed = generator("agreed", interpolator);
        IrisGenerator varied = generator("varied", interpolator);
        IrisBiome west = FixedLink.biome(new FixedLink(agreed, -3, 11), new FixedLink(varied, 0, 5));
        IrisBiome east = FixedLink.biome(new FixedLink(agreed, -3, 11), new FixedLink(varied, 40, 90));
        TerrainGenerators terrain = TerrainGenerators.compile(List.of(west, east), FixedLink::find);
        BoundsBlend blend = new BoundsBlend();
        blend.begin();
        blend.add(terrain, 0, 0D, 0D, (group, x, z) -> terrain.links(group, x < 0D ? west : east));

        assertEquals(new NoiseBounds(-3D, 11D), blend.result().of(0));
        assertTrue(blend.result().of(1).min() > 0D && blend.result().of(1).min() < 40D);
    }

    @Test
    public void equalResultsAreOneInstance() {
        Terrain terrain = new Terrain(InterpolationMethod.BILINEAR, 13D);
        BoundsBlend blend = new BoundsBlend();
        blend.begin();
        blend.add(terrain.compiled, 0, 0D, 0D, (group, x, z) -> terrain.compiled.links(group, terrain.both));
        GeneratorBounds first = blend.result();
        blend.begin();
        blend.add(terrain.compiled, 0, 900D, 0D, (group, x, z) -> terrain.compiled.links(group, terrain.both));
        assertSame(first, blend.result());
        blend.begin();
        blend.add(terrain.compiled, 0, 900D, 0D, (group, x, z) -> terrain.compiled.links(group, terrain.first));
        assertNotSame(first, blend.result());
        blend.begin();
        assertSame(GeneratorBounds.NONE, blend.result());
    }

    private static IrisGenerator generator(String key, IrisInterpolator interpolator) {
        IrisGenerator generator = new IrisGenerator();
        generator.setLoadKey(key);
        return generator.setInterpolator(interpolator);
    }

    private static final class Terrain {
        private final IrisInterpolator interpolator;
        private final IrisBiome first;
        private final IrisBiome both;
        private final IrisBiome[] biomes;
        private final TerrainGenerators compiled;

        private Terrain(InterpolationMethod method, double scale) {
            interpolator = new IrisInterpolator().setFunction(method).setHorizontalScale(scale);
            IrisGenerator alpha = generator("alpha", interpolator);
            IrisGenerator beta = generator("beta", interpolator);
            first = FixedLink.biome(new FixedLink(alpha, 2, 47));
            both = FixedLink.biome(new FixedLink(alpha, -7, 3), new FixedLink(beta, 5, 31));
            biomes = new IrisBiome[]{first, both, FixedLink.biome(new FixedLink(beta, 11, 83)), FixedLink.biome()};
            compiled = TerrainGenerators.compile(List.of(biomes), FixedLink::find);
        }

        private IrisBiome biome(double x, double z) {
            return biomes[Math.floorMod((int) Math.floor(x / 17D) * 7 + (int) Math.floor(z / 23D) * 3, biomes.length)];
        }

        private GeneratorBounds links(int group, double x, double z) {
            return compiled.links(group, biome(x, z));
        }
    }
}
