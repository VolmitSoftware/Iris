package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.datapack.terrain.ColumnMove;
import art.arcane.iris.generation.land.Land;
import art.arcane.iris.generation.land.LandCells;
import art.arcane.iris.generation.land.LandColumns;
import art.arcane.iris.generation.land.LandPlan;
import art.arcane.iris.generation.land.LandRegions;
import art.arcane.iris.generation.land.LandRuntime;
import art.arcane.iris.generation.stream.ProvisionalSampling;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.volmlib.util.stream.ProceduralStream;

import java.util.function.BooleanSupplier;

/** What a complex answers in columns of land. Heights count from the world's bottom, as in all streams of a complex. */
final class LandStreams {
    private final LandRuntime runtime;
    private final LandRegions regions;
    private final int bottom;
    private final int top;
    private final double sea;
    private final Shown shown;
    private final boolean planning;
    private final BooleanSupplier serverThread;

    /**
     * @param own          what Iris picks for itself
     * @param planning     whether the ground and its biome come without carvers and structures. Finished chunks can wait for
     *                     a plan, so a plan must not wait for them
     * @param serverThread whether the server thread asks. It gets the ground without a border, carvers and structures where
     *                     the final one is not made yet, as it gets natural terrain for a cold hydrology plan
     */
    LandStreams(LandRuntime runtime, LandRegions regions, Shown own, World world, boolean planning, BooleanSupplier serverThread) {
        this.runtime = runtime;
        this.regions = regions;
        bottom = world.bottom;
        top = world.top;
        sea = world.sea;
        this.planning = planning;
        this.serverThread = serverThread;
        shown = new Shown(regions(own.region), surface(own.base), surface(own.land), surface(own.sea), surface(own.shore), caves(own.cave));
    }

    Shown shown() {
        return shown;
    }

    boolean isLand(int blockX, int blockZ) {
        return runtime.plan().owner(blockX, blockZ) != LandPlan.IRIS;
    }

    /** The ground, or not a number in a column of Iris. A column without a ground answers the bottom. */
    double ground(int blockX, int blockZ) {
        int owner = runtime.plan().owner(blockX, blockZ);
        if (owner == LandPlan.IRIS) {
            return Double.NaN;
        }
        Land land = runtime.lands().get(owner);
        int ground = cannotWait(blockX, blockZ) ? ground(land, blockX, blockZ, 0)
                : planning ? ground(land, blockX, blockZ, runtime.plan().shift(blockX, blockZ)) : columns(blockX, blockZ).ground(blockX & 15, blockZ & 15);
        return Math.max(ground - bottom, 0);
    }

    private int ground(Land land, int blockX, int blockZ, int shift) {
        int lowest = land.source().minY();
        int floor = runtime.floor(land, blockX, blockZ);
        return floor == lowest ? bottom : Math.min(new ColumnMove(lowest, floor, shift).ground() - 1 + land.offset(), top - 1);
    }

    private boolean cannotWait(int blockX, int blockZ) {
        if (!serverThread.getAsBoolean() || runtime.isMade(blockX >> 4, blockZ >> 4)) {
            return false;
        }
        ProvisionalSampling.mark();
        return true;
    }

    /** The top of the water that stands on the ground, or not a number in a column of Iris. It is never above dry ground. */
    double waterHead(int blockX, int blockZ) {
        if (!isLand(blockX, blockZ)) {
            return Double.NaN;
        }
        if (cannotWait(blockX, blockZ)) {
            return sea;
        }
        LandColumns columns = columns(blockX, blockZ);
        int ground = columns.ground(blockX & 15, blockZ & 15);
        int fluid = columns.fluid(blockX & 15, blockZ & 15);
        return fluid > ground ? fluid - bottom : Math.min(sea, Math.max(ground - bottom, 0));
    }

    /** The ground of an Iris column with what the border does to it. */
    double bent(double x, double z, double own) {
        int blockX = (int) Math.floor(x);
        int blockZ = (int) Math.floor(z);
        if (cannotWait(blockX, blockZ)) {
            return own;
        }
        double world = own + bottom;
        double bent = runtime.plan().irisHeight(blockX, blockZ, world);
        return bent == world ? own : bent - bottom;
    }

    /** The biome at the ground, or null in a column of Iris. */
    IrisBiome biome(int blockX, int blockZ) {
        int owner = runtime.plan().owner(blockX, blockZ);
        if (owner == LandPlan.IRIS) {
            return null;
        }
        Land land = runtime.lands().get(owner);
        return runtime.biomes().of(land, planning || cannotWait(blockX, blockZ)
                ? runtime.biome(land, blockX, Math.max(runtime.floor(land, blockX, blockZ) - 1, land.source().minY()), blockZ)
                : columns(blockX, blockZ).biome(blockX & 15, blockZ & 15));
    }

    /** The biome at a height, or null in a column of Iris. */
    IrisBiome biome(int blockX, int y, int blockZ) {
        int owner = runtime.plan().owner(blockX, blockZ);
        return owner == LandPlan.IRIS ? null
                : runtime.biomes().of(runtime.lands().get(owner), LandCells.biome(runtime, blockX, y + bottom, blockZ));
    }

    /** The biome that a region with land would show at a place that belongs to another region. */
    IrisBiome biomeAsIfIn(IrisRegion region, int blockX, int blockZ) {
        String dimension = region.getLand().getDimension();
        for (Land land : runtime.lands()) {
            if (land.dimension().equals(dimension)) {
                int highest = land.source().minY() + land.source().height() - 1;
                return runtime.biomes().of(land, runtime.biome(land, blockX, highest, blockZ));
            }
        }
        throw new IllegalArgumentException("Region '" + region.getLoadKey() + "' has no land here");
    }

    private ProceduralStream<IrisRegion> regions(ProceduralStream<IrisRegion> own) {
        return ProceduralStream.of((x, z) -> {
            IrisRegion region = regions.at((int) Math.floor(x), (int) Math.floor(z));
            return region == null ? own.get(x, z) : region;
        }, own);
    }

    private ProceduralStream<IrisBiome> surface(ProceduralStream<IrisBiome> own) {
        return ProceduralStream.of((x, z) -> surface(own, x, z), (x, y, z) -> {
            IrisBiome biome = biome((int) Math.floor(x), (int) Math.floor(z));
            return biome == null ? own.get(x, y, z) : biome;
        }, own);
    }

    private ProceduralStream<IrisBiome> caves(ProceduralStream<IrisBiome> own) {
        return ProceduralStream.of((x, z) -> surface(own, x, z), (x, y, z) -> {
            IrisBiome biome = biome((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z));
            return biome == null ? own.get(x, y, z) : biome;
        }, own);
    }

    private IrisBiome surface(ProceduralStream<IrisBiome> own, double x, double z) {
        IrisBiome biome = biome((int) Math.floor(x), (int) Math.floor(z));
        return biome == null ? own.get(x, z) : biome;
    }

    private LandColumns columns(int blockX, int blockZ) {
        return runtime.columns(blockX >> 4, blockZ >> 4);
    }

    /**
     * @param bottom the lowest Y of the world
     * @param top    the first Y above it
     * @param sea    the height of Iris' sea, counted from the bottom
     */
    record World(int bottom, int top, double sea) {
    }

    record Shown(ProceduralStream<IrisRegion> region, ProceduralStream<IrisBiome> base, ProceduralStream<IrisBiome> land,
                 ProceduralStream<IrisBiome> sea, ProceduralStream<IrisBiome> shore, ProceduralStream<IrisBiome> cave) {
    }
}
