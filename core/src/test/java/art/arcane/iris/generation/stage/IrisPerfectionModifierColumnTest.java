package art.arcane.iris.generation.stage;

import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.chunk.SectionBuffer;
import art.arcane.iris.generation.chunk.ColumnExtentListeningHunk;
import art.arcane.iris.generation.concurrent.BurstExecutor;
import art.arcane.iris.generation.concurrent.MultiBurst;
import art.arcane.iris.generation.decoration.IrisProceduralBlocks;
import art.arcane.iris.generation.decoration.IrisSpeleothems;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.EngineMetrics;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.testsupport.PlatformBinding;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.volmlib.util.hunk.storage.ArrayHunk;
import org.bukkit.block.data.BlockData;
import org.junit.Rule;
import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ExecutorService;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

public class IrisPerfectionModifierColumnTest {
    @Rule
    public final PlatformBinding platform = PlatformBinding.mockPlatform();

    @Test
    public void randomColumnsMatchOriginalGlobalPasses() {
        Fixture fixture = new Fixture();
        Random random = new Random(82714L);
        NativeBlockState[] palette = {null, fixture.air, fixture.water, fixture.stone,
                fixture.decorant, fixture.half, fixture.spike(true, false), fixture.spike(false, true)};
        for (int trial = 0; trial < 8; trial++) {
            Hunk<NativeBlockState> source = Hunk.newArrayHunk(16, 32, 16);
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    for (int y = 0; y < 32; y++) {
                        source.setRaw(x, y, z, y == 0 ? fixture.stone : palette[random.nextInt(palette.length)]);
                    }
                }
            }
            assertParity(fixture, source);
        }
    }

    @Test
    public void columnExtentTopSearchMatchesFullHeightSearch() {
        Fixture fixture = new Fixture();
        Random random = new Random(55031L);
        NativeBlockState[] palette = {null, fixture.air, fixture.water, fixture.stone,
                fixture.decorant, fixture.half, fixture.spike(true, false), fixture.spike(false, true)};
        for (int trial = 0; trial < 8; trial++) {
            SectionBuffer bounded = new SectionBuffer(64);
            SectionBuffer full = new SectionBuffer(64);
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    int top = random.nextInt(64);
                    for (int y = 0; y <= top; y++) {
                        NativeBlockState state = y == 0 ? fixture.stone : palette[random.nextInt(palette.length)];
                        bounded.setRaw(x, y, z, state);
                        full.setRaw(x, y, z, state);
                    }
                }
            }
            fixture.modifier.onModify(0, 0, new ColumnExtentListeningHunk<>(bounded, (x, y, z, state) -> {
            }), false, null);
            fixture.modifier.onModify(0, 0, full.listen((x, y, z, state) -> {
            }), false, null);
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    for (int y = 0; y < 64; y++) {
                        assertSame("voxel " + x + "," + y + "," + z, full.getStoredRaw(x, y, z), bounded.getStoredRaw(x, y, z));
                    }
                }
            }
        }
    }

    @Test
    public void unrelatedTallColumnsAreScannedOnceDuringRepeatedCleanup() {
        Fixture fixture = new Fixture();
        CountingHunk output = new CountingHunk(768);
        for (int y = 0; y < 768; y++) {
            output.setRaw(1, y, 0, fixture.stone);
        }
        for (int y = 1; y <= 24; y++) {
            output.setRaw(0, y, 0, fixture.decorant);
        }
        fixture.modifier.onModify(0, 0, output, false, null);
        assertTrue("clean column must not be scanned for each removed decorant", output.cleanColumnReads < 780);
        for (int y = 1; y <= 24; y++) {
            assertTrue(output.getRaw(0, y, 0).isAir());
        }
    }

    @Test
    public void pairedHalvesMergedSpikesAndWaterloggedSupportsMatchOriginal() {
        Fixture fixture = new Fixture();
        Hunk<NativeBlockState> source = Hunk.newArrayHunk(16, 16, 16);
        for (int x = 0; x < 16; x++) {
            source.setRaw(x, 1, 0, x % 2 == 0 ? fixture.stone : fixture.water);
            source.setRaw(x, 8, 0, x % 3 == 0 ? fixture.stone : fixture.decorant);
            for (int y = 2; y <= 4; y++) {
                source.setRaw(x, y, 0, fixture.spike(true, x % 2 == 0));
            }
            for (int y = 5; y <= 7; y++) {
                source.setRaw(x, y, 0, fixture.spike(false, x % 2 != 0));
            }
            source.setRaw(x, 10, 0, fixture.half);
            source.setRaw(x, 11, 0, fixture.decorant);
        }
        assertParity(fixture, source);
    }

    @Test
    public void buttonsOnAWallStayOverAirWhileThoseOnAFloorFallWithIt() {
        Fixture fixture = new Fixture();
        NativeBlockState onWall = fixture.state("minecraft:spruce_button[face=wall,facing=north,powered=false]");
        NativeBlockState onFloor = fixture.state("minecraft:spruce_button[face=floor,facing=north,powered=false]");
        Hunk<NativeBlockState> output = Hunk.newArrayHunk(16, 16, 16);
        output.iterateSync((x, y, z, state) -> output.setRaw(x, y, z, y == 0 ? fixture.stone : fixture.air));
        output.setRaw(3, 4, 4, onWall);
        output.setRaw(5, 4, 4, onWall);
        output.setRaw(5, 9, 4, fixture.stone);
        output.setRaw(7, 4, 4, onFloor);
        fixture.modifier.onModify(0, 0, output, false, null);
        assertSame(onWall, output.getRaw(3, 4, 4));
        assertSame(onWall, output.getRaw(5, 4, 4));
        assertSame(fixture.air, output.getRaw(7, 4, 4));
    }

    @Test
    public void aTorchOnStairsOverAirStaysWhileATallPlantWithoutGroundGoesWhole() {
        Fixture fixture = new Fixture();
        NativeBlockState torch = fixture.state("minecraft:soul_torch");
        NativeBlockState stairs = fixture.state("minecraft:quartz_stairs[facing=north,half=top]");
        Hunk<NativeBlockState> output = Hunk.newArrayHunk(16, 16, 16);
        output.iterateSync((x, y, z, state) -> output.setRaw(x, y, z, y == 0 ? fixture.stone : fixture.air));
        output.setRaw(3, 5, 4, stairs);
        output.setRaw(3, 6, 4, torch);
        output.setRaw(7, 5, 4, fixture.half);
        output.setRaw(7, 6, 4, fixture.decorant);
        fixture.modifier.onModify(0, 0, output, false, null);
        assertSame(stairs, output.getRaw(3, 5, 4));
        assertSame(torch, output.getRaw(3, 6, 4));
        assertSame(fixture.air, output.getRaw(7, 5, 4));
        assertSame(fixture.air, output.getRaw(7, 6, 4));
    }

    @Test
    public void vinesLichenAndVeinsStayOnTheWallThatHoldsThem() {
        Fixture fixture = new Fixture();
        NativeBlockState vine = fixture.state("minecraft:vine[east=false,north=true,south=false,up=false,west=false]");
        NativeBlockState lichen = fixture.state("minecraft:glow_lichen[down=false,east=true,north=false,south=false,up=false,waterlogged=false,west=false]");
        NativeBlockState vein = fixture.state("minecraft:sculk_vein[down=false,east=false,north=false,south=true,up=false,waterlogged=false,west=false]");
        Hunk<NativeBlockState> output = openGround(fixture);
        output.setRaw(3, 6, 3, fixture.stone);
        output.setRaw(3, 6, 4, vine);
        output.setRaw(3, 5, 4, vine);
        output.setRaw(8, 6, 4, lichen);
        output.setRaw(9, 6, 4, fixture.stone);
        output.setRaw(12, 1, 4, vein);
        output.setRaw(12, 1, 5, fixture.stone);
        fixture.modifier.onModify(0, 0, output, false, null);
        assertSame(vine, output.getRaw(3, 6, 4));
        assertSame("hangs from the vine over it", vine, output.getRaw(3, 5, 4));
        assertSame(lichen, output.getRaw(8, 6, 4));
        assertSame("stands on the ground as well", vein, output.getRaw(12, 1, 4));
    }

    @Test
    public void aVineOnAWallInTheNextChunkStays() {
        Fixture fixture = new Fixture();
        NativeBlockState west = fixture.state("minecraft:vine[east=false,north=false,south=false,up=false,west=true]");
        NativeBlockState south = fixture.state("minecraft:vine[east=false,north=false,south=true,up=false,west=false]");
        Hunk<NativeBlockState> output = openGround(fixture);
        output.setRaw(0, 6, 4, west);
        output.setRaw(7, 6, 15, south);
        fixture.modifier.onModify(0, 0, output, false, null);
        assertSame(west, output.getRaw(0, 6, 4));
        assertSame(south, output.getRaw(7, 6, 15));
    }

    @Test
    public void aVineWithNothingAtItsSideFallsWithTheStrandBelowIt() {
        Fixture fixture = new Fixture();
        NativeBlockState vine = fixture.state("minecraft:vine[east=false,north=true,south=false,up=false,west=false]");
        Hunk<NativeBlockState> output = openGround(fixture);
        output.setRaw(3, 7, 4, vine);
        output.setRaw(3, 6, 4, vine);
        output.setRaw(6, 6, 3, fixture.water);
        output.setRaw(6, 6, 4, vine);
        output.setRaw(9, 6, 3, fixture.decorant);
        output.setRaw(9, 6, 4, vine);
        output.setRaw(12, 6, 3, fixture.spike(false, false));
        output.setRaw(12, 6, 4, vine);
        fixture.modifier.onModify(0, 0, output, false, null);
        assertSame(fixture.air, output.getRaw(3, 7, 4));
        assertSame(fixture.air, output.getRaw(3, 6, 4));
        assertSame(fixture.air, output.getRaw(6, 6, 4));
        assertSame(fixture.air, output.getRaw(9, 6, 4));
        assertSame(fixture.air, output.getRaw(12, 6, 4));
    }

    private static Hunk<NativeBlockState> openGround(Fixture fixture) {
        Hunk<NativeBlockState> output = Hunk.newArrayHunk(16, 16, 16);
        output.iterateSync((x, y, z, state) -> output.setRaw(x, y, z, y == 0 ? fixture.stone : fixture.air));
        return output;
    }

    private void assertParity(Fixture fixture, Hunk<NativeBlockState> source) {
        Hunk<NativeBlockState> expected = Hunk.newArrayHunk(16, source.getHeight(), 16);
        Hunk<NativeBlockState> actual = Hunk.newArrayHunk(16, source.getHeight(), 16);
        source.iterateSync((x, y, z, state) -> {
            expected.setRaw(x, y, z, state);
            actual.setRaw(x, y, z, state);
        });
        original(expected, fixture.air, fixture.water);
        fixture.modifier.onModify(0, 0, actual, false, null);
        expected.iterateSync((x, y, z, state) -> assertEquals("voxel " + x + "," + y + "," + z,
                state == null ? null : state.key(), actual.getRaw(x, y, z) == null ? null : actual.getRaw(x, y, z).key()));
    }

    private static void original(Hunk<NativeBlockState> output, NativeBlockState air, NativeBlockState water) {
        boolean changed;
        do {
            changed = false;
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    List<Integer> surfaces = new ArrayList<>();
                    int top = 0;
                    for (int y = output.getHeight() - 1; y >= 0; y--) {
                        NativeBlockState block = output.get(x, y, z);
                        if (block != null && !B.isAir(block) && !B.isFluid(block)) {
                            top = y;
                            break;
                        }
                    }
                    boolean inside = true;
                    surfaces.add(top);
                    for (int y = top; y >= 0; y--) {
                        NativeBlockState block = output.get(x, y, z);
                        if (IrisSpeleothems.isSpike(block)) {
                            block = IrisPerfectionModifier.normalizeSpike(block, output, x, z, y, air, water);
                        }
                        boolean now = block != null && !(B.isAir(block) || B.isFluid(block));
                        if (now != inside) {
                            inside = now;
                            if (inside) {
                                surfaces.add(y);
                            }
                        }
                    }
                    for (int y : surfaces) {
                        NativeBlockState tip = output.get(x, y, z);
                        if (tip == null) {
                            continue;
                        }
                        boolean remove = false;
                        boolean removeBelow = false;
                        if (B.isDecorant(tip)) {
                            NativeBlockState below = output.get(x, y - 1, z);
                            if (below == null || !B.canPlaceOnto(tip, below)) {
                                remove = true;
                            } else if ("lower".equals(IrisProceduralBlocks.propertyValue(below, "half"))) {
                                NativeBlockState support = output.get(x, y - 2, z);
                                if (support == null || !B.canPlaceOnto(below, support)) {
                                    remove = true;
                                    removeBelow = true;
                                }
                            }
                            if (remove) {
                                changed = true;
                                output.set(x, y, z, air);
                                if (removeBelow) {
                                    output.set(x, y - 1, z, air);
                                }
                            }
                        }
                    }
                }
            }
        } while (changed);
    }

    private final class Fixture {
        private final Map<String, NativeBlockState> states = new HashMap<>();
        private final NativeBlockState air = state("minecraft:air");
        private final NativeBlockState water = state("minecraft:water");
        private final NativeBlockState stone = state("minecraft:stone");
        private final NativeBlockState decorant = state("minecraft:poppy");
        private final NativeBlockState half = state("minecraft:tall_grass[half=lower]");
        private final IrisPerfectionModifier modifier;

        private Fixture() {
            when(platform.registries().block("AIR")).thenReturn(air);
            when(platform.registries().block("WATER")).thenReturn(water);
            Engine engine = mock(Engine.class);
            when(engine.getDimension()).thenReturn(new IrisDimension());
            when(engine.getMetrics()).thenReturn(mock(EngineMetrics.class, RETURNS_DEEP_STUBS));
            MultiBurst pool = mock(MultiBurst.class);
            when(engine.burst()).thenReturn(pool);
            when(pool.burst(false)).thenAnswer(call -> {
                BurstExecutor burst = new BurstExecutor(mock(ExecutorService.class), 16);
                burst.setMulticore(false);
                return burst;
            });
            modifier = new IrisPerfectionModifier(engine);
        }

        private NativeBlockState spike(boolean upward, boolean waterlogged) {
            return state("minecraft:pointed_dripstone[thickness=tip,vertical_direction="
                    + (upward ? "up" : "down") + ",waterlogged=" + waterlogged + "]");
        }

        private NativeBlockState state(String key) {
            NativeBlockState existing = states.get(key);
            if (existing != null) {
                return existing;
            }
            NativeBlockState block = new TestBlockState(this, key);
            states.put(key, block);
            return block;
        }
    }

    private static final class TestBlockState implements NativeBlockState {
        private final Fixture fixture;
        private final String key;
        private final BlockData handle;

        private TestBlockState(Fixture fixture, String key) {
            this.fixture = fixture;
            this.key = key;
            handle = mock(BlockData.class, withSettings().stubOnly());
            when(handle.isFaceSturdy(any(), any())).thenReturn(key.equals("minecraft:stone"));
        }

        @Override
        public String key() {
            return key;
        }

        @Override
        public String namespace() {
            return null;
        }

        @Override
        public boolean isAir() {
            return key.equals("minecraft:air");
        }

        @Override
        public boolean isFluid() {
            return key.equals("minecraft:water");
        }

        @Override
        public boolean isWater() {
            return key.equals("minecraft:water");
        }

        @Override
        public boolean isWaterLogged() {
            return key.contains("waterlogged=true");
        }

        @Override
        public boolean isDecorant() {
            return key.equals("minecraft:poppy") || key.startsWith("minecraft:tall_grass") || key.contains("_button[")
                    || key.equals("minecraft:soul_torch") || isVineBlock();
        }

        @Override
        public boolean canPlaceOnto(NativeBlockState onto) {
            return "minecraft:tall_grass[half=lower]".equals(onto.key()) || onto.key().contains("_stairs[");
        }

        @Override
        public Object nativeHandle() {
            return handle;
        }

        @Override
        public NativeBlockState withProperty(String property, String value) {
            return fixture.state(key.replaceAll(property + "=[^,\\]]+", property + "=" + value));
        }

        @Override
        public boolean isSolid() {
            return false;
        }

        @Override
        public boolean isOccluding() {
            return false;
        }

        @Override
        public boolean isCustom() {
            return false;
        }

        @Override
        public boolean isLit() {
            return false;
        }

        @Override
        public boolean isUpdatable() {
            return false;
        }

        @Override
        public boolean isFoliage() {
            return false;
        }

        @Override
        public boolean isTreeBlock() {
            return false;
        }

        @Override
        public boolean isLog() {
            return false;
        }

        @Override
        public boolean isLeaves() {
            return false;
        }

        @Override
        public boolean isFoliagePlantable() {
            return false;
        }

        @Override
        public boolean isStorage() {
            return false;
        }

        @Override
        public boolean isStorageChest() {
            return false;
        }

        @Override
        public boolean isOre() {
            return false;
        }

        @Override
        public boolean isDeepSlate() {
            return false;
        }

        @Override
        public boolean isVineBlock() {
            return key.startsWith("minecraft:vine[") || key.startsWith("minecraft:glow_lichen[") || key.startsWith("minecraft:sculk_vein[");
        }

        @Override
        public boolean hasTileEntity() {
            return false;
        }

        @Override
        public boolean matches(NativeBlockState state) {
            return false;
        }
    }

    private static final class CountingHunk extends ArrayHunk<NativeBlockState> {
        private int cleanColumnReads;

        private CountingHunk(int height) {
            super(16, height, 16);
        }

        @Override
        public NativeBlockState getRaw(int x, int y, int z) {
            if (x == 1 && z == 0) {
                cleanColumnReads++;
            }
            return super.getRaw(x, y, z);
        }
    }
}
