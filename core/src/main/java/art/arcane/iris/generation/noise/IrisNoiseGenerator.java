/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package art.arcane.iris.generation.noise;

import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.volmlib.util.documentation.Description;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.Required;
import art.arcane.iris.pack.schema.annotation.Snippet;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.interpolation.IrisInterpolation;
import art.arcane.volmlib.util.noise.CNG;
import art.arcane.volmlib.util.noise.program.NoiseProgram;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

import java.util.Objects;

@Snippet("generator")
@Accessors(chain = true)
@NoArgsConstructor
@AllArgsConstructor
@Description("A noise generator")
@Data
public class IrisNoiseGenerator {
    private static final long GENERATOR_SEED_SALT = 33_955_677L;
    private static final ThreadLocal<double[]> AXES = ThreadLocal.withInitial(() -> new double[2]);

    @MinNumber(0.0001)
    @Description("The coordinate input zoom")
    private double zoom = 1;
    @Description("Reverse the output. So that noise = -noise + opacity")
    private boolean negative = false;
    @MinNumber(0)
    @MaxNumber(1)
    @Description("The output multiplier")
    private double opacity = 1;
    @Description("Coordinate offset x")
    private double offsetX = 0;
    @Description("Height output offset y. Avoid using with terrain generation.")
    private double offsetY = 0;
    @Description("Coordinate offset z")
    private double offsetZ = 0;
    @Required
    @Description("The seed")
    private long seed = 0;
    @Description("Apply a parametric curve on the output")
    private boolean parametric = false;
    @Description("Apply a bezier curve on the output")
    private boolean bezier = false;
    @Description("Apply a sin-center curve on the output (0, and 1 = 0 and 0.5 = 1.0 using a sinoid shape.)")
    private boolean sinCentered = false;
    @Description("The exponent noise^EXPONENT")
    private double exponent = 1;
    @Description("Enable / disable. Outputs offsetY if disabled")
    private boolean enabled = true;
    @Required
    @Description("The Noise Style")
    private IrisGeneratorStyle style = NoiseStyle.IRIS.style();
    @MinNumber(1)
    @MaxNumber(16)
    @Description("Multiplies the style's octave count, capped at 16. Adds finer detail while preserving the base feature scale.")
    private int octaves = 1;
    @ArrayType(min = 1, type = IrisNoiseGenerator.class)
    @Description("Apply a child noise generator to fracture the input coordinates of this generator")
    private KList<IrisNoiseGenerator> fracture = new KList<>();

    public IrisNoiseGenerator(boolean enabled) {
        this();
        this.enabled = enabled;
    }

    CNG getGenerator(long superSeed, NoiseRuntime runtime) {
        return runtime.noiseLayerGenerator(this, superSeed + GENERATOR_SEED_SALT - seed);
    }

    /** Builds this layer's generator for one derived seed; {@link NoiseRuntime} shares the result. */
    public CNG buildGenerator(long generatorSeed, NoiseRuntime runtime) {
        return style.createForLayer(new RNG(generatorSeed), runtime, octaves);
    }

    public double getMax() {
        return getOffsetY() + opacity;
    }

    public double getNoise(long superSeed, double xv, double zv, NoiseRuntime runtime) {
        if (!enabled) {
            return offsetY;
        }
        CNG generator = getGenerator(superSeed, runtime);
        double[] point = AXES.get();
        bend(superSeed, xv, zv, runtime, point);
        return shape(generator.noiseFast2D(point[0], point[1]));
    }

    /**
     * This layer read as a fracture. Each axis samples the generator reseeded for that axis at the same coordinates, so
     * the x and z warps are uncorrelated instead of mirror images of each other.
     */
    private void readAxes(long superSeed, double xv, double zv, NoiseRuntime runtime, double[] axes) {
        if (!enabled) {
            axes[0] = offsetY;
            axes[1] = offsetY;
            return;
        }
        CNG generator = getGenerator(superSeed, runtime);
        bend(superSeed, xv, zv, runtime, axes);
        generator.noiseAxes2D(axes[0], axes[1], axes);
        axes[0] = shape(axes[0]);
        axes[1] = shape(axes[1]);
    }

    /** The point this layer's style is read at. Every fracture uses the same array, so its values are taken at once. */
    private void bend(long superSeed, double xv, double zv, NoiseRuntime runtime, double[] point) {
        double x = xv;
        double z = zv;
        int salt = 33;
        for (IrisNoiseGenerator child : fracture) {
            if (child.isEnabled()) {
                child.readAxes(superSeed + seed + salt, xv, zv, runtime, point);
                double fractureOffset = child.getOpacity() / 2D;
                x += point[0] - fractureOffset;
                z += point[1] - fractureOffset;
            }
            salt += 819;
        }
        point[0] = (x / zoom) + offsetX;
        point[1] = (z / zoom) + offsetZ;
    }

    boolean supportsBatch() {
        if (getClass() != IrisNoiseGenerator.class) {
            return false;
        }
        if (!enabled) {
            return true;
        }
        for (IrisGeneratorStyle current = style; current != null; current = current.getFracture()) {
            if (current.getClass() != IrisGeneratorStyle.class || current.getExpression() != null
                    || current.getImageMap() != null) {
                return false;
            }
        }
        for (IrisNoiseGenerator child : fracture) {
            if (!child.supportsBatch()) {
                return false;
            }
        }
        return true;
    }

    NoiseLayerProgram compileProgram(long superSeed, NoiseRuntime runtime) {
        return compileProgram(superSeed, runtime, false);
    }

    private NoiseLayerProgram compileProgram(long superSeed, NoiseRuntime runtime, boolean readAsFracture) {
        if (!enabled) {
            return NoiseLayerProgram.disabled(this);
        }
        int enabledChildren = 0;
        for (IrisNoiseGenerator child : fracture) {
            if (child.isEnabled()) {
                enabledChildren++;
            }
        }
        NoiseLayerProgram[] children = new NoiseLayerProgram[enabledChildren];
        double[] offsets = new double[enabledChildren];
        int salt = 33;
        int compiled = 0;
        for (IrisNoiseGenerator child : fracture) {
            if (child.isEnabled()) {
                children[compiled] = child.compileProgram(superSeed + seed + salt, runtime, true);
                offsets[compiled++] = child.getOpacity() / 2D;
            }
            salt += 819;
        }
        CNG generator = Objects.requireNonNull(getGenerator(superSeed, runtime), "Noise layer generator");
        NoiseProgram program = readAsFracture ? NoiseProgram.compileAxes2D(generator) : NoiseProgram.compile2D(generator);
        return NoiseLayerProgram.of(this, program, children, offsets);
    }

    public KList<IrisNoiseGenerator> getAllComposites() {
        KList<IrisNoiseGenerator> g = new KList<>();

        g.add(this);

        for (IrisNoiseGenerator i : getFracture()) {
            g.addAll(i.getAllComposites());
        }

        return g;
    }

    private double shape(double raw) {
        double n = raw * opacity;
        n = negative ? (-n + opacity) : n;
        n = (exponent != 1 ? n < 0 ? -Math.pow(-n, exponent) : Math.pow(n, exponent) : n) + offsetY;
        n = parametric ? IrisInterpolation.parametric(n, 2D) : n;
        n = bezier ? IrisInterpolation.bezier(n) : n;
        n = sinCentered ? IrisInterpolation.sinCenter(n) : n;

        return n;
    }
}
