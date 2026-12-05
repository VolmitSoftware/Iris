package art.arcane.iris.generation.hydrology.plan;

import art.arcane.iris.generation.hydrology.config.IrisHydrologyMaterials;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings.CavePools;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings.CaveSprings;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings.Climate;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings.Deformation;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings.Drainage;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings.CaveSprings;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings.FloatRange;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings.Grottos;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings.IntRange;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings.Lakes;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings.NaturalPonds;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings.PondShore;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings.Ponds;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings.SeaInlets;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings.SeededPonds;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings.Underground;
import art.arcane.iris.generation.hydrology.water.HydrologyTier;
import art.arcane.iris.generation.terrain.IrisMaterialPalette;

import java.util.List;
import java.util.Map;

/** The hash of every compiled hydrology setting a stored plan depends on. */
final class HydrologyFingerprint {
    private HydrologyFingerprint() {
    }

    static long of(HydrologySettings settings) {
        Fingerprint hash = new Fingerprint().add(settings.seed()).add(settings.seaLevel()).add(settings.minY()).add(settings.maxY())
                .add(settings.enabled()).add(settings.density());
        addClimate(hash, settings.climate());
        addDrainage(hash, settings.drainage());
        addTiers(hash, settings.tiers());
        addPonds(hash, settings.ponds());
        addLakesAndDeformation(hash, settings.lakes(), settings.deformation());
        addUnderground(hash, settings.underground());
        addFluids(hash, settings.fluids());
        return hash.value();
    }

    private static void addClimate(Fingerprint hash, Climate climate) {
        if (climate.enabled()) {
            hash.add(true).add(HydrologyContent.json(climate.style())).add(climate.dryness()).add(climate.transition()).add(climate.dryRainfall());
        }
    }

    private static void addDrainage(Fingerprint hash, Drainage drainage) {
        hash.add(drainage.fillEpsilon()).add(drainage.breachDepth()).add(drainage.wetnessThinning())
                .add(drainage.minHeadKeep()).add(drainage.headRelief()).add(drainage.saturationCatchment());
    }

    private static void addTiers(Fingerprint hash, List<HydrologyTier> tiers) {
        hash.add(tiers.size());
        for (HydrologyTier tier : tiers) {
            hash.add(tier.name()).add(tier.minCatchment()).add(tier.minHalfWidth()).add(tier.maxHalfWidth())
                    .add(tier.widthFactor()).add(tier.depthRatio()).add(tier.inset()).add(tier.cascades())
                    .add(tier.waterfallMinDrop()).add(tier.stepHeight()).add(tier.bankBand()).add(tier.bankStyle())
                    .add(tier.estuary().length()).add(tier.estuary().flare())
                    .add(tier.delta().channels()).add(tier.delta().spreadDegrees()).add(tier.delta().length())
                    .add(tier.materials()).add(tier.fluid());
        }
    }

    private static void addPonds(Fingerprint hash, Ponds ponds) {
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

    private static void addLakesAndDeformation(Fingerprint hash, Lakes lakes, Deformation deformation) {
        hash.add(lakes.enabled()).add(lakes.minArea()).add(lakes.maxArea())
                .add(deformation.maxFill()).add(deformation.bankSlope()).add(deformation.bankSteepFactor())
                .add(deformation.bankNoise()).add(deformation.caveMask());
    }

    private static void addUnderground(Fingerprint hash, Underground underground) {
        SeaInlets inlets = underground.seaInlets();
        Grottos grottos = underground.grottos();
        CavePools pools = underground.cavePools();
        CaveSprings springs = underground.caveSprings();
        hash.add(grottos.enabled()).add(grottos.spacing()).add(grottos.radius()).add(grottos.headroom()).add(grottos.mouthWidth())
                .add(grottos.length()).add(grottos.roughness());
        hash.add(inlets.enabled()).add(inlets.spacing()).add(inlets.length()).add(inlets.maximumBankHeight())
                .add(inlets.mouthHalfWidth()).add(inlets.headHalfWidth()).add(inlets.taper()).add(inlets.widthVariation())
                .add(inlets.meanderWidth()).add(inlets.depth()).add(inlets.bankBand()).add(inlets.bankStyle())
                .add(pools.enabled()).add(pools.density()).add(pools.minArea()).add(pools.maxArea())
                .add(pools.maxDepth()).add(pools.radius()).add(pools.freeboard()).add(pools.fluid())
                .add(pools.deepFluid()).add(pools.deepFluidMaxY())
                .add(springs.enabled()).add(springs.density()).add(springs.fluid()).add(springs.minDepthBelowSurface());
    }

    private static void addFluids(Fingerprint hash, Map<String, IrisMaterialPalette> fluids) {
        hash.add(fluids.size());
        for (Map.Entry<String, IrisMaterialPalette> fluid : fluids.entrySet()) {
            hash.add(fluid.getKey()).add(fluid.getValue());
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
            return add(palette == null ? null : HydrologyContent.json(palette));
        }

        private Fingerprint add(IrisHydrologyMaterials materials) {
            if (materials == null) {
                return add(ABSENT);
            }
            return add(PRESENT).add(materials.getBed()).add(materials.getShore()).add(materials.getShoreDepth())
                    .add(materials.getBank()).add(materials.isAllowGravityBlocks());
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
