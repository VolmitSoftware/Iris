package art.arcane.iris.generation.hydrology.plan;

import art.arcane.iris.generation.block.IrisBlockData;
import art.arcane.iris.generation.decoration.IrisDecorationPart;
import art.arcane.iris.generation.decoration.IrisDecorator;
import art.arcane.iris.generation.hydrology.config.IrisCavePools;
import art.arcane.iris.generation.hydrology.config.IrisCaveSprings;
import art.arcane.iris.generation.hydrology.config.IrisFluidProfile;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyClimate;
import art.arcane.iris.generation.hydrology.config.IrisHydrology;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyDeformation;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyDelta;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyBars;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyBed;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyContour;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyDrainage;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyMeander;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyEstuary;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyLakes;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyMaterials;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyPonds;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyRiverbed;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyFalls;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyRocks;
import art.arcane.iris.generation.hydrology.config.IrisHydrologySource;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyTier;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyValley;
import art.arcane.iris.generation.hydrology.config.IrisGrottos;
import art.arcane.iris.generation.hydrology.config.IrisSinkingRivers;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyUnderground;
import art.arcane.iris.generation.hydrology.config.IrisMeanderShape;
import art.arcane.iris.generation.hydrology.config.IrisPondDams;
import art.arcane.iris.generation.hydrology.config.IrisPondNatural;
import art.arcane.iris.generation.hydrology.config.IrisPondSeeded;
import art.arcane.iris.generation.hydrology.config.IrisPondShore;
import art.arcane.iris.generation.hydrology.config.IrisBankStyle;
import art.arcane.iris.generation.hydrology.config.IrisSeaInlets;
import art.arcane.iris.generation.hydrology.raster.WaterHeads;
import art.arcane.iris.generation.hydrology.water.HydrologyTier;
import art.arcane.iris.generation.hydrology.water.LakeCandidate;
import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import com.google.gson.Gson;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public final class HydrologySettings {
    private static final Gson PALETTE_JSON = new Gson();
    public static final int MIN_DENSITY = 0;
    public static final int MAX_DENSITY = 1;
    public static final int MIN_CLIMATE_SHARE = 0;
    public static final int MAX_CLIMATE_SHARE = 1;
    public static final int MIN_WIDTH_FACTOR = 0;
    public static final int MIN_DEPTH_RATIO = 0;
    public static final int MIN_STEP_HEIGHT = 1;
    public static final int MIN_SHORE_DEPTH = 1;
    public static final int MIN_FILL = 0;
    public static final int MIN_DECORATOR_CHANCE = 0;
    public static final int MAX_DECORATOR_CHANCE = 1;
    public static final int MIN_DECORATOR_STACK = 1;
    public static final int MIN_BANK_BAND = 0;
    public static final int MAX_BANK_BAND = 64;
    public static final int MIN_ESTUARY_LENGTH = 0;
    public static final int MAX_ESTUARY_LENGTH = 256;
    public static final int MIN_ESTUARY_FLARE = 1;
    public static final double MAX_ESTUARY_FLARE = 4D;
    public static final int MIN_DELTA_CHANNELS = 2;
    public static final int MAX_DELTA_CHANNELS = 4;
    public static final double MIN_DELTA_SPREAD = 10D;
    public static final double MAX_DELTA_SPREAD = 80D;
    public static final int MIN_DELTA_LENGTH = 8;
    public static final int MAX_DELTA_LENGTH = 384;
    public static final float MAX_HALF_WIDTH = 64f;
    public static final double MIN_BEND_LENGTH = 24D;
    /** Neighbouring windows only agree on the land this close to a river they share. */
    public static final double MAX_BEND_LENGTH = 320D;
    public static final double MAX_ARM_SIZE = 1D;
    public static final int DELTA_STEP = 2;
    public static final int DELTA_EDGE = 1;
    private static final int TIDAL_BASE_TIER = 1;
    private static final String TIDAL_TIER_NAME = "tidal";
    public static final int MIN_INLET_SPACING = 1;
    public static final double MIN_INLET_MOUTH = 2D;
    public static final double MAX_INLET_MOUTH = 32D;
    public static final double MIN_INLET_HEAD = 1D;
    public static final double MAX_INLET_HEAD = 8D;
    public static final int MIN_INLET_DEPTH = 2;
    public static final int MAX_INLET_DEPTH = 16;
    public static final int MIN_INLET_BANK_HEIGHT = 2;
    public static final int MAX_INLET_BANK_HEIGHT = 128;
    public static final double MIN_INLET_TAPER = 0.5D;
    public static final double MAX_INLET_TAPER = 4D;
    public static final double MIN_INLET_WIDTH_VARIATION = 0D;
    public static final double MAX_INLET_WIDTH_VARIATION = 0.5D;
    public static final double MIN_INLET_MEANDER_WIDTH = 1D;
    public static final double MAX_INLET_MEANDER_WIDTH = 16D;
    public static final int MIN_INLET_BANK_BAND = 4;
    public static final int MAX_INLET_BANK_BAND = 64;
    public static final int MIN_GROTTO_SPACING = 64;
    public static final double MIN_GROTTO_RADIUS = 2D;
    public static final double MAX_GROTTO_RADIUS = 16D;
    public static final int MIN_GROTTO_HEADROOM = 3;
    public static final int MAX_GROTTO_HEADROOM = 32;
    public static final double MIN_GROTTO_MOUTH = 3D;
    public static final double MAX_GROTTO_MOUTH = 24D;
    public static final int MIN_GROTTO_LENGTH = 1;
    public static final int MAX_GROTTO_LENGTH = 384;
    public static final double MIN_GROTTO_ROUGHNESS = 0D;
    public static final double MAX_GROTTO_ROUGHNESS = 1D;
    public static final int MIN_GROTTO_ARMS = 0;
    public static final int MAX_GROTTO_ARMS = 4;
    public static final double MIN_LINK_CHANCE = 0D;
    public static final double MAX_LINK_CHANCE = 1D;
    public static final double MIN_SINK_CHANCE = 0D;
    public static final double MAX_SINK_CHANCE = 1D;
    public static final int MIN_SINK_LENGTH = 64;
    public static final int MAX_SINK_LENGTH = 512;
    public static final int MIN_SINK_DROP = 8;
    public static final int MAX_SINK_DROP = 320;
    public static final int MIN_SINK_LOWEST_Y = -2032;
    public static final int MAX_SINK_LOWEST_Y = 2031;
    public static final double MIN_SINK_RADIUS = 2D;
    public static final double MAX_SINK_RADIUS = 16D;
    public static final int MIN_SINK_HEADROOM = 3;
    public static final int MAX_SINK_HEADROOM = 32;
    public static final int MIN_SINK_FALL = 2;
    public static final int MAX_SINK_FALL = 32;
    public static final double MIN_SINK_HALL = 6D;
    public static final double MAX_SINK_HALL = 32D;
    public static final double MIN_SINK_ROUGHNESS = 0D;
    public static final double MAX_SINK_ROUGHNESS = 1D;
    public static final int INLET_FLOOR = 1;
    public static final int INLET_LAST_STEP = (int) Math.ceil(WindowPlanner.CELL * Math.sqrt(2D));
    public static final double INLET_MEANDER_SCALE = 2.5D;
    public static final double INLET_MEANDER_MAX = 16D;
    public static final int MIN_CAVE_POOL_RADIUS = 1;
    public static final int MAX_CAVE_POOL_RADIUS = 22;
    public static final int MIN_CAVE_POOL_DEPTH = 1;
    public static final double MIN_CAVE_POOL_CHANCE = 0D;
    public static final double MAX_CAVE_POOL_CHANCE = 1D;
    private static final int CAVE_POOL_SPAN = 2 * MAX_CAVE_POOL_RADIUS + 1;
    public static final int MAX_CAVE_POOL_AREA = CAVE_POOL_SPAN * CAVE_POOL_SPAN;
    public static final int MIN_DEEP_FLUID_Y = -2032;
    public static final int MAX_DEEP_FLUID_Y = 2031;
    public static final int MIN_SPRING_DENSITY = 0;
    public static final double MAX_SPRING_DENSITY = 2D;
    public static final int MIN_SPRING_DEPTH = 0;
    public static final int MAX_SPRING_DEPTH = 256;
    public static final int MAX_REACH_EXTENT = WindowKey.SIZE;
    public static final int MAX_LAKE_SPAN = LakeCandidate.MAX_EXTENT;
    public static final int MAX_LAKE_AREA = MAX_LAKE_SPAN * MAX_LAKE_SPAN;
    public static final int MIN_PREFETCH_RINGS = 0;
    public static final int MAX_PREFETCH_RINGS = 4;
    public static final int MIN_SEEDED_DENSITY = 0;
    public static final int MAX_SEEDED_DENSITY = 64;
    public static final int MIN_WATERFALL_DROP = 2;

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
        if (!Double.isFinite(config.getDensity()) || config.getDensity() < MIN_DENSITY || config.getDensity() > MAX_DENSITY) {
            throw new IllegalArgumentException("Hydrology density must be within " + MIN_DENSITY + ".." + MAX_DENSITY + ", got "
                    + config.getDensity());
        }
        this.density = (float) config.getDensity();
        this.climate = climate(config.getClimate());
        this.drainage = drainage(config.getDrainage());
        this.tiers = tiers(config.getTiers());
        this.ponds = ponds(config.getPonds());
        this.lakes = lakes(config.getLakes());
        this.deformation = deformation(config.getDeformation());
        this.underground = underground(config.getUnderground());
        this.tidalTier = tidalTier(tiers.get(Math.min(TIDAL_BASE_TIER, tiers.size() - 1)), underground.seaInlets());
        this.fluids = fluids(config.getFluids());
        this.seams = seams(config.getFluids());
        this.prefetchRings = config.getPrefetchRings();
        this.persist = config.isPersist();
        requireBounds(config);
        requireFluidReferences();
        this.fingerprint = computeFingerprint();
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

    private static HydrologyTier tidalTier(HydrologyTier base, SeaInlets inlets) {
        return new HydrologyTier(TIDAL_TIER_NAME, base.minCatchment(), inlets.meanderWidth(), inlets.meanderWidth(), 0f, base.depthRatio(), 0, false,
                base.waterfallMinDrop(), base.stepHeight(), inlets.bankBand(), inlets.bankStyle(), new HydrologyTier.Estuary(0, 1f),
                new HydrologyTier.Delta(0, 0f, 0), base.materials(), base.fluid(), base.decorators());
    }

    private static Climate climate(IrisHydrologyClimate config) {
        Objects.requireNonNull(config, "Hydrology climate is missing");
        IrisGeneratorStyle style = Objects.requireNonNull(config.getStyle(), "Hydrology climate.style is missing");
        float dryness = climateShare(config.getDryness(), "climate.dryness");
        float transition = climateShare(config.getTransition(), "climate.transition");
        float dryRainfall = climateShare(config.getDryRainfall(), "climate.dryRainfall");
        return new Climate(config.isEnabled(), style, dryness, transition, dryRainfall);
    }

    private static float climateShare(double value, String field) {
        if (!Double.isFinite(value) || value < MIN_CLIMATE_SHARE || value > MAX_CLIMATE_SHARE) {
            throw new IllegalArgumentException("Hydrology " + field + " must be within " + MIN_CLIMATE_SHARE + ".." + MAX_CLIMATE_SHARE
                    + ", got " + value);
        }
        return (float) value;
    }

    private static Drainage drainage(IrisHydrologyDrainage config) {
        return new Drainage((float) config.getFillEpsilon(), config.getBreachDepth(), config.isWetnessThinning(),
                (float) config.getMinHeadKeep(), (float) config.getHeadRelief(), (float) config.getSaturationCatchment());
    }

    private static List<HydrologyTier> tiers(List<IrisHydrologyTier> configs) {
        if (configs == null || configs.isEmpty()) {
            throw new IllegalArgumentException("Hydrology needs at least one tier");
        }
        List<HydrologyTier> compiled = new ArrayList<>(configs.size());
        for (int index = 0; index < configs.size(); index++) {
            compiled.add(tier(configs.get(index), "tiers[" + index + "]"));
        }
        compiled.sort(Comparator.comparingDouble(HydrologyTier::minCatchment));
        requireDistinctCatchments(compiled);
        requireNoStepUpstream(compiled);
        return List.copyOf(compiled);
    }

    private static void requireDistinctCatchments(List<HydrologyTier> sorted) {
        for (int index = 1; index < sorted.size(); index++) {
            HydrologyTier lower = sorted.get(index - 1);
            HydrologyTier upper = sorted.get(index);
            if (lower.minCatchment() == upper.minCatchment()) {
                throw new IllegalArgumentException("Hydrology tiers '" + lower.name() + "' and '" + upper.name()
                        + "' share minCatchment " + upper.minCatchment() + "; every tier needs its own minCatchment");
            }
        }
    }

    private static void requireNoStepUpstream(List<HydrologyTier> sorted) {
        for (int index = 1; index < sorted.size(); index++) {
            HydrologyTier lower = sorted.get(index - 1);
            HydrologyTier upper = sorted.get(index);
            if (lower.stepHeight() > upper.stepHeight()) {
                throw new IllegalArgumentException("Hydrology tier '" + lower.name() + "' has stepHeight " + lower.stepHeight() + " above the larger tier '"
                        + upper.name() + "' with " + upper.stepHeight() + "; the water it feeds would stand above its own");
            }
        }
    }

    private static HydrologyTier tier(IrisHydrologyTier config, String field) {
        FloatRange halfWidth = floatRange(config.getHalfWidth(), field + ".halfWidth", RangeFloor.POSITIVE);
        if (halfWidth.max() > MAX_HALF_WIDTH) {
            throw new IllegalArgumentException("Hydrology range " + field + ".halfWidth must not go above " + MAX_HALF_WIDTH + ", got "
                    + config.getHalfWidth());
        }
        if (config.getBankBand() < MIN_BANK_BAND || config.getBankBand() > MAX_BANK_BAND) {
            throw new IllegalArgumentException("Hydrology " + field + ".bankBand must stay within " + MIN_BANK_BAND + ".." + MAX_BANK_BAND + ", got "
                    + config.getBankBand());
        }
        HydrologyTier tier = new HydrologyTier(config.getName(), (float) config.getMinCatchment(), halfWidth.min(), halfWidth.max(),
                (float) config.getWidthFactor(), (float) config.getDepthRatio(), config.getInset(), config.isCascades(),
                config.getWaterfallMinDrop(), config.getStepHeight(), config.getBankBand(), config.getBankStyle(),
                estuary(config.getEstuary(), field + ".estuary"), delta(config, halfWidth.max(), field + ".delta"),
                materials(config.getMaterials(), field + ".materials"), config.getFluid(), decorators(config.getDecorators(), field + ".decorators"),
                form(config, field));
        if (tier.bandReach() > MAX_BANK_BAND) {
            throw new IllegalArgumentException("Hydrology " + field + " reaches " + tier.bandReach() + " blocks from the water with bankBand, floodplain and bendAsymmetry; at most "
                    + MAX_BANK_BAND + " are allowed");
        }
        return tier;
    }

    private static HydrologyTier.Form form(IrisHydrologyTier config, String field) {
        HydrologyBounds.require(config, "widthVariation", field);
        HydrologyBounds.require(config, "bendAsymmetry", field);
        HydrologyBounds.require(config, "floodplain", field);
        return new HydrologyTier.Form((float) config.getWidthVariation(), (float) config.getBendAsymmetry(), config.getFloodplain(),
                required(config.getEdge(), field + ".edge"), contour(config.getContour(), field + ".contour"), bed(config.getBed(), field + ".bed"),
                config.isCoverCuts(), meander(config.getMeander(), field + ".meander"), bars(config.getBars(), field + ".bars"),
                rocks(config.getRocks(), field + ".rocks"), riverbed(config.getRiverbed(), field + ".riverbed"),
                valley(config.getValley(), field + ".valley"), source(config.getSource(), field + ".source"),
                config.isCleanShores(), falls(config.getFalls(), field + ".falls"));
    }

    private static HydrologyTier.Falls falls(IrisHydrologyFalls config, String field) {
        HydrologyBounds.requireAll(required(config, field), field);
        return new HydrologyTier.Falls(config.isEnabled(), (float) config.getRun(), (float) config.getSize(), (float) config.getRocks());
    }

    private static HydrologyTier.Valley valley(IrisHydrologyValley config, String field) {
        HydrologyBounds.requireAll(required(config, field), field);
        return new HydrologyTier.Valley(config.isEnabled(), (float) config.getPlain(), (float) config.getPlainPerWidth(), (float) config.getSlope(),
                (float) config.getVariation(), (float) config.getOuterSlope(), (float) config.getReach(), (float) config.getReachPerWidth());
    }

    private static HydrologyTier.Source source(IrisHydrologySource config, String field) {
        HydrologyBounds.requireAll(required(config, field), field);
        return new HydrologyTier.Source(config.getGrowth(), config.getMinLength());
    }

    private static HydrologyTier.Riverbed riverbed(IrisHydrologyRiverbed config, String field) {
        HydrologyBounds.requireAll(required(config, field), field);
        FloatRange armSize = floatRange(config.getArmSize(), field + ".armSize", RangeFloor.POSITIVE);
        requireWithin(armSize.max(), 0D, MAX_ARM_SIZE, field + ".armSize", config.getArmSize());
        return new HydrologyTier.Riverbed(config.isEnabled(), (float) config.getWater(), (float) config.getLean(), (float) config.getWander(),
                (float) config.getVariation(), (float) config.getArms(), armSize.min(), armSize.max(), (float) config.getOvergrown());
    }

    private static HydrologyTier.Rocks rocks(IrisHydrologyRocks config, String field) {
        HydrologyBounds.requireAll(required(config, field), field);
        return new HydrologyTier.Rocks(config.isEnabled(), (float) config.getDensity(), (float) config.getSize());
    }

    private static HydrologyTier.Bars bars(IrisHydrologyBars config, String field) {
        HydrologyBounds.requireAll(required(config, field), field);
        return new HydrologyTier.Bars(config.isEnabled(), (float) config.getMinHalfWidth(), (float) config.getReach());
    }

    private static HydrologyTier.Contour contour(IrisHydrologyContour config, String field) {
        HydrologyBounds.requireAll(required(config, field), field);
        return new HydrologyTier.Contour((float) config.getSpread(), (float) config.getWobble(), (float) config.getRoughness(),
                (float) config.getCutReach(), (float) config.getCutReachPerWidth());
    }

    private static HydrologyTier.Bed bed(IrisHydrologyBed config, String field) {
        HydrologyBounds.requireAll(required(config, field), field);
        return new HydrologyTier.Bed(required(config.getShape(), field + ".shape"), (float) config.getNoise());
    }

    private static HydrologyTier.Meander meander(IrisHydrologyMeander config, String field) {
        HydrologyBounds.requireAll(required(config, field), field);
        FloatRange bendLength = floatRange(config.getBendLength(), field + ".bendLength", RangeFloor.POSITIVE);
        requireWithin(bendLength.min(), MIN_BEND_LENGTH, MAX_BEND_LENGTH, field + ".bendLength", config.getBendLength());
        requireWithin(bendLength.max(), MIN_BEND_LENGTH, MAX_BEND_LENGTH, field + ".bendLength", config.getBendLength());
        return new HydrologyTier.Meander(required(config.getShape(), field + ".shape"), (float) config.getAngle(), (float) config.getWavelength(),
                (float) config.getIrregularity(), (float) config.getSkew(), (float) config.getFatness(), (float) config.getSteepSlope(),
                (float) config.getSmoothing(), bendLength.min(), bendLength.max());
    }

    private static <T> T required(T value, String field) {
        if (value == null) {
            throw new IllegalArgumentException("Hydrology " + field + " must be set");
        }
        return value;
    }

    private static HydrologyTier.Delta delta(IrisHydrologyTier tier, float maxHalfWidth, String field) {
        IrisHydrologyDelta config = tier.getDelta();
        String named = "Hydrology " + field + " of tier '" + tier.getName() + "'";
        if (config == null) {
            throw new IllegalArgumentException(named + " must be an object");
        }
        if (config.getChannels() != 0 && (config.getChannels() < MIN_DELTA_CHANNELS || config.getChannels() > MAX_DELTA_CHANNELS)) {
            throw new IllegalArgumentException(named + " has channels " + config.getChannels() + "; a delta has 0 channels (none) or "
                    + MIN_DELTA_CHANNELS + " to " + MAX_DELTA_CHANNELS);
        }
        if (!(config.getSpreadDegrees() >= MIN_DELTA_SPREAD && config.getSpreadDegrees() <= MAX_DELTA_SPREAD)) {
            throw new IllegalArgumentException(named + " has spreadDegrees " + config.getSpreadDegrees() + "; it must stay within "
                    + MIN_DELTA_SPREAD + ".." + MAX_DELTA_SPREAD);
        }
        if (config.getLength() < MIN_DELTA_LENGTH || config.getLength() > MAX_DELTA_LENGTH) {
            throw new IllegalArgumentException(named + " has length " + config.getLength() + "; it must stay within "
                    + MIN_DELTA_LENGTH + ".." + MAX_DELTA_LENGTH);
        }
        long extent = (long) config.getLength() + DELTA_STEP + (long) Math.ceil(maxHalfWidth) + tier.getBankBand() + DELTA_EDGE;
        if (config.getChannels() > 0 && extent > MAX_REACH_EXTENT) {
            throw new IllegalArgumentException(named + " reaches " + extent + " blocks from its sea end (length " + config.getLength()
                    + " + " + DELTA_STEP + " for the last step + halfWidth max " + maxHalfWidth + " + bankBand " + tier.getBankBand()
                    + " + " + DELTA_EDGE + "); a delta channel and its banks must stay within " + MAX_REACH_EXTENT + " blocks");
        }
        return new HydrologyTier.Delta(config.getChannels(), (float) config.getSpreadDegrees(), config.getLength());
    }

    private static HydrologyTier.Estuary estuary(IrisHydrologyEstuary config, String field) {
        if (config == null) {
            throw new IllegalArgumentException("Hydrology " + field + " must be an object");
        }
        if (config.getLength() < MIN_ESTUARY_LENGTH || config.getLength() > MAX_ESTUARY_LENGTH) {
            throw new IllegalArgumentException("Hydrology " + field + ".length must stay within " + MIN_ESTUARY_LENGTH + ".." + MAX_ESTUARY_LENGTH + ", got "
                    + config.getLength());
        }
        if (!(config.getFlare() >= MIN_ESTUARY_FLARE && config.getFlare() <= MAX_ESTUARY_FLARE)) {
            throw new IllegalArgumentException("Hydrology " + field + ".flare must stay within " + MIN_ESTUARY_FLARE + ".." + MAX_ESTUARY_FLARE + ", got "
                    + config.getFlare());
        }
        return new HydrologyTier.Estuary(config.getLength(), (float) config.getFlare());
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

    private Underground underground(IrisHydrologyUnderground config) {
        return new Underground(seaInlets(config.getSeaInlets()), grottos(config.getGrottos()), sinkingRivers(config.getSinkingRivers()),
                trimmed(config.getPassages()), cavePools(config.getCavePools()), caveSprings(config.getCaveSprings()));
    }

    private static String trimmed(String value) {
        return value == null ? "" : value.trim();
    }

    private SinkingRivers sinkingRivers(IrisSinkingRivers config) {
        SinkingRivers rivers = new SinkingRivers(config.isEnabled(), (float) config.getChance(),
                intRange(config.getLength(), "underground.sinkingRivers.length", RangeFloor.POSITIVE),
                intRange(config.getDrop(), "underground.sinkingRivers.drop", RangeFloor.POSITIVE), config.getLowestY(),
                floatRange(config.getRadius(), "underground.sinkingRivers.radius", RangeFloor.POSITIVE),
                intRange(config.getHeadroom(), "underground.sinkingRivers.headroom", RangeFloor.POSITIVE),
                intRange(config.getFallHeight(), "underground.sinkingRivers.fallHeight", RangeFloor.POSITIVE),
                floatRange(config.getHallRadius(), "underground.sinkingRivers.hallRadius", RangeFloor.POSITIVE),
                (float) config.getLinkChance(), (float) config.getRoughness(), trimmed(config.getBiome()));
        requireScalarWithin(config.getChance(), MIN_SINK_CHANCE, MAX_SINK_CHANCE, "underground.sinkingRivers.chance");
        requireWithin(rivers.length(), MIN_SINK_LENGTH, MAX_SINK_LENGTH, "underground.sinkingRivers.length");
        requireWithin(rivers.drop(), MIN_SINK_DROP, MAX_SINK_DROP, "underground.sinkingRivers.drop");
        requireWithin(rivers.lowestY(), MIN_SINK_LOWEST_Y, MAX_SINK_LOWEST_Y, "underground.sinkingRivers.lowestY");
        requireWithin(rivers.radius(), MIN_SINK_RADIUS, MAX_SINK_RADIUS, "underground.sinkingRivers.radius", config.getRadius());
        requireWithin(rivers.headroom(), MIN_SINK_HEADROOM, MAX_SINK_HEADROOM, "underground.sinkingRivers.headroom");
        requireWithin(rivers.fallHeight(), MIN_SINK_FALL, MAX_SINK_FALL, "underground.sinkingRivers.fallHeight");
        requireWithin(rivers.hallRadius(), MIN_SINK_HALL, MAX_SINK_HALL, "underground.sinkingRivers.hallRadius", config.getHallRadius());
        requireScalarWithin(config.getLinkChance(), MIN_LINK_CHANCE, MAX_LINK_CHANCE, "underground.sinkingRivers.linkChance");
        requireScalarWithin(config.getRoughness(), MIN_SINK_ROUGHNESS, MAX_SINK_ROUGHNESS, "underground.sinkingRivers.roughness");
        return rivers;
    }

    private static void requireWithin(IntRange range, int min, int max, String field) {
        requireWithin(range.min(), min, max, field);
        requireWithin(range.max(), min, max, field);
    }

    private static void requireWithin(FloatRange range, double min, double max, String field, List<? extends Number> written) {
        requireWithin(range.min(), min, max, field, written);
        requireWithin(range.max(), min, max, field, written);
    }

    private Grottos grottos(IrisGrottos config) {
        Grottos grottos = new Grottos(config.isEnabled(), config.getSpacing(),
                floatRange(config.getRadius(), "underground.grottos.radius", RangeFloor.POSITIVE),
                intRange(config.getHeadroom(), "underground.grottos.headroom", RangeFloor.POSITIVE),
                floatRange(config.getMouthWidth(), "underground.grottos.mouthWidth", RangeFloor.POSITIVE),
                intRange(config.getLength(), "underground.grottos.length", RangeFloor.POSITIVE), (float) config.getRoughness(),
                config.getArms(), (float) config.getLinkChance(), trimmed(config.getBiome()));
        requireWithin(grottos.spacing(), MIN_GROTTO_SPACING, Integer.MAX_VALUE, "underground.grottos.spacing");
        requireWithin(grottos.radius().min(), MIN_GROTTO_RADIUS, MAX_GROTTO_RADIUS, "underground.grottos.radius", config.getRadius());
        requireWithin(grottos.radius().max(), MIN_GROTTO_RADIUS, MAX_GROTTO_RADIUS, "underground.grottos.radius", config.getRadius());
        requireWithin(grottos.headroom().min(), MIN_GROTTO_HEADROOM, MAX_GROTTO_HEADROOM, "underground.grottos.headroom");
        requireWithin(grottos.headroom().max(), MIN_GROTTO_HEADROOM, MAX_GROTTO_HEADROOM, "underground.grottos.headroom");
        requireWithin(grottos.mouthWidth().min(), MIN_GROTTO_MOUTH, MAX_GROTTO_MOUTH, "underground.grottos.mouthWidth", config.getMouthWidth());
        requireWithin(grottos.mouthWidth().max(), MIN_GROTTO_MOUTH, MAX_GROTTO_MOUTH, "underground.grottos.mouthWidth", config.getMouthWidth());
        requireWithin(grottos.length().max(), MIN_GROTTO_LENGTH, MAX_GROTTO_LENGTH, "underground.grottos.length");
        requireScalarWithin(config.getRoughness(), MIN_GROTTO_ROUGHNESS, MAX_GROTTO_ROUGHNESS, "underground.grottos.roughness");
        requireWithin(grottos.arms(), MIN_GROTTO_ARMS, MAX_GROTTO_ARMS, "underground.grottos.arms");
        requireScalarWithin(config.getLinkChance(), MIN_LINK_CHANCE, MAX_LINK_CHANCE, "underground.grottos.linkChance");
        return grottos;
    }

    private SeaInlets seaInlets(IrisSeaInlets config) {
        SeaInlets inlets = new SeaInlets(config.isEnabled(), config.getSpacing(),
                intRange(config.getLength(), "underground.seaInlets.length", RangeFloor.POSITIVE),
                config.getMaximumBankHeight(),
                floatRange(config.getMouthHalfWidth(), "underground.seaInlets.mouthHalfWidth", RangeFloor.POSITIVE),
                floatRange(config.getHeadHalfWidth(), "underground.seaInlets.headHalfWidth", RangeFloor.POSITIVE),
                (float) config.getTaper(), (float) config.getWidthVariation(), (float) config.getMeanderWidth(),
                intRange(config.getDepth(), "underground.seaInlets.depth", RangeFloor.POSITIVE),
                config.getBankBand(), Objects.requireNonNull(config.getBankStyle(), "Hydrology underground.seaInlets.bankStyle is missing"));
        requireWithin(inlets.mouthHalfWidth().min(), MIN_INLET_MOUTH, MAX_INLET_MOUTH, "underground.seaInlets.mouthHalfWidth", config.getMouthHalfWidth());
        requireWithin(inlets.mouthHalfWidth().max(), MIN_INLET_MOUTH, MAX_INLET_MOUTH, "underground.seaInlets.mouthHalfWidth", config.getMouthHalfWidth());
        requireWithin(inlets.headHalfWidth().min(), MIN_INLET_HEAD, MAX_INLET_HEAD, "underground.seaInlets.headHalfWidth", config.getHeadHalfWidth());
        requireWithin(inlets.headHalfWidth().max(), MIN_INLET_HEAD, MAX_INLET_HEAD, "underground.seaInlets.headHalfWidth", config.getHeadHalfWidth());
        requireWithin(inlets.depth().min(), MIN_INLET_DEPTH, MAX_INLET_DEPTH, "underground.seaInlets.depth", config.getDepth());
        requireWithin(inlets.depth().max(), MIN_INLET_DEPTH, MAX_INLET_DEPTH, "underground.seaInlets.depth", config.getDepth());
        requireWithin(inlets.maximumBankHeight(), MIN_INLET_BANK_HEIGHT, MAX_INLET_BANK_HEIGHT, "underground.seaInlets.maximumBankHeight");
        requireScalarWithin(config.getTaper(), MIN_INLET_TAPER, MAX_INLET_TAPER, "underground.seaInlets.taper");
        requireScalarWithin(config.getWidthVariation(), MIN_INLET_WIDTH_VARIATION, MAX_INLET_WIDTH_VARIATION, "underground.seaInlets.widthVariation");
        requireScalarWithin(config.getMeanderWidth(), MIN_INLET_MEANDER_WIDTH, MAX_INLET_MEANDER_WIDTH, "underground.seaInlets.meanderWidth");
        requireWithin(inlets.bankBand(), MIN_INLET_BANK_BAND, MAX_INLET_BANK_BAND, "underground.seaInlets.bankBand");
        if (inlets.mouthHalfWidth().min() < inlets.headHalfWidth().max()) {
            throw new IllegalArgumentException("Hydrology underground.seaInlets.mouthHalfWidth min " + inlets.mouthHalfWidth().min()
                    + " must not be below headHalfWidth max " + inlets.headHalfWidth().max() + ": an inlet narrows inland");
        }
        if (inlets.enabled() && seaLevel > minY && seaLevel - inlets.depth().max() - INLET_FLOOR <= minY) {
            throw new IllegalArgumentException("Hydrology underground.seaInlets.depth max " + inlets.depth().max()
                    + " puts the inlet floor below the world bottom " + minY + " (sea level " + seaLevel + ")");
        }
        long meander = (long) Math.ceil(Math.min(INLET_MEANDER_MAX, INLET_MEANDER_SCALE * (inlets.meanderWidth() + 1f)));
        long extent = (long) inlets.length().max() + INLET_LAST_STEP + meander + (long) Math.ceil(inlets.mouthHalfWidth().max()) + inlets.bankBand();
        if (extent > MAX_REACH_EXTENT) {
            throw new IllegalArgumentException("Hydrology underground.seaInlets reach " + extent + " blocks from the coast (length max "
                    + inlets.length().max() + " + " + INLET_LAST_STEP + " for the last step + " + meander + " for the meander + mouthHalfWidth max "
                    + inlets.mouthHalfWidth().max() + " + bankBand " + inlets.bankBand() + "); an inlet must stay within " + MAX_REACH_EXTENT + " blocks");
        }
        return inlets;
    }

    private static void requireScalarWithin(double value, double min, double max, String field) {
        if (!Double.isFinite(value) || value < min || value > max) {
            throw new IllegalArgumentException("Hydrology " + field + " must stay within " + min + ".." + max + ", got " + value);
        }
    }

    private static void requireWithin(double value, double min, double max, String field, List<? extends Number> written) {
        if (value < min || value > max) {
            throw new IllegalArgumentException("Hydrology range " + field + " must stay within " + min + ".." + max + ", got " + written);
        }
    }

    private static CavePools cavePools(IrisCavePools config) {
        requireAreaOrder(config.getMinArea(), config.getMaxArea(), "underground.cavePools");
        if (config.isEnabled() && (config.getRadius() < MIN_CAVE_POOL_RADIUS || config.getRadius() > MAX_CAVE_POOL_RADIUS)) {
            throw new IllegalArgumentException("Hydrology underground.cavePools.radius must stay within " + MIN_CAVE_POOL_RADIUS + ".." + MAX_CAVE_POOL_RADIUS
                    + ", got " + config.getRadius());
        }
        if (config.isEnabled() && config.getMaxDepth() < MIN_CAVE_POOL_DEPTH) {
            throw new IllegalArgumentException("Hydrology underground.cavePools.maxDepth must be at least " + MIN_CAVE_POOL_DEPTH
                    + ", got " + config.getMaxDepth());
        }
        requireScalarWithin(config.getStreamChance(), MIN_CAVE_POOL_CHANCE, MAX_CAVE_POOL_CHANCE, "underground.cavePools.streamChance");
        requireScalarWithin(config.getInletChance(), MIN_CAVE_POOL_CHANCE, MAX_CAVE_POOL_CHANCE, "underground.cavePools.inletChance");
        return new CavePools(config.isEnabled(), (float) config.getDensity(), config.getMinArea(), config.getMaxArea(),
                config.getMaxDepth(), config.getRadius(),
                intRange(config.getFreeboard(), "underground.cavePools.freeboard", RangeFloor.NON_NEGATIVE),
                config.getFluid(), blankToNull(config.getDeepFluid()), config.getDeepFluidMaxY(),
                config.getStreamChance(), config.getInletChance());
    }

    private static CaveSprings caveSprings(IrisCaveSprings config) {
        if (config.isEnabled()) {
            if (!(Double.isFinite(config.getDensity()) && config.getDensity() >= MIN_SPRING_DENSITY && config.getDensity() <= MAX_SPRING_DENSITY)) {
                throw new IllegalArgumentException("Hydrology underground.caveSprings.density must stay within " + MIN_SPRING_DENSITY + ".." + MAX_SPRING_DENSITY
                        + ", got " + config.getDensity());
            }
            requireWithin(config.getMinDepthBelowSurface(), MIN_SPRING_DEPTH, MAX_SPRING_DEPTH, "underground.caveSprings.minDepthBelowSurface");
        }
        return new CaveSprings(config.isEnabled(), (float) config.getDensity(), config.getFluid(), config.getMinDepthBelowSurface());
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private static Map<String, IrisMaterialPalette> fluids(List<IrisFluidProfile> profiles) {
        Map<String, IrisMaterialPalette> compiled = new LinkedHashMap<>();
        for (int index = 0; index < profiles.size(); index++) {
            IrisFluidProfile profile = profiles.get(index);
            String field = "fluids[" + index + "]";
            if (compiled.containsKey(profile.getName())) {
                throw new IllegalArgumentException("Duplicate hydrology fluid profile '" + profile.getName() + "' in " + field + ".name");
            }
            compiled.put(profile.getName(), requirePalette(profile, field + ".palette"));
        }
        return Collections.unmodifiableMap(compiled);
    }

    private static Map<String, String> seams(List<IrisFluidProfile> profiles) {
        Map<String, String> seams = new LinkedHashMap<>();
        for (IrisFluidProfile profile : profiles) {
            if (profile.getSeam() != null && !profile.getSeam().isBlank()) {
                seams.put(profile.getName(), profile.getSeam());
            }
        }
        return Collections.unmodifiableMap(seams);
    }

    private static IrisMaterialPalette requirePalette(IrisFluidProfile profile, String field) {
        IrisMaterialPalette palette = profile.getPalette();
        if (palette == null || unwritten(palette)) {
            throw new IllegalArgumentException("Hydrology fluid profile '" + profile.getName() + "' has no blocks in " + field
                    + ": its \"palette\" list is missing, misspelt or empty; write it as a palette object such as"
                    + " {\"palette\": [{\"block\": \"minecraft:water\"}]}");
        }
        return copy(palette, IrisMaterialPalette.class);
    }

    private static IrisHydrologyMaterials materials(IrisHydrologyMaterials config, String field) {
        if (config == null) {
            return null;
        }
        requireWrittenPalette(config.getBed(), field + ".bed");
        requireWrittenPalette(config.getShore(), field + ".shore");
        requireWrittenPalette(config.getBank(), field + ".bank");
        requireWrittenPalette(config.getRock(), field + ".rock");
        return copy(config, IrisHydrologyMaterials.class);
    }

    private static List<IrisDecorator> decorators(List<IrisDecorator> configs, String field) {
        requireDecorators(configs, "Hydrology " + field);
        if (configs == null) {
            return List.of();
        }
        List<IrisDecorator> compiled = new ArrayList<>(configs.size());
        for (IrisDecorator decorator : configs) {
            compiled.add(copy(decorator, IrisDecorator.class));
        }
        return List.copyOf(compiled);
    }

    public static void requireDecorators(List<IrisDecorator> decorators, String path) {
        if (decorators == null) {
            return;
        }
        for (int index = 0; index < decorators.size(); index++) {
            requireDecorator(decorators.get(index), path + "[" + index + "]");
        }
    }

    private static void requireDecorator(IrisDecorator decorator, String path) {
        if (decorator == null) {
            throw new IllegalArgumentException(path + " is empty; write it as a decorator object");
        }
        IrisDecorationPart part = decorator.getPartOf();
        boolean water = part == IrisDecorationPart.SEA_FLOOR || part == IrisDecorationPart.SEA_SURFACE || part == IrisDecorationPart.SHORE_LINE;
        if (!water) {
            throw new IllegalArgumentException(path + ".partOf is " + part + "; water decorators grow on SEA_FLOOR (the bed under the water),"
                    + " SEA_SURFACE (still water) or SHORE_LINE (dry ground beside the water)");
        }
        if (decorator.getPalette() == null || decorator.getPalette().isEmpty()) {
            throw new IllegalArgumentException(path + ".palette has no blocks: its list is empty;"
                    + " write it as [{\"block\": \"minecraft:seagrass\"}]");
        }
        if (new IrisDecorator().getPalette().equals(decorator.getPalette())) {
            throw new IllegalArgumentException(path + ".palette is missing or misspelt, so it would grow the default 'grass';"
                    + " write it as [{\"block\": \"minecraft:seagrass\"}], naming grass as minecraft:short_grass");
        }
        requireBlockNames(decorator.getPalette(), path + ".palette");
        requireBlockNames(decorator.getTopPalette(), path + ".topPalette");
        requireBlockNames(decorator.getWhitelist(), path + ".whitelist");
        requireBlockNames(decorator.getBlacklist(), path + ".blacklist");
        if (decorator.getForceBlock() != null) {
            throw new IllegalArgumentException(path + ".forceBlock is not allowed: it would replace the ground that holds the water");
        }
        if (!(decorator.getChance() >= MIN_DECORATOR_CHANCE && decorator.getChance() <= MAX_DECORATOR_CHANCE)) {
            throw new IllegalArgumentException(path + ".chance must stay within " + MIN_DECORATOR_CHANCE + ".." + MAX_DECORATOR_CHANCE
                    + ", got " + decorator.getChance());
        }
        if (decorator.getStackMin() < MIN_DECORATOR_STACK || decorator.getStackMin() > decorator.getStackMax()) {
            throw new IllegalArgumentException(path + " needs " + MIN_DECORATOR_STACK + " <= stackMin <= stackMax, got stackMin " + decorator.getStackMin()
                    + " and stackMax " + decorator.getStackMax());
        }
    }

    private static void requireBlockNames(List<IrisBlockData> blocks, String path) {
        if (blocks == null) {
            return;
        }
        for (int index = 0; index < blocks.size(); index++) {
            IrisBlockData block = blocks.get(index);
            if (block == null || block.getBlock() == null || block.getBlock().isBlank()) {
                throw new IllegalArgumentException(path + "[" + index + "] names no block");
            }
        }
    }

    private static void requireWrittenPalette(IrisMaterialPalette palette, String field) {
        if (palette != null && unwritten(palette)) {
            throw new IllegalArgumentException("Hydrology " + field + " has no blocks: its \"palette\" list is missing, misspelt or empty;"
                    + " write it as {\"palette\": [{\"block\": \"minecraft:sand\"}]} or leave it unset to keep the biome's layers");
        }
    }

    private static boolean unwritten(IrisMaterialPalette palette) {
        return palette.getPalette() == null || palette.getPalette().isEmpty() || palette.isFallbackPalette();
    }

    private static <T> T copy(T value, Class<T> type) {
        return PALETTE_JSON.fromJson(PALETTE_JSON.toJson(value), type);
    }

    private static void requireAreaOrder(int minArea, int maxArea, String field) {
        if (minArea > maxArea) {
            throw new IllegalArgumentException("Hydrology " + field + ".minArea " + minArea + " is above " + field + ".maxArea " + maxArea);
        }
    }

    private static FloatRange floatRange(List<Double> values, String field, RangeFloor floor) {
        requirePair(values, field, floor);
        return new FloatRange(values.get(0).floatValue(), values.get(1).floatValue());
    }

    private static IntRange intRange(List<Integer> values, String field, RangeFloor floor) {
        requirePair(values, field, floor);
        return new IntRange(values.get(0), values.get(1));
    }

    private static void requirePair(List<? extends Number> values, String field, RangeFloor floor) {
        if (values == null || values.size() != 2 || values.get(0) == null || values.get(1) == null) {
            throw new IllegalArgumentException("Hydrology range " + field + " must be written as [min, max], got " + values);
        }
        double min = values.get(0).doubleValue();
        if (min > values.get(1).doubleValue()) {
            throw new IllegalArgumentException("Hydrology range " + field + " has its min above its max: " + values);
        }
        boolean belowFloor = switch (floor) {
            case NON_NEGATIVE -> min < 0D;
            case POSITIVE -> min <= 0D;
        };
        if (belowFloor) {
            throw new IllegalArgumentException("Hydrology range " + field + " must " + floor.requirement + ", got " + values);
        }
    }

    private void requireBounds(IrisHydrology config) {
        requireWithin(prefetchRings, MIN_PREFETCH_RINGS, MAX_PREFETCH_RINGS, "prefetchRings");
        requirePositive(drainage.fillEpsilon(), "drainage.fillEpsilon");
        for (int index = 0; index < config.getTiers().size(); index++) {
            requireTierBounds(config.getTiers().get(index), "tiers[" + index + "]");
        }
        double seeded = config.getPonds().getSeeded().getDensity();
        if (!(seeded >= MIN_SEEDED_DENSITY && seeded <= MAX_SEEDED_DENSITY)) {
            throw new IllegalArgumentException("Hydrology ponds.seeded.density must stay within " + MIN_SEEDED_DENSITY + ".." + MAX_SEEDED_DENSITY
                    + ", got " + seeded);
        }
        requireShoreDepth(ponds.materials(), "ponds.materials");
        requireAtLeast(deformation.maxFill(), MIN_FILL, "deformation.maxFill");
        if (lakes.maxArea() > MAX_LAKE_AREA) {
            throw new IllegalArgumentException("Hydrology lakes.maxArea must not go above " + MAX_LAKE_AREA + " (" + MAX_LAKE_SPAN
                    + " by " + MAX_LAKE_SPAN + " blocks, the widest a lake can span), got " + lakes.maxArea());
        }
        requireAtLeast(underground.seaInlets().spacing(), MIN_INLET_SPACING, "underground.seaInlets.spacing");
        requireCavePoolBounds(underground.cavePools());
    }

    private static void requireTierBounds(IrisHydrologyTier config, String field) {
        requireAtLeast(config.getWidthFactor(), MIN_WIDTH_FACTOR, field + ".widthFactor");
        requireAtLeast(config.getDepthRatio(), MIN_DEPTH_RATIO, field + ".depthRatio");
        requireAtLeast(config.getWaterfallMinDrop(), MIN_WATERFALL_DROP, field + ".waterfallMinDrop");
        requireWithin(config.getStepHeight(), MIN_STEP_HEIGHT, WaterHeads.STANDING_STEP, field + ".stepHeight");
        requireShoreDepth(config.getMaterials(), field + ".materials");
    }

    private static void requireShoreDepth(IrisHydrologyMaterials materials, String field) {
        if (materials != null) {
            requireAtLeast(materials.getShoreDepth(), MIN_SHORE_DEPTH, field + ".shoreDepth");
        }
    }

    private static void requireCavePoolBounds(CavePools pools) {
        if (!pools.enabled()) {
            return;
        }
        if (pools.deepFluid() != null) {
            requireWithin(pools.deepFluidMaxY(), MIN_DEEP_FLUID_Y, MAX_DEEP_FLUID_Y, "underground.cavePools.deepFluidMaxY");
        }
        if (pools.freeboard().max() >= pools.maxDepth()) {
            throw new IllegalArgumentException("Hydrology underground.cavePools.freeboard max " + pools.freeboard().max()
                    + " must stay below maxDepth " + pools.maxDepth());
        }
        if (pools.maxArea() > MAX_CAVE_POOL_AREA) {
            throw new IllegalArgumentException("Hydrology underground.cavePools.maxArea must not go above " + MAX_CAVE_POOL_AREA + " ("
                    + CAVE_POOL_SPAN + " by " + CAVE_POOL_SPAN + " blocks, the widest a pool can spread), got " + pools.maxArea());
        }
    }

    private static void requireWithin(int value, int min, int max, String field) {
        if (value < min || value > max) {
            throw new IllegalArgumentException("Hydrology " + field + " must stay within " + min + ".." + max + ", got " + value);
        }
    }

    private static void requireAtLeast(int value, int min, String field) {
        if (value < min) {
            throw new IllegalArgumentException("Hydrology " + field + " must be at least " + min + ", got " + value);
        }
    }

    private static void requireAtLeast(double value, int min, String field) {
        if (!(Double.isFinite(value) && value >= min)) {
            throw new IllegalArgumentException("Hydrology " + field + " must be a finite value of at least " + min + ", got " + value);
        }
    }

    private static void requirePositive(float value, String field) {
        if (!(Float.isFinite(value) && value > 0f)) {
            throw new IllegalArgumentException("Hydrology " + field + " must be a finite value above 0, got " + value);
        }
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

    private long computeFingerprint() {
        // Cached drainage plans depend on the shape of the seeded basins and shores.
        Fingerprint hash = new Fingerprint().add(2).add(seed).add(seaLevel).add(minY).add(maxY).add(enabled).add(density);
        addClimate(hash);
        addDrainage(hash);
        addTiers(hash);
        addPonds(hash);
        addLakesAndDeformation(hash);
        addUnderground(hash);
        addFluids(hash);
        return hash.value();
    }

    private void addClimate(Fingerprint hash) {
        if (climate.enabled()) {
            hash.add(true).add(PALETTE_JSON.toJson(climate.style())).add(climate.dryness()).add(climate.transition()).add(climate.dryRainfall());
        }
    }

    private void addDrainage(Fingerprint hash) {
        hash.add(drainage.fillEpsilon()).add(drainage.breachDepth()).add(drainage.wetnessThinning())
                .add(drainage.minHeadKeep()).add(drainage.headRelief()).add(drainage.saturationCatchment());
    }

    private void addTiers(Fingerprint hash) {
        hash.add(tiers.size());
        for (HydrologyTier tier : tiers) {
            hash.add(tier.name()).add(tier.minCatchment()).add(tier.minHalfWidth()).add(tier.maxHalfWidth())
                    .add(tier.widthFactor()).add(tier.depthRatio()).add(tier.inset()).add(tier.cascades())
                    .add(tier.waterfallMinDrop()).add(tier.stepHeight()).add(tier.bankBand()).add(tier.bankStyle())
                    .add(tier.estuary().length()).add(tier.estuary().flare())
                    .add(tier.delta().channels()).add(tier.delta().spreadDegrees()).add(tier.delta().length())
                    .add(tier.materials()).add(tier.fluid());
            addForm(hash, tier.form());
        }
    }

    private static void addForm(Fingerprint hash, HydrologyTier.Form form) {
        if (form.widthVariation() != 0f || form.bendAsymmetry() != 0f || form.floodplain() != 0) {
            hash.add(form.widthVariation()).add(form.bendAsymmetry()).add(form.floodplain());
        }
        if (form.contoured()) {
            HydrologyTier.Contour contour = form.contour();
            hash.add(form.edge()).add(contour.spread()).add(contour.wobble()).add(contour.roughness()).add(contour.cutReach())
                    .add(contour.cutReachPerWidth());
        }
        if (!form.bed().equals(HydrologyTier.Bed.DEFAULT) || form.coverCuts()) {
            hash.add(form.bed().shape()).add(form.bed().noise()).add(form.coverCuts());
        }
        HydrologyTier.Meander meander = form.meander();
        if (!meander.equals(HydrologyTier.Meander.DEFAULT)) {
            hash.add(meander.shape()).add(meander.angleDegrees()).add(meander.wavelength()).add(meander.irregularity()).add(meander.skew())
                    .add(meander.fatness()).add(meander.steepSlope());
            if (meander.shape() == IrisMeanderShape.WINDING) {
                hash.add(meander.smoothing()).add(meander.shortestBend()).add(meander.longestBend());
            }
        }
        HydrologyTier.Bars bars = form.bars();
        if (bars.enabled()) {
            hash.add(bars.enabled()).add(bars.minHalfWidth()).add(bars.reach());
        }
        HydrologyTier.Rocks rocks = form.rocks();
        if (rocks.enabled()) {
            hash.add(rocks.enabled()).add(rocks.density()).add(rocks.size());
        }
        HydrologyTier.Riverbed riverbed = form.riverbed();
        if (riverbed.enabled()) {
            hash.add("riverbed").add(riverbed.water()).add(riverbed.lean()).add(riverbed.wander()).add(riverbed.variation()).add(riverbed.arms())
                    .add(riverbed.smallestArm()).add(riverbed.largestArm()).add(riverbed.overgrown());
        }
        HydrologyTier.Valley valley = form.valley();
        if (valley.enabled()) {
            hash.add("valley").add(valley.plain()).add(valley.plainPerWidth()).add(valley.slope()).add(valley.variation()).add(valley.outerSlope())
                    .add(valley.reach()).add(valley.reachPerWidth());
        }
        HydrologyTier.Source source = form.source();
        if (!source.equals(HydrologyTier.Source.DEFAULT)) {
            hash.add("source").add(source.growth()).add(source.minLength());
        }
        if (form.cleanShores()) {
            hash.add("cleanShores");
        }
        HydrologyTier.Falls falls = form.falls();
        if (falls.enabled()) {
            hash.add("falls").add(falls.run()).add(falls.size()).add(falls.rocks());
        }
    }

    private void addPonds(Fingerprint hash) {
        NaturalPonds natural = ponds.natural();
        SeededPonds seeded = ponds.seeded();
        PondShore shore = ponds.shore();
        hash.add(natural.enabled()).add(natural.keep()).add(natural.minArea()).add(natural.maxArea())
                .add(natural.minDepth())
                .add(seeded.enabled()).add(seeded.density()).add(seeded.radius()).add(seeded.depth())
                .add(seeded.maxSlope()).add(seeded.alongChannels()).add(seeded.channelSpacing())
                .add(ponds.dams().enabled()).add(ponds.dams().maxRaise())
                .add(ponds.freeboard()).add(ponds.dryDrawdown())
                .add(shore.roundness()).add(shore.shelf()).add(shore.taper()).add(shore.maxDepth())
                .add(ponds.materials()).add(ponds.fluid());
    }

    private void addLakesAndDeformation(Fingerprint hash) {
        hash.add(lakes.enabled()).add(lakes.minArea()).add(lakes.maxArea())
                .add(deformation.maxFill()).add(deformation.bankSlope()).add(deformation.bankSteepFactor())
                .add(deformation.bankNoise()).add(deformation.caveMask());
    }

    private void addUnderground(Fingerprint hash) {
        SeaInlets inlets = underground.seaInlets();
        Grottos grottos = underground.grottos();
        CavePools pools = underground.cavePools();
        CaveSprings springs = underground.caveSprings();
        hash.add(grottos.enabled()).add(grottos.spacing()).add(grottos.radius()).add(grottos.headroom()).add(grottos.mouthWidth())
                .add(grottos.length()).add(grottos.roughness()).add(grottos.arms()).add(grottos.linkChance()).add(grottos.biome());
        SinkingRivers sinking = underground.sinkingRivers();
        hash.add(underground.passages()).add(sinking.enabled()).add(sinking.chance()).add(sinking.length()).add(sinking.drop())
                .add(sinking.lowestY()).add(sinking.radius()).add(sinking.headroom()).add(sinking.fallHeight()).add(sinking.hallRadius())
                .add(sinking.linkChance()).add(sinking.roughness()).add(sinking.biome());
        hash.add(inlets.enabled()).add(inlets.spacing()).add(inlets.length()).add(inlets.maximumBankHeight())
                .add(inlets.mouthHalfWidth()).add(inlets.headHalfWidth()).add(inlets.taper()).add(inlets.widthVariation())
                .add(inlets.meanderWidth()).add(inlets.depth()).add(inlets.bankBand()).add(inlets.bankStyle())
                .add(pools.enabled()).add(pools.density()).add(pools.minArea()).add(pools.maxArea())
                .add(pools.maxDepth()).add(pools.radius()).add(pools.freeboard()).add(pools.fluid())
                .add(pools.deepFluid()).add(pools.deepFluidMaxY())
                .add(springs.enabled()).add(springs.density()).add(springs.fluid()).add(springs.minDepthBelowSurface());
        if (pools.streamChance() != 0 || pools.inletChance() != 0) {
            hash.add(Double.doubleToLongBits(pools.streamChance())).add(Double.doubleToLongBits(pools.inletChance()));
        }
    }

    private void addFluids(Fingerprint hash) {
        hash.add(fluids.size());
        for (Map.Entry<String, IrisMaterialPalette> fluid : fluids.entrySet()) {
            hash.add(fluid.getKey()).add(fluid.getValue());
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

    public record Grottos(boolean enabled, int spacing, FloatRange radius, IntRange headroom, FloatRange mouthWidth, IntRange length, float roughness,
                          int arms, float linkChance, String biome) {
    }

    /** @param lowestY world Y, unlike the heights of a plan, which count from the bottom of the world */
    public record SinkingRivers(boolean enabled, float chance, IntRange length, IntRange drop, int lowestY, FloatRange radius,
                                IntRange headroom, IntRange fallHeight, FloatRange hallRadius, float linkChance, float roughness,
                                String biome) {
    }

    public record CavePools(boolean enabled, float density, int minArea, int maxArea, int maxDepth, int radius,
                            IntRange freeboard, String fluid, String deepFluid, int deepFluidMaxY, double streamChance, double inletChance) {
    }

    public record CaveSprings(boolean enabled, float density, String fluid, int minDepthBelowSurface) {
    }

    /** @param passages key of the cave shape that dry tunnels lead into, or empty */
    public record Underground(SeaInlets seaInlets, Grottos grottos, SinkingRivers sinkingRivers, String passages, CavePools cavePools,
                              CaveSprings caveSprings) {
        public boolean waterCaves() {
            return grottos.enabled() || sinkingRivers.enabled();
        }
    }

    private enum RangeFloor {
        NON_NEGATIVE("not go below 0"),
        POSITIVE("stay above 0");

        private final String requirement;

        RangeFloor(String requirement) {
            this.requirement = requirement;
        }
    }

    private static final class Fingerprint {
        private static final long SEED = 0x48594452534554L;
        private static final long GOLDEN = 0x9e3779b97f4a7c15L;
        private static final long ABSENT = 0x5bd1e9955bd1e995L;
        private static final long PRESENT = 0x27d4eb2f165667c5L;
        private static final long FNV_OFFSET = 0xcbf29ce484222325L;
        private static final long FNV_PRIME = 0x100000001b3L;

        private long hash = SEED;

        private Fingerprint add(long value) {
            hash = avalanche(hash ^ avalanche(value + GOLDEN));
            return this;
        }

        private Fingerprint add(float value) {
            return add(Float.floatToIntBits(value));
        }

        private Fingerprint add(boolean value) {
            return add(value ? 1L : 0L);
        }

        private Fingerprint add(String value) {
            if (value == null) {
                return add(ABSENT);
            }
            long text = FNV_OFFSET;
            for (int index = 0; index < value.length(); index++) {
                text = (text ^ value.charAt(index)) * FNV_PRIME;
            }
            return add(value.length()).add(text);
        }

        private Fingerprint add(Enum<?> value) {
            return add(value == null ? null : value.name());
        }

        private Fingerprint add(IntRange range) {
            return add(range.min()).add(range.max());
        }

        private Fingerprint add(FloatRange range) {
            return add(range.min()).add(range.max());
        }

        private Fingerprint add(IrisMaterialPalette palette) {
            return add(palette == null ? null : PALETTE_JSON.toJson(palette));
        }

        private Fingerprint add(IrisHydrologyMaterials materials) {
            if (materials == null) {
                return add(ABSENT);
            }
            add(PRESENT).add(materials.getBed()).add(materials.getShore()).add(materials.getShoreDepth())
                    .add(materials.getBank()).add(materials.isAllowGravityBlocks());
            return materials.getRock() == null ? this : add(materials.getRock());
        }

        private long value() {
            return hash;
        }

        private static long avalanche(long value) {
            long mixed = (value ^ (value >>> 30)) * 0xbf58476d1ce4e5b9L;
            mixed = (mixed ^ (mixed >>> 27)) * 0x94d049bb133111ebL;
            return mixed ^ (mixed >>> 31);
        }
    }
}
