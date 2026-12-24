package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.noise.IrisInterpolator;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import art.arcane.volmlib.util.interpolation.InterpolationMethod;
import art.arcane.volmlib.util.interpolation.NoiseBounds;
import art.arcane.volmlib.util.math.M;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Path;

import static art.arcane.iris.generation.runtime.TerrainComplexFixture.FLUID_HEIGHT;
import static art.arcane.iris.generation.runtime.TerrainComplexFixture.link;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class DimensionTerrainContextHeightTest {
    @ClassRule public static final PlatformLeakGuard PLATFORM_GUARD = PlatformLeakGuard.clean();
    private static final IrisInterpolator SHARED = new IrisInterpolator().setFunction(InterpolationMethod.BILINEAR_STARCAST_9).setHorizontalScale(12D);

    @Rule public final TemporaryFolder temporaryFolder = new TemporaryFolder();
    @Rule public final TerrainComplexFixture.Platform platform = new TerrainComplexFixture.Platform();

    @Test
    public void everyGeneratorAddsItsOwnBlendedRange() throws Exception {
        try (TerrainComplexFixture terrain = new TerrainComplexFixture(pack("\"biomeZoom\":0.4"))) {
            DimensionTerrainContext stack = terrain.stack("stacked");
            long seed = terrain.engine().getSeedManager().getHeight() ^ "stacked".hashCode();
            int blended = 0;
            for (int x = -900; x <= 900; x += 23) {
                int z = 311 - x / 3;
                NoiseBounds rolling = bounds(stack, "rolling", x, z);
                NoiseBounds ridged = bounds(stack, "ridged", x, z);
                double expected = FLUID_HEIGHT + M.lerp(rolling.min(), rolling.max(), terrain.noise("rolling", seed, x, z))
                        + M.lerp(ridged.min(), ridged.max(), terrain.noise("ridged", seed, x, z));
                assertEquals(x + "," + z, expected, stack.getNormalTerrainHeight(x, z), 1.0E-9D);
                blended += ridged.max() > 5D && ridged.max() < 85D ? 1 : 0;
            }
            assertTrue("columns on a border: " + blended, blended > 5);
        }
    }

    @Test
    public void aFocusedBiomeIgnoresGeneratorsItDoesNotLink() throws Exception {
        try (TerrainComplexFixture terrain = new TerrainComplexFixture(pack("\"focus\":\"first\""))) {
            DimensionTerrainContext stack = terrain.stack("stacked");
            long seed = terrain.engine().getSeedManager().getHeight() ^ "stacked".hashCode();
            for (int x = -900; x <= 900; x += 41) {
                assertEquals(FLUID_HEIGHT + M.lerp(2D, 42D, terrain.noise("rolling", seed, x, -x)), stack.getNormalTerrainHeight(x, -x), 1.0E-9D);
            }
        }
    }

    // Biomes that sit on land keep their base biome as the final one, so the stack's own biomes can be read back.
    private static NoiseBounds bounds(DimensionTerrainContext stack, String generator, int x, int z) {
        return SHARED.interpolateBounds(x, z, (sampleX, sampleZ) -> {
            IrisBiome biome = stack.getBiome(sampleX, sampleZ);
            return new NoiseBounds(biome.getGenLinkMin(generator), biome.getGenLinkMax(generator));
        });
    }

    private Path pack(String options) throws Exception {
        Path pack = temporaryFolder.newFolder().toPath();
        TerrainComplexFixture.dimension(pack, "{\"regions\":[\"land\"],\"landChance\":1,\"carvingEnabled\":false}");
        TerrainComplexFixture.dimension(pack, "stacked", "{\"regions\":[\"land\"],\"landChance\":1,\"carvingEnabled\":false,"
                + options + "}");
        TerrainComplexFixture.region(pack, "land", "{\"landBiomes\":[\"first\",\"second\"]}");
        TerrainComplexFixture.biome(pack, "first", "[" + link("rolling", 2, 42) + "]", "");
        TerrainComplexFixture.biome(pack, "second", "[" + link("rolling", 6, 9) + "," + link("ridged", 4, 90) + "]", "");
        String shared = "{\"interpolator\":{\"function\":\"BILINEAR_STARCAST_9\",\"horizontalScale\":12},";
        TerrainComplexFixture.generator(pack, "rolling", shared + "\"seed\":3,\"composite\":[{\"style\":{\"style\":\"SIMPLEX\",\"zoom\":1.5},\"seed\":71}]}");
        TerrainComplexFixture.generator(pack, "ridged", shared + "\"seed\":9,\"composite\":[{\"style\":{\"style\":\"CLOUDS\",\"zoom\":0.4},\"seed\":1205}]}");
        return pack;
    }
}
