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
