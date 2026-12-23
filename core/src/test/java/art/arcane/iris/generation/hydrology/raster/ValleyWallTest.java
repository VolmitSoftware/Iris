package art.arcane.iris.generation.hydrology.raster;

import art.arcane.iris.generation.hydrology.config.IrisBankStyle;
import art.arcane.iris.generation.hydrology.config.IrisBedShape;
import art.arcane.iris.generation.hydrology.config.IrisChannelEdge;
import art.arcane.iris.generation.hydrology.config.IrisHydrology;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyMaterials;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.hydrology.plan.IndexedWindow;
import art.arcane.iris.generation.hydrology.plan.RegionKey;
import art.arcane.iris.generation.hydrology.plan.RegionPlan;
import art.arcane.iris.generation.hydrology.plan.WindowKey;
import art.arcane.iris.generation.hydrology.plan.WindowPlan;
import art.arcane.iris.generation.hydrology.water.HydrologyTier;
import art.arcane.iris.generation.hydrology.water.Reach;
import art.arcane.iris.generation.hydrology.water.ReachStyle;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.IntUnaryOperator;

import static org.junit.Assert.assertTrue;

/** Valley sides rise from the floor to the natural land; on flat land no column steps by more than one block. */
public class ValleyWallTest {
    private static final long SEED = 1337L;
    private static final int LAND = 84;
    private static final int BANK_COLUMNS = 8;
    private static final float HALF_WIDTH = 8f;

    @Test
    public void armsOfOneRiverAtDifferentLevelsLeaveNoWallBetweenTheirValleys() {
        Course course = new Course(HALF_WIDTH);
        for (int x = 100; x < 300; x++) {
            course.add(x, 150);
        }
        for (int degree = -90; degree < 90; degree += 2) {
            course.add(300D + 45D * Math.cos(Math.toRadians(degree)), 195D + 45D * Math.sin(Math.toRadians(degree)));
        }
        for (int x = 300; x >= 100; x--) {
            course.add(x, 240);
        }

        assertNoWalls(course.reach(point -> Math.clamp(74 - (point - 200) / 15, 68, 74)), 110, 80, 290, 310);
    }

    @Test
    public void aWaterLevelStepLeavesNoWallAcrossTheValley() {
        Course course = new Course(HALF_WIDTH);
        for (int x = 60; x <= 440; x++) {
            course.add(x, 256);
        }

        assertNoWalls(course.reach(point -> point < 190 ? 72 : 71), 150, 160, 350, 350);
    }

    @Test
    public void aWidePoolLeavesNoWallAtTheEdgeOfItsWater() {
        Course course = new Course(6f);
        for (int x = 60; x <= 440; x++) {
            course.widen(Math.clamp(30f - 2f * (Math.abs(x - 250) - 8), 6f, 30f)).add(x, 256);
        }

        assertNoWalls(course.reach(point -> 72), 150, 160, 350, 350);
    }

    private static void assertNoWalls(Reach reach, int fromX, int fromZ, int toX, int toZ) {
        Land land = rasterize(reach, fromX, fromZ, toX, toZ);
        List<String> walls = new ArrayList<>();
        for (int z = fromZ; z < toZ; z++) {
            for (int x = fromX; x < toX; x++) {
                if (land.nearWater(x, z, BANK_COLUMNS) || land.bar(x, z) || land.bar(x + 1, z) || land.bar(x, z + 1)) {
                    continue;
                }
                int step = Math.max(Math.abs(land.ground(x + 1, z) - land.ground(x, z)), Math.abs(land.ground(x, z + 1) - land.ground(x, z)));
                if (step > 1) {
                    walls.add(x + "," + z + " steps " + step);
                }
            }
        }
        assertTrue(walls.size() + " wall columns "+ walls.subList(0, Math.min(8, walls.size())), walls.isEmpty());
    }

    private static Land rasterize(Reach reach, int fromX, int fromZ, int toX, int toZ) {
        HydrologySettings settings = HydrologySettings.compile(new IrisHydrology(), SEED, 60, -64, 320);
        WindowKey key = new WindowKey(0, 0);
        IndexedWindow window = new IndexedWindow(new WindowPlan(key, List.of(reach), List.of()), ReachIndex.build(key, List.of(reach), List.of()));
        ChunkRasterizer rasterizer = new ChunkRasterizer(settings, ChannelFluids.TIER);
        Land land = new Land(fromX - BANK_COLUMNS, fromZ - BANK_COLUMNS, toX - fromX + 2 * BANK_COLUMNS + 1, toZ - fromZ + 2 * BANK_COLUMNS + 1);
        for (int chunkZ = land.originZ >> 4; chunkZ <= (land.originZ + land.depth - 1) >> 4; chunkZ++) {
            for (int chunkX = land.originX >> 4; chunkX <= (land.originX + land.width - 1) >> 4; chunkX++) {
                List<RegionPlan> regions = new ArrayList<>();
                for (RegionKey region : ChunkRasterizer.lakeRegions(chunkX, chunkZ)) {
                    regions.add(new RegionPlan(region, List.of(), List.of()));
                }
                land.put(chunkX, chunkZ, rasterizer.rasterize(chunkX, chunkZ, (x, z) -> LAND, List.of(window), regions));
            }
        }
        return land;
    }

    private static HydrologyTier valleyTier(float halfWidth) {
        HydrologyTier.Valley valley = new HydrologyTier.Valley(true, 4f, 1.2f, 0.24f, 0f, 0.22f, 30f, 4f);
        HydrologyTier.Riverbed riverbed = new HydrologyTier.Riverbed(true, 0.3f, 0.65f, 0.3f, 0.45f, 0f, 0.2f, 0.5f, 0.4f);
        HydrologyTier.Form form = new HydrologyTier.Form(0f, 0f, 0, IrisChannelEdge.CONTOUR, HydrologyTier.Contour.DEFAULT,
                new HydrologyTier.Bed(IrisBedShape.SHALLOW, 0f), false, HydrologyTier.Meander.DEFAULT, HydrologyTier.Bars.DEFAULT,
                HydrologyTier.Rocks.DEFAULT, riverbed, valley, HydrologyTier.Source.DEFAULT, false);
        return new HydrologyTier("river", 0f, halfWidth, halfWidth, 0f, 0.3f, 0, false, 6, 1, 0, IrisBankStyle.SMOOTH,
                new HydrologyTier.Estuary(0, 1f), new HydrologyTier.Delta(0, 0f, 0), new IrisHydrologyMaterials(), "water", List.of(), form);
    }

    private static final class Course {
        private final List<float[]> points = new ArrayList<>();
        private final float tierHalfWidth;
        private float halfWidth;

        private Course(float halfWidth) {
            this.tierHalfWidth = halfWidth;
            this.halfWidth = halfWidth;
        }

        private Course widen(float width) {
            halfWidth = width;
            return this;
        }

        private void add(double x, double z) {
            points.add(new float[]{(float) x, (float) z, halfWidth});
        }

        private Reach reach(IntUnaryOperator grade) {
            int count = points.size();
            float[] xs = new float[count];
            float[] zs = new float[count];
            float[] widths = new float[count];
            float[] depths = new float[count];
            int[] grades = new int[count];
            ReachStyle[] styles = new ReachStyle[count];
            for (int point = 0; point < count; point++) {
                xs[point] = points.get(point)[0];
                zs[point] = points.get(point)[1];
                widths[point] = points.get(point)[2];
                grades[point] = grade.applyAsInt(point);
            }
            Arrays.fill(depths, 2f);
            Arrays.fill(styles, ReachStyle.RUN);
            return new Reach(1L, valleyTier(tierHalfWidth), 0L, xs, zs, grades, widths, depths, styles, 30000f);
        }
    }

    private static final class Land {
        private final int originX;
        private final int originZ;
        private final int width;
        private final int depth;
        private final int[] ground;
        private final boolean[] water;
        private final WaterRole[] roles;

        private Land(int originX, int originZ, int width, int depth) {
            this.originX = originX;
            this.originZ = originZ;
            this.width = width;
            this.depth = depth;
            this.ground = new int[width * depth];
            this.water = new boolean[width * depth];
            this.roles = new WaterRole[width * depth];
            Arrays.fill(ground, LAND);
        }

        private void put(int chunkX, int chunkZ, ChunkWaterRaster raster) {
            if (raster.empty()) {
                return;
            }
            for (int lz = 0; lz < 16; lz++) {
                for (int lx = 0; lx < 16; lx++) {
                    int x = chunkX * 16 + lx - originX;
                    int z = chunkZ * 16 + lz - originZ;
                    if (x >= 0 && z >= 0 && x < width && z < depth) {
                        ground[z * width + x] = raster.terrainHeight(lx, lz);
                        water[z * width + x] = raster.waterHead(lx, lz) != Integer.MIN_VALUE;
                        roles[z * width + x] = raster.role(lx, lz);
                    }
                }
            }
        }

        private int ground(int x, int z) {
            return ground[(z - originZ) * width + x - originX];
        }

        /** A dry bar of the river's bed or a beach, part of the river's own banks. */
        private boolean bar(int x, int z) {
            return roles[(z - originZ) * width + x - originX] == WaterRole.SILL;
        }

        private boolean nearWater(int x, int z, int distance) {
            for (int dz = -distance; dz <= distance; dz++) {
                for (int dx = -distance; dx <= distance; dx++) {
                    if (water[(z + dz - originZ) * width + x + dx - originX]) {
                        return true;
                    }
                }
            }
            return false;
        }
    }
}
