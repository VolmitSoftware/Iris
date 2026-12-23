package art.arcane.iris.probe.cave.view;

import java.util.Arrays;

/** Block light and daylight flooded through the open cells, losing one level a block, each cell tinted by the source that reached it. */
final class CaveLight {
    static final int FULL = 15;
    private static final int DAYLIGHT = -1;
    private static final float[] DAYLIGHT_COLOUR = {0.82F, 0.92F, 1F};

    private final CaveScene scene;
    private final byte[] levels;
    private final int[] sources;
    private int[] queue = new int[1 << 16];

    CaveLight(CaveScene scene) {
        this.scene = scene;
        levels = new byte[scene.cells.length];
        sources = new int[scene.cells.length];
        daylight();
        for (int index = 0; index < levels.length; index++) {
            int light = scene.looks[scene.cells[index]].block.light();
            if (light > levels[index]) {
                levels[index] = (byte) light;
                sources[index] = scene.cells[index];
            }
        }
        flood();
    }

    int level(int index) {
        return levels[index];
    }

    float[] colour(int index) {
        return sources[index] == DAYLIGHT ? DAYLIGHT_COLOUR : scene.looks[sources[index]].glow;
    }

    private void daylight() {
        int layer = scene.width * scene.width;
        for (int column = 0; column < layer; column++) {
            for (int index = column + (scene.height - 1) * layer; index >= 0 && !scene.opaque(index); index -= layer) {
                levels[index] = FULL;
                sources[index] = DAYLIGHT;
            }
        }
    }

    private void flood() {
        int layer = scene.width * scene.width;
        for (int level = FULL; level > 1; level--) {
            int queued = 0;
            for (int index = 0; index < levels.length; index++) {
                if (levels[index] == level) {
                    if (queued == queue.length) {
                        queue = Arrays.copyOf(queue, queued * 2);
                    }
                    queue[queued++] = index;
                }
            }
            for (int next = 0; next < queued; next++) {
                int index = queue[next];
                int x = index % scene.width;
                int z = index / scene.width % scene.width;
                int y = index / layer;
                for (int[] step : CaveScene.STEPS) {
                    if (!scene.volume.inside(x + step[0], y + step[1], z + step[2])) {
                        continue;
                    }
                    int neighbour = index + step[0] + step[2] * scene.width + step[1] * layer;
                    if (levels[neighbour] < level - 1 && !scene.opaque(neighbour)) {
                        levels[neighbour] = (byte) (level - 1);
                        sources[neighbour] = sources[index];
                    }
                }
            }
        }
    }
}
