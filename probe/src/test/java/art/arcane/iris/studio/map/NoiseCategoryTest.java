package art.arcane.iris.studio.map;

import art.arcane.iris.generation.noise.NoiseStyle;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;

public final class NoiseCategoryTest {
    @Test
    public void stylesOfOneGroupStandNextToEachOther() {
        List<NoiseCategory> groups = new ArrayList<>();
        for (NoiseStyle style : NoiseStyle.values()) {
            NoiseCategory category = NoiseCategory.of(style);
            if (groups.isEmpty() || groups.getLast() != category) {
                groups.add(category);
            }
        }
        assertEquals(List.of(NoiseCategory.UTILITY, NoiseCategory.SMOOTH, NoiseCategory.RIDGED, NoiseCategory.CELLS,
                NoiseCategory.HEXAGONS, NoiseCategory.PATTERNS, NoiseCategory.LAND), groups);
    }

    @Test
    public void groupsNameTheLook() {
        assertEquals(NoiseCategory.UTILITY, NoiseCategory.of(NoiseStyle.STATIC));
        assertEquals(NoiseCategory.SMOOTH, NoiseCategory.of(NoiseStyle.IRIS));
        assertEquals(NoiseCategory.RIDGED, NoiseCategory.of(NoiseStyle.NOWHERE_SUPERFRACTAL));
        assertEquals(NoiseCategory.CELLS, NoiseCategory.of(NoiseStyle.VASCULAR_IRIS));
        assertEquals(NoiseCategory.HEXAGONS, NoiseCategory.of(NoiseStyle.HEX_JAMES));
        assertEquals(NoiseCategory.PATTERNS, NoiseCategory.of(NoiseStyle.GYROID));
        assertEquals(NoiseCategory.LAND, NoiseCategory.of(NoiseStyle.VEINS));
        assertEquals("Pack Generators", NoiseCategory.PACK_GENERATORS.label());
    }
}
