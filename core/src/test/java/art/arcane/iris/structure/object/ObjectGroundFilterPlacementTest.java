package art.arcane.iris.structure.object;

import art.arcane.iris.generation.block.TileData;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.testsupport.PlatformBinding;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.RNG;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class ObjectGroundFilterPlacementTest {
    @Rule
    public final PlatformBinding platform = PlatformBinding.mockPlatform();

    private static final int SURFACE_Y = 80;
    private static final int ROOF_Y = 120;

    private IrisData data;
    private NativeBlockState grass;
    private NativeBlockState stone;
    private NativeBlockState glowstone;
    private NativeBlockState air;

    @Before
    public void createBlocks() {
        data = mock(IrisData.class);
        grass = state("minecraft:grass_block", true);
        stone = state("minecraft:stone", true);
        glowstone = state("minecraft:glowstone", true);
        air = state("minecraft:air", false);
    }

    @Test
    public void whitelistPlacesOnlyOnListedGround() {
        IrisObjectPlacement placement = placement().setGroundWhitelist(new KList<>("minecraft:grass_block"));

        assertTrue(place(new GroundPlacer(grass), placement) >= 0);
        assertEquals(-1, place(new GroundPlacer(stone), placement));
    }

    @Test
    public void blacklistSkipsListedGround() {
        IrisObjectPlacement placement = placement().setGroundBlacklist(new KList<>("minecraft:stone"));

        assertTrue(place(new GroundPlacer(grass), placement) >= 0);
        assertEquals(-1, place(new GroundPlacer(stone), placement));
    }

    @Test
    public void forcePlaceStillHonorsTheFilter() {
        IrisObjectPlacement placement = placement().setGroundWhitelist(new KList<>("minecraft:grass_block"));
        placement.setForcePlace(true);

        assertEquals(-1, place(new GroundPlacer(stone), placement));
    }

    @Test
    public void floatingPlacementsHaveNoGroundToFilter() {
        IrisObjectPlacement placement = placement().setGroundWhitelist(new KList<>("minecraft:grass_block"));
        placement.setMode(ObjectPlaceMode.FLOATING);
        placement.setTranslate(new IrisObjectTranslate().setY(SURFACE_Y + 20));

        assertTrue(place(new GroundPlacer(stone), placement) >= 0);
    }

    @Test
    public void originCheckIgnoresGroundUnderTheCanopy() {
        GroundPlacer placer = new GroundPlacer(stone);
        placer.ground(0, 0, grass);
        IrisObjectPlacement placement = placement().setGroundWhitelist(new KList<>("minecraft:grass_block"));

        assertTrue(place(placer, placement) >= 0);
    }

    @Test
    public void footprintCheckCoversGroundUnderTheCanopy() {
        GroundPlacer placer = new GroundPlacer(stone);
        placer.ground(0, 0, grass);
        IrisObjectPlacement placement = placement().setGroundWhitelist(new KList<>("minecraft:grass_block"));
        placement.setGroundFilterFootprint(true);

        assertEquals(-1, place(placer, placement));
        assertTrue(place(new GroundPlacer(grass), placement) >= 0);
    }

    @Test
    public void explicitAnchorsFilterTheFloorBelowThem() {
        IrisObjectPlacement placement = placement().setGroundWhitelist(new KList<>("minecraft:grass_block"));

        assertTrue(place(new GroundPlacer(grass), placement, SURFACE_Y + 6) >= 0);
        assertEquals(-1, place(new GroundPlacer(stone), placement, SURFACE_Y + 6));
    }

    @Test
    public void overheadPlacementsFilterTheBlockAboveThem() {
        IrisObjectPlacement roof = placement().setGroundWhitelist(new KList<>("minecraft:glowstone"));
        IrisObjectPlacement floor = placement().setGroundWhitelist(new KList<>("minecraft:stone"));
        GroundPlacer placer = new GroundPlacer(stone);

        assertTrue(tree().placeOverhead(0, ROOF_Y - 6, 0, placer, roof, new RNG(1234L), null, data) >= 0);
        assertEquals(-1, tree().placeOverhead(0, ROOF_Y - 6, 0, placer, floor, new RNG(1234L), null, data));
    }

    private int place(GroundPlacer placer, IrisObjectPlacement placement) {
        return tree().place(0, 0, placer, placement, new RNG(1234L), data);
    }

    private int place(GroundPlacer placer, IrisObjectPlacement placement, int anchorY) {
        return tree().place(0, anchorY, 0, placer, placement, new RNG(1234L), data);
    }

    private static IrisObjectPlacement placement() {
        IrisObjectPlacement placement = new IrisObjectPlacement();
        placement.setMode(ObjectPlaceMode.CENTER_HEIGHT);
        placement.setRequireSurfaceSupport(false);
        return placement;
    }

    /** A one-block trunk under a 3 x 3 canopy. */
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

    private static NativeBlockState state(String key, boolean solid) {
        NativeBlockState state = mock(NativeBlockState.class);
        when(state.key()).thenReturn(key);
        when(state.materialKey()).thenReturn(key);
        when(state.isSolid()).thenReturn(solid);
        when(state.isAir()).thenReturn(!solid);
        return state;
    }

    private final class GroundPlacer implements IObjectPlacer {
        private final Map<String, NativeBlockState> ground = new HashMap<>();
        private final NativeBlockState fallback;

        private GroundPlacer(NativeBlockState fallback) {
            this.fallback = fallback;
        }

        private void ground(int x, int z, NativeBlockState state) {
            ground.put(x + ":" + z, state);
        }

        @Override
        public NativeBlockState getTerrain(int x, int y, int z) {
            if (y >= ROOF_Y) {
                return glowstone;
            }
            return y > SURFACE_Y ? air : ground.getOrDefault(x + ":" + z, fallback);
        }

        @Override
        public int getHighest(int x, int z, IrisData data) {
            return SURFACE_Y;
        }

        @Override
        public int getHighest(int x, int z, IrisData data, boolean ignoreFluid) {
            return SURFACE_Y;
        }

        @Override
        public void set(int x, int y, int z, NativeBlockState state) {
        }

        @Override
        public NativeBlockState get(int x, int y, int z) {
            return null;
        }

        @Override
        public boolean isPreventingDecay() {
            return false;
        }

        @Override
        public boolean isCarved(int x, int y, int z) {
            return false;
        }

        @Override
        public boolean isSolid(int x, int y, int z) {
            return false;
        }

        @Override
        public boolean isUnderwater(int x, int z) {
            return false;
        }

        @Override
        public int getFluidHeight() {
            return 0;
        }

        @Override
        public boolean isDebugSmartBore() {
            return false;
        }

        @Override
        public void setTile(int x, int y, int z, TileData tile) {
        }

        @Override
        public <T> void setData(int x, int y, int z, T data) {
        }

        @Override
        public <T> T getData(int x, int y, int z, Class<T> type) {
            return null;
        }

        @Override
        public Engine getEngine() {
            return null;
        }
    }
}
