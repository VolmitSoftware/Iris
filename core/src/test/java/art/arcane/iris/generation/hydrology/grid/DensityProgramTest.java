package art.arcane.iris.generation.hydrology.grid;

import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.noise.CNG;
import art.arcane.volmlib.util.noise.program.NoiseProgram;
import art.arcane.volmlib.util.noise.program.NoiseScratch;
import org.junit.Test;

import java.util.Random;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

public class DensityProgramTest {
    @Test
    public void smallOrUnsupportedGraphsStayOnCpu() {
        assertNull(DensityProgram.compile(NoiseProgram.compileSigned3D(new CNG(new RNG(17), 1D, 1))));
        assertNull(DensityProgram.compile(NoiseProgram.compileSigned3D(CNG.signaturePerlin(new RNG(17)))));
    }

    @Test
    public void signedFracturesMatchTheScalarField() {
        NoiseProgram noise = NoiseProgram.compileSigned3D(CNG.signature(new RNG(808)));
        DensityProgram compiled = DensityProgram.compile(noise);
        assertNotNull(compiled);
        compareDevice(noise, compiled, null);
    }

    @Test
    public void doublePrecisionDeviceMatchesTheWholeGraph() {
        try (var device = OpenClGrid.open()) {
            assumeTrue(device != null && device.supportsDensity());
            NoiseProgram noise = NoiseProgram.compileSigned3D(CNG.signature(new RNG(-991)));
            DensityProgram compiled = DensityProgram.compile(noise);
            assertNotNull(compiled);
            compareDevice(noise, compiled, device);
        }
    }

    private static void compareDevice(NoiseProgram noise, DensityProgram compiled, GridCompute.Device device) {
        double[] x = new double[4097], y = x.clone(), z = x.clone();
        var random = new Random(90283);
        for (int i = 0; i < x.length; i++) {
            x[i] = random.nextDouble(-29_999_999, 29_999_999);
            y[i] = random.nextInt(-256, 512);
            z[i] = random.nextDouble(-29_999_999, 29_999_999);
        }
        double[] expected = new double[x.length], actual = new double[x.length];
        noise.fillPoints3D(new NoiseScratch(), x, y, z, x.length, expected);
        if (device == null) {
            compiled.fill(new NoiseScratch(), x, y, z, x.length, actual);
        } else {
            assertTrue(device.density(compiled.parameters(), x, y, z, x.length, actual));
        }
        assertArrayEquals(expected, actual, 0D);
    }
}
