package art.arcane.iris.generation.hydrology.grid;

import art.arcane.volmlib.util.noise.SimplexNoise;
import art.arcane.volmlib.util.noise.program.NoiseProgram;
import art.arcane.volmlib.util.noise.program.NoiseScratch;
import art.arcane.volmlib.util.noise.program.PrimitiveKind;
import art.arcane.volmlib.util.noise.program.TermMode;

/** A signed simplex graph evaluated in dependency order. Each point stays in one work item. */
public final class DensityProgram {
    private static final int STRIDE = 8;
    private static final int MAX_TERMS = 24;
    private final long[] words;
    private final NoiseProgram reference;
    private volatile boolean verified;
    private volatile boolean failed;

    private DensityProgram(NoiseProgram reference, long[] words) {
        this.reference = reference;
        this.words = words;
    }

    /** Only accept operations representable by the double-precision kernel. */
    public static DensityProgram compile(NoiseProgram program) {
        if (!program.isVolumetric() || program.termCount() < 4 || program.termCount() > MAX_TERMS
                || program.rootTerm() != program.termCount() - 1) return null;
        long[] words = new long[program.termCount() * STRIDE];
        for (int term = 0; term < program.termCount(); term++) {
            int node = program.termNode(term);
            TermMode mode = program.termMode(term);
            if (program.nodeOpaque(node) || !program.nodeIdentitySigned(node)
                    || mode != TermMode.SIGNED_3D && mode != TermMode.SIGNED_2D) return null;
            var kernel = program.nodeKernel(node);
            if (kernel.kind() != PrimitiveKind.SIMPLEX || !(kernel.source() instanceof SimplexNoise noise)
                    || noise.getOctaves() != 1 || kernel.fastNoise() == null) return null;
            int pos = STRIDE * term;
            words[pos] = kernel.fastNoise().getSeed();
            words[pos + 1] = Double.doubleToRawLongBits(program.nodeScale(node));
            words[pos + 2] = Double.doubleToRawLongBits(kernel.offsetX());
            words[pos + 3] = Double.doubleToRawLongBits(kernel.offsetZ());
            words[pos + 4] = Double.doubleToRawLongBits(kernel.fastNoise().getFrequency());
            words[pos + 5] = Double.doubleToRawLongBits(program.nodeSignedFractureScale(node));
            words[pos + 6] = Double.doubleToRawLongBits(program.nodeOpacity(node));
            int dimensions = mode == TermMode.SIGNED_3D ? 3 : 2;
            boolean fractured = program.termDependency(term, 0) >= 0;
            int code = dimensions;
            for (int d = 0; d < dimensions; d++) {
                int axis = program.termAxis(term, d);
                int dep = program.termDependency(term, d);
                if (axis < 0 || axis > 2 || dep >= term || (dep >= 0) != fractured) return null;
                code |= axis << (2 + 2 * d);
                if (fractured) code |= (dep + 1) << (8 + 5 * d);
            }
            words[pos + 7] = code;
        }
        return new DensityProgram(program, words);
    }

    long[] parameters() { return words.clone(); }

    public boolean available(int points) {
        return !failed && points >= 512 && points <= 32768 && GridCompute.canSampleDensity();
    }

    public void fill(NoiseScratch scratch, double[] x, double[] y, double[] z, int count, double[] out) {
        if (available(count) && GridCompute.sampleDensity(words, x, y, z, count, out)) {
            if (verified && !failed) return;
            // Validate the first complete batch of each graph against the active CPU backend.
            double[] expected = new double[count];
            reference.fillPoints3D(scratch, x, y, z, count, expected);
            if (java.util.Arrays.equals(out, 0, count, expected, 0, count)) {
                verified = true;
                return;
            }
            failed = true;
            System.arraycopy(expected, 0, out, 0, count);
            return;
        }
        reference.fillPoints3D(scratch, x, y, z, count, out);
    }
}
