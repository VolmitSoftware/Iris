package art.arcane.iris.generation.decoration;

import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.generation.noise.NoiseStyle;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.testsupport.RunningEnginePackData;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.noise.CNG;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;

public class DecoratorPatchesTest {
    private static final RNG WORLD = new RNG(1337L);
    private static final int SIDE = 640;

    private final IrisData data = RunningEnginePackData.create();
    private final PackRuntime runtime = PackRuntime.of(data.getEngine(), data);

    @Test
    public void aRareCellOfFlowersIsNoSolidBlock() {
        boolean[][] flowers = field(decorator(NoiseStyle.CELLULAR, 0.4, 0.05));

        assertTrue("share of flowers inside a filled block was " + enclosed(flowers), enclosed(flowers) < 0.05);
    }

    @Test
    public void patchesKeepTheAmountOfTheirStyle() {
        for (NoiseStyle style : new NoiseStyle[]{NoiseStyle.SIMPLEX, NoiseStyle.CELLULAR, NoiseStyle.DUNE}) {
            for (double chance : new double[]{0.15, 0.35, 0.6, 0.85}) {
                IrisDecorator decorator = decorator(style, 0.4, chance);
                double wanted = belowChance(decorator);
                assertEquals(style + " at " + chance, wanted, share(field(decorator)), Math.max(0.01, wanted * 0.15));
            }
        }
    }

    @Test
    public void aPatchThinsOutTowardsItsEdge() {
        IrisDecorator decorator = decorator(NoiseStyle.SIMPLEX, 0.6, 0.4);
        CNG generator = decorator.getGenerator(WORLD, runtime);
        int[] plants = new int[4];
        int[] ground = new int[4];
        for (int x = 0; x < SIDE; x++) {
            for (int z = 0; z < SIDE; z++) {
                double noise = generator.fitDouble(0D, 1D, x / 0.6, z / 0.6);
                int ring = noise < 0.2 ? 0 : noise < 0.4 ? 1 : noise < 0.6 ? 2 : 3;
                ground[ring]++;
                plants[ring] += decorator.passesChanceGate(WORLD, x, z, runtime) ? 1 : 0;
            }
        }
        for (int ring = 0; ring < ground.length; ring++) {
            double here = plants[ring] / (double) ground[ring];
            double further = ring + 1 < ground.length ? plants[ring + 1] / (double) ground[ring + 1] : 0D;
            assertTrue("ring " + ring + " has " + here + ", further out " + further, here > further);
        }
    }

    @Test
    public void aLowerPatchFillSpreadsTheSamePlants() {
        IrisDecorator tight = decorator(NoiseStyle.SIMPLEX, 0.6, 0.25).setPatchFill(0.9);
        IrisDecorator loose = decorator(NoiseStyle.SIMPLEX, 0.6, 0.25).setPatchFill(0.2);
        boolean[][] dense = field(tight);
        boolean[][] thin = field(loose);

        assertEquals(share(dense), share(thin), share(dense) * 0.15);
        assertTrue(neighbours(dense) + " against " + neighbours(thin), neighbours(dense) > neighbours(thin) * 1.5);
    }

    @Test
    public void aFullChanceStillCoversEverything() {
        assertEquals(1D, share(field(decorator(NoiseStyle.SIMPLEX, 0.6, 1D))), 0D);
    }

    @Test
    public void wallsHavePatchesToo() {
        IrisDecorator decorator = decorator(NoiseStyle.SIMPLEX, 0.6, 0.4);
        DecoratorRuntime own = runtime.decorator(decorator);
        CNG generator = decorator.getGenerator(WORLD, runtime);
        int plants = 0;
        int wanted = 0;
        for (int x = 0; x < SIDE; x++) {
            for (int y = 0; y < SIDE; y++) {
                plants += decorator.passesChanceGate(WORLD, x, y, 5D, own) ? 1 : 0;
                wanted += generator.fitDouble(0D, 1D, x / 0.6, y / 0.6, 5D / 0.6) <= 0.4 ? 1 : 0;
            }
        }
        assertEquals(1D, plants / (double) wanted, 0.2);
    }

    private double belowChance(IrisDecorator decorator) {
        CNG generator = decorator.getGenerator(WORLD, runtime);
        double zoom = decorator.getStyle().getZoom();
        int hits = 0;
        for (int x = 0; x < SIDE; x++) {
            for (int z = 0; z < SIDE; z++) {
                hits += generator.fitDouble(0D, 1D, x / zoom, z / zoom) <= decorator.getChance() ? 1 : 0;
            }
        }
        return hits / (double) (SIDE * SIDE);
    }

    private boolean[][] field(IrisDecorator decorator) {
        boolean[][] plants = new boolean[SIDE][SIDE];
        for (int x = 0; x < SIDE; x++) {
            for (int z = 0; z < SIDE; z++) {
                plants[x][z] = decorator.passesChanceGate(WORLD, x, z, runtime);
            }
        }
        return plants;
    }

    private static double share(boolean[][] plants) {
        int hits = 0;
        for (boolean[] row : plants) {
            for (boolean plant : row) {
                hits += plant ? 1 : 0;
            }
        }
        return hits / (double) (SIDE * SIDE);
    }

    private static double neighbours(boolean[][] plants) {
        return around(plants, false);
    }

    private static double enclosed(boolean[][] plants) {
        return around(plants, true);
    }

    private static double around(boolean[][] plants, boolean onlyFull) {
        int all = 0;
        double counted = 0D;
        for (int x = 1; x < SIDE - 1; x++) {
            for (int z = 1; z < SIDE - 1; z++) {
                if (!plants[x][z]) {
                    continue;
                }
                int same = (plants[x - 1][z] ? 1 : 0) + (plants[x + 1][z] ? 1 : 0) + (plants[x][z - 1] ? 1 : 0) + (plants[x][z + 1] ? 1 : 0);
                all++;
                counted += onlyFull ? same / 4 : same;
            }
        }
        return counted / all;
    }

    private static IrisDecorator decorator(NoiseStyle style, double zoom, double chance) {
        return new Poppies()
                .setStyle(new IrisGeneratorStyle(style).setZoom(zoom))
                .setChance(chance);
    }

    private static final class Poppies extends IrisDecorator {
        private final KList<NativeBlockState> blocks = new KList<>(mock(NativeBlockState.class));

        @Override
        public KList<NativeBlockState> getBlockData(IrisData data) {
            return blocks;
        }
    }
}
