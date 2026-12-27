package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.hydrology.engine.HydrologyRuntime;
import art.arcane.iris.generation.hydrology.underground.CarvedTerrain;
import art.arcane.iris.generation.hydrology.underground.CavePolicies;
import art.arcane.iris.generation.hydrology.underground.CavePolicy;
import art.arcane.iris.generation.hydrology.underground.CaveVoxel;
import art.arcane.iris.generation.hydrology.underground.LavaCaves;
import art.arcane.iris.generation.hydrology.underground.WaterCave;
import art.arcane.iris.generation.hydrology.underground.WaterCaveRasterizer;
import art.arcane.iris.generation.hydrology.underground.WaterCaveSpace;
import art.arcane.iris.generation.land.LandPlan;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.stream.ProvisionalSampling;
import art.arcane.iris.generation.subterrain.SubterrainPlan;
import art.arcane.iris.generation.subterrain.SubterrainPlanner;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.generation.terrain.Terrain3DColumn;
import art.arcane.volmlib.nativelib.terrain.structure.NativeStructureVolume;
import art.arcane.volmlib.util.mantle.flag.MantleFlag;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.math.PowerOfTwoCoordinates;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterCavern;

import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

final class MantleCarvedTerrain implements CarvedTerrain {
    private static final int SPAN = 48;
    private static final int UNKNOWN = Integer.MIN_VALUE;
    /** Runoff is written up to one chunk away, and its water runs on from there. */
    static final int STRUCTURE_ROOM_CHUNKS = 2;
    /** How far below a structure its foundations may still reach. */
    private static final int STRUCTURE_ROOM_BELOW = 16;
    private static final int IMPORTED_STRUCTURE_REACH = 32;
    private static final int SECTION_WORDS = 4096 / Long.SIZE;
    private static final long[] ROCK = new long[SECTION_WORDS];

    private final MantleWriter writer;
    private final IrisComplex complex;
    private final LandPlan land;
    private final Engine engine;
    private final LavaCaves lavaCaves;
    private final IrisDimension dimension;
    private final int chunkX;
    private final int chunkZ;
    private final int originX;
    private final int originZ;
    private final int height;
    private final int caveLavaHeight;
    private final int minimumY;
    private final CavePolicies policies;
    private final SubterrainPlanner planner;
    private final List<SubterrainPlan> features;
    private final boolean terrain3D;
    private final WaterCaveSpace waterCaves;
    private final MantleChunk<Matter>[] chunks;
    private final boolean[] existing;
    private final int sectionsPerChunk;
    private final long[][] carved;
    private final long[][] filled;
    private final int[] surfaces = new int[SPAN * SPAN];
    private final Terrain3DColumn[] columns;
    private final boolean[] columnsKnown;
    private Integer lowestStructureY;

    @SuppressWarnings("unchecked")
    MantleCarvedTerrain(MantleWriter writer, IrisComplex complex, Engine engine, LavaCaves lavaCaves, int chunkX, int chunkZ) {
        this.writer = writer;
        this.complex = complex;
        this.land = complex.getLand() == null ? null : complex.getLand().plan();
        this.engine = engine;
        this.lavaCaves = lavaCaves;
        this.dimension = engine.getDimension();
        this.chunkX = chunkX;
        this.chunkZ = chunkZ;
        this.originX = (chunkX - 1) << 4;
        this.originZ = (chunkZ - 1) << 4;
        this.height = writer.getMantle().getWorldHeight();
        this.caveLavaHeight = dimension.getCaveLavaHeight();
        this.minimumY = engine.getWorld().minHeight();
        HydrologyRuntime runtime = complex.getHydrologyRuntime();
        this.policies = runtime.cavePolicies();
        this.waterCaves = WaterCaveSpace.of(waterCaves(runtime, chunkX, chunkZ), originX, originZ, SPAN);
        SubterrainPlanner subterrain = complex.getSubterrainPlanner();
        List<SubterrainPlan> plans = subterrain == null || subterrain.isEmpty() ? List.of()
                : subterrain.plansForBounds(originX, originZ, originX + SPAN - 1, originZ + SPAN - 1);
        this.planner = plans.isEmpty() ? null : subterrain;
        this.features = plans;
        this.terrain3D = complex.hasTerrain3D();
        this.chunks = new MantleChunk[9];
        this.existing = new boolean[9];
        this.sectionsPerChunk = PowerOfTwoCoordinates.ceilDivPow2(height, 4);
        this.carved = new long[chunks.length * sectionsPerChunk][];
        this.filled = new long[chunks.length * sectionsPerChunk][];
        this.columns = terrain3D ? new Terrain3DColumn[SPAN * SPAN] : null;
        this.columnsKnown = terrain3D ? new boolean[SPAN * SPAN] : null;
        Arrays.fill(surfaces, UNKNOWN);
    }

    @Override
    public CaveVoxel voxel(int x, int y, int z) {
        int column = column(x, z);
        if (y <= 0 || y >= height || existing(x, z) || land != null && CaveLandRoom.keepsRock(land, x, z)
                || y > surface(x, z, column) || waterCaves.contains(x, y, z) || lavaCaves != null && lavaCaves.holds(x, y, z)) {
            return CaveVoxel.FOREIGN;
        }
        if (planner != null && planner.sample(features, x, y + minimumY, z).owned()) {
            return CaveVoxel.FOREIGN;
        }
        if (terrain3D) {
            Terrain3DColumn terrain = terrainColumn(x, z, column);
            if (terrain != null && y < terrain.topY() && !terrain.isSolid(y)) {
                return CaveVoxel.FOREIGN;
            }
        }
        int section = section(slot(x, z), y >> 4);
        int position = ((z & 15) << 8) | ((y & 15) << 4) | (x & 15);
        if (!marked(carved[section], position)) {
            return CaveVoxel.SOLID;
        }
        return y <= caveLavaHeight || marked(filled[section], position) ? CaveVoxel.FOREIGN : CaveVoxel.AIR;
    }

    private static boolean marked(long[] marks, int position) {
        return (marks[position / Long.SIZE] >>> position & 1L) != 0L;
    }

    /** The place of a section in {@link #carved} and {@link #filled}, which are filled here when it is first read. */
    private int section(int slot, int y) {
        int section = (slot * sectionsPerChunk) + y;
        if (carved[section] == null) {
            read(chunks[slot], y, section);
        }
        return section;
    }

    private void read(MantleChunk<Matter> chunk, int y, int section) {
        long[] opened = ROCK;
        long[] wet = ROCK;
        synchronized (chunk) {
            Matter matter = chunk.get(y);
            if (matter != null) {
                opened = new long[SECTION_WORDS];
                wet = new long[SECTION_WORDS];
                TerrainMatterView.markCaverns(matter, Objects::nonNull, opened);
                TerrainMatterView.markCaverns(matter, MantleCarvedTerrain::holdsFluid, wet);
            }
        }
        carved[section] = opened;
        filled[section] = wet;
    }

    static boolean holdsFluid(MatterCavern cavern) {
        return cavern.isWater() || cavern.isLava() || cavern.getLiquid() >= NamedCaveFluid.WATER;
    }

    @Override
    public int surface(int x, int z) {
        return surface(x, z, column(x, z));
    }

    @Override
    public CavePolicy policy(int x, int y, int z) {
        if (policies.empty()) {
            return null;
        }
        long revision = ProvisionalSampling.revision();
        IrisBiome biome = engine.getCaveBiomeBelowSurface(x, y, z);
        IrisRegion region = complex.getRegionStream().get(x, z);
        requireFinal(revision, x, z);
        MatterCavern cavern = existing(x, z) ? null : TerrainMatterView.get(chunk(x, z), x, y, z, MatterCavern.class);
        return policies.at(cavern == null ? "" : cavern.getCustomBiome(), biome, region);
    }

    @Override
    public boolean structureNear(int x, int y, int z) {
        if (dimension.getTerrainTransform() != null) {
            return true;
        }
        long revision = ProvisionalSampling.revision();
        boolean near = importedStructureNear(x, y, z) || lowestStructureY() <= y + minimumY + STRUCTURE_ROOM_BELOW;
        requireFinal(revision, chunkX << 4, chunkZ << 4);
        return near;
    }

    private int lowestStructureY() {
        if (lowestStructureY != null) {
            return lowestStructureY;
        }
        long revision = ProvisionalSampling.revision();
        int lowest = Integer.MAX_VALUE;
        for (int x = chunkX - STRUCTURE_ROOM_CHUNKS; x <= chunkX + STRUCTURE_ROOM_CHUNKS; x++) {
            for (int z = chunkZ - STRUCTURE_ROOM_CHUNKS; z <= chunkZ + STRUCTURE_ROOM_CHUNKS; z++) {
                lowest = Math.min(lowest, writer.lowestStructureY(x, z));
            }
        }
        if (ProvisionalSampling.revision() == revision) {
            lowestStructureY = lowest;
        }
        return lowest;
    }

    private boolean importedStructureNear(int x, int y, int z) {
        int minX = x - IMPORTED_STRUCTURE_REACH;
        int minZ = z - IMPORTED_STRUCTURE_REACH;
        int maxX = x + IMPORTED_STRUCTURE_REACH;
        int maxZ = z + IMPORTED_STRUCTURE_REACH;
        int maxY = y + minimumY + 1;
        for (NativeStructureVolume volume : engine.getNativeStructureVolumes(minX, minZ, maxX, maxZ)) {
            if (volume.intersects(minX, minimumY, minZ, maxX, maxY, maxZ)) {
                return true;
            }
        }
        return false;
    }

    private static Collection<WaterCave> waterCaves(HydrologyRuntime runtime, int chunkX, int chunkZ) {
        Map<Long, WaterCave> caves = new LinkedHashMap<>();
        for (int offsetZ = -1; offsetZ <= 1; offsetZ++) {
            for (int offsetX = -1; offsetX <= 1; offsetX++) {
                for (WaterCave cave : runtime.waterCaves(chunkX + offsetX, chunkZ + offsetZ, WaterCaveRasterizer.SHELL)) {
                    caves.putIfAbsent(cave.id(), cave);
                }
            }
        }
        return caves.values();
    }

    private int surface(int x, int z, int column) {
        int known = surfaces[column];
        if (known == UNKNOWN) {
            long revision = ProvisionalSampling.revision();
            known = (int) Math.round(complex.getHeightStream().getDouble(x, z));
            requireFinal(revision, x, z);
            surfaces[column] = known;
        }
        return known;
    }

    private void requireFinal(long revision, int x, int z) {
        if (ProvisionalSampling.revision() != revision) {
            throw new IllegalStateException("Cave pools of chunk " + chunkX + "," + chunkZ + " read a provisional answer at " + x + "," + z
                    + "; pools are only placed from final terrain.");
        }
    }

    private Terrain3DColumn terrainColumn(int x, int z, int column) {
        if (!columnsKnown[column]) {
            columns[column] = complex.terrainColumn(x, z);
            columnsKnown[column] = true;
        }
        return columns[column];
    }

    private boolean existing(int x, int z) {
        int slot = slot(x, z);
        if (chunks[slot] == null && !existing[slot]) {
            load(slot, x >> 4, z >> 4);
        }
        return existing[slot];
    }

    private void load(int slot, int targetX, int targetZ) {
        if (!complex.allowsMantleChunkWrite(targetX, targetZ)) {
            existing[slot] = true;
            return;
        }
        MantleChunk<Matter> chunk = writer.acquireChunk(targetX, targetZ);
        if (chunk == null) {
            throw new IllegalStateException("Cave pool read at chunk " + targetX + "," + targetZ + " is outside the mantle writer of chunk "
                    + chunkX + "," + chunkZ);
        }
        if (chunk.isFlagged(MantleFlag.REAL)) {
            existing[slot] = true;
            return;
        }
        if (!chunk.isFlagged(MantleFlag.CARVED)) {
            throw new IllegalStateException("Cave pools of chunk " + chunkX + "," + chunkZ + " read chunk " + targetX + "," + targetZ
                    + " before it was carved.");
        }
        chunks[slot] = chunk;
    }

    private MantleChunk<Matter> chunk(int x, int z) {
        return chunks[slot(x, z)];
    }

    private int slot(int x, int z) {
        return ((z >> 4) - chunkZ + 1) * 3 + (x >> 4) - chunkX + 1;
    }

    private int column(int x, int z) {
        int localX = x - originX;
        int localZ = z - originZ;
        if (localX < 0 || localX >= SPAN || localZ < 0 || localZ >= SPAN) {
            throw new IllegalStateException("Cave pool read at " + x + "," + z + " leaves the neighbourhood of chunk " + chunkX + "," + chunkZ);
        }
        return localZ * SPAN + localX;
    }
}
