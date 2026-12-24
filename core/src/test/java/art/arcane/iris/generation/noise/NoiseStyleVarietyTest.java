package art.arcane.iris.generation.noise;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public final class NoiseStyleVarietyTest {
    /** Below this two noises are hard to tell apart in a picture. */
    private static final double SAME_LOOK = 0.4D;

    /** Pairs the descriptor cannot tell apart, with what the eye sees. */
    private static final Map<Set<NoiseStyle>, String> ACCEPTED = Map.of(
            EnumSet.of(NoiseStyle.TRUCHET, NoiseStyle.CHLADNI), "Both are thin bright lines on black: loops against a lattice of stars.",
            EnumSet.of(NoiseStyle.NOWHERE, NoiseStyle.FRACTAL_SMOKE), "Even folds against curls that gather around large knots, four times as dense.",
            EnumSet.of(NoiseStyle.NOWHERE, NoiseStyle.SIMPLEX_VASCULAR), "Round folds against straight streaks that turn at cell borders.",
            EnumSet.of(NoiseStyle.FRACTAL_WATER, NoiseStyle.SIMPLEX_VASCULAR), "Long parallel lines against short bundles that cross.");

    @Test
    public void everyStyleHasItsOwnLook() {
        List<NoiseStyle> styles = Arrays.asList(NoiseStyle.values());
        List<NoiseLook> looks = styles.parallelStream().map(style -> NoiseLook.of(style.style())).toList();
        List<String> wrong = new ArrayList<>();
        for (int first = 0; first < styles.size(); first++) {
            for (int second = first + 1; second < styles.size(); second++) {
                double distance = looks.get(first).distance(looks.get(second));
                boolean accepted = ACCEPTED.containsKey(EnumSet.of(styles.get(first), styles.get(second)));
                if (distance < SAME_LOOK != accepted) {
                    wrong.add(styles.get(first) + " and " + styles.get(second) + (accepted ? " need no exception: " : " look the same: ") + distance);
                }
            }
        }
        assertEquals(List.of(), wrong);
    }

    @Test
    public void sizeSeedAndTheFinestOctavesDoNotMakeANewLook() {
        NoiseLook simplex = NoiseLook.of(NoiseStyle.SIMPLEX.style());
        NoiseLook detailed = NoiseLook.of(NoiseStyle.SIMPLEX.style().setOctaves(6));

        assertEquals(0D, simplex.distance(NoiseLook.of(NoiseStyle.SIMPLEX.style().zoomed(3D))), SAME_LOOK / 2D);
        assertEquals(0D, simplex.distance(NoiseLook.of(NoiseStyle.SIMPLEX.style().setSeed(71L))), SAME_LOOK / 2D);
        assertEquals(0D, detailed.distance(NoiseLook.of(NoiseStyle.SIMPLEX.style().setOctaves(8))), SAME_LOOK / 2D);
        assertTrue(simplex.distance(detailed) > SAME_LOOK);
    }
}
