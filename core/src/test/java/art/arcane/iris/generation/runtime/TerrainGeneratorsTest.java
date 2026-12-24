package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.bake.TerrainProgram;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.noise.IrisGenerator;
import art.arcane.iris.generation.noise.IrisInterpolator;
import art.arcane.iris.generation.noise.NoiseRuntime;
import art.arcane.iris.generation.noise.TerrainBatchScratch;
import art.arcane.volmlib.util.interpolation.InterpolationMethod;
import art.arcane.volmlib.util.interpolation.NoiseBounds;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.StringJoiner;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;

public class TerrainGeneratorsTest {
    private static final int[][] PERMUTATIONS = {{0, 1, 2, 3}, {3, 2, 1, 0}, {1, 3, 0, 2}, {2, 0, 3, 1}};
    private static final IrisInterpolator SHARED = interpolator(InterpolationMethod.BILINEAR_STARCAST_9, 12D);

    @Test
    public void generatorsAreSortedByInterpolatorAndLoadKeyWhateverTheBiomeOrder() {
        IrisInterpolator wide = interpolator(InterpolationMethod.BILINEAR, 16D);
        List<IrisGenerator> generators = List.of(
                generator("zeta", interpolator(InterpolationMethod.STARCAST_3, 8D), 0D),
                generator("beta", wide, 0D),
                generator("alpha", interpolator(InterpolationMethod.BILINEAR, 16D), 0D),
                generator("delta", interpolator(InterpolationMethod.BILINEAR, 4D), 0D));

        for (int[] permutation : PERMUTATIONS) {
            assertEquals("BILINEAR@4.0[delta]|BILINEAR@16.0[alpha,beta]|STARCAST_3@8.0[zeta]",
                    signature(compile(biomes(generators, permutation))));
        }
    }

    @Test
    public void columnsAndBatchesAddInThatOrder() {
        List<IrisGenerator> generators = List.of(generator("alpha", SHARED, 1.0E16D), generator("beta", SHARED, -1.0E16D),
                generator("gamma", SHARED, 1D), generator("omega", SHARED, 0D));
        for (int[] permutation : PERMUTATIONS) {
            FixedLink[] links = Arrays.stream(permutation).mapToObj(index -> new FixedLink(generators.get(index), 0, 1)).toArray(FixedLink[]::new);
            IrisBiome biome = FixedLink.biome(links);
            TerrainGenerators terrain = compile(List.of(biome));
            TerrainProgram program = TerrainProgram.compile(generator -> PackRuntime.standalone(null), terrain.generators(), 0L);
            ColumnBounds column = new ColumnBounds();
            column.append(terrain.links(0, biome));
            BatchBounds batch = new BatchBounds();
            batch.begin(terrain.size());
            batch.add(0, column);
            double[] heights = new double[1];
            batch.addHeights(program, new TerrainBatchScratch(), new double[1], new double[1], heights);

            assertEquals(1D, column.height(program, new TerrainBatchScratch(), 0D, 0D), 0D);
            assertEquals(1D, heights[0], 0D);
        }
    }

    @Test
    public void generatorsWithoutARangeInAnyBiomeAreLeftOut() {
        IrisGenerator flat = generator("default", interpolator(InterpolationMethod.BILINEAR_STARCAST_6, 7D), 0D);
        IrisBiome plains = FixedLink.biome(new FixedLink(flat, 0, 0), new FixedLink(generator("hills", SHARED, 0D), -4, 12));
        IrisBiome desert = FixedLink.biome(new FixedLink(flat, 0, 0), new FixedLink(generator("cliffs", SHARED, 0D), 0, 3));

        assertEquals("BILINEAR_STARCAST_9@12.0[cliffs,hills]", signature(compile(List.of(plains, desert))));
        assertEquals(0, compile(List.of()).size());
        assertEquals(0, compile(List.of()).groups());
    }

    @Test
    public void aRangeOnOneSideOfZeroIsEnough() {
        IrisBiome low = FixedLink.biome(new FixedLink(generator("sinks", SHARED, 0D), -6, 0));
        IrisBiome high = FixedLink.biome(new FixedLink(generator("peaks", SHARED, 0D), 0, 9));

        assertEquals("BILINEAR_STARCAST_9@12.0[peaks,sinks]", signature(compile(List.of(low, high))));
    }

    @Test
    public void oppositeRangesDoNotCancelEachOther() {
        IrisBiome biome = FixedLink.biome(new FixedLink(generator("rise", SHARED, 0D), -5, 5), new FixedLink(generator("fall", SHARED, 0D), 5, -5));

        TerrainGenerators terrain = compile(List.of(biome));

        assertEquals("BILINEAR_STARCAST_9@12.0[fall,rise]", signature(terrain));
        assertEquals(new NoiseBounds(5D, -5D), terrain.links(0, biome).of(0));
        assertEquals(new NoiseBounds(-5D, 5D), terrain.links(0, biome).of(1));
    }

    @Test
    public void equalRangesAreOneInstanceForKnownAndLaterBiomes() {
        IrisGenerator hills = generator("hills", SHARED, 0D);
        IrisGenerator dunes = generator("dunes", SHARED, 0D);
        IrisBiome first = FixedLink.biome(new FixedLink(hills, 2, 9), new FixedLink(dunes, 0, 4));
        IrisBiome second = FixedLink.biome(new FixedLink(dunes, 0, 4), new FixedLink(hills, 2, 9));
        IrisBiome third = FixedLink.biome(new FixedLink(hills, 2, 10));
        IrisBiome later = FixedLink.biome(new FixedLink(hills, 2, 10));
        TerrainGenerators terrain = compile(List.of(first, second, third));

        assertSame(terrain.links(0, first), terrain.links(0, second));
        assertNotSame(terrain.links(0, first), terrain.links(0, third));
        assertSame(terrain.links(0, third), terrain.links(0, later));
        assertSame(GeneratorBounds.NONE, terrain.links(0, new IrisBiome()));
        assertEquals(new NoiseBounds(0D, 0D), terrain.links(0, later).of(0));
        assertEquals(new NoiseBounds(2D, 10D), terrain.links(0, later).of(1));
    }

    private static TerrainGenerators compile(List<IrisBiome> biomes) {
        return TerrainGenerators.compile(biomes, FixedLink::find);
    }

    private static List<IrisBiome> biomes(List<IrisGenerator> generators, int[] order) {
        List<IrisBiome> biomes = new ArrayList<>();
        for (int index : order) {
            biomes.add(FixedLink.biome(new FixedLink(generators.get(index), 1, 2)));
        }
        return biomes;
    }

    private static String signature(TerrainGenerators terrain) {
        StringJoiner groups = new StringJoiner("|");
        for (int group = 0; group < terrain.groups(); group++) {
            StringJoiner keys = new StringJoiner(",");
            for (int generator = terrain.start(group); generator < terrain.end(group); generator++) {
                keys.add(terrain.generators()[generator].getLoadKey());
            }
            groups.add(terrain.interpolator(group).getFunction().name() + "@" + terrain.interpolator(group).getHorizontalScale()
                    + "[" + keys + "]");
        }
        return groups.toString();
    }

    private static IrisInterpolator interpolator(InterpolationMethod function, double scale) {
        return new IrisInterpolator().setFunction(function).setHorizontalScale(scale);
    }

    private static IrisGenerator generator(String key, IrisInterpolator interpolator, double height) {
        IrisGenerator generator = new IrisGenerator() {
            @Override
            public double getHeight(NoiseRuntime runtime, double x, double z, long seed) {
                return height;
            }
        };
        generator.setLoadKey(key);
        return generator.setInterpolator(interpolator);
    }
}
