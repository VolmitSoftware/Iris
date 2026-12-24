package art.arcane.iris.generation.runtime;

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.volmlib.util.collection.KMap;
import art.arcane.volmlib.util.mantle.runtime.Mantle;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.mantle.runtime.MantleDataAdapter;
import art.arcane.volmlib.util.mantle.runtime.TectonicPlate;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterBiomeInject;
import art.arcane.volmlib.util.matter.slices.BiomeInjectMatter;
import org.junit.Test;

import java.util.Iterator;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class TectonicPlateParticipantTest {
    private static final int WORLD_HEIGHT = 256;

    @Test
    public void plateWeightGrowsWithItsSlices() {
        TectonicPlate<Matter> plate = plate(0, 0);
        long empty = TectonicPlateParticipant.plateBytes(plate);

        fill(plate, 4);

        assertTrue(empty > 0L);
        assertTrue(TectonicPlateParticipant.plateBytes(plate) > empty + 4L * 16L * 16L * 16L);
    }

    @Test
    @SuppressWarnings("unchecked")
    public void limitSavesIdlePlatesUntilUnderTheLimit() {
        KMap<Long, TectonicPlate<Matter>> loaded = new KMap<>();
        for (int x = 0; x < 4; x++) {
            TectonicPlate<Matter> plate = plate(x, 0);
            fill(plate, 2);
            loaded.put((long) x, plate);
        }
        Mantle<Matter> mantle = mock(Mantle.class);
        when(mantle.getLoadedRegions()).thenReturn(loaded);
        when(mantle.saveOldestIdleTectonicPlate()).thenAnswer(invocation -> {
            Iterator<Long> keys = loaded.keySet().iterator();
            if (!keys.hasNext()) {
                return false;
            }
            keys.next();
            keys.remove();
            return true;
        });
        TectonicPlateParticipant participant = new TectonicPlateParticipant("plates", mantle);
        long full = participant.weightBytes();
        assertTrue(full > 0L);
        assertEquals(0L, participant.meter().hits());

        participant.limit(full / 2L);

        assertTrue(participant.weightBytes() <= full / 2L);
        assertTrue(loaded.size() < 4);
        assertTrue(!loaded.isEmpty());
        participant.limit(0L);
        assertEquals(0L, participant.weightBytes());
    }

    @Test
    @SuppressWarnings("unchecked")
    public void platesNothingUsedForAWholeWindowAreIdle() {
        KMap<Long, TectonicPlate<Matter>> loaded = new KMap<>();
        TectonicPlate<Matter> old = plate(0, 0);
        TectonicPlate<Matter> recent = plate(1, 0);
        fill(old, 2);
        fill(recent, 1);
        loaded.put(0L, old);
        loaded.put(1L, recent);
        Mantle<Matter> mantle = mock(Mantle.class);
        when(mantle.getLoadedRegions()).thenReturn(loaded);
        when(mantle.lastUsed(0L)).thenReturn(900L);
        when(mantle.lastUsed(1L)).thenReturn(1_500L);
        AtomicLong clock = new AtomicLong(1_000L);
        TectonicPlateParticipant participant = new TectonicPlateParticipant("plates", mantle, clock::get, () -> 0L);

        participant.startWindow();
        participant.weightBytes();
        assertEquals(0L, participant.idleBytes());

        clock.set(2_000L);
        participant.startWindow();
        participant.weightBytes();
        assertEquals(TectonicPlateParticipant.plateBytes(old), participant.idleBytes());

        clock.set(3_000L);
        participant.startWindow();
        assertEquals(participant.weightBytes(), participant.idleBytes());
    }

    @Test
    @SuppressWarnings("unchecked")
    public void anIdlePlateIsWeighedOnceMoreAndThenKeepsItsWeight() {
        TectonicPlate<Matter> plate = plate(0, 0);
        fill(plate, 1);
        Mantle<Matter> mantle = mock(Mantle.class);
        when(mantle.getLoadedRegions()).thenReturn(new KMap<Long, TectonicPlate<Matter>>().qput(0L, plate));
        when(mantle.lastUsed(0L)).thenReturn(1_500L);
        AtomicLong clock = new AtomicLong(1_000L);
        TectonicPlateParticipant participant = new TectonicPlateParticipant("plates", mantle, clock::get, () -> 0L);
        participant.startWindow();
        long small = participant.weightBytes();

        fill(plate, 2);
        clock.set(2_000L);
        participant.startWindow();
        clock.set(3_000L);
        participant.startWindow();
        long settled = participant.weightBytes();
        fill(plate, 3);

        assertTrue(settled > small);
        assertEquals(settled, participant.weightBytes());
        assertEquals(settled, participant.idleBytes());

        when(mantle.lastUsed(0L)).thenReturn(3_500L);
        assertTrue(participant.weightBytes() > settled);
        assertEquals(0L, participant.idleBytes());
    }

    @Test
    @SuppressWarnings("unchecked")
    public void platesInUseAreWeighedAgainAfterAPauseThatFollowsTheCost() {
        TectonicPlate<Matter> plate = plate(0, 0);
        Mantle<Matter> mantle = mock(Mantle.class);
        AtomicLong nanos = new AtomicLong();
        when(mantle.getLoadedRegions()).thenReturn(new KMap<Long, TectonicPlate<Matter>>().qput(0L, plate));
        when(mantle.lastUsed(0L)).thenAnswer(invocation -> {
            nanos.addAndGet(10L);
            return 1_500L;
        });
        TectonicPlateParticipant participant = new TectonicPlateParticipant("plates", mantle, () -> 1_000L, nanos::get);
        long empty = participant.weightBytes();
        fill(plate, 1);

        nanos.set(999L);
        assertEquals(empty, participant.weightBytes());

        nanos.set(1_000L);
        assertTrue(participant.weightBytes() > empty);
    }

    private static TectonicPlate<Matter> plate(int x, int z) {
        MantleDataAdapter<Matter> adapter = IrisEngineMantle.createRuntimeDataAdapter(mock(IrisData.class));
        return new TectonicPlate<>(WORLD_HEIGHT, x, z, adapter, IrisEngineMantle.createRuntimeHooks());
    }

    private static void fill(TectonicPlate<Matter> plate, int chunks) {
        MatterBiomeInject value = BiomeInjectMatter.get("minecraft:plains");
        for (int chunkX = 0; chunkX < chunks; chunkX++) {
            MantleChunk<Matter> chunk = plate.getOrCreate(chunkX, 0);
            Matter section = chunk.getOrCreate(0);
            BiomeInjectMatter slice = new BiomeInjectMatter(16, 16, 16);
            section.putSlice(MatterBiomeInject.class, slice);
            for (int x = 0; x < 16; x++) {
                for (int y = 0; y < 16; y++) {
                    for (int z = 0; z < 16; z++) {
                        slice.set(x, y, z, value);
                    }
                }
            }
        }
    }
}
