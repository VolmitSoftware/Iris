package art.arcane.iris.structure.object;

import art.arcane.iris.generation.block.BlockDataMergeSupport;
import art.arcane.iris.generation.block.BlockStates;
import art.arcane.iris.generation.decoration.IrisStiltSettings;
import art.arcane.iris.generation.hydrology.grid.CellHash;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.noise.CNG;

/**
 * One stilt fill of a placed object: repeats each stilt column of the object's stilt layer down to the ground, up
 * into the ceiling, or into the cave the object seated on. Columns are filled in bake order, which is the order the
 * random source is drawn in.
 */
final class StiltFill {
    private static final int DEFAULT_ORGANIC_MAX_SCAN = 48;
    private static final int DEFAULT_ORGANIC_JITTER = 3;
    private static final double DEFAULT_ORGANIC_SCRATCH = 0.55;
    private static final int UNSCANNED_REACH_BLOCKS = 8;
    private static final int CAVE_FILL_REACH = 8;
    private static final long CAVE_JITTER_SALT = 0x5ca1ab1e0c5a7e01L;
    private static final long CAVE_SCRATCH_SALT = 0x5ca1ab1e0c5a7e02L;
    private static final double SKIP_CHANCE_SCALE = 0.7;
    private static final double ERODE_SCRATCH_START = 0.4;
    private static final double ERODE_SCRATCH_SPAN = 0.6;
    private static final double ERODE_FALLOFF_EXPONENT = 1.5;
    private static final long HASH_X = 341873128712L;
    private static final long HASH_Y = 132897987541L;
    private static final long HASH_Z = 735791245321L;
    private static final long HASH_BUCKETS = 1000L;

    private final PlacementContext context;
    private final ObjectPlacementBake bake;
    private final PlacementPalette palette;
    private final IrisObject self;
    private final IrisObjectPlacement config;
    private final IObjectPlacer placer;
    private final IrisData rdata;
    private final RNG rng;
    private final boolean ceilingHang;
    private final boolean organic;
    private final boolean eroding;
    private final boolean hasEdits;
    private final boolean warped;
    private final boolean waterlogCandidate;
    private final CNG surfaceWarp;
    private final double warpHalf;
    private final double[] exact;
    private final int x;
    private final int y;
    private final int z;
    private final int lowest;
    private final IrisStiltSettings settings;
    private final int maxScan;
    private final int jitterMax;
    private final double scratch;
    private final StiltErosion erosion;
    private final int targetLayer;
    private final boolean cave;
    private final NativeBlockState caveRock;
    private final long caveSeed;

    StiltFill(PlacementContext context, PlacementState state, PlacementModuleStilt.Mode mode, int lowest, int highest) {
        this.context = context;
        this.bake = state.bake;
        this.palette = state.palette;
        this.self = context.self;
        this.config = state.config;
        this.placer = state.placer;
        this.rdata = context.rdata;
        this.rng = context.rng;
        this.ceilingHang = mode == PlacementModuleStilt.Mode.CEILING;
        this.organic = mode == PlacementModuleStilt.Mode.ORGANIC || ceilingHang;
        this.eroding = mode == PlacementModuleStilt.Mode.ERODE;
        this.hasEdits = !config.getEdit().isEmpty();
        this.warped = !config.getWarp().isFlat();
        this.waterlogCandidate = config.isWaterloggable() || config.isUnderwater();
        this.surfaceWarp = warped ? config.getSurfaceWarp(rng, context.runtime.scopeFor(self.getLoader())) : null;
        this.warpHalf = warped ? config.getWarp().getMultiplier() / 2D : 0D;
        this.exact = warped || hasEdits || eroding ? bake.exact(self, state.spin) : null;
        this.x = context.x;
        this.z = context.z;
        this.y = state.y;
        this.lowest = lowest;
        this.settings = config.getStiltSettings();
        this.maxScan = organicMaxScan(settings);
        this.jitterMax = organicJitterMax(settings);
        this.scratch = organicScratch(settings);
        this.erosion = eroding ? StiltErosion.of(bake, palette, exact, lowest) : null;
        this.targetLayer = ceilingHang ? highest : lowest;
        this.cave = organic && placer.caveCell(x, y, z) != null;
        this.caveRock = cave ? PlacementModuleStilt.dominantRock(bake, palette, targetLayer) : null;
        this.caveSeed = cave ? caveSeed(placer.getEngine()) : 0L;
    }

    private static int organicMaxScan(IrisStiltSettings settings) {
        return settings != null ? Math.max(1, settings.getOrganicMaxScan()) : DEFAULT_ORGANIC_MAX_SCAN;
    }

    private static int organicJitterMax(IrisStiltSettings settings) {
        return settings != null ? Math.max(0, settings.getOrganicJitter()) : DEFAULT_ORGANIC_JITTER;
    }

    private static double organicScratch(IrisStiltSettings settings) {
        return settings != null ? Math.max(0, Math.min(1, settings.getOrganicScratch())) : DEFAULT_ORGANIC_SCRATCH;
    }

    private static long caveSeed(Engine engine) {
        return engine != null && engine.getSeedManager() != null ? engine.getSeedManager().getComplex() : 0L;
    }

    void run() {
        int count = bake.count();
        for (int index = 0; index < count; index++) {
            int entry = bake.paletteIndex(index);
            if (palette.shouldStilt(entry)) {
                fillEntry(index, entry);
            }
        }
    }

    /** The stilt block is drawn for every stilt entry, even those off the target layer, to keep the draw order. */
    private void fillEntry(int index, int entry) {
        NativeBlockState stilt = settings != null && settings.getPalette() != null
                ? settings.getPalette().get(rng, x, y, z, context.runtime)
                : palette.stiltDefault(entry);
        if (bake.layerY(index) != targetLayer) {
            return;
        }
        stilt = palette.rotate(stilt);
        if (hasEdits) {
            stilt = edited(stilt, index);
        }
        if (stilt == null || !palette.shouldStiltPlaced(stilt)) {
            return;
        }
        int columnX = x + bake.offsetX(index);
        int columnZ = z + bake.offsetZ(index);
        if (warped) {
            double exactX = exact[index * 3];
            double exactY = exact[index * 3 + 1];
            double exactZ = exact[index * 3 + 2];
            columnX = (int) (columnX + surfaceWarp.fitDouble(-warpHalf, warpHalf, exactX + x, exactY + y, exactZ + z));
            columnZ = (int) (columnZ + surfaceWarp.fitDouble(-warpHalf, warpHalf, exactZ + z, exactY + y, exactX + x));
        }
        if (cave) {
            fillCaveColumn(stilt, columnX, targetLayer + y, columnZ);
        } else if (ceilingHang) {
            fillHangingColumn(stilt, columnX, columnZ);
        } else if (organic) {
            fillOrganicColumn(stilt, columnX, columnZ);
        } else {
            fillGroundColumn(stilt, index, columnX, columnZ);
        }
    }

    private NativeBlockState edited(NativeBlockState stilt, int index) {
        double exactX = exact[index * 3];
        double exactY = exact[index * 3 + 1];
        double exactZ = exact[index * 3 + 2];
        NativeBlockState edited = stilt;
        for (IrisObjectReplace replace : config.getEdit()) {
            if (rng.chance(replace.getChance())) {
                edited = replaceMatches(replace, edited, exactX, exactY, exactZ);
            }
        }
        return edited;
    }

    private NativeBlockState replaceMatches(IrisObjectReplace replace, NativeBlockState stilt,
                                            double exactX, double exactY, double exactZ) {
        NativeBlockState current = stilt;
        for (NativeBlockState find : replace.getFind(rdata)) {
            if (current == null || !matches(replace, find, current)) {
                continue;
            }
            NativeBlockState newData = replace.getReplace(rng, exactX + x, exactY + y, exactZ + z, context.runtime);
            current = IrisObjectShaping.materialKey(newData).equals(IrisObjectShaping.materialKey(current))
                    ? BlockDataMergeSupport.merge(current, newData)
                    : newData;
        }
        return current;
    }

    private static boolean matches(IrisObjectReplace replace, NativeBlockState find, NativeBlockState current) {
        return replace.isExact()
                ? find.matches(current)
                : IrisObjectShaping.materialKey(find).equals(IrisObjectShaping.materialKey(current));
    }

    /** Hangs the column from the ceiling: up to the first solid block above, short of it by the column's jitter. */
    private void fillHangingColumn(NativeBlockState stilt, int columnX, int columnZ) {
        int startY = targetLayer + y;
        int jitter = organicJitter(columnX, columnZ);
        int scan = 0;
        int solidY = startY + 1;
        while (scan < maxScan && !placer.isSolid(columnX, solidY, columnZ)) {
            solidY++;
            scan++;
        }
        int topBound = (scan < maxScan ? solidY - 1 : startY + Math.min(maxScan, UNSCANNED_REACH_BLOCKS)) - jitter;
        int total = topBound - startY;
        for (int j = startY; j <= topBound; j++) {
            if (!organicScratched(columnX, j, columnZ, j - startY, total)) {
                place(stilt, columnX, j, columnZ);
            }
        }
    }

    /** Grows the column down to the first solid block below, short of it by the column's jitter. */
    private void fillOrganicColumn(NativeBlockState stilt, int columnX, int columnZ) {
        int startY = targetLayer + y;
        int jitter = organicJitter(columnX, columnZ);
        int scan = 0;
        int solidY = startY - 1;
        while (scan < maxScan && !placer.isSolid(columnX, solidY, columnZ)) {
            solidY--;
            scan++;
        }
        int bottomBound = (scan < maxScan ? solidY + 1 : startY - Math.min(maxScan, UNSCANNED_REACH_BLOCKS)) + jitter;
        int total = startY - bottomBound;
        for (int j = startY; j >= bottomBound; j--) {
            if (!organicScratched(columnX, j, columnZ, startY - j, total)) {
                place(stilt, columnX, j, columnZ);
            }
        }
    }

    private int organicJitter(int columnX, int columnZ) {
        long columnHash = ((long) columnX * HASH_X) ^ ((long) columnZ * HASH_Y);
        return jitterMax > 0 ? (int) (Math.abs(columnHash) % (jitterMax + 1)) : 0;
    }

    /** Whether the far end of an organic column leaves this block out, more often the nearer the column's end. */
    private boolean organicScratched(int columnX, int blockY, int columnZ, int distance, int total) {
        if (!(scratch > 0 && total > 0)) {
            return false;
        }
        double ratio = (double) distance / total;
        return scratchedAway(columnX, blockY, columnZ, ratio, 1.0 - scratch, scratch);
    }

    private static boolean scratchedAway(int columnX, int blockY, int columnZ, double ratio, double start, double span) {
        if (!(ratio > start)) {
            return false;
        }
        long hash = ((long) columnX * HASH_X) ^ ((long) blockY * HASH_Y) ^ ((long) columnZ * HASH_Z);
        double skipChance = (ratio - start) / span;
        return (Math.abs(hash) % HASH_BUCKETS) / (double) HASH_BUCKETS < skipChance * SKIP_CHANCE_SCALE;
    }

    /** Extends the column down to the terrain, stopping at fluid; eroding stilts thin out towards their edge and end. */
    private void fillGroundColumn(NativeBlockState stilt, int index, int columnX, int columnZ) {
        int highest = placer.getHighest(columnX, columnZ, self.getLoader(), true);
        int top = lowest + y;
        int lowerBound = highest - 1;
        if (settings != null) {
            lowerBound -= settings.getOverStilt() - rng.i(0, settings.getYRand());
            if (settings.getYMax() != 0) {
                lowerBound -= Math.min(settings.getYMax() - (lowest + y - highest), 0);
            }
        }
        if (eroding) {
            lowerBound = erosion.erodedBound(exact, index, top, lowerBound);
        }
        NativeBlockState placed = stilt;
        for (int j = top; j > lowerBound; j--) {
            if (BlockStates.isFluid(placer.get(columnX, j, columnZ))) {
                break;
            }
            if (eroding && erodedAway(columnX, j, columnZ, top, lowerBound)) {
                continue;
            }
            if (BlockStates.isVineBlock(placed)) {
                placed = ObjectBlockPass.attachVineFaces(placer, placed, columnX, j, columnZ);
            }
            place(placed, columnX, j, columnZ);
        }
    }

    private static boolean erodedAway(int columnX, int blockY, int columnZ, int top, int lowerBound) {
        int depth = top - blockY;
        int totalDepth = top - lowerBound;
        double depthRatio = totalDepth > 0 ? (double) depth / totalDepth : 0;
        return scratchedAway(columnX, blockY, columnZ, depthRatio, ERODE_SCRATCH_START, ERODE_SCRATCH_SPAN);
    }

    /** Fills the cave column with the stilt block when it is rock, otherwise with the layer's dominant rock. */
    private void fillCaveColumn(NativeBlockState own, int columnX, int startY, int columnZ) {
        NativeBlockState filler = IrisObjectShaping.isStiltFiller(own) ? own : caveRock;
        if (filler == null) {
            return;
        }
        if (placer.caveCell(columnX, startY, columnZ) == IObjectPlacer.CaveCell.GROUND) {
            return;
        }
        boolean underwater = config.isUnderwater();
        int limit = Math.min(maxScan, CAVE_FILL_REACH);
        int direction = ceilingHang ? 1 : -1;
        int open = 0;
        boolean grounded = false;
        for (int step = 1; step <= limit; step++) {
            IObjectPlacer.CaveCell cell = placer.caveCell(columnX, startY + direction * step, columnZ);
            if (cell == IObjectPlacer.CaveCell.GROUND) {
                grounded = true;
                break;
            }
            if (cell == IObjectPlacer.CaveCell.FLUID && !underwater) {
                break;
            }
            open = step;
        }
        int depth = open;
        double columnScratch = 0;
        if (!grounded) {
            columnScratch = scratch;
            depth -= jitterMax > 0 ? Math.floorMod(CellHash.mix(caveSeed, CAVE_JITTER_SALT, columnX, columnZ), jitterMax + 1) : 0;
        }
        placeCaveFill(filler, columnX, startY, columnZ, direction, depth, columnScratch);
    }

    /** Places the cave fill step by step, stopping early where its scratched far end begins. */
    private void placeCaveFill(NativeBlockState filler, int columnX, int startY, int columnZ, int direction, int depth,
                               double columnScratch) {
        long scratchHash = CellHash.mix(caveSeed, CAVE_SCRATCH_SALT, columnX, columnZ);
        for (int step = 1; step <= depth; step++) {
            double ratio = (double) step / depth;
            if (columnScratch > 0 && ratio > 1.0 - columnScratch) {
                double skipChance = (ratio - (1.0 - columnScratch)) / columnScratch;
                if (CellHash.unit(CellHash.mix(scratchHash, step, columnX, columnZ)) < skipChance * SKIP_CHANCE_SCALE) {
                    break;
                }
            }
            place(filler, columnX, startY + direction * step, columnZ);
        }
    }

    private void place(NativeBlockState block, int blockX, int blockY, int blockZ) {
        placer.set(blockX, blockY, blockZ,
                ObjectBlockPass.normalizePlacedWaterlogging(block, placer, blockX, blockY, blockZ, waterlogCandidate));
    }

    /** Where an eroding stilt thins out: the centre of its lowest stilt layer and the farthest column from it. */
    private record StiltErosion(double centroidX, double centroidZ, double maxDistance) {
        static StiltErosion of(ObjectPlacementBake bake, PlacementPalette palette, double[] exact, int lowest) {
            double centroidX = 0;
            double centroidZ = 0;
            int centroidCount = 0;
            int count = bake.count();
            for (int index = 0; index < count; index++) {
                if (bake.layerY(index) == lowest && palette.shouldStilt(bake.paletteIndex(index))) {
                    centroidX += exact[index * 3];
                    centroidZ += exact[index * 3 + 2];
                    centroidCount++;
                }
            }
            if (centroidCount > 0) {
                centroidX /= centroidCount;
                centroidZ /= centroidCount;
            }
            double maxDistance = 1;
            for (int index = 0; index < count; index++) {
                if (bake.layerY(index) == lowest && palette.shouldStilt(bake.paletteIndex(index))) {
                    double dx = exact[index * 3] - centroidX;
                    double dz = exact[index * 3 + 2] - centroidZ;
                    double dist = Math.sqrt(dx * dx + dz * dz);
                    if (dist > maxDistance) {
                        maxDistance = dist;
                    }
                }
            }
            return new StiltErosion(centroidX, centroidZ, maxDistance);
        }

        /** The column's lower bound, raised the farther the column is from the centre. */
        int erodedBound(double[] exact, int index, int top, int lowerBound) {
            double dx = exact[index * 3] - centroidX;
            double dz = exact[index * 3 + 2] - centroidZ;
            double normalizedDist = Math.sqrt(dx * dx + dz * dz) / maxDistance;
            normalizedDist = Math.min(normalizedDist, 1.0);
            int totalDepth = top - lowerBound;
            int erodeDepth = (int) (totalDepth * Math.pow(1.0 - normalizedDist, ERODE_FALLOFF_EXPONENT));
            return top - erodeDepth;
        }
    }
}
