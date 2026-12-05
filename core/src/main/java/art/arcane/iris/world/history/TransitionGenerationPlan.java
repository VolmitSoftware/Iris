package art.arcane.iris.world.history;

import java.util.Objects;
import java.util.Optional;
import art.arcane.iris.generation.transition.BoundaryGeometryInfluence;
import art.arcane.iris.generation.transition.TransitionSpecification;
import art.arcane.iris.generation.transition.EpochTransition;
import art.arcane.iris.generation.transition.TransitionColumn;
import art.arcane.iris.generation.transition.TransitionDisplacement;

public final class TransitionGenerationPlan implements EpochTransition {
    private final TransitionSpecification specification;
    private final GenerationBoundary boundary;
    private final TerrainBoundarySignatureStore.Snapshot terrainSignatures;
    private final TransitionBoundarySampler terrainSampler;
    private final TransitionBandIndex terrainBand;
    private final TerrainSample newTerrain;

    public TransitionGenerationPlan(
            TransitionSpecification specification,
            GenerationBoundary boundary,
            TerrainBoundarySignatureStore.Snapshot terrainSignatures
    ) {
        this.specification = Objects.requireNonNull(specification, "Transition specification");
        this.boundary = Objects.requireNonNull(boundary, "Generation boundary");
        this.terrainSignatures = Objects.requireNonNull(terrainSignatures, "Terrain signatures");
        if (!specification.boundaryIdentity().equals(boundary.identity())) {
            throw new IllegalArgumentException("Transition boundary identity does not match the frozen boundary");
        }
        if (specification.activationId() != terrainSignatures.activationId()) {
            throw new IllegalArgumentException("Terrain signatures belong to a different activation");
        }
        if (!specification.terrainSignatureIdentity().equals(terrainSignatures.identity())) {
            throw new IllegalArgumentException("Transition terrain signature identity does not match the snapshot");
        }
        if (specification.algorithmVersion() != GenerationTransition.CURRENT_ALGORITHM_VERSION) {
            throw new IllegalArgumentException("Unsupported generation transition algorithm version "
                    + specification.algorithmVersion());
        }
        terrainSampler = specification.widthBlocks() == 0 ? null : new TransitionBoundarySampler(
                specification.widthBlocks(),
                terrainSignatures
        );
        terrainBand = terrainSampler == null ? null : new TransitionBandIndex(boundary, terrainSampler);
        newTerrain = TerrainSample.newTerrain(specification.widthBlocks());
    }

    /**
     * The plan behind a transition generation reads, for history code that needs the saved boundary itself.
     */
    static TransitionGenerationPlan backing(EpochTransition transition) {
        if (transition == null || transition instanceof TransitionGenerationPlan) {
            return (TransitionGenerationPlan) transition;
        }
        throw new IllegalArgumentException("Transition " + transition.getClass().getName() + " is not backed by generation history");
    }

    public long activationId() {
        return specification.activationId();
    }

    public String oldEpochId() {
        return specification.oldEpochId();
    }

    public String newEpochId() {
        return specification.newEpochId();
    }

    public int widthBlocks() {
        return specification.widthBlocks();
    }

    public int algorithmVersion() {
        return specification.algorithmVersion();
    }

    public String boundaryIdentity() {
        return specification.boundaryIdentity();
    }

    @Override
    public TransitionSpecification specification() {
        return specification;
    }

    public GenerationBoundary boundary() {
        return boundary;
    }

    public TerrainBoundarySignatureStore.Snapshot terrainSignatures() {
        return terrainSignatures;
    }

    @Override
    public boolean isHistoricalChunk(int chunkX, int chunkZ) {
        return boundary.isHistoricalChunk(chunkX, chunkZ);
    }

    @Override
    public boolean isHistoricalBlock(int blockX, int blockZ) {
        return boundary.isHistoricalBlock(blockX, blockZ);
    }

    public double distanceToHistoricalChunks(int blockX, int blockZ) {
        return Math.min(terrainSampleAt(blockX, blockZ).distanceToHistoricalTerrain(), widthBlocks());
    }

    public double newEpochWeightAt(int blockX, int blockZ) {
        return terrainSampleAt(blockX, blockZ).newEpochWeight();
    }

    @Override
    public boolean allowsNewDiscreteContentAt(int blockX, int blockZ) {
        return !boundary.isHistoricalBlock(blockX, blockZ);
    }

    @Override
    public boolean hasTransitionAtChunk(int chunkX, int chunkZ) {
        return terrainBand != null && terrainBand.contains(chunkX, chunkZ);
    }

    @Override
    public BoundaryGeometryInfluence geometryAt(int blockX, int blockZ) {
        if (!hasTransitionAtChunk(blockX >> 4, blockZ >> 4)) {
            return BoundaryGeometryInfluence.none();
        }
        return terrainSampler.geometryAt(blockX, blockZ);
    }

    public TerrainSample terrainSampleAt(int blockX, int blockZ) {
        if (boundary.isHistoricalBlock(blockX, blockZ)) {
            return TerrainSample.historicalTerrain();
        }
        return hasTransitionAtChunk(blockX >> 4, blockZ >> 4) ? terrainSampler.sample(blockX, blockZ) : newTerrain;
    }

    @Override
    public Optional<String> historicalPhysicalBiomeKeyAt(int blockX, int blockY, int blockZ) {
        return historicalPhysicalBiomeKeyAt(blockX, blockY, blockZ, terrainSampleAt(blockX, blockZ));
    }

    public Optional<String> historicalPhysicalBiomeKeyAt(
            int blockX,
            int blockY,
            int blockZ,
            TerrainSample sample
    ) {
        Objects.requireNonNull(sample, "Terrain sample");
        return biomeKeyBesideBoundary(sample, widthBlocks(), blockY);
    }

    @Override
    public TransitionColumn columnAt(int blockX, int blockZ) {
        return new SampledColumn(terrainSampleAt(blockX, blockZ), widthBlocks());
    }

    @Override
    public TransitionDisplacement displacement(TransitionDisplacement.Sources sources) {
        return new TransitionDisplacementField(this, sources);
    }

    /**
     * A historical biome only reaches the first few blocks of new terrain beside the boundary.
     */
    private static Optional<String> biomeKeyBesideBoundary(TerrainSample sample, int widthBlocks, int blockY) {
        return sample.distanceToHistoricalTerrain() < Math.min(4, widthBlocks)
                ? sample.historicalPhysicalBiomeKeyAt(blockY) : Optional.empty();
    }

    @Override
    public boolean allowsNewFootprint(int minimumX, int minimumZ, int maximumX, int maximumZ) {
        if (minimumX > maximumX || minimumZ > maximumZ) {
            throw new IllegalArgumentException("Generation footprint bounds are inverted");
        }
        return !boundary.intersectsHistoricalBlocks(minimumX, minimumZ, maximumX, maximumZ);
    }

    long terrainCatalogProbeCount() {
        return terrainSampler == null ? 0L : terrainSampler.catalogProbeCount();
    }

    long terrainShardLoadCount() {
        return terrainSampler == null ? 0L : terrainSampler.shardLoadCount();
    }

    long terrainCandidateBuildCount() {
        return terrainSampler == null ? 0L : terrainSampler.candidateBuildCount();
    }

    private record SampledColumn(TerrainSample sample, int widthBlocks) implements TransitionColumn {
        @Override
        public double newEpochWeight() {
            return sample.newEpochWeight();
        }

        @Override
        public Optional<String> historicalPhysicalBiomeKeyAt(int blockY) {
            return biomeKeyBesideBoundary(sample, widthBlocks, blockY);
        }
    }

    public record TerrainSample(
            double distanceToHistoricalTerrain,
            double newEpochWeight,
            TerrainBoundarySignature nearestSignature,
            double historicalSurfaceHeight,
            double historicalOceanFloorHeight,
            double historicalUpperCeilingDepth
    ) {
        public TerrainSample {
            if (!Double.isFinite(distanceToHistoricalTerrain) || distanceToHistoricalTerrain < 0D) {
                throw new IllegalArgumentException("Historical terrain distance must be finite and non-negative");
            }
            if (!Double.isFinite(newEpochWeight) || newEpochWeight < 0D || newEpochWeight > 1D) {
                throw new IllegalArgumentException("New epoch weight must be between zero and one");
            }
            if (nearestSignature != null
                    && (!Double.isFinite(historicalSurfaceHeight)
                    || !Double.isFinite(historicalOceanFloorHeight)
                    || !Double.isFinite(historicalUpperCeilingDepth)
                    || historicalUpperCeilingDepth < 0D)) {
                throw new IllegalArgumentException("Historical terrain heights must be finite");
            }
        }

        static TerrainSample newTerrain(double distance) {
            return new TerrainSample(distance, 1D, null, 0D, 0D, 0D);
        }

        static TerrainSample historicalTerrain() {
            return new TerrainSample(0D, 0D, null, 0D, 0D, 0D);
        }

        public boolean hasHistoricalSignature() {
            return nearestSignature != null;
        }

        public Optional<String> historicalPhysicalBiomeKeyAt(int blockY) {
            if (nearestSignature == null || nearestSignature.sampleCount() == 0) {
                return Optional.empty();
            }
            TerrainBoundarySignature.VerticalLayout layout = nearestSignature.samples().layout();
            long offset = (long) blockY - layout.minimumY();
            long roundedIndex = Math.round(offset / (double) layout.sampleStep());
            int sampleIndex = (int) Math.max(0L, Math.min(roundedIndex, layout.sampleCount() - 1L));
            return Optional.of(nearestSignature.biomeAtSample(sampleIndex));
        }
    }
}
