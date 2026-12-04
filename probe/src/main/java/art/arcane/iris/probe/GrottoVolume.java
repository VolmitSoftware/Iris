package art.arcane.iris.probe;


import art.arcane.iris.generation.decoration.IrisProceduralBlocks;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.hunk.Hunk;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** The blocks around a grotto, captured chunk by chunk as packed kind and colour cells. */
final class GrottoVolume {
    static final int LEVELS = 110;
    static final int WATER_COLOR = 0x2f62c8;

    final int bottom;
    final Map<Long, int[]> colors = new ConcurrentHashMap<>();
    final Map<Integer, String> names = new ConcurrentHashMap<>();

    GrottoVolume(int bottom) {
        this.bottom = bottom;
    }

    void capture(long chunk, Hunk<NativeBlockState> blocks) {
        int[] cells = new int[16 * 16 * LEVELS];
        for (int level = 0; level < LEVELS; level++) {
            for (int lz = 0; lz < 16; lz++) {
                for (int lx = 0; lx < 16; lx++) {
                    NativeBlockState state = bottom + level < blocks.getHeight() ? blocks.get(lx, bottom + level, lz) : null;
                    cells[level << 8 | lz << 4 | lx] = code(state);
                    if ((cells[level << 8 | lz << 4 | lx] >>> 24) == 0xFF) {
                        names.putIfAbsent(cells[level << 8 | lz << 4 | lx], IrisProceduralBlocks.materialKey(state));
                    }
                }
            }
        }
        colors.put(chunk, cells);
    }

    int at(int x, int y, int z) {
        int level = y - bottom;
        if (level < 0 || level >= LEVELS) {
            return y < bottom ? 0xFF888888 : 0;
        }
        int[] cells = colors.get(key(x >> 4, z >> 4));
        return cells == null ? -1 : cells[level << 8 | (z & 15) << 4 | (x & 15)];
    }

    String name(int x, int y, int z) {
        int cell = at(x, y, z);
        return (cell >>> 24) == 0xFF ? names.getOrDefault(cell, "?") : "kind" + (cell >>> 24);
    }

    boolean water(int x, int y, int z) {
        int cell = at(x, y, z);
        return cell != -1 && (cell >>> 24) == 2;
    }

    boolean open(int x, int y, int z) {
        int cell = at(x, y, z);
        return cell != -1 && (cell >>> 24) == 0;
    }

    boolean solid(int x, int y, int z) {
        int cell = at(x, y, z);
        return cell != -1 && (cell >>> 24) == 0xFF;
    }

    boolean known(int x, int y, int z) {
        return at(x, y, z) != -1;
    }

    static int code(NativeBlockState state) {
        if (state == null || state.isAir()) {
            return 0;
        }
        String key = IrisProceduralBlocks.materialKey(state);
        if (key.contains("water") || state.key().contains("waterlogged=true") || key.contains("seagrass") || key.contains("kelp")) {
            return 2 << 24 | WATER_COLOR;
        }
        if (key.contains("lava")) {
            return 3 << 24 | 0xe06010;
        }
        if (key.contains("pointed_dripstone")) {
            return 4 << 24 | 0x907860;
        }
        if (!state.isSolid() || key.contains("leaves")) {
            return key.contains("leaves") ? 4 << 24 | 0x2f6a22 : 0;
        }
        int rgb;
        if (key.contains("grass_block") || key.contains("moss")) {
            rgb = 0x5f9f3f;
        } else if (key.contains("sand")) {
            rgb = 0xd8cc90;
        } else if (key.contains("gravel")) {
            rgb = 0x908880;
        } else if (key.contains("mud") || key.contains("clay")) {
            rgb = 0x706860;
        } else if (key.contains("dirt") || key.contains("podzol") || key.contains("mycelium")) {
            rgb = 0x806040;
        } else if (key.contains("log") || key.contains("wood")) {
            rgb = 0x604020;
        } else if (key.contains("snow") || key.contains("ice")) {
            rgb = 0xe8eef8;
        } else if (key.contains("deepslate") || key.contains("tuff")) {
            rgb = 0x5c5c62;
        } else if (key.contains("stone") || key.contains("andesite") || key.contains("diorite") || key.contains("granite")) {
            rgb = 0x8a8a8a;
        } else {
            rgb = 0x9a8a6a;
        }
        return 0xFF << 24 | rgb;
    }

    static long key(int x, int z) {
        return ((long) x << 32) | (z & 0xFFFFFFFFL);
    }
}
