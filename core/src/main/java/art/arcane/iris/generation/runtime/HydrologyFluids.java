package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.hydrology.config.IrisHydrologyMaterials;
import art.arcane.iris.generation.hydrology.engine.HydrologyRuntime;
import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.stream.ProceduralStream;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/** The fluid streams of a dimension's hydrology profiles and the materials its ponds settle into. */
public final class HydrologyFluids {
    static final HydrologyFluids NONE = new HydrologyFluids(Map.of(), null);
    private static final int PROFILE_SEED_BASE = 10900;

    private final Map<String, ProceduralStream<NativeBlockState>> profiles;
    private final IrisHydrologyMaterials pondMaterials;

    private HydrologyFluids(Map<String, ProceduralStream<NativeBlockState>> profiles, IrisHydrologyMaterials pondMaterials) {
        this.profiles = profiles;
        this.pondMaterials = pondMaterials;
    }

    /** Fluids from already compiled profile streams, for a complex assembled without its hydrology. */
    public static HydrologyFluids of(Map<String, ProceduralStream<NativeBlockState>> profiles,
                                     IrisHydrologyMaterials pondMaterials) {
        return new HydrologyFluids(Map.copyOf(profiles), pondMaterials);
    }

    static HydrologyFluids compile(HydrologyRuntime hydrology, RNG rng, IrisData data, PackRuntime packRuntime) {
        if (!hydrology.enabled()) {
            return NONE;
        }
        Map<String, ProceduralStream<NativeBlockState>> profiles = profileStreams(hydrology.settings().fluids(),
                hydrology.settings().seams().values(), rng, data, packRuntime);
        return new HydrologyFluids(profiles, hydrology.settings().ponds().materials());
    }

    Map<String, ProceduralStream<NativeBlockState>> profiles() {
        return profiles;
    }

    /** The stream of a configured fluid profile, or null when the hydrology names no such profile. */
    ProceduralStream<NativeBlockState> profile(String profile) {
        return profiles.get(profile);
    }

    IrisHydrologyMaterials pondMaterials() {
        return pondMaterials;
    }

    private static Map<String, ProceduralStream<NativeBlockState>> profileStreams(
            Map<String, IrisMaterialPalette> fluids,
            Collection<String> seams,
            RNG rng,
            IrisData data,
            PackRuntime packRuntime
    ) {
        Map<String, ProceduralStream<NativeBlockState>> streams = new HashMap<>();
        int index = 0;
        for (Map.Entry<String, IrisMaterialPalette> fluid : fluids.entrySet()) {
            streams.put(fluid.getKey(), configuredFluidStream(fluid.getValue(), rng.nextParallelRNG(PROFILE_SEED_BASE + index),
                    "hydrology fluid " + fluid.getKey(), seams.contains(fluid.getKey()), data, packRuntime));
            index++;
        }
        return Map.copyOf(streams);
    }

    private static ProceduralStream<NativeBlockState> configuredFluidStream(
            IrisMaterialPalette palette,
            RNG fluidRng,
            String configurationName,
            boolean allowSolids,
            IrisData data,
            PackRuntime packRuntime
    ) {
        Objects.requireNonNull(palette, configurationName + " fluidPalette must be configured");
        KList<NativeBlockState> blocks = palette.getBlockData(data);
        if (blocks.isEmpty()) {
            throw new IllegalArgumentException(
                    configurationName + " fluidPalette must resolve at least one fluid block");
        }
        for (NativeBlockState block : blocks) {
            if (block == null || !allowSolids && !block.isFluid()) {
                throw new IllegalArgumentException(
                        configurationName + " fluidPalette may contain only fluid blocks");
            }
        }
        return palette.getLayerGenerator(fluidRng, packRuntime).stream().select(blocks);
    }
}
