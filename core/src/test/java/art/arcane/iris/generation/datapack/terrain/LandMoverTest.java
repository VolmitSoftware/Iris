package art.arcane.iris.generation.datapack.terrain;

import art.arcane.iris.generation.datapack.material.BlockStates;
import art.arcane.iris.generation.datapack.pack.DataFile;
import art.arcane.iris.generation.datapack.pack.DataFiles;
import org.junit.Test;

import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public final class LandMoverTest {
    private static final BlockStates STATES = new BlockStates(new DataFiles() {
        @Override
        public DataFile find(String registry, String id) {
            return null;
        }

        @Override
        public Set<String> ids(String registry) {
            return Set.of();
        }

        @Override
        public Set<String> tag(String registry, String id) {
            return Set.of();
        }
    });
    private static final int BEDROCK = STATES.id("minecraft:bedrock");
    private static final int STONE = STATES.id("minecraft:stone");
    private static final int DIRT = STATES.id("minecraft:dirt");
    private static final int GRASS = STATES.id("minecraft:grass_block");
    private static final int WATER = STATES.id("minecraft:water");
    private static final int SNOW = STATES.id("minecraft:powder_snow");

    /**
     * Every column is the same: bedrock, stone with a cave from 10 to 12, three dirt, grass, and what lies on it.
     *
     * @param lake the first height of the cave above its water
     */
    private record Plain(int floor, int surface, int onTop, int lake) implements LandBlocks {
        private Plain(int floor, int surface) {
            this(floor, surface, WATER, 10);
        }

        @Override
        public int x() {
            return 3;
        }

        @Override
        public int z() {
            return -2;
        }

        @Override
        public int minY() {
            return 0;
        }

        @Override
        public int height() {
            return 128;
        }

        @Override
        public int block(int x, int landY, int z) {
            if (landY < 0 || landY >= surface) {
                return BlockStates.AIR;
            }
            if (landY >= 10 && landY < 13) {
                return landY < lake ? WATER : BlockStates.AIR;
            }
            if (landY >= floor) {
                return onTop;
            }
            return landY == 0 ? BEDROCK : landY == floor - 1 ? GRASS : landY >= floor - 4 ? DIRT : STONE;
        }

        @Override
        public int biome(int cellX, int cellY, int cellZ) {
            return 0;
        }

        @Override
        public int surface(int x, int z) {
            return surface;
        }

        @Override
        public int floor(int x, int z) {
            return floor;
        }

        @Override
        public void updates(UpdateConsumer consumer) {
            consumer.at(1, surface - 1, 2);
        }
    }

    /** What the column at 1, 2 of the chunk holds afterwards, and every update of the chunk. */
    private static final class Column implements LandMover.Target {
        private final Map<Integer, Integer> blocks = new TreeMap<>();
        private final Set<String> updates = new TreeSet<>();

        @Override
        public void block(int x, int worldY, int z, int block) {
            if (x == 1 && z == 2) {
                assertNull("written twice at " + worldY, blocks.put(worldY, block));
            }
        }

        @Override
        public void update(int x, int worldY, int z) {
            updates.add(x + " " + worldY + " " + z);
        }

        private int at(int y) {
            return blocks.getOrDefault(y, BlockStates.AIR);
        }

        private long count(int block) {
            return blocks.values().stream().filter(placed -> placed == block).count();
        }
    }

    private static Column write(LandBlocks land, LandBend bend, int offset) {
        Column column = new Column();
        LandMover.write(land, STATES, bend, offset, column);
        return column;
    }

    private static LandBend by(int shift) {
        return (blockX, blockZ) -> blockX == 3 * 16 + 1 && blockZ == -2 * 16 + 2 ? shift : 0;
    }

    @Test
    public void anOffsetMovesEveryBlock() {
        Plain land = new Plain(60, 70);
        Column column = write(land, null, -13);
        for (int y = 0; y < 128; y++) {
            assertEquals(land.block(1, y, 2), column.at(y - 13));
        }
        assertEquals(Set.of("1 56 2"), column.updates);
    }

    @Test
    public void risingGroundKeepsItsSoilAndLeavesNoHole() {
        Column column = write(new Plain(70, 70), by(20), 100);
        assertEquals(GRASS, column.at(189));
        assertEquals(BlockStates.AIR, column.at(190));
        assertEquals(3, column.count(DIRT));
        assertEquals(1, column.count(GRASS));
        assertEquals(BEDROCK, column.at(100));
        // Only the cave is open, a little higher than before.
        long open = 0L;
        for (int y = 100; y < 190; y++) {
            open += column.at(y) == BlockStates.AIR ? 1L : 0L;
        }
        assertEquals(4L, open);
    }

    @Test
    public void sinkingGroundKeepsItsSoilAndTheBottom() {
        Column column = write(new Plain(70, 70), by(-30), 0);
        assertEquals(GRASS, column.at(39));
        assertEquals(40, column.blocks.keySet().stream().mapToInt(Integer::intValue).max().orElse(0) + 1);
        assertEquals(3, column.count(DIRT));
        assertEquals(BEDROCK, column.at(0));
    }

    @Test
    public void waterStaysWhereItIsWhenItsGroundMoves() {
        Column deeper = write(new Plain(50, 63), by(-6), 0);
        assertEquals(GRASS, deeper.at(43));
        for (int y = 44; y < 63; y++) {
            assertEquals(WATER, deeper.at(y));
        }
        assertEquals(BlockStates.AIR, deeper.at(63));

        Column dry = write(new Plain(50, 63), by(20), 0);
        assertEquals(GRASS, dry.at(69));
        assertEquals(BlockStates.AIR, dry.at(70));
        assertEquals(0L, dry.count(WATER));
        assertEquals(Set.of(), dry.updates);
    }

    @Test
    public void looseSnowGoesWithItsGround() {
        Plain land = new Plain(60, 63, SNOW, 10);
        for (int shift : new int[]{-25, -2, 2, 25}) {
            Column column = write(land, by(shift), 0);
            assertEquals(3L, column.count(SNOW));
            assertEquals(GRASS, column.at(59 + shift));
            assertEquals(SNOW, column.at(60 + shift));
            assertEquals(SNOW, column.at(62 + shift));
            assertEquals(BlockStates.AIR, column.at(63 + shift));
            ColumnMove move = LandMover.move(land, by(shift), 1, 2);
            assertEquals(63 + shift, LandMover.surface(land, STATES, move, 1, 2));
        }
    }

    @Test
    public void aCaveLakeRunsDownWhereItsColumnsPart() {
        Plain land = new Plain(70, 70, WATER, 12);
        assertEquals(Set.of(), write(land, null, 0).updates);
        assertEquals(Set.of(), write(land, by(0), 0).updates);
        // The cave of the column sinks by two, so its air lies beside the upper water of the others.
        Column column = write(land, by(-10), 0);
        assertEquals(WATER, column.at(9));
        assertEquals(BlockStates.AIR, column.at(10));
        assertEquals(Set.of("0 10 2", "2 10 2", "1 10 1", "1 10 3"), column.updates);
    }

    @Test
    public void aBendInTheNextChunkCanOpenALake() {
        Plain land = new Plain(70, 70, WATER, 12);
        LandBend beside = (blockX, blockZ) -> blockX == 3 * 16 - 1 && blockZ == -2 * 16 + 2 ? -10 : 0;
        assertEquals(Set.of("0 105 2", "0 106 2"), write(land, beside, 95).updates);
    }
}
