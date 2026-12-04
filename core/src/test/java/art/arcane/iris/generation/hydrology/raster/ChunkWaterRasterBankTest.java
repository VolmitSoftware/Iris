package art.arcane.iris.generation.hydrology.raster;

import art.arcane.iris.generation.hydrology.config.IrisBankStyle;
import art.arcane.iris.generation.hydrology.config.IrisHydrology;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.Scene;
import art.arcane.iris.generation.hydrology.water.HydrologyTier;
import art.arcane.iris.generation.hydrology.water.Pond;
import art.arcane.iris.generation.hydrology.water.PondKind;
import art.arcane.iris.generation.hydrology.water.Reach;
import org.junit.Test;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntBinaryOperator;

import static art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.circle;
import static art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.line;
import static art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.pond;
import static art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.settings;
import static art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.tier;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

public class ChunkWaterRasterBankTest {
    @Test
    public void everyBankStyleRasterizes() {
        IrisHydrology config = new IrisHydrology();
        config.getDeformation().setBankSlope(0D).setBankSteepFactor(0D).setBankNoise(0D);
        HydrologySettings settings = settings(config);
        IntBinaryOperator natural = (x, z) -> z >= 8 ? 69 + (z - 8) : 67 - (8 - z) / 4;
        Map<IrisBankStyle, int[]> cuts = new EnumMap<>(IrisBankStyle.class);
        for (IrisBankStyle style : IrisBankStyle.values()) {
            Scene scene = new Scene(settings, natural).reach(line(90L + style.ordinal(), tier("river", 2f, 0.5f, 16, style), 0L, -48f, 8f, 64f, 8f,
                    (x, z) -> 69));
            int[] cut = new int[16];
            for (int outward = 1; outward <= 16; outward++) {
                int z = 10 + outward;
                int height = scene.terrain(8, z);
                assertFalse(style + " bank is dry at z=" + z, scene.water(8, z));
                assertTrue(style + " bank role at z=" + z, scene.role(8, z) == WaterRole.BANK || scene.role(8, z) == WaterRole.SHORE);
                assertTrue(style + " bank between water and natural at z=" + z + ": " + height, height >= 68 && height <= natural.applyAsInt(8, z));
                assertTrue(style + " bank never falls toward the ground at z=" + z, outward == 1 || height >= cut[outward - 2]);
                cut[outward - 1] = height;
                int levee = scene.terrain(8, 6 - outward);
                int ground = natural.applyAsInt(8, 6 - outward);
                assertTrue(style + " levee within the fill limit at z=" + (6 - outward) + ": " + levee,
                        levee >= ground && levee <= ground + settings.deformation().maxFill());
            }
            assertEquals(style + " meets natural at the band edge", natural.applyAsInt(8, 26), cut[15]);
            assertTrue(style + " levee holds the water", scene.terrain(8, 5) >= 69);
            assertEquals(style + " levee meets natural at the band edge", natural.applyAsInt(8, -10), scene.terrain(8, -10));
            assertEquals(style + " leaks", 0, scene.leaks(-16, -16, 32, 32));
            cuts.put(style, cut);
        }
        int[] smooth = cuts.get(IrisBankStyle.SMOOTH);
        int[] linear = cuts.get(IrisBankStyle.LINEAR);
        int[] concave = cuts.get(IrisBankStyle.CONCAVE);
        boolean ordered = false;
        for (int index = 0; index < 16; index++) {
            assertTrue("concave climbs faster than linear at outward " + (index + 1), concave[index] >= linear[index]);
            if (index < 8) {
                assertTrue("smooth eases out of the water at outward " + (index + 1), linear[index] >= smooth[index]);
                ordered |= concave[index] > linear[index] && linear[index] > smooth[index];
            }
        }
        assertTrue(ordered);
        int[] cliff = cuts.get(IrisBankStyle.CLIFF);
        for (int index = 0; index < 8; index++) {
            assertEquals("cliff bench at outward " + (index + 1), 68, cliff[index]);
        }
        assertEquals("cliff wall reaches natural", natural.applyAsInt(8, 22), cliff[11]);
        int[] terraced = cuts.get(IrisBankStyle.TERRACED);
        boolean level = false;
        for (int index = 0; index < 15; index++) {
            if (terraced[index] < natural.applyAsInt(8, 11 + index)) {
                assertEquals("terrace step height at outward " + (index + 1), 0, (terraced[index] - 68) % 3);
            }
            level |= terraced[index] > 68 && terraced[index] == terraced[index + 1];
        }
        assertTrue("terraces hold level steps", level);
        List<IrisBankStyle> styles = List.of(IrisBankStyle.values());
        for (int first = 0; first < styles.size(); first++) {
            for (int second = first + 1; second < styles.size(); second++) {
                assertFalse(styles.get(first) + " and " + styles.get(second) + " cut the same bank",
                        Arrays.equals(cuts.get(styles.get(first)), cuts.get(styles.get(second))));
            }
        }
    }

    @Test
    public void bermContainsPerchedChannel() {
        HydrologySettings settings = settings(new IrisHydrology());
        int maxFill = settings.deformation().maxFill();
        HydrologyTier stream = tier("stream", 1.5f, 0.5f, 0, IrisBankStyle.SMOOTH);
        Reach perchedReach = line(101L, stream, 0L, -32f, 8f, 48f, 8f, (x, z) -> 79);
        IntBinaryOperator slope = (x, z) -> 79 - Math.max(0, z - 8);
        Scene scene = new Scene(settings, slope).reach(perchedReach);
        for (int x = -24; x < 40; x++) {
            assertTrue("channel water at x=" + x, scene.water(x, 9));
            assertFalse("dry downhill column at x=" + x, scene.water(x, 10));
            assertEquals("natural sits below the water at x=" + x, 77, slope.applyAsInt(x, 10));
            assertEquals("berm one block above the water at x=" + x, 79, scene.terrain(x, 10));
            assertEquals(WaterRole.SHORE, scene.role(x, 10));
            assertEquals(perchedReach.id(), scene.feature(x, 10));
            assertEquals(stream, scene.tier(x, 10));
            assertEquals("only the edge column is raised at x=" + x, slope.applyAsInt(x, 11), scene.terrain(x, 11));
        }
        assertEquals(0, scene.leaks(-24, -8, 40, 24));

        Scene steep = new Scene(settings, (x, z) -> z > 9 ? 60 : 80).reach(perchedReach);
        assertEquals("past the fill limit the guard berms to the water itself", 78, steep.terrain(0, 10));
        assertTrue("the guard rises past the fill limit", steep.terrain(0, 10) > 60 + maxFill);
        assertEquals(0, steep.leaks(-24, -8, 40, 24));
        Scene below = new Scene(settings, (x, z) -> z > 9 ? 30 : 80).reach(perchedReach);
        assertEquals("a column under the sea surface is bermed when the water stands above it", 78, below.terrain(0, 10));
    }

    @Test
    public void damRingRaisesOnlyDammedPonds() {
        HydrologySettings settings = settings(new IrisHydrology());
        int maxFill = settings.deformation().maxFill();
        IntBinaryOperator slope = (x, z) -> 100 - Math.floorDiv(z, 2);
        Pond dammed = pond(111L, PondKind.NATURAL, 95, circle(8, 24, 8, 4), 8, 24, 3);
        Scene scene = new Scene(settings, slope).pond(dammed);
        int dams = 0;
        int tall = 0;
        for (int x = -8; x <= 24; x++) {
            for (int z = 8; z <= 40; z++) {
                if (scene.role(x, z) != WaterRole.DAM) {
                    continue;
                }
                dams++;
                assertEquals(dammed.id(), scene.feature(x, z));
                assertEquals("dam crest one block above the level at " + x + "," + z, 95, scene.terrain(x, z));
                if (scene.terrain(x, z) - slope.applyAsInt(x, z) > maxFill) {
                    tall++;
                }
            }
        }
        assertTrue("dam ring columns " + dams, dams > 10);
        assertTrue("the dam rises past the berm limit", tall > 0);
        assertEquals(0, scene.leaks(-8, 8, 24, 40));

        Scene undammed = new Scene(settings, slope).pond(pond(112L, PondKind.NATURAL, 95, circle(8, 24, 8, 4), 8, 24, 0));
        int overCap = 0;
        for (int x = -8; x <= 24; x++) {
            for (int z = 8; z <= 40; z++) {
                assertNotEquals(WaterRole.DAM, undammed.role(x, z));
                overCap += !undammed.water(x, z) && undammed.terrain(x, z) > slope.applyAsInt(x, z) + maxFill ? 1 : 0;
            }
        }
        assertTrue("the guard berms an undammed perched pond past the fill limit", overCap > 0);
        assertEquals(0, undammed.leaks(-8, 8, 24, 40));
    }
}
