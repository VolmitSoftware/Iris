package art.arcane.iris.generation.mantle;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.cave.CaveHost;
import art.arcane.iris.generation.cave.CarvingMode;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.iris.generation.decoration.IrisHeadroom;
import art.arcane.iris.generation.decoration.IrisProceduralObjects;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.SeedManager;
import art.arcane.iris.generation.runtime.UpperDimensionContext;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.structure.object.IObjectPlacer;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.iris.structure.object.ObjectWaterRule;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.matter.MatterCavern;
import art.arcane.volmlib.util.stream.ProceduralStream;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.InOrder;
import org.mockito.stubbing.Answer;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class MantleObjectComponentWaterPlacementTest {
    private static final Answer<Integer> PLACES = call -> 64;
    private static final Answer<Integer> REJECTS = call -> -1;
    private static final Answer<Integer> THROWS = call -> {
        throw new IllegalArgumentException("malformed object");
    };

    private IrisSettings previousSettings;

    @Before
    public void bindSettings() {
        previousSettings = IrisSettings.settings;
        IrisSettings.settings = new IrisSettings();
    }

    @After
    public void restoreSettings() {
        IrisSettings.settings = previousSettings;
    }

    @Test
    public void acceptedSurfacePlacementIsRecordedThenEnded() {
        Fixture fixture = new Fixture(PLACES);
        fixture.biome.setObjects(new KList<>(fixture.surfacePlacement()));

        fixture.generate();

        fixture.assertRecordedThenEnded();
    }

    @Test
    public void rejectedSurfacePlacementEndsWithoutBeingRecorded() {
        Fixture fixture = new Fixture(REJECTS);
        fixture.biome.setObjects(new KList<>(fixture.surfacePlacement()));

        fixture.generate();

        fixture.assertEndedUnrecorded();
    }

    @Test
    public void thrownSurfacePlacementEndsWithoutBeingRecorded() {
        Fixture fixture = new Fixture(THROWS);
        fixture.biome.setObjects(new KList<>(fixture.surfacePlacement()));

        fixture.generate();

        fixture.assertEndedUnrecorded();
    }

    @Test
    public void aRareObjectUnderWaterIsDrawnAgainUntilOneFits() {
        AtomicInteger draws = new AtomicInteger();
        Fixture fixture = new Fixture(call -> draws.incrementAndGet() < 3 ? -1 : 64);
        fixture.biome.setObjects(new KList<>(fixture.rarePlacement(true)));

        fixture.generate();

        assertEquals(3, draws.get());
        verify(fixture.placer, times(1)).recordObjectPlacement(anyInt());
    }

    @Test
    public void aRareObjectOnLandIsDrawnOnce() {
        AtomicInteger draws = new AtomicInteger();
        Fixture fixture = new Fixture(call -> {
            draws.incrementAndGet();
            return -1;
        });
        fixture.biome.setObjects(new KList<>(fixture.rarePlacement(false)));

        fixture.generate();

        assertEquals(1, draws.get());
    }

    @Test
    public void rejectedCavePlacementEndsWithoutBeingRecorded() {
        Fixture fixture = new Fixture(REJECTS);
        fixture.biome.setObjects(new KList<>(fixture.cavePlacement()));

        fixture.generate();

        fixture.assertEndedUnrecorded();
    }

    @Test
    public void thrownCavePlacementEndsWithoutBeingRecorded() {
        Fixture fixture = new Fixture(THROWS);
        fixture.biome.setObjects(new KList<>(fixture.cavePlacement()));

        fixture.generate();

        fixture.assertEndedUnrecorded();
    }

    @Test
    public void proceduralPlacementOutsideTheTransitionFootprintIsLeftOut() {
        Fixture fixture = new Fixture(PLACES);
        fixture.biome.setProceduralObjects(fixture.proceduralObjects());
        when(fixture.complex.allowsNewGenerationFootprint(anyInt(), anyInt(), anyInt(), anyInt())).thenReturn(false);

        fixture.generate();

        verify(fixture.placer, never()).beginObjectPlacement(any());
    }

    @Test
    public void rejectedProceduralPlacementEndsWithoutBeingRecorded() {
        Fixture fixture = new Fixture(REJECTS);
        fixture.biome.setProceduralObjects(fixture.proceduralObjects());

        fixture.generate();

        fixture.assertEndedUnrecorded();
    }

    @Test
    public void thrownProceduralPlacementEndsWithoutBeingRecorded() {
        Fixture fixture = new Fixture(THROWS);
        fixture.biome.setProceduralObjects(fixture.proceduralObjects());

        fixture.generate();

        fixture.assertEndedUnrecorded();
    }

    @Test
    public void aRecipeThatCannotBeBakedLeavesTheOthersInTheChunk() {
        Fixture fixture = new Fixture(PLACES);
        IrisObjectPlacement broken = fixture.scatterPlacement(CarvingMode.SURFACE_ONLY);
        when(broken.getObject(any(), any(), any())).thenThrow(new IllegalArgumentException("Stem radius too large"));
        fixture.biome.setProceduralObjects(fixture.scattered(broken, fixture.scatterPlacement(CarvingMode.SURFACE_ONLY)));

        fixture.generate();

        fixture.assertRecordedThenEnded();
    }

    @Test
    public void scatteredObjectsAreMadeForTheCaveTheyStandIn() {
        Fixture fixture = new Fixture(PLACES);
        IrisObjectPlacement cave = fixture.scatterPlacement(CarvingMode.CARVING_ONLY);
        IrisObjectPlacement surface = fixture.scatterPlacement(CarvingMode.SURFACE_ONLY);
        fixture.biome.setProceduralObjects(fixture.scattered(cave, surface));

        fixture.generate();

        verify(cave).getObject(any(), any(), eq(new CaveRoom(20, 27)));
        verify(surface).getObject(any(), any(), isNull());
    }

    @Test
    public void rejectedUpperPlacementEndsWithoutBeingRecorded() {
        Fixture fixture = new Fixture(REJECTS);
        fixture.upperObjects();

        fixture.generate();

        fixture.assertEndedUnrecorded();
    }

    @Test
    public void thrownUpperPlacementEndsWithoutBeingRecorded() {
        Fixture fixture = new Fixture(THROWS);
        fixture.upperObjects();

        fixture.generate();

        fixture.assertEndedUnrecorded();
    }

    @Test
    public void caveObjectsAnchorOnlyInColumnsWithTheHeadroomTheyAskFor() {
        assertTrue(anchorsWith(new IrisHeadroom()));
        assertTrue(anchorsWith(new IrisHeadroom(8, 8)));
        assertFalse(anchorsWith(new IrisHeadroom(9, 256)));
        assertFalse(anchorsWith(new IrisHeadroom(1, 7)));
    }

    @Test
    public void defaultHeadroomNeverMeasuresTheCave() {
        Fixture fixture = new Fixture(REJECTS);
        fixture.biome.setObjects(new KList<>(fixture.cavePlacement()));

        fixture.generate();

        verify(fixture.placer, never()).isCarved(anyInt(), anyInt(), anyInt());
    }

    @Test
    public void surfaceObjectsIgnoreHeadroom() {
        Fixture fixture = new Fixture(PLACES);
        IrisObjectPlacement surface = fixture.surfacePlacement();
        when(surface.getHeadroom()).thenReturn(new IrisHeadroom(100, 200));
        fixture.biome.setObjects(new KList<>(surface));

        fixture.generate();

        fixture.assertRecordedThenEnded();
    }

    /** Every column of the fixture is open from 20 to 27. */
    private static boolean anchorsWith(IrisHeadroom headroom) {
        Fixture fixture = new Fixture(REJECTS);
        IrisObjectPlacement cave = fixture.cavePlacement();
        when(cave.getHeadroom()).thenReturn(headroom);
        fixture.biome.setObjects(new KList<>(cave));
        fixture.generate();
        return mockingDetails(fixture.placer).getInvocations().stream()
                .anyMatch(call -> call.getMethod().getName().equals("beginObjectPlacement"));
    }

    private static final class Fixture {
        private final IrisBiome biome = new IrisBiome();
        private final IrisComplex complex = mock(IrisComplex.class);
        private final IrisObject object = mock(IrisObject.class);
        private final Engine engine = mock(Engine.class);
        private final IrisDimension dimension = mock(IrisDimension.class);
        private final ObjectPassPlacer placer = mock(ObjectPassPlacer.class);
        private final ChunkContext context = mock(ChunkContext.class);
        private final MantleObjectComponent component;

        @SuppressWarnings("unchecked")
        private Fixture(Answer<Integer> placement) {
            when(dimension.getAllRegions(any())).thenReturn(new KList<>());
            when(dimension.getReachableBiomes(any())).thenReturn(new KList<>());
            when(dimension.getCaveBindings()).thenReturn(CaveHost.Bindings.EMPTY);
            when(engine.getDimension()).thenReturn(dimension);
            when(engine.getCaveBiome(anyInt(), anyInt())).thenReturn(biome);
            when(engine.getSeedManager()).thenReturn(mock(SeedManager.class));
            when(engine.getHeight()).thenReturn(256);
            when(engine.getComplex()).thenReturn(complex);
            EngineMantle engineMantle = mock(EngineMantle.class);
            when(engineMantle.getEngine()).thenReturn(engine);
            when(engineMantle.getData()).thenReturn(mock(IrisData.class));
            when(engineMantle.getComplex()).thenReturn(complex);
            when(engineMantle.trueHeight(anyInt(), anyInt())).thenReturn(120);

            when(object.getLoadKey()).thenReturn("trees/water");
            when(object.getW()).thenReturn(1);
            when(object.getH()).thenReturn(1);
            when(object.getD()).thenReturn(1);
            doAnswer(placement).when(object).place(anyInt(), anyInt(), any(IObjectPlacer.class), any(IrisObjectPlacement.class),
                    any(RNG.class), any(), any(), any());
            doAnswer(placement).when(object).place(anyInt(), anyInt(), anyInt(), any(IObjectPlacer.class), any(IrisObjectPlacement.class),
                    any(RNG.class), any(), any(), any());
            doAnswer(placement).when(object).placeOverhead(anyInt(), anyInt(), anyInt(), any(IObjectPlacer.class),
                    any(IrisObjectPlacement.class), any(RNG.class), any(), any());

            biome.setLoadKey("water-biome");
            IrisRegion region = new IrisRegion();
            region.setLoadKey("water-region");
            ProceduralStream<IrisRegion> regions = mock(ProceduralStream.class);
            when(regions.get(anyDouble(), anyDouble())).thenReturn(region);
            ProceduralStream<IrisBiome> biomes = mock(ProceduralStream.class);
            when(biomes.get(anyDouble(), anyDouble())).thenReturn(biome);
            ProceduralStream<Integer> heights = mock(ProceduralStream.class);
            when(heights.get(anyDouble(), anyDouble())).thenReturn(64);
            when(complex.allowsNewGenerationChunk(anyInt(), anyInt())).thenReturn(true);
            when(complex.allowsNewGenerationFootprint(anyInt(), anyInt(), anyInt(), anyInt())).thenReturn(true);
            when(complex.getRegionStream()).thenReturn(regions);
            when(complex.getTrueBiomeStream()).thenReturn(biomes);
            when(complex.getRoundedHeighteightStream()).thenReturn(heights);
            when(context.getComplex()).thenReturn(complex);
            when(placer.getEngine()).thenReturn(engine);
            when(placer.getCarvedColumn(anyInt(), anyInt(), anyInt())).thenAnswer(call -> {
                byte[] column = new byte[call.<Integer>getArgument(2)];
                Arrays.fill(column, 20, 28, (byte) 1);
                return column;
            });
            when(placer.isCarved(anyInt(), anyInt(), anyInt())).thenAnswer(call -> {
                int y = call.getArgument(1);
                return y >= 20 && y < 28;
            });
            when(placer.getDataIfPresent(anyInt(), anyInt(), anyInt(), eq(MatterCavern.class)))
                    .thenReturn(new MatterCavern(true, "", (byte) 0));
            component = new MantleObjectComponent(engineMantle);
        }

        private IrisObjectPlacement surfacePlacement() {
            IrisObjectPlacement placement = placement(CarvingMode.SURFACE_ONLY);
            when(placement.getDensity(any(RNG.class), anyDouble(), anyDouble(), any())).thenReturn(1);
            when(placement.getObject(any(), any(RNG.class), any())).thenReturn(object);
            return placement;
        }

        private IrisObjectPlacement rarePlacement(boolean underwater) {
            IrisObjectPlacement placement = surfacePlacement();
            when(placement.isSeparated()).thenReturn(true);
            when(placement.getSeparation()).thenReturn(1);
            when(placement.isUnderwater()).thenReturn(underwater);
            return placement;
        }

        private IrisObjectPlacement cavePlacement() {
            IrisObjectPlacement placement = placement(CarvingMode.CARVING_ONLY);
            when(placement.getDensity(any(RNG.class), anyDouble(), anyDouble(), any())).thenReturn(1);
            when(placement.getObject(any(), any(RNG.class), any())).thenReturn(object);
            return placement;
        }

        private IrisProceduralObjects proceduralObjects() {
            return scattered(scatterPlacement(CarvingMode.SURFACE_ONLY));
        }

        private IrisObjectPlacement scatterPlacement(CarvingMode carving) {
            IrisObjectPlacement placement = placement(carving);
            when(placement.getDensity(any(RNG.class), anyDouble(), anyDouble(), any())).thenReturn(1);
            when(placement.getObject(any(), any(), any())).thenReturn(object);
            return placement;
        }

        private IrisProceduralObjects scattered(IrisObjectPlacement... recipes) {
            IrisProceduralObjects objects = new IrisProceduralObjects();
            objects.setRecipes(new KList<>(recipes));
            return objects;
        }

        private void upperObjects() {
            IrisObjectPlacement forced = placement(CarvingMode.ANYWHERE);
            IrisObjectPlacement source = placement(CarvingMode.SURFACE_ONLY);
            when(source.getDensity(any(RNG.class), anyDouble(), anyDouble(), any())).thenReturn(1);
            when(source.getObject(any(UpperDimensionContext.class), any(RNG.class), any())).thenReturn(object);
            when(source.toPlacement(anyString())).thenReturn(forced);
            IrisBiome upperBiome = new IrisBiome();
            upperBiome.setLoadKey("upper-biome");
            upperBiome.setObjects(new KList<>(source));
            UpperDimensionContext upper = mock(UpperDimensionContext.class);
            when(upper.getUpperBiome(anyInt(), anyInt())).thenReturn(upperBiome);
            when(upper.getDimension()).thenReturn(dimension);
            when(upper.getEffectiveSurfaceY(anyInt(), anyInt())).thenReturn(64);
            when(engine.getUpperContext()).thenReturn(upper);
            when(dimension.isUpperDimensionObjects()).thenReturn(true);
        }

        private IrisObjectPlacement placement(CarvingMode carving) {
            IrisObjectPlacement placement = mock(IrisObjectPlacement.class);
            when(placement.getChance()).thenReturn(2D);
            when(placement.getCarvingSupport()).thenReturn(carving);
            when(placement.getPlace()).thenReturn(new KList<>("trees/water"));
            when(placement.getHeadroom()).thenReturn(new IrisHeadroom());
            when(placement.getAllowedCollisions()).thenReturn(new KList<>());
            when(placement.getForbiddenCollisions()).thenReturn(new KList<>());
            when(placement.scaleObject(any(RNG.class), any(), any())).thenReturn(object);
            when(placement.waterRule()).thenReturn(ObjectWaterRule.ENTERS_WATER);
            return placement;
        }

        private void generate() {
            component.generateOrigin(placer, 0, 0, context);
        }

        private void assertEndedUnrecorded() {
            InOrder order = inOrder(placer);
            order.verify(placer).beginObjectPlacement(ObjectWaterRule.ENTERS_WATER);
            order.verify(placer).endObjectPlacement();
            verify(placer, never()).recordObjectPlacement(anyInt());
        }

        private void assertRecordedThenEnded() {
            InOrder order = inOrder(placer);
            order.verify(placer).beginObjectPlacement(ObjectWaterRule.ENTERS_WATER);
            order.verify(placer).recordObjectPlacement(anyInt());
            order.verify(placer).endObjectPlacement();
        }
    }
}
