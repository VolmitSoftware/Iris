package art.arcane.iris.generation.hydrology.plan;

import art.arcane.iris.generation.decoration.IrisDecorator;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyClimate;
import art.arcane.iris.generation.hydrology.config.IrisHydrology;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyDeformation;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyDrainage;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyLakes;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyMaterials;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyPonds;
import art.arcane.iris.generation.hydrology.config.IrisPondDams;
import art.arcane.iris.generation.hydrology.config.IrisPondNatural;
import art.arcane.iris.generation.hydrology.config.IrisPondSeeded;
import art.arcane.iris.generation.hydrology.config.IrisPondShore;
import art.arcane.iris.generation.hydrology.config.IrisBankStyle;
import art.arcane.iris.generation.hydrology.plan.HydrologyChecks.RangeFloor;
import art.arcane.iris.generation.hydrology.water.HydrologyTier;
import art.arcane.iris.generation.hydrology.water.LakeCandidate;
import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.generation.terrain.IrisMaterialPalette;

import java.util.List;
import java.util.Map;
import java.util.Objects;

import static art.arcane.iris.generation.hydrology.plan.HydrologyChecks.intRange;
import static art.arcane.iris.generation.hydrology.plan.HydrologyChecks.requireAreaOrder;
import static art.arcane.iris.generation.hydrology.plan.HydrologyChecks.requireAtLeast;
import static art.arcane.iris.generation.hydrology.plan.HydrologyChecks.requirePositive;
import static art.arcane.iris.generation.hydrology.plan.HydrologyChecks.requireShoreDepth;
import static art.arcane.iris.generation.hydrology.plan.HydrologyChecks.requireWithin;
import static art.arcane.iris.generation.hydrology.plan.HydrologyChecks.unit;
import static art.arcane.iris.generation.hydrology.plan.HydrologyContent.decorators;
import static art.arcane.iris.generation.hydrology.plan.HydrologyContent.materials;

public final class HydrologySettings {
    public static final float MAX_HALF_WIDTH = 64f;
    public static final int DELTA_STEP = 2;
    public static final int MAX_CAVE_POOL_RADIUS = 15;
    private static final int MAX_LAKE_AREA = LakeCandidate.MAX_EXTENT * LakeCandidate.MAX_EXTENT;
    private static final int MAX_PREFETCH_RINGS = 4;
    private static final int MAX_SEEDED_DENSITY = 64;

    private final long seed;
    private final int seaLevel;
    private final int minY;
    private final int maxY;
    private final boolean enabled;
    private final float density;
    private final Climate climate;
    private final Drainage drainage;
    private final List<HydrologyTier> tiers;
    private final Ponds ponds;
    private final Lakes lakes;
    private final Deformation deformation;
    private final Underground underground;
    private final HydrologyTier tidalTier;
    private final Map<String, IrisMaterialPalette> fluids;
    private final Map<String, String> seams;
    private final int prefetchRings;
    private final boolean persist;
    private final long fingerprint;

    private HydrologySettings(IrisHydrology config, long seed, int seaLevel, int minY, int maxY) {
        this.seed = seed;
        this.seaLevel = seaLevel;
        this.minY = minY;
        this.maxY = maxY;
        this.enabled = config.isEnabled();
        if (!Double.isFinite(config.getDensity()) || config.getDensity() < 0D || config.getDensity() > 1D) {
            throw new IllegalArgumentException("Hydrology density must be within 0..1, got " + config.getDensity());
        }
        this.density = (float) config.getDensity();
        this.climate = climate(config.getClimate());
        this.drainage = drainage(config.getDrainage());
        this.tiers = HydrologyTiers.compile(config.getTiers());
        this.ponds = ponds(config.getPonds());
        this.lakes = lakes(config.getLakes());
        this.deformation = deformation(config.getDeformation());
        this.underground = HydrologyUndergroundSettings.compile(config.getUnderground(), seaLevel, minY);
        this.tidalTier = HydrologyTiers.tidal(tiers, underground.seaInlets());
        this.fluids = HydrologyContent.fluids(config.getFluids());
        this.seams = HydrologyContent.seams(config.getFluids());
        this.prefetchRings = config.getPrefetchRings();
        this.persist = config.isPersist();
        requireBounds(config);
        requireFluidReferences();
        this.fingerprint = HydrologyFingerprint.of(this);
    }

    public static HydrologySettings compile(IrisHydrology config, long seed, int seaLevel, int minY, int maxY) {
        return new HydrologySettings(Objects.requireNonNull(config, "config"), seed, seaLevel, minY, maxY);
    }

    public long fingerprint() {
        return fingerprint;
    }

    public List<HydrologyTier> tiers() {
        return tiers;
    }

    public HydrologyTier tidalTier() {
        return tidalTier;
    }

    public HydrologyTier majorTier() {
        return tiers.get(tiers.size() - 1);
    }

    public HydrologyTier tierFor(float catchment) {
        for (int index = tiers.size() - 1; index > 0; index--) {
            HydrologyTier tier = tiers.get(index);
            if (catchment >= tier.minCatchment()) {
                return tier;
            }
        }
        return tiers.get(0);
    }

    public long seed() {
        return seed;
    }

    public int seaLevel() {
        return seaLevel;
    }

    public int minY() {
        return minY;
    }

    public int maxY() {
        return maxY;
    }

    public boolean enabled() {
        return enabled;
    }

    public float density() {
        return density;
    }

    public Climate climate() {
        return climate;
    }

    public Drainage drainage() {
        return drainage;
    }

    public Ponds ponds() {
        return ponds;
    }

    public Lakes lakes() {
        return lakes;
    }

    public Deformation deformation() {
        return deformation;
    }

    public Underground underground() {
        return underground;
    }

    public Map<String, IrisMaterialPalette> fluids() {
        return fluids;
    }

    public Map<String, String> seams() {
        return seams;
    }

    public int prefetchRings() {
        return prefetchRings;
    }

    public boolean persist() {
        return persist;
    }
    private static Climate climate(IrisHydrologyClimate config) {
        Objects.requireNonNull(config, "Hydrology climate is missing");
        IrisGeneratorStyle style = Objects.requireNonNull(config.getStyle(), "Hydrology climate.style is missing");
        float dryness = unit(config.getDryness(), "climate.dryness");
        float transition = unit(config.getTransition(), "climate.transition");
        float dryRainfall = unit(config.getDryRainfall(), "climate.dryRainfall");
        return new Climate(config.isEnabled(), style, dryness, transition, dryRainfall);
    }

    private static Drainage drainage(IrisHydrologyDrainage config) {
        return new Drainage((float) config.getFillEpsilon(), config.getBreachDepth(), config.isWetnessThinning(),
                (float) config.getMinHeadKeep(), (float) config.getHeadRelief(), (float) config.getSaturationCatchment());
    }

    private static Ponds ponds(IrisHydrologyPonds config) {
        IrisPondDams dams = config.getDams();
        return new Ponds(naturalPonds(config.getNatural()), seededPonds(config.getSeeded()),
                new PondDams(dams.isEnabled(), dams.getMaxRaise()),
                intRange(config.getFreeboard(), "ponds.freeboard", RangeFloor.NON_NEGATIVE),
                config.getDryDrawdown(), pondShore(config.getShore()), materials(config.getMaterials(), "ponds.materials"), config.getFluid(),
                decorators(config.getDecorators(), "ponds.decorators"));
    }

    private static NaturalPonds naturalPonds(IrisPondNatural config) {
        requireAreaOrder(config.getMinArea(), config.getMaxArea(), "ponds.natural");
        return new NaturalPonds(config.isEnabled(), (float) config.getKeep(), config.getMinArea(), config.getMaxArea(),
                (float) config.getMinDepth());
    }

    private static SeededPonds seededPonds(IrisPondSeeded config) {
        return new SeededPonds(config.isEnabled(), (float) config.getDensity(),
                intRange(config.getRadius(), "ponds.seeded.radius", RangeFloor.POSITIVE),
                intRange(config.getDepth(), "ponds.seeded.depth", RangeFloor.POSITIVE),
                (float) config.getMaxSlope(), config.isAlongChannels(),
                intRange(config.getChannelSpacing(), "ponds.seeded.channelSpacing", RangeFloor.POSITIVE));
    }

    private static PondShore pondShore(IrisPondShore config) {
        return new PondShore((float) config.getRoundness(), config.getShelf(), config.getTaper(), config.getMaxDepth());
    }

    private static Lakes lakes(IrisHydrologyLakes config) {
        requireAreaOrder(config.getMinArea(), config.getMaxArea(), "lakes");
        return new Lakes(config.isEnabled(), config.getMinArea(), config.getMaxArea());
    }

    private static Deformation deformation(IrisHydrologyDeformation config) {
        return new Deformation(config.getMaxFill(), (float) config.getBankSlope(), (float) config.getBankSteepFactor(),
                (float) config.getBankNoise(), config.isCaveMask());
    }

    public static void requireDecorators(List<IrisDecorator> decorators, String path) {
        HydrologyChecks.requireDecorators(decorators, path);
    }

    private void requireBounds(IrisHydrology config) {
        requireWithin(prefetchRings, 0, MAX_PREFETCH_RINGS, "prefetchRings");
        requirePositive(drainage.fillEpsilon(), "drainage.fillEpsilon");
        for (int index = 0; index < config.getTiers().size(); index++) {
            HydrologyTiers.requireTierBounds(config.getTiers().get(index), "tiers[" + index + "]");
        }
        double seeded = config.getPonds().getSeeded().getDensity();
        if (!(seeded >= 0D && seeded <= MAX_SEEDED_DENSITY)) {
            throw new IllegalArgumentException("Hydrology ponds.seeded.density must stay within 0.." + MAX_SEEDED_DENSITY + ", got " + seeded);
        }
        requireShoreDepth(ponds.materials(), "ponds.materials");
        requireAtLeast(deformation.maxFill(), 0, "deformation.maxFill");
        if (lakes.maxArea() > MAX_LAKE_AREA) {
            throw new IllegalArgumentException("Hydrology lakes.maxArea must not go above " + MAX_LAKE_AREA + " (" + LakeCandidate.MAX_EXTENT
                    + " by " + LakeCandidate.MAX_EXTENT + " blocks, the widest a lake can span), got " + lakes.maxArea());
        }
        requireAtLeast(underground.seaInlets().spacing(), 1, "underground.seaInlets.spacing");
        HydrologyUndergroundSettings.requireCavePoolBounds(underground.cavePools());
    }

    private void requireFluidReferences() {
        for (Map.Entry<String, String> seam : seams.entrySet()) {
            requireFluid(seam.getValue(), "the seam of fluid '" + seam.getKey() + "'");
            if (seams.containsKey(seam.getValue())) {
                throw new IllegalArgumentException("Hydrology fluid '" + seam.getValue() + "' is the seam of fluid '" + seam.getKey()
                        + "' and cannot name a seam of its own");
            }
        }
        for (HydrologyTier tier : tiers) {
            requireFillingFluid(tier.fluid(), "the fluid of tier '" + tier.name() + "'");
        }
        requireFillingFluid(ponds.fluid(), "ponds.fluid");
        requireFillingFluid(underground.cavePools().fluid(), "underground.cavePools.fluid");
        if (underground.cavePools().deepFluid() != null) {
            requireFillingFluid(underground.cavePools().deepFluid(), "underground.cavePools.deepFluid");
        }
        if (underground.caveSprings().enabled()) {
            requireFillingFluid(underground.caveSprings().fluid(), "underground.caveSprings.fluid");
        }
    }

    public void requireFillingFluid(String name, String field) {
        requireFluid(name, field);
        if (seams.containsValue(name)) {
            throw new IllegalArgumentException("Hydrology fluid '" + name + "' in " + field
                    + " is a seam profile; seams only line the edges of other fluids");
        }
    }

    private void requireFluid(String name, String field) {
        if (!fluids.containsKey(name)) {
            throw new IllegalArgumentException("Unknown hydrology fluid profile '" + name + "' in " + field + "; fluids defines " + fluids.keySet());
        }
    }

    public record FloatRange(float min, float max) {
    }

    public record IntRange(int min, int max) {
    }

    public record Climate(boolean enabled, IrisGeneratorStyle style, float dryness, float transition, float dryRainfall) {
        public double wetness(double noise) {
            if (!enabled || dryness <= 0f) {
                return 1D;
            }
            double half = 0.5D * transition;
            double share;
            if (half <= 0D) {
                share = noise < dryness ? 0D : 1D;
            } else {
                double t = Math.clamp((noise - dryness + half) / transition, 0D, 1D);
                share = t * t * (3D - 2D * t);
            }
            return dryRainfall + (1D - dryRainfall) * share;
        }
    }

    public record Drainage(float fillEpsilon, int breachDepth, boolean wetnessThinning, float minHeadKeep, float headRelief,
                           float saturationCatchment) {
    }

    public record NaturalPonds(boolean enabled, float keep, int minArea, int maxArea, float minDepth) {
    }

    public record SeededPonds(boolean enabled, float density, IntRange radius, IntRange depth, float maxSlope,
                              boolean alongChannels, IntRange channelSpacing) {
    }

    public record PondDams(boolean enabled, int maxRaise) {
    }

    public record PondShore(float roundness, int shelf, int taper, int maxDepth) {
    }

    public record Ponds(NaturalPonds natural, SeededPonds seeded, PondDams dams, IntRange freeboard,
                        int dryDrawdown, PondShore shore, IrisHydrologyMaterials materials, String fluid,
                        List<IrisDecorator> decorators) {
    }

    public record Lakes(boolean enabled, int minArea, int maxArea) {
    }

    public record Deformation(int maxFill, float bankSlope, float bankSteepFactor, float bankNoise, boolean caveMask) {
    }

    public record SeaInlets(boolean enabled, int spacing, IntRange length, int maximumBankHeight, FloatRange mouthHalfWidth,
                            FloatRange headHalfWidth, float taper, float widthVariation, float meanderWidth, IntRange depth, int bankBand,
                            IrisBankStyle bankStyle) {
    }

    public record Grottos(boolean enabled, int spacing, FloatRange radius, IntRange headroom, FloatRange mouthWidth, IntRange length, float roughness) {
    }

    public record CavePools(boolean enabled, float density, int minArea, int maxArea, int maxDepth, int radius,
                            IntRange freeboard, String fluid, String deepFluid, int deepFluidMaxY) {
    }

    public record CaveSprings(boolean enabled, float density, String fluid, int minDepthBelowSurface) {
    }

    public record Underground(SeaInlets seaInlets, Grottos grottos, CavePools cavePools, CaveSprings caveSprings) {
    }
}
