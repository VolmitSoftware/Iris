package art.arcane.iris.generation.decoration;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.block.IrisBlockData;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.SeedManager;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.testsupport.MockPackData;
import art.arcane.iris.testsupport.PlantBlockState;
import art.arcane.iris.testsupport.PlantPlatform;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.hunk.Hunk;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;

public class IrisWallDecoratorTest {
    private static final PlantBlockState STONE = PlantBlockState.of("minecraft:stone");
    private static final PlantBlockState MOSS = PlantBlockState.of("minecraft:moss_block");
    private static final PlantBlockState SLAB = PlantBlockState.of("minecraft:stone_slab[type=bottom]");
    private static final PlantBlockState AIR = PlantBlockState.of("minecraft:air");
    private static final PlantBlockState WATER = PlantBlockState.of("minecraft:water");
    private static final String LADDER = "minecraft:ladder[facing=north,waterlogged=false]";
    private static final String VINE = "minecraft:vine[east=false,north=false,south=false,up=false,west=false]";
    private static final String FAN = "minecraft:fire_coral_wall_fan[facing=north,waterlogged=true]";
    private static final Set<String> KNOWN = Set.of("minecraft:stone", "minecraft:moss_block", "minecraft:ladder", "minecraft:vine",
            "minecraft:packed_ice", "minecraft:blue_ice", "minecraft:fire_coral_wall_fan", "minecraft:pointed_dripstone");
    private static final Set<String> STURDY = Set.of("minecraft:stone", "minecraft:moss_block", "minecraft:packed_ice", "minecraft:blue_ice");
    private static final int HEIGHT = 34;

    private PlantPlatform platform;

    @Before
    public void bindBlocks() {
        platform = PlantPlatform.bind(KNOWN);
        DecoratorPlatformHooks.bind(null, (NativeBlockState surface, boolean upward) -> STURDY.contains(surface.materialKey()));
    }

    @After
    public void restoreBlocks() {
        platform.close();
    }

    @Test
    public void everySideOfARoomFacesInward() {
        Room room = new Room(4, 6, 4, 6, 1, 6);
        room.decorate(wall(LADDER));
        for (int y = 1; y <= 6; y++) {
            assertEquals("minecraft:ladder[facing=south,waterlogged=false]", room.key(5, y, 4));
            assertEquals("minecraft:ladder[facing=north,waterlogged=false]", room.key(5, y, 6));
            assertEquals("minecraft:ladder[facing=east,waterlogged=false]", room.key(4, y, 5));
            assertEquals("minecraft:ladder[facing=west,waterlogged=false]", room.key(6, y, 5));
            assertEquals("minecraft:air", room.key(5, y, 5));
        }
    }

    @Test
    public void aCornerCarriesAVineOnBothItsWalls() {
        Room room = new Room(4, 6, 4, 6, 1, 6);
        room.decorate(wall(VINE));
        assertEquals("minecraft:vine[east=false,north=true,south=false,up=false,west=true]", room.key(4, 3, 4));
        assertEquals("minecraft:vine[east=true,north=false,south=false,up=false,west=false]", room.key(6, 3, 5));
    }

    @Test
    public void chanceCountsPerBlockOfWall() {
        Room room = new Room(1, 14, 1, 14, 1, 32);
        room.decorate(wall(LADDER).setChance(0.25D));
        int placed = 0;
        int columnsWithBoth = 0;
        for (int x = 2; x <= 13; x++) {
            int column = 0;
            for (int y = 1; y <= 32; y++) {
                column += room.key(x, y, 1).startsWith("minecraft:ladder") ? 1 : 0;
            }
            placed += column;
            columnsWithBoth += column > 0 && column < 32 ? 1 : 0;
        }
        assertEquals(0.25D, placed / (12D * 32D), 0.08D);
        assertEquals("height must matter to the chance", 12, columnsWithBoth);
    }

    @Test
    public void theBandAndTheHeadroomLimitWhereItGrows() {
        Room room = new Room(4, 6, 4, 6, 1, 12);
        room.decorate(wall(LADDER).setWallBand(new IrisWallBand().setTo(1D / 3D).setFloorGap(1)));
        assertEquals("2,3,4", room.heights(5, 4, "minecraft:ladder"));

        Room low = new Room(4, 6, 4, 6, 1, 12);
        low.decorate(wall(LADDER).setHeadroom(new IrisHeadroom().setMin(13)));
        assertEquals("", low.heights(5, 4, "minecraft:ladder"));
        low.decorate(wall(LADDER).setHeadroom(new IrisHeadroom().setMin(12).setMax(12)));
        assertEquals("1,2,3,4,5,6,7,8,9,10,11,12", low.heights(5, 4, "minecraft:ladder"));
    }

    @Test
    public void aRunHangsDownAndEndsWithItsTopPalette() {
        Room room = new Room(4, 6, 4, 6, 1, 8);
        room.decorateAt(wall("minecraft:packed_ice").setStackMin(3).setStackMax(3)
                .setTopPalette(palette("minecraft:blue_ice")), 5, 7, 4);
        assertEquals("6,7", room.heights(5, 4, "minecraft:packed_ice"));
        assertEquals("5", room.heights(5, 4, "minecraft:blue_ice"));
    }

    @Test
    public void aRunStopsWhereItsWallEndsAndStillGetsItsEnd() {
        Room room = new Room(4, 6, 4, 6, 1, 8);
        room.set(5, 4, 3, AIR);
        room.decorateAt(wall("minecraft:packed_ice").setStackMin(6).setStackMax(6)
                .setTopPalette(palette("minecraft:blue_ice")), 5, 7, 4);
        assertEquals("6,7", room.heights(5, 4, "minecraft:packed_ice"));
        assertEquals("5", room.heights(5, 4, "minecraft:blue_ice"));
    }

    @Test
    public void aScaledRunTakesItsShareOfTheCaveHeight() {
        Room room = new Room(4, 6, 4, 6, 1, 10);
        room.decorateAt(wall("minecraft:packed_ice").setScaleStack(true).setStackMin(50).setStackMax(50), 5, 10, 4);
        assertEquals("6,7,8,9,10", room.heights(5, 4, "minecraft:packed_ice"));
    }

    @Test
    public void onlyASturdyWallCarriesABlock() {
        Room room = new Room(4, 6, 4, 6, 1, 6);
        room.set(5, 3, 3, SLAB);
        room.decorate(wall(LADDER));
        assertEquals("1,2,4,5,6", room.heights(5, 4, "minecraft:ladder"));
    }

    @Test
    public void theListsReadTheWallBlock() {
        Room room = new Room(4, 6, 4, 6, 1, 6);
        room.set(5, 3, 3, MOSS);
        room.decorate(wall(LADDER).setWhitelist(palette("minecraft:moss_block")));
        assertEquals("3", room.heights(5, 4, "minecraft:ladder"));

        Room other = new Room(4, 6, 4, 6, 1, 6);
        other.set(5, 3, 3, MOSS);
        other.decorate(wall(LADDER).setBlacklist(palette("minecraft:moss_block")));
        assertEquals("1,2,4,5,6", other.heights(5, 4, "minecraft:ladder"));
    }

    @Test
    public void waterTakesOnlyWaterBlocksAndAirOnlyDryOnes() {
        Room room = new Room(4, 6, 4, 6, 1, 6);
        for (int y = 1; y <= 3; y++) {
            room.set(5, y, 4, WATER);
        }
        room.decorate(wall(LADDER));
        assertEquals("4,5,6", room.heights(5, 4, "minecraft:ladder"));

        Room reef = new Room(4, 6, 4, 6, 1, 6);
        for (int y = 1; y <= 3; y++) {
            reef.set(5, y, 4, WATER);
        }
        reef.decorate(wall(FAN));
        assertEquals("1,2,3", reef.heights(5, 4, "minecraft:fire_coral_wall_fan"));
        assertEquals("minecraft:fire_coral_wall_fan[facing=south,waterlogged=true]", reef.key(5, 2, 4));
    }

    @Test
    public void uprightBlocksAndTakenCellsAreLeftAlone() {
        Room room = new Room(4, 6, 4, 6, 1, 6);
        room.decorate(wall("minecraft:pointed_dripstone[thickness=tip,vertical_direction=up,waterlogged=false]"));
        assertEquals("", room.heights(5, 4, "minecraft:pointed_dripstone"));

        room.set(5, 2, 4, PlantBlockState.of("minecraft:short_grass"));
        room.decorate(wall(LADDER));
        assertEquals("minecraft:short_grass", room.key(5, 2, 4));
        assertEquals("1,3,4,5,6", room.heights(5, 4, "minecraft:ladder"));
    }

    @Test
    public void severalDecoratorsShareTheWall() {
        Room room = new Room(1, 14, 1, 14, 1, 32);
        room.decorate(wall(LADDER), wall("minecraft:packed_ice"));
        int ladders = 0;
        int ice = 0;
        for (int x = 2; x <= 13; x++) {
            for (int y = 1; y <= 32; y++) {
                ladders += room.key(x, y, 1).startsWith("minecraft:ladder") ? 1 : 0;
                ice += room.key(x, y, 1).equals("minecraft:packed_ice") ? 1 : 0;
            }
        }
        assertEquals(12 * 32, ladders + ice);
        assertEquals(0.5D, ladders / (12D * 32D), 0.1D);
    }

    @Test
    public void theSameWallComesOutTheSameWhereverTheChunkStarts() {
        IrisDecorator[] decorators = {wall(LADDER).setChance(0.4D), wall("minecraft:packed_ice").setChance(0.2D).setStackMin(2).setStackMax(5)};
        Room first = new Room(4, 9, 4, 9, 1, 20);
        first.decorate(decorators);
        Room moved = new Room(1, 6, 1, 6, 1, 20);
        moved.originX = 3;
        moved.originZ = 3;
        moved.decorate(decorators);
        Room elsewhere = new Room(4, 9, 4, 9, 1, 20);
        elsewhere.originX = 100;
        elsewhere.decorate(decorators);
        StringBuilder expected = new StringBuilder();
        StringBuilder actual = new StringBuilder();
        StringBuilder other = new StringBuilder();
        for (int x = 0; x < 6; x++) {
            for (int z = 0; z < 6; z++) {
                for (int y = 1; y <= 20; y++) {
                    expected.append(first.key(4 + x, y, 4 + z)).append('\n');
                    actual.append(moved.key(1 + x, y, 1 + z)).append('\n');
                    other.append(elsewhere.key(4 + x, y, 4 + z)).append('\n');
                }
            }
        }
        assertEquals(expected.toString(), actual.toString());
        assertNotEquals(expected.toString(), other.toString());
        assertTrue(expected.toString().contains("minecraft:packed_ice"));
    }

    private static IrisDecorator wall(String block) {
        return new IrisDecorator().setPartOf(IrisDecorationPart.WALL).setChance(1D).setPalette(palette(block));
    }

    private static KList<IrisBlockData> palette(String block) {
        return new KList<IrisBlockData>().qadd(new IrisBlockData(block));
    }

    /** A box of air inside stone, whose walls are read from the state before decorating. */
    private static final class Room implements IrisWallDecorator.Walls {
        private final Hunk<NativeBlockState> before = Hunk.newArrayHunk(16, HEIGHT, 16);
        private final Hunk<NativeBlockState> output = Hunk.newArrayHunk(16, HEIGHT, 16);
        private final IrisWallDecorator decorator;
        private final int minX;
        private final int maxX;
        private final int minZ;
        private final int maxZ;
        private final int floor;
        private final int ceiling;
        private int originX;
        private int originZ;

        private Room(int minX, int maxX, int minZ, int maxZ, int floor, int ceiling) {
            this.minX = minX;
            this.maxX = maxX;
            this.minZ = minZ;
            this.maxZ = maxZ;
            this.floor = floor;
            this.ceiling = ceiling;
            Engine engine = mock(Engine.class);
            IrisData data = MockPackData.create();
            doReturn(data).when(engine).getData();
            doReturn(new SeedManager(1337L)).when(engine).getSeedManager();
            decorator = new IrisWallDecorator(engine);
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    for (int y = 0; y < HEIGHT; y++) {
                        boolean open = x >= minX && x <= maxX && z >= minZ && z <= maxZ && y >= floor && y <= ceiling;
                        set(x, y, z, open ? AIR : STONE);
                    }
                }
            }
        }

        private void set(int x, int y, int z, NativeBlockState state) {
            before.setRaw(x, y, z, state);
            output.setRaw(x, y, z, state);
        }

        private void decorate(IrisDecorator... decorators) {
            for (int x = minX; x <= maxX; x++) {
                for (int z = minZ; z <= maxZ; z++) {
                    for (int y = ceiling; y >= floor; y--) {
                        decorateAt(biome(decorators), x, y, z);
                    }
                }
            }
        }

        private void decorateAt(IrisDecorator only, int x, int y, int z) {
            decorateAt(biome(only), x, y, z);
        }

        private void decorateAt(IrisBiome biome, int x, int y, int z) {
            if (sides(x, y, z) != 0) {
                decorator.decorate(output, this, biome, x, y, z, originX + x, originZ + z, floor, ceiling);
            }
        }

        private static IrisBiome biome(IrisDecorator... decorators) {
            IrisBiome biome = new IrisBiome();
            for (IrisDecorator decorator : decorators) {
                biome.getDecorators().add(decorator);
            }
            return biome;
        }

        private String key(int x, int y, int z) {
            return output.getRaw(x, y, z).key();
        }

        private String heights(int x, int z, String block) {
            StringBuilder heights = new StringBuilder();
            for (int y = 0; y < HEIGHT; y++) {
                if (output.getRaw(x, y, z).materialKey().equals(block)) {
                    heights.append(heights.isEmpty() ? "" : ",").append(y);
                }
            }
            return heights.toString();
        }

        @Override
        public int sides(int x, int y, int z) {
            int sides = 0;
            for (WallSide side : WallSide.values()) {
                NativeBlockState state = before.getRaw(x + side.offsetX(), y, z + side.offsetZ());
                sides |= state.isAir() || state.isWater() ? 0 : side.bit();
            }
            return sides;
        }

        @Override
        public NativeBlockState block(int x, int y, int z, WallSide side) {
            return before.getRaw(x + side.offsetX(), y, z + side.offsetZ());
        }
    }
}
