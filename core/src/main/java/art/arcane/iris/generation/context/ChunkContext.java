package art.arcane.iris.generation.context;

import art.arcane.iris.generation.land.LandColumns;
import art.arcane.iris.generation.land.LandPlan;
import art.arcane.iris.generation.land.LandRuntime;
import art.arcane.iris.generation.runtime.DimensionStackContext;
import art.arcane.iris.generation.runtime.DimensionStackLayout;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.EngineMetrics;
import art.arcane.iris.generation.hydrology.raster.ChunkWaterRaster;
import art.arcane.iris.generation.biome.FloatingIslandBoundarySampler;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.mantle.CaveTerrainSnapshot;
import art.arcane.iris.generation.stage.PostChanges;
import art.arcane.iris.world.history.FloatingBiomeOverlay;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.generation.terrain.Terrain3DColumn;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.nativelib.terrain.NativeBiome;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.iris.generation.concurrent.MultiBurst;

import java.util.function.BooleanSupplier;

public class ChunkContext {
    private boolean naturalTerrain = true;
    private Hunk<NativeBiome> terrainBiomes;
    private FloatingBiomeOverlay floatingBiomes;
    private CaveTerrainSnapshot caveTerrain;
    private PostChanges postChanges;
    private TransitionTerrainColumn[] transitionTerrain;
    private volatile ChunkWaterRaster waterRaster;
    private final int x;
    private final int z;
    private final IrisComplex complex;
    private final long generationSessionId;
    private final ChunkedDoubleDataCache height;
    private final int[] roundedHeight;
    private final ChunkedDataCache<IrisBiome> biome;
    private final ChunkedDataCache<IrisBiome> cave;
    private final ChunkedDataCache<NativeBlockState> rock;
    private final ChunkedDataCache<NativeBlockState> fluid;
    private final ChunkedDataCache<IrisRegion> region;
    private final FloatingIslandBoundarySampler floatingIslandBoundarySampler;
    private final LandPlan.Reach landReach;
    private final DimensionStackContext dimensionStackContext;
    private final DimensionStackLayout[] dimensionStackLayouts;
    private BooleanSupplier stopped;

    public ChunkContext(int x, int z, IrisComplex complex) {
        this(x, z, complex, 0L, true, PrefillPlan.NO_CAVE, null);
    }

    public ChunkContext(int x, int z, IrisComplex complex, boolean cache) {
        this(x, z, complex, 0L, cache, PrefillPlan.NO_CAVE, null);
    }

    public ChunkContext(int x, int z, IrisComplex complex, boolean cache, PrefillPlan prefillPlan, EngineMetrics metrics) {
        this(x, z, complex, 0L, cache, prefillPlan, metrics);
    }

    public ChunkContext(int x, int z, IrisComplex complex, long generationSessionId, boolean cache, PrefillPlan prefillPlan, EngineMetrics metrics) {
        this(x, z, complex, generationSessionId, cache, prefillPlan, metrics, null);
    }

    public ChunkContext(
            int x,
            int z,
            IrisComplex complex,
            long generationSessionId,
            boolean cache,
            PrefillPlan prefillPlan,
            EngineMetrics metrics,
            DimensionStackContext dimensionStackContext
    ) {
        this.x = x;
        this.z = z;
        this.complex = complex;
        this.generationSessionId = generationSessionId;
        LandRuntime land = complex.getLand();
        this.landReach = land == null ? null : land.plan().reach(x >> 4, z >> 4);
        this.height = new ChunkedDoubleDataCache(complex.getRawHeightStream(), x, z, cache);
        this.roundedHeight = new int[cache ? 256 : 0];
        this.biome = new ChunkedDataCache<>(complex.getTrueBiomeStream(), x, z, cache);
        this.cave = new ChunkedDataCache<>(complex.getCaveBiomeStream(), x, z, cache);
        this.rock = new ChunkedDataCache<>(complex.getRockStream(), x, z, cache);
        this.fluid = new ChunkedDataCache<>(complex.getFluidStream(), x, z, cache);
        this.region = new ChunkedDataCache<>(complex.getRegionStream(), x, z, cache);
        this.floatingIslandBoundarySampler = new FloatingIslandBoundarySampler((wx, wz) -> complex.getTrueBiomeStream().get(wx, wz));
        this.dimensionStackContext = dimensionStackContext;
        this.dimensionStackLayouts = dimensionStackContext == null ? null : new DimensionStackLayout[256];

        if (cache) {
            PrefillPlan resolvedPlan = prefillPlan == null ? PrefillPlan.NO_CAVE : prefillPlan;
            boolean capturePrefillMetric = metrics != null;
            long totalStartNanos = capturePrefillMetric ? System.nanoTime() : 0L;
            if (shouldPrefillAsync(resolvedPlan, complex.isPlatformMainThread())) {
                prefillAsync(resolvedPlan);
            } else {
                prefillSurface(resolvedPlan);
                prefillPalettes(resolvedPlan);
            }
            if (capturePrefillMetric) {
                metrics.getContextPrefill().put((System.nanoTime() - totalStartNanos) / 1_000_000D);
            }
        }
    }

    static boolean shouldPrefillAsync(PrefillPlan prefillPlan, boolean platformMainThread) {
        if (!platformMainThread || prefillPlan == PrefillPlan.NATURAL_TERRAIN || prefillPlan == PrefillPlan.NONE
                || !IrisPlatforms.isBound()) {
            return false;
        }

        return !MultiBurst.burst.ownsCurrentThread();
    }

    private void prefillSurface(PrefillPlan prefillPlan) {
        if (prefillPlan.height || prefillPlan.biome) {
            waterRaster();
        }
        if (prefillPlan.height) {
            height.fillRounded(roundedHeight);
        }
        if (prefillPlan.biome) {
            biome.fill();
        }
    }

    private void prefillPalettes(PrefillPlan prefillPlan) {
        if (prefillPlan.rock) {
            rock.fill();
        }
        if (prefillPlan.fluid) {
            fluid.fill();
        }
        if (prefillPlan.region) {
            region.fill();
        }
        if (prefillPlan.cave) {
            cave.fill();
        }
    }

    private void prefillAsync(PrefillPlan prefillPlan) {
        MultiBurst.Claim surface = MultiBurst.burst.claim(() -> prefillSurface(prefillPlan));
        MultiBurst.Claim palettes = MultiBurst.burst.claim(() -> prefillPalettes(prefillPlan));
        palettes.join();
        surface.join();
    }

    public void setTerrainBiomeOutput(Hunk<NativeBiome> terrainBiomes) {
        this.terrainBiomes = terrainBiomes;
    }

    public FloatingBiomeOverlay getFloatingBiomes() {
        return floatingBiomes;
    }

    public void setFloatingBiomes(FloatingBiomeOverlay floatingBiomes) {
        this.floatingBiomes = floatingBiomes;
    }

    public FloatingBiomeOverlay floatingBiomes(int height) {
        if (floatingBiomes == null) {
            floatingBiomes = new FloatingBiomeOverlay(height);
        }
        return floatingBiomes;
    }

    public CaveTerrainSnapshot getCaveTerrain() {
        return caveTerrain;
    }

    public void setCaveTerrain(CaveTerrainSnapshot caveTerrain) {
        this.caveTerrain = caveTerrain;
    }

    /** Null until the post stage ran on this chunk. */
    public PostChanges getPostChanges() {
        return postChanges;
    }

    public void setPostChanges(PostChanges postChanges) {
        this.postChanges = postChanges;
    }

    public void setTransitionTerrain(int localX, int localZ, Terrain3DColumn solids, int fluidHeight) {
        if (transitionTerrain == null) {
            transitionTerrain = new TransitionTerrainColumn[256];
        }
        transitionTerrain[(localZ << 4) | localX] = new TransitionTerrainColumn(solids, fluidHeight);
    }

    public TransitionTerrainColumn getTransitionTerrain(int localX, int localZ) {
        return transitionTerrain == null ? null : transitionTerrain[(localZ << 4) | localX];
    }

    public void setNaturalBiome(int localX, int y, int localZ, NativeBiome biome) {
        if (terrainBiomes != null) {
            terrainBiomes.setRaw(localX, y, localZ, biome);
        }
    }

    public boolean isNaturalTerrain() {
        return naturalTerrain;
    }

    /** For a view that may lose interest. Work that takes long then ends with a {@link GenerationStoppedException}. */
    public void stopWhen(BooleanSupplier stopped) {
        this.stopped = stopped;
    }

    public void checkStopped() {
        if (stopped != null && stopped.getAsBoolean()) {
            throw new GenerationStoppedException();
        }
    }

    public void beginContent() {
        naturalTerrain = false;
    }

    public int getX() {
        return x;
    }

    public int getZ() {
        return z;
    }

    public IrisComplex getComplex() {
        return complex;
    }

    /** The final ground of the land of other dimensions in this chunk, or null when it is all Iris. */
    public LandColumns landColumns() {
        return landReach == null ? null : complex.getLand().columns(x >> 4, z >> 4);
    }

    /** Whether the whole chunk is land of other dimensions, so that Iris makes nothing in it. */
    public boolean isAllLand() {
        return landReach == LandPlan.Reach.LAND;
    }

    public ChunkWaterRaster waterRaster() {
        ChunkWaterRaster known = waterRaster;
        if (known != null) {
            return known;
        }
        ChunkWaterRaster raster = isAllLand() ? ChunkWaterRaster.EMPTY : complex.getHydrologyRuntime().raster(x >> 4, z >> 4);
        if (!raster.provisional()) {
            waterRaster = raster;
        }
        return raster;
    }

    public FloatingIslandBoundarySampler getFloatingIslandBoundarySampler() {
        return floatingIslandBoundarySampler;
    }

    public long getGenerationSessionId() {
        return generationSessionId;
    }

    public ChunkedDoubleDataCache getHeight() {
        return height;
    }

    public void setTerrainHeight(int localX, int localZ, int terrainHeight) {
        height.setDouble(localX, localZ, terrainHeight);
        if (roundedHeight.length > 0) {
            roundedHeight[(localZ << 4) + localX] = terrainHeight;
        }
    }

    public int getRoundedHeight(int x, int z) {
        if (roundedHeight.length == 0) {
            return (int) Math.round(height.getDouble(x, z));
        }

        return roundedHeight[(z << 4) + x];
    }

    public ChunkedDataCache<IrisBiome> getBiome() {
        return biome;
    }

    public ChunkedDataCache<IrisBiome> getCave() {
        return cave;
    }

    public ChunkedDataCache<NativeBlockState> getRock() {
        return rock;
    }

    public ChunkedDataCache<NativeBlockState> getFluid() {
        return fluid;
    }

    public ChunkedDataCache<IrisRegion> getRegion() {
        return region;
    }

    public boolean hasDimensionStack() {
        return dimensionStackContext != null;
    }

    public DimensionStackLayout getDimensionStackLayout(int localX, int localZ) {
        if (dimensionStackContext == null) {
            return null;
        }
        int index = (localZ << 4) | localX;
        DimensionStackLayout layout = dimensionStackLayouts[index];
        if (layout == null) {
            layout = dimensionStackContext.sample(x + localX, z + localZ);
            dimensionStackLayouts[index] = layout;
        }
        return layout;
    }

    public enum PrefillPlan {
        ALL(true, true, true, true, true, true),
        NO_CAVE(true, true, false, true, true, true),
        NATURAL_TERRAIN(true, true, false, true, true, true),
        NONE(false, false, false, false, false, false);

        private final boolean height;
        private final boolean biome;
        private final boolean cave;
        private final boolean rock;
        private final boolean fluid;
        private final boolean region;

        PrefillPlan(boolean height, boolean biome, boolean cave, boolean rock, boolean fluid, boolean region) {
            this.height = height;
            this.biome = biome;
            this.cave = cave;
            this.rock = rock;
            this.fluid = fluid;
            this.region = region;
        }
    }

    public record TransitionTerrainColumn(Terrain3DColumn solids, int fluidHeight) {
    }
}
