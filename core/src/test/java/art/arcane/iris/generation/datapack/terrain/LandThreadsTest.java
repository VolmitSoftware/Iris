package art.arcane.iris.generation.datapack.terrain;

import art.arcane.iris.generation.datapack.pack.DataFile;
import art.arcane.iris.generation.datapack.pack.DataFiles;
import art.arcane.iris.generation.datapack.pack.FixedNames;
import art.arcane.iris.generation.datapack.pack.PackFiles;
import art.arcane.iris.generation.datapack.pack.PackFormat;
import art.arcane.iris.generation.datapack.pack.PackStack;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertTrue;

/** One dimension, many threads that each make a generator of their own. */
public final class LandThreadsTest {
    private static final int THREADS = 16;

    /** The files of a pack, which nobody may read any more once they are closed. */
    private static final class Closable implements DataFiles {
        private final DataFiles files;
        private boolean closed;

        private Closable(DataFiles files) {
            this.files = files;
        }

        private DataFiles open() {
            if (closed) {
                throw new IllegalStateException("read after the dimension was loaded");
            }
            return files;
        }

        @Override
        public DataFile find(String registry, String id) {
            return open().find(registry, id);
        }

        @Override
        public Set<String> ids(String registry) {
            return open().ids(registry);
        }

        @Override
        public Set<String> tag(String registry, String id) {
            return open().tag(registry, id);
        }

        @Override
        public boolean isTagged(String registry, String tag, String entry) {
            return open().isTagged(registry, tag, entry);
        }
    }

    private static void put(Map<String, byte[]> files, String path, String text) {
        files.put("data/" + path + ".json", text.getBytes(StandardCharsets.UTF_8));
    }

    private static DataFiles hills() {
        Map<String, byte[]> files = new TreeMap<>();
        put(files, "t/worldgen/biome/one", "{\"has_precipitation\": false, \"temperature\": 0.8, \"downfall\": 0, \"carvers\": []}");
        for (String noise : FixedNames.noises()) {
            put(files, noise.replace(":", "/worldgen/noise/"), "{\"base_octave\": -4}");
        }
        put(files, "minecraft/worldgen/noise/hills", "{\"base_octave\": -4}");
        for (String tag : FixedNames.blockTags(PackFormat.CURRENT)) {
            put(files, tag.replace(":", "/tags/block/"), "{\"values\": []}");
        }
        put(files, "t/dimension/d", """
                {"type": {"min_y": 0, "height": 64}, "generator": {"type": "noise", "biome_source": {"type": "fixed", "biome": "t:one"}, "settings": {
                 "noise": {"min_y": 0, "height": 64}, "sea_level": 32, "legacy_random_source": false, "default_fluid": "water",
                 "material_rule": {"type": "block", "result_state": "stone"},
                 "aquifers": {"barrier": 0, "fluid_level_floodedness": 0.5, "fluid_level_spread": 0, "lava": 0, "exclusion": 0, "surface_level": 32},
                 "noise_router": {"temperature": 0, "vegetation": 0, "continents": 0, "erosion": 0, "depth": 0, "ridges": 0, "chunk_surface_level": 32,
                  "final_density": {"type": "add", "left": {"type": "noise", "noise": "hills", "xz_scale": 1, "y_scale": 1},
                   "right": {"type": "gradient", "axis": "y", "from_coordinate": 0, "to_coordinate": 64, "from_value": 1, "to_value": -1}}}}}}""");
        return new PackStack(List.of(PackFiles.of("hills", PackFormat.CURRENT, files)));
    }

    private static int[] blocks(LandDimension land) {
        return land.generator().chunk(3, -2).blocks().clone();
    }

    @Test
    public void aGeneratorNeedsNothingFromTheFiles() {
        Closable files = new Closable(hills());
        LandDimension land = LandDimension.load(files, "t:d", LandDimension.NORMAL, 5L);
        files.closed = true;
        int[] blocks = blocks(land);
        Set<Integer> kinds = new HashSet<>();
        for (int block : blocks) {
            kinds.add(block);
        }
        assertTrue("hills with water: " + kinds, kinds.size() >= 3);
    }

    @Test
    public void allThreadsGetTheSameLand() throws Exception {
        int[] alone = blocks(LandDimension.load(hills(), "t:d", LandDimension.NORMAL, 5L));
        try (ExecutorService threads = Executors.newFixedThreadPool(THREADS)) {
            for (int round = 0; round < 20; round++) {
                LandDimension land = LandDimension.load(hills(), "t:d", LandDimension.NORMAL, 5L);
                CyclicBarrier together = new CyclicBarrier(THREADS);
                List<Future<int[]>> all = new ArrayList<>();
                for (int thread = 0; thread < THREADS; thread++) {
                    all.add(threads.submit(() -> {
                        together.await();
                        return blocks(land);
                    }));
                }
                for (Future<int[]> one : all) {
                    assertArrayEquals(alone, one.get());
                }
            }
        }
    }
}
