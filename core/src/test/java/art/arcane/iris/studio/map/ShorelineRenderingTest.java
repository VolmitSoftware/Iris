package art.arcane.iris.studio.map;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Executors;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertNotEquals;

public class ShorelineRenderingTest {
    @Test
    public void sandAtWaterLevelStaysDryAndShallowWaterStillBlends() {
        var tile = new TerrainTile(0, 0, 0);
        var sampling = new TerrainSampling((grid, row, heights, colors) -> {
            Arrays.fill(heights, 4);
            Arrays.fill(colors, 0xD9CC91);
        }, 0, 8, 4);
        var layer = TerrainLayer.of(NoiseTerrain.sample(sampling, tile.grid()), 0);
        var layers = List.of(new HoledLayer(tile, layer, List.of()));
        try (var workers = Executors.newSingleThreadExecutor()) {
            for (double yaw : new double[]{0.31, 0.76, 1.85}) {
                var camera = new OrbitCamera(yaw, 0.55, 15, Vec3.ZERO);
                int[][] frames = new int[3][];
                int frame = 0;
                for (double level : new double[]{Double.NaN, 4, 5}) {
                    var scene = new NoiseTerrainScene(layers, new Vec3(64, 5, 64), 0, 8, level, workers, 1);
                    var image = NoiseTerrainRenderer.render(scene, camera, 200, 160, 0).patches().getFirst().image();
                    frames[frame++] = image.getRGB(0, 0, 200, 160, null, 0, 200);
                }
                assertArrayEquals(frames[0], frames[1]);
                assertNotEquals(frames[0][16000], frames[2][16000]);
            }
        }
    }
}
