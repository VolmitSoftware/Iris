package art.arcane.iris.generation.stage;

import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.decoration.IrisProceduralBlocks;
import art.arcane.iris.generation.hydrology.grid.CellHash;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.hunk.Hunk;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;

import java.util.ArrayList;
import java.util.List;

/** Trace a connected fissure under a painted ice shelf. Keep a rock shell inside the chunk. */
final class IceCrevasses {
    private static final int[] DX = {1, -1, 0, 0};
    private static final int[] DZ = {0, 0, 1, -1};
    private final IntOpenHashSet floors = new IntOpenHashSet();
    private final List<Site> sites = new ArrayList<>();
    private final long seed;

    IceCrevasses(long seed, int chunkX, int chunkZ) {
        this.seed = CellHash.mix(seed, 0x494345L, chunkX, chunkZ);
    }

    @FunctionalInterface
    interface Protected {
        boolean at(int x, int y, int z);
    }

    private record Site(int x, int y, int z, NativeBlockState cap, long hash) {}

    private static int index(int x, int y, int z) {
        return y << 8 | z << 4 | x;
    }

    void floor(int x, int y, int z, NativeBlockState state, double chance) {
        if (state == null || x < 1 || x > 14 || z < 1 || z > 14 || y < 12) return;
        switch (IrisProceduralBlocks.materialKey(state)) {
            case "minecraft:brittle_ice" -> {
                long hash = CellHash.mix(seed, y, x, z);
                if (CellHash.unit(hash) < chance) sites.add(new Site(x, y, z, state, hash));
            }
            case "minecraft:ice", "minecraft:packed_ice", "minecraft:blue_ice", "minecraft:snow_block" -> {}
            default -> { return; }
        }
        floors.add(index(x, y, z));
    }

    void carve(Hunk<NativeBlockState> blocks, NativeBlockState air, NativeBlockState water, Protected guard) {
        for (Site site : sites) {
            int depth = 6 + Math.floorMod(site.hash, 5);
            int waterline = site.y - depth + 3 + (int) ((site.hash >>> 8) % 3);
            int bottom = site.y - depth;
            double angle = CellHash.unit(CellHash.mix(site.hash, 1, site.x, site.z)) * Math.PI;
            double cos = Math.cos(angle), sin = Math.sin(angle);
            double length = 4 + ((site.hash >>> 12) & 3);
            double width = 1.2 + ((site.hash >>> 16) & 3) * .32;
            int[] cells = new int[256];
            int size = 0;
            boolean[] seen = new boolean[256];
            int start = site.z << 4 | site.x;
            if (!sealed(blocks, guard, site.x, site.y, site.z, bottom)) continue;
            cells[size++] = start;
            seen[start] = true;
            for (int i = 0; i < size; i++) {
                for (int direction = 0; direction < 4; direction++) {
                    int x = (cells[i] & 15) + DX[direction];
                    int z = (cells[i] >> 4) + DZ[direction];
                    int column = z << 4 | x;
                    if (seen[column]) continue;
                    seen[column] = true;
                    if (!floors.contains(index(x, site.y, z))) continue;
                    double u = (x - site.x) * cos + (z - site.z) * sin;
                    double v = (z - site.z) * cos - (x - site.x) * sin;
                    double bend = .86 * Math.sin(u * .62);
                    double edge = CellHash.unit(CellHash.mix(site.hash, 2, x, z));
                    if (Math.abs(u) > length || Math.abs(v - bend) > width + edge - .55 * Math.abs(u) / length) continue;
                    if (sealed(blocks, guard, x, site.y, z, bottom)) cells[size++] = column;
                }
            }
            if (size < 6) continue;
            for (int i = 0; i < size; i++) {
                int x = cells[i] & 15, z = cells[i] >> 4;
                blocks.setRaw(x, site.y, z, site.cap);
                for (int y = site.y - 1; y >= bottom; y--) {
                    blocks.setRaw(x, y, z, y > waterline ? air : water);
                }
            }
        }
    }

    private static boolean sealed(Hunk<NativeBlockState> blocks, Protected guard, int x, int top, int z, int bottom) {
        if (guard.at(x, top, z) || !B.isSolid(blocks.getRaw(x, bottom - 1, z))) return false;
        for (int y = top - 1; y >= bottom; y--) {
            NativeBlockState rock = blocks.getRaw(x, y, z);
            if (!B.isSolid(rock) || B.isOre(rock) || guard.at(x, y, z)) return false;
            for (int side = 0; side < 4; side++) {
                if (!B.isSolid(blocks.getRaw(x + DX[side], y, z + DZ[side]))) return false;
            }
        }
        return true;
    }
}
