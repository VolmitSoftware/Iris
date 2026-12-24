package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.biome.FloatingIslandSample;
import art.arcane.iris.generation.biome.FloatingIslandSamples;
import art.arcane.iris.generation.biome.IrisFloatingChildBiomes;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.structure.object.FloatingObjectFootprint;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.iris.structure.object.IrisObjectRotation;
import art.arcane.iris.structure.object.IrisObjectTranslate;
import art.arcane.iris.testsupport.PlatformBinding;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.BlockPosition;
import art.arcane.volmlib.util.math.RNG;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class IslandObjectGroundFilterTest {
    @Rule
    public final PlatformBinding platform = PlatformBinding.mockPlatform();

    private static final int BASE_Y = 100;
    private static final int THICKNESS = 10;
    private static final int PICKED = 8;

    private IrisData data;
    private MantleWriter writer;
    private IrisFloatingChildBiomes entry;
    private FloatingIslandSample sample;
    private NativeBlockState grass;
    private NativeBlockState stone;
    private NativeBlockState dirt;

    @Before
    public void createIsland() {
        data = mock(IrisData.class);
        writer = mock(MantleWriter.class);
        entry = new IrisFloatingChildBiomes();
        boolean[] mask = new boolean[THICKNESS];
        Arrays.fill(mask, true);
        sample = FloatingIslandSamples.of(entry, BASE_Y, mask);
        grass = state("minecraft:grass_block");
        stone = state("minecraft:stone");
        dirt = state("minecraft:dirt");
    }

    @Test
    public void reportedFilterRejectsGrassTopIsland() {
        IrisObjectPlacement placement = placement();
        placement.setGroundWhitelist(new KList<>("minecraft:bedrock"));
        placement.setGroundBlacklist(new KList<>("minecraft:grass_block"));

        assertEquals(-1, placeOnTop(placement));
        verify(writer, never()).set(anyInt(), anyInt(), anyInt(), any());
    }

    @Test
    public void grassWhitelistPlacesOnGrassTopIsland() {
        IrisObjectPlacement placement = placement();
        placement.setGroundWhitelist(new KList<>("minecraft:grass_block"));

        assertTrue(placeOnTop(placement) >= 0);
        verify(writer, atLeastOnce()).set(anyInt(), anyInt(), anyInt(), any());
    }

    @Test
    public void undersideObjectsFilterAgainstTheIslandUnderside() {
        IrisObjectPlacement underside = placement();
        underside.setGroundWhitelist(new KList<>("minecraft:dirt"));
        IrisObjectPlacement top = placement();
        top.setGroundWhitelist(new KList<>("minecraft:grass_block"));

        assertTrue(placeUnderneath(underside) >= 0);
        assertEquals(-1, placeUnderneath(top));
    }

    @Test
    public void leavesYieldToTheObjectsInThePlan() {
        BlockPosition free = new BlockPosition(PICKED, sample.topY() + 3, PICKED);
        BlockPosition taken = new BlockPosition(PICKED, sample.topY() + 4, PICKED);
        when(writer.beginTreeCanopy(free)).thenReturn(true);
        IslandObjectPlacer placer = IslandObjectPlacer.top(writer, this::sample, this::island, entry, sample.topY());

        assertTrue(placer.beginTreeCanopy(free));
        placer.endTreeCanopy();
        assertFalse(placer.beginTreeCanopy(taken));
        verify(writer).endTreeCanopy();
    }

    private int placeOnTop(IrisObjectPlacement placement) {
        IrisObject object = tree();
        FloatingObjectFootprint footprint = FloatingObjectFootprint.compute(object);
        int topY = sample.topY();
        IrisObjectPlacement anchored = placement.toPlacement("test/tree");
        anchored.setTranslate(new IrisObjectTranslate());
        anchored.setRotation(IrisObjectRotation.of(0, 0, 0));
        anchored.setForcePlace(true);
        anchored.setBottom(false);
        int wx = PICKED - footprint.getTallestKx();
        int wz = PICKED - footprint.getTallestKz();
        int yv = topY + 1 - footprint.getLowestSolidKeyY();
        IslandObjectPlacer placer = IslandObjectPlacer.top(writer, this::sample, this::island, entry, topY);
        return MantleFloatingObjectComponent.placeOnIsland(object, wx, yv, wz, placer, anchored, placement.waterRule(),
                writer, new RNG(42L), data);
    }

    private int placeUnderneath(IrisObjectPlacement placement) {
        IrisObject object = tree();
        FloatingObjectFootprint footprint = FloatingObjectFootprint.compute(object);
        IrisObjectRotation rotation = IrisObjectRotation.xFlip180WithY(0);
        int bottomY = sample.bottomY();
        IrisObjectPlacement inverted = placement.toPlacement("test/tree");
        inverted.setTranslate(new IrisObjectTranslate());
        inverted.setRotation(rotation);
        inverted.setForcePlace(true);
        inverted.setBottom(false);
        int wx = MantleFloatingObjectComponent.invertedBaseX(0, PICKED, footprint, rotation);
        int wz = MantleFloatingObjectComponent.invertedBaseZ(0, PICKED, footprint, rotation);
        int yv = MantleFloatingObjectComponent.invertedBaseY(bottomY, footprint, rotation);
        IslandObjectPlacer placer = IslandObjectPlacer.bottom(writer, this::sample, this::island, entry, bottomY);
        return MantleFloatingObjectComponent.placeOnIsland(object, wx, yv, wz, placer, inverted, placement.waterRule(),
                writer, new RNG(42L), data);
    }

    private FloatingIslandSample sample(int x, int z) {
        return x >= 0 && x < 16 && z >= 0 && z < 16 ? sample : null;
    }

    private NativeBlockState island(FloatingIslandSample column, int x, int y, int z) {
        int index = y - column.islandBaseY;
        if (index < 0 || index >= column.solidMask.length) {
            return null;
        }
        if (y == column.topY()) {
            return grass;
        }
        return y == column.bottomY() ? dirt : stone;
    }

    private static IrisObjectPlacement placement() {
        IrisObjectPlacement placement = new IrisObjectPlacement();
        placement.setPlace(new KList<>("test/tree"));
        return placement;
    }

    /** A two-block trunk under a 3 x 3 canopy. */
    private IrisObject tree() {
        IrisObject object = new IrisObject(3, 3, 3);
        object.setUnsigned(1, 0, 1, stone);
        object.setUnsigned(1, 1, 1, stone);
        for (int x = 0; x < 3; x++) {
            for (int z = 0; z < 3; z++) {
                object.setUnsigned(x, 2, z, stone);
            }
        }
        return object;
    }

    private static NativeBlockState state(String key) {
        NativeBlockState state = mock(NativeBlockState.class);
        when(state.key()).thenReturn(key);
        when(state.materialKey()).thenReturn(key);
        when(state.isSolid()).thenReturn(true);
        return state;
    }
}
