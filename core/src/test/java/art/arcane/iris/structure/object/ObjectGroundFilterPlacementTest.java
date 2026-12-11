package art.arcane.iris.structure.object;

import art.arcane.iris.generation.stream.ProvisionalAnswerException;
import art.arcane.iris.generation.stream.ProvisionalSampling;
import art.arcane.iris.generation.block.TileData;
import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.generation.noise.NoiseStyle;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.LogLevel;
import art.arcane.iris.testsupport.PlatformBinding;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.RNG;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class ObjectGroundFilterPlacementTest {
    @Rule
    public final PlatformBinding platform = PlatformBinding.mockPlatform();

    private static final int SURFACE_Y = 80;
    private static final int ROOF_Y = 120;
    private static final int SEA_FLOOR_Y = 30;
    private static final int SEA_LEVEL = 41;
    private static final int TALL = 41;
    private static final double SHIFT_MULTIPLIER = 2;
    private static final double WARP_MULTIPLIER = 16;
    private static final double WARP_ZOOM = 0.02;
    // An expression returning 3 maps onto lerp(-1, 1, 3) = 5 for a multiplier of 2.
    private static final int SHIFT = 5;

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private IrisData packData;

    private IrisData data;
    private NativeBlockState grass;
    private NativeBlockState stone;
    private NativeBlockState sand;
    private NativeBlockState glowstone;
    private NativeBlockState water;
    private NativeBlockState lava;
    private NativeBlockState air;

    @After
    public void closePack() {
        if (packData != null) {
            packData.close();
        }
    }

    @Before
    public void createBlocks() {
        data = mock(IrisData.class);
        when(data.standalonePackRuntime()).thenReturn(PackRuntime.standalone(null));
        grass = state("minecraft:grass_block", true);
        stone = state("minecraft:stone", true);
        sand = state("minecraft:sand", true);
        glowstone = state("minecraft:glowstone", true);
        water = fluid("minecraft:water");
        lava = fluid("minecraft:lava");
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

    @Test
    public void onwaterObjectsFilterTheWaterTheyFloatOn() {
        GroundPlacer ocean = ocean(sand, water);

        assertTrue(place(ocean, onwater().setGroundWhitelist(new KList<>("water"))) >= 0);
        assertTrue(place(ocean, onwater().setGroundWhitelist(new KList<>("minecraft:water"))) >= 0);
        assertEquals(-1, place(ocean, onwater().setGroundWhitelist(new KList<>("minecraft:sand"))));
        assertEquals(-1, place(ocean, onwater().setGroundBlacklist(new KList<>("water"))));
    }

    @Test
    public void underwaterObjectsFilterTheSeaFloor() {
        GroundPlacer ocean = ocean(sand, water);

        assertTrue(place(ocean, underwater().setGroundWhitelist(new KList<>("minecraft:sand"))) >= 0);
        assertEquals(-1, place(ocean, underwater().setGroundWhitelist(new KList<>("minecraft:water"))));
    }

    @Test
    public void onwaterAndUnderwaterTogetherFollowTheSeaFloor() {
        GroundPlacer ocean = ocean(sand, water);
        IrisObjectPlacement sandOnly = underwater().setGroundWhitelist(new KList<>("minecraft:sand"));
        sandOnly.setOnwater(true);
        IrisObjectPlacement waterOnly = underwater().setGroundWhitelist(new KList<>("minecraft:water"));
        waterOnly.setOnwater(true);

        assertTrue(place(ocean, sandOnly) >= 0);
        assertEquals(-1, place(ocean, waterOnly));
    }

    @Test
    public void forcedLandPlacementsOverWaterRestOnTheFluidSurface() {
        GroundPlacer ocean = ocean(sand, water);
        IrisObjectPlacement waterOnly = placement().setGroundWhitelist(new KList<>("minecraft:water"));
        waterOnly.setForcePlace(true);
        IrisObjectPlacement sandOnly = placement().setGroundWhitelist(new KList<>("minecraft:sand"));
        sandOnly.setForcePlace(true);

        assertEquals(SEA_LEVEL + 1, place(ocean, waterOnly));
        assertEquals(-1, place(ocean, sandOnly));
    }

    @Test
    public void onwaterObjectsFilterTheRealFluidBlock() {
        GroundPlacer lavaOcean = ocean(stone, lava);

        assertTrue(place(lavaOcean, onwater().setGroundWhitelist(new KList<>("minecraft:lava"))) >= 0);
        assertEquals(-1, place(lavaOcean, onwater().setGroundWhitelist(new KList<>("minecraft:water"))));
    }

    @Test
    public void onwaterFootprintFiltersEachColumnsOwnSurface() {
        GroundPlacer shore = ocean(sand, water);
        shore.land(1, 1, grass);
        IrisObjectPlacement both = onwater().setGroundWhitelist(new KList<>("minecraft:water", "minecraft:grass_block"));
        both.setGroundFilterFootprint(true);
        IrisObjectPlacement waterOnly = onwater().setGroundWhitelist(new KList<>("minecraft:water"));
        waterOnly.setGroundFilterFootprint(true);

        assertTrue(place(shore, both) >= 0);
        assertEquals(-1, place(shore, waterOnly));
    }

    @Test
    public void explicitAnchorsOfOnwaterObjectsStopAtTheFluid() {
        GroundPlacer ocean = ocean(sand, water);
        IrisObjectPlacement floating = onwater().setGroundWhitelist(new KList<>("minecraft:water"));
        IrisObjectPlacement landed = placement().setGroundWhitelist(new KList<>("minecraft:sand"));

        assertTrue(place(ocean, floating, SEA_LEVEL + 2) >= 0);
        assertTrue(place(ocean, landed, SEA_LEVEL + 2) >= 0);
    }

    @Test
    public void tallObjectsAtAnExplicitAnchorReachTheirGround() {
        IrisObjectPlacement placement = placement().setGroundWhitelist(new KList<>("minecraft:grass_block"));
        int center = TALL / 2;

        assertTrue(tall().place(0, SURFACE_Y + 1 + center, 0, new GroundPlacer(grass), placement, new RNG(1234L), data) >= 0);
        assertEquals(-1, tall().place(0, SURFACE_Y + 1 + center, 0, new GroundPlacer(stone), placement, new RNG(1234L), data));
    }

    @Test
    public void tallOverheadObjectsReachTheirCeiling() {
        IrisObjectPlacement placement = placement().setGroundWhitelist(new KList<>("minecraft:glowstone"));
        int center = TALL / 2;

        assertTrue(tall().placeOverhead(0, ROOF_Y - 1 - center, 0, new GroundPlacer(stone), placement,
                new RNG(1234L), null, data) >= 0);
    }

    @Test
    public void warpedFootprintsCheckExactlyTheColumnsBlocksLandOn() {
        assertExactColumns(warped(NoiseStyle.SIMPLEX, WARP_MULTIPLIER));
        assertExactColumns(warped(NoiseStyle.CELLULAR, WARP_MULTIPLIER - 1));
        assertExactColumns(warped(NoiseStyle.PERLIN, -WARP_MULTIPLIER));
    }

    @Test
    public void provisionalReadsInWarpedColumnsThrowBeforeAnythingIsWritten() {
        IrisObjectPlacement placement = warped(NoiseStyle.SIMPLEX, WARP_MULTIPLIER).setBore(true);
        for (NativeBlockState beyond : List.of(grass, stone)) {
            GroundPlacer placer = patch(grass, beyond, 2);
            placer.provisionalBeyond = 2;

            assertThrows(ProvisionalAnswerException.class, () -> place(slab(), placer, placement));
            assertEquals(0, placer.writes);
        }
    }

    @Test
    public void flatWarpChecksOnlyTheUnwarpedFootprint() {
        IrisObjectPlacement placement = placement().setGroundWhitelist(new KList<>("minecraft:grass_block"));
        placement.setGroundFilterFootprint(true);

        assertTrue(place(slab(), patch(grass, stone, 2), placement) >= 0);
    }

    @Test
    public void expressionWarpsBeyondTheirMarginAreCheckedWhereBlocksLand() throws IOException {
        IrisObjectPlacement placement = shifted();
        GroundPlacer open = new GroundPlacer(grass);
        assertTrue(place(slab(), open, placement) >= 0);
        assertEquals(-2 + SHIFT, open.minX);
        assertEquals(2 + SHIFT, open.maxX);

        GroundPlacer placer = patch(grass, stone, 2 + placementMargin(placement));
        assertEquals(-1, place(slab(), placer, placement));
        assertEquals(0, placer.writes);
    }

    @Test
    public void expressionWarpRejectionHappensBeforeBoring() throws IOException {
        IrisObjectPlacement placement = shifted();
        placement.setBore(true);
        GroundPlacer placer = patch(grass, stone, 2 + placementMargin(placement));

        assertEquals(-1, place(slab(), placer, placement));
        assertEquals(0, placer.writes);
    }

    @Test
    public void unmatchableFiltersWarnOnceWhenFirstUsed() {
        when(platform.registries().blockOrNull(eq("minecraft:water"), anyBoolean())).thenReturn(water);
        IrisObjectPlacement placement = underwater().setGroundWhitelist(new KList<>("minecraft:water"));
        placement.setPlace(new KList<>("reef"));
        GroundPlacer ocean = ocean(sand, water);

        assertEquals(-1, place(ocean, placement));
        assertEquals(-1, place(ocean, placement));
        verify(platform.platform(), times(1)).log(eq(LogLevel.WARN), contains(
                "Ground filter never matches: place=reef underwater objects rest on the floor"));
    }

    /**
     * Places over all-grass ground, then grows grass on exactly the unwarped footprint and the columns blocks landed
     * in. That placement must succeed, and removing any one warped column must reject it before a block is written.
     */
    private void assertExactColumns(IrisObjectPlacement placement) {
        GroundPlacer open = new GroundPlacer(grass);
        assertTrue(place(slab(), open, placement) >= 0);
        Set<String> footprint = patch(grass, stone, 2).columns.keySet();
        Set<String> moved = new HashSet<>(open.written);
        moved.removeAll(footprint);
        assertFalse("the warp should carry a block off the unwarped footprint", moved.isEmpty());

        assertTrue(place(slab(), landed(open.written, null), placement) >= 0);
        for (String column : moved) {
            GroundPlacer placer = landed(open.written, column);
            assertEquals(column, -1, place(slab(), placer, placement));
            assertEquals(column, 0, placer.writes);
        }
    }

    /** Grass on the unwarped slab footprint and on every written column except {@code missing}, stone elsewhere. */
    private GroundPlacer landed(Set<String> written, String missing) {
        GroundPlacer placer = patch(grass, stone, 2);
        for (String column : written) {
            if (!column.equals(missing)) {
                placer.columns.put(column, new Column(SURFACE_Y, grass, -1, null));
            }
        }
        return placer;
    }

    /** Shifts every block {@link #SHIFT} columns along x and z, past the reach its multiplier implies. */
    private IrisObjectPlacement shifted() throws IOException {
        File pack = folder.newFolder("pack");
        File expressions = new File(pack, "expressions");
        Files.createDirectories(expressions.toPath());
        Files.writeString(new File(expressions, "shift.json").toPath(), "{\"expression\": \"3\"}", StandardCharsets.UTF_8);
        packData = IrisData.openDatapackCompiler(pack);
        when(data.standalonePackRuntime()).thenReturn(PackRuntime.standalone(packData));
        IrisObjectPlacement placement = placement().setGroundWhitelist(new KList<>("minecraft:grass_block"));
        placement.setGroundFilterFootprint(true);
        placement.setWarp(new IrisGeneratorStyle().setExpression("shift").setMultiplier(SHIFT_MULTIPLIER));
        return placement;
    }

    private static int placementMargin(IrisObjectPlacement placement) {
        return (int) Math.ceil(Math.abs(placement.getWarp().getMultiplier()) / 2D);
    }

    @Test
    public void placersWithoutTerrainAcceptAndWarnOncePerClass() {
        IrisObjectPlacement placement = placement().setGroundWhitelist(new KList<>("minecraft:grass_block"));

        assertTrue(place(new BlindPlacer(grass), placement, SURFACE_Y + 6) >= 0);
        assertTrue(place(new BlindPlacer(grass), placement, SURFACE_Y + 6) >= 0);
        verify(platform.platform(), times(1)).log(eq(LogLevel.WARN), contains("Ground filter skipped: BlindPlacer"));
    }

    private int place(GroundPlacer placer, IrisObjectPlacement placement) {
        return tree().place(0, 0, placer, placement, new RNG(1234L), data);
    }

    private int place(IrisObject object, GroundPlacer placer, IrisObjectPlacement placement) {
        return object.place(0, 0, placer, placement, new RNG(1234L), data);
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

    private static IrisObjectPlacement onwater() {
        IrisObjectPlacement placement = placement();
        placement.setOnwater(true);
        return placement;
    }

    private static IrisObjectPlacement underwater() {
        IrisObjectPlacement placement = placement();
        placement.setUnderwater(true);
        return placement;
    }

    private static IrisObjectPlacement warped(NoiseStyle style, double multiplier) {
        IrisObjectPlacement placement = placement().setGroundWhitelist(new KList<>("minecraft:grass_block"));
        placement.setGroundFilterFootprint(true);
        placement.setWarp(new IrisGeneratorStyle(style).setZoom(WARP_ZOOM).setMultiplier(multiplier));
        return placement;
    }

    /** Grass in every column within {@code radius} of the origin, stone beyond it. */
    private GroundPlacer patch(NativeBlockState inside, NativeBlockState outside, int radius) {
        GroundPlacer placer = new GroundPlacer(outside);
        for (int x = -radius; x <= radius; x++) {
            for (int z = -radius; z <= radius; z++) {
                placer.ground(x, z, inside);
            }
        }
        return placer;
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

    /** A flat 5 x 5 slab. */
    private IrisObject slab() {
        IrisObject object = new IrisObject(5, 1, 5);
        for (int x = 0; x < 5; x++) {
            for (int z = 0; z < 5; z++) {
                object.setUnsigned(x, 0, z, stone);
            }
        }
        return object;
    }

    /** A single column {@link #TALL} blocks high. */
    private IrisObject tall() {
        IrisObject object = new IrisObject(1, TALL, 1);
        for (int y = 0; y < TALL; y++) {
            object.setUnsigned(0, y, 0, stone);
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

    private static NativeBlockState fluid(String key) {
        NativeBlockState state = mock(NativeBlockState.class);
        when(state.key()).thenReturn(key);
        when(state.materialKey()).thenReturn(key);
        when(state.isFluid()).thenReturn(true);
        return state;
    }

    private record Column(int floorY, NativeBlockState floor, int fluidY, NativeBlockState fluid) {
    }

    private GroundPlacer ocean(NativeBlockState floor, NativeBlockState fluid) {
        return new GroundPlacer(new Column(SEA_FLOOR_Y, floor, SEA_LEVEL, fluid));
    }

    private class GroundPlacer implements IObjectPlacer {
        private final Map<String, Column> columns = new HashMap<>();
        private final Column fallback;
        private int writes;
        private int minX = Integer.MAX_VALUE;
        private int maxX = Integer.MIN_VALUE;
        private final Set<String> written = new HashSet<>();
        /** Columns farther than this from the origin answer provisionally; negative means none do. */
        private int provisionalBeyond = -1;

        private GroundPlacer(NativeBlockState fallback) {
            this(new Column(SURFACE_Y, fallback, -1, null));
        }

        private GroundPlacer(Column fallback) {
            this.fallback = fallback;
        }

        private void ground(int x, int z, NativeBlockState state) {
            columns.put(x + ":" + z, new Column(fallback.floorY(), state, fallback.fluidY(), fallback.fluid()));
        }

        private void land(int x, int z, NativeBlockState state) {
            columns.put(x + ":" + z, new Column(SEA_LEVEL, state, -1, null));
        }

        private Column column(int x, int z) {
            if (provisionalBeyond >= 0 && Math.max(Math.abs(x), Math.abs(z)) > provisionalBeyond) {
                ProvisionalSampling.mark();
            }
            return columns.getOrDefault(x + ":" + z, fallback);
        }

        @Override
        public NativeBlockState getTerrain(int x, int y, int z) {
            if (y >= ROOF_Y) {
                return glowstone;
            }
            Column column = column(x, z);
            if (y <= column.floorY()) {
                return column.floor();
            }
            return column.fluid() != null && y <= column.fluidY() ? column.fluid() : air;
        }

        @Override
        public int getHighest(int x, int z, IrisData data) {
            return getHighest(x, z, data, false);
        }

        @Override
        public int getHighest(int x, int z, IrisData data, boolean ignoreFluid) {
            Column column = column(x, z);
            return column.fluid() == null || ignoreFluid ? column.floorY() : Math.max(column.floorY(), column.fluidY());
        }

        @Override
        public void set(int x, int y, int z, NativeBlockState state) {
            writes++;
            minX = Math.min(minX, x);
            maxX = Math.max(maxX, x);
            written.add(x + ":" + z);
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
            Column column = column(x, z);
            return column.fluid() != null && column.fluidY() > column.floorY();
        }

        @Override
        public int getFluidHeight() {
            return SEA_LEVEL;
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

    private final class BlindPlacer extends GroundPlacer {
        private BlindPlacer(NativeBlockState fallback) {
            super(fallback);
        }

        @Override
        public NativeBlockState getTerrain(int x, int y, int z) {
            return null;
        }
    }
}
