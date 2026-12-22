package art.arcane.iris.generation.hydrology.underground;

import art.arcane.iris.generation.hydrology.cave.HydrologyCaveAction;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveCell;
import art.arcane.iris.generation.hydrology.grid.CellHash;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.hydrology.raster.ChunkWaterRaster;
import art.arcane.iris.generation.hydrology.raster.WaterRole;
import art.arcane.iris.generation.mantle.MantleWriter;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.function.Supplier;

import static art.arcane.iris.generation.hydrology.underground.CaveVoxel.*;

/** Small streams in existing caves. Plan against the original rock before publishing any source. */
public final class CaveRunoff {
    private static final int[] DX = {1, 0, -1, 0};
    private static final int[] DZ = {0, 1, 0, -1};
    private static final long INLET = 0x494e4c4554L;

    private CaveRunoff() {}

    @FunctionalInterface
    interface Fluid {
        String at(CarvedTerrain terrain, int x, int y, int z);
    }

    private record Bed(int x, int y, int z) {
        boolean supported(CarvedTerrain terrain) {
            if (y < 2 || y > terrain.surface(x, z) - 6 || terrain.voxel(x, y, z) != SOLID
                    || terrain.voxel(x, y - 1, z) != SOLID || terrain.voxel(x, y + 1, z) != AIR
                    || terrain.voxel(x, y + 2, z) != AIR) return false;
            for (int i = 0; i < 4; i++) {
                if (terrain.voxel(x + DX[i], y, z + DZ[i]) == FOREIGN) return false;
            }
            return true;
        }
    }

    static boolean stream(CarvedTerrain terrain, MantleWriter writer, int x, int y, int z, long seed,
                          int radius, Fluid fluid) {
        Bed start = new Bed(x, y, z);
        if (radius < 5 || !start.supported(terrain)) return false;
        String key = fluid.at(terrain, x, y, z);
        long site = CellHash.mix(seed, 0x424544L + y, x, z);
        var path = new ArrayList<Bed>();
        path.add(start);
        int heading = (int) site & 3;
        for (int step = 0; step < radius * 2; step++) {
            Bed last = path.getLast();
            Bed next = null;
            double best = -1;
            int direction = heading;
            for (int side = 0; side < 4; side++) {
                if (side == (heading + 2) % 4 && step != 0) continue;
                int nx = last.x + DX[side], nz = last.z + DZ[side];
                if (Math.max(Math.abs(nx - x), Math.abs(nz - z)) > radius) continue;
                int ny = last.y;
                while (ny > last.y - 3 && terrain.voxel(nx, ny, nz) == AIR) ny--;
                Bed bed = new Bed(nx, ny, nz);
                if (path.contains(bed) || !bed.supported(terrain) || !key.equals(fluid.at(terrain, nx, ny, nz))) continue;
                double score = CellHash.unit(CellHash.mix(site, step, nx, nz))
                        + (heading == side ? .58 : 0) + (last.y - ny) * .21;
                if (score > best) {
                    best = score;
                    next = bed;
                    direction = side;
                }
            }
            if (next == null) break;
            path.add(next);
            heading = direction;
        }
        if (path.size() < 6 || terrain.structureNear(x, y, z)) return false;

        // Widen the head into a little pool and vary the banks along the run.
        var channel = new LinkedHashSet<>(path);
        for (int i = 0; i < path.size(); i++) {
            Bed bed = path.get(i);
            for (int side = 0; side < 4; side++) {
                int nx = bed.x + DX[side], nz = bed.z + DZ[side];
                if (Math.max(Math.abs(nx - x), Math.abs(nz - z)) > radius) continue;
                if (i > 2 && CellHash.unit(CellHash.mix(site, 57, nx, nz)) > .33) continue;
                Bed bank = new Bed(nx, bed.y, nz);
                if (bank.supported(terrain) && key.equals(fluid.at(terrain, nx, bed.y, nz))) channel.add(bank);
            }
        }
        HydrologyCaveCell source = new HydrologyCaveCell(HydrologyCaveAction.SPRING_SOURCE, key);
        for (Bed bed : channel) CaveSpringPlacer.write(bed.x, bed.y, bed.z, source, writer);
        return true;
    }

    public static void inlet(int chunkX, int chunkZ, ChunkWaterRaster raster, Supplier<CarvedTerrain> terrain,
                             MantleWriter writer, HydrologySettings settings) {
        var pools = settings.underground().cavePools();
        if (!pools.enabled() || pools.inletChance() == 0 || raster.empty()) return;
        long site = CellHash.mix(settings.seed(), INLET, chunkX, chunkZ);
        if (CellHash.unit(site) >= pools.inletChance() * settings.density()) return;
        // A coprime stride visits each column once. Limit rock probes in broad ponds.
        int probes = 0;
        for (int i = 0; i < 256 && probes < 12; i++) {
            int local = ((int) site + 97 * i) & 255;
            int lx = local & 15, lz = local >> 4;
            WaterRole role = raster.role(lx, lz);
            if (role != WaterRole.CHANNEL && role != WaterRole.POND) continue;
            int top = raster.terrainHeight(lx, lz);
            String key = raster.fluid(lx, lz);
            if (raster.waterHead(lx, lz) <= top || key == null || !settings.fluids().containsKey(key)) continue;
            probes++;
            int x = (chunkX << 4) + lx, z = (chunkZ << 4) + lz;
            if (openInlet(terrain.get(), writer, x, top, z, key)) return;
        }
    }

    static boolean openInlet(CarvedTerrain terrain, MantleWriter writer, int x, int top, int z, String key) {
        int y = top;
        while (y > 2 && top - y < 24 && terrain.voxel(x, y, z) == SOLID) {
            for (int i = 0; i < 4; i++) {
                if (terrain.voxel(x + DX[i], y, z + DZ[i]) != SOLID) return false;
            }
            y--;
        }
        if (top - y < 2 || terrain.voxel(x, y, z) != AIR || terrain.voxel(x, y - 1, z) != AIR) return false;
        String policy = terrain.caveFluid(x, y, z);
        if (policy != null && !key.equals(policy) || terrain.structureNear(x, top, z)) return false;
        HydrologyCaveCell source = new HydrologyCaveCell(HydrologyCaveAction.SPRING_SOURCE, key);
        for (int at = top; at > y; at--) CaveSpringPlacer.write(x, at, z, source, writer);
        return true;
    }
}
