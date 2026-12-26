package art.arcane.iris.generation.datapack.noise;

import art.arcane.iris.generation.datapack.pack.Json;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** An entry of {@code worldgen/noise}. */
public record NoiseParameters(int baseOctave, int octaveCount, List<Double> amplitudeModifiers, double baseAmplitude,
                              Normalization normalization) {
    private static final double TARGET_DEVIATION = 0.3333333333333333D;
    private static final double LAYER_DEVIATION = 0.2702247831245211D;
    private static final double MIN_BASE_AMPLITUDE = 1.0E-5F;
    private static final double MAX_AMPLITUDE = 1000000D;
    private static final int MAX_OCTAVES = 32;

    public enum Normalization {ENABLED, DISABLED, LEGACY}

    public NoiseParameters {
        Objects.requireNonNull(normalization, "normalization");
        amplitudeModifiers = List.copyOf(Objects.requireNonNull(amplitudeModifiers, "amplitudeModifiers"));
        require("base octave", baseOctave, -MAX_OCTAVES, MAX_OCTAVES);
        require("octave count", octaveCount, 1, MAX_OCTAVES);
        require("base amplitude", baseAmplitude, MIN_BASE_AMPLITUDE, MAX_AMPLITUDE);
        for (double modifier : amplitudeModifiers) {
            require("amplitude modifier", modifier, 0D, MAX_AMPLITUDE);
        }
        if (!amplitudeModifiers.isEmpty() && amplitudeModifiers.size() != octaveCount) {
            throw new IllegalArgumentException("Noise has " + amplitudeModifiers.size() + " amplitude modifiers for " + octaveCount
                    + " octaves");
        }
    }

    private static void require(String name, double value, double min, double max) {
        if (!(value >= min && value <= max)) {
            throw new IllegalArgumentException("Noise " + name + " " + value + " is outside [" + min + ", " + max + "]");
        }
    }

    public static NoiseParameters read(Json json) {
        List<Double> modifiers = new ArrayList<>();
        if (json.has("amplitude_modifiers")) {
            for (Json modifier : json.get("amplitude_modifiers").elements()) {
                modifiers.add(modifier.asDouble());
            }
        }
        return new NoiseParameters(json.need("base_octave").asInt(), json.has("octave_count") ? json.get("octave_count").asInt() : 1,
                modifiers, json.has("base_amplitude") ? json.get("base_amplitude").asDouble() : 1D, normalization(json.get("normalize")));
    }

    private static Normalization normalization(Json json) {
        if (json == null) {
            return Normalization.ENABLED;
        }
        if (json.isString()) {
            if (!json.asString().equals("legacy")) {
                throw new IllegalArgumentException("unknown normalize " + json);
            }
            return Normalization.LEGACY;
        }
        return json.asBoolean() ? Normalization.ENABLED : Normalization.DISABLED;
    }

    /** A noise whose octaves have just these amplitudes, the first one its own and each next one half of it. */
    public static NoiseParameters plain(int firstOctave, List<Double> amplitudes) {
        return new NoiseParameters(firstOctave, amplitudes.size(), amplitudes, 1D, Normalization.DISABLED);
    }

    /** The noise that formats before 26.3 write as a first octave and a list of amplitudes. */
    public static NoiseParameters ofAmplitudes(int firstOctave, List<Double> amplitudes) {
        NoiseParameters plain = new NoiseParameters(firstOctave, amplitudes.size(), amplitudes, 1D, Normalization.ENABLED);
        double factor = measuredFactor(plain.octaves());
        return factor == 0D ? plain
                : new NoiseParameters(firstOctave, amplitudes.size(), amplitudes, plain.oldFactor() / factor, Normalization.ENABLED);
    }

    double modifier(int octave) {
        return amplitudeModifiers.isEmpty() ? 1D : amplitudeModifiers.get(octave);
    }

    List<Octave> octaves() {
        List<Octave> octaves = new ArrayList<>(octaveCount);
        double frequency = Math.pow(2D, baseOctave);
        double amplitude = baseAmplitude;
        if (normalization != Normalization.DISABLED) {
            amplitude *= Math.pow(0.5D, -(octaveCount - 1)) / (Math.pow(0.5D, -octaveCount) - 1D);
        }
        for (int i = 0; i < octaveCount; i++) {
            double modifier = modifier(i);
            if (modifier != 0D) {
                octaves.add(new Octave(baseOctave + i, frequency, amplitude * modifier));
            }
            frequency *= 2D;
            amplitude *= 0.5D;
        }
        return octaves;
    }

    /** What the amplitudes are multiplied by. */
    double factor(List<Octave> octaves) {
        double measured = measuredFactor(octaves);
        return normalization == Normalization.LEGACY && measured != 0D ? oldFactor() : measured;
    }

    public Interval range() {
        List<Octave> octaves = octaves();
        double amplitude = amplitudeSum(octaves);
        double measured = measuredFactor(octaves);
        if (normalization == Normalization.LEGACY && measured != 0D) {
            amplitude *= oldFactor() / measured;
        }
        return Interval.symmetric((float) (amplitude * TARGET_DEVIATION * 6D));
    }

    private static double measuredFactor(List<Octave> octaves) {
        double variance = 0D;
        for (Octave octave : octaves) {
            double deviation = LAYER_DEVIATION * Math.abs(octave.amplitude());
            variance += deviation * deviation;
        }
        double deviation = Math.sqrt(variance);
        return deviation == 0D ? 0D : amplitudeSum(octaves) * TARGET_DEVIATION / (deviation * Math.sqrt(2D));
    }

    // The game adds with a stream, which carries the rounding error along.
    private static double amplitudeSum(List<Octave> octaves) {
        double sum = 0D;
        double error = 0D;
        for (Octave octave : octaves) {
            double value = Math.abs(octave.amplitude()) - error;
            double next = sum + value;
            error = next - sum - value;
            sum = next;
        }
        return sum - error;
    }

    private double oldFactor() {
        int lowest = Integer.MAX_VALUE;
        int highest = Integer.MIN_VALUE;
        for (int i = 0; i < octaveCount; i++) {
            if (modifier(i) != 0D) {
                lowest = Math.min(lowest, i);
                highest = Math.max(highest, i);
            }
        }
        return baseAmplitude * 0.5D * TARGET_DEVIATION / (0.1D * (1D + 1D / (highest - lowest + 1)));
    }

    record Octave(int index, double frequency, double amplitude) {
    }
}
