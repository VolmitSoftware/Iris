package art.arcane.iris.generation.hydrology.raster;

import art.arcane.iris.generation.hydrology.cave.HydrologyCaveCell;
import art.arcane.iris.generation.hydrology.config.IrisBankStyle;
import art.arcane.iris.generation.hydrology.config.IrisFluidProfile;
import art.arcane.iris.generation.hydrology.config.IrisHydrology;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyMaterials;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.Scene;
import art.arcane.iris.generation.hydrology.water.HydrologyTier;
import art.arcane.iris.generation.hydrology.water.Reach;
import art.arcane.iris.generation.hydrology.water.ReachStyle;
import art.arcane.iris.generation.hydrology.water.ShapedNetwork;
import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.iris.testsupport.DeltaCoast;
import org.junit.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.DoubleBinaryOperator;
import java.util.function.IntBinaryOperator;

import static art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.SEA_LEVEL;
import static art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.SEED;
import static art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.column;
import static art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.line;
import static art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.mouthed;
import static art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.pack;
import static art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.settings;
import static art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.tier;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ChunkWaterRasterMouthTest {
    @Test
    public void mouthColumnsUseTheSeaFluid() {
        IntBinaryOperator coast = (x, z) -> x < 40 ? 44 : SEA_LEVEL - 10;
        HydrologyTier stream = tier("stream", 1.5f, 0.5f, 8, IrisBankStyle.SMOOTH);
        Reach river = mouthed(line(126L, stream, 0L, -20f, 8f, 56f, 8f, (x, z) -> x < 40f ? 42 : SEA_LEVEL), 40f);
        Scene scene = new Scene(settings(new IrisHydrology()), coast).reach(river);
        int mouths = 0;
        int channels = 0;
        for (int x = -16; x <= 52; x++) {
            for (int z = 0; z <= 16; z++) {
                WaterRole role = scene.role(x, z);
                if (role == WaterRole.MOUTH) {
                    mouths++;
                    assertEquals("mouth at " + x + "," + z, HydrologyCaveCell.SEA_FLUID, scene.fluid(x, z));
                } else if (role == WaterRole.CHANNEL) {
                    channels++;
                    assertEquals("channel at " + x + "," + z, "water", scene.fluid(x, z));
                }
            }
        }
        assertTrue("mouth columns " + mouths + ", channel columns " + channels, mouths > 20 && channels > 20);
    }

    @Test
    public void deltaChannelsRenderAsSeaLevelMouthWaterWithoutAGapAtTheBranch() {
        assertDeltaRendersAtSeaLevel(DeltaCoast.settings(2), DeltaCoast::ground, false);
        assertDeltaRendersAtSeaLevel(DeltaCoast.settings(2), DeltaCoast::cliffBacked, true);
        assertDeltaRendersAtSeaLevel(DeltaCoast.ungroupedSettings(2), DeltaCoast::cliffBacked, true);
        assertEquals("grouping moves no sea-level head upstream", firstSeaLevelHead(DeltaCoast.ungroupedSettings(2)), firstSeaLevelHead(DeltaCoast.settings(2)), 0f);
    }

    private static float firstSeaLevelHead(HydrologySettings settings) {
        Reach river = DeltaCoast.river(DeltaCoast.shape(settings, 0, 0, List.of(), DeltaCoast.NO_NEIGHBOUR, DeltaCoast.SEED, DeltaCoast::cliffBacked), DeltaCoast.ROW);
        int point = 0;
        while (WaterHeads.snap(river.grade()[point], SEA_LEVEL, river.tier().stepHeight()) > SEA_LEVEL) {
            point++;
        }
        return river.xs()[point];
    }

    private static void assertDeltaRendersAtSeaLevel(HydrologySettings settings, DoubleBinaryOperator ground, boolean raisedAboveTheEstuary) {
        ShapedNetwork shaped = DeltaCoast.shape(settings, 0, 0, List.of(), DeltaCoast.NO_NEIGHBOUR, DeltaCoast.SEED, ground);
        Reach river = DeltaCoast.river(shaped, DeltaCoast.ROW);
        List<Reach> fan = DeltaCoast.deltaChannels(shaped);
        assertEquals("two delta channels", 2, fan.size());
        IntBinaryOperator natural = (x, z) -> (int) Math.round(ground.applyAsDouble(x, z));
        Scene plain = new Scene(settings, natural).reach(river);
        Scene delta = new Scene(settings, natural).reach(river);
        for (Reach channel : fan) {
            delta.reach(channel);
        }
        int estuary = river.style().length - 1;
        while (estuary > 0 && river.style()[estuary - 1] == ReachStyle.MOUTH) {
            estuary--;
        }
        int minX = (int) Math.floor(river.xs()[estuary]) - 24;
        int maxX = DeltaCoast.SEA_X + 8;
        int minZ = DeltaCoast.ROW - 40;
        int maxZ = DeltaCoast.ROW + 40;
        int added = 0;
        int raised = 0;
        for (int z = minZ; z <= maxZ; z++) {
            for (int x = minX; x <= maxX; x++) {
                if (inDelta(fan, x, z)) {
                    assertEquals("delta water at " + x + "," + z, WaterRole.MOUTH, delta.role(x, z));
                    assertEquals("delta head at " + x + "," + z, SEA_LEVEL, delta.head(x, z));
                    assertEquals("delta fluid at " + x + "," + z, HydrologyCaveCell.SEA_FLUID, delta.fluid(x, z));
                    added += plain.water(x, z) ? 0 : 1;
                }
                if (plain.water(x, z)) {
                    assertTrue("the river stays wet at " + x + "," + z, delta.water(x, z));
                    if (plain.head(x, z) > SEA_LEVEL) {
                        assertEquals("the river above its estuary keeps its head at " + x + "," + z, plain.head(x, z), delta.head(x, z));
                        raised += Math.hypot(x - fan.get(0).xs()[0], z - fan.get(0).zs()[0]) <= 2D * fan.get(0).halfWidth()[0] + 8D ? 1 : 0;
                    }
                }
            }
        }
        assertTrue("delta water beyond the estuary " + added, added > 100);
        assertTrue("river water above the sea next to the branch " + raised, !raisedAboveTheEstuary || raised > 0);
        assertEquals("delta leaks", 0, delta.leaks(minX, minZ, maxX, maxZ));
        int above = estuary;
        while (above > 0 && river.xs()[estuary] - river.xs()[above] < 16f) {
            above--;
        }
        Set<Long> reached = wetFrom(delta, Math.round(river.xs()[above]), Math.round(river.zs()[above]), minX, minZ, maxX, maxZ);
        for (Reach channel : fan) {
            for (int point = 0; point < channel.xs().length; point++) {
                int x = Math.round(channel.xs()[point]);
                int z = Math.round(channel.zs()[point]);
                assertTrue(channel + " point " + point + " joins the river's water", reached.contains(pack(x, z)));
            }
        }
    }

    private static boolean inDelta(List<Reach> fan, int x, int z) {
        for (Reach channel : fan) {
            for (int segment = 0; segment + 1 < channel.xs().length; segment++) {
                double ax = channel.xs()[segment];
                double az = channel.zs()[segment];
                double dx = channel.xs()[segment + 1] - ax;
                double dz = channel.zs()[segment + 1] - az;
                double length = dx * dx + dz * dz;
                double t = length == 0D ? 0D : Math.clamp(((x - ax) * dx + (z - az) * dz) / length, 0D, 1D);
                if (Math.hypot(x - (ax + t * dx), z - (az + t * dz)) <= channel.halfWidth()[segment]) {
                    return true;
                }
            }
        }
        return false;
    }

    private static Set<Long> wetFrom(Scene scene, int startX, int startZ, int minX, int minZ, int maxX, int maxZ) {
        Set<Long> reached = new HashSet<>();
        List<int[]> frontier = new ArrayList<>();
        assertTrue("the river is wet at " + startX + "," + startZ, scene.water(startX, startZ));
        reached.add(pack(startX, startZ));
        frontier.add(new int[]{startX, startZ});
        int[][] sides = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int index = 0; index < frontier.size(); index++) {
            int[] column = frontier.get(index);
            for (int[] side : sides) {
                int x = column[0] + side[0];
                int z = column[1] + side[1];
                if (x >= minX && x <= maxX && z >= minZ && z <= maxZ && scene.water(x, z) && reached.add(pack(x, z))) {
                    frontier.add(new int[]{x, z});
                }
            }
        }
        return reached;
    }

    @Test
    public void lavaMouthMeetsTheSeaThroughTheSeam() {
        HydrologySettings settings = settings(lavaAndCrust());
        IntBinaryOperator coast = (x, z) -> x < 40 ? 44 : SEA_LEVEL - 3;
        Reach river = mouthed(line(131L, lavaTier(), 0L, -20f, 8f, 56f, 8f, (x, z) -> x < 40f ? 42 : SEA_LEVEL), 40f);
        assertLavaSealedFromTheSea(new Scene(settings, coast).reach(river), settings, coast);
    }

    @Test
    public void lavaFallingIntoItsEstuaryFallsAsTheSeam() {
        HydrologySettings settings = settings(lavaAndCrust());
        IntBinaryOperator coast = (x, z) -> x < 40 ? 46 : SEA_LEVEL - 3;
        Reach river = mouthed(line(132L, lavaTier(), 0L, -20f, 8f, 56f, 8f, (x, z) -> x < 40f ? SEA_LEVEL + 4 : SEA_LEVEL), 40f);
        Scene scene = new Scene(settings, coast).reach(river);
        assertLavaSealedFromTheSea(scene, settings, coast);
        int[][] sides = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        int ontoTheSea = 0;
        for (int x = -16; x <= 52; x++) {
            for (int z = -8; z <= 24; z++) {
                if (!scene.water(x, z)) {
                    continue;
                }
                int head = scene.head(x, z);
                int[] source = null;
                for (int[] side : sides) {
                    if (scene.water(x + side[0], z + side[1]) && scene.head(x + side[0], z + side[1]) > head) {
                        head = scene.head(x + side[0], z + side[1]);
                        source = side;
                    }
                }
                if (source == null) {
                    continue;
                }
                String landing = scene.fluid(x, z);
                String falling = FluidSeams.fallingFluid(settings.seams(), scene.fluid(x + source[0], z + source[1]), landing);
                if (HydrologyCaveCell.SEA_FLUID.equals(landing)) {
                    ontoTheSea++;
                    assertEquals("lava falls into the estuary at " + x + "," + z + " as its seam", "crust", falling);
                }
                assertTrue("raw lava falls onto " + landing + " at " + x + "," + z, !falling.equals("lava") || landing.equals("lava"));
            }
        }
        assertTrue("falls into the estuary " + ontoTheSea, ontoTheSea > 0);
    }

    private static IrisHydrology lavaAndCrust() {
        IrisHydrology config = new IrisHydrology();
        config.getFluids().add(new IrisFluidProfile().setName("lava").setSeam("crust")
                .setPalette(new IrisMaterialPalette().qclear().qadd("minecraft:lava")));
        config.getFluids().add(new IrisFluidProfile().setName("crust")
                .setPalette(new IrisMaterialPalette().qclear().qadd("minecraft:obsidian")));
        return config;
    }

    private static HydrologyTier lavaTier() {
        return new HydrologyTier("lava", 0f, 1.5f, 1.5f, 0f, 0.5f, 1, true, 6, 2, 8, IrisBankStyle.SMOOTH,
                new HydrologyTier.Estuary(48, 2.5f), new HydrologyTier.Delta(0, 35f, 64), new IrisHydrologyMaterials(), "lava", List.of());
    }

    private static void assertLavaSealedFromTheSea(Scene scene, HydrologySettings settings, IntBinaryOperator coast) {
        FluidSeams.Columns columns = new FluidSeams.Columns() {
            @Override
            public String fluid(int x, int z) {
                return scene.role(x, z).wet() ? scene.fluid(x, z) : null;
            }

            @Override
            public boolean sea(int x, int z) {
                return scene.terrain(x, z) < SEA_LEVEL;
            }
        };
        int mouths = 0;
        int lavaColumns = 0;
        int sealed = 0;
        for (int chunkX = -2; chunkX <= 3; chunkX++) {
            for (int chunkZ = -1; chunkZ <= 1; chunkZ++) {
                String[] seams = FluidSeams.seal(settings.seams(), SEED, chunkX, chunkZ, columns);
                for (int lz = 0; lz < 16; lz++) {
                    for (int lx = 0; lx < 16; lx++) {
                        int x = chunkX * 16 + lx;
                        int z = chunkZ * 16 + lz;
                        String seam = seams == null ? null : seams[lz << 4 | lx];
                        WaterRole role = scene.role(x, z);
                        if (role == WaterRole.MOUTH) {
                            mouths++;
                            assertEquals("the estuary holds the sea at " + x + "," + z, HydrologyCaveCell.SEA_FLUID, scene.fluid(x, z));
                            assertNull("the sea itself is never sealed at " + x + "," + z, seam);
                        } else if (role.wet()) {
                            lavaColumns++;
                            assertEquals("upstream of the estuary the river is lava at " + x + "," + z, "lava", scene.fluid(x, z));
                            if (touchesTheSea(columns, x, z)) {
                                sealed++;
                                assertEquals("lava touching the sea is sealed at " + x + "," + z, "crust", seam);
                            }
                        } else if (x >= 40) {
                            assertEquals("no shore rises out of the sea beside the lava at " + x + "," + z, coast.applyAsInt(x, z),
                                    scene.terrain(x, z));
                        }
                    }
                }
            }
        }
        assertTrue("mouth columns " + mouths + ", lava columns " + lavaColumns + ", sealed " + sealed,
                mouths > 20 && lavaColumns > 20 && sealed > 0);
    }

    private static boolean touchesTheSea(FluidSeams.Columns columns, int x, int z) {
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                String fluid = columns.fluid(x + dx, z + dz);
                if (HydrologyCaveCell.SEA_FLUID.equals(fluid) || fluid == null && columns.sea(x + dx, z + dz)) {
                    return true;
                }
            }
        }
        return false;
    }
}
