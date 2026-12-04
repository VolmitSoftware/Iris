package art.arcane.iris.generation.hydrology.engine;

import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.hydrology.plan.WindowKey;
import art.arcane.iris.generation.hydrology.query.HydrologyFeatureQuery;
import art.arcane.iris.generation.hydrology.query.HydrologyFeatureRef;
import art.arcane.iris.generation.hydrology.query.HydrologyFeatureType;
import art.arcane.iris.generation.hydrology.underground.Grotto;
import art.arcane.iris.generation.hydrology.water.Reach;
import art.arcane.iris.testsupport.FakeHydrology;
import org.junit.Test;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class HydrologyRuntimeFeatureSearchTest extends HydrologyRuntimeSupport {
    @Test(timeout = 180_000L)
    public void nearestFeatureFindsPondAndRiver() throws Exception {
        FakePlanners planners = new FakePlanners(settings());
        HydrologyRuntime runtime = runtime(planners, () -> false);

        HydrologyFeatureRef pond = runtime.nearestFeature(0, 0, HydrologyFeatureQuery.of(HydrologyFeatureType.POND), 2048, ANY, RUNNING)
                .orElseThrow();
        assertEquals(new HydrologyFeatureRef(POND, HydrologyFeatureType.POND, 2, 70, 2), pond);
        assertEquals(0, planners.windowCalls(new WindowKey(3, 3)));
        assertEquals(new HydrologyFeatureRef(POND + 1, HydrologyFeatureType.POND, 300, 70, 300),
                runtime.nearestFeature(301, 299, HydrologyFeatureQuery.of(HydrologyFeatureType.POND), 64, ANY, RUNNING).orElseThrow());
        HydrologyFeatureRef river = runtime.nearestFeature(0, 0, HydrologyFeatureQuery.of(HydrologyFeatureType.RIVER), 2048, ANY, RUNNING)
                .orElseThrow();
        assertEquals(new HydrologyFeatureRef(RIVER, HydrologyFeatureType.RIVER, 1000, 80, 200), river);
        HydrologyFeatureRef fall = runtime.nearestFeature(0, 0, HydrologyFeatureQuery.of(HydrologyFeatureType.WATERFALL), 2048, ANY,
                RUNNING).orElseThrow();
        assertEquals(new HydrologyFeatureRef(RIVER, HydrologyFeatureType.WATERFALL, 1050, 75, 200), fall);
        HydrologyFeatureQuery water = HydrologyFeatureQuery.of(HydrologyFeatureType.RIVER, HydrologyFeatureType.POND);
        assertEquals(pond, runtime.nearestFeature(0, 0, water, 2048, ANY, RUNNING).orElseThrow());
        assertEquals(new HydrologyFeatureRef(RIVER, HydrologyFeatureType.RIVER, 1100, 70, 200),
                runtime.nearestFeature(1100, 100, water, 2048, ANY, RUNNING).orElseThrow());
        assertEquals(Optional.empty(), runtime.nearestFeature(0, 0, HydrologyFeatureQuery.of(HydrologyFeatureType.POND), 2, ANY, RUNNING));
        assertEquals(Optional.empty(), runtime.nearestFeature(0, 0,
                HydrologyFeatureQuery.of(HydrologyFeatureType.STREAM, HydrologyFeatureType.MAJOR_RIVER), 2048, ANY, RUNNING));
        assertEquals(FAR_POND, runtime.nearestFeature(1700, 150, HydrologyFeatureQuery.of(HydrologyFeatureType.POND), 512, ANY, RUNNING)
                .orElseThrow().id());
        HydrologyFeatureRef lake = runtime.nearestFeature(0, 0, HydrologyFeatureQuery.of(HydrologyFeatureType.LAKE), 4096, ANY, RUNNING)
                .orElseThrow();
        assertEquals(new HydrologyFeatureRef(LAKE, HydrologyFeatureType.LAKE, 2500, 90, 2500), lake);
    }

    @Test(timeout = 180_000L)
    public void seaInletsAreSearchedAndPreviewedAsTidalReaches() throws Exception {
        FakePlanners planners = new FakePlanners(settings());
        HydrologyRuntime runtime = runtime(planners, () -> false);
        HydrologyFeatureRef nearest = runtime.nearestFeature(1050, 405, HydrologyFeatureQuery.of(HydrologyFeatureType.SEA_INLET), 512, ANY,
                RUNNING).orElseThrow();
        assertEquals(new HydrologyFeatureRef(INLET, HydrologyFeatureType.SEA_INLET, 1048, 40, 400), nearest);
        HydrologyFeatureRef fromInland = runtime.nearestFeature(960, 400, HydrologyFeatureQuery.of(HydrologyFeatureType.SEA_INLET), 512, ANY,
                RUNNING).orElseThrow();
        assertEquals("a search lands in the half of the arm toward the sea", new HydrologyFeatureRef(INLET, HydrologyFeatureType.SEA_INLET, 1040, 40, 400), fromInland);
        HydrologyFeatureRef fromTheSea = runtime.nearestFeature(1200, 400, HydrologyFeatureQuery.of(HydrologyFeatureType.SEA_INLET), 512, ANY,
                RUNNING).orElseThrow();
        assertEquals("a search lands short of the open sea", new HydrologyFeatureRef(INLET, HydrologyFeatureType.SEA_INLET, 1072, 40, 400), fromTheSea);
        assertEquals("a tidal reach is not a river mouth", Optional.empty(),
                runtime.nearestFeature(1050, 405, HydrologyFeatureQuery.of(HydrologyFeatureType.MOUTH), 128, ANY, RUNNING));
        assertEquals(Optional.empty(),
                runtime.nearestFeature(0, 0, HydrologyFeatureQuery.of(HydrologyFeatureType.SEA_INLET), 64, ANY, RUNNING));
        assertEquals(List.of(INLET), runtime.planPreview(900, 300, 1100, 500).reaches().stream().map(Reach::id).filter(id -> id == INLET).toList());
    }

    @Test(timeout = 180_000L)
    public void grottosAreSearchedAtTheirMouthsAndListedByChunk() throws Exception {
        FakePlanners planners = new FakePlanners(settings());
        HydrologyRuntime runtime = runtime(planners, () -> false);
        Grotto grotto = FakePlanners.grotto();
        assertEquals(new HydrologyFeatureRef(grotto.id(), HydrologyFeatureType.GROTTO, grotto.mouthX(), grotto.seaLevel(), grotto.mouthZ()),
                runtime.nearestFeature(1050, 405, HydrologyFeatureQuery.of(HydrologyFeatureType.GROTTO), 512, ANY, RUNNING).orElseThrow());
        assertEquals(List.of(grotto), runtime.grottos(grotto.mouthX() >> 4, grotto.mouthZ() >> 4));
        assertEquals(List.of(), runtime.grottos(0, 0));
        assertEquals(List.of(grotto), runtime.planPreview(900, 300, 1100, 500).grottos());
    }

    @Test(timeout = 180_000L)
    public void nearestFeatureSkipsIneligibleCandidatesForTheNextNearest() throws Exception {
        FakePlanners planners = new FakePlanners(settings());
        HydrologyRuntime runtime = runtime(planners, () -> false);

        HydrologyFeatureRef seeded = runtime.nearestFeature(0, 0, HydrologyFeatureQuery.of(HydrologyFeatureType.POND), 2048,
                feature -> feature.id() != POND, RUNNING).orElseThrow();

        assertEquals(POND + 1, seeded.id());
        assertEquals(Optional.empty(), runtime.nearestFeature(0, 0, HydrologyFeatureQuery.of(HydrologyFeatureType.POND), 2048,
                feature -> false, RUNNING));
    }

    @Test(timeout = 180_000L)
    public void classifiesChannelTiersAndStandingWater() throws Exception {
        HydrologySettings settings = settings();
        FakePlanners planners = new FakePlanners(settings);
        HydrologyRuntime runtime = runtime(planners, () -> false);

        assertEquals(HydrologyFeatureType.STREAM, runtime.channelType(settings.tiers().getFirst()));
        assertEquals(HydrologyFeatureType.RIVER, runtime.channelType(settings.tiers().get(1)));
        assertEquals(HydrologyFeatureType.MAJOR_RIVER, runtime.channelType(settings.majorTier()));
        assertEquals(Set.of(HydrologyFeatureType.POND), runtime.standingWaterTypes(0, 0, POND));
        assertEquals(Set.of(HydrologyFeatureType.LAKE), runtime.standingWaterTypes(156, 156, LAKE));
        IllegalStateException missing = assertThrows(IllegalStateException.class, () -> runtime.standingWaterTypes(0, 0, 42L));
        assertTrue(missing.getMessage().contains("none of its hydrology plans define"));
    }

    @Test(timeout = 180_000L)
    public void standingWaterRefusesTheMainThreadAndDisabledHydrology() {
        FakePlanners planners = new FakePlanners(settings());
        HydrologyRuntime runtime = runtime(planners, () -> true);

        assertThrows(IllegalStateException.class, () -> runtime.standingWaterTypes(0, 0, POND));
        assertThrows(IllegalStateException.class, () -> FakeHydrology.disabled().standingWaterTypes(0, 0, POND));
        assertThrows(IllegalStateException.class, () -> FakeHydrology.disabled().channelType(settings().tiers().getFirst()));
    }

    @Test(timeout = 180_000L)
    public void nearestFeatureRefusesMainThreadAndBoundsItsSearch() throws Exception {
        FakePlanners planners = new FakePlanners(settings());
        ExecutorService pool = pool(planners, 4);
        AtomicBoolean main = new AtomicBoolean(true);
        HydrologyRuntime runtime = runtime(planners, pool, main::get);
        try {
            runtime.nearestFeature(0, 0, HydrologyFeatureQuery.of(HydrologyFeatureType.POND), 64, ANY, RUNNING);
            fail("A feature search on the main thread must refuse");
        } catch (IllegalStateException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("main thread"));
        }
        main.set(false);
        pool.submit(() -> null).get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        assertEquals(0, planners.windowOrder().size());
        assertEquals(0, planners.regionArrivals.get());

        assertEquals(Optional.empty(),
                runtime.nearestFeature(10_000, 10_000, HydrologyFeatureQuery.of(HydrologyFeatureType.POND), 64, ANY, RUNNING));
        assertEquals(25, planners.windowOrder().size());

        CountDownLatch regions = new CountDownLatch(1);
        planners.regionGate = regions;
        int before = planners.regionArrivals.get();
        FutureTask<Optional<HydrologyFeatureRef>> lake = new FutureTask<>(() -> runtime.nearestFeature(-20_000, -20_000,
                HydrologyFeatureQuery.of(HydrologyFeatureType.LAKE), 64, ANY, RUNNING));
        Thread search = new Thread(lake);
        search.start();
        await(() -> planners.regionArrivals.get() - before >= 4, "every lake region to plan at once");
        regions.countDown();
        assertEquals(Optional.empty(), lake.get(TIMEOUT_SECONDS, TimeUnit.SECONDS));
    }
}
