package art.arcane.iris.studio.jigsaw;

import org.junit.Test;

import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class JigsawStudioGraphEvaluationTest {
    private static final UUID REQUEST = UUID.fromString("00000000-0000-0000-0000-000000001337");
    private static final JigsawStudioPreviewPlanner.PreviewBounds BOUNDS =
            new JigsawStudioPreviewPlanner.PreviewBounds(0, 60, 0, 31, 90, 31);

    @Test
    public void validAndWarningEvaluationsAreSuccessful() {
        assertTrue(evaluation(JigsawStudioEvaluationState.VALID).successful());
        assertTrue(evaluation(JigsawStudioEvaluationState.WARNING).successful());
        assertFalse(evaluation(JigsawStudioEvaluationState.INVALID).successful());
        assertFalse(evaluation(JigsawStudioEvaluationState.PENDING).successful());
    }

    @Test
    public void aStaleEvaluationKeepsItsResultAndExplainsWhy() {
        JigsawStudioGraphEvaluation stale = evaluation(JigsawStudioEvaluationState.VALID).stale(" pool edited ");

        assertEquals(JigsawStudioEvaluationState.STALE, stale.state());
        assertEquals("pool edited", stale.detail());
        assertEquals("castle", stale.selectedTheme());
        assertEquals(12, stale.pieceCount());
        assertEquals(BOUNDS, stale.previewBounds());
        assertFalse(stale.successful());
    }

    @Test
    public void missingTextBecomesEmpty() {
        JigsawStudioGraphEvaluation evaluation = new JigsawStudioGraphEvaluation(REQUEST, 1L, 1337L,
                JigsawStudioEvaluationState.PENDING, null, 0, null, BOUNDS);

        assertEquals("", evaluation.selectedTheme());
        assertEquals("", evaluation.detail());
    }

    @Test
    public void anEvaluationNeedsAPositiveGenerationAndACount() {
        assertThrows(IllegalArgumentException.class, () -> new JigsawStudioGraphEvaluation(REQUEST, 0L, 1337L,
                JigsawStudioEvaluationState.VALID, "castle", 1, "", BOUNDS));
        assertThrows(IllegalArgumentException.class, () -> new JigsawStudioGraphEvaluation(REQUEST, 1L, 1337L,
                JigsawStudioEvaluationState.VALID, "castle", -1, "", BOUNDS));
        assertThrows(NullPointerException.class, () -> new JigsawStudioGraphEvaluation(null, 1L, 1337L,
                JigsawStudioEvaluationState.VALID, "castle", 1, "", BOUNDS));
        assertThrows(NullPointerException.class, () -> new JigsawStudioGraphEvaluation(REQUEST, 1L, 1337L,
                JigsawStudioEvaluationState.VALID, "castle", 1, "", null));
    }

    private static JigsawStudioGraphEvaluation evaluation(JigsawStudioEvaluationState state) {
        return new JigsawStudioGraphEvaluation(REQUEST, 3L, 1337L, state, " castle ", 12, "", BOUNDS);
    }
}
