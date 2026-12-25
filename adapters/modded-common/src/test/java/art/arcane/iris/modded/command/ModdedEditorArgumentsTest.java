package art.arcane.iris.modded.command;

import art.arcane.iris.studio.editor.StudioPairing;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class ModdedEditorArgumentsTest {
    @Test
    public void nothingPairsTheDefaultPackForReading() {
        assertEquals(new StudioPairing.Request("overworld", false, false, false, "manual"), ModdedEditorArguments.parse(""));
        assertEquals(ModdedEditorArguments.parse(""), ModdedEditorArguments.parse("  "));
    }

    @Test
    public void namedValuesComeInAnyOrder() {
        assertEquals(new StudioPairing.Request("demo", false, true, true, "web"),
                ModdedEditorArguments.parse("launch=web APPLY=TRUE pack=demo  pregen=true"));
        assertEquals(new StudioPairing.Request("overworld", true, false, false, "manual"),
                ModdedEditorArguments.parse("stop=true"));
    }

    @Test
    public void plainValuesFillTheRemainingNamesInOrder() {
        assertEquals(new StudioPairing.Request("demo", false, true, false, "manual"),
                ModdedEditorArguments.parse("demo false true"));
        assertEquals(new StudioPairing.Request("demo", false, true, false, "manual"),
                ModdedEditorArguments.parse("apply=true demo"));
    }

    @Test
    public void nothingIsGuessed() {
        assertRefused("aply=true", "unknown option 'aply'");
        assertRefused("apply=yes", "apply must be true or false");
        assertRefused("apply=", "option 'apply' needs a value");
        assertRefused("apply=false apply=true", "option 'apply' given twice");
        assertRefused("demo false false false manual more", "unexpected argument 'more'");
    }

    private static void assertRefused(String raw, String reason) {
        assertEquals(reason, assertThrows(IllegalArgumentException.class, () -> ModdedEditorArguments.parse(raw)).getMessage());
    }
}
