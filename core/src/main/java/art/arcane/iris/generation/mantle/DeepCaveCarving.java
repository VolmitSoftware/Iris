package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.cave.field.HeightBand;
import art.arcane.iris.generation.hydrology.underground.CavePolicies;
import art.arcane.iris.generation.hydrology.underground.CavePolicy;
import art.arcane.iris.generation.hydrology.underground.CaveVoxel;
import art.arcane.iris.generation.hydrology.underground.DeepCarving;
import art.arcane.iris.generation.land.LandPlan;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.WorkAhead;
import art.arcane.iris.generation.stream.ProvisionalSampling;
import art.arcane.iris.generation.subterrain.SubterrainPlan;
import art.arcane.iris.generation.subterrain.SubterrainPlanner;
import art.arcane.volmlib.nativelib.terrain.structure.NativeStructureVolume;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.matter.Matter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/** The deep caves of chunks that were not carved yet, for lava that is planned over more chunks than a mantle writer reaches. */
final class DeepCaveCarving implements DeepCarving {
    private static final int CHUNK = 16;
    private static final int SURFACE_STEP = 5;
    /** Rock kept between the lava and the ground above it. */
    private static final int COVER = 24;
    private static final int STRUCTURE_REACH = 16;
    private static final byte AIR = (byte) CaveVoxel.AIR.ordinal();
    private static final byte FOREIGN = (byte) CaveVoxel.FOREIGN.ordinal();

    private final Engine engine;
    private final IrisComplex complex;
    private final CavePolicies policies;
    private final String fluid;
    private final CarvedCopy copy;
    private final int minimumY;
    private final int caveLavaHeight;

    /** @param fluid the profile the lava runs with */
    DeepCaveCarving(Engine engine, IrisComplex complex, String fluid) {
        this.engine = engine;
        this.complex = complex;
        this.policies = complex.getHydrologyRuntime().cavePolicies();
        this.fluid = fluid;
        this.copy = new CarvedCopy(engine);
        this.minimumY = engine.getWorld().minHeight();
        this.caveLavaHeight = engine.getDimension().getCaveLavaHeight();
    }

    @Override
    public void prepare(int chunkX, int chunkZ, int side, int height, byte[][] chunks) {
        // Each CarvedCopy owns its chunk, writer and terrain context. Leave lake selection,
        // the order of the three search windows and the merge on the planning thread.
        List<Runnable> reads = new ArrayList<>(chunks.length);
        for (int i = 0; i < chunks.length; i++) {
            int index = i;
            reads.add(() -> chunks[index] = chunk(chunkX + index % side, chunkZ + index / side, height));
        }
        WorkAhead.find(engine, reads);
    }

    @Override
    public byte[] chunk(int chunkX, int chunkZ, int height) {
        byte[] marks = new byte[CHUNK * CHUNK * height];
        if (complex.isHistoricalChunk(chunkX, chunkZ) || !covered(chunkX, chunkZ, height)) {
            Arrays.fill(marks, FOREIGN);
            return marks;
        }
        long revision = ProvisionalSampling.revision();
        copy.read(complex, chunkX, chunkZ, new HeightBand(Integer.MIN_VALUE, height - 1), chunk -> {
            mark(chunk, marks, height);
            return marks;
        });
        closeLand(marks, chunkX, chunkZ, height);
        closeFeatures(marks, chunkX, chunkZ, height);
        if (ProvisionalSampling.revision() != revision) {
            throw new IllegalStateException("Lava caves read a provisional answer at chunk " + chunkX + "," + chunkZ
                    + "; they are only placed from final terrain.");
        }
        return marks;
    }

    private void mark(MantleChunk<Matter> chunk, byte[] marks, int height) {
        long[] opened = new long[4096 / Long.SIZE];
        long[] wet = new long[4096 / Long.SIZE];
        for (int section = 0; section << 4 < height; section++) {
            Matter matter = chunk.get(section);
            if (matter == null) {
                continue;
            }
            Arrays.fill(opened, 0L);
            Arrays.fill(wet, 0L);
            synchronized (chunk) {
                TerrainMatterView.markCaverns(matter, Objects::nonNull, opened);
                TerrainMatterView.markCaverns(matter, MantleCarvedTerrain::holdsFluid, wet);
            }
            for (int word = 0; word < opened.length; word++) {
                for (long left = opened[word]; left != 0L; left &= left - 1L) {
                    int position = word * Long.SIZE + Long.numberOfTrailingZeros(left);
                    int y = (section << 4) + (position >> 4 & 15);
                    if (y < height) {
                        boolean filled = y <= caveLavaHeight || (wet[word] >>> position & 1L) != 0L;
                        marks[(y * CHUNK + (position >> 8)) * CHUNK + (position & 15)] = filled ? FOREIGN : AIR;
                    }
                }
            }
        }
    }

    /** Whether there is ground enough over the caves, so that nothing opens to the sky or the bed of a sea. */
    private boolean covered(int chunkX, int chunkZ, int height) {
        for (int x = 0; x < CHUNK; x += SURFACE_STEP) {
            for (int z = 0; z < CHUNK; z += SURFACE_STEP) {
                if (complex.getHeightStream().getDouble((chunkX << 4) + x, (chunkZ << 4) + z) < height + COVER) {
                    return false;
                }
            }
        }
        return true;
    }

    private void closeLand(byte[] marks, int chunkX, int chunkZ, int height) {
        if (complex.getLand() == null) {
            return;
        }
        LandPlan land = complex.getLand().plan();
        for (int column = 0; column < CHUNK * CHUNK; column++) {
            if (CaveLandRoom.keepsRock(land, (chunkX << 4) + (column & 15), (chunkZ << 4) + (column >> 4))) {
                for (int y = 0; y < height; y++) {
                    marks[y * CHUNK * CHUNK + column] = FOREIGN;
                }
            }
        }
    }

    private void closeFeatures(byte[] marks, int chunkX, int chunkZ, int height) {
        SubterrainPlanner planner = complex.getSubterrainPlanner();
        if (planner == null || planner.isEmpty()) {
            return;
        }
        int x = chunkX << 4;
        int z = chunkZ << 4;
        List<SubterrainPlan> features = planner.plansForBounds(x, z, x + CHUNK - 1, z + CHUNK - 1);
        if (features.isEmpty()) {
            return;
        }
        for (int index = 0; index < marks.length; index++) {
            if (planner.sample(features, x + (index & 15), index / (CHUNK * CHUNK) + minimumY, z + (index >> 4 & 15)).owned()) {
                marks[index] = FOREIGN;
            }
        }
    }

    @Override
    public boolean takesLava(int x, int y, int z) {
        if (policies.empty()) {
            return true;
        }
        CavePolicy policy = policies.at(engine.getCaveBiomeBelowSurface(x, y, z), null);
        return policy == null || policy.fluid() == null || policy.fluid().equals(fluid);
    }

    @Override
    public boolean structureBelow(int chunkX, int chunkZ, int y) {
        if (IrisStructureComponent.lowestTouching(engine.getMantle(), chunkX, chunkZ) <= y + minimumY) {
            return true;
        }
        int minX = (chunkX << 4) - STRUCTURE_REACH;
        int minZ = (chunkZ << 4) - STRUCTURE_REACH;
        int maxX = (chunkX << 4) + CHUNK - 1 + STRUCTURE_REACH;
        int maxZ = (chunkZ << 4) + CHUNK - 1 + STRUCTURE_REACH;
        for (NativeStructureVolume volume : engine.getNativeStructureVolumes(minX, minZ, maxX, maxZ)) {
            if (volume.intersects(minX, minimumY, minZ, maxX, y + minimumY, maxZ)) {
                return true;
            }
        }
        return false;
    }
}
