package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.runtime.IrisEngineMantle;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.world.storage.matter.IrisMatterSupport;
import art.arcane.iris.world.storage.matter.PreObjectMatterCell;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.mantle.runtime.MantleHooks;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterCavern;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.mock;

public class CarvedMaskTest {
    private static final MatterCavern AIR = new MatterCavern(true, "", (byte) 0);
    private static final MatterCavern PAINTED_ROCK = new MatterCavern(false, "carving/ice", (byte) 0);

    @BeforeClass
    public static void registerMatter() {
        IrisMatterSupport.ensureRegistered();
    }

    @Test
    public void everyRunMatchesTheTerrainViewBlockByBlock() {
        for (int height : new int[]{64, 96, 128, 150}) {
            for (int seed = 0; seed < 4; seed++) {
                MantleChunk<Matter> chunk = noise(height, new Random(seed));
                CarvedMask mask = CarvedMask.of(chunk, height);
                for (int column = 0; column < 256; column++) {
                    int x = column >> 4;
                    int z = column & 15;
                    int carved = height;
                    int rock = height;
                    for (int y = height; y >= 0; y--) {
                        if (y < height && isCarved(chunk, x, y, z)) {
                            carved = y;
                        } else if (y < height) {
                            rock = y;
                        }
                        assertEquals(carved, mask.carvedFrom(x - 32, y, z + 48));
                        assertEquals(rock, mask.rockFrom(x - 32, y, z + 48));
                    }
                }
            }
        }
    }

    @Test
    public void reusedStorageDropsAllPreviousCavernsAndAdaptsToWorldHeight() {
        CarvedMask mask = CarvedMask.of(noise(150, new Random(7)), 150);
        CarvedMask fresh = CarvedMask.snapshot(chunk(150), 150, mask);
        org.junit.Assert.assertSame(mask, fresh);
        for (int column = 0; column < 256; column++) {
            assertEquals(150, fresh.carvedFrom(column >> 4, 0, column & 15));
        }
        assertEquals(96, CarvedMask.snapshot(chunk(96), 96, fresh).carvedFrom(0, 0, 0));
    }

    @Test
    public void anUntouchedChunkIsAllRock() {
        CarvedMask mask = CarvedMask.of(chunk(96), 96);

        assertEquals(96, mask.carvedFrom(3, 0, 9));
        assertEquals(5, mask.rockFrom(3, 5, 9));
    }

    private static MantleChunk<Matter> chunk(int height) {
        return new MantleChunk<>((height + 15) >> 4, 0, 0, IrisEngineMantle.createRuntimeDataAdapter(mock(IrisData.class)), MantleHooks.NONE);
    }

    private static MantleChunk<Matter> noise(int height, Random random) {
        MantleChunk<Matter> chunk = chunk(height);
        for (int y = 0; y < height; y++) {
            if ((y >> 4) % 3 == 2) {
                continue;
            }
            for (int column = 0; column < 256; column++) {
                int x = column >> 4;
                int z = column & 15;
                int roll = random.nextInt(20);
                Matter matter = chunk.getOrCreate(y >> 4);
                if (roll < 11) {
                    matter.slice(MatterCavern.class).set(x, y & 15, z, roll == 0 ? PAINTED_ROCK : AIR);
                }
                if (roll > 8 && roll < 13) {
                    matter.slice(PreObjectMatterCell.class).set(x, y & 15, z, switch (roll) {
                        case 9 -> PreObjectMatterCell.cavern(null);
                        case 10, 11 -> PreObjectMatterCell.cavern(AIR);
                        default -> PreObjectMatterCell.string("object");
                    });
                }
            }
        }
        return chunk;
    }

    private static boolean isCarved(MantleChunk<Matter> chunk, int x, int y, int z) {
        MatterCavern cavern = TerrainMatterView.get(chunk, x, y, z, MatterCavern.class);
        return cavern != null && cavern.isCavern();
    }
}
