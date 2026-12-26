package art.arcane.iris.generation.datapack.density;

import art.arcane.iris.generation.datapack.height.Heights;
import art.arcane.iris.generation.datapack.noise.Volume;
import art.arcane.iris.generation.datapack.noise.WorldNoise;
import art.arcane.iris.generation.datapack.pack.Json;
import art.arcane.iris.generation.datapack.pack.PackStack;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;

public final class DomainWarpTest {
    private static String slope(String axis, int from, int to, int fromValue, int toValue) {
        return "{\"type\": \"gradient\", \"axis\": \"%s\", \"from_coordinate\": %d, \"to_coordinate\": %d, \"from_value\": %d, \"to_value\": %d}"
                .formatted(axis, from, to, fromValue, toValue);
    }

    /** Offsets of up to a million blocks times {@code factor}, away from each other. */
    private static void compare(int factor) {
        String offset = "{\"type\": \"mul\", \"left\": %s, \"right\": " + factor + "}";
        Json warp = Json.parse("{\"type\": \"domain_warp\", \"input\": {\"type\": \"add\", \"left\": %s, \"right\": %s}, \"offset_x\": %s, \"offset_z\": %s}"
                .formatted(slope("x", -2000000000, 2000000000, -1000, 1000), slope("z", -2000000000, 2000000000, 500, -500),
                        offset.formatted(slope("y", 0, 7, -1000000, 1000000)), offset.formatted(slope("y", 0, 7, 1000000, -1000000))));
        PackStack files = new PackStack(List.of());
        DensityCompiler compiler = new DensityCompiler(files, new WorldNoise(files, 1L, false), new Heights(0, 8, 0));
        int step = compiler.compile(compiler.parse(warp));
        DensityEvaluator evaluator = new DensityEvaluator(compiler.finish(), true);
        Volume volume = Volume.blocks(4, 8, 4, 16, 0, -32);
        float[] filled = new float[volume.size()];
        evaluator.fill(step, filled, volume);
        for (int x = 0; x < 4; x++) {
            for (int z = 0; z < 4; z++) {
                for (int y = 0; y < 8; y++) {
                    assertEquals(evaluator.value(step, volume.blockX(x), volume.blockY(y), volume.blockZ(z)), filled[volume.index(x, y, z)], 0F);
                }
            }
        }
    }

    @Test
    public void blocksCanLieFarApart() {
        compare(1);
    }

    @Test
    public void theBoxAroundThemCanBeTooLargeToCount() {
        compare(2000);
    }
}
