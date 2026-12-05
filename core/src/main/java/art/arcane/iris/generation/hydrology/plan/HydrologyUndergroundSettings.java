package art.arcane.iris.generation.hydrology.plan;

import art.arcane.iris.generation.hydrology.config.IrisCavePools;
import art.arcane.iris.generation.hydrology.config.IrisCaveSprings;
import art.arcane.iris.generation.hydrology.config.IrisGrottos;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyUnderground;
import art.arcane.iris.generation.hydrology.config.IrisSeaInlets;
import art.arcane.iris.generation.hydrology.plan.HydrologyChecks.RangeFloor;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings.CavePools;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings.CaveSprings;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings.Grottos;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings.SeaInlets;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings.Underground;

import java.util.Objects;

import static art.arcane.iris.generation.hydrology.plan.HydrologyChecks.floatRange;
import static art.arcane.iris.generation.hydrology.plan.HydrologyChecks.intRange;
import static art.arcane.iris.generation.hydrology.plan.HydrologyChecks.requireAreaOrder;
import static art.arcane.iris.generation.hydrology.plan.HydrologyChecks.requireScalarWithin;
import static art.arcane.iris.generation.hydrology.plan.HydrologyChecks.requireWithin;
import static art.arcane.iris.generation.hydrology.plan.HydrologySettings.MAX_CAVE_POOL_RADIUS;

/** Sea inlets, grottos, cave pools and cave springs compiled from the pack and checked against the world. */
final class HydrologyUndergroundSettings {
    private static final double MIN_INLET_MOUTH = 2D;
    private static final double MAX_INLET_MOUTH = 32D;
    private static final double MIN_INLET_HEAD = 1D;
    private static final double MAX_INLET_HEAD = 8D;
    private static final int MIN_INLET_DEPTH = 2;
    private static final int MAX_INLET_DEPTH = 16;
    private static final int MIN_INLET_BANK_HEIGHT = 2;
    private static final int MAX_INLET_BANK_HEIGHT = 128;
    private static final double MIN_INLET_TAPER = 0.5D;
    private static final double MAX_INLET_TAPER = 4D;
    private static final double MAX_INLET_WIDTH_VARIATION = 0.5D;
    private static final double MIN_INLET_MEANDER_WIDTH = 1D;
    private static final double MAX_INLET_MEANDER_WIDTH = 16D;
    private static final int MIN_INLET_BANK_BAND = 4;
    private static final int MAX_INLET_BANK_BAND = 64;
    private static final int MIN_GROTTO_SPACING = 64;
    private static final double MIN_GROTTO_RADIUS = 2D;
    private static final double MAX_GROTTO_RADIUS = 16D;
    private static final int MIN_GROTTO_HEADROOM = 3;
    private static final int MAX_GROTTO_HEADROOM = 32;
    private static final double MIN_GROTTO_MOUTH = 3D;
    private static final double MAX_GROTTO_MOUTH = 24D;
    private static final int MAX_GROTTO_LENGTH = 384;
    private static final int INLET_LAST_STEP = (int) Math.ceil(WindowPlanner.CELL * Math.sqrt(2D));
    private static final double INLET_MEANDER_SCALE = 2.5D;
    private static final double INLET_MEANDER_MAX = 16D;
    private static final int CAVE_POOL_SPAN = 2 * MAX_CAVE_POOL_RADIUS + 1;
    private static final int MAX_CAVE_POOL_AREA = CAVE_POOL_SPAN * CAVE_POOL_SPAN;
    private static final int MIN_DEEP_FLUID_Y = -2032;
    private static final int MAX_DEEP_FLUID_Y = 2031;
    private static final double MAX_SPRING_DENSITY = 2D;
    private static final int MAX_SPRING_DEPTH = 256;

    private HydrologyUndergroundSettings() {
    }

    static Underground compile(IrisHydrologyUnderground config, int seaLevel, int minY) {
        return new Underground(seaInlets(config.getSeaInlets(), seaLevel, minY), grottos(config.getGrottos()), cavePools(config.getCavePools()), caveSprings(config.getCaveSprings()));
    }

    private static Grottos grottos(IrisGrottos config) {
        Grottos grottos = new Grottos(config.isEnabled(), config.getSpacing(),
                floatRange(config.getRadius(), "underground.grottos.radius", RangeFloor.POSITIVE),
                intRange(config.getHeadroom(), "underground.grottos.headroom", RangeFloor.POSITIVE),
                floatRange(config.getMouthWidth(), "underground.grottos.mouthWidth", RangeFloor.POSITIVE),
                intRange(config.getLength(), "underground.grottos.length", RangeFloor.POSITIVE), (float) config.getRoughness());
        requireWithin(grottos.spacing(), MIN_GROTTO_SPACING, Integer.MAX_VALUE, "underground.grottos.spacing");
        requireWithin(grottos.radius().min(), MIN_GROTTO_RADIUS, MAX_GROTTO_RADIUS, "underground.grottos.radius", config.getRadius());
        requireWithin(grottos.radius().max(), MIN_GROTTO_RADIUS, MAX_GROTTO_RADIUS, "underground.grottos.radius", config.getRadius());
        requireWithin(grottos.headroom().min(), MIN_GROTTO_HEADROOM, MAX_GROTTO_HEADROOM, "underground.grottos.headroom");
        requireWithin(grottos.headroom().max(), MIN_GROTTO_HEADROOM, MAX_GROTTO_HEADROOM, "underground.grottos.headroom");
        requireWithin(grottos.mouthWidth().min(), MIN_GROTTO_MOUTH, MAX_GROTTO_MOUTH, "underground.grottos.mouthWidth", config.getMouthWidth());
        requireWithin(grottos.mouthWidth().max(), MIN_GROTTO_MOUTH, MAX_GROTTO_MOUTH, "underground.grottos.mouthWidth", config.getMouthWidth());
        requireWithin(grottos.length().max(), 1, MAX_GROTTO_LENGTH, "underground.grottos.length");
        requireScalarWithin(config.getRoughness(), 0D, 1D, "underground.grottos.roughness");
        return grottos;
    }

    private static SeaInlets seaInlets(IrisSeaInlets config, int seaLevel, int minY) {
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
        requireScalarWithin(config.getWidthVariation(), 0D, MAX_INLET_WIDTH_VARIATION, "underground.seaInlets.widthVariation");
        requireScalarWithin(config.getMeanderWidth(), MIN_INLET_MEANDER_WIDTH, MAX_INLET_MEANDER_WIDTH, "underground.seaInlets.meanderWidth");
        requireWithin(inlets.bankBand(), MIN_INLET_BANK_BAND, MAX_INLET_BANK_BAND, "underground.seaInlets.bankBand");
        if (inlets.mouthHalfWidth().min() < inlets.headHalfWidth().max()) {
            throw new IllegalArgumentException("Hydrology underground.seaInlets.mouthHalfWidth min " + inlets.mouthHalfWidth().min()
                    + " must not be below headHalfWidth max " + inlets.headHalfWidth().max() + ": an inlet narrows inland");
        }
        if (inlets.enabled() && seaLevel > minY && seaLevel - inlets.depth().max() - 1 <= minY) {
            throw new IllegalArgumentException("Hydrology underground.seaInlets.depth max " + inlets.depth().max()
                    + " puts the inlet floor below the world bottom " + minY + " (sea level " + seaLevel + ")");
        }
        long meander = (long) Math.ceil(Math.min(INLET_MEANDER_MAX, INLET_MEANDER_SCALE * (inlets.meanderWidth() + 1f)));
        long extent = (long) inlets.length().max() + INLET_LAST_STEP + meander + (long) Math.ceil(inlets.mouthHalfWidth().max()) + inlets.bankBand();
        if (extent > WindowKey.SIZE) {
            throw new IllegalArgumentException("Hydrology underground.seaInlets reach " + extent + " blocks from the coast (length max "
                    + inlets.length().max() + " + " + INLET_LAST_STEP + " for the last step + " + meander + " for the meander + mouthHalfWidth max "
                    + inlets.mouthHalfWidth().max() + " + bankBand " + inlets.bankBand() + "); an inlet must stay within " + WindowKey.SIZE + " blocks");
        }
        return inlets;
    }

    private static CavePools cavePools(IrisCavePools config) {
        requireAreaOrder(config.getMinArea(), config.getMaxArea(), "underground.cavePools");
        if (config.isEnabled() && (config.getRadius() < 1 || config.getRadius() > MAX_CAVE_POOL_RADIUS)) {
            throw new IllegalArgumentException("Hydrology underground.cavePools.radius must stay within 1.." + MAX_CAVE_POOL_RADIUS
                    + ", got " + config.getRadius());
        }
        if (config.isEnabled() && config.getMaxDepth() < 1) {
            throw new IllegalArgumentException("Hydrology underground.cavePools.maxDepth must be at least 1, got " + config.getMaxDepth());
        }
        return new CavePools(config.isEnabled(), (float) config.getDensity(), config.getMinArea(), config.getMaxArea(),
                config.getMaxDepth(), config.getRadius(),
                intRange(config.getFreeboard(), "underground.cavePools.freeboard", RangeFloor.NON_NEGATIVE),
                config.getFluid(), blankToNull(config.getDeepFluid()), config.getDeepFluidMaxY());
    }

    private static CaveSprings caveSprings(IrisCaveSprings config) {
        if (config.isEnabled()) {
            if (!(Double.isFinite(config.getDensity()) && config.getDensity() >= 0D && config.getDensity() <= MAX_SPRING_DENSITY)) {
                throw new IllegalArgumentException("Hydrology underground.caveSprings.density must stay within 0.." + MAX_SPRING_DENSITY
                        + ", got " + config.getDensity());
            }
            requireWithin(config.getMinDepthBelowSurface(), 0, MAX_SPRING_DEPTH, "underground.caveSprings.minDepthBelowSurface");
        }
        return new CaveSprings(config.isEnabled(), (float) config.getDensity(), config.getFluid(), config.getMinDepthBelowSurface());
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    static void requireCavePoolBounds(CavePools pools) {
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
}
