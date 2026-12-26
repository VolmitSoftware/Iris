package art.arcane.iris.generation.datapack.upgrade;

import art.arcane.iris.generation.datapack.noise.NoiseParameters;
import art.arcane.iris.generation.datapack.pack.Json;

import java.util.ArrayList;
import java.util.List;

/** The entries of {@code worldgen/noise}, which had a first octave and a list of amplitudes before 26.3. */
final class NoiseUpgrade {
    static final String REGISTRY = "worldgen/noise";
    static final String TEMPERATURE = "minecraft:nether/temperature";
    static final String VEGETATION = "minecraft:nether/vegetation";
    private static final int NETHER_OCTAVE = -7;

    private NoiseUpgrade() {
    }

    static Json upgrade(Json old) {
        List<Double> amplitudes = new ArrayList<>();
        for (Json amplitude : old.need("amplitudes").elements()) {
            amplitudes.add(amplitude.asDouble());
        }
        return json(NoiseParameters.ofAmplitudes(old.need("firstOctave").asInt(), amplitudes));
    }

    /** The two noises that the game had only in its code before 26.1, or null. */
    static Json nether(String id) {
        return id.equals(TEMPERATURE) || id.equals(VEGETATION) ? json(NoiseParameters.ofAmplitudes(NETHER_OCTAVE, List.of(1D, 1D))) : null;
    }

    private static Json json(NoiseParameters noise) {
        Json modifiers = Json.array();
        noise.amplitudeModifiers().forEach(modifier -> modifiers.add(Json.of(modifier)));
        return Json.object().with("base_octave", Json.of(noise.baseOctave())).with("octave_count", Json.of(noise.octaveCount()))
                .with("amplitude_modifiers", modifiers).with("base_amplitude", Json.of(noise.baseAmplitude()));
    }
}
