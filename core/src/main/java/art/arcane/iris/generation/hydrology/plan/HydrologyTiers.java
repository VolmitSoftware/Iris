package art.arcane.iris.generation.hydrology.plan;

import art.arcane.iris.generation.hydrology.config.IrisHydrologyDelta;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyEstuary;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyTier;
import art.arcane.iris.generation.hydrology.plan.HydrologyChecks.RangeFloor;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings.FloatRange;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings.SeaInlets;
import art.arcane.iris.generation.hydrology.raster.WaterHeads;
import art.arcane.iris.generation.hydrology.water.HydrologyTier;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static art.arcane.iris.generation.hydrology.plan.HydrologyChecks.floatRange;
import static art.arcane.iris.generation.hydrology.plan.HydrologyChecks.requireAtLeast;
import static art.arcane.iris.generation.hydrology.plan.HydrologyChecks.requireNonNegative;
import static art.arcane.iris.generation.hydrology.plan.HydrologyChecks.requireShoreDepth;
import static art.arcane.iris.generation.hydrology.plan.HydrologyChecks.requireWithin;
import static art.arcane.iris.generation.hydrology.plan.HydrologyContent.decorators;
import static art.arcane.iris.generation.hydrology.plan.HydrologyContent.materials;
import static art.arcane.iris.generation.hydrology.plan.HydrologySettings.DELTA_STEP;
import static art.arcane.iris.generation.hydrology.plan.HydrologySettings.MAX_HALF_WIDTH;

/** The river tiers compiled from the pack, sorted by catchment, and the tidal tier sea inlets borrow. */
final class HydrologyTiers {
    private static final int MAX_BANK_BAND = 64;
    private static final int MAX_ESTUARY_LENGTH = 256;
    private static final double MAX_ESTUARY_FLARE = 4D;
    private static final int MIN_DELTA_CHANNELS = 2;
    private static final int MAX_DELTA_CHANNELS = 4;
    private static final double MIN_DELTA_SPREAD = 10D;
    private static final double MAX_DELTA_SPREAD = 80D;
    private static final int MIN_DELTA_LENGTH = 8;
    private static final int MAX_DELTA_LENGTH = 384;
    private static final int TIDAL_BASE_TIER = 1;
    private static final String TIDAL_TIER_NAME = "tidal";
    private static final int MIN_WATERFALL_DROP = 2;

    private HydrologyTiers() {
    }

    static HydrologyTier tidal(List<HydrologyTier> tiers, SeaInlets inlets) {
        return tidalTier(tiers.get(Math.min(TIDAL_BASE_TIER, tiers.size() - 1)), inlets);
    }

    private static HydrologyTier tidalTier(HydrologyTier base, SeaInlets inlets) {
        return new HydrologyTier(TIDAL_TIER_NAME, base.minCatchment(), inlets.meanderWidth(), inlets.meanderWidth(), 0f, base.depthRatio(), 0, false,
                base.waterfallMinDrop(), base.stepHeight(), inlets.bankBand(), inlets.bankStyle(), new HydrologyTier.Estuary(0, 1f),
                new HydrologyTier.Delta(0, 0f, 0), base.materials(), base.fluid(), base.decorators());
    }

    static List<HydrologyTier> compile(List<IrisHydrologyTier> configs) {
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
        if (config.getBankBand() < 0 || config.getBankBand() > MAX_BANK_BAND) {
            throw new IllegalArgumentException("Hydrology " + field + ".bankBand must stay within 0.." + MAX_BANK_BAND + ", got "
                    + config.getBankBand());
        }
        return new HydrologyTier(config.getName(), (float) config.getMinCatchment(), halfWidth.min(), halfWidth.max(),
                (float) config.getWidthFactor(), (float) config.getDepthRatio(), config.getInset(), config.isCascades(),
                config.getWaterfallMinDrop(), config.getStepHeight(), config.getBankBand(), config.getBankStyle(),
                estuary(config.getEstuary(), field + ".estuary"), delta(config, halfWidth.max(), field + ".delta"),
                materials(config.getMaterials(), field + ".materials"), config.getFluid(), decorators(config.getDecorators(), field + ".decorators"));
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
        requireDeltaWithinWindow(config, tier, maxHalfWidth, named);
        return new HydrologyTier.Delta(config.getChannels(), (float) config.getSpreadDegrees(), config.getLength());
    }

    private static void requireDeltaWithinWindow(IrisHydrologyDelta config, IrisHydrologyTier tier, float maxHalfWidth, String named) {
        long extent = (long) config.getLength() + DELTA_STEP + (long) Math.ceil(maxHalfWidth) + tier.getBankBand() + 1L;
        if (config.getChannels() > 0 && extent > WindowKey.SIZE) {
            throw new IllegalArgumentException(named + " reaches " + extent + " blocks from its sea end (length " + config.getLength()
                    + " + " + DELTA_STEP + " for the last step + halfWidth max " + maxHalfWidth + " + bankBand " + tier.getBankBand()
                    + " + 1); a delta channel and its banks must stay within " + WindowKey.SIZE + " blocks");
        }
    }

    private static HydrologyTier.Estuary estuary(IrisHydrologyEstuary config, String field) {
        if (config == null) {
            throw new IllegalArgumentException("Hydrology " + field + " must be an object");
        }
        if (config.getLength() < 0 || config.getLength() > MAX_ESTUARY_LENGTH) {
            throw new IllegalArgumentException("Hydrology " + field + ".length must stay within 0.." + MAX_ESTUARY_LENGTH + ", got "
                    + config.getLength());
        }
        if (!(config.getFlare() >= 1D && config.getFlare() <= MAX_ESTUARY_FLARE)) {
            throw new IllegalArgumentException("Hydrology " + field + ".flare must stay within 1.." + MAX_ESTUARY_FLARE + ", got "
                    + config.getFlare());
        }
        return new HydrologyTier.Estuary(config.getLength(), (float) config.getFlare());
    }

    static void requireTierBounds(IrisHydrologyTier config, String field) {
        requireNonNegative(config.getWidthFactor(), field + ".widthFactor");
        requireNonNegative(config.getDepthRatio(), field + ".depthRatio");
        requireAtLeast(config.getWaterfallMinDrop(), MIN_WATERFALL_DROP, field + ".waterfallMinDrop");
        requireWithin(config.getStepHeight(), 1, WaterHeads.STANDING_STEP, field + ".stepHeight");
        requireShoreDepth(config.getMaterials(), field + ".materials");
    }
}
