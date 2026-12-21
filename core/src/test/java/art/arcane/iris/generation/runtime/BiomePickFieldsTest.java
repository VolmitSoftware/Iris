package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.biome.IrisBiomeEntry;
import art.arcane.iris.generation.noise.NoiseStyle;
import art.arcane.iris.generation.terrain.InferredType;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.volmlib.util.math.RNG;
import org.junit.Test;

import static org.junit.Assert.*;

public class BiomePickFieldsTest {
    @Test
    public void sharesOnlyMatchingFieldsWithinOneDimension() {
        var dimension = new IrisDimension().setLandBiomeStyle(NoiseStyle.SIMPLEX.style());
        var fields = new BiomePickFields(dimension, PackRuntime.standalone(null), new RNG(1337));
        var first = new IrisRegion().setLandBiomes(IrisBiomeEntry.plainList("a", "b"));
        var other = new IrisRegion().setLandBiomes(IrisBiomeEntry.plainList("c", "d", "e"));
        var land = fields.get(first, InferredType.LAND);
        assertSame(land, fields.get(other, InferredType.LAND));
        assertNotSame(land, fields.get(other.setLandBiomeZoom(2), InferredType.LAND));
        assertNotSame(land, fields.get(new IrisRegion(), InferredType.LAND));
        assertNotSame(land, fields.get(first, InferredType.SEA));
    }
}
