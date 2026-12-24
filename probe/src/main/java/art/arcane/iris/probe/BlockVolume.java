package art.arcane.iris.probe;

import art.arcane.iris.generation.decoration.IrisProceduralBlocks;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.hunk.Hunk;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/** Generated chunks at full height, reduced to what a block is and how to draw it. */
final class BlockVolume {
    static final int UNKNOWN = -1;
    static final int OPEN = 0;
    static final int WATER = 2;
    static final int LAVA = 3;
    static final int THIN = 4;
    static final int FALLING = 5;
    static final int SOLID = 6;
    static final int FALLING_LAVA = 7;
    static final int WATER_COLOR = 0x2f62c8;
    private static final int ROCK_BELOW = SOLID << 24 | 0x888888;

    private final int height;
    private final Map<Long, short[]> chunks = new ConcurrentHashMap<>();
    private final Map<String, Short> known = new ConcurrentHashMap<>();
    private final List<String> names = new CopyOnWriteArrayList<>();
    private final List<Integer> codes = new CopyOnWriteArrayList<>();

    BlockVolume(int height) {
        this.height = height;
    }

    int height() {
        return height;
    }

    void capture(long chunk, Hunk<NativeBlockState> blocks) {
        short[] cells = new short[256 * height];
        for (int y = 0; y < height; y++) {
            for (int lz = 0; lz < 16; lz++) {
                for (int lx = 0; lx < 16; lx++) {
                    NativeBlockState state = blocks.get(lx, y, lz);
                    String key = state == null || state.isAir() ? "air" : state.key();
                    Short index = known.get(key);
                    cells[y << 8 | lz << 4 | lx] = index == null ? register(key, state) : index;
                }
            }
        }
        chunks.put(chunk, cells);
    }

    private synchronized short register(String key, NativeBlockState state) {
        Short index = known.get(key);
        if (index == null) {
            index = (short) names.size();
            names.add(key);
            codes.add(key.equals("air") ? 0 : code(state));
            known.put(key, index);
        }
        return index;
    }

    static long key(int x, int z) {
        return ((long) x << 32) | (z & 0xFFFFFFFFL);
    }

    /** What the block is in the top byte and its colour below, or {@link #UNKNOWN} outside the captured chunks. */
    int at(int x, int y, int z) {
        if (y < 0 || y >= height) {
            return y < 0 ? ROCK_BELOW : 0;
        }
        short[] cells = chunks.get(key(x >> 4, z >> 4));
        return cells == null ? UNKNOWN : codes.get(cells[y << 8 | (z & 15) << 4 | (x & 15)]);
    }

    String name(int x, int y, int z) {
        short[] cells = chunks.get(key(x >> 4, z >> 4));
        return cells == null || y < 0 || y >= height ? "unknown" : names.get(cells[y << 8 | (z & 15) << 4 | (x & 15)]).replaceFirst("\\[.*", "").replace("minecraft:", "");
    }

    int kind(int x, int y, int z) {
        int cell = at(x, y, z);
        return cell == UNKNOWN ? UNKNOWN : cell >>> 24;
    }

    boolean still(int x, int y, int z) {
        return kind(x, y, z) == WATER;
    }

    boolean water(int x, int y, int z) {
        int kind = kind(x, y, z);
        return kind == WATER || kind == FALLING;
    }

    boolean open(int x, int y, int z) {
        return kind(x, y, z) == OPEN;
    }

    boolean solid(int x, int y, int z) {
        return kind(x, y, z) == SOLID;
    }

    boolean known(int x, int z) {
        return chunks.containsKey(key(x >> 4, z >> 4));
    }

    private static int code(NativeBlockState state) {
        String key = IrisProceduralBlocks.materialKey(state);
        boolean falling = state.key().contains("level=") && !state.key().contains("level=0");
        if (key.equals("minecraft:water") || key.equals("water")) {
            return falling ? FALLING << 24 | 0x7fb0ff : WATER << 24 | WATER_COLOR;
        }
        if (state.key().contains("waterlogged=true") || key.contains("seagrass") || key.contains("kelp") || key.contains("bubble_column")) {
            return WATER << 24 | WATER_COLOR;
        }
        if (key.contains("lava")) {
            return falling ? FALLING_LAVA << 24 | 0xf09030 : LAVA << 24 | 0xe06010;
        }
        if (key.contains("leaves")) {
            return THIN << 24 | 0x2f6a22;
        }
        if (!state.isSolid()) {
            return THIN << 24 | 0x6a9a50;
        }
        return (key.contains("dripstone") && key.contains("pointed") ? THIN : SOLID) << 24 | rock(key);
    }

    private static int rock(String key) {
        if (key.contains("grass_block") || key.contains("moss")) {
            return 0x5f9f3f;
        }
        if (key.contains("sand")) {
            return 0xd8cc90;
        }
        if (key.contains("gravel")) {
            return 0x908880;
        }
        if (key.contains("mud") || key.contains("clay")) {
            return 0x706860;
        }
        if (key.contains("dirt") || key.contains("podzol") || key.contains("mycelium")) {
            return 0x806040;
        }
        if (key.contains("log") || key.contains("wood") || key.contains("planks")) {
            return 0x604020;
        }
        if (key.contains("snow") || key.contains("ice")) {
            return 0xe8eef8;
        }
        if (key.contains("deepslate") || key.contains("tuff")) {
            return 0x5c5c62;
        }
        if (key.contains("stone") || key.contains("andesite") || key.contains("diorite") || key.contains("granite")) {
            return 0x8a8a8a;
        }
        return 0x9a8a6a;
    }
}
