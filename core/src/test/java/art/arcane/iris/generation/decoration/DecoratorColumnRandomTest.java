package art.arcane.iris.generation.decoration;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.mantle.EngineMantle;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.SeedManager;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.testsupport.MockPackData;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.volmlib.util.math.RNG;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.function.UnaryOperator;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

public class DecoratorColumnRandomTest {
    private static final long SEED = 8132L;
    private static final int GROUND = 4;
    private static final int HEIGHT = 16;
    private static final int NOTHING = -1;
    private static final IrisDecorationPart[] PARTS = {IrisDecorationPart.NONE, IrisDecorationPart.CEILING,
            IrisDecorationPart.SEA_FLOOR, IrisDecorationPart.SEA_SURFACE, IrisDecorationPart.SHORE_LINE};
    private static final boolean[][] BUCKETS = {{}, {false, false}, {true}, {false, true, false}, {true, false, true},
            {true, true, true, true, true}};

    /** The seed is read once for every RNG a column makes. */
    @Test
    public void builtInDecoratorsMakeTheRngOnlyForASecondPassingDecorator() {
        for (IrisDecorationPart part : PARTS) {
            for (boolean[] passing : BUCKETS) {
                Columns columns = new Columns(part, passing);
                IrisEngineDecorator decorator = builtIn(part, columns.engine);
                int before = columns.seedReads[0];
                String message = part + " " + Arrays.toString(passing);

                assertEquals(message, pick(columnRng(part, 3, -7), passing), columns.pick(decorator, 3, -7));
                assertEquals(message, passed(passing) > 1 ? 1 : 0, columns.seedReads[0] - before);
            }
        }
    }

    @Test
    public void builtInDecoratorsPickAsIfEveryColumnHadMadeItsRng() {
        boolean[] passing = {true, false, true, true, true};
        for (IrisDecorationPart part : PARTS) {
            Columns columns = new Columns(part, passing);
            IrisEngineDecorator builtIn = builtIn(part, columns.engine);
            IrisEngineDecorator eager = subclass(part, columns.engine, UnaryOperator.identity());
            Set<Integer> picks = new HashSet<>();
            for (int x = -40; x <= 40; x += 5) {
                for (int z = -40; z <= 40; z += 5) {
                    String message = part + " at " + x + "," + z;
                    int expected = pick(columnRng(part, x, z), passing);
                    assertEquals(message, expected, columns.pick(eager, x, z));
                    assertEquals(message, expected, columns.pick(builtIn, x, z));
                    picks.add(expected);
                }
            }
            assertEquals(part.name(), Set.of(0, 2, 3, 4), picks);
        }
    }

    @Test
    public void aSubclassMakesItsRngOnceForEveryColumnBeforeThePackIsRead() {
        for (IrisDecorationPart part : PARTS) {
            for (boolean[] passing : BUCKETS) {
                Columns columns = new Columns(part, passing);
                String message = part + " " + Arrays.toString(passing);
                int[] made = new int[1];
                IrisEngineDecorator decorator = subclass(part, columns.engine, rng -> {
                    assertEquals(message, 0, columns.runtimeReads[0]);
                    made[0]++;
                    return rng;
                });

                assertEquals(message, pick(columnRng(part, 3, -7), passing), columns.pick(decorator, 3, -7));
                assertEquals(message, 1, made[0]);
                assertTrue(message, columns.runtimeReads[0] > 0);
            }
        }
    }

    @Test
    public void aSubclassKeepsCountingThroughColumnsWithoutADraw() {
        for (IrisDecorationPart part : PARTS) {
            Columns single = new Columns(part, false, true);
            Columns contested = new Columns(part, true, true, true);
            Scripted first = new Scripted(1);
            Scripted second = new Scripted(0);
            Iterator<RNG> numbers = List.<RNG>of(first, second).iterator();
            IrisEngineDecorator decorator = subclass(part, single.engine, rng -> numbers.next());

            assertEquals(part.name(), 1, single.pick(decorator, 3, -7));
            assertEquals(part.name(), 2, contested.pick(decorator, 4, -7));
            assertEquals(part.name(), List.of(), first.bounds);
            assertEquals(part.name(), List.of(2, 3), second.bounds);
        }
    }

    @Test
    public void aSubclassThatFailsToMakeItsRngEndsEveryColumn() {
        IllegalStateException failure = new IllegalStateException("no RNG for this column");
        for (IrisDecorationPart part : PARTS) {
            for (boolean[] passing : BUCKETS) {
                Columns columns = new Columns(part, passing);
                String message = part + " " + Arrays.toString(passing);
                IrisEngineDecorator decorator = subclass(part, columns.engine, rng -> {
                    throw failure;
                });

                assertSame(message, failure, assertThrows(message, IllegalStateException.class, () -> columns.pick(decorator, 3, -7)));
                assertEquals(message, NOTHING, columns.picked[0]);
                assertEquals(message, 0, columns.runtimeReads[0]);
            }
        }
    }

    @Test
    public void aSubclassWithoutAnRngIsNotAskedAgain() {
        for (IrisDecorationPart part : PARTS) {
            Columns columns = new Columns(part, true, true, true);
            int[] asked = new int[1];
            IrisEngineDecorator decorator = subclass(part, columns.engine, rng -> {
                asked[0]++;
                return null;
            });

            assertEquals(part.name(), 0, columns.pick(decorator, 3, -7));
            assertEquals(part.name(), 1, asked[0]);
        }
    }

    @Test
    public void aFailureToMakeADeferredRngEndsTheColumn() {
        IllegalStateException failure = new IllegalStateException("no seed");
        for (IrisDecorationPart part : PARTS) {
            Columns columns = new Columns(part, true, false, true, true);
            IrisEngineDecorator decorator = builtIn(part, columns.engine);
            columns.seedFailure[0] = failure;

            assertSame(part.name(), failure, assertThrows(part.name(), IllegalStateException.class, () -> columns.pick(decorator, 3, -7)));
            assertEquals(part.name(), NOTHING, columns.picked[0]);
        }
    }

    @Test
    public void anOverriddenRngDecidesThePickWithTheSameDraws() {
        for (IrisDecorationPart part : PARTS) {
            Columns columns = new Columns(part, false, true, true, false, true, true);
            Scripted first = new Scripted(1);
            assertEquals(part.name(), 1, columns.pick(subclass(part, columns.engine, rng -> first), 3, -7));
            assertEquals(part.name(), List.of(2, 3, 4), first.bounds);

            Scripted last = new Scripted(0);
            assertEquals(part.name(), 5, columns.pick(subclass(part, columns.engine, rng -> last), 3, -7));
            assertEquals(part.name(), List.of(2, 3, 4), last.bounds);
        }
    }

    @Test
    public void aFailingDecoratorIsLeftOutWithoutADraw() {
        for (IrisDecorationPart part : PARTS) {
            Columns columns = new Columns(part, true, true, true);
            when(columns.bucket[1].passesChanceGate(any(), anyDouble(), anyDouble(), any(DecoratorRuntime.class)))
                    .thenThrow(new IllegalArgumentException("broken palette"));
            Scripted rng = new Scripted(0);
            assertEquals(part.name(), 2, columns.pick(subclass(part, columns.engine, made -> rng), 3, -7));
            assertEquals(part.name(), List.of(2), rng.bounds);
            assertEquals(part.name(), pick(columnRng(part, 3, -7), true, false, true), columns.pick(builtIn(part, columns.engine), 3, -7));
        }
    }

    @Test
    public void aFailingDrawLeavesTheEarlierPick() {
        RNG broken = new RNG(0L) {
            @Override
            public int nextInt(int bound) {
                throw new IllegalArgumentException("no draw");
            }
        };
        for (IrisDecorationPart part : PARTS) {
            Columns columns = new Columns(part, true, true, true);
            assertEquals(part.name(), 0, columns.pick(subclass(part, columns.engine, rng -> broken), 3, -7));
        }
    }

    @Test
    public void floatingColumnsDrawFromTheRngTheyAreGiven() {
        Scripted given = new Scripted(0);
        assertEquals(NOTHING, new Columns(IrisDecorationPart.NONE).pickFloating(given));
        assertEquals(0, new Columns(IrisDecorationPart.NONE, true).pickFloating(given));
        assertEquals(List.of(), given.bounds);

        assertEquals(3, new Columns(IrisDecorationPart.NONE, true, true, false, true).pickFloating(given));
        assertEquals(List.of(2, 3), given.bounds);
    }

    private static RNG columnRng(IrisDecorationPart part, int x, int z) {
        return new RNG(x * (29356788L ^ (part.ordinal() + 6)) + z * (10439677L ^ (part.ordinal() + 1))
                + IrisEngineDecorator.seedForPart(SEED, part));
    }

    private static int pick(RNG rng, boolean... passing) {
        int picked = NOTHING;
        int count = 0;
        for (int index = 0; index < passing.length; index++) {
            if (passing[index] && (++count == 1 || rng.nextInt(count) == 0)) {
                picked = index;
            }
        }
        return picked;
    }

    private static int passed(boolean[] passing) {
        int count = 0;
        for (boolean passes : passing) {
            count += passes ? 1 : 0;
        }
        return count;
    }

    private static IrisEngineDecorator builtIn(IrisDecorationPart part, Engine engine) {
        return switch (part) {
            case NONE -> new IrisSurfaceDecorator(engine);
            case CEILING -> new IrisCeilingDecorator(engine);
            case SEA_FLOOR -> new IrisSeaFloorDecorator(engine);
            case SEA_SURFACE -> new IrisSeaSurfaceDecorator(engine);
            case SHORE_LINE -> new IrisShoreLineDecorator(engine);
            default -> throw new IllegalArgumentException(part.name());
        };
    }

    private static IrisEngineDecorator subclass(IrisDecorationPart part, Engine engine, UnaryOperator<RNG> override) {
        return switch (part) {
            case NONE -> new IrisSurfaceDecorator(engine) {
                @Override
                protected RNG getRNG(int x, int z) {
                    return override.apply(super.getRNG(x, z));
                }
            };
            case CEILING -> new IrisCeilingDecorator(engine) {
                @Override
                protected RNG getRNG(int x, int z) {
                    return override.apply(super.getRNG(x, z));
                }
            };
            case SEA_FLOOR -> new IrisSeaFloorDecorator(engine) {
                @Override
                protected RNG getRNG(int x, int z) {
                    return override.apply(super.getRNG(x, z));
                }
            };
            case SEA_SURFACE -> new IrisSeaSurfaceDecorator(engine) {
                @Override
                protected RNG getRNG(int x, int z) {
                    return override.apply(super.getRNG(x, z));
                }
            };
            case SHORE_LINE -> new IrisShoreLineDecorator(engine) {
                @Override
                protected RNG getRNG(int x, int z) {
                    return override.apply(super.getRNG(x, z));
                }
            };
            default -> throw new IllegalArgumentException(part.name());
        };
    }

    /** Gives every draw the same answer and keeps the bounds it was asked for. */
    private static final class Scripted extends RNG {
        private final int answer;
        private final List<Integer> bounds = new ArrayList<>();

        private Scripted(int answer) {
            super(0L);
            this.answer = answer;
        }

        @Override
        public int nextInt(int bound) {
            bounds.add(bound);
            return answer;
        }
    }

    /** Stacks of height 0, so a picked decorator reports itself when its height is read and places nothing. */
    private static final class Columns {
        private final IrisDecorationPart part;
        private final Engine engine = mock(Engine.class, withSettings().stubOnly());
        private final IrisBiome biome = mock(IrisBiome.class, withSettings().stubOnly());
        private final Hunk<NativeBlockState> output = Hunk.newArrayHunk(1, HEIGHT, 1);
        private final int[] picked = new int[1];
        private final int[] seedReads = new int[1];
        private final int[] runtimeReads = new int[1];
        private final RuntimeException[] seedFailure = new RuntimeException[1];
        private final IrisDecorator[] bucket;

        private Columns(IrisDecorationPart part, boolean... passing) {
            this.part = part;
            SeedManager seeds = mock(SeedManager.class, withSettings().stubOnly());
            when(seeds.getComponent()).thenReturn(SEED);
            EngineMantle mantle = mock(EngineMantle.class, withSettings().stubOnly());
            IrisData data = MockPackData.stubOnly();
            int[] seedReads = this.seedReads;
            int[] runtimeReads = this.runtimeReads;
            RuntimeException[] seedFailure = this.seedFailure;
            when(engine.getSeedManager()).thenAnswer(invocation -> {
                if (seedFailure[0] != null) {
                    throw seedFailure[0];
                }
                seedReads[0]++;
                return seeds;
            });
            when(engine.getPackRuntime()).thenAnswer(invocation -> {
                runtimeReads[0]++;
                return null;
            });
            when(engine.getMantle()).thenReturn(mantle);
            when(engine.getData()).thenReturn(data);
            when(engine.getHeight()).thenReturn(HEIGHT);
            NativeBlockState ground = mock(NativeBlockState.class, withSettings().stubOnly());
            when(ground.isSolid()).thenReturn(true);
            output.set(0, GROUND, 0, ground);

            int[] picked = this.picked;
            this.bucket = new IrisDecorator[passing.length];
            for (int index = 0; index < passing.length; index++) {
                int own = index;
                IrisDecorator decorator = mock(IrisDecorator.class, withSettings().stubOnly());
                when(decorator.passesChanceGate(any(), anyDouble(), anyDouble(), any(DecoratorRuntime.class))).thenReturn(passing[index]);
                when(decorator.isForcePlace()).thenReturn(true);
                when(decorator.isStacking()).thenReturn(true);
                when(decorator.getHeight(any(), anyDouble(), anyDouble(), any())).thenAnswer(invocation -> {
                    picked[0] = own;
                    return 0;
                });
                bucket[index] = decorator;
            }
            when(biome.getDecoratorBucket(part)).thenReturn(bucket);
        }

        private int pick(IrisEngineDecorator decorator, int x, int z) {
            picked[0] = NOTHING;
            if (decorator instanceof IrisShoreLineDecorator shoreline) {
                shoreline.decorateAcceptedShore(0, 0, x, z, output, biome, GROUND, HEIGHT);
            } else {
                decorator.decorate(0, 0, x, x + 1, x - 1, z, z + 1, z - 1, output, biome, GROUND, HEIGHT);
            }
            return picked[0];
        }

        private int pickFloating(RNG rng) {
            picked[0] = NOTHING;
            FloatingDecorator.decorateColumn(engine, biome, part, 0, 0, 3, -7, GROUND, HEIGHT - GROUND, output, rng, () -> { });
            return picked[0];
        }
    }
}
