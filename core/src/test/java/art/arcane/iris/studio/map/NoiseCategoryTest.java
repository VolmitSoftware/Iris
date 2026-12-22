package art.arcane.iris.studio.map;

import art.arcane.iris.generation.noise.NoiseStyle;
import org.junit.Test;

import java.util.EnumSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;

public final class NoiseCategoryTest {
    @Test
    public void onlyTheListedStylesHaveNoFamilyOfTheirOwn() {
        Set<NoiseStyle> expected = EnumSet.of(NoiseStyle.BIOCTAVE_FRACTAL_BILLOW_PERLIN, NoiseStyle.BIOCTAVE_FRACTAL_CUBIC,
                NoiseStyle.TRIOCTAVE_FRACTAL_CUBIC, NoiseStyle.QUADOCTAVE_FRACTAL_CUBIC, NoiseStyle.GYROID, NoiseStyle.QUASICRYSTAL,
                NoiseStyle.TRUCHET, NoiseStyle.CRATER, NoiseStyle.VORTEX, NoiseStyle.DUNE, NoiseStyle.STRATA, NoiseStyle.WOOD,
                NoiseStyle.GABOR, NoiseStyle.MARBLE, NoiseStyle.SCALES, NoiseStyle.CHLADNI, NoiseStyle.KALEIDOSCOPE,
                NoiseStyle.MENGER_SPONGE, NoiseStyle.CIRCUIT);
        Set<NoiseStyle> other = EnumSet.noneOf(NoiseStyle.class);
        for (NoiseStyle style : NoiseStyle.values()) {
            if (NoiseCategory.of(style) == NoiseCategory.OTHER) {
                other.add(style);
            }
        }
        assertEquals(expected, other);
    }

    @Test
    public void familiesFollowTheStyleName() {
        assertEquals(NoiseCategory.STATIC, NoiseCategory.of(NoiseStyle.STATIC));
        assertEquals(NoiseCategory.UTILITY, NoiseCategory.of(NoiseStyle.FLAT));
        assertEquals(NoiseCategory.IRIS, NoiseCategory.of(NoiseStyle.IRIS));
        assertEquals(NoiseCategory.SIMPLEX, NoiseCategory.of(NoiseStyle.SIMPLEX));
        assertEquals("Pack Generators", NoiseCategory.PACK_GENERATORS.label());
        assertEquals("Sierpinski", NoiseCategory.SIERPINSKI.label());
    }
}
