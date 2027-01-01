package art.arcane.iris.generation.hydrology.raster;

import art.arcane.iris.generation.cache.HeapBytes;
import art.arcane.iris.generation.hydrology.config.IrisBankStyle;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyMaterials;
import art.arcane.iris.generation.hydrology.water.HydrologyTier;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class ChunkWaterRasterStorageTest {
    private static final int COLUMNS = ChunkWaterRaster.COLUMNS;
    private static final int DRY = Integer.MIN_VALUE;
    private static final long SHORTS = HeapBytes.array(COLUMNS, Short.BYTES);
    private static final int[] BOUNDARIES = {Integer.MIN_VALUE, Integer.MIN_VALUE + 1, -65536, -32769, -32768, -32767, -1, 0, 1, 32766, 32767,
            32768, 65535, 65536, Integer.MAX_VALUE - 1, Integer.MAX_VALUE};
    private static final HydrologyTier STREAM = tier("stream");
    private static final HydrologyTier RIVER = tier("river");

    @Test
    public void terrainKeepsEveryHeightAtEveryPosition() {
        for (int height : BOUNDARIES) {
            for (int column : new int[]{0, 1, 128, 254, 255}) {
                Columns columns = new Columns();
                for (int index = 0; index < COLUMNS; index++) {
                    columns.terrain[index] = index - 128;
                }
                columns.terrain[column] = height;
                columns.check();
            }
        }
    }

    @Test
    public void headsKeepEveryLevelBesideDryColumns() {
        for (int level : BOUNDARIES) {
            for (int column : new int[]{0, 1, 128, 254, 255}) {
                Columns columns = new Columns();
                for (int index = 0; index < COLUMNS; index++) {
                    columns.head[index] = index % 3 == 0 ? DRY : index - 128;
                }
                columns.head[column] = level;
                columns.check();
            }
        }
    }

    @Test
    public void theLowestShortIsAWaterLevelAndNotDryGround() {
        Columns columns = new Columns();
        columns.caveMask = true;
        columns.terrain[7] = -32770;
        columns.head[7] = -32768;
        ChunkWaterRaster raster = columns.check();
        assertEquals(-32768, raster.waterHead(7, 0));
        assertEquals(-32771, raster.caveCeiling(7, 0));
        assertEquals(DRY, raster.waterHead(8, 0));
        assertEquals(Integer.MAX_VALUE, raster.caveCeiling(8, 0));
    }

    @Test
    public void oneLevelInAllColumnsKeepsItsValue() {
        for (int level : BOUNDARIES) {
            Columns columns = new Columns();
            columns.caveMask = true;
            Arrays.fill(columns.head, level);
            columns.check();
        }
    }

    @Test
    public void everyRoleAndShoreDistanceSurvivesAlone() {
        for (WaterRole role : WaterRole.values()) {
            Columns columns = new Columns();
            Arrays.fill(columns.role, role);
            columns.check();
            columns.role[255] = role == WaterRole.NONE ? WaterRole.POND : WaterRole.NONE;
            columns.check();
        }
        for (int distance = 0; distance <= ChunkWaterRaster.MAX_SHORE_DISTANCE; distance++) {
            Columns columns = new Columns();
            Arrays.fill(columns.shore, distance);
            columns.check();
            columns.shore[0] = distance == 0 ? 1 : 0;
            columns.check();
        }
    }

    @Test
    public void palettesHoldOneTwoAndAllDifferentValues() {
        Columns columns = new Columns();
        Arrays.fill(columns.tier, STREAM);
        Arrays.fill(columns.feature, Long.MIN_VALUE);
        Arrays.fill(columns.fluid, "water");
        columns.check();

        columns.tier[255] = null;
        columns.feature[255] = 0L;
        columns.fluid[255] = null;
        columns.check();

        columns.tier[3] = RIVER;
        columns.feature[3] = Long.MAX_VALUE;
        columns.fluid[3] = "lava";
        columns.check();

        for (int index = 0; index < COLUMNS; index++) {
            columns.tier[index] = tier("tier " + index);
            columns.feature[index] = index - 128L << 40;
            columns.fluid[index] = "fluid " + index;
        }
        columns.check();
    }

    @Test
    public void roofsOffsetsAndRocksKeepTheirColumns() {
        Columns columns = new Columns();
        columns.caveMask = true;
        columns.offset = new byte[COLUMNS];
        columns.rock = new boolean[COLUMNS];
        columns.roof = new byte[COLUMNS];
        for (int index = 0; index < COLUMNS; index++) {
            columns.terrain[index] = 60 + index;
            columns.offset[index] = (byte) (index % 255 - 127);
            columns.rock[index] = index % 5 == 0;
            columns.roof[index] = (byte) (index % 4);
        }
        columns.check();
        columns.terrain[200] = 40000;
        columns.check();
        columns.caveMask = false;
        columns.check();
    }

    @Test
    public void mixedColumnsMatchPlainArrays() {
        Random random = new Random(1337L);
        HydrologyTier[] tiers = {null, STREAM, RIVER};
        String[] fluids = {null, "water", "lava"};
        for (int round = 0; round < 200; round++) {
            Columns columns = new Columns();
            columns.caveMask = random.nextBoolean();
            columns.offset = random.nextBoolean() ? new byte[COLUMNS] : null;
            columns.rock = random.nextBoolean() ? new boolean[COLUMNS] : null;
            columns.roof = random.nextBoolean() ? new byte[COLUMNS] : null;
            int spread = random.nextInt(4);
            for (int index = 0; index < COLUMNS; index++) {
                columns.terrain[index] = random.nextInt(60) == 0 ? BOUNDARIES[random.nextInt(BOUNDARIES.length)] : random.nextInt(-64, 320);
                columns.head[index] = random.nextInt(4) >= spread ? DRY : random.nextInt(-64, 320);
                columns.role[index] = WaterRole.values()[random.nextInt(WaterRole.values().length)];
                columns.tier[index] = tiers[random.nextInt(tiers.length)];
                columns.feature[index] = random.nextInt(5);
                columns.fluid[index] = fluids[random.nextInt(fluids.length)];
                columns.shore[index] = random.nextInt(ChunkWaterRaster.MAX_SHORE_DISTANCE + 1);
                if (columns.offset != null) {
                    columns.offset[index] = (byte) random.nextInt(-127, 128);
                }
                if (columns.rock != null) {
                    columns.rock[index] = random.nextBoolean();
                }
                if (columns.roof != null) {
                    columns.roof[index] = (byte) random.nextInt(4);
                }
            }
            columns.check();
        }
    }

    @Test
    public void emptyAndProvisionalRastersStayApartFromUniformOnes() {
        for (ChunkWaterRaster raster : new ChunkWaterRaster[]{ChunkWaterRaster.EMPTY, ChunkWaterRaster.PROVISIONAL}) {
            assertTrue(raster.empty());
            assertEquals(raster == ChunkWaterRaster.PROVISIONAL, raster.provisional());
            assertThrows(IllegalStateException.class, () -> raster.terrainHeight(0, 0));
            assertThrows(IndexOutOfBoundsException.class, () -> raster.terrainHeight(16, 0));
            assertEquals(DRY, raster.waterHead(15, 15));
            assertSame(WaterRole.NONE, raster.role(15, 15));
            assertNull(raster.tier(15, 15));
            assertEquals(0L, raster.featureId(15, 15));
            assertNull(raster.fluid(15, 15));
            assertFalse(raster.rock(15, 15));
            assertEquals(0D, raster.bankOffset(15, 15), 0D);
            assertEquals(Integer.MAX_VALUE, raster.caveCeiling(15, 15));
            assertEquals(Integer.MAX_VALUE, raster.valleyCaveCeiling(15, 15));
            assertEquals(ChunkWaterRaster.MAX_SHORE_DISTANCE, raster.shoreDistance(15, 15));
        }
        ChunkWaterRaster uniform = new Columns().check();
        assertFalse(uniform.empty());
        assertEquals(0, uniform.terrainHeight(15, 15));
    }

    @Test
    public void uniformColumnsStillRejectPositionsOutsideTheChunk() {
        ChunkWaterRaster raster = new Columns().check();
        for (int[] outside : new int[][]{{-1, 0}, {0, -1}, {16, 0}, {0, 16}}) {
            int lx = outside[0];
            int lz = outside[1];
            assertThrows(IndexOutOfBoundsException.class, () -> raster.terrainHeight(lx, lz));
            assertThrows(IndexOutOfBoundsException.class, () -> raster.waterHead(lx, lz));
            assertThrows(IndexOutOfBoundsException.class, () -> raster.role(lx, lz));
            assertThrows(IndexOutOfBoundsException.class, () -> raster.tier(lx, lz));
            assertThrows(IndexOutOfBoundsException.class, () -> raster.featureId(lx, lz));
            assertThrows(IndexOutOfBoundsException.class, () -> raster.fluid(lx, lz));
            assertThrows(IndexOutOfBoundsException.class, () -> raster.shoreDistance(lx, lz));
            assertThrows(IndexOutOfBoundsException.class, () -> raster.caveCeiling(lx, lz));
            assertThrows(IndexOutOfBoundsException.class, () -> raster.valleyCaveCeiling(lx, lz));
        }
    }

    @Test
    public void offsetsCheckPositionsUnlessThereAreNone() {
        long object = ChunkWaterRaster.EMPTY.retainedBytes();
        Columns columns = new Columns();
        assertEquals(0D, columns.check().bankOffset(16, 0), 0D);

        columns.offset = new byte[COLUMNS];
        ChunkWaterRaster level = columns.check();
        assertThrows(IndexOutOfBoundsException.class, () -> level.bankOffset(16, 0));
        assertThrows(IndexOutOfBoundsException.class, () -> level.bankOffset(0, -1));
        assertEquals(object + SHORTS, level.retainedBytes());

        columns.offset[255] = -127;
        ChunkWaterRaster shaped = columns.check();
        assertThrows(IndexOutOfBoundsException.class, () -> shaped.bankOffset(16, 0));
        assertThrows(IndexOutOfBoundsException.class, () -> shaped.bankOffset(0, -1));
        assertEquals(object + SHORTS + HeapBytes.bytes(COLUMNS), shaped.retainedBytes());

        Arrays.fill(columns.offset, (byte) 64);
        columns.check();
    }

    @Test
    public void weightCountsTheArraysThatAreKept() {
        long object = ChunkWaterRaster.EMPTY.retainedBytes();
        Columns columns = new Columns();
        assertEquals(object + SHORTS, columns.check().retainedBytes());

        columns.head[9] = 63;
        assertEquals(object + 2L * SHORTS, columns.check().retainedBytes());
        columns.head[9] = -32768;
        assertEquals(object + SHORTS + HeapBytes.ints(COLUMNS), columns.check().retainedBytes());
        columns.terrain[9] = 32768;
        assertEquals(object + 2L * HeapBytes.ints(COLUMNS), columns.check().retainedBytes());

        Columns palettes = new Columns();
        palettes.role[9] = WaterRole.BANK;
        palettes.shore[9] = 1;
        palettes.tier[9] = STREAM;
        palettes.feature[9] = 5L;
        palettes.fluid[9] = "water";
        assertEquals(object + SHORTS + 5L * HeapBytes.bytes(COLUMNS) + 2L * HeapBytes.array(2L, HeapBytes.REFERENCE) + HeapBytes.longs(2L),
                palettes.check().retainedBytes());
    }

    private static HydrologyTier tier(String name) {
        return new HydrologyTier(name, 0f, 5f, 5f, 0f, 0.8f, 1, true, 6, 2, 4, IrisBankStyle.SMOOTH, new HydrologyTier.Estuary(48, 2.5f),
                new HydrologyTier.Delta(0, 35f, 64), new IrisHydrologyMaterials(), "water", List.of());
    }

    /** Plain arrays with the values a raster has to return. They start out dry. */
    private static final class Columns {
        private final int[] terrain = new int[COLUMNS];
        private final int[] head = new int[COLUMNS];
        private final WaterRole[] role = new WaterRole[COLUMNS];
        private final HydrologyTier[] tier = new HydrologyTier[COLUMNS];
        private final long[] feature = new long[COLUMNS];
        private final String[] fluid = new String[COLUMNS];
        private final int[] shore = new int[COLUMNS];
        private boolean caveMask;
        private byte[] offset;
        private boolean[] rock;
        private byte[] roof;

        private Columns() {
            Arrays.fill(head, DRY);
            Arrays.fill(role, WaterRole.NONE);
            Arrays.fill(shore, ChunkWaterRaster.MAX_SHORE_DISTANCE);
        }

        private ChunkWaterRaster pack() {
            ChunkWaterRaster.Heights heights = new ChunkWaterRaster.Heights();
            ChunkWaterRaster.Heads heads = new ChunkWaterRaster.Heads();
            ChunkWaterRaster.Palette<HydrologyTier> tiers = new ChunkWaterRaster.Palette<>(new HydrologyTier[COLUMNS]);
            ChunkWaterRaster.LongPalette features = new ChunkWaterRaster.LongPalette();
            ChunkWaterRaster.Palette<String> fluids = new ChunkWaterRaster.Palette<>(new String[COLUMNS]);
            byte[] roles = new byte[COLUMNS];
            byte[] shores = new byte[COLUMNS];
            for (int index = 0; index < COLUMNS; index++) {
                heights.set(index, terrain[index]);
                heads.set(index, head[index]);
                roles[index] = (byte) role[index].ordinal();
                tiers.set(index, tier[index]);
                features.set(index, feature[index]);
                fluids.set(index, fluid[index]);
                shores[index] = (byte) shore[index];
            }
            return new ChunkWaterRaster(heights, heads, roles, tiers, features, fluids, caveMask, shores, offset, rock, roof);
        }

        private ChunkWaterRaster check() {
            ChunkWaterRaster raster = pack();
            assertFalse(raster.empty());
            assertFalse(raster.provisional());
            for (int index = 0; index < COLUMNS; index++) {
                int lx = index & 15;
                int lz = index >> 4;
                String column = "column " + index;
                assertEquals(column, terrain[index], raster.terrainHeight(lx, lz));
                assertEquals(column, head[index], raster.waterHead(lx, lz));
                assertSame(column, role[index], raster.role(lx, lz));
                assertSame(column, tier[index], raster.tier(lx, lz));
                assertEquals(column, feature[index], raster.featureId(lx, lz));
                assertSame(column, fluid[index], raster.fluid(lx, lz));
                assertEquals(column, shore[index], raster.shoreDistance(lx, lz));
                assertEquals(column, offset == null ? 0D : offset[index] / ChunkWaterRaster.SHAPED_OFFSET_SCALE, raster.bankOffset(lx, lz), 0D);
                assertEquals(column, rock != null && rock[index], raster.rock(lx, lz));
                assertEquals(column, caveMask && head[index] != DRY ? terrain[index] - 1 : Integer.MAX_VALUE, raster.caveCeiling(lx, lz));
                assertEquals(column, caveMask && roof != null && roof[index] > 0 ? terrain[index] - roof[index] : Integer.MAX_VALUE,
                        raster.valleyCaveCeiling(lx, lz));
            }
            return raster;
        }
    }
}
