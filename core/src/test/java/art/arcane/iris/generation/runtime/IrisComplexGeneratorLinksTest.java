package art.arcane.iris.generation.runtime;

import art.arcane.iris.testsupport.PlatformLeakGuard;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Path;
import java.util.SplittableRandom;

import static art.arcane.iris.generation.runtime.TerrainComplexFixture.FLUID_HEIGHT;
import static art.arcane.iris.generation.runtime.TerrainComplexFixture.link;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

public class IrisComplexGeneratorLinksTest {
    @ClassRule public static final PlatformLeakGuard PLATFORM_GUARD = PlatformLeakGuard.clean();
    private static final String SHARED = "{\"function\":\"BILINEAR_STARCAST_9\",\"horizontalScale\":12}";
    private static final String ZERO = "{\"interpolator\":" + SHARED + ",\"composite\":[]}";
    private static final String ONE = "{\"interpolator\":" + SHARED + ",\"composite\":[{\"enabled\":false,\"offsetY\":1}]}";

    @Rule public final TemporaryFolder temporaryFolder = new TemporaryFolder();
    @Rule public final TerrainComplexFixture.Platform platform = new TerrainComplexFixture.Platform();

    @Test
    public void aBiomeFollowsOnlyTheGeneratorItLinks() throws Exception {
        Path pack = pack("[" + link("rolling", 2, 42) + "]", "[" + link("ridged", 0, 90) + "]");

        try (TerrainComplexFixture terrain = new TerrainComplexFixture(pack, "first")) {
            for (int column = 0; column < 400; column++) {
                int x = column * 37 - 7000;
                int z = 4100 - column * 53;
                assertEquals(FLUID_HEIGHT + 2D + 40D * terrain.noise("rolling", x, z), terrain.height(x, z), 1.0E-9D);
            }
        }
    }

    @Test
    public void linksThatShareAnInterpolatorAddTheirOwnShapes() throws Exception {
        Path pack = pack("[" + link("rolling", 2, 42) + "," + link("ridged", -5, 15) + "]", "[" + link("ridged", 0, 90) + "]");

        try (TerrainComplexFixture terrain = new TerrainComplexFixture(pack, "first")) {
            for (int column = 0; column < 400; column++) {
                int x = column * 37 - 7000;
                int z = 4100 - column * 53;
                double expected = FLUID_HEIGHT + 2D + 40D * terrain.noise("rolling", x, z)
                        - 5D + 20D * terrain.noise("ridged", x, z);
                assertEquals(expected, terrain.height(x, z), 1.0E-9D);
            }
        }
    }

    @Test
    public void aBorderBetweenTwoGeneratorsRampsFromOneToTheOther() throws Exception {
        Path pack = pack("[" + link("high", 0, 40) + "]", "[" + link("other-high", 0, 100) + "]");
        TerrainComplexFixture.generator(pack, "high", ONE);
        TerrainComplexFixture.generator(pack, "other-high", ONE);

        try (TerrainComplexFixture terrain = new TerrainComplexFixture(pack)) {
            int between = 0;
            int low = 0;
            int high = 0;
            for (int z = -600; z <= 600; z += 100) {
                double previous = Double.NaN;
                for (int x = -1500; x <= 1500; x++) {
                    double height = terrain.height(x, z) - FLUID_HEIGHT;
                    assertTrue("height " + height + " at " + x + "," + z, height >= 40D - 1.0E-9D && height <= 100D + 1.0E-9D);
                    if (!Double.isNaN(previous)) {
                        assertTrue("step " + (height - previous) + " at " + x + "," + z, Math.abs(height - previous) < 8D);
                    }
                    low += height < 40.001D ? 1 : 0;
                    high += height > 99.999D ? 1 : 0;
                    between += height > 45D && height < 95D ? 1 : 0;
                    previous = height;
                }
            }
            assertTrue(low + "," + between + "," + high, low > 100 && high > 100 && between > 100);
        }
    }

    @Test
    public void aGeneratorOutOfReachChangesNothingBitForBit() throws Exception {
        Path plain = pack("[" + link("rolling", 2, 42) + "]", "[" + link("rolling", 10, 60) + "]");
        Path extended = pack("[" + link("rolling", 2, 42) + "]", "[" + link("rolling", 10, 60) + "," + link("ridged", 0, 90) + "]");
        TerrainComplexFixture.biome(extended, "unused", "[" + link("unused", 0, 200) + "]", "");
        TerrainComplexFixture.generator(extended, "unused", ONE);

        try (TerrainComplexFixture first = new TerrainComplexFixture(plain);
             TerrainComplexFixture second = new TerrainComplexFixture(extended)) {
            SplittableRandom random = new SplittableRandom(0xFACEL);
            int untouched = 0;
            int changed = 0;
            for (int column = 0; column < 3000; column++) {
                int x = random.nextInt(-3000, 3000);
                int z = random.nextInt(-3000, 3000);
                if (inReach(first, "second", x, z)) {
                    changed += first.height(x, z) == second.height(x, z) ? 0 : 1;
                    continue;
                }
                untouched++;
                assertEquals("column " + x + "," + z, Double.doubleToRawLongBits(first.height(x, z)),
                        Double.doubleToRawLongBits(second.height(x, z)));
            }
            assertTrue(untouched + "," + changed, untouched > 300 && changed > 300);
        }
    }

    @Test
    public void copiesOfOneGeneratorFileKeepTheirOwnRanges() throws Exception {
        Path pack = pack("[" + link("high", 0, 40) + "]", "[" + link("copy", 0, 100) + "]");
        TerrainComplexFixture.generator(pack, "high", ONE);
        TerrainComplexFixture.generator(pack, "copy", ONE);

        try (TerrainComplexFixture first = new TerrainComplexFixture(pack, "first");
             TerrainComplexFixture second = new TerrainComplexFixture(pack, "second")) {
            assertEquals(FLUID_HEIGHT + 40D, first.height(5, 9), 0D);
            assertEquals(FLUID_HEIGHT + 100D, second.height(5, 9), 0D);
        }
    }

    @Test
    public void aFlatRangeNeedsNoNoise() throws Exception {
        Path pack = pack("[" + link("low", 12, 12) + "]", "[" + link("ridged", 0, 90) + "]");
        TerrainComplexFixture.generator(pack, "low", ZERO);

        try (TerrainComplexFixture terrain = new TerrainComplexFixture(pack, "first")) {
            assertEquals(FLUID_HEIGHT + 12D, terrain.height(-31, 77), 0D);
            assertNotEquals(0D, terrain.noise("ridged", -31, 77), 0D);
        }
    }

    private static boolean inReach(TerrainComplexFixture terrain, String biome, int x, int z) {
        for (int offsetX = -48; offsetX <= 48; offsetX += 4) {
            for (int offsetZ = -48; offsetZ <= 48; offsetZ += 4) {
                if (terrain.baseBiome(x + offsetX, z + offsetZ).getLoadKey().equals(biome)) {
                    return true;
                }
            }
        }
        return false;
    }

    private Path pack(String first, String second) throws Exception {
        Path pack = temporaryFolder.newFolder().toPath();
        TerrainComplexFixture.dimension(pack, "{\"regions\":[\"land\"],\"landChance\":1,\"biomeZoom\":3,\"carvingEnabled\":false}");
        TerrainComplexFixture.region(pack, "land", "{\"landBiomes\":[\"first\",\"second\"]}");
        TerrainComplexFixture.biome(pack, "first", first, "");
        TerrainComplexFixture.biome(pack, "second", second, "");
        TerrainComplexFixture.generator(pack, "rolling", "{\"interpolator\":" + SHARED
                + ",\"seed\":3,\"composite\":[{\"style\":{\"style\":\"SIMPLEX\",\"zoom\":1.5},\"seed\":71}]}");
        TerrainComplexFixture.generator(pack, "ridged", "{\"interpolator\":" + SHARED
                + ",\"seed\":9,\"composite\":[{\"style\":{\"style\":\"CLOUDS\",\"zoom\":0.4},\"seed\":1205}]}");
        return pack;
    }
}
